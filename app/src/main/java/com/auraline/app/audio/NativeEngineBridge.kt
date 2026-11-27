package com.auraline.app.audio

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.util.Log
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.bandCenterHz
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class GeneratorMode(val id: Int, val label: String) {
    OFF(0, "Desactivado"),
    PINK_NOISE(1, "Ruido Rosa (Pink Noise)"),
    WHITE_NOISE(2, "Ruido Blanco (White Noise)"),
    SINE_SWEEP(3, "Barrido Senoidal (20Hz–20kHz)")
}

data class DiagnosticTelemetry(
    val activeMode: String = "DynamicsProcessing (Sesión)",
    val sampleRateHz: Int = 48000,
    val channels: Int = 2,
    val rmsL: Float = 0f,
    val rmsR: Float = 0f,
    val peakL: Float = 0f,
    val peakR: Float = 0f,
    val peakL_dBFS: Float = -90f,
    val peakR_dBFS: Float = -90f,
    val rmsL_dBFS: Float = -90f,
    val rmsR_dBFS: Float = -90f,
    val clippingCount: Int = 0,
    val processedBlocks: Long = 0L,
    val isBypass: Boolean = false,
    val generatorMode: GeneratorMode = GeneratorMode.OFF,
    val generatorLevel: Float = 0.35f,
    val isNativeRunning: Boolean = false
)

object NativeEngineBridge {
    private const val TAG = "NativeEngineBridge"
    private val scope = CoroutineScope(Dispatchers.Default)
    private var telemetryJob: Job? = null

    private val _telemetry = MutableStateFlow(DiagnosticTelemetry())
    val telemetry: StateFlow<DiagnosticTelemetry> = _telemetry.asStateFlow()

    private var initialized = false
    private var configured = false
    private var activeSampleRate = 48000

    fun initialize(context: Context) {
        if (configured) return
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val rate = manager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        activeSampleRate = rate
        configured = true
        // No abrir el stream Oboe aquí: se abre bajo demanda para evitar salida silenciosa permanente.
    }

    fun ensureRunning(sampleRate: Int = activeSampleRate) {
        if (!NativeEngine.isAvailable()) return
        if (initialized) return
        try {
            NativeEngine.init(sampleRate)
            activeSampleRate = sampleRate
            initialized = true
            Log.i(TAG, "NativeEngine inicializado a $sampleRate Hz")
            startTelemetryPoller()
        } catch (t: Throwable) {
            Log.e(TAG, "Error al inicializar NativeEngine: ${t.message}")
        }
    }

    private fun startTelemetryPoller() {
        telemetryJob?.cancel()
        telemetryJob = scope.launch {
            while (isActive) {
                if (NativeEngine.isAvailable() && initialized) {
                    val raw = NativeEngine.readTelemetry()
                    val toDb = { lin: Float ->
                        if (lin > 0.000001f) (20.0f * kotlin.math.log10(lin)).coerceIn(-90f, 6f) else -90f
                    }
                    val current = _telemetry.value
                    _telemetry.value = current.copy(
                        rmsL = raw.rmsL,
                        rmsR = raw.rmsR,
                        peakL = raw.peakL,
                        peakR = raw.peakR,
                        rmsL_dBFS = toDb(raw.rmsL),
                        rmsR_dBFS = toDb(raw.rmsR),
                        peakL_dBFS = toDb(raw.peakL),
                        peakR_dBFS = toDb(raw.peakR),
                        clippingCount = raw.clippingCount,
                        processedBlocks = raw.processedBlocks,
                        isNativeRunning = true,
                        sampleRateHz = activeSampleRate
                    )
                }
                // Frecuencia adaptativa para ahorro de batería: 12.5 Hz activo, 4 Hz en reposo
                val intervalMs = if (_telemetry.value.generatorMode != GeneratorMode.OFF) 80L else 250L
                delay(intervalMs)
            }
        }
    }

