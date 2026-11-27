package com.auraline.app.audio

import android.content.Context
import android.media.AudioManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.auraline.core.domain.OboeOutputStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeEngineOutputRoutingTest {

    companion object {
        @Volatile
        private var engineInitialized = false
    }

    @Test
    fun oboeReportsRequestedAndActuallyOpenedDeviceIds() {
        assumeTrue("La biblioteca Oboe no está disponible", NativeEngine.isAvailable())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val requestedId = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.isSink && it.id != 0 }?.id
        assumeTrue("Se necesita una salida con ID de dispositivo", requestedId != null)

        NativeEngine.setOutputDevice(requestedId!!)
        ensureInitialized(audioManager)
        val rawStatus = IntArray(3)
        NativeEngine.getOutputDeviceStatus(rawStatus)

        assertEquals(requestedId, rawStatus[0])
        assertTrue("Oboe debe devolver un stream iniciado", rawStatus[2] == 1)
        assertTrue("El ID abierto debe ser válido", rawStatus[1] >= 0)
        val status = OboeOutputStatus(rawStatus[0], rawStatus[1].takeIf { it >= 0 }, rawStatus[2] == 1)
        assertEquals(rawStatus[1] == requestedId, status.selectionApplied)
        assertEquals(rawStatus[1] > 0, status.routeConfirmed)
    }

    @Test
    fun unavailableRequestedIdFallsBackWithoutClaimingSelectionWasApplied() {
        assumeTrue("La biblioteca Oboe no está disponible", NativeEngine.isAvailable())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        assumeTrue(
            "Se necesita una salida de audio para comprobar el fallback",
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.isSink }
        )
        val unavailableId = Int.MAX_VALUE

        NativeEngine.setOutputDevice(unavailableId)
        ensureInitialized(audioManager)
        val rawStatus = IntArray(3)
        NativeEngine.getOutputDeviceStatus(rawStatus)

        assertEquals(unavailableId, rawStatus[0])
        assertTrue("Debe abrirse la salida predeterminada de respaldo", rawStatus[2] == 1)
        assertTrue("Oboe debe informar el ID realmente abierto", rawStatus[1] >= 0)
        val status = OboeOutputStatus(rawStatus[0], rawStatus[1].takeIf { it >= 0 }, rawStatus[2] == 1)
        assertFalse("La salida alternativa no es la selección solicitada", status.selectionApplied)
    }

    private fun ensureInitialized(audioManager: AudioManager) {
        synchronized(NativeEngineOutputRoutingTest::class.java) {
            if (!engineInitialized) {
                NativeEngine.init(audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48_000)
                engineInitialized = true
            }
        }
    }
}