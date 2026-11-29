package com.auraline.core.data

import android.content.SharedPreferences
import com.auraline.core.domain.AudioRoute
import com.auraline.core.domain.DeviceAudioProfile
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.EqFilters
import com.auraline.core.domain.OutputAcousticProfile
import com.auraline.core.domain.OutputAcousticProfiles
import com.auraline.core.domain.OutputDeviceKind
import com.auraline.core.domain.ToneControls
import com.auraline.core.domain.ToneParametricBand
import com.auraline.core.domain.clampHpfHz
import com.auraline.core.domain.clampSubCutoffHz
import com.auraline.core.domain.deviceAudioProfilePreferenceKey
import com.auraline.core.domain.deviceKindPreferenceKey
import com.auraline.core.domain.generateEqualizerBands
import com.auraline.core.domain.withLegacyBandGains
import java.io.StringReader
import java.io.StringWriter
import java.util.Properties

internal fun initialOutputAcousticTuning(
    state: EqualizerState,
    kind: OutputDeviceKind,
    alreadyTuned: Boolean
): EqualizerState? {
    if (alreadyTuned || kind == OutputDeviceKind.UNKNOWN) return null
    return applyOutputAcousticTuning(state, OutputAcousticProfiles.forKind(kind))
}

internal fun restoreOutputProfile(savedProfile: EqualizerState?, fallbackState: EqualizerState): EqualizerState {
    if (savedProfile != null) return savedProfile

    val defaultFilters = EqFilters()
    val defaultTone = ToneControls()
    val defaultSubFrequency = defaultTone.bands.firstOrNull { it.id == "sub" }?.frequencyHz
        ?: defaultTone.subCutoffHz
    return fallbackState.copy(
        filters = fallbackState.filters.copy(
            hpfEnabled = defaultFilters.hpfEnabled,
            hpfCutoffHz = defaultFilters.hpfCutoffHz
        ),
        tone = fallbackState.tone.copy(
            subCutoffHz = defaultTone.subCutoffHz,
            bands = fallbackState.tone.bands.map { band ->
                if (band.id == "sub") band.copy(frequencyHz = defaultSubFrequency) else band
            }
        )
    )
}

internal fun applyOutputAcousticTuning(
    state: EqualizerState,
    profile: OutputAcousticProfile
): EqualizerState {
    val cutoff = clampSubCutoffHz(profile.subCutoffHz)
    return state.copy(
        filters = state.filters.copy(
            hpfEnabled = profile.hpfEnabled,
            hpfCutoffHz = clampHpfHz(profile.hpfCutoffHz)
        ),
        tone = state.tone.copy(
            subCutoffHz = cutoff,
            bands = state.tone.bands.map { band ->
                if (band.id == "sub") band.copy(frequencyHz = cutoff) else band
            }
        )
    )
}

internal class DeviceProfileStore(private val preferences: SharedPreferences) {

    fun kindFor(deviceKey: String): OutputDeviceKind? =
        preferences.getString(deviceKindPreferenceKey(deviceKey), null)
            ?.let { value -> runCatching { OutputDeviceKind.valueOf(value) }.getOrNull() }

    fun setKind(deviceKey: String, kind: OutputDeviceKind) {
        preferences.edit().putString(deviceKindPreferenceKey(deviceKey), kind.name).apply()
    }

    fun forgetKind(deviceKey: String) {
        preferences.edit().remove(deviceKindPreferenceKey(deviceKey)).apply()
    }

    fun save(deviceKey: String, state: EqualizerState) {
        preferences.edit()
            .putString(deviceAudioProfilePreferenceKey(deviceKey), stateToProperties(state))
            .apply()
    }

    fun load(deviceKey: String, current: EqualizerState): EqualizerState? {
        val json = preferences.getString(deviceAudioProfilePreferenceKey(deviceKey), null) ?: return null
        return runCatching { stateFromProperties(json, current) }.getOrNull()
    }

    /** Migra solo ganancias de la antigua clave por ruta y conserva la entrada anterior. */
    fun migrateLegacyRouteProfile(
        deviceKey: String,
        route: AudioRoute,
        current: EqualizerState
    ): EqualizerState? {
        val legacy = preferences.getString("gains_${route.name}", null) ?: return null
        val gains = legacy.split(",").mapNotNull { it.toFloatOrNull() }
        if (gains.isEmpty()) return null

        val profile = DeviceAudioProfile(current.bands, current.tone, current.filters, current.preampDb)
            .withLegacyBandGains(gains)
        val migrated = current.copy(bands = profile.bands)
        save(deviceKey, migrated)
        return migrated
    }

