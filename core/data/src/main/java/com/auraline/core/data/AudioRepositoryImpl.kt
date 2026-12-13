package com.auraline.core.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.Settings
import android.media.AudioManager
import android.util.Log
import com.auraline.core.audio.AuraLineEngine
import com.auraline.core.domain.AudioCheckResult
import com.auraline.core.domain.AudioOutputDevice
import com.auraline.core.domain.AudioRoute
import com.auraline.core.domain.AudioRepository
import com.auraline.core.domain.AppSettings
import com.auraline.core.domain.AppTheme
import com.auraline.core.domain.CompressorParams
import com.auraline.core.domain.FactoryPresets
import com.auraline.core.domain.EngineStatus
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.EqFilters
import com.auraline.core.domain.GateParams
import com.auraline.core.domain.ModuleState
import com.auraline.core.domain.OutputAcousticProfiles
import com.auraline.core.domain.OutputDeviceKind
import com.auraline.core.domain.OutputRouteSource
import com.auraline.core.domain.PendingDeviceKindPrompt
import com.auraline.core.domain.UsageProfiles
import com.auraline.core.domain.ReverbParams
import com.auraline.core.domain.ReverbPresets
import com.auraline.core.domain.StereoControls
import com.auraline.core.domain.SUB_BOOST_MAX_DB
import com.auraline.core.domain.ToneControls
import com.auraline.core.domain.ToneParametricBand
import com.auraline.core.domain.VolumeControls
import com.auraline.core.domain.bandCenterHz
import com.auraline.core.domain.bandProbeHz
import com.auraline.core.domain.clampBandGainDb
import com.auraline.core.domain.clampGateRatio
import com.auraline.core.domain.clampGateThresholdDb
import com.auraline.core.domain.clampMakeupDb
import com.auraline.core.domain.clampLimiterCeilingDb
import com.auraline.core.domain.clampPreampDb
import com.auraline.core.domain.clampRatio
import com.auraline.core.domain.clampReleaseMs
import com.auraline.core.domain.clampAttackMs
import com.auraline.core.domain.clampReverbMix
import com.auraline.core.domain.clampStereoExpansion
import com.auraline.core.domain.clampHpfHz
import com.auraline.core.domain.clampLpfHz
import com.auraline.core.domain.clampShelfDb
import com.auraline.core.domain.clampSubCutoffHz
import com.auraline.core.domain.clampThresholdDb
import com.auraline.core.domain.clampToneDb
import com.auraline.core.domain.clampTrebleCrossHz
import com.auraline.core.domain.clampBassCrossHz
import com.auraline.core.domain.isLimiterEngaged
import com.auraline.core.domain.toneBoostMarginFor
import com.auraline.core.domain.focusFor
import com.auraline.core.domain.generateEqualizerBands
import com.auraline.core.domain.defaultToneParametricBands
import com.auraline.core.domain.requiresOutputDeviceKindPrompt
import com.auraline.core.domain.suggestedOutputDeviceKind
import com.auraline.core.domain.withFactoryPreset
import com.auraline.core.domain.resetAllBandValues
import com.auraline.core.domain.resetBandValue
import com.auraline.core.domain.resolveFocus
import com.auraline.core.domain.resolveActiveProfileDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

class AudioRepositoryImpl(context: Context) : AudioRepository {

    private val appContext = context.applicationContext

    private val statePrefs: SharedPreferences =
        appContext.getSharedPreferences("auraline_state", Context.MODE_PRIVATE)
    private val settingsPrefs: SharedPreferences =
        appContext.getSharedPreferences("auraline_settings", Context.MODE_PRIVATE)
    private val presetsPrefs: SharedPreferences =
        appContext.getSharedPreferences("auraline_presets", Context.MODE_PRIVATE)
    private val profilesPrefs: SharedPreferences =
        appContext.getSharedPreferences("auraline_profiles", Context.MODE_PRIVATE)
    private val deviceProfileStore = DeviceProfileStore(profilesPrefs)

