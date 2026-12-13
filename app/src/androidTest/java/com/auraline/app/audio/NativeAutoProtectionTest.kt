package com.auraline.app.audio

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.auraline.core.domain.CompressorParams
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.ModuleState
import com.auraline.core.domain.generateEqualizerBands
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.log10
import kotlin.math.max

/**
 * Verifica de extremo a extremo que Auto-Protección arma el limitador del motor nativo
 * (la misma ruta que usa el Modo captura) y que el limitador recorta los picos.
 *
 * Usa el generador interno y la telemetría del callback de Oboe, que mide la señal
 * DESPUÉS del limitador nativo. El volumen multimedia se pone a 0 durante la prueba:
 * la telemetría es previa al volumen del mezclador, así que no se oye nada.
 */
@RunWith(AndroidJUnit4::class)
class NativeAutoProtectionTest {

    private companion object {
        const val TAG = "AuraNativeLimiter"
        const val PREAMP_DB = 18f
        const val CEILING_DB = -6f
    }

    private lateinit var context: Context
    private lateinit var audioManager: AudioManager
    private var originalVolume = 0

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        originalVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
    }

    @After
    fun tearDown() {
        NativeEngine.setGeneratorMode(GeneratorMode.OFF.id)
        NativeEngine.setGeneratorLevel(0f)
        NativeEngine.setLimiter(false, -1f)
        NativeEngine.setPreampGain(0f)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, originalVolume, 0)
    }

    private fun state(autoProtection: Boolean): EqualizerState = EqualizerState(
        bands = generateEqualizerBands(25),
        preampDb = PREAMP_DB,
        motorEnabled = true,
        effectsEnabled = false,
        bypass = false,
        autoPreamp = autoProtection,
        compressor = CompressorParams(limiterCeiling = CEILING_DB),
        modules = ModuleState(
            equalizer = false,
            gate = false,
            compressor = false,
            limiter = false,
            reverb = false,
            width = false
        )
    )

    private fun measurePeakDbfs(durationMs: Long): Float {
        var peak = 0f
        val end = SystemClock.uptimeMillis() + durationMs
        while (SystemClock.uptimeMillis() < end) {
            val telemetry = NativeEngine.readTelemetry()
            peak = max(peak, max(telemetry.peakL, telemetry.peakR))
            SystemClock.sleep(40)
        }
        return if (peak > 1e-6f) 20f * log10(peak) else -120f
    }

    @Test
    fun autoProtectionCapsNativeLimiterPeaks() {
        assumeTrue("La biblioteca nativa no está disponible", NativeEngine.isAvailable())

        NativeEngineBridge.initialize(context)
        NativeEngineBridge.ensureRunning(48_000)
        NativeEngineBridge.setOutputDevice(0)
        NativeEngine.setGeneratorMode(GeneratorMode.WHITE_NOISE.id)
        NativeEngine.setGeneratorLevel(0.9f)
        SystemClock.sleep(600)

        // Sin Auto-Protección: el Preamp alto satura el generador.
        NativeEngineBridge.syncState(state(autoProtection = false))
        SystemClock.sleep(600)
        val without = measurePeakDbfs(1_200)

        // Con Auto-Protección: el limitador debe recortar por debajo del techo.
        NativeEngineBridge.syncState(state(autoProtection = true))
        SystemClock.sleep(600)
        val with = measurePeakDbfs(1_200)

        val blocks = NativeEngine.readTelemetry().processedBlocks
        Log.i(
            TAG,
            "autoProtección: off=$without dBFS on=$with dBFS " +
                "techo=${CEILING_DB}dBFS bloques=$blocks bloquesProcesados=$blocks"
        )

        assumeTrue(
            "Oboe no entregó bloques de audio; no se puede medir el limitador en este entorno",
            blocks > 0
        )
        assertTrue(
            "Sin Auto-Protección el pico debería superar el techo ($without dBFS)",
            without > CEILING_DB + 2f
        )
        assertTrue(
            "Con Auto-Protección el pico debería quedar por debajo del techo ($with dBFS)",
            with <= CEILING_DB + 1.5f
        )
        assertTrue(
            "Auto-Protección debe reducir el pico respecto a apagada ($without -> $with dBFS)",
            with < without - 2f
        )
    }
}