    private fun stateToProperties(state: EqualizerState): String {
        val values = Properties()
        fun put(key: String, value: Any) = values.setProperty(key, value.toString())

        put("numBands", state.numBands)
        put("preamp", state.preampDb)
        put("bands.count", state.bands.size)
        state.bands.forEachIndexed { index, band ->
            val prefix = "band.$index."
            put(prefix + "frequency", band.frequencyHz)
            put(prefix + "gain", band.gainDb)
            put(prefix + "q", band.q)
            put(prefix + "enabled", band.enabled)
        }
        put("tone.sub", state.tone.subDb)
        put("tone.bass", state.tone.bassDb)
        put("tone.mid", state.tone.midDb)
        put("tone.treble", state.tone.trebleDb)
        put("tone.bassFrequency", state.tone.bassFrequencyHz)
        put("tone.trebleFrequency", state.tone.trebleFrequencyHz)
        put("tone.subCutoff", state.tone.subCutoffHz)
        put("tone.bands.count", state.tone.bands.size)
        state.tone.bands.forEachIndexed { index, band ->
            val prefix = "tone.band.$index."
            put(prefix + "id", band.id)
            put(prefix + "name", band.name)
            put(prefix + "frequency", band.frequencyHz)
            put(prefix + "gain", band.gainDb)
            put(prefix + "q", band.q)
            put(prefix + "type", band.filterType)
            put(prefix + "enabled", band.enabled)
            put(prefix + "color", band.colorHex)
        }
        put("filters.hpfEnabled", state.filters.hpfEnabled)
        put("filters.hpfCutoff", state.filters.hpfCutoffHz)
        put("filters.lpfEnabled", state.filters.lpfEnabled)
        put("filters.lpfCutoff", state.filters.lpfCutoffHz)
        put("filters.lowShelfEnabled", state.filters.lowShelfEnabled)
        put("filters.lowShelfHz", state.filters.lowShelfHz)
        put("filters.lowShelfGain", state.filters.lowShelfGainDb)
        put("filters.highShelfEnabled", state.filters.highShelfEnabled)
        put("filters.highShelfHz", state.filters.highShelfHz)
        put("filters.highShelfGain", state.filters.highShelfGainDb)

        return StringWriter().also { values.store(it, null) }.toString()
    }

    private fun stateFromProperties(serialized: String, current: EqualizerState): EqualizerState {
        val values = Properties().apply { StringReader(serialized).use { load(it) } }
        fun float(key: String, fallback: Float) = values.getProperty(key)?.toFloatOrNull() ?: fallback
        fun int(key: String, fallback: Int) = values.getProperty(key)?.toIntOrNull() ?: fallback
        fun boolean(key: String, fallback: Boolean) = values.getProperty(key)?.toBooleanStrictOrNull() ?: fallback

        val numBands = int("numBands", current.numBands).coerceIn(20, 25)
        val defaults = generateEqualizerBands(numBands)
        val bandCount = int("bands.count", current.bands.size).coerceIn(20, 25)
        val bands = List(bandCount) { index ->
            val base = current.bands.getOrNull(index) ?: defaults[index]
            val prefix = "band.$index."
            base.copy(
                frequencyHz = float(prefix + "frequency", base.frequencyHz),
                gainDb = float(prefix + "gain", base.gainDb),
                q = float(prefix + "q", base.q),
                enabled = boolean(prefix + "enabled", base.enabled)
            )
        }
        val tone = ToneControls(
            subDb = float("tone.sub", current.tone.subDb),
            bassDb = float("tone.bass", current.tone.bassDb),
            midDb = float("tone.mid", current.tone.midDb),
            trebleDb = float("tone.treble", current.tone.trebleDb),
            bassFrequencyHz = float("tone.bassFrequency", current.tone.bassFrequencyHz),
            trebleFrequencyHz = float("tone.trebleFrequency", current.tone.trebleFrequencyHz),
            subCutoffHz = float("tone.subCutoff", current.tone.subCutoffHz),
            bands = toneBandsFromProperties(values, current.tone.bands)
        )
        val filters = EqFilters(
            hpfEnabled = boolean("filters.hpfEnabled", current.filters.hpfEnabled),
            hpfCutoffHz = float("filters.hpfCutoff", current.filters.hpfCutoffHz),
            lpfEnabled = boolean("filters.lpfEnabled", current.filters.lpfEnabled),
            lpfCutoffHz = float("filters.lpfCutoff", current.filters.lpfCutoffHz),
            lowShelfEnabled = boolean("filters.lowShelfEnabled", current.filters.lowShelfEnabled),
            lowShelfHz = float("filters.lowShelfHz", current.filters.lowShelfHz),
            lowShelfGainDb = float("filters.lowShelfGain", current.filters.lowShelfGainDb),
            highShelfEnabled = boolean("filters.highShelfEnabled", current.filters.highShelfEnabled),
            highShelfHz = float("filters.highShelfHz", current.filters.highShelfHz),
            highShelfGainDb = float("filters.highShelfGain", current.filters.highShelfGainDb)
        )
        return current.copy(
            numBands = numBands,
            bands = bands,
            tone = tone,
            filters = filters,
            preampDb = float("preamp", current.preampDb)
        )
    }

    private fun toneBandsFromProperties(
        values: Properties,
        fallback: List<ToneParametricBand>
    ): List<ToneParametricBand> {
        val count = values.getProperty("tone.bands.count")?.toIntOrNull() ?: fallback.size
        if (count <= 0) return emptyList()
        return (0 until count).mapNotNull { index ->
            val prefix = "tone.band.$index."
            val id = values.getProperty(prefix + "id") ?: fallback.getOrNull(index)?.id ?: return@mapNotNull null
            val base = fallback.firstOrNull { it.id == id } ?: fallback.getOrNull(index) ?: return@mapNotNull null
            base.copy(
                id = id,
                name = values.getProperty(prefix + "name", base.name),
                frequencyHz = values.getProperty(prefix + "frequency")?.toFloatOrNull() ?: base.frequencyHz,
                gainDb = values.getProperty(prefix + "gain")?.toFloatOrNull() ?: base.gainDb,
                q = values.getProperty(prefix + "q")?.toFloatOrNull() ?: base.q,
                filterType = values.getProperty(prefix + "type", base.filterType),
                enabled = values.getProperty(prefix + "enabled")?.toBooleanStrictOrNull() ?: base.enabled,
                colorHex = values.getProperty(prefix + "color")?.toLongOrNull() ?: base.colorHex
            )
        }
    }
}