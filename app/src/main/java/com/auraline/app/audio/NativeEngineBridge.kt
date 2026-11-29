package com.auraline.app.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.auraline.core.audio.AuraLineEngine
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.FrequencyResponse
import com.auraline.core.domain.OboeOutputStatus
import com.auraline.core.domain.bandCenterHz
import com.auraline.core.domain.eqBandQForFrequency
import com.auraline.core.domain.generateEqualizerBands
import com.auraline.core.domain.requiresBluetoothHeadroom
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
    @Volatile private var selectedOutputDeviceId = 0
    @Volatile private var latestState: EqualizerState? = null
    @Volatile private var outputRouteRequiresBluetoothHeadroom = true
    private var deviceCallback: AudioDeviceCallback? = null
    private val outputDeviceStatusBuffer = IntArray(3)
    private var lastOutputDeviceStatus: OboeOutputStatus? = null

    fun initialize(context: Context) {
        if (configured) return
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val rate = manager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        activeSampleRate = rate
        configured = true
        registerOutputDeviceCallback(context.applicationContext)
        // No abrir el stream Oboe aquí: se abre bajo demanda para evitar salida silenciosa permanente.
    }

    fun ensureRunning(sampleRate: Int = activeSampleRate) {
        if (!NativeEngine.isAvailable()) return
        if (initialized) return
        try {
            NativeEngine.init(sampleRate)
            activeSampleRate = sampleRate
            Log.i(TAG, "NativeEngine inicializado a $sampleRate Hz")
            refreshOutputDeviceStatus()
            initialized = true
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
                    refreshOutputDeviceStatus()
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

    @Synchronized
    fun syncState(state: EqualizerState) {
        latestState = state
        if (!NativeEngine.isAvailable()) return
        if (!initialized) {
            if (state.motorEnabled) ensureRunning() else return
        }

        try {
            NativeEngine.setBypass(state.bypass)

            val bands = FrequencyResponse.activeBands(state, state.bands)
            val numBands = bands.size
            val nativeGains = FrequencyResponse.effectiveBandGains(state, bands)
            val isBluetooth = outputRouteRequiresBluetoothHeadroom
            NativeEngine.setBluetoothRoute(isBluetooth)
            NativeEngine.setPreampGain(
                FrequencyResponse.flatGainDb(
                    state,
                    nativeGains,
                    isBluetooth,
                    responseModel = FrequencyResponse.ResponseModel.NATIVE_BIQUAD,
                    sampleRateHz = activeSampleRate.toFloat()
                )
            )
            val nativeGrid = generateEqualizerBands(25)
            for (i in nativeGrid.indices) {
                val band = bands.getOrNull(i) ?: nativeGrid[i]
                val center = if (i < numBands) bandCenterHz(bands, i) else band.frequencyHz
                NativeEngine.setEqBand(
                    i,
                    center,
                    nativeGains.getOrNull(i) ?: 0f,
                    eqBandQForFrequency(center)
                )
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
                ceilingDb = if (isBluetooth) {
                    minOf(-1.5f, comp.limiterCeiling.coerceIn(-12f, 0f))
                } else {
                    comp.limiterCeiling.coerceIn(-12f, -0.2f)
                }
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
        selectedOutputDeviceId = deviceId.coerceAtLeast(0)
        if (!NativeEngine.isAvailable()) return
        runCatching {
            NativeEngine.setOutputDevice(selectedOutputDeviceId)
            refreshOutputDeviceStatus()
        }.onFailure { Log.w(TAG, "No se pudo aplicar salida nativa $deviceId: ${it.message}") }
    }

    @Synchronized
    private fun refreshOutputDeviceStatus() {
        if (!NativeEngine.isAvailable()) return
        runCatching {
            NativeEngine.getOutputDeviceStatus(outputDeviceStatusBuffer)
            val status = OboeOutputStatus(
                requestedDeviceId = outputDeviceStatusBuffer[0],
                openedDeviceId = outputDeviceStatusBuffer[1].takeIf { it >= 0 },
                streamStarted = outputDeviceStatusBuffer[2] == 1
            )
            if (status != lastOutputDeviceStatus) {
                lastOutputDeviceStatus = status
                AuraLineEngine.updateOboeOutputStatus(status)
            }
            val openedRoute = status.openedDeviceId?.let { openedId ->
                AuraLineEngine.getOutputDevices().firstOrNull { it.id == openedId }?.route
            }
            val requiresBluetoothHeadroom = openedRoute?.requiresBluetoothHeadroom() ?: true
            val routeChanged = requiresBluetoothHeadroom != outputRouteRequiresBluetoothHeadroom
            outputRouteRequiresBluetoothHeadroom = requiresBluetoothHeadroom
            if (routeChanged && initialized) latestState?.let(::syncState)
        }.onFailure { Log.w(TAG, "No se pudo consultar la salida Oboe: ${it.message}") }
    }

    private fun registerOutputDeviceCallback(context: Context) {
        if (deviceCallback != null) return
        val manager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                reopenOutputRoute()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                reopenOutputRoute()
            }
        }
        runCatching {
            manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
            deviceCallback = callback
        }.onFailure { Log.w(TAG, "No se pudo observar cambios de dispositivos: ${it.message}") }
    }

    private fun reopenOutputRoute() {
        if (!NativeEngine.isAvailable()) return
        runCatching {
            NativeEngine.reopenOutputStream()
            refreshOutputDeviceStatus()
        }.onFailure { Log.w(TAG, "No se pudo reabrir la ruta Oboe: ${it.message}") }
    }
}
