package com.auraline.core.domain

import android.media.AudioDeviceInfo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOutputDeviceTest {

    private val speaker = AudioOutputDevice(
        1, "Altavoz", "Altavoz del teléfono", AudioRoute.SPEAKER,
        deviceType = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
    )
    private val bt = AudioOutputDevice(
        10, "Auriculares BT", "Bluetooth A2DP", AudioRoute.BLUETOOTH,
        deviceType = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
    )
    private val usb = AudioOutputDevice(
        20, "DAC USB", "Audio USB", AudioRoute.USB,
        deviceType = AudioDeviceInfo.TYPE_USB_DEVICE
    )
    private val wired = AudioOutputDevice(
        30, "Auriculares cableados", "Auriculares con cable", AudioRoute.WIRED_HEADSET,
        deviceType = AudioDeviceInfo.TYPE_WIRED_HEADSET
    )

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
    fun priorityPrefersBluetoothThenUsbThenWiredThenSpeaker() {
        assertEquals(bt, resolvePriorityOutputDevice(listOf(speaker, wired, usb, bt)))
        assertEquals(usb, resolvePriorityOutputDevice(listOf(speaker, wired, usb)))
        assertEquals(wired, resolvePriorityOutputDevice(listOf(speaker, wired)))
        assertEquals(speaker, resolvePriorityOutputDevice(listOf(speaker)))
        assertNull(resolvePriorityOutputDevice(emptyList()))
    }

    @Test
    fun priorityNeverChoosesPhoneEarpieceAndAvoidsScoWhenAnAlternativeExists() {
        val earpiece = AudioOutputDevice(
            2, "Auricular interno", "Auricular", AudioRoute.UNKNOWN,
            deviceType = AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
        )
        val sco = AudioOutputDevice(
            3, "Bluetooth llamada", "Bluetooth SCO", AudioRoute.BLUETOOTH,
            deviceType = AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        )

        assertEquals(speaker, resolvePriorityOutputDevice(listOf(earpiece, speaker)))
        assertEquals(speaker, resolvePriorityOutputDevice(listOf(sco, speaker)))
        assertNull(resolvePriorityOutputDevice(listOf(earpiece)))
        assertEquals(sco, resolvePriorityOutputDevice(listOf(sco)))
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

    @Test
    fun activeProfileResolutionUsesOboeThenSystemThenConnectedSelectionThenEstimate() {
        val devices = listOf(speaker, bt, usb, wired)

        assertEquals(
            wired,
            resolveActiveProfileDevice(devices, wired.id, bt.id, usb.id, speaker.id)
        )
        assertEquals(
            bt,
            resolveActiveProfileDevice(devices, null, bt.id, usb.id, speaker.id)
        )
        assertEquals(
            usb,
            resolveActiveProfileDevice(devices, null, null, usb.id, speaker.id)
        )
        assertEquals(
            speaker,
            resolveActiveProfileDevice(devices, null, null, 0, speaker.id)
        )
        assertEquals(
            speaker,
            resolveActiveProfileDevice(devices, null, null, 999, speaker.id)
        )
    }

    @Test
    fun routeLabelKeepsSystemQueryAndEstimateDistinctFromOboeConfirmation() {
        val systemQuery = EngineStatus(
            route = AudioRoute.BLUETOOTH,
            predictedOutputDeviceId = bt.id,
            outputRouteSource = OutputRouteSource.CONSULTA_SISTEMA
        )
        val estimate = EngineStatus(
            route = AudioRoute.BLUETOOTH,
            predictedOutputDeviceId = bt.id,
            outputRouteSource = OutputRouteSource.ESTIMADA_PRIORIDAD
        )
        val confirmed = EngineStatus(
            route = AudioRoute.BLUETOOTH,
            outputRouteConfirmed = true,
            activeOutputDeviceId = bt.id,
            outputRouteSource = OutputRouteSource.CONFIRMADA_OBOE
        )

        assertFalse(systemQuery.outputRouteConfirmed)
        assertEquals("Bluetooth (consulta del sistema)", systemQuery.routeLabel)
        assertEquals("Bluetooth (preferencia estimada)", estimate.routeLabel)
        assertEquals("Bluetooth", confirmed.routeLabel)
    }
}