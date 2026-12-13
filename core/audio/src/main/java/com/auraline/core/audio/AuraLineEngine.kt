package com.auraline.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.EnvironmentalReverb
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.auraline.core.domain.AudioOutputDevice
import com.auraline.core.domain.AudioProcessingState
import com.auraline.core.domain.AudioRoute
import com.auraline.core.domain.AudioSession
import com.auraline.core.domain.EffectStage
import com.auraline.core.domain.EngineStatus
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.FrequencyResponse
import com.auraline.core.domain.OboeOutputStatus
import com.auraline.core.domain.OutputRouteSource
import com.auraline.core.domain.generateEqualizerBands
import com.auraline.core.domain.isAutoProtectionEnabled
import com.auraline.core.domain.isLimiterEngaged
import com.auraline.core.domain.resolvePriorityOutputDevice
import com.auraline.core.domain.resolveSelectedOutputDevice
import com.auraline.core.domain.requiresBluetoothHeadroom
import com.auraline.core.domain.sortedForDisplay
import com.auraline.core.domain.stableOutputDeviceKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Motor de audio de AuraLine.
 *
 * Un único propietario de los efectos [android.media.audiofx.AudioEffect]: construye la cadena
 * una vez, la reutiliza mientras el motor está encendido y sólo actualiza parámetros en cada
 * cambio de la UI. Todo el trabajo sobre efectos ocurre en un hilo dedicado porque las llamadas
 * al servidor de audio son IPC síncrona.
 */
object AuraLineEngine {

    private const val TAG = "AuraLine"
    private const val GLOBAL_SESSION = 0
    private const val MBC_BANDS = 3
    private val PRE_EQ_BAND_COUNT_CANDIDATES = intArrayOf(64, 48, 32, 25, 24, 20)


    /** Separación mínima entre los cruces Graves/Medios y Medios/Agudos (Hz). */
    private const val CROSS_MIN_GAP_HZ = 800f

    /**
     * Corte superior del MBC. Debe cubrir todo el espectro audible: un corte a 9 kHz dejaba
     * fuera la última octava (9–20 kHz) y oscurecía el sonido al activar el compresor.
     */
    private const val MBC_TOP_HZ = 20_000f

