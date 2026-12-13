package com.auraline.core.domain

import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface AudioRepository {

    val stateFlow: StateFlow<EqualizerState>
    val settingsFlow: StateFlow<AppSettings>
    val engineStatus: StateFlow<EngineStatus>
    val outputDevices: StateFlow<List<AudioOutputDevice>>
    val pendingDeviceKindPrompt: StateFlow<PendingDeviceKindPrompt?>

    /**
     * Avisos breves de comportamiento (por ejemplo, qué perfil de salida se ha guardado
     * o cargado). La UI los muestra como snackbar para que el cambio sea perceptible.
     */
    val notices: SharedFlow<String>

    fun getState(): EqualizerState
    fun getSettings(): AppSettings

    fun saveState(state: EqualizerState)
    fun saveSettings(settings: AppSettings)

    fun toggleMotor(enabled: Boolean)
    fun setEffectsEnabled(enabled: Boolean)
    fun setPreamp(db: Float)
    fun setBandGain(bandId: Int, gainDb: Float)
    fun setBandEnabled(bandId: Int, enabled: Boolean)
    /** Filtro pasa-altos (HPF): elimina subgraves y vibraciones. */
    fun setHpf(enabled: Boolean, cutoffHz: Float)
    /** Filtro pasa-bajos (LPF): controla el extremo superior. */
    fun setLpf(enabled: Boolean, cutoffHz: Float)
    /** Estantería de graves (Low Shelf): +/-15 dB en torno a los graves. */
    fun setLowShelf(enabled: Boolean, gainDb: Float)
    /** Estantería de agudos (High Shelf): +/-15 dB en torno a los agudos. */
    fun setHighShelf(enabled: Boolean, gainDb: Float)
    /** Restablece los filtros auxiliares a su estado neutro (HPF/LPF apagados, shelves planas). */
    fun resetEqFilters()
    fun setBandGroupGainOffset(region: AcousticRegion, deltaDb: Float)
    fun resetBand(bandId: Int)
    fun resetAllBands()
    fun resetBandGroup(region: AcousticRegion)
    fun setSubBass(db: Float)
    /** Corte del paso bajo del sub-bajo (20–100 Hz). */
    fun setSubCutoff(hz: Float)
    fun setBass(bassDb: Float)
    fun setMid(midDb: Float)
    fun setTreble(trebleDb: Float)
    fun setTone(bassDb: Float, midDb: Float, trebleDb: Float)
    fun setToneFrequencies(bassHz: Float, trebleHz: Float)
    fun setToneParametricBand(bandId: String, gainDb: Float, frequencyHz: Float, q: Float, filterType: String, enabled: Boolean)
    fun setBalance(balance: Float)
    fun setExpansion(expansion: Float)
    fun setVolume(percent: Float)
    fun setBypass(enabled: Boolean)
    fun setGainRange(db: Float)
    fun applyFactoryPreset(name: String): Boolean
    /**
     * Foco aditivo de una fuente grave: suma la receta de la fuente sobre la curva actual
     * sin borrarla (a diferencia de [applyFactoryPreset], que la sustituye entera).
     *
     * @param scale multiplicador de la receta (1 = la receta tal cual).
     */
    fun focusLowSource(key: String, scale: Float = 1f): Boolean
    fun setReverb(params: ReverbParams)
    fun applyReverbPreset(name: String)
    fun setCompressor(params: CompressorParams)
    fun setGate(params: GateParams)
    fun setModules(modules: ModuleState)
    fun applyUsageProfile(key: String)

    fun resetAll()
    fun resetControls()

    fun savePreset(name: String)
    fun applyPreset(name: String): Boolean
    fun deletePreset(name: String)
    fun listPresets(): List<String>

    fun setThemePalette(paletteKey: String, accentColor: Int)
    fun setNumBands(count: Int)
    fun setAutoStart(enabled: Boolean)
    fun setHapticFeedback(enabled: Boolean)
    /** Selección persistente del usuario: 0 = salida predeterminada del sistema. */
    fun setSelectedOutputDevice(deviceId: Int)
    fun setOutputDeviceKind(deviceKey: String, kind: OutputDeviceKind)
    fun forgetOutputDeviceKind(deviceKey: String)

    /**
     * Comprueba con el micrófono que una banda concreta se mueve y que las lejanas no.
     * Se mide como cociente entre dos tonos simultáneos: el procesado espectral del
     * micrófono del teléfono invalida las medidas absolutas de atenuación.
     */
    suspend fun runAudioCheck(): AudioCheckResult
}
