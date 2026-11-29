package com.auraline.core.domain

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutputDeviceKindTest {
    @Test
    fun deviceKeysUseAddressAndSeparateDevicesWithoutAddresses() {
        assertNotEquals(
            stableOutputDeviceKey("AA:BB", "Auriculares", AudioDeviceInfo.TYPE_BLUETOOTH_A2DP),
            stableOutputDeviceKey("CC:DD", "Auriculares", AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        )
        assertEquals(
            stableOutputDeviceKey("aa:bb", "Auriculares", AudioDeviceInfo.TYPE_BLUETOOTH_A2DP),
            stableOutputDeviceKey("AA:BB", "Auriculares", AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        )
        assertNotEquals(
            deviceAudioProfilePreferenceKey(stableOutputDeviceKey(null, "A", AudioDeviceInfo.TYPE_USB_DEVICE)),
            deviceAudioProfilePreferenceKey(stableOutputDeviceKey(null, "B", AudioDeviceInfo.TYPE_USB_DEVICE))
        )
    }

    @Test
    fun suggestionsRespectConnectionTypeAndProductName() {
        assertEquals(
            OutputDeviceKind.HEADPHONES,
            suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_WIRED_HEADSET, "Headset")
        )
        assertNull(suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_USB_HEADSET, "AirPods USB"))
        assertEquals(OutputDeviceKind.EARBUDS, suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Galaxy Buds"))
        assertEquals(OutputDeviceKind.HOME_SYSTEM, suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Living room TV"))
        assertEquals(OutputDeviceKind.CAR, suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Car audio"))
        assertEquals(OutputDeviceKind.PORTABLE_SPEAKER, suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "JBL Flip"))
        assertEquals(OutputDeviceKind.EARBUDS, suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Galaxy Buds2 Pro"))
        assertEquals(OutputDeviceKind.PORTABLE_SPEAKER, suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "JBL Flip 6"))
        assertNull(suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Gear S3"))
        assertNull(suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Autobus"))
        assertEquals(OutputDeviceKind.HOME_SYSTEM, suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Mi TV"))
    }

    @Test
    fun builtInSpeakerIsPhoneSpeakerAndNeverPrompts() {
        assertEquals(
            OutputDeviceKind.PHONE_SPEAKER,
            suggestedOutputDeviceKind(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Built-in speaker")
        )
        assertFalse(requiresOutputDeviceKindPrompt(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertTrue(requiresOutputDeviceKindPrompt(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
    }

    @Test
    fun legacyGainMigrationLeavesOtherDeviceControlsUnchanged() {
        val original = DeviceAudioProfile(
            bands = generateEqualizerBands(2),
            tone = ToneControls(subDb = 4f, subCutoffHz = 55f),
            filters = EqFilters(hpfCutoffHz = 45f, lowShelfGainDb = 2f),
            preampDb = -3f
        )
        val migrated = original.withLegacyBandGains(listOf(6f))

        assertEquals(6f, migrated.bands[0].gainDb, 0f)
        assertEquals(original.bands[1].gainDb, migrated.bands[1].gainDb, 0f)
        assertEquals(original.tone, migrated.tone)
        assertEquals(original.filters, migrated.filters)
        assertEquals(original.preampDb, migrated.preampDb, 0f)
    }

    @Test
    fun acousticProfilesUseConservativeNamedStartingValues() {
        assertEquals(90f, OutputAcousticProfiles.forKind(OutputDeviceKind.PHONE_SPEAKER).hpfCutoffHz, 0f)
        assertEquals(-2f, OutputAcousticProfiles.forKind(OutputDeviceKind.PORTABLE_SPEAKER).limiterCeilingDb, 0f)
        assertEquals(20f, OutputAcousticProfiles.forKind(OutputDeviceKind.UNKNOWN).hpfCutoffHz, 0f)
        assertEquals(50f, OutputAcousticProfiles.forKind(OutputDeviceKind.UNKNOWN).subCutoffHz, 0f)
    }

    @Test
    fun unknownProfileDefaultsDoNotRewriteSavedUserControls() {
        val state = EqualizerState(
            filters = EqFilters(hpfCutoffHz = 35f),
            tone = ToneControls(subCutoffHz = 80f)
        )
        val unknownProfile = OutputAcousticProfiles.forKind(OutputDeviceKind.UNKNOWN)

        assertEquals(35f, state.filters.hpfCutoffHz, 0f)
        assertEquals(80f, state.tone.subCutoffHz, 0f)
        assertEquals(20f, unknownProfile.hpfCutoffHz, 0f)
        assertEquals(50f, unknownProfile.subCutoffHz, 0f)
    }

    @Test
    fun portableSpeakerCeilingKeepsLimiterEnabledUnlessBypassed() {
        val protected = EqualizerState(
            modules = ModuleState(limiter = false),
            outputLimiterCeilingDb = OutputAcousticProfiles.PORTABLE_SPEAKER_LIMITER_DB
        )

        assertTrue(protected.isOutputLimiterEnabled())
        assertFalse(protected.copy(bypass = true).isOutputLimiterEnabled())
        assertFalse(protected.copy(outputLimiterCeilingDb = 0f).isOutputLimiterEnabled())
    }
}