    fun syncState(state: EqualizerState) {
        if (!NativeEngine.isAvailable()) return
        if (!initialized) {
            if (state.motorEnabled) ensureRunning() else return
        }

        try {
            NativeEngine.setBypass(state.bypass)
            NativeEngine.setPreampGain(state.preampDb)

            val bands = state.bands.ifEmpty { com.auraline.core.domain.generateEqualizerBands(state.numBands) }
            val numBands = state.numBands.coerceIn(20, 25)
            for (i in 0 until numBands) {
                val band = bands.getOrNull(i)
                if (band != null) {
                    val center = bandCenterHz(bands, i)
                    val effectiveGain = if (state.bypass || !band.enabled || !state.modules.equalizer) 0f else band.gainDb
                    NativeEngine.setEqBand(i, center, effectiveGain, band.q)
                }
            }

            // Auxiliary EQ Filters: HPF / LPF / shelves, gobernados por el módulo de EQ y el bypass.
            // Nota: la lib `auralinedsp` no expone `setEqFilters`; los filtros auxiliares
            // (HPF/LPF/shelves) se aplican en el motor `DynamicsProcessing`. No llamar aquí:
            // lanzaría `UnsatisfiedLinkError` por evento y abortaría el resto de la sincronización.

            // Dynamics: el interruptor maestro de efectos también gobierna la cadena nativa,
            // igual que DynamicsProcessing. Sin esto, el motor de captura comprimía y abría
            // la puerta incluso con los efectos en bypass.
            val comp = state.compressor
            NativeEngine.setCompressor(
                enabled = state.effectsEnabled && state.modules.compressor && !state.bypass,
                thresholdDb = comp.threshold,
                ratio = comp.ratio,
                attackMs = comp.attackMs,
                releaseMs = comp.releaseMs,
                makeupGainDb = comp.makeupGain
            )

            val gate = state.gate
            NativeEngine.setNoiseGate(
                enabled = state.effectsEnabled && state.modules.gate && !state.bypass,
                thresholdDb = gate.thresholdDb,
                ratio = gate.ratio,
                attackMs = gate.attackMs,
                releaseMs = gate.releaseMs
            )

            // Spatial
            val rev = state.reverb
            NativeEngine.setReverb(
                enabled = state.modules.reverb && state.effectsEnabled && !state.bypass,
                roomSize = rev.size,
                damping = rev.damping,
                decay = rev.decay,
                predelay = rev.preDelay,
                mix = rev.mix
            )

            val stereo = state.stereo
            NativeEngine.setStereoWidener(
                enabled = state.effectsEnabled && state.modules.width && !state.bypass,
                width = if (stereo.mono) 0f else stereo.expansion,
                bassMonoCutoffHz = 120f
            )

            // Limiter
            NativeEngine.setLimiter(
                enabled = state.modules.limiter && !state.bypass,
                ceilingDb = comp.limiterCeiling
            )

            // Nota: `setBassEnhancement` / `setSubBass` / `setBassMono` no están implementadas
            // en la lib `auralinedsp`; el bass processing vive en el motor `DynamicsProcessing`.

            _telemetry.value = _telemetry.value.copy(isBypass = state.bypass)
        } catch (t: Throwable) {
            Log.w(TAG, "Error sincronizando estado con NativeEngine: ${t.message}")
        }
    }

    fun setGeneratorMode(mode: GeneratorMode) {
        if (!NativeEngine.isAvailable()) return
        if (!initialized) {
            if (mode != GeneratorMode.OFF) ensureRunning() else return
        }
        NativeEngine.setGeneratorMode(mode.id)
        val modeLabel = if (mode == GeneratorMode.OFF) {
            "DynamicsProcessing (Sesión)"
        } else {
            "Generador Interno (${mode.label})"
        }
        _telemetry.value = _telemetry.value.copy(
            generatorMode = mode,
            activeMode = modeLabel
        )
    }

    fun setGeneratorLevel(level: Float) {
        if (!NativeEngine.isAvailable()) return
        val clamped = level.coerceIn(0f, 1f)
        NativeEngine.setGeneratorLevel(clamped)
        _telemetry.value = _telemetry.value.copy(generatorLevel = clamped)
    }

    fun toggleBypass(bypass: Boolean) {
        if (!NativeEngine.isAvailable()) return
        NativeEngine.setBypass(bypass)
        _telemetry.value = _telemetry.value.copy(isBypass = bypass)
    }

    fun setBluetoothRoute(isBluetooth: Boolean) {
        if (!NativeEngine.isAvailable()) return
        NativeEngine.setBluetoothRoute(isBluetooth)
    }

    fun setOutputDevice(deviceId: Int) {
        if (!NativeEngine.isAvailable()) return
        runCatching { NativeEngine.setOutputDevice(deviceId) }
            .onFailure { Log.w(TAG, "No se pudo aplicar salida nativa $deviceId: ${it.message}") }
    }
}
