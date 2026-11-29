package com.auraline.core.data

import android.content.SharedPreferences
import com.auraline.core.domain.AudioRoute
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.EqFilters
import com.auraline.core.domain.OutputAcousticProfiles
import com.auraline.core.domain.OutputDeviceKind
import com.auraline.core.domain.ToneControls
import com.auraline.core.domain.generateEqualizerBands
import com.auraline.core.domain.stableOutputDeviceKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceProfileStoreTest {
    private fun store(): Pair<DeviceProfileStore, MemorySharedPreferences> {
        val preferences = MemorySharedPreferences()
        return DeviceProfileStore(preferences) to preferences
    }

    @Test
    fun profileSwitchRestoresIndependentSettingsForTwoPhysicalDevices() {
        val (store, _) = store()
        val current = EqualizerState(bands = generateEqualizerBands(25))
        val firstKey = stableOutputDeviceKey("00:11:22", "Headphones", 8)
        val secondKey = stableOutputDeviceKey("33:44:55", "Headphones", 8)
        val firstProfile = current.copy(
            bands = current.bands.mapIndexed { index, band -> band.copy(gainDb = if (index == 3) 6f else 0f) },
            tone = current.tone.copy(subDb = 4f, subCutoffHz = 60f),
            filters = current.filters.copy(hpfCutoffHz = 90f),
            preampDb = -3f
        )
        val secondProfile = current.copy(
            bands = current.bands.mapIndexed { index, band -> band.copy(gainDb = if (index == 3) -5f else 0f) },
            tone = current.tone.copy(trebleDb = 2f, subCutoffHz = 35f),
            filters = current.filters.copy(hpfCutoffHz = 35f),
            preampDb = 1f
        )

        store.save(firstKey, firstProfile)
        store.save(secondKey, secondProfile)

        assertEquals(firstProfile.bands, store.load(firstKey, current)?.bands)
        assertEquals(firstProfile.tone, store.load(firstKey, current)?.tone)
        assertEquals(firstProfile.filters, store.load(firstKey, current)?.filters)
        assertEquals(secondProfile.bands, store.load(secondKey, current)?.bands)
        assertEquals(secondProfile.tone, store.load(secondKey, current)?.tone)
        assertEquals(secondProfile.filters, store.load(secondKey, current)?.filters)
    }

    @Test
    fun legacyRouteGainsMigrateToDeviceProfileWithoutDeletingLegacyData() {
        val (store, preferences) = store()
        val current = EqualizerState(
            bands = generateEqualizerBands(25),
            tone = EqualizerState().tone.copy(subDb = 3f, subCutoffHz = 65f),
            filters = EqualizerState().filters.copy(hpfCutoffHz = 75f),
            preampDb = -2f
        )
        val deviceKey = stableOutputDeviceKey("AA:BB:CC", "Bluetooth headset", 8)
        val legacy = List(25) { index -> if (index == 2) "7.0" else "0.0" }.joinToString(",")
        preferences.edit().putString("gains_${AudioRoute.BLUETOOTH.name}", legacy).apply()

        val migrated = store.migrateLegacyRouteProfile(deviceKey, AudioRoute.BLUETOOTH, current)

        org.junit.Assert.assertNotNull(migrated)
        assertEquals(7f, migrated!!.bands[2].gainDb, 0f)
        assertEquals(current.tone, migrated.tone)
        assertEquals(current.filters, migrated.filters)
        assertEquals(current.preampDb, migrated.preampDb, 0f)
        assertEquals(legacy, preferences.getString("gains_${AudioRoute.BLUETOOTH.name}", null))
        assertEquals(migrated.bands, store.load(deviceKey, current)?.bands)
    }

    @Test
    fun deviceKindAssignmentsAreIsolatedAndCanBeForgotten() {
        val (store, _) = store()
        val firstKey = stableOutputDeviceKey("A", "Device", 8)
        val secondKey = stableOutputDeviceKey("B", "Device", 8)

        store.setKind(firstKey, OutputDeviceKind.HEADPHONES)

        assertEquals(OutputDeviceKind.HEADPHONES, store.kindFor(firstKey))
        assertNull(store.kindFor(secondKey))
        store.forgetKind(firstKey)
        assertNull(store.kindFor(firstKey))
    }

    @Test
    fun omittingThenChoosingPortableSpeakerTunesOnce() {
        val state = EqualizerState(bands = generateEqualizerBands(25))

        assertNull(initialOutputAcousticTuning(state, OutputDeviceKind.UNKNOWN, false))
        val tuned = initialOutputAcousticTuning(
            state,
            OutputDeviceKind.PORTABLE_SPEAKER,
            alreadyTuned = false
        )

        assertEquals(OutputAcousticProfiles.PORTABLE_SPEAKER_HPF_HZ, tuned?.filters?.hpfCutoffHz)
        assertEquals(OutputAcousticProfiles.PORTABLE_SPEAKER_SUB_HZ, tuned?.tone?.subCutoffHz)

        val manual = tuned!!.copy(
            filters = tuned.filters.copy(hpfCutoffHz = 85f),
            tone = tuned.tone.copy(subCutoffHz = 90f)
        )
        assertNull(initialOutputAcousticTuning(manual, OutputDeviceKind.PORTABLE_SPEAKER, true))
        assertEquals(85f, manual.filters.hpfCutoffHz, 0f)
        assertEquals(90f, manual.tone.subCutoffHz, 0f)
    }

    @Test
    fun firstTypeAssignmentTunesAnExistingProfile() {
        val state = EqualizerState(
            bands = generateEqualizerBands(25).mapIndexed { index, band ->
                band.copy(gainDb = if (index == 3) 4f else 0f)
            },
            filters = EqFilters(hpfCutoffHz = 80f),
            tone = ToneControls(subDb = 3f, subCutoffHz = 85f),
            preampDb = -2f
        )

        val tuned = initialOutputAcousticTuning(
            state,
            OutputDeviceKind.PORTABLE_SPEAKER,
            alreadyTuned = false
        )

        assertNotNull(tuned)
        assertEquals(OutputAcousticProfiles.PORTABLE_SPEAKER_HPF_HZ, tuned!!.filters.hpfCutoffHz, 0f)
        assertEquals(OutputAcousticProfiles.PORTABLE_SPEAKER_SUB_HZ, tuned.tone.subCutoffHz, 0f)
        assertEquals(state.bands, tuned.bands)
        assertEquals(state.tone.subDb, tuned.tone.subDb, 0f)
        assertEquals(state.preampDb, tuned.preampDb, 0f)
    }

    @Test
    fun unprofiledOutputResetsOnlyInheritedAcousticCutoffs() {
        val inherited = EqualizerState(
            bands = generateEqualizerBands(25).mapIndexed { index, band ->
                band.copy(gainDb = if (index == 3) 5f else 0f)
            },
            filters = EqFilters(hpfEnabled = true, hpfCutoffHz = OutputAcousticProfiles.PHONE_SPEAKER_HPF_HZ),
            tone = ToneControls(subDb = 4f, subCutoffHz = OutputAcousticProfiles.PHONE_SPEAKER_SUB_HZ),
            preampDb = -3f
        )

        val restored = restoreOutputProfile(savedProfile = null, fallbackState = inherited)

        assertEquals(EqFilters().hpfEnabled, restored.filters.hpfEnabled)
        assertEquals(EqFilters().hpfCutoffHz, restored.filters.hpfCutoffHz, 0f)
        assertEquals(ToneControls().subCutoffHz, restored.tone.subCutoffHz, 0f)
        assertEquals(
            ToneControls().bands.first { it.id == "sub" }.frequencyHz,
            restored.tone.bands.first { it.id == "sub" }.frequencyHz,
            0f
        )
        assertEquals(inherited.bands, restored.bands)
        assertEquals(inherited.tone.subDb, restored.tone.subDb, 0f)
        assertEquals(inherited.preampDb, restored.preampDb, 0f)
    }

    @Test
    fun restoringSavedProfileKeepsItsCutoffsAndManualKindChangeDoesNotRetune() {
        val state = EqualizerState(
            bands = generateEqualizerBands(25),
            filters = EqFilters(hpfCutoffHz = OutputAcousticProfiles.EARBUDS_HPF_HZ),
            tone = ToneControls(subCutoffHz = 88f)
        )
        val manuallyAdjusted = initialOutputAcousticTuning(state, OutputDeviceKind.EARBUDS, false)!!
            .copy(filters = state.filters.copy(hpfCutoffHz = 77f))

        assertEquals(state, restoreOutputProfile(savedProfile = state, fallbackState = EqualizerState()))
        assertNull(initialOutputAcousticTuning(manuallyAdjusted, OutputDeviceKind.HEADPHONES, true))
        assertEquals(77f, manuallyAdjusted.filters.hpfCutoffHz, 0f)
    }

    private class MemorySharedPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any>()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<*>)?.filterIsInstance<String>()?.toMutableSet() ?: defValues
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = MemoryEditor()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        private inner class MemoryEditor : SharedPreferences.Editor {
            private val updates = mutableMapOf<String, Any?>()
            private var clearRequested = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = update(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor =
                update(key, values?.toSet())
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = update(key, value)
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = update(key, value)
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = update(key, value)
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = update(key, value)
            override fun remove(key: String): SharedPreferences.Editor = update(key, null)
            override fun clear(): SharedPreferences.Editor = apply { clearRequested = true }
            override fun commit(): Boolean = applyChanges().let { true }
            override fun apply() = applyChanges()

            private fun update(key: String, value: Any?): SharedPreferences.Editor = apply { updates[key] = value }

            private fun applyChanges() {
                if (clearRequested) values.clear()
                updates.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
            }
        }
    }
}