    private val runner = AudioCheckRunner(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(EqualizerState())
    override val stateFlow: StateFlow<EqualizerState> = _state.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    override val settingsFlow: StateFlow<AppSettings> = _settings.asStateFlow()

    override val engineStatus: StateFlow<EngineStatus> = AuraLineEngine.status

    private val _outputDevices = MutableStateFlow<List<AudioOutputDevice>>(emptyList())
    override val outputDevices: StateFlow<List<AudioOutputDevice>> = _outputDevices.asStateFlow()

    private val _pendingDeviceKindPrompt = MutableStateFlow<PendingDeviceKindPrompt?>(null)
    override val pendingDeviceKindPrompt: StateFlow<PendingDeviceKindPrompt?> = _pendingDeviceKindPrompt.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    override val notices: SharedFlow<String> = _notices.asSharedFlow()

    private fun notifyBehavior(message: String) {
        Log.i(TAG, message)
        _notices.tryEmit(message)
    }

    private var currentProfileDeviceKey: String? = null
    private var lastRuntimeLogKey: String? = null

    /**
     * Los botones físicos de volumen no tocan nuestro estado: hay que escuchar el ajuste
     * del sistema para que la barra de la app refleje el volumen real.
     */
    private val volumeObserverThread = HandlerThread("AuraLineVolumeObserver").apply { start() }
    private val volumeObserverHandler = Handler(volumeObserverThread.looper)
    private val syncVolumeTaskRunnable = Runnable { syncVolumeFromSystem() }

    private val volumeObserver = object : ContentObserver(volumeObserverHandler) {
        override fun onChange(selfChange: Boolean) {
            super.onChange(selfChange)
            volumeObserverHandler.removeCallbacks(syncVolumeTaskRunnable)
            volumeObserverHandler.postDelayed(syncVolumeTaskRunnable, 35L)
        }
    }

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == "android.media.VOLUME_CHANGED_ACTION" || action == "android.media.STREAM_MUTE_CHANGED_ACTION") {
                volumeObserverHandler.removeCallbacks(syncVolumeTaskRunnable)
                volumeObserverHandler.postDelayed(syncVolumeTaskRunnable, 35L)
            }
        }
    }

    init {
        migrateLegacyPresets()
        migrateCompressorCalibration()
        val loadedSettings = loadSettings()
        _settings.value = loadedSettings
        val loadedState = syncVolumeFromSystem(loadState())
        _state.value = loadedState

        AuraLineEngine.initialize(appContext)
        AuraLineEngine.setSelectedOutputDevice(loadedSettings.selectedOutputDeviceId)
        refreshOutputDevices()
        applyRuntime(loadedState)

        runCatching {
            appContext.contentResolver.registerContentObserver(
                Settings.System.getUriFor("volume_music"),
                false,
                volumeObserver
            )
        }

        runCatching {
            val filter = IntentFilter().apply {
                addAction("android.media.VOLUME_CHANGED_ACTION")
                addAction("android.media.STREAM_MUTE_CHANGED_ACTION")
            }
            if (Build.VERSION.SDK_INT >= 33) {
                appContext.registerReceiver(volumeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appContext.registerReceiver(volumeReceiver, filter)
            }
        }

        scope.launch {
            AuraLineEngine.status.collect { status ->
                refreshOutputDevices(status)
                updateActiveProfileDevice(status)
            }
        }
    }


    /** Los preajustes antiguos se guardaban en texto plano y ya no se pueden restaurar. */
    private fun migrateLegacyPresets() {
        val editor = presetsPrefs.edit()
        var changed = false
        presetsPrefs.all.forEach { (key, value) ->
            val text = value as? String
            if (text == null || !text.trimStart().startsWith("{")) {
                editor.remove(key)
                changed = true
            }
        }
        if (changed) editor.apply()
    }

    /**
     * La calibración antigua del compresor (-28/4/3 y el preset «estudio» -24/3.5/4) comprimía
     * toda la música y hacía que el volumen cayera al activar los efectos. Solo se migran los
     * valores que coinciden exactamente con esos presets de fábrica; una curva personalizada
     * del usuario no se toca.
     */
    private fun migrateCompressorCalibration() {
        if (statePrefs.getBoolean(KEY_COMPRESSOR_CALIBRATION, false)) return
        val threshold = statePrefs.getFloat("state_comp_threshold", Float.NaN)
        val ratio = statePrefs.getFloat("state_comp_ratio", Float.NaN)
        val makeup = statePrefs.getFloat("state_comp_makeup", Float.NaN)
        val legacy = listOf(
            Triple(-28f, 4f, 3f),
            Triple(-24f, 3.5f, 4f),
            Triple(-18f, 3f, 0f)
        ).any { (t, r, m) ->
            abs(threshold - t) < 0.05f && abs(ratio - r) < 0.05f && abs(makeup - m) < 0.05f
        }
        val editor = statePrefs.edit()
        if (legacy) {
            val defaults = CompressorParams()
            editor.putFloat("state_comp_threshold", defaults.threshold)
                .putFloat("state_comp_ratio", defaults.ratio)
                .putFloat("state_comp_attack", defaults.attackMs)
                .putFloat("state_comp_release", defaults.releaseMs)
                .putFloat("state_comp_makeup", defaults.makeupGain)
                .putFloat("state_comp_ceiling", defaults.limiterCeiling)
            Log.i(TAG, "Calibración de compresor heredada migrada a valores moderados")
        }
        editor.putBoolean(KEY_COMPRESSOR_CALIBRATION, true).apply()
    }

    // --- lectura / escritura de estado -------------------------------------

    override fun getState(): EqualizerState = _state.value

    override fun getSettings(): AppSettings = _settings.value

    override fun saveState(state: EqualizerState) {
        // Tiempo real: actualizar UI + motor de audio al instante...
        applyRuntime(state)
        // ...y persistir a disco agrupado, fuera del hilo caliente (no frena el arrastre de faders).
        schedulePersist()
    }

    private val persistScheduled = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Hilo único: serializa las escrituras a disco para que nunca se reordenen. */
    private val persistExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "auraline-persist").apply { isDaemon = true }
    }

    /**
     * Persistencia agrupada: ráfagas de cambios (arrastrar un fader genera cientos de eventos
     * por segundo) se colapsan en una sola escritura con el último estado, en segundo plano.
     */
    private fun schedulePersist() {
        if (!persistScheduled.compareAndSet(false, true)) return
        persistExecutor.execute {
            persistScheduled.set(false)
            runCatching { persistState(_state.value) }
        }
    }

    override fun saveSettings(settings: AppSettings) {
        val profilesWereEnabled = _settings.value.profilesByOutput
        _settings.value = settings
        settingsPrefs.edit()
            .putInt("num_bands", settings.numBands)
            .putFloat("gain_range", settings.gainRangeDb)
            .putString("motor_mode", settings.motorMode)
            .putBoolean("auto_start", settings.autoStart)
            .putBoolean("haptic", settings.hapticFeedback)
            .putBoolean("show_values", settings.showValues)
            .putString("spectrum", settings.spectrumAnalyzer)
            .putBoolean("profiles", settings.profilesByOutput)
            .putBoolean("auto_check", settings.autoCheck)
            .putString("usage_profile", settings.usageProfile)
            .putString("language", settings.language)
            .putString("palette_key", settings.theme.paletteKey)
            .putInt("accent_color", settings.theme.accentColor)
            .putBoolean("theme_dark", settings.theme.isDark)
            .putBoolean("theme_follow", settings.theme.followSystem)
            .putBoolean("high_contrast", settings.theme.highContrast)
            .putBoolean("capture_mode", settings.captureMode)
            .putInt("selected_output_device_id", settings.selectedOutputDeviceId)
            .putInt("glass_intensity", settings.glassIntensity.coerceIn(0, 100))
            .putBoolean("reactive_backdrop", settings.reactiveBackdrop)
            .putBoolean("has_completed_tour", settings.hasCompletedTour)
            .apply()
        AuraLineEngine.setSelectedOutputDevice(settings.selectedOutputDeviceId)
        refreshOutputDevices()
        val profilesJustEnabled = !profilesWereEnabled && settings.profilesByOutput
        if (profilesJustEnabled) {
            // Al reactivar los perfiles se vuelve a resolver la salida activa y se carga
            // su curva guardada (updateActiveProfileDevice se encarga y avisa).
            currentProfileDeviceKey = null
        } else if (profilesWereEnabled && !settings.profilesByOutput) {
            notifyBehavior("Perfiles por salida desactivados: una sola curva para todas las salidas.")
            Log.i(TAG, "Perfiles por salida OFF: se conserva la curva actual como curva global")
        }
        updateActiveProfileDevice(AuraLineEngine.status.value)
        applyRuntime(_state.value)
    }

    private fun applyRuntime(state: EqualizerState) {
        val assignedKind = currentProfileDeviceKey?.let(::kindForDevice)
        val kind = assignedKind ?: OutputDeviceKind.UNKNOWN
        val acousticProfile = OutputAcousticProfiles.forKind(kind)
        val effectiveState = state.copy(
            outputExtraHeadroomDb = acousticProfile.extraHeadroomDb,
            outputLimiterCeilingDb = acousticProfile.limiterCeilingDb
        )
        val runtimeKey = "$kind:${acousticProfile.limiterCeilingDb}:" +
            "${state.autoPreamp}:${state.modules.limiter}:${effectiveState.isLimiterEngaged()}"
        if (runtimeKey != lastRuntimeLogKey) {
            lastRuntimeLogKey = runtimeKey
            Log.i(
                TAG,
                "Runtime: kind=$kind limiterCeiling=${acousticProfile.limiterCeilingDb} " +
                    "autoProtección=${state.autoPreamp} limitadorManual=${state.modules.limiter} " +
                    "limitadorArmado=${effectiveState.isLimiterEngaged()}"
            )
        }
        _state.value = effectiveState
        AuraLineEngine.setState(effectiveState)
    }

    private fun persistState(state: EqualizerState) {
        statePrefs.edit()
            .putInt("state_num_bands", state.numBands)
            .putFloat("state_preamp", state.preampDb)
            .putBoolean("state_motor", state.motorEnabled)
            .putBoolean("state_effects", state.effectsEnabled)
            .putBoolean("state_auto_preamp", state.autoPreamp)
            .putInt("state_route", state.selectedRoute)
            .putString("state_preset", state.presetName)
            .putFloat("state_sub", state.tone.subDb)
            .putFloat("state_bass", state.tone.bassDb)
            .putFloat("state_treble", state.tone.trebleDb)
            .putFloat("state_mid", state.tone.midDb)
            .putFloat("state_bass_hz", state.tone.bassFrequencyHz)
            .putFloat("state_treble_hz", state.tone.trebleFrequencyHz)
            .putFloat("state_sub_cutoff", state.tone.subCutoffHz)
            .putBoolean("state_hpf_enabled", state.filters.hpfEnabled)
            .putFloat("state_hpf_cutoff", state.filters.hpfCutoffHz)
            .putBoolean("state_lpf_enabled", state.filters.lpfEnabled)
            .putFloat("state_lpf_cutoff", state.filters.lpfCutoffHz)
            .putBoolean("state_low_shelf_enabled", state.filters.lowShelfEnabled)
            .putFloat("state_low_shelf_hz", state.filters.lowShelfHz)
            .putFloat("state_low_shelf_gain", state.filters.lowShelfGainDb)
            .putBoolean("state_high_shelf_enabled", state.filters.highShelfEnabled)
            .putFloat("state_high_shelf_hz", state.filters.highShelfHz)
            .putFloat("state_high_shelf_gain", state.filters.highShelfGainDb)
            .putFloat("state_balance", state.stereo.balance)
            .putFloat("state_expansion", state.stereo.expansion)
            .putFloat("state_volume", state.volume.percent)
            .putFloat("state_reverb_decay", state.reverb.decay)
            .putFloat("state_reverb_mix", state.reverb.mix)
            .putFloat("state_reverb_damping", state.reverb.damping)
            .putFloat("state_reverb_size", state.reverb.size)
            .putFloat("state_comp_threshold", state.compressor.threshold)
            .putFloat("state_comp_ratio", state.compressor.ratio)
            .putFloat("state_comp_attack", state.compressor.attackMs)
            .putFloat("state_comp_release", state.compressor.releaseMs)
            .putFloat("state_comp_makeup", state.compressor.makeupGain)
            .putFloat("state_comp_ceiling", state.compressor.limiterCeiling)
            .putFloat("state_reverb_filter", state.reverb.filter)
            .putFloat("state_reverb_predelay", state.reverb.preDelay)
            .putFloat("state_reverb_predelay_mix", state.reverb.predelayMix)
            .putFloat("gate_threshold", state.gate.thresholdDb)
            .putFloat("gate_ratio", state.gate.ratio)
            .putBoolean("module_eq", state.modules.equalizer)
            .putBoolean("module_gate", state.modules.gate)
            .putBoolean("module_comp", state.modules.compressor)
            .putBoolean("module_limiter", state.modules.limiter)
            .putBoolean("module_reverb", state.modules.reverb)
            .putBoolean("module_width", state.modules.width)
            .putString("state_bands", state.bands.joinToString(",") { "${it.frequencyHz}:${it.gainDb}" })
            .putString("state_tone_bands", toneBandsToJson(state.tone.bands).toString())
            .apply()
        if (_settings.value.profilesByOutput) {
            currentProfileDeviceKey?.let { saveDeviceProfile(it, state) }
        }
    }

    private fun loadSettings(): AppSettings {
        val p = settingsPrefs
        return AppSettings(
            numBands = p.getInt("num_bands", 25).coerceIn(20, 25),
            gainRangeDb = p.getFloat("gain_range", 12f),
            motorMode = p.getString("motor_mode", "automatic") ?: "automatic",
            autoStart = p.getBoolean("auto_start", false),
            hapticFeedback = p.getBoolean("haptic", true),
            showValues = p.getBoolean("show_values", true),
            spectrumAnalyzer = p.getString("spectrum", "off") ?: "off",
            profilesByOutput = p.getBoolean("profiles", true),
            autoCheck = p.getBoolean("auto_check", false),
            usageProfile = p.getString("usage_profile", "") ?: "",
            language = p.getString("language", "system") ?: "system",
            theme = AppTheme(
                paletteKey = p.getString("palette_key", "cuadruple_dinamico") ?: "cuadruple_dinamico",
                accentColor = p.getInt("accent_color", 0xFF3DA5FF.toInt()),
                isDark = p.getBoolean("theme_dark", true),
                followSystem = p.getBoolean("theme_follow", true),
                highContrast = p.getBoolean("high_contrast", false)
            ),
            captureMode = p.getBoolean("capture_mode", false),
            selectedOutputDeviceId = p.getInt("selected_output_device_id", 0),
            glassIntensity = p.getInt("glass_intensity", 70).coerceIn(0, 100),
            reactiveBackdrop = p.getBoolean("reactive_backdrop", true),
            hasCompletedTour = p.getBoolean("has_completed_tour", false)
        )
    }

    private fun loadState(): EqualizerState {
        val p = statePrefs
        val compressorDefaults = CompressorParams()
        val numBands = p.getInt("state_num_bands", 25).coerceIn(20, 25)
        val defaults = generateEqualizerBands(numBands)
        // Acepta el formato muy antiguo ("g,g,g") y el actual ("f:g,f:g"). Al cambiar a la rejilla
        // canónica de centros, la ganancia de cada banda antigua se conserva en la banda nueva más
        // próxima en frecuencia.
        val tokens = (p.getString("state_bands", "") ?: "")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val bands = when {
            tokens.isEmpty() -> defaults
            tokens.any { ':' !in it } -> {
                val gains = tokens.mapNotNull { it.substringAfterLast(':').toFloatOrNull() }
                defaults.mapIndexed { index, band -> band.copy(gainDb = gains.getOrElse(index) { 0f }) }
            }
            else -> {
                val entries = tokens.mapNotNull { token ->
                    val f = token.substringBefore(':').toFloatOrNull()
                    val g = token.substringAfterLast(':').toFloatOrNull()
                    if (f != null && g != null) f to g else null
                }
                defaults.map { band ->
                    val nearest = entries.minByOrNull { kotlin.math.abs(it.first - band.frequencyHz) }
                    band.copy(gainDb = nearest?.second ?: 0f)
                }
            }
        }

        return EqualizerState(
            numBands = numBands,
            gainRangeDb = _settings.value.gainRangeDb,
            preampDb = p.getFloat("state_preamp", 0f),
            bands = bands,
            motorEnabled = p.getBoolean("state_motor", false),
            effectsEnabled = p.getBoolean("state_effects", false),
            autoPreamp = p.getBoolean("state_auto_preamp", false),
            selectedRoute = p.getInt("state_route", 0),
            presetName = p.getString("state_preset", "Plano") ?: "Plano",
            toneBoostMarginDb = toneBoostMarginFor(_settings.value.usageProfile),
            tone = loadToneControls(p),
            filters = EqFilters(
                hpfEnabled = p.getBoolean("state_hpf_enabled", true),
                hpfCutoffHz = p.getFloat("state_hpf_cutoff", 20f).coerceIn(5f, 500f),
                lpfEnabled = p.getBoolean("state_lpf_enabled", false),
                lpfCutoffHz = p.getFloat("state_lpf_cutoff", 18000f).coerceIn(4_000f, 24_000f),
                lowShelfEnabled = p.getBoolean("state_low_shelf_enabled", true),
                lowShelfHz = p.getFloat("state_low_shelf_hz", 100f).coerceIn(20f, 1_000f),
                lowShelfGainDb = p.getFloat("state_low_shelf_gain", 0f).coerceIn(-15f, 15f),
                highShelfEnabled = p.getBoolean("state_high_shelf_enabled", true),
                highShelfHz = p.getFloat("state_high_shelf_hz", 12000f).coerceIn(1_000f, 20_000f),
                highShelfGainDb = p.getFloat("state_high_shelf_gain", 0f).coerceIn(-15f, 15f)
            ),
            stereo = StereoControls(
                balance = p.getFloat("state_balance", 0f),
                expansion = p.getFloat("state_expansion", 1f)
            ),
            volume = VolumeControls(percent = p.getFloat("state_volume", 100f)),
            reverb = sanitize(ReverbParams(
                decay = p.getFloat("state_reverb_decay", 0.5f),
                mix = p.getFloat("state_reverb_mix", 0.25f),
                damping = p.getFloat("state_reverb_damping", 0.5f),
                size = p.getFloat("state_reverb_size", 0.5f),
                filter = p.getFloat("state_reverb_filter", 0.5f),
                preDelay = p.getFloat("state_reverb_predelay", 0f),
                predelayMix = p.getFloat("state_reverb_predelay_mix", 0.5f)
            )),
            gate = GateParams(
                thresholdDb = p.getFloat("gate_threshold", -60f),
                ratio = p.getFloat("gate_ratio", 2f)
            ),
            modules = ModuleState(
                equalizer = p.getBoolean("module_eq", true),
                gate = p.getBoolean("module_gate", true),
                compressor = p.getBoolean("module_comp", true),
                limiter = p.getBoolean("module_limiter", false),
                reverb = p.getBoolean("module_reverb", true),
                width = p.getBoolean("module_width", true)
            ),
            compressor = sanitize(CompressorParams(
                threshold = p.getFloat("state_comp_threshold", compressorDefaults.threshold),
                ratio = p.getFloat("state_comp_ratio", compressorDefaults.ratio),
                attackMs = p.getFloat("state_comp_attack", compressorDefaults.attackMs),
                releaseMs = p.getFloat("state_comp_release", compressorDefaults.releaseMs),
                makeupGain = p.getFloat("state_comp_makeup", compressorDefaults.makeupGain),
                limiterCeiling = p.getFloat("state_comp_ceiling", compressorDefaults.limiterCeiling)
            ))
        )
    }

    private fun syncVolumeFromSystem(state: EqualizerState): EqualizerState {
        if (!state.volume.linkedToSystem) return state
        val percent = readSystemVolumePercent() ?: return state
        return state.copy(volume = state.volume.copy(percent = percent))
    }

    /** Actualiza el estado cuando el volumen cambia desde fuera de la app. */
    private fun syncVolumeFromSystem() {
        val current = _state.value
        if (!current.volume.linkedToSystem) return
        val percent = readSystemVolumePercent() ?: return
        if (kotlin.math.abs(percent - current.volume.percent) < 0.5f) return
        _state.value = current.copy(volume = current.volume.copy(percent = percent))
        statePrefs.edit().putFloat("state_volume", percent).apply()
    }

    private fun readSystemVolumePercent(): Float? = try {
        val manager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        manager.getStreamVolume(AudioManager.STREAM_MUSIC) * 100f / max
    } catch (_: Throwable) {
        null
    }

    // --- ajustes individuales ----------------------------------------------

    override fun toggleMotor(enabled: Boolean) = saveState(_state.value.copy(motorEnabled = enabled))

    override fun setEffectsEnabled(enabled: Boolean) = saveState(_state.value.copy(effectsEnabled = enabled))

    override fun setPreamp(db: Float) = saveState(_state.value.copy(preampDb = clampPreampDb(db)))

    override fun setHpf(enabled: Boolean, cutoffHz: Float) {
        val current = _state.value
        saveState(
            current.copy(
                filters = current.filters.copy(
                    hpfEnabled = enabled,
                    hpfCutoffHz = clampHpfHz(cutoffHz)
                ),
                presetName = "Personalizado"
            )
        )
    }

    override fun setLpf(enabled: Boolean, cutoffHz: Float) {
        val current = _state.value
        saveState(
            current.copy(
                filters = current.filters.copy(
                    lpfEnabled = enabled,
                    lpfCutoffHz = clampLpfHz(cutoffHz)
                ),
                presetName = "Personalizado"
            )
        )
    }

    override fun setLowShelf(enabled: Boolean, gainDb: Float) {
        val current = _state.value
        saveState(
            current.copy(
                filters = current.filters.copy(
                    lowShelfEnabled = enabled,
                    lowShelfGainDb = clampShelfDb(kotlin.math.round(gainDb * 10f) / 10f)
                ),
                presetName = "Personalizado"
            )
        )
    }

    override fun setHighShelf(enabled: Boolean, gainDb: Float) {
        val current = _state.value
        saveState(
            current.copy(
                filters = current.filters.copy(
                    highShelfEnabled = enabled,
                    highShelfGainDb = clampShelfDb(kotlin.math.round(gainDb * 10f) / 10f)
                ),
                presetName = "Personalizado"
            )
        )
    }

    override fun resetEqFilters() {
        saveState(_state.value.copy(filters = EqFilters(), presetName = "Personalizado"))
    }

    override fun setBandGain(bandId: Int, gainDb: Float) {
        val current = _state.value
        val baseBands = current.bands.ifEmpty { generateEqualizerBands(current.numBands) }
        val bands = baseBands.map { band ->
            if (band.id == bandId) band.copy(gainDb = clampBandGainDb(gainDb, current.gainRangeDb)) else band
        }
        saveState(current.copy(bands = bands, presetName = "Personalizado"))
    }

    override fun setBandEnabled(bandId: Int, enabled: Boolean) {
        val current = _state.value
        val baseBands = current.bands.ifEmpty { generateEqualizerBands(current.numBands) }
        val bands = baseBands.map { band ->
            if (band.id == bandId) band.copy(enabled = enabled) else band
        }
        saveState(current.copy(bands = bands, presetName = "Personalizado"))
    }

    override fun setBandGroupGainOffset(region: com.auraline.core.domain.AcousticRegion, deltaDb: Float) {
        val current = _state.value
        val limit = current.gainRangeDb.coerceIn(6f, 36f)
        val baseBands = current.bands.ifEmpty { generateEqualizerBands(current.numBands) }
        val bands = baseBands.map { band ->
            if (com.auraline.core.domain.getAcousticRegionFor(band.frequencyHz) == region) {
                band.copy(gainDb = clampBandGainDb(band.gainDb + deltaDb, limit))
            } else {
                band
            }
        }
        saveState(current.copy(bands = bands, presetName = "Personalizado"))
    }

    override fun resetBand(bandId: Int) {
        saveState(_state.value.resetBandValue(bandId))
    }

    override fun resetAllBands() {
        saveState(_state.value.resetAllBandValues())
    }

    override fun resetBandGroup(region: com.auraline.core.domain.AcousticRegion) {
        val current = _state.value
        val baseBands = current.bands.ifEmpty { generateEqualizerBands(current.numBands) }
        val bands = baseBands.map { band ->
            if (com.auraline.core.domain.getAcousticRegionFor(band.frequencyHz) == region) {
                band.copy(gainDb = 0f, enabled = true)
            } else {
                band
            }
        }
        saveState(current.copy(bands = bands, presetName = "Personalizado"))
    }

    /**
     * Los controles rápidos y las bandas paramétricas son dos vistas del mismo filtro.
     * Mantenerlas sincronizadas evita que la curva DSP ignore un deslizador cuando
     * existen bandas paramétricas (que es el estado normal de la app).
     */
    private fun syncQuickToneBands(tone: ToneControls): ToneControls {
        val quickDb = mapOf(
            "sub" to tone.subDb,
            "bass" to tone.bassDb,
            "mid" to tone.midDb,
            "treble" to tone.trebleDb
        )
        return tone.copy(
            bands = tone.bands.map { band ->
                quickDb[band.id]?.let { db -> band.copy(gainDb = db, enabled = true) } ?: band
            }
        )
    }

    override fun setSubBass(db: Float) {
        val current = _state.value
        val tone = current.tone
        val clamped = clampToneDb(db, SUB_BOOST_MAX_DB)
        saveState(current.copy(tone = syncQuickToneBands(tone.copy(subDb = clamped))))
    }

    /** Corte del paso bajo del sub-bajo (20–100 Hz). */
    override fun setSubCutoff(hz: Float) {
        val current = _state.value
        val tone = current.tone
        val clampedHz = clampSubCutoffHz(hz)
        val updatedBands = tone.bands.map { band ->
            if (band.id == "sub") band.copy(frequencyHz = clampedHz) else band
        }
        saveState(current.copy(tone = tone.copy(subCutoffHz = clampedHz, bands = updatedBands)))
    }

    override fun setBass(bassDb: Float) {
        val current = _state.value
        val tone = current.tone
        val margin = current.gainRangeDb.coerceIn(12f, 36f)
        val clamped = clampToneDb(bassDb, margin)
        saveState(current.copy(tone = syncQuickToneBands(tone.copy(bassDb = clamped))))
    }

    override fun setMid(midDb: Float) {
        val current = _state.value
        val tone = current.tone
        val clamped = clampToneDb(midDb, 12f)
        saveState(current.copy(tone = syncQuickToneBands(tone.copy(midDb = clamped))))
    }

    override fun setTreble(trebleDb: Float) {
        val current = _state.value
        val tone = current.tone
        val clamped = clampToneDb(trebleDb, 12f)
        saveState(current.copy(tone = syncQuickToneBands(tone.copy(trebleDb = clamped))))
    }

    override fun setTone(bassDb: Float, midDb: Float, trebleDb: Float) {
        val current = _state.value
        val tone = current.tone
        val margin = current.gainRangeDb.coerceIn(12f, 36f)
        val updated = tone.copy(
            bassDb = clampToneDb(bassDb, margin),
            midDb = clampToneDb(midDb, 12f),
            trebleDb = clampToneDb(trebleDb, 12f)
        )
        saveState(current.copy(tone = syncQuickToneBands(updated)))
    }

    override fun setToneFrequencies(bassHz: Float, trebleHz: Float) {
        val current = _state.value
        val tone = current.tone
        val bHz = clampBassCrossHz(bassHz)
        val tHz = clampTrebleCrossHz(trebleHz).coerceAtLeast(bHz + 800f)
        val updatedBands = tone.bands.map { band ->
            when (band.id) {
                "bass" -> band.copy(frequencyHz = bHz)
                "treble" -> band.copy(frequencyHz = tHz)
                else -> band
            }
        }
        saveState(current.copy(tone = tone.copy(bassFrequencyHz = bHz, trebleFrequencyHz = tHz, bands = updatedBands)))
    }

    override fun setToneParametricBand(bandId: String, gainDb: Float, frequencyHz: Float, q: Float, filterType: String, enabled: Boolean) {
        val current = _state.value
        val tone = current.tone
        val margin = current.gainRangeDb.coerceIn(12f, 36f)
        val updatedBands = tone.bands.map { band ->
            if (band.id == bandId) {
                band.copy(
                    gainDb = gainDb.coerceIn(-margin, margin),
                    frequencyHz = frequencyHz.coerceIn(20f, 20000f),
                    q = q.coerceIn(0.1f, 10f),
                    filterType = filterType,
                    enabled = enabled
                )
            } else {
                band
            }
        }
        var subDb = tone.subDb
        var subCutoffHz = tone.subCutoffHz
        var bassDb = tone.bassDb
        var midDb = tone.midDb
        var trebleDb = tone.trebleDb
        when (bandId) {
            "sub" -> {
                subDb = gainDb.coerceIn(-SUB_BOOST_MAX_DB, SUB_BOOST_MAX_DB)
                subCutoffHz = frequencyHz.coerceIn(20f, 100f)
            }
            "bass" -> bassDb = gainDb.coerceIn(-margin, margin)
            "mid" -> midDb = gainDb.coerceIn(-12f, 12f)
            "treble" -> trebleDb = gainDb.coerceIn(-12f, 12f)
        }
        saveState(
            current.copy(
                tone = tone.copy(
                    subDb = subDb,
                    subCutoffHz = subCutoffHz,
                    bassDb = bassDb,
                    midDb = midDb,
                    trebleDb = trebleDb,
                    bands = updatedBands
                )
            )
        )
    }

    override fun setBypass(enabled: Boolean) = saveState(_state.value.copy(bypass = enabled))

    override fun setGainRange(db: Float) {
        val range = db.coerceIn(6f, 36f)
        saveSettings(_settings.value.copy(gainRangeDb = range))
        val current = _state.value
        val previousRange = current.gainRangeDb.coerceIn(6f, 36f)
        val scale = range / previousRange
        val baseBands = current.bands.ifEmpty { generateEqualizerBands(current.numBands) }
        val adjusted = baseBands.map { band ->
            if (kotlin.math.abs(band.gainDb) < 0.05f) {
                band.copy(gainDb = 0f)
            } else {
                val scaled = (band.gainDb * scale).coerceIn(-range, range)
                band.copy(gainDb = Math.round(scaled * 10f) / 10f)
            }
        }
        saveState(current.copy(gainRangeDb = range, bands = adjusted))
    }

    override fun applyFactoryPreset(name: String): Boolean {
        val preset = FactoryPresets.firstOrNull { it.name == name } ?: return false
        saveState(_state.value.withFactoryPreset(preset))
        return true
    }

    /**
     * Foco aditivo de una fuente grave: suma la receta de esa fuente sobre la curva
     * que ya tiene el usuario, **sin borrarla**. Al revés que [applyFactoryPreset],
     * que sustituye la curva entera.
     *
     * Si la banda principal ya está subida al menos tanto como la receta, un toque la
     * retira en vez de sumarla: el botón alterna.
     *
     * @param scale multiplicador de la receta (1 = la receta tal cual).
     */
    override fun focusLowSource(key: String, scale: Float): Boolean {
        val focus = focusFor(key) ?: return false
        val current = _state.value
        val bands = current.bands.ifEmpty { generateEqualizerBands(current.numBands) }
        val steps = resolveFocus(bands, focus)
        if (steps.isEmpty()) return false

        val limit = current.gainRangeDb.coerceIn(6f, 36f)
        val rangeScale = limit / 12f
        val effectiveScale = scale * rangeScale

        val gains = bands.map { it.gainDb }.toMutableList()
        val primary = steps.first()
        val targetDelta = primary.second * effectiveScale
        val alreadyApplied = kotlin.math.abs(gains[primary.first]) >= kotlin.math.abs(targetDelta) - 0.5f &&
            (kotlin.math.sign(gains[primary.first]) == kotlin.math.sign(targetDelta) || targetDelta == 0f)
        val direction = if (alreadyApplied) -1f else 1f

        steps.forEach { (index, delta) ->
            val applyDelta = Math.round(delta * effectiveScale * direction * 10f) / 10f
            gains[index] = (gains[index] + applyDelta).coerceIn(-limit, limit)
        }

        val tuned = bands.mapIndexed { index, band -> band.copy(gainDb = gains[index]) }
        saveState(current.copy(bands = tuned, presetName = "Personalizado"))
        return true
    }

    override fun setBalance(balance: Float) =
        saveState(_state.value.copy(stereo = _state.value.stereo.copy(balance = balance.coerceIn(-100f, 100f))))

    override fun setExpansion(expansion: Float) =
        saveState(_state.value.copy(stereo = _state.value.stereo.copy(expansion = clampStereoExpansion(expansion))))

    override fun setVolume(percent: Float) {
        val current = _state.value
        saveState(current.copy(volume = current.volume.copy(percent = percent)))
        if (current.volume.linkedToSystem) {
            runCatching {
                val manager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val target = (percent / 100f * max).toInt().coerceIn(0, max)
                manager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            }
        }
    }

    override fun setReverb(params: ReverbParams) = saveState(_state.value.copy(reverb = sanitize(params)))

    /** Todos los parámetros pasan por aquí antes de llegar al motor: rangos seguros garantizados. */
    private fun sanitize(params: ReverbParams): ReverbParams = params.copy(
        damping = params.damping.coerceIn(0f, 1f),
        filter = params.filter.coerceIn(0f, 1f),
        decay = params.decay.coerceIn(0f, 1f),
        preDelay = params.preDelay.coerceIn(0f, 1f),
        predelayMix = params.predelayMix.coerceIn(0f, 1f),
        size = params.size.coerceIn(0f, 1f),
        mix = clampReverbMix(params.mix)
    )

    private fun sanitize(params: CompressorParams): CompressorParams = params.copy(
        threshold = clampThresholdDb(params.threshold),
        ratio = clampRatio(params.ratio),
        attackMs = clampAttackMs(params.attackMs),
        releaseMs = clampReleaseMs(params.releaseMs),
        makeupGain = clampMakeupDb(params.makeupGain),
        limiterCeiling = clampLimiterCeilingDb(params.limiterCeiling)
    )

    private fun sanitize(params: GateParams): GateParams = params.copy(
        thresholdDb = clampGateThresholdDb(params.thresholdDb),
        ratio = clampGateRatio(params.ratio)
    )

    override fun applyReverbPreset(name: String) {
        val preset = ReverbPresets.firstOrNull { it.name == name } ?: return
        saveState(_state.value.copy(reverb = preset.params, effectsEnabled = true))
    }

    override fun setCompressor(params: CompressorParams) = saveState(_state.value.copy(compressor = sanitize(params)))

    override fun setGate(params: GateParams) = saveState(_state.value.copy(gate = sanitize(params)))

    override fun setModules(modules: ModuleState) = saveState(_state.value.copy(modules = modules))

    override fun applyUsageProfile(key: String) {
        val profile = UsageProfiles.firstOrNull { it.key == key } ?: return
        saveSettings(
            _settings.value.copy(usageProfile = key, gainRangeDb = profile.gainRangeDb)
        )
        val current = _state.value
        val clamped = current.bands.map {
            it.copy(gainDb = it.gainDb.coerceIn(-profile.gainRangeDb, profile.gainRangeDb))
        }
        val oldBassMax = current.toneBoostMarginDb
        val bassScale = if (oldBassMax > 0f) profile.toneBoostMarginDb / oldBassMax else 1f
        val newTone = syncQuickToneBands(
            current.tone.copy(
                subCutoffHz = profile.subCutoffHz,
                bassFrequencyHz = profile.bassFrequencyHz,
                trebleFrequencyHz = profile.trebleFrequencyHz,
                bassDb = profile.defaultBassDb.coerceIn(-profile.toneBoostMarginDb, profile.toneBoostMarginDb),
                subDb = profile.defaultSubDb.coerceIn(-SUB_BOOST_MAX_DB, SUB_BOOST_MAX_DB),
                midDb = profile.defaultMidDb,
                trebleDb = profile.defaultTrebleDb
            )
        )
        saveState(
            current.copy(
                gainRangeDb = profile.gainRangeDb,
                toneBoostMarginDb = profile.toneBoostMarginDb,
                // Auto-Protección es una decisión explícita del usuario en Ajustes.
                // Aplicar un perfil de uso no debe apagarla ni encenderla por sorpresa.
                autoPreamp = current.autoPreamp,
                effectsEnabled = profile.effectsEnabled,
                modules = profile.modules,
                bands = clamped,
                tone = newTone,
                bypass = false
            )
        )
        if (profile.basePreset != "Plano") applyFactoryPreset(profile.basePreset)
    }

    override fun resetControls() {
        val current = _state.value
        saveState(
            current.copy(
                tone = ToneControls(),
                stereo = StereoControls(),
                volume = VolumeControls(percent = current.volume.percent)
            )
        )
    }

    override fun resetAll() {
        // Restablecer la curva no debe apagar el motor ni tocar el volumen.
        val current = _state.value
        saveState(
            current.copy(
                bands = generateEqualizerBands(current.numBands),
                filters = EqFilters(),
                tone = ToneControls(
                    bassFrequencyHz = current.tone.bassFrequencyHz,
                    trebleFrequencyHz = current.tone.trebleFrequencyHz
                ),
                preampDb = 0f,
                bypass = false,
                presetName = "Plano"
            )
        )
    }

    override fun setNumBands(count: Int) {
        val bands = count.coerceIn(20, 25)
        saveSettings(_settings.value.copy(numBands = bands))
        saveState(_state.value.copy(numBands = bands, bands = generateEqualizerBands(bands)))
    }

    override fun setAutoStart(enabled: Boolean) = saveSettings(_settings.value.copy(autoStart = enabled))

    override fun setHapticFeedback(enabled: Boolean) =
        saveSettings(_settings.value.copy(hapticFeedback = enabled))

    override fun setSelectedOutputDevice(deviceId: Int) =
        saveSettings(_settings.value.copy(selectedOutputDeviceId = deviceId))

    override fun setOutputDeviceKind(deviceKey: String, kind: OutputDeviceKind) {
        if (deviceKey.isBlank()) return
        val device = _outputDevices.value.firstOrNull { it.stableKey == deviceKey } ?: return
        if (device.isBuiltInSpeaker) return

        val savedProfile = deviceProfileStore.load(deviceKey, _state.value)
        val alreadyTuned = profilesPrefs.getBoolean("device_tuned_$deviceKey", false)
        val baseState = if (currentProfileDeviceKey == deviceKey) {
            _state.value
        } else {
            savedProfile ?: _state.value
        }
        deviceProfileStore.setKind(deviceKey, kind)

        val tunedState = if (_settings.value.profilesByOutput) {
            initialOutputAcousticTuning(
                state = baseState,
                kind = kind,
                alreadyTuned = alreadyTuned
            )
        } else {
            null
        }
        if (tunedState != null) {
            if (currentProfileDeviceKey == deviceKey) {
                saveState(tunedState)
            } else {
                saveDeviceProfile(deviceKey, tunedState)
            }
            profilesPrefs.edit().putBoolean("device_tuned_$deviceKey", true).apply()
        }

        refreshOutputDevices()
        updateActiveProfileDevice(AuraLineEngine.status.value)
        applyRuntime(_state.value)
    }

    override fun forgetOutputDeviceKind(deviceKey: String) {
        if (deviceKey.isBlank()) return
        deviceProfileStore.forgetKind(deviceKey)
        refreshOutputDevices()
        updateActiveProfileDevice(AuraLineEngine.status.value)
        applyRuntime(_state.value)
    }

    private fun refreshOutputDevices(status: EngineStatus = AuraLineEngine.status.value) {
        val selectedId = _settings.value.selectedOutputDeviceId
        val devices = AuraLineEngine.getOutputDevices().map { device ->
            val savedKind = if (device.isBuiltInSpeaker) {
                OutputDeviceKind.PHONE_SPEAKER
            } else {
                kindForDevice(device.stableKey) ?: OutputDeviceKind.UNKNOWN
            }
            device.copy(
                isSelected = selectedId != 0 && device.id == selectedId,
                isActiveRoute = status.outputRouteConfirmed &&
                    status.activeOutputDeviceId != null &&
                    device.id == status.activeOutputDeviceId,
                kind = savedKind
            )
        }
        _outputDevices.value = devices

        val previousPrompt = _pendingDeviceKindPrompt.value
        val stillPending = previousPrompt?.let { prompt ->
            devices.firstOrNull { it.stableKey == prompt.deviceKey }
                ?.takeIf { kindForDevice(it.stableKey) == null && !it.isBuiltInSpeaker }
                ?.let { prompt }
        }
        _pendingDeviceKindPrompt.value = stillPending ?: devices.firstOrNull { output ->
            !output.isBuiltInSpeaker &&
                requiresOutputDeviceKindPrompt(output.deviceType) &&
                kindForDevice(output.stableKey) == null
        }?.let { output ->
            PendingDeviceKindPrompt(
                deviceKey = output.stableKey,
                deviceName = output.displayName,
                suggestedKind = suggestedOutputDeviceKind(output.deviceType, output.name)
            )
        }
    }

    private fun kindForDevice(deviceKey: String): OutputDeviceKind? {
        if (deviceKey.isBlank()) return null
        _outputDevices.value.firstOrNull { it.stableKey == deviceKey && it.isBuiltInSpeaker }?.let {
            return OutputDeviceKind.PHONE_SPEAKER
        }
        return deviceProfileStore.kindFor(deviceKey)
    }

    private fun activeProfileDeviceKey(status: EngineStatus): String? {
        val systemDeviceId = status.predictedOutputDeviceId.takeIf {
            status.outputRouteSource == OutputRouteSource.CONSULTA_SISTEMA
        }
        val estimatedDeviceId = status.predictedOutputDeviceId.takeIf {
            status.outputRouteSource == OutputRouteSource.ESTIMADA_PRIORIDAD
        }
        return resolveActiveProfileDevice(
            devices = _outputDevices.value,
            oboeConfirmedDeviceId = status.activeOutputDeviceId.takeIf { status.outputRouteConfirmed },
            systemDeviceId = systemDeviceId,
            selectedDeviceId = _settings.value.selectedOutputDeviceId,
            estimatedDeviceId = estimatedDeviceId
        )?.stableKey
    }

    private fun updateActiveProfileDevice(status: EngineStatus) {
        val nextKey = activeProfileDeviceKey(status)
        val previousKey = currentProfileDeviceKey
        if (nextKey == previousKey) return

        val profilesEnabled = _settings.value.profilesByOutput
        val previousLabel = previousKey?.let(::deviceLabel)
        if (profilesEnabled && previousKey != null) {
            saveDeviceProfile(previousKey, _state.value)
            Log.i(TAG, "Perfil guardado para $previousLabel (curva anterior a la nueva salida)")
        }
        currentProfileDeviceKey = nextKey
        if (!profilesEnabled || nextKey == null) {
            applyRuntime(_state.value)
            return
        }

        val nextLabel = deviceLabel(nextKey)
        val device = _outputDevices.value.firstOrNull { it.stableKey == nextKey }
        val saved = deviceProfileStore.load(nextKey, _state.value)
        if (saved != null) {
            restoreDeviceProfile(nextKey)
            notifyBehavior(
                if (previousLabel != null) {
                    "Curva guardada para $previousLabel. Perfil de $nextLabel aplicado."
                } else {
                    "Perfil de $nextLabel aplicado al iniciar."
                }
            )
            Log.i(TAG, "Perfil cargado para $nextLabel (${saved.bands.count { abs(it.gainDb) > 0.05f }} bandas ajustadas)")
            return
        }

        // Primera vez en esta salida: se adopta la curva actual como perfil inicial y,
        // si el tipo es conocido, se aplica el punto de partida acústico de ese tipo.
        val base = deviceProfileStore.migrateLegacyRouteProfile(
            nextKey,
            device?.route ?: AudioRoute.UNKNOWN,
            _state.value
        ) ?: _state.value
        val initial = if (device?.isBuiltInSpeaker == true) {
            applyOutputAcousticTuning(
                base,
                OutputAcousticProfiles.forKind(OutputDeviceKind.PHONE_SPEAKER)
            )
        } else {
            val kind = kindForDevice(nextKey) ?: OutputDeviceKind.UNKNOWN
            initialOutputAcousticTuning(base, kind, alreadyTuned = false) ?: base
        }
        deviceProfileStore.save(nextKey, initial)
        profilesPrefs.edit().putBoolean("device_tuned_$nextKey", true).apply()
        saveState(initial)
        notifyBehavior(
            if (previousLabel != null) {
                "Curva guardada para $previousLabel. Primer perfil creado para $nextLabel."
            } else {
                "Primer perfil creado para $nextLabel con la curva actual."
            }
        )
        Log.i(TAG, "Primer perfil creado para $nextLabel")
    }

    private fun deviceLabel(deviceKey: String): String =
        _outputDevices.value.firstOrNull { it.stableKey == deviceKey }?.displayName
            ?: deviceKey.substringAfter(':').ifBlank { deviceKey }

    override fun setThemePalette(paletteKey: String, accentColor: Int) {
        val settings = _settings.value
        saveSettings(settings.copy(theme = settings.theme.copy(paletteKey = paletteKey, accentColor = accentColor)))
    }

    // --- presets -----------------------------------------------------------

    override fun savePreset(name: String) {
        presetsPrefs.edit().putString(name, stateToJson(_state.value.copy(presetName = name))).apply()
    }

    override fun applyPreset(name: String): Boolean {
        val json = presetsPrefs.getString(name, null) ?: return false
        val restored = runCatching { stateFromJson(json) }.getOrNull() ?: return false
        saveState(restored.copy(presetName = name))
        return true
    }

    override fun deletePreset(name: String) {
        presetsPrefs.edit().remove(name).apply()
    }

    override fun listPresets(): List<String> = presetsPrefs.all.keys.sorted()

    private fun stateToJson(state: EqualizerState): String {
        val root = JSONObject()
        root.put("numBands", state.numBands)
        root.put("preamp", state.preampDb.toDouble())
        root.put("motor", state.motorEnabled)
        root.put("effects", state.effectsEnabled)
        root.put("bass", state.tone.bassDb.toDouble())
        root.put("treble", state.tone.trebleDb.toDouble())
        root.put("balance", state.stereo.balance.toDouble())
        root.put("expansion", state.stereo.expansion.toDouble())
        root.put("volume", state.volume.percent.toDouble())

        val bands = JSONArray()
        state.bands.forEach { band ->
            bands.put(JSONObject().put("f", band.frequencyHz.toDouble()).put("g", band.gainDb.toDouble()))
        }
        root.put("bands", bands)

        root.put("reverb", JSONObject()
            .put("decay", state.reverb.decay.toDouble())
            .put("mix", state.reverb.mix.toDouble())
            .put("damping", state.reverb.damping.toDouble())
            .put("size", state.reverb.size.toDouble()))

        root.put("filters", JSONObject()
            .put("hpfEnabled", state.filters.hpfEnabled)
            .put("hpfCutoff", state.filters.hpfCutoffHz.toDouble())
            .put("lpfEnabled", state.filters.lpfEnabled)
            .put("lpfCutoff", state.filters.lpfCutoffHz.toDouble())
            .put("lowShelfEnabled", state.filters.lowShelfEnabled)
            .put("lowShelfHz", state.filters.lowShelfHz.toDouble())
            .put("lowShelfGain", state.filters.lowShelfGainDb.toDouble())
            .put("highShelfEnabled", state.filters.highShelfEnabled)
            .put("highShelfHz", state.filters.highShelfHz.toDouble())
            .put("highShelfGain", state.filters.highShelfGainDb.toDouble()))

        root.put("compressor", JSONObject()
            .put("threshold", state.compressor.threshold.toDouble())
            .put("ratio", state.compressor.ratio.toDouble())
            .put("attack", state.compressor.attackMs.toDouble())
            .put("release", state.compressor.releaseMs.toDouble())
            .put("makeup", state.compressor.makeupGain.toDouble()))

        return root.toString()
    }

    private fun stateFromJson(text: String): EqualizerState {
        val root = JSONObject(text)
        val bandCount = root.optInt("numBands", 25).coerceIn(20, 25)
        val defaults = generateEqualizerBands(bandCount)
        val array = root.optJSONArray("bands")
        val bands = defaults.mapIndexed { index, fallback ->
            val entry = array?.optJSONObject(index)
            if (entry == null) fallback else fallback.copy(
                frequencyHz = entry.optDouble("f", fallback.frequencyHz.toDouble()).toFloat(),
                gainDb = entry.optDouble("g", 0.0).toFloat()
            )
        }
        val reverb = root.optJSONObject("reverb")
        val compressor = root.optJSONObject("compressor")
        val filtersObj = root.optJSONObject("filters")
        val filters = EqFilters(
            hpfEnabled = filtersObj?.optBoolean("hpfEnabled", false) ?: false,
            hpfCutoffHz = (filtersObj?.optDouble("hpfCutoff", 25.0)?.toFloat() ?: 25f).coerceIn(5f, 500f),
            lpfEnabled = filtersObj?.optBoolean("lpfEnabled", false) ?: false,
            lpfCutoffHz = (filtersObj?.optDouble("lpfCutoff", 18000.0)?.toFloat() ?: 18000f).coerceIn(4_000f, 24_000f),
            lowShelfEnabled = filtersObj?.optBoolean("lowShelfEnabled", true) ?: true,
            lowShelfHz = (filtersObj?.optDouble("lowShelfHz", 100.0)?.toFloat() ?: 100f).coerceIn(20f, 1_000f),
            lowShelfGainDb = (filtersObj?.optDouble("lowShelfGain", 0.0)?.toFloat() ?: 0f).coerceIn(-15f, 15f),
            highShelfEnabled = filtersObj?.optBoolean("highShelfEnabled", true) ?: true,
            highShelfHz = (filtersObj?.optDouble("highShelfHz", 12000.0)?.toFloat() ?: 12000f).coerceIn(1_000f, 20_000f),
            highShelfGainDb = (filtersObj?.optDouble("highShelfGain", 0.0)?.toFloat() ?: 0f).coerceIn(-15f, 15f)
        )

        return EqualizerState(
            numBands = bandCount,
            preampDb = root.optDouble("preamp", 0.0).toFloat(),
            bands = bands,
            filters = filters,
            motorEnabled = root.optBoolean("motor", false),
            effectsEnabled = root.optBoolean("effects", false),
            tone = ToneControls(
                bassDb = root.optDouble("bass", 0.0).toFloat(),
                trebleDb = root.optDouble("treble", 0.0).toFloat()
            ),
            stereo = StereoControls(
                balance = root.optDouble("balance", 0.0).toFloat(),
                expansion = root.optDouble("expansion", 1.0).toFloat()
            ),
            volume = VolumeControls(percent = root.optDouble("volume", 100.0).toFloat()),
            reverb = ReverbParams(
                decay = reverb?.optDouble("decay", 0.5)?.toFloat() ?: 0.5f,
                mix = reverb?.optDouble("mix", 0.25)?.toFloat() ?: 0.25f,
                damping = reverb?.optDouble("damping", 0.5)?.toFloat() ?: 0.5f,
                size = reverb?.optDouble("size", 0.5)?.toFloat() ?: 0.5f
            ),
            compressor = CompressorParams(
                threshold = compressor?.optDouble("threshold", -18.0)?.toFloat() ?: -18f,
                ratio = compressor?.optDouble("ratio", 3.0)?.toFloat() ?: 3f,
                attackMs = compressor?.optDouble("attack", 10.0)?.toFloat() ?: 10f,
                releaseMs = compressor?.optDouble("release", 120.0)?.toFloat() ?: 120f,
                makeupGain = compressor?.optDouble("makeup", 0.0)?.toFloat() ?: 0f
            )
        )
    }

    // --- perfiles por dispositivo -----------------------------------------

    private fun saveDeviceProfile(deviceKey: String, state: EqualizerState) {
        deviceProfileStore.save(deviceKey, state)
    }

    private fun loadDeviceProfile(deviceKey: String): EqualizerState? =
        deviceProfileStore.load(deviceKey, _state.value)

    private fun restoreDeviceProfile(deviceKey: String) {
        val device = _outputDevices.value.firstOrNull { it.stableKey == deviceKey }
        val savedProfile = loadDeviceProfile(deviceKey)
        val migratedProfile = if (savedProfile == null) {
            device?.let { deviceProfileStore.migrateLegacyRouteProfile(deviceKey, it.route, _state.value) }
        } else {
            null
        }
        val fallbackState = migratedProfile ?: _state.value
        val restored = restoreOutputProfile(savedProfile, fallbackState)
        if (migratedProfile != null) saveDeviceProfile(deviceKey, restored)
        saveState(restored)
    }

    private fun toneBandsToJson(bands: List<ToneParametricBand>): JSONArray = JSONArray().apply {
        bands.forEach { band ->
            put(JSONObject()
                .put("id", band.id)
                .put("name", band.name)
                .put("frequency", band.frequencyHz.toDouble())
                .put("gain", band.gainDb.toDouble())
                .put("q", band.q.toDouble())
                .put("type", band.filterType)
                .put("enabled", band.enabled)
                .put("color", band.colorHex))
        }
    }

    private fun toneBandsFromJson(
        array: JSONArray?,
        fallback: List<ToneParametricBand>
    ): List<ToneParametricBand> {
        if (array == null || array.length() == 0) return fallback
        return (0 until array.length()).mapNotNull { index ->
            val saved = array.optJSONObject(index) ?: return@mapNotNull fallback.getOrNull(index)
            val id = saved.optString("id", "")
            val base = fallback.firstOrNull { it.id == id } ?: fallback.getOrNull(index) ?: return@mapNotNull null
            base.copy(
                id = id.ifBlank { base.id },
                name = saved.optString("name", base.name),
                frequencyHz = saved.optDouble("frequency", base.frequencyHz.toDouble()).toFloat(),
                gainDb = saved.optDouble("gain", base.gainDb.toDouble()).toFloat(),
                q = saved.optDouble("q", base.q.toDouble()).toFloat(),
                filterType = saved.optString("type", base.filterType),
                enabled = saved.optBoolean("enabled", base.enabled),
                colorHex = saved.optLong("color", base.colorHex)
            )
        }
    }

    private fun loadToneControls(prefs: SharedPreferences): ToneControls {
        val sub = prefs.getFloat("state_sub", 0f)
        val bass = prefs.getFloat("state_bass", 0f)
        val mid = prefs.getFloat("state_mid", 0f)
        val treble = prefs.getFloat("state_treble", 0f)
        val savedBands = runCatching { JSONArray(prefs.getString("state_tone_bands", "[]")) }.getOrNull()
        val bands = toneBandsFromJson(savedBands, defaultToneParametricBands()).map { band ->
            when (band.id) {
                "sub" -> band.copy(gainDb = sub)
                "bass" -> band.copy(gainDb = bass)
                "mid" -> band.copy(gainDb = mid)
                "treble" -> band.copy(gainDb = treble)
                else -> band
            }
        }
        return ToneControls(
            subDb = sub,
            bassDb = bass,
            midDb = mid,
            trebleDb = treble,
            bassFrequencyHz = prefs.getFloat("state_bass_hz", 100f).coerceIn(40f, 400f),
            trebleFrequencyHz = prefs.getFloat("state_treble_hz", 8000f).coerceIn(2000f, 16000f),
            subCutoffHz = prefs.getFloat("state_sub_cutoff", 50f).coerceIn(20f, 100f),
            bands = bands
        )
    }

    // --- comprobación acústica --------------------------------------------


    override suspend fun runAudioCheck(): AudioCheckResult {
        val status = AuraLineEngine.status.value
        if (status.route == AudioRoute.WIRED_HEADSET) {
            // El micrófono del teléfono no puede captar el sonido dentro del oído: se comprueba
            // que la cadena esté aplicando el procesado en vez de inventar una medición.
            return AudioCheckResult(
                passed = status.running,
                message = if (status.running) {
                    "Auriculares con cable: la medición acústica no es posible, pero la cadena está activa (${status.activeStages}/${status.stages.size} etapas)."
                } else {
                    "Auriculares con cable: activa el motor para procesarlos."
                }
            )
        }

        val original = _state.value
        val bands = original.bands.ifEmpty { generateEqualizerBands(original.numBands) }
        // Frecuencias donde el altavoz y el micrófono del móvil rinden bien.
        val target = bands.indices.minByOrNull { abs(bandCenterHz(bands, it) - 1600f) } ?: bands.lastIndex
        val lowIndex = bands.indices.minByOrNull { abs(bandCenterHz(bands, it) - 400f) } ?: 0
        val highTone = bandProbeHz(bands, target).toDouble().coerceIn(1200.0, 3000.0)
        val lowTone = bandProbeHz(bands, lowIndex).toDouble().coerceIn(300.0, 700.0)

        val testBands = bands.mapIndexed { index, band ->
            band.copy(gainDb = if (index == target) 18f else 0f)
        }
        val testState = original.copy(
            motorEnabled = true,
            effectsEnabled = false,
            preampDb = 0f,
            tone = ToneControls(),
            stereo = StereoControls(),
            bypass = false,
            bands = testBands
        )

        Log.i(
            "AuraLine",
            "Check: banda $target centro ${bandCenterHz(bands, target).toInt()} " +
                "corte ${bands[target].frequencyHz.toInt()} Hz · bypass original=${original.bypass} " +
                "motor original=${original.motorEnabled}"
        )

        Log.i(
            "AuraLine",
            "Atenuación: banda $target corte ${bands[target].frequencyHz.toInt()} Hz, " +
                "sondas ${lowTone.toInt()}/${highTone.toInt()} Hz, motor previo=${original.motorEnabled}"
        )

        return try {
            applyRuntime(original.copy(motorEnabled = false))
            AuraLineEngine.flush()
            val (lowReference, highReference) = runner.measureTwo(lowTone, highTone, PROBE_DURATION)

            applyRuntime(testState)
            AuraLineEngine.flush()
            val (lowBoosted, highBoosted) = runner.measureTwo(lowTone, highTone, PROBE_DURATION)

            // Cociente entre las dos frecuencias dentro de la MISMA grabación: el AGC del
            // micrófono afecta igual a ambas y desaparece al restar.
            val referenceRatio = highReference - lowReference
            val boostedRatio = highBoosted - lowBoosted
            val selectivity = boostedRatio - referenceRatio

            Log.i(
                "AuraLine",
                "Sonda " + "${lowTone.toInt()}/${highTone.toInt()} Hz: " +
                    "ref ${"%.1f".format(lowReference)}/${"%.1f".format(highReference)} dBFS, " +
                    "test ${"%.1f".format(lowBoosted)}/${"%.1f".format(highBoosted)} dBFS, " +
                    "selectividad ${"%.1f".format(selectivity)} dB (banda $target a +18 dB)"
            )

            val passed = selectivity >= 8f
            AudioCheckResult(
                referenceDb = highReference,
                processedDb = highBoosted,
                deltaDb = selectivity,
                passed = passed,
                message = if (passed) {
                    "La banda de ${highTone.toInt()} Hz sube ${"%.1f".format(selectivity)} dB respecto a la de ${lowTone.toInt()} Hz: cada banda mueve su rango."
                } else {
                    "${highTone.toInt()} Hz frente a ${lowTone.toInt()} Hz: ${"%+.1f".format(selectivity)} dB. Sube el volumen multimedia y repite."
                }
            )
        } catch (error: Throwable) {
            Log.w("AuraLine", "Medición fallida", error)
            AudioCheckResult(message = "No se pudo medir: ${error.message}")
        } finally {
            applyRuntime(original)
            AuraLineEngine.flush()
        }
    }

    private companion object {
        const val TAG = "AuraLine"
        const val PROBE_DURATION = 2.2

        /** Marca de migración única de la calibración defectuosa del compresor. */
        const val KEY_COMPRESSOR_CALIBRATION = "compressor_calibration_v2"

        /** Los preajustes de las tablas son de mezcla; aquí se aplican más marcados. */
        const val PRESET_GAIN_SCALE = 1.8f
    }


    private fun toneBoostMarginFor(profileKey: String): Float {
        val profile = com.auraline.core.domain.UsageProfiles.firstOrNull { it.key == profileKey }
        return profile?.toneBoostMarginDb ?: 18f
    }
}