    /** Rodilla del compresor. Una rodilla suave evita bombeo y cambios bruscos de nivel. */
    private const val COMPRESSOR_KNEE_DB = 6f


    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "auraline-engine").apply { priority = Thread.NORM_PRIORITY + 1 }
    }

    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private var appContext: Context? = null
    private var deviceCallback: AudioDeviceCallback? = null

    @Volatile
    private var desired: EqualizerState = EqualizerState()

    private var processing: DynamicsProcessing? = null
    private var fallbackEq: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var reverb: AudioEffect? = null
    private var virtualizer: Virtualizer? = null

    // Insert Environmental Reverb (el ctor SDK suele crear variante auxiliar silenciosa).
    // Patrón probado: crear impl INSERT por reflection y configurar con setParameter(int[],short[]).
    private val insertReverbCtor: java.lang.reflect.Constructor<*>? by lazy {
        runCatching {
            AudioEffect::class.java.getDeclaredConstructor(
                UUID::class.java,
                UUID::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            ).apply { isAccessible = true }
        }.onFailure { Log.w(TAG, "Insert-reverb ctor no disponible: ${it.message}") }.getOrNull()
    }
    private val setParamArr: java.lang.reflect.Method? by lazy {
        runCatching {
            AudioEffect::class.java.getDeclaredMethod(
                "setParameter",
                IntArray::class.java,
                ShortArray::class.java
            ).apply { isAccessible = true }
        }.onFailure { Log.w(TAG, "setParameter(int[],short[]) no disponible: ${it.message}") }.getOrNull()
    }
    private val insertEnvReverbUuid: UUID = UUID.fromString("c7a511a0-a3bb-11df-860e-0002a5d5c51b")
    private val effectTypeNullUuid: UUID = UUID.fromString("ec7178ec-e5e1-4432-a3f4-4657e6795210")

    /**
     * Cuando hay una cadena por sesión controlando un reproductor, la cadena global se
     * suspende para no procesar el mismo audio dos veces (doble EQ, doble compresión y
     * caída de volumen). Se reactiva al cerrar la última sesión controlada.
     */
    private var globalSuppressed = false

    /** Prioridad elevada de control para que AuraLine tenga soberanía sobre la cadena de efectos. */
    private const val EFFECT_PRIORITY = 100

    /**
     * Nodo de efectos dedicado por sesión de reproductor externo.
     * Gestiona DynamicsProcessing (PreEQ + MBC + Limiter), Reverb estéreo y Virtualizer independientes.
     */
    private class SessionNode(
        val sessionId: Int,
        var packageName: String?,
        var dynamicsProcessing: DynamicsProcessing? = null,
        var preEqBandCount: Int = 0,
        var fallbackEq: Equalizer? = null,
        var loudnessEnhancer: LoudnessEnhancer? = null,
        var reverb: AudioEffect? = null,
        var virtualizer: Virtualizer? = null,
        var hasControl: Boolean = false,
        var errorMessage: String? = null
    ) {
        var released: Boolean = false

        fun release() {
            released = true
            AuraLineEngine.releaseEffect(dynamicsProcessing)
            dynamicsProcessing = null
            preEqBandCount = 0
            AuraLineEngine.appliedEqGrids.remove(sessionId)
            AuraLineEngine.releaseEffect(fallbackEq)
            fallbackEq = null
            AuraLineEngine.releaseEffect(loudnessEnhancer)
            loudnessEnhancer = null
            AuraLineEngine.releaseEffect(reverb)
            reverb = null
            AuraLineEngine.releaseEffect(virtualizer)
            virtualizer = null
        }
    }

    private data class CreatedDynamicsProcessing(
        val effect: DynamicsProcessing,
        val bandCount: Int
    )

    private data class AppliedEqGrid(
        val sampleRateHz: Float,
        val preEqEnabled: Boolean,
        val bands: List<FrequencyResponse.DynamicsProcessingBand>
    )

    private data class ComputedEqGrid(
        val state: EqualizerState,
        val bandCount: Int,
        val sampleRateHz: Float,
        val bands: List<FrequencyResponse.DynamicsProcessingBand>
    )

    /** Registro de sesiones externas activas (Spotify, Poweramp, etc.). LRU: máximo 8. */
    private val sessionMap = LinkedHashMap<Int, SessionNode>()
    private val maxSessions = 8

    private var lastError: String? = null
    private val DEBUG_LOG_BANDS = false
    private var processingBandCount = 0
    private var lastAppliedState: EqualizerState? = null
    private var lastLimiterActive: Boolean? = null
    private var lastLimiterLog: String? = null
    private var lastLimiterReadbackKey: String? = null
    private var lastLimiterReadbackAtMs = 0L
    private var lastLimiterReadbacks: List<LimiterReadback> = emptyList()
    private var lastComputedEqGrid: ComputedEqGrid? = null
    private val appliedEqGrids = HashMap<Int, AppliedEqGrid>()
    private val scheduled = java.util.concurrent.atomic.AtomicBoolean(false)
    private val spectrumOwner = Any()

    @Volatile
    private var selectedOutputDeviceId: Int = 0

    @Volatile
    private var oboeOutputStatus: OboeOutputStatus = OboeOutputStatus()

    fun initialize(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        registerDeviceCallback(app)
        publish()
    }

    /**
     * Aplica un estado completo. Los cambios en ráfaga (arrastrar un fader) se agrupan en una
     * sola aplicación continua, garantizando que el último estado deseado se aplique siempre.
     */
    fun setState(state: EqualizerState) {
        desired = state
        if (!scheduled.compareAndSet(false, true)) return
        executor.execute {
            try {
                while (true) {
                    val target = desired
                    scheduled.set(false)
                    if (target.motorEnabled) {
                        applyEngine(target)
                    } else {
                        releaseChain()
                    }
                    if (desired === target) break
                    if (!scheduled.compareAndSet(false, true)) {
                        // scheduled ya estaba en true por una llamada concurrente
                    }
                }
            } catch (error: Throwable) {
                lastError = error.message ?: error.javaClass.simpleName
                Log.e(TAG, "No se pudo aplicar el estado: ${error.message}")
            } finally {
                scheduled.set(false)
            }
            publish()
        }
    }

    /** Bloquea hasta que la cola de audio esté vacía (usado por la comprobación acústica). */
    fun flush(timeoutMs: Long = 2_000) {
        val latch = java.util.concurrent.CountDownLatch(1)
        executor.execute { latch.countDown() }
        runCatching { latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS) }
    }

    fun setSelectedOutputDevice(deviceId: Int) {
        selectedOutputDeviceId = deviceId
        executor.execute {
            Log.i(TAG, "Salida seleccionada: ${if (deviceId == 0) "predeterminada del sistema" else deviceId}")
            publish()
        }
    }

    /** Publica solo el resultado que NativeEngine obtuvo del stream Oboe ya abierto. */
    fun updateOboeOutputStatus(status: OboeOutputStatus) {
        oboeOutputStatus = status
        executor.execute {
            val previousRoute = _status.value.route
            publish()
            if (desired.motorEnabled && _status.value.route != previousRoute) {
                runCatching { applyEngine(desired) }
                publish()
            }
        }
    }

    fun getOutputDevices(): List<AudioOutputDevice> {
        val manager = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return emptyList()
        val activeId = oboeOutputStatus.openedDeviceId.takeIf { oboeOutputStatus.routeConfirmed }
        return manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.isSink }
            .map { device ->
                AudioOutputDevice(
                    id = device.id,
                    name = deviceDisplayName(device),
                    typeLabel = deviceTypeLabel(device.type),
                    route = routeOf(device),
                    isActiveRoute = activeId != null && device.id == activeId,
                    isSelected = selectedOutputDeviceId != 0 && device.id == selectedOutputDeviceId,
                    stableKey = stableOutputDeviceKey(
                        device.address,
                        device.productName?.toString()?.trim().takeUnless { it.isNullOrEmpty() }
                            ?: deviceDisplayName(device),
                        device.type
                    ),
                    deviceType = device.type,
                    isBuiltInSpeaker = device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                )
            }
            .sortedForDisplay()
    }

    fun onSessionOpened(sessionId: Int, packageName: String? = null) {
        if (sessionId == GLOBAL_SESSION) return
        executor.execute {
            val node = sessionMap.getOrPut(sessionId) { SessionNode(sessionId, packageName) }
            if (packageName != null) node.packageName = packageName
            Log.i(TAG, "Sesión detectada: id=$sessionId pkg=${packageName ?: "desconocido"} motor=${desired.motorEnabled}")

            if (!desired.motorEnabled) {
                node.errorMessage = "Sesión detectada; el motor está apagado"
                publish()
                return@execute
            }

            applyEngine(desired)
            attachSessionNode(node, desired)
            trimSessionCache()
            syncGlobalSuppression()
            publish()
        }
    }

    /** Acopla una sesión ya conocida al motor actual. Llamar desde el hilo del motor. */
    private fun attachSessionNode(node: SessionNode, state: EqualizerState) {
        node.released = false
        node.errorMessage = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                if (node.dynamicsProcessing == null) {
                    val created = createDynamicsProcessing(state, node.sessionId)
                    node.dynamicsProcessing = created.effect.also { attachWatchdog(it, node) }
                    node.preEqBandCount = created.bandCount
                }
                node.dynamicsProcessing?.let { dp ->
                    dp.enabled = true
                    applyToDynamicsProcessing(dp, state, node.preEqBandCount, node.sessionId)
                    node.hasControl = effectAlive(dp)
                }
                Log.i(TAG, "Sesión ${node.sessionId} (${node.packageName ?: "desconocido"}) enganchada con DynamicsProcessing (prioridad $EFFECT_PRIORITY, control=${node.hasControl})")
            } catch (error: Throwable) {
                node.hasControl = false
                node.errorMessage = "DP sesión ${node.sessionId}: ${error.message}"
                Log.w(TAG, node.errorMessage!!)
            }
        } else {
            try {
                if (node.fallbackEq == null) {
                    node.fallbackEq = Equalizer(EFFECT_PRIORITY, node.sessionId).also { attachWatchdog(it, node) }
                }
                if (node.loudnessEnhancer == null) {
                    node.loudnessEnhancer = createSessionLoudnessEnhancer(node)
                }
                node.fallbackEq?.let { eq ->
                    eq.enabled = true
                    applyToEqualizer(eq, state)
                    node.loudnessEnhancer?.let { applyLegacyInputGain(eq, state, it) }
                    node.hasControl = effectAlive(eq) || effectAlive(node.loudnessEnhancer)
                }
                Log.i(TAG, "Sesión ${node.sessionId} (${node.packageName ?: "desconocido"}) enganchada con Equalizer (control=${node.hasControl})")
            } catch (error: Throwable) {
                node.hasControl = false
                node.errorMessage = "Equalizer sesión ${node.sessionId}: ${error.message}"
                Log.w(TAG, node.errorMessage!!)
            }
        }

        updateSessionAuxEffects(node, state)
        node.hasControl = sessionHasControl(node)
    }

    fun onSessionClosed(sessionId: Int) {
        executor.execute {
            sessionMap.remove(sessionId)?.release()
            syncGlobalSuppression()
            Log.i(TAG, "Sesión $sessionId liberada")
            publish()
        }
    }

    fun shutdown() {
        executor.execute {
            releaseChain()
            sessionMap.values.forEach { it.release() }
            sessionMap.clear()
            publish()
        }
    }

    // --- cadena global -----------------------------------------------------

    private fun applyEngine(state: EqualizerState) {
        if (applyBandOnlyUpdate(state)) return

        // A/B compara la cadena completa: con bypass no queda ni EQ ni efectos.
        if (state.bypass) {
            releaseEffect(reverb)
            reverb = null
            releaseEffect(virtualizer)
            virtualizer = null
        }

        if (processing == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val created = runCatching { createDynamicsProcessing(state) }
                .onFailure { lastError = "DynamicsProcessing: ${it.message}" }
                .getOrNull()
            if (created != null) {
                processing = created.effect.also { attachWatchdog(it) }
                processingBandCount = created.bandCount
            }
        }
        if (processing == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && fallbackEq == null) {
            Log.w(TAG, "DynamicsProcessing no disponible en sesión 0; se degrada al Equalizer del sistema")
        }

        val dp = processing
        if (dp != null) {
            dp.enabled = !globalSuppressed
            if (!globalSuppressed) applyToDynamicsProcessing(dp, state, processingBandCount)
            // El ecualizador de 5 bandas del dispositivo quedaría duplicado sobre el DP.
            releaseEffect(fallbackEq)
            fallbackEq = null
            releaseEffect(loudnessEnhancer)
            loudnessEnhancer = null
        } else {
            if (fallbackEq == null) {
                fallbackEq = runCatching { Equalizer(GLOBAL_SESSION, GLOBAL_SESSION) }
                    .onFailure { lastError = "Equalizer: ${it.message}" }
                    .getOrNull()
                    ?.also { attachWatchdog(it) }
            }
            fallbackEq?.let { eq ->
                eq.enabled = !globalSuppressed
                if (!globalSuppressed) {
                    applyToEqualizer(eq, state)
                    getOrCreateGlobalLoudnessEnhancer()?.let { applyLegacyInputGain(eq, state, it) }
                } else {
                    runCatching { loudnessEnhancer?.enabled = false }
                }
            }
        }

        if (globalSuppressed) {
            // La cadena por sesión ya procesa este audio; la global queda suspendida.
        } else if (state.effectsEnabled && !state.bypass && state.modules.width) {
            applyVirtualizer(state)
        } else {
            releaseEffect(virtualizer)
            virtualizer = null
        }
        if (globalSuppressed) {
            // Igual que arriba: evita reverb global duplicada sobre la sesión del reproductor.
        } else if (!state.bypass && state.modules.reverb) {
            applyReverb(state)
        } else {
            releaseEffect(reverb)
            reverb = null
        }
        AuraLineSpectrum.setConsumerActive(spectrumOwner, state.motorEnabled)

        // Sincronizar de forma atómica a todas las sesiones de reproductores activos
        sessionMap.values.forEach { node ->
            val hasNodeEffect = node.dynamicsProcessing != null || node.fallbackEq != null || node.loudnessEnhancer != null ||
                node.reverb != null || node.virtualizer != null
            if (!hasNodeEffect) {
                attachSessionNode(node, state)
            } else {
                node.dynamicsProcessing?.let { dp ->
                    runCatching {
                        dp.enabled = true
                        applyToDynamicsProcessing(dp, state, node.preEqBandCount, node.sessionId)
                        node.hasControl = effectAlive(dp)
                    }.onFailure { Log.w(TAG, "Reaplicar DP en sesión ${node.sessionId}: ${it.message}") }
                }
                node.fallbackEq?.let { eq ->
                    runCatching {
                        eq.enabled = true
                        applyToEqualizer(eq, state)
                        node.hasControl = effectAlive(eq)
                    }.onFailure { Log.w(TAG, "Reaplicar EQ en sesión ${node.sessionId}: ${it.message}") }
                }
                node.loudnessEnhancer?.let { enhancer ->
                    node.fallbackEq?.let { eq ->
                        runCatching {
                            applyLegacyInputGain(eq, state, enhancer)
                            node.hasControl = node.hasControl || effectAlive(enhancer)
                        }.onFailure { Log.w(TAG, "Reaplicar preamp en sesión ${node.sessionId}: ${it.message}") }
                    }
                }
                updateSessionAuxEffects(node, state)
            }
            node.hasControl = sessionHasControl(node)
        }
        syncGlobalSuppression()
        lastAppliedState = state
    }

    private fun applyBandOnlyUpdate(state: EqualizerState): Boolean {
        val previous = lastAppliedState ?: return false
        val bandsChanged = previous.bands != state.bands || previous.numBands != state.numBands
        if (!bandsChanged || previous.copy(bands = state.bands, numBands = state.numBands) != state) return false
        if (processing == null || fallbackEq != null) return false
        if (sessionMap.values.any { it.fallbackEq != null && it.dynamicsProcessing == null }) return false

        var succeeded = true
        if (!globalSuppressed) {
            processing?.let { effect ->
                succeeded = runCatching {
                    effect.enabled = true
                    applyToDynamicsProcessing(effect, state, processingBandCount, GLOBAL_SESSION, updateDynamicsStages = false)
                }.onFailure { Log.w(TAG, "Actualizar bandas EQ globales: ${it.message}") }.isSuccess
            }
        }
        sessionMap.values.forEach { node ->
            node.dynamicsProcessing?.let { effect ->
                val updated = runCatching {
                    effect.enabled = true
                    applyToDynamicsProcessing(
                        effect,
                        state,
                        node.preEqBandCount,
                        node.sessionId,
                        updateDynamicsStages = false
                    )
                }.onFailure { Log.w(TAG, "Actualizar bandas EQ de sesión ${node.sessionId}: ${it.message}") }.isSuccess
                succeeded = succeeded && updated
            }
        }
        if (!succeeded) return false
        lastAppliedState = state
        return true
    }

    /**
     * Mantiene una sola cadena activa por audio: si una sesión de reproductor tiene una cadena
     * propia bajo control, la global (sesión 0) se apaga; al cerrar la última sesión, vuelve.
     */
    private fun syncGlobalSuppression() {
        val shouldSuppress = sessionMap.values.any(::sessionHasActiveEffect)
        if (shouldSuppress == globalSuppressed) return
        globalSuppressed = shouldSuppress

        if (shouldSuppress) {
            runCatching { processing?.enabled = false }
            runCatching { fallbackEq?.enabled = false }
            runCatching { loudnessEnhancer?.enabled = false }
            runCatching { reverb?.enabled = false }
            runCatching { virtualizer?.enabled = false }
            Log.i(TAG, "Cadena global suspendida: sesión de reproductor controlada")
            return
        }

        processing?.let { dp ->
            runCatching {
                dp.enabled = true
                applyToDynamicsProcessing(dp, desired, processingBandCount)
            }
        }
        fallbackEq?.let { eq ->
            runCatching {
                eq.enabled = true
                applyToEqualizer(eq, desired)
                loudnessEnhancer?.let { applyLegacyInputGain(eq, desired, it) }
            }
        }
        if (desired.effectsEnabled && !desired.bypass) {
            if (desired.modules.reverb) applyReverb(desired)
            if (desired.modules.width) applyVirtualizer(desired)
        }
        Log.i(TAG, "Cadena global reactivada: no quedan sesiones controladas")
    }

    /**
     * Aplica o actualiza Reverb y Virtualizer directamente sobre la sesión del reproductor externo.
     * Esto garantiza que los efectos espaciales y acústicos se escuchen efectivamente en auriculares.
     */
    private fun updateSessionAuxEffects(node: SessionNode, state: EqualizerState) {
        val sessionId = node.sessionId
        val widthActive = state.effectsEnabled && !state.bypass && state.modules.width
        val reverbActive = !state.bypass && state.modules.reverb && state.effectsEnabled

        // Virtualizer en sesión del reproductor
        if (widthActive) {
            val width = state.stereo.expansion.coerceIn(1f, 2f)
            val strength = ((width - 1f) * 1000f).toInt().coerceIn(0, 1000).toShort()
            if (strength > 0) {
                if (node.virtualizer == null) {
                    node.virtualizer = runCatching { Virtualizer(EFFECT_PRIORITY, sessionId).also { attachWatchdog(it, node) } }
                        .onFailure { Log.w(TAG, "Virtualizer en sesión $sessionId no disponible: ${it.message}") }
                        .getOrNull()
                }
                node.virtualizer?.let { virt ->
                    runCatching {
                        virt.setStrength(strength)
                        virt.enabled = true
                    }
                }
            } else {
                releaseEffect(node.virtualizer)
                node.virtualizer = null
            }
        } else {
            releaseEffect(node.virtualizer)
            node.virtualizer = null
        }

        // Reverb en sesión del reproductor
        if (reverbActive) {
            if (node.reverb == null) {
                node.reverb = createReverbEffect(sessionId, node)
            }
            node.reverb?.let { rev ->
                applyReverbParams(rev, state.reverb)
            }
        } else {
            releaseEffect(node.reverb)
            node.reverb = null
        }
    }

    /** Cache LRU: si un reproductor deja sesiones huérfanas, se liberan las más antiguas. */
    private fun trimSessionCache() {
        while (sessionMap.size > maxSessions) {
            val oldest = sessionMap.keys.firstOrNull() ?: break
            sessionMap.remove(oldest)?.release()
            Log.i(TAG, "Sesión $oldest desalojada por límite de cache")
        }
    }

    private fun createDynamicsProcessing(
        state: EqualizerState,
        session: Int = GLOBAL_SESSION
    ): CreatedDynamicsProcessing {
        var lastFailure: Throwable? = null
        val sampleRateHz = outputSampleRateHz()
        val preEqEnabled = !state.bypass &&
            (state.modules.equalizer || hasToneProcessing(state) || hasAuxFilterProcessing(state))

        for (bandCount in PRE_EQ_BAND_COUNT_CANDIDATES) {
            var effect: DynamicsProcessing? = null
            try {
                val grid = getComputedEqGrid(state, bandCount, sampleRateHz)
                val preEq = DynamicsProcessing.Eq(true, preEqEnabled, bandCount)
                for (band in grid.indices) {
                    preEq.setBand(
                        band,
                        DynamicsProcessing.EqBand(true, grid[band].cutoffFrequencyHz, grid[band].gainDb)
                    )
                }

                val mbc = DynamicsProcessing.Mbc(true, true, MBC_BANDS)
                val mbcSettings = compressorBandSettings(state)
                val cutoffs = mbcCutoffs(state)
                for (band in 0 until MBC_BANDS) {
                    mbc.setBand(band, compressorBand(cutoffs[band], mbcSettings))
                }

                val limiterCeiling = limiterCeilingDb(state, _status.value.route.requiresBluetoothHeadroom())
                val initialLimiterEnabled = state.isLimiterEngaged()
                // El primer argumento es `inUse` (la etapa existe en la configuración) y el
                // segundo `enabled`. Antes se pasaba (activo, true): la etapa se incluía o no,
                // pero su flag `enabled` quedaba siempre en true y la lectura de vuelta mentía.
                val limiter = DynamicsProcessing.Limiter(
                    true,
                    initialLimiterEnabled,
                    0, 1f, 80f, 50f, limiterCeiling, 0f
                )

                val config = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    true, bandCount,
                    true, MBC_BANDS,
                    false, 0,
                    true
                )
                config.setPreEqByChannelIndex(0, preEq)
                config.setPreEqByChannelIndex(1, preEq)
                config.setMbcByChannelIndex(0, mbc)
                config.setMbcByChannelIndex(1, mbc)
                config.setLimiterByChannelIndex(0, limiter)
                config.setLimiterByChannelIndex(1, limiter)

                val priority = if (session == GLOBAL_SESSION) 0 else EFFECT_PRIORITY
                effect = DynamicsProcessing(priority, session, config.build())
                effect.enabled = true
                Log.i(
                    TAG,
                    "Cadena lista (sesión $session, prioridad $priority): $bandCount bandas internas + MBC + limitador"
                )
                return CreatedDynamicsProcessing(effect, bandCount)
            } catch (error: Throwable) {
                releaseEffect(effect)
                lastFailure = error
                Log.w(TAG, "DynamicsProcessing rechazó $bandCount bandas en sesión $session: ${error.message}")
            }
        }

        throw IllegalStateException("No se pudo crear DynamicsProcessing con ninguna rejilla compatible", lastFailure)
    }

    /**
     * Si el sistema desactiva el efecto (otra app toma el control, cambio de salida, nueva
     * pista), se vuelve a activar y se reaplican los parámetros para que el motor no se caiga.
     */
    private fun attachWatchdog(effect: AudioEffect, sessionNode: SessionNode? = null) {
        runCatching {
            effect.setControlStatusListener { controlledEffect, controlGranted ->
                executor.execute {
                    if (sessionNode?.released == true) return@execute
                    val controlled = controlGranted && runCatching { controlledEffect.hasControl() }.getOrDefault(false)
                    if (sessionNode != null) sessionNode.hasControl = sessionHasControl(sessionNode)
                    if (controlled && shouldEnableEffect(controlledEffect, desired, sessionNode)) {
                        runCatching {
                            controlledEffect.enabled = true
                            reapplyEffect(controlledEffect, desired, sessionNode)
                        }.onFailure { Log.w(TAG, "No se pudo reaplicar efecto tras recuperar control: ${it.message}") }
                    } else if (controlled) {
                        runCatching { controlledEffect.enabled = false }
                    }
                    if (sessionNode != null) syncGlobalSuppression()
                    publish()
                }
            }
        }.onFailure { Log.w(TAG, "No se pudo observar el control del efecto: ${it.message}") }

        runCatching {
            effect.setEnableStatusListener { changedEffect, enabled ->
                if (!enabled) {
                    executor.execute {
                        if (sessionNode?.released == true) return@execute
                        val controlled = runCatching { changedEffect.hasControl() }.getOrDefault(false)
                        if (sessionNode != null) sessionNode.hasControl = sessionHasControl(sessionNode)
                        if (controlled && shouldEnableEffect(changedEffect, desired, sessionNode)) {
                            runCatching {
                                changedEffect.enabled = true
                                reapplyEffect(changedEffect, desired, sessionNode)
                            }.onFailure { Log.w(TAG, "No se pudo reactivar efecto: ${it.message}") }
                        } else if (controlled) {
                            runCatching { changedEffect.enabled = false }
                        }
                        if (sessionNode != null) syncGlobalSuppression()
                        publish()
                    }
                }
            }
        }.onFailure { Log.w(TAG, "No se pudo observar el estado enabled del efecto: ${it.message}") }
    }

    private fun isReverbEffect(effect: AudioEffect, sessionNode: SessionNode?): Boolean =
        if (sessionNode != null) effect === sessionNode.reverb else effect === reverb

    private fun shouldEnableEffect(effect: AudioEffect, state: EqualizerState, sessionNode: SessionNode?): Boolean {
        if (!state.motorEnabled || (sessionNode == null && globalSuppressed)) return false
        return when (effect) {
            is EnvironmentalReverb -> !state.bypass && state.effectsEnabled && state.modules.reverb
            is Virtualizer -> !state.bypass && state.effectsEnabled && state.modules.width && state.stereo.expansion > 1f
            is LoudnessEnhancer -> !state.bypass
            is DynamicsProcessing, is Equalizer -> true
            else -> isReverbEffect(effect, sessionNode) && !state.bypass && state.effectsEnabled && state.modules.reverb
        }
    }

    private fun releaseEffect(effect: AudioEffect?) {
        if (effect == null) return
        runCatching { effect.setEnableStatusListener(null) }
        runCatching { effect.setControlStatusListener(null) }
        runCatching { effect.enabled = false }
        runCatching { effect.release() }
    }

    private fun reapplyEffect(effect: AudioEffect, state: EqualizerState, sessionNode: SessionNode? = null) {
        when (effect) {
            is DynamicsProcessing -> {
                val sessionId = sessionNode?.sessionId ?: GLOBAL_SESSION
                appliedEqGrids.remove(sessionId)
                applyToDynamicsProcessing(
                    effect,
                    state,
                    sessionNode?.preEqBandCount?.takeIf { it > 0 } ?: processingBandCount,
                    sessionId
                )
            }
            is Equalizer -> {
                applyToEqualizer(effect, state)
                val enhancer = sessionNode?.loudnessEnhancer ?: loudnessEnhancer
                if (enhancer != null) applyLegacyInputGain(effect, state, enhancer)
            }
            is LoudnessEnhancer -> (sessionNode?.fallbackEq ?: fallbackEq)?.let { applyLegacyInputGain(it, state, effect) }
            is EnvironmentalReverb -> applyReverbParams(effect, state.reverb)
            is Virtualizer -> effect.setStrength(((state.stereo.expansion - 1f) * 1000f).toInt().coerceIn(0, 1000).toShort())
            else -> if (isReverbEffect(effect, sessionNode)) applyReverbParams(effect, state.reverb)
        }
    }

    /**
     * Parámetros del MBC que no dependen de la frecuencia de corte.
     *
     * El maquillaje del compresor se aplica SIEMPRE como `postGain` (después de comprimir).
     * Aplicarlo como `preGain` hacía que el compresor recibiera más nivel, aumentara la
     * reducción de ganancia y el volumen percibido cayera al activar los efectos.
     */
    internal data class MbcBandSettings(
        val attackMs: Float,
        val releaseMs: Float,
        val ratio: Float,
        val thresholdDb: Float,
        val gateThresholdDb: Float,
        val expanderRatio: Float,
        val preGainDb: Float,
        val postGainDb: Float
    )

    internal fun compressorBandSettings(state: EqualizerState): MbcBandSettings {
        val compressing = state.effectsEnabled && state.modules.compressor && !state.bypass
        val gateActive = state.effectsEnabled && state.modules.gate && !state.bypass
        val compressor = state.compressor
        val gate = state.gate
        return MbcBandSettings(
            attackMs = if (compressing) compressor.attackMs.coerceIn(1f, 100f) else 1f,
            releaseMs = if (compressing) compressor.releaseMs.coerceIn(10f, 500f) else 10f,
            ratio = if (compressing) compressor.ratio.coerceIn(1f, 20f) else 1f,
            thresholdDb = if (compressing) compressor.threshold.coerceIn(-60f, 0f) else 0f,
            gateThresholdDb = if (gateActive) gate.thresholdDb.coerceIn(-80f, -20f) else -80f,
            expanderRatio = if (gateActive) gate.ratio.coerceIn(1f, 10f) else 1f,
            // El tono ya se aplica una sola vez en el PreEq. El MBC no debe duplicarlo.
            preGainDb = 0f,
            postGainDb = if (compressing) compressor.makeupGain.coerceIn(-12f, 24f) else 0f
        )
    }

    private fun compressorBand(cutoffHz: Float, settings: MbcBandSettings): DynamicsProcessing.MbcBand =
        DynamicsProcessing.MbcBand(
            true,
            cutoffHz,
            settings.attackMs,
            settings.releaseMs,
            settings.ratio,
            settings.thresholdDb,
            COMPRESSOR_KNEE_DB,
            settings.gateThresholdDb,
            settings.expanderRatio,
            settings.preGainDb,
            settings.postGainDb
        )

    private fun getComputedEqGrid(
        state: EqualizerState,
        bandCount: Int,
        sampleRateHz: Float
    ): List<FrequencyResponse.DynamicsProcessingBand> {
        val cached = lastComputedEqGrid
        if (cached != null && cached.state == state && cached.bandCount == bandCount && cached.sampleRateHz == sampleRateHz) {
            return cached.bands
        }
        val grid = FrequencyResponse.androidPreEqGrid(state, bandCount, sampleRateHz)
        lastComputedEqGrid = ComputedEqGrid(state, bandCount, sampleRateHz, grid)
        return grid
    }

    private fun applyToDynamicsProcessing(
        dp: DynamicsProcessing,
        state: EqualizerState,
        preEqBandCount: Int,
        sessionId: Int = GLOBAL_SESSION,
        updateDynamicsStages: Boolean = true
    ) {
        val bandCount = preEqBandCount.coerceAtLeast(1)
        val sampleRateHz = outputSampleRateHz()
        val grid = getComputedEqGrid(state, bandCount, sampleRateHz)
        val visibleFrequencies = bandFrequencies(state, state.numBands.coerceIn(20, 25))
        AuraLineSpectrum.setBandEdges(
            FrequencyResponse.bandCutoffsForCenters(visibleFrequencies.toList())
        )

        val preEqEnabled = !state.bypass &&
            (state.modules.equalizer || hasToneProcessing(state) || hasAuxFilterProcessing(state))
        val previousGrid = appliedEqGrids[sessionId]
        val forceFullEqUpdate = previousGrid == null ||
            previousGrid.sampleRateHz != sampleRateHz ||
            previousGrid.preEqEnabled != preEqEnabled ||
            previousGrid.bands.size != bandCount
        val changedBands = if (forceFullEqUpdate) {
            grid.indices.toList()
        } else {
            grid.indices.filter { index ->
                abs(grid[index].gainDb - previousGrid!!.bands[index].gainDb) >= 0.02f ||
                    abs(grid[index].cutoffFrequencyHz - previousGrid.bands[index].cutoffFrequencyHz) >= 0.1f
            }
        }
        if (forceFullEqUpdate || changedBands.isNotEmpty()) {
            val preEq = DynamicsProcessing.Eq(true, preEqEnabled, bandCount)
            for (band in grid.indices) {
                preEq.setBand(
                    band,
                    DynamicsProcessing.EqBand(true, grid[band].cutoffFrequencyHz, grid[band].gainDb)
                )
            }
            runCatching { dp.setPreEqAllChannelsTo(preEq) }
                .onSuccess { appliedEqGrids[sessionId] = AppliedEqGrid(sampleRateHz, preEqEnabled, grid) }
                .onFailure {
                    appliedEqGrids.remove(sessionId)
                    throw it
                }
        }

        val isBluetooth = _status.value.route.requiresBluetoothHeadroom()
        val balance = if (state.bypass) 0f else state.stereo.balance / 100f
        // La única ganancia global es el Preamp manual. Los realces de banda no
        // se compensan bajando todo el espectro; el limitador controla los picos.
        val preamp = if (state.bypass) 0f else state.preampDb.coerceIn(-60f, 36f)
        val leftGain = preamp + if (balance > 0f) -balance * 12f else 0f
        val rightGain = preamp + if (balance < 0f) balance * 12f else 0f
        dp.setInputGainbyChannel(0, leftGain)
        dp.setInputGainbyChannel(1, rightGain)

        if (DEBUG_LOG_BANDS) {
            val active = grid.indices.filter { kotlin.math.abs(grid[it].gainDb) > 0.5f || state.bypass }
            Log.i(
                TAG,
                "preEq: " + active.joinToString(", ") {
                    "b$it@${grid[it].centerFrequencyHz.toInt()}Hz/${grid[it].cutoffFrequencyHz.toInt()}Hz=" +
                        "${"%.1f".format(grid[it].gainDb)}dB"
                } + if (state.bypass) " (bypass)" else ""
            )
        }

        if (updateDynamicsStages) {
            val cutoffs = mbcCutoffs(state)
            val mbcSettings = compressorBandSettings(state)
            for (band in 0 until MBC_BANDS) {
                dp.setMbcBandAllChannelsTo(band, compressorBand(cutoffs[band], mbcSettings))
            }

            val limiterCeiling = limiterCeilingDb(state, isBluetooth)
            val limiterActive = state.isLimiterEngaged()
            if (lastLimiterActive != limiterActive) {
                lastLimiterActive = limiterActive
                Log.i(
                    TAG,
                    "Limitador ${if (limiterActive) "ARMADO" else "LIBERADO"} " +
                        "(autoProtección=${state.autoPreamp}, manual=${state.modules.limiter}, " +
                        "techo=${"%.1f".format(limiterCeiling)} dBFS, hilo=sesión $sessionId)"
                )
            }
            dp.setLimiterAllChannelsTo(
                DynamicsProcessing.Limiter(
                    true,
                    limiterActive,
                    0,
                    1.0f,
                    80.0f,
                    50.0f,
                    limiterCeiling,
                    0f
                )
            )
        }
    }

    /**
     * Atenuación de entrada destinada exclusivamente a evitar clipping por realces de EQ/tono.
     *
     * No cuenta el maquillaje del compresor ni la reverb: contarlos atenuaba la señal incluso
     * con una curva plana y era una de las causas de la pérdida de volumen al activar efectos.
     * Con una curva neutral devuelve exactamente 0 dB.
     */
    internal fun headroomDb(
        state: EqualizerState,
        peakBoostDb: Float,
        isBluetooth: Boolean,
        sampleRateHz: Float = outputSampleRateHz()
    ): Float = FrequencyResponse.headroomDb(state, peakBoostDb, isBluetooth, sampleRateHz)

    internal fun limiterCeilingDb(state: EqualizerState, isBluetooth: Boolean): Float =
        if (isBluetooth) {
            minOf(-1.5f, state.compressor.limiterCeiling.coerceIn(-12f, 0f), state.outputLimiterCeilingDb)
        } else {
            minOf(state.compressor.limiterCeiling.coerceIn(-12f, -0.2f), state.outputLimiterCeilingDb)
        }

    /**
     * Cruces del MBC a tres bandas: la frontera Graves/Medios y la de Medios/Agudos siguen los
     * controles de la pantalla Tono, con una separación mínima para que nunca se crucen entre sí.
     * La banda superior termina en 20 kHz para no perder la última octava audible.
     */
    internal fun mbcCutoffs(state: EqualizerState): FloatArray {
        val low = state.tone.bassFrequencyHz.coerceIn(40f, 400f)
        val high = state.tone.trebleFrequencyHz.coerceIn(2_000f, 16_000f)
            .coerceAtLeast(low + CROSS_MIN_GAP_HZ)
            .coerceAtMost(MBC_TOP_HZ - CROSS_MIN_GAP_HZ)
        return floatArrayOf(low, high, MBC_TOP_HZ)
    }

    /**
     * Gana el `Equalizer` del sistema (o de una sesión de reproductor). Android limita el nivel
     * por banda al rango que publica el propio efecto (normalmente ±15 dB): si la orden pide más,
     * se aplica el máximo real y se registra el recorte para que la UI lo anuncie. Nunca se
     * simula un refuerzo que el hardware no puede dar.
     */
    private fun applyToEqualizer(eq: Equalizer, state: EqualizerState) {
        val deviceBands = eq.numberOfBands
        if (deviceBands <= 0) return
        val frequencies = bandFrequencies(state, state.numBands.coerceIn(20, 25))
        val gains = bandGains(state, state.numBands.coerceIn(20, 25))
        val min = try { eq.bandLevelRange[0].toFloat() } catch (_: Throwable) { -1500f }
        val max = try { eq.bandLevelRange[1].toFloat() } catch (_: Throwable) { 1500f }
        // ¿La orden supera lo que este Equalizer puede dar? Se registra el recorte real.
        var clippedAt = 0f
        for (band in 0 until deviceBands) {
            val centerHz = try { eq.getCenterFreq(band.toShort()) / 1000f } catch (_: Throwable) { continue }
            val nearest = frequencies.indices.minByOrNull { abs(frequencies[it] - centerHz) }
            val base = nearest?.let { gains[it] } ?: 0f
            val ordered = if (state.bypass) 0f else regionGainForLegacyEq(state, base, centerHz)
            if (ordered > max / 100f || ordered < min / 100f) clippedAt = maxOf(clippedAt, abs(ordered))
        }
        if (clippedAt > 0f) {
            lastError = "EQ del sistema recorta a ±${max / 100f} dB (se pidieron %.1f dB)".format(clippedAt)
            Log.w(TAG, lastError!!)
        }

        for (band in 0 until deviceBands) {
            val centerHz = try { eq.getCenterFreq(band.toShort()) / 1000f } catch (_: Throwable) { 1000f }
            val nearest = frequencies.indices.minByOrNull { kotlin.math.abs(frequencies[it] - centerHz) }
            val base = if (nearest != null) gains[nearest] else 0f
            // Tono + sub-bajo repartidos igual que en la cadena DynamicsProcessing.
            val millibels = if (state.bypass) {
                0
            } else {
                (regionGainForLegacyEq(state, base, centerHz) * 100f).toInt()
            }
                .coerceIn(min.toInt(), max.toInt())
            runCatching { eq.setBandLevel(band.toShort(), millibels.toShort()) }
                .onFailure { lastError = "Equalizer banda $band: ${it.message}" }
        }
    }

    private fun hasToneProcessing(state: EqualizerState): Boolean =
        state.tone.subDb != 0f || state.tone.bassDb != 0f || state.tone.midDb != 0f ||
            state.tone.trebleDb != 0f || state.tone.bands.any { it.enabled && it.gainDb != 0f }

    /** HPF, LPF y estanterías son independientes del interruptor del EQ de 25 bandas. */
    private fun hasAuxFilterProcessing(state: EqualizerState): Boolean =
        state.filters.hpfEnabled || state.filters.lpfEnabled ||
            (state.filters.lowShelfEnabled && abs(state.filters.lowShelfGainDb) >= 0.05f) ||
            (state.filters.highShelfEnabled && abs(state.filters.highShelfGainDb) >= 0.05f)

    private fun getOrCreateGlobalLoudnessEnhancer(): LoudnessEnhancer? {
        loudnessEnhancer?.let { return it }
        return runCatching { LoudnessEnhancer(GLOBAL_SESSION).also { attachWatchdog(it) } }
            .onFailure { lastError = "LoudnessEnhancer: ${it.message}" }
            .getOrNull()
            .also { loudnessEnhancer = it }
    }

    private fun createSessionLoudnessEnhancer(node: SessionNode): LoudnessEnhancer? =
        runCatching { LoudnessEnhancer(node.sessionId).also { attachWatchdog(it, node) } }
            .onFailure { Log.w(TAG, "LoudnessEnhancer sesión ${node.sessionId}: ${it.message}") }
            .getOrNull()

    /** Aplica el preamp manual una vez, separado de los niveles del Equalizer por banda. */
    private fun applyLegacyInputGain(
        @Suppress("UNUSED_PARAMETER") eq: Equalizer,
        state: EqualizerState,
        enhancer: LoudnessEnhancer
    ) {
        // El Equalizer de respaldo no tiene limitador. Con Auto-Protección encendida se
        // impide que el Preamp manual sume ganancia positiva; es la única protección
        // posible en esa ruta y evita que el interruptor quede sin efecto en el fallback.
        val maxGainDb = if (state.isAutoProtectionEnabled()) 0f else 36f
        val gainDb = if (state.bypass) 0f else state.preampDb.coerceIn(-60f, maxGainDb)
        runCatching {
            enhancer.setTargetGain((gainDb * 100f).toInt())
            enhancer.enabled = !state.bypass && state.motorEnabled
        }.onFailure { lastError = "LoudnessEnhancer: ${it.message}" }
    }

    private fun applyVirtualizer(state: EqualizerState) {
        if (!state.effectsEnabled || state.bypass || !state.modules.width) {
            releaseEffect(virtualizer)
            virtualizer = null
            return
        }
        val width = state.stereo.expansion.coerceIn(1f, 2f)
        val strength = ((width - 1f) * 1000f).toInt().coerceIn(0, 1000).toShort()
        if (strength == 0.toShort()) {
            releaseEffect(virtualizer)
            virtualizer = null
            return
        }
        if (virtualizer == null) {
            virtualizer = runCatching { Virtualizer(GLOBAL_SESSION, GLOBAL_SESSION).also { attachWatchdog(it) } }
                .onFailure { Log.w(TAG, "Virtualizer no disponible: ${it.message}") }
                .getOrNull()
        }
        virtualizer?.let { effect ->
            runCatching {
                effect.setStrength(strength)
                effect.enabled = true
            }
        }
    }

    private fun createReverbEffect(sessionId: Int, node: SessionNode? = null): AudioEffect? {
        // Preferir INSERT reverb (el ctor SDK puede devolver auxiliar silenciosa en sesión global).
        val insert = runCatching {
            val ctor = insertReverbCtor ?: return@runCatching null
            val fx = ctor.newInstance(effectTypeNullUuid, insertEnvReverbUuid, EFFECT_PRIORITY, sessionId) as AudioEffect
            if (node != null) attachWatchdog(fx, node) else attachWatchdog(fx)
            fx
        }.onFailure {
            Log.w(TAG, "INSERT reverb no disponible en sesión $sessionId: ${it.message}")
        }.getOrNull()
        if (insert != null) return insert

        return runCatching {
            val fx = EnvironmentalReverb(EFFECT_PRIORITY, sessionId)
            if (node != null) attachWatchdog(fx, node) else attachWatchdog(fx)
            fx
        }.onFailure {
            Log.w(TAG, "EnvironmentalReverb no disponible en sesión $sessionId: ${it.message}")
        }.getOrNull()
    }

    private fun applyReverb(state: EqualizerState) {
        if (!state.effectsEnabled) {
            releaseEffect(reverb)
            reverb = null
            return
        }
        if (reverb == null) {
            reverb = createReverbEffect(GLOBAL_SESSION)
        }
        reverb?.let { effect ->
            applyReverbParams(effect, state.reverb)
        }
    }

    private fun applyReverbParams(effect: AudioEffect, params: com.auraline.core.domain.ReverbParams) {
        runCatching {
            if (effect is EnvironmentalReverb) {
                effect.roomLevel = (params.size * 2000f - 1000f).toInt().toShort()
                effect.decayTime = (params.decay * 9000f).toInt().coerceIn(200, 10000)
                effect.decayHFRatio = ((1f - params.damping) * 1000f).toInt().toShort()
                effect.reflectionsLevel = ((params.predelayMix * 700f) - 350f).toInt().toShort()
                effect.reflectionsDelay = (params.preDelay * 150f).toInt().coerceIn(0, 300)
                effect.reverbDelay = (params.preDelay * 300f).toInt().coerceIn(0, 500)
                effect.reverbLevel = (params.mix * 2000f).toInt().toShort()
                effect.diffusion = (params.filter * 1000f).toInt().toShort()
                effect.density = 1000
                effect.enabled = true
                return@runCatching
            }

            val m = setParamArr ?: run {
                effect.enabled = true
                return@runCatching
            }
            fun invoke(paramId: Int, value: ShortArray) {
                runCatching { m.invoke(effect, intArrayOf(paramId), value) }
            }
            fun setS(paramId: Int, value: Short) = invoke(paramId, shortArrayOf(value))
            fun setI(paramId: Int, value: Int) =
                invoke(paramId, shortArrayOf((value and 0xFFFF).toShort(), ((value ushr 16) and 0xFFFF).toShort()))

            // Mapeo de nuestros params (0..1 / ms) a parámetros EnvironmentalReverb (mB, ms, permille).
            setS(EnvironmentalReverb.PARAM_ROOM_LEVEL, (params.size * 2000f - 1000f).toInt().coerceIn(-9000, 0).toShort())
            setS(EnvironmentalReverb.PARAM_ROOM_HF_LEVEL, (-((1f - params.filter) * 4000f)).toInt().coerceIn(-9000, 0).toShort())
            setI(EnvironmentalReverb.PARAM_DECAY_TIME, (params.decay * 9000f).toInt().coerceIn(100, 20000))
            setS(EnvironmentalReverb.PARAM_DECAY_HF_RATIO, ((1f - params.damping) * 2000f).toInt().coerceIn(100, 2000).toShort())
            setS(EnvironmentalReverb.PARAM_REFLECTIONS_LEVEL, ((params.predelayMix * 1000f) - 900f).toInt().coerceIn(-9000, 1000).toShort())
            setI(EnvironmentalReverb.PARAM_REFLECTIONS_DELAY, (params.preDelay * 150f).toInt().coerceIn(0, 300))
            setS(EnvironmentalReverb.PARAM_REVERB_LEVEL, (params.mix * 2000f - 1000f).toInt().coerceIn(-9000, 2000).toShort())
            setI(EnvironmentalReverb.PARAM_REVERB_DELAY, (params.preDelay * 300f).toInt().coerceIn(0, 100))
            setS(EnvironmentalReverb.PARAM_DIFFUSION, (params.filter * 1000f).toInt().coerceIn(0, 1000).toShort())
            setS(EnvironmentalReverb.PARAM_DENSITY, 1000.toShort())
            effect.enabled = true
        }.onFailure { Log.w(TAG, "No se pudo aplicar reverb: ${it.message}") }
    }

    private fun releaseChain() {
        AuraLineSpectrum.setConsumerActive(spectrumOwner, false)
        releaseEffect(processing)
        processing = null
        processingBandCount = 0
        appliedEqGrids.remove(GLOBAL_SESSION)
        releaseEffect(fallbackEq)
        fallbackEq = null
        releaseEffect(loudnessEnhancer)
        loudnessEnhancer = null
        releaseEffect(reverb)
        reverb = null
        releaseEffect(virtualizer)
        virtualizer = null
        // Liberar efectos de sesión, pero conservar los IDs detectados para poder
        // reacoplarlos si el usuario enciende el motor antes de que el reproductor
        // vuelva a anunciar la sesión.
        sessionMap.values.forEach { node ->
            node.release()
            node.hasControl = false
        }
        appliedEqGrids.clear()
        lastAppliedState = null
        lastComputedEqGrid = null
        globalSuppressed = false
        lastError = null
    }

    // --- helpers -----------------------------------------------------------

    private fun bandFrequencies(state: EqualizerState, count: Int): FloatArray {
        val defaults = generateEqualizerBands(count)
        return FloatArray(count) { index ->
            val band = state.bands.getOrNull(index)
            band?.frequencyHz?.takeIf { it > 0f } ?: defaults[index].frequencyHz
        }
    }

    /**
     * Ganancia final de una banda del PreEq: banda + filtros auxiliares + tono + sub-bajo,
     * aplicada una sola vez. Si el módulo de ecualización está apagado sin activar el bypass
     * global, el tono y el sub-bajo siguen activos como controles independientes.
     */
    internal fun preEqGainDb(
        state: EqualizerState,
        bandGainDb: Float,
        centerHz: Float,
        eqActive: Boolean
    ): Float = FrequencyResponse.preEqBandGainDb(state, bandGainDb, centerHz, eqActive)

    /**
     * Ganancia por región para el ecualizador `Equalizer` de sesiones y dispositivos antiguos.
     * Comparte exactamente la misma curva que el PreEq para que ambos caminos suenen igual.
     */
    private fun regionGainForLegacyEq(state: EqualizerState, bandGainDb: Float, centerHz: Float): Float =
        preEqGainDb(state, bandGainDb, centerHz, eqActive = state.modules.equalizer && !state.bypass)

    private fun bandGains(state: EqualizerState, count: Int): FloatArray {
        val bands = state.bands.ifEmpty { generateEqualizerBands(count) }
        return FloatArray(count) { index ->
            val band = bands.getOrNull(index)
            if (band != null && band.enabled) band.gainDb else 0f
        }
    }

    private fun outputSampleRateHz(): Float {
        val audioManager = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        return audioManager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
            ?.toFloatOrNull()
            ?.takeIf { it > 1_000f }
            ?: 48_000f
    }

    /** El efecto existe, está habilitado y conserva el control del hilo de audio. */
    private fun effectAlive(effect: AudioEffect?): Boolean {
        if (effect == null) return false
        val enabled = runCatching { effect.enabled }.getOrDefault(false)
        val controlled = runCatching { effect.hasControl() }.getOrDefault(false)
        return enabled && controlled
    }

    private fun effectIsEnabled(effect: AudioEffect?): Boolean =
        effect != null && runCatching { effect.enabled }.getOrDefault(false)

    private fun effectHasControl(effect: AudioEffect?): Boolean =
        effect != null && runCatching { effect.hasControl() }.getOrDefault(false)

    private fun sessionHasControl(node: SessionNode): Boolean =
        effectHasControl(node.dynamicsProcessing) || effectHasControl(node.fallbackEq) ||
            effectHasControl(node.loudnessEnhancer) || effectHasControl(node.reverb) || effectHasControl(node.virtualizer)

    private fun sessionHasActiveEffect(node: SessionNode): Boolean =
        effectAlive(node.dynamicsProcessing) || effectAlive(node.fallbackEq) ||
            effectAlive(node.loudnessEnhancer) || effectAlive(node.reverb) || effectAlive(node.virtualizer)

    private data class LimiterReadback(
        val inUse: Boolean,
        val enabled: Boolean,
        val thresholdDb: Float,
        val ratio: Float
    )

    /**
     * Lee del efecto real el limitador del canal 0. `getLimiterByChannelIndex` consulta la
     * configuración del efecto, así que un `true` aquí significa que DynamicsProcessing
     * recibió y conserva el limitador habilitado con ese techo y ratio.
     */
    private fun readLimiter(effect: DynamicsProcessing?): LimiterReadback? {
        if (effect == null) return null
        return runCatching {
            val limiter = effect.getLimiterByChannelIndex(0)
            LimiterReadback(limiter.isInUse, limiter.isEnabled, limiter.threshold, limiter.ratio)
        }.getOrNull()
    }

    private fun publish() {
        val app = appContext
        val manager = app?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val sampleRate = manager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val connectedOutputs = manager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?.filter { it.isSink }
            ?.map {
                val name = deviceDisplayName(it)
                AudioOutputDevice(
                    id = it.id,
                    name = name,
                    typeLabel = deviceTypeLabel(it.type),
                    route = routeOf(it),
                    stableKey = stableOutputDeviceKey(it.address, name, it.type),
                    deviceType = it.type,
                    isBuiltInSpeaker = it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                )
            }
            ?.sortedForDisplay()
            .orEmpty()
        val selectedDevice = resolveSelectedOutputDevice(connectedOutputs, selectedOutputDeviceId)
        val systemDevice = querySystemMediaOutput(manager, connectedOutputs)
        val estimatedDevice = resolvePriorityOutputDevice(connectedOutputs)
        val predictedDevice = systemDevice ?: selectedDevice ?: estimatedDevice
        val outputStatus = oboeOutputStatus
        val openedDeviceId = outputStatus.openedDeviceId.takeIf { outputStatus.routeConfirmed }
        val openedDevice = connectedOutputs.firstOrNull { it.id == openedDeviceId }
        val routeConfirmed = outputStatus.routeConfirmed
        val outputRouteSource = when {
            routeConfirmed -> OutputRouteSource.CONFIRMADA_OBOE
            systemDevice != null -> OutputRouteSource.CONSULTA_SISTEMA
            selectedDevice != null -> OutputRouteSource.SELECCION_USUARIO
            estimatedDevice != null -> OutputRouteSource.ESTIMADA_PRIORIDAD
            else -> null
        }
        val requestMatchesPreference = outputStatus.requestedDeviceId == selectedOutputDeviceId
        val outputSelectionApplied = requestMatchesPreference && outputStatus.selectionApplied
        val route = if (routeConfirmed) openedDevice?.route ?: AudioRoute.UNKNOWN else predictedDevice?.route ?: AudioRoute.UNKNOWN
        val outputName = if (routeConfirmed) openedDevice?.displayName ?: openedDeviceId?.let { "Salida Oboe ($it)" } else predictedDevice?.displayName
        val outputSelectionMessage = when {
            !outputStatus.streamStarted -> "Oboe aún no confirma un stream de salida abierto; la selección no se da por aplicada."
            !requestMatchesPreference ->
                "La preferencia actual (id $selectedOutputDeviceId) aún no coincide con la solicitud o la salida abierta por Oboe."
            selectedOutputDeviceId != 0 && outputSelectionApplied ->
                "Oboe abrió la salida seleccionada ${selectedDevice?.displayName ?: selectedOutputDeviceId.toString()} (id ${outputStatus.openedDeviceId})."
            selectedOutputDeviceId != 0 && outputStatus.routeConfirmed ->
                "Se solicitó ${selectedDevice?.displayName ?: "el dispositivo id $selectedOutputDeviceId"}, pero Oboe abrió otra salida (id ${outputStatus.openedDeviceId}); se informa como ruta alternativa."
            selectedOutputDeviceId != 0 && selectedDevice == null ->
                "La preferencia seleccionada no está conectada; Oboe todavía no confirma la salida predeterminada de respaldo."
            selectedOutputDeviceId != 0 ->
                "El dispositivo está conectado, pero Oboe aún no confirma que lo haya abierto."
            routeConfirmed ->
                "Oboe abrió la salida predeterminada (id ${outputStatus.openedDeviceId}); esta confirmación solo corresponde al stream de AuraLine."
            else -> "Se solicitó la salida predeterminada; la ruta efectiva de Oboe aún no está confirmada."
        }

        val globalDpCreated = processing != null
        val globalDpEnabled = runCatching { processing?.enabled == true }.getOrDefault(false)
        val globalDpControlled = runCatching { processing?.hasControl() == true }.getOrDefault(false)
        val globalDpActive = globalDpCreated && globalDpEnabled && globalDpControlled
        val globalEqCreated = fallbackEq != null
        val globalEqEnabled = runCatching { fallbackEq?.enabled == true }.getOrDefault(false)
        val globalEqControlled = runCatching { fallbackEq?.hasControl() == true }.getOrDefault(false)
        val globalEqActive = globalEqCreated && globalEqEnabled && globalEqControlled
        val sessionDpActive = sessionMap.values.any { effectAlive(it.dynamicsProcessing) }
        val sessionEqActive = sessionMap.values.any { effectAlive(it.fallbackEq) }

        // Lectura de vuelta del limitador REAL de cada cadena. No se deduce del estado:
        // si el efecto no lo confirma, la UI lo muestra como no confirmado. Se cachea
        // para no consultar el efecto en cada fotograma mientras se arrastra un fader.
        val limiterKey = "${desired.isLimiterEngaged()}:${desired.compressor.limiterCeiling}:" +
            "${desired.outputLimiterCeilingDb}:${sessionMap.size}"
        val now = android.os.SystemClock.uptimeMillis()
        val hasDpChain = processing != null || sessionMap.values.any { it.dynamicsProcessing != null }
        // Si la cadena acaba de crearse, la lectura anterior (sin efecto) quedó vacía:
        // se fuerza una lectura nueva para que el indicador no diga "sin confirmar".
        val forceLimiterRead = lastLimiterReadbacks.isEmpty() && hasDpChain
        if (forceLimiterRead || limiterKey != lastLimiterReadbackKey || now - lastLimiterReadbackAtMs >= 1_000L) {
            val readbacks = buildList {
                readLimiter(processing)?.let(::add)
                sessionMap.values.forEach { node -> readLimiter(node.dynamicsProcessing)?.let(::add) }
            }
            lastLimiterReadbackKey = limiterKey
            lastLimiterReadbackAtMs = now
            lastLimiterReadbacks = readbacks
        }
        val limiterReadbacks = lastLimiterReadbacks
        val limiterChains = limiterReadbacks.count { it.enabled }
        val limiterActive = limiterChains > 0
        val limiterReference = limiterReadbacks.firstOrNull { it.enabled } ?: limiterReadbacks.firstOrNull()
        val limiterThresholdDb = limiterReference?.thresholdDb ?: 0f
        val limiterRatio = limiterReference?.ratio ?: 1f
        val limiterSnapshot = "activo=$limiterActive cadenas=$limiterChains " +
            "techo=${"%.2f".format(limiterThresholdDb)} ratio=${"%.1f".format(limiterRatio)} " +
            "enUso=${limiterReference?.inUse} lecturas=${limiterReadbacks.size}"
        if (lastLimiterLog != limiterSnapshot) {
            lastLimiterLog = limiterSnapshot
            Log.i(TAG, "Limitador leído del efecto: $limiterSnapshot")
        }

        val controlledSessionNodes = sessionMap.values.filter(::sessionHasActiveEffect)
        val hasControlledSession = controlledSessionNodes.isNotEmpty()
        val sessionDetected = sessionMap.isNotEmpty()
        val activePkg = sessionMap.values.firstOrNull { !it.packageName.isNullOrBlank() }?.packageName
        // AudioPlaybackConfiguration no expone el ID de sesión del reproductor, así que
        // la correspondencia no se puede demostrar mediante la API pública disponible.
        val processingConfirmed = false
        // El broadcast identifica quién abrió el efecto, no qué reproductor está activo ahora.
        val playerIdentified = processingConfirmed && !activePkg.isNullOrBlank()
        val effectCreated = globalDpCreated || globalEqCreated || loudnessEnhancer != null || reverb != null || virtualizer != null || sessionMap.values.any {
            it.dynamicsProcessing != null || it.fallbackEq != null || it.loudnessEnhancer != null || it.reverb != null || it.virtualizer != null
        }
        val effectEnabled = globalDpEnabled || globalEqEnabled || effectIsEnabled(loudnessEnhancer) || effectIsEnabled(reverb) || effectIsEnabled(virtualizer) || sessionMap.values.any {
            effectIsEnabled(it.dynamicsProcessing) || effectIsEnabled(it.fallbackEq) || effectIsEnabled(it.loudnessEnhancer) ||
                effectIsEnabled(it.reverb) || effectIsEnabled(it.virtualizer)
        }
        val anyEffectHasControl = globalDpControlled || globalEqControlled || effectHasControl(loudnessEnhancer) ||
            effectHasControl(reverb) || effectHasControl(virtualizer) || sessionMap.values.any(::sessionHasControl)

        val stages = mutableListOf<EffectStage>()
        if (globalDpActive || sessionDpActive) {
            stages.add(EffectStage("DynamicsProcessing", true, if (hasControlledSession) "Cadena por sesión activa" else "Cadena global creada"))
            stages.add(
                EffectStage(
                    "PreEQ",
                    !desired.bypass && (
                        desired.modules.equalizer || hasToneProcessing(desired) ||
                            hasAuxFilterProcessing(desired)
                        ),
                    when {
                        desired.modules.equalizer -> "${desired.numBands.coerceIn(20, 25)} bandas"
                        hasAuxFilterProcessing(desired) -> "Tono + filtros"
                        else -> "Tono paramétrico"
                    }
                )
            )
            stages.add(
                EffectStage(
                    "Filtros auxiliares",
                    !desired.bypass && hasAuxFilterProcessing(desired),
                    "HPF ${if (desired.filters.hpfEnabled) "${desired.filters.hpfCutoffHz.toInt()} Hz" else "off"} · LPF ${if (desired.filters.lpfEnabled) "${desired.filters.lpfCutoffHz.toInt()} Hz" else "off"}"
                )
            )
            stages.add(EffectStage("MBC", desired.modules.compressor && !desired.bypass, "3 bandas"))
            stages.add(
                EffectStage(
                    "Limitador",
                    limiterActive,
                    if (limiterActive) {
                        "Techo ${"%.1f".format(limiterThresholdDb)} dBFS · ${"%.0f".format(limiterRatio)}:1 · $limiterChains cadena(s)"
                    } else {
                        "Sin limitador activo"
                    }
                )
            )
        } else if (globalEqActive || sessionEqActive) {
            stages.add(EffectStage("Equalizer", true, "Modo compatibilidad"))
        } else if (effectCreated) {
            stages.add(EffectStage("DynamicsProcessing", false, "Efecto creado sin control confirmado"))
        }
        val globalPreampActive = effectAlive(loudnessEnhancer)
        val sessionPreampActive = sessionMap.values.any { effectAlive(it.loudnessEnhancer) }
        if (globalPreampActive || sessionPreampActive) {
            val detail = when {
                globalPreampActive && sessionPreampActive -> "Preamp/headroom aplicado por cadena"
                globalPreampActive -> "Preamp/headroom global aplicado una vez"
                else -> "Preamp/headroom aplicado por sesión"
            }
            stages.add(EffectStage("LoudnessEnhancer", true, detail))
        }

        val reverbActive = effectAlive(reverb) || sessionMap.values.any { effectAlive(it.reverb) }
        if (reverbActive) stages.add(EffectStage("Reverb", true, "Reverberación activa"))
        val virtualizerActive = effectAlive(virtualizer) || sessionMap.values.any { effectAlive(it.virtualizer) }
        if (virtualizerActive) stages.add(EffectStage("Virtualizer", true, "Expansión estéreo"))

        val sessions = sessionMap.values.map { node ->
            val ownerLabel = node.packageName?.let(::friendlyPackageName) ?: "Sesión ${node.sessionId}"
            AudioSession(id = node.sessionId, owner = ownerLabel, global = false)
        }

        val processingState: AudioProcessingState
        val stateDescription: String
        val confirmationNote: String

        if (!desired.motorEnabled) {
            processingState = AudioProcessingState.AVAILABLE_NO_SESSION
            stateDescription = "El motor de audio está apagado. Enciéndelo en la barra superior."
            confirmationNote = "Sin motor activo no hay procesamiento."
        } else if (processingConfirmed) {
            val primary = sessions.first()
            processingState = AudioProcessingState.PROCESSING_AUDIO
            stateDescription = "Sesión controlada: ${primary.owner} (Sesión ${primary.id}) hacia ${routeLabel(route, outputRouteSource)}. Confirmación por API: no es prueba acústica."
            confirmationNote = "Confirmado por ID de sesión coincidente, reproducción activa y efecto habilitado con control."
        } else if (hasControlledSession) {
            val primary = sessions.first()
            processingState = AudioProcessingState.SESSION_CONTROLLED
            stateDescription = "Sesión detectada y efecto controlado: ${primary.owner} (Sesión ${primary.id}); Android no expone un vínculo público con el reproductor activo, así que no se confirma que procese esa reproducción."
            confirmationNote = "La sesión está detectada, pero no se puede demostrar su correspondencia con el reproductor que genera el audio."
        } else if (sessionDetected) {
            processingState = AudioProcessingState.SESSION_DETECTED_UNVERIFIED
            stateDescription = "Sesión de efecto detectada${activePkg?.let { " abierta por ${friendlyPackageName(it)}" } ?: ""}, pero el efecto no tiene control confirmado y no se puede validar que haya reproducción activa."
            confirmationNote = "El emisor del broadcast no demuestra que esa aplicación esté reproduciendo audio ahora."
        } else if (globalDpActive || globalEqActive) {
            val isSamsung = Build.MANUFACTURER.contains("samsung", ignoreCase = true)
            processingState = if (isSamsung) AudioProcessingState.LIMITED_COMPATIBILITY else AudioProcessingState.AVAILABLE_NO_SESSION
            stateDescription = if (isSamsung) {
                "Efecto global creado en Samsung/One UI. Puede no afectar a reproductores externos hasta que abran una sesión compatible."
            } else {
                "Efecto global creado. Sin sesión de reproductor externa detectada; el procesamiento externo no está confirmado."
            }
            confirmationNote = "Efecto global creado/enabled; no se muestra como procesamiento externo confirmado."
        } else if (lastError != null) {
            processingState = AudioProcessingState.PROCESSING_ERROR
            stateDescription = "Error de procesamiento: $lastError"
            confirmationNote = "Hay un error reportado por la cadena de audio."
        } else {
            processingState = AudioProcessingState.AVAILABLE_NO_SESSION
            stateDescription = "Motor preparado. Esperando sesión de audio de un reproductor compatible."
            confirmationNote = "Sin sesión detectada."
        }

        _status.value = EngineStatus(
            running = desired.motorEnabled,
            globalScope = desired.motorEnabled && !hasControlledSession,
            route = route,
            sampleRateHz = sampleRate,
            outputName = outputName,
            channels = 2,
            stages = stages,
            sessions = sessions,
            processingState = processingState,
            stateDescription = stateDescription,
            activePackageName = activePkg.takeIf { processingConfirmed },
            lastError = lastError,
            outputRouteConfirmed = routeConfirmed,
            activeOutputDeviceId = openedDeviceId,
            selectedOutputDeviceId = selectedOutputDeviceId,
            selectedOutputDeviceName = selectedDevice?.displayName ?: if (selectedOutputDeviceId == 0) "Predeterminada del sistema" else null,
            connectedOutputDeviceIds = connectedOutputs.map { it.id },
            requestedOutputDeviceId = outputStatus.requestedDeviceId,
            predictedOutputDeviceId = openedDeviceId ?: predictedDevice?.id,
            outputRouteSource = outputRouteSource,
            openedOutputDeviceId = outputStatus.openedDeviceId,
            outputSelectionApplied = outputSelectionApplied,
            outputSelectionMessage = outputSelectionMessage,
            effectCreated = effectCreated,
            effectEnabled = effectEnabled,
            effectHasControl = anyEffectHasControl,
            sessionDetected = sessionDetected,
            playerIdentified = playerIdentified,
            processingConfirmed = processingConfirmed,
            confirmationNote = confirmationNote,
            limiterActive = limiterActive,
            limiterThresholdDb = limiterThresholdDb,
            limiterRatio = limiterRatio,
            limiterChains = limiterChains
        )
    }

    private fun routeLabel(route: AudioRoute, source: OutputRouteSource?): String = when (source) {
        OutputRouteSource.CONFIRMADA_OBOE -> route.label
        OutputRouteSource.CONSULTA_SISTEMA -> "${route.label} (consulta del sistema)"
        OutputRouteSource.ESTIMADA_PRIORIDAD,
        OutputRouteSource.SELECCION_USUARIO -> "${route.label} (preferencia estimada)"
        null -> route.label
    }

    private fun querySystemMediaOutput(
        manager: AudioManager?,
        connectedOutputs: List<AudioOutputDevice>
    ): AudioOutputDevice? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || manager == null) return null
        val mediaAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val routedDevices = runCatching { manager.getAudioDevicesForAttributes(mediaAttributes) }
            .getOrNull()
            .orEmpty()
        return routedDevices.firstNotNullOfOrNull { routed ->
            connectedOutputs.firstOrNull { it.id == routed.id }
        }
    }

    private fun friendlyPackageName(pkg: String): String = when {
        pkg.contains("spotify", ignoreCase = true) -> "Spotify"
        pkg.contains("youtube.music", ignoreCase = true) || pkg.contains("youtube", ignoreCase = true) -> "YouTube Music"
        pkg.contains("poweramp", ignoreCase = true) -> "Poweramp"
        pkg.contains("deezer", ignoreCase = true) -> "Deezer"
        pkg.contains("vlc", ignoreCase = true) -> "VLC"
        pkg.contains("musicolet", ignoreCase = true) -> "Musicolet"
        pkg.isBlank() -> "Reproductor"
        else -> pkg.substringAfterLast('.')
    }


    private fun registerDeviceCallback(context: Context) {
        if (deviceCallback != null) return
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                reapplySoon()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                reapplySoon()
            }
        }
        deviceCallback = callback
        runCatching {
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        }
    }

    /** Al cambiar de salida el sistema puede reconfigurar la mezcla: se reengancha la cadena. */
    private fun reapplySoon() {
        executor.execute {
            if (desired.motorEnabled) {
                // Durante la conexión/desconexión Bluetooth o cambio de códec A2DP (SBC/AAC/LDAC),
                // la frecuencia de muestreo de la salida puede cambiar (p.ej. de 48kHz a 44.1kHz o 96kHz).
                // Si la frecuencia cambió o el efecto perdió control, reconstruimos la cadena limpia.
                val manager = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val newRate = manager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 0
                if (newRate > 0 && _status.value.sampleRateHz > 0 && newRate != _status.value.sampleRateHz) {
                    Log.i(TAG, "Cambio de frecuencia de salida detectado (${_status.value.sampleRateHz} -> $newRate Hz). Reconstruyendo DSP.")
                    releaseEffect(processing)
                    processing = null
                    processingBandCount = 0
                }
                runCatching { applyEngine(desired) }
            }
            publish()
        }
    }

    private fun isBluetoothType(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
               type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
               type == 26 || // AudioDeviceInfo.TYPE_BLE_HEADSET (API 31+)
               type == 27 || // AudioDeviceInfo.TYPE_BLE_SPEAKER (API 31+)
               type == 30 || // AudioDeviceInfo.TYPE_BLE_BROADCAST (API 33+)
               type == 23    // AudioDeviceInfo.TYPE_HEARING_AID (API 28+)
    }

    private fun deviceDisplayName(device: AudioDeviceInfo): String {
        val raw = device.productName?.toString()?.trim().orEmpty()
        if (raw.isNotEmpty()) return raw
        return deviceTypeLabel(device.type)
    }

    private fun deviceTypeLabel(type: Int): String = when {
        type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Altavoz del teléfono"
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Auriculares con cable"
        type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            type == AudioDeviceInfo.TYPE_USB_ACCESSORY -> "Audio USB"
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP"
        type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth SCO"
        type == 26 -> "Bluetooth LE"
        type == 27 -> "Altavoz Bluetooth LE"
        type == 30 -> "Difusión Bluetooth LE"
        type == 23 -> "Audífono"
        type == AudioDeviceInfo.TYPE_HDMI || type == AudioDeviceInfo.TYPE_HDMI_ARC || type == AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI"
        else -> "Salida de audio"
    }


    private fun routeOf(device: AudioDeviceInfo): AudioRoute = when {
        device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            device.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            device.type == AudioDeviceInfo.TYPE_USB_ACCESSORY -> AudioRoute.USB
        isBluetoothType(device.type) -> AudioRoute.BLUETOOTH
        device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> AudioRoute.WIRED_HEADSET
        device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRoute.SPEAKER
        else -> AudioRoute.UNKNOWN
    }
}
