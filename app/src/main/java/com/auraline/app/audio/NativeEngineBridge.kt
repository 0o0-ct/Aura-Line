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
import com.auraline.core.domain.ToneParametricBand
import com.auraline.core.domain.bandCenterHz
import com.auraline.core.domain.eqBandQForFrequency
import com.auraline.core.domain.generateEqualizerBands
import com.auraline.core.domain.isLimiterEngaged
import com.auraline.core.domain.requiresBluetoothHeadroom
import java.util.Locale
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
    val compressorGainReductionDb: Float = 0f,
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
    @Volatile private var auxBiquadApiUnavailable = false
    private var deviceCallback: AudioDeviceCallback? = null
    private val outputDeviceStatusBuffer = IntArray(3)
    private var lastOutputDeviceStatus: OboeOutputStatus? = null
    private var lastLimiterRequest: String? = null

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
                        compressorGainReductionDb = raw.compressorGainReductionDb,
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
            // No iniciar Oboe aquí: en modo normal (DynamicsProcessing) no se necesita.
            // La ruta nativa se inicia explícitamente (captura/generador).
            return
        }

        try {
            NativeEngine.setBypass(state.bypass)

            val bands = FrequencyResponse.activeBands(state, state.bands)
            val numBands = bands.size
            val eqEnabled = !state.bypass && state.modules.equalizer
            val nativeGains = FloatArray(numBands) { index ->
                if (eqEnabled && bands[index].enabled) bands[index].gainDb else 0f
            }
            // Solo se sondea el pico real cuando la Auto-Protección está apagada: con ella
            // encendida el limitador queda armado por definición y no hace falta recalcular
            // una curva completa en cada evento de arrastre.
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

            configureAuxBiquads(state)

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

            // Limiter: la Auto-Protección lo arma siempre; el limitador manual y la
            // protección acústica del dispositivo siguen siendo causas independientes.
            val limiterEnabled = state.isLimiterEngaged()
            val limiterCeilingDb = if (isBluetooth) {
                minOf(-1.5f, comp.limiterCeiling.coerceIn(-12f, 0f), state.outputLimiterCeilingDb)
            } else {
                minOf(comp.limiterCeiling.coerceIn(-12f, -0.2f), state.outputLimiterCeilingDb)
            }
            if (lastLimiterRequest != "$limiterEnabled:$limiterCeilingDb") {
                lastLimiterRequest = "$limiterEnabled:$limiterCeilingDb"
                Log.i(
                    TAG,
                    "Limitador nativo ${if (limiterEnabled) "ARMADO" else "LIBERADO"} " +
                        "a ${"%.1f".format(limiterCeilingDb)} dBFS (autoProtección=${state.autoPreamp}, " +
                        "manual=${state.modules.limiter})"
                )
            }
            NativeEngine.setLimiter(
                enabled = limiterEnabled,
                ceilingDb = limiterCeilingDb
            )

            _telemetry.value = _telemetry.value.copy(isBypass = state.bypass)
        } catch (t: Throwable) {
            Log.w(TAG, "Error sincronizando estado con NativeEngine: ${t.message}")
        }
    }

    private data class AuxBiquadConfig(
        val type: Int,
        val frequencyHz: Float,
        val gainDb: Float,
        val q: Float,
        val enabled: Boolean
    )

    private fun configureAuxBiquads(state: EqualizerState) {
        val filters = state.filters
        val configs = ArrayList<AuxBiquadConfig>(16)
        // HPF/LPF y estanterías son controles independientes: no dependen de que el
        // módulo de 25 bandas esté encendido.
        configs += AuxBiquadConfig(0, filters.hpfCutoffHz, 0f, 0.707f, !state.bypass && filters.hpfEnabled)
        configs += AuxBiquadConfig(1, filters.lpfCutoffHz, 0f, 0.707f, !state.bypass && filters.lpfEnabled)
        configs += AuxBiquadConfig(
            2, filters.lowShelfHz, filters.lowShelfGainDb, 0.707f,
            !state.bypass && filters.lowShelfEnabled && kotlin.math.abs(filters.lowShelfGainDb) >= 0.05f
        )
        configs += AuxBiquadConfig(
            3, filters.highShelfHz, filters.highShelfGainDb, 0.707f,
            !state.bypass && filters.highShelfEnabled && kotlin.math.abs(filters.highShelfGainDb) >= 0.05f
        )

        val tone = state.tone
        val toneBands = tone.bands.ifEmpty { fallbackToneBands(state.copy(tone = tone)) }
        toneBands.take(12).forEach { band ->
            val quick = band.id in setOf("sub", "bass", "mid", "treble")
            val gain = when (band.id) {
                "sub" -> tone.subDb
                "bass" -> tone.bassDb
                "mid" -> tone.midDb
                "treble" -> tone.trebleDb
                else -> band.gainDb
            }
            val frequency = if (band.id == "sub") tone.subCutoffHz else band.frequencyHz
            val type = when (band.filterType.uppercase(Locale.ROOT)) {
                "HIGH_PASS" -> 0
                "LOW_PASS" -> 1
                "LOW_SHELF" -> 2
                "HIGH_SHELF" -> 3
                "NOTCH" -> 5
                else -> 4
            }
            val typeNeedsNoGain = type == 0 || type == 1 || type == 5
            configs += AuxBiquadConfig(
                type = type,
                frequencyHz = frequency,
                gainDb = if (type == 5) -kotlin.math.abs(gain) else gain,
                q = band.q,
                enabled = !state.bypass && (band.enabled || quick) && (typeNeedsNoGain || kotlin.math.abs(gain) >= 0.05f)
            )
        }

        while (configs.size < 16) configs += AuxBiquadConfig(4, 1_000f, 0f, 0.707f, false)
        configs.take(16).forEachIndexed { index, config ->
            setAuxBiquadSafely(index, config)
        }
    }

    private fun fallbackToneBands(state: EqualizerState): List<ToneParametricBand> {
        val low = state.tone.bassFrequencyHz.coerceIn(20f, 1_000f)
        val high = state.tone.trebleFrequencyHz.coerceIn(low + 50f, 20_000f)
        val mid = kotlin.math.sqrt(low * high)
        val midQ = (mid / (high - low)).coerceIn(0.1f, 20f)
        return listOf(
            ToneParametricBand("sub", "Subgraves", state.tone.subCutoffHz, state.tone.subDb, 0.707f, "LOW_SHELF"),
            ToneParametricBand("bass", "Graves", low, state.tone.bassDb, 0.707f, "LOW_SHELF"),
            ToneParametricBand("mid", "Medios", mid, state.tone.midDb, midQ, "PEAKING"),
            ToneParametricBand("treble", "Agudos", high, state.tone.trebleDb, 0.707f, "HIGH_SHELF")
        )
    }

    private fun setAuxBiquadSafely(index: Int, config: AuxBiquadConfig) {
        if (auxBiquadApiUnavailable) return
        try {
            NativeEngine.setAuxBiquad(
                index,
                config.type,
                config.frequencyHz,
                config.gainDb,
                config.q,
                config.enabled
            )
        } catch (error: UnsatisfiedLinkError) {
            auxBiquadApiUnavailable = true
            Log.w(TAG, "La biblioteca nativa no expone setAuxBiquad: ${error.message}")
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
