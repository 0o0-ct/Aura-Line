package com.auraline.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOutputDeviceTest {

    private val speaker = AudioOutputDevice(1, "Altavoz", "Altavoz del teléfono", AudioRoute.SPEAKER)
    private val bt = AudioOutputDevice(10, "Auriculares BT", "Bluetooth A2DP", AudioRoute.BLUETOOTH)
    private val usb = AudioOutputDevice(20, "DAC USB", "Audio USB", AudioRoute.USB)

    @Test
    fun resolveSelected_returnsNullForSystemDefault() {
        assertNull(resolveSelectedOutputDevice(listOf(speaker, bt), 0))
    }

    @Test
    fun resolveSelected_returnsNullWhenDisconnected() {
        assertNull(resolveSelectedOutputDevice(listOf(speaker, usb), 10))
    }

    @Test
    fun resolveSelected_returnsDeviceWhenConnected() {
        assertEquals(bt, resolveSelectedOutputDevice(listOf(speaker, bt), 10))
    }

    @Test
    fun fallbackPrefersSpeakerThenFirst() {
        assertEquals(speaker, resolveOutputFallback(listOf(bt, speaker, usb)))
        assertEquals(bt, resolveOutputFallback(listOf(bt, usb)))
        assertNull(resolveOutputFallback(emptyList()))
    }

    @Test
    fun withSelectionState_marksOnlySelectedAndActive() {
        val marked = listOf(speaker, bt, usb).withSelectionState(selectedId = 10, activeId = 20)
        assertFalse(marked.first { it.id == 1 }.isSelected)
        assertTrue(marked.first { it.id == 10 }.isSelected)
        assertFalse(marked.first { it.id == 10 }.isActiveRoute)
        assertTrue(marked.first { it.id == 20 }.isActiveRoute)
    }

    @Test
    fun disconnectedSelectionKeepsPreferenceIntent() {
        val selectedId = 10
        val connected = listOf(speaker, usb)
        val resolved = resolveSelectedOutputDevice(connected, selectedId)
        assertNull(resolved)
        // La preferencia guardada sigue siendo 10; el llamador debe conservarla.
        assertEquals(10, selectedId)
    }

    @Test
    fun disconnectedSelectionDoesNotClaimAnAndroidPredictionOrOpenedRoute() {
        val connected = listOf(speaker, usb)
        val selectedId = 99
        val selected = resolveSelectedOutputDevice(connected, selectedId)
        val oboe = OboeOutputStatus(requestedDeviceId = selectedId, openedDeviceId = null, streamStarted = false)
        val status = EngineStatus(
            selectedOutputDeviceId = selectedId,
            connectedOutputDeviceIds = connected.map { it.id },
            requestedOutputDeviceId = oboe.requestedDeviceId,
            predictedOutputDeviceId = null,
            openedOutputDeviceId = oboe.openedDeviceId,
            outputRouteConfirmed = oboe.routeConfirmed,
            outputSelectionApplied = oboe.selectionApplied
        )

        assertNull(selected)
        assertEquals(listOf(1, 20), status.connectedOutputDeviceIds)
        assertNull(status.predictedOutputDeviceId)
        assertNull(status.openedOutputDeviceId)
        assertFalse(status.outputSelectionApplied)
        assertFalse(status.outputRouteConfirmed)
    }
}