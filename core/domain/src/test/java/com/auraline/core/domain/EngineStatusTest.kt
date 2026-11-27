package com.auraline.core.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineStatusTest {

    @Test
    fun externalProcessingIsNotConfirmedWithoutPublicSessionMatch() {
        assertFalse(
            isExternalProcessingConfirmed(
                effectSessionId = 42,
                playbackSessionId = null,
                playbackIsActive = true,
                effectCreated = true,
                effectEnabled = true,
                effectHasControl = true
            )
        )
    }

    @Test
    fun externalProcessingRequiresSameActiveSessionAndControlledEffect() {
        val matchedControlledPlayback = { enabled: Boolean, control: Boolean ->
            isExternalProcessingConfirmed(
                effectSessionId = 42,
                playbackSessionId = 42,
                playbackIsActive = true,
                effectCreated = true,
                effectEnabled = enabled,
                effectHasControl = control
            )
        }

        assertTrue(matchedControlledPlayback(true, true))
        assertFalse(matchedControlledPlayback(false, true))
        assertFalse(matchedControlledPlayback(true, false))
        assertFalse(
            isExternalProcessingConfirmed(
                effectSessionId = 42,
                playbackSessionId = 41,
                playbackIsActive = true,
                effectCreated = true,
                effectEnabled = true,
                effectHasControl = true
            )
        )
        assertFalse(
            isExternalProcessingConfirmed(
                effectSessionId = 42,
                playbackSessionId = 42,
                playbackIsActive = false,
                effectCreated = true,
                effectEnabled = true,
                effectHasControl = true
            )
        )
    }

    @Test
    fun oboeConfirmsSelectionOnlyAfterOpeningRequestedDevice() {
        val notStarted = OboeOutputStatus(requestedDeviceId = 12, openedDeviceId = null, streamStarted = false)
        val selected = OboeOutputStatus(requestedDeviceId = 12, openedDeviceId = 12, streamStarted = true)
        val fallback = OboeOutputStatus(requestedDeviceId = 12, openedDeviceId = 3, streamStarted = true)

        assertFalse(notStarted.selectionApplied)
        assertFalse(notStarted.routeConfirmed)
        assertTrue(selected.selectionApplied)
        assertTrue(selected.routeConfirmed)
        assertFalse(fallback.selectionApplied)
        assertTrue(fallback.routeConfirmed)
    }

    @Test
    fun defaultOutputIsConfirmedOnlyByAnOpenedStream() {
        assertFalse(OboeOutputStatus(requestedDeviceId = 0).selectionApplied)
        assertFalse(OboeOutputStatus(requestedDeviceId = 0, streamStarted = true).selectionApplied)
        assertTrue(OboeOutputStatus(requestedDeviceId = 0, openedDeviceId = 3, streamStarted = true).selectionApplied)
    }

    @Test
    fun unknownOutputUsesConservativeBluetoothHeadroom() {
        assertTrue(AudioRoute.UNKNOWN.requiresBluetoothHeadroom())
        assertTrue(AudioRoute.BLUETOOTH.requiresBluetoothHeadroom())
        assertFalse(AudioRoute.SPEAKER.requiresBluetoothHeadroom())
        assertFalse(AudioRoute.USB.requiresBluetoothHeadroom())
    }
}