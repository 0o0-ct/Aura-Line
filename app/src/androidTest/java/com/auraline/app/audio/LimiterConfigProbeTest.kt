package com.auraline.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.media.audiofx.Visualizer
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Sonda de diagnóstico del limitador real de DynamicsProcessing en este dispositivo.
 *
 * No es una prueba de regresión: registra con evidencia (lectura de vuelta del efecto y
 * medición de nivel por Visualizer) dónde aterriza cada argumento del constructor
 * `DynamicsProcessing.Limiter`, si el techo de -12,5 dBFS recorta de verdad y si la sesión 0
 * admite la cadena global en este Samsung. Queda en el log con la etiqueta AuraProbe.
 */
@RunWith(AndroidJUnit4::class)
class LimiterConfigProbeTest {

    @get:Rule
    val audioPermissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(android.Manifest.permission.RECORD_AUDIO)

    private companion object {
        const val TAG = "AuraProbe"
        const val RATE = 48_000
        const val TONE_HZ = 997.0
        const val AMPLITUDE = 0.999
    }

    private data class Readback(
        val linkGroup: Int,
        val attackTime: Float,
        val releaseTime: Float,
        val ratio: Float,
        val threshold: Float,
        val postGain: Float
    )

    /** Config de DP igual a la de AuraLineEngine.createDynamicsProcessing (rejilla mínima). */
    private fun buildConfig(limiterEnabled: Boolean, ceilingDb: Float): DynamicsProcessing.Config {
        val bandCount = 25
        val preEq = DynamicsProcessing.Eq(true, false, bandCount)
        repeat(bandCount) { band ->
            preEq.setBand(band, DynamicsProcessing.EqBand(true, 1000f, 0f))
        }
        val mbc = DynamicsProcessing.Mbc(true, true, 3)
        repeat(3) { band ->
            mbc.setBand(
                band,
                DynamicsProcessing.MbcBand(
                    true, if (band == 0) 100f else if (band == 1) 8000f else 20000f,
                    1f, 10f, 1f, 0f, 6f, -80f, 1f, 0f, 0f
                )
            )
        }
        val limiter = DynamicsProcessing.Limiter(
            true, limiterEnabled, 0, 1f, 80f, 50f, ceilingDb, 0f
        )
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            2,
            true, bandCount,
            true, 3,
            false, 0,
            true
        )
        config.setPreEqByChannelIndex(0, preEq)
        config.setPreEqByChannelIndex(1, preEq)
        config.setMbcByChannelIndex(0, mbc)
        config.setMbcByChannelIndex(1, mbc)
        config.setLimiterByChannelIndex(0, limiter)
        config.setLimiterByChannelIndex(1, limiter)
        return config.build()
    }

    private fun buildTrack(): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        // Capacidad para los 3 s de señal completa: un buffer corto drena en ~150 ms y el
        // Visualizer mediría silencio aunque playState siga en PLAYING.
        val bufferBytes = maxOf(minBuf * 4, RATE * 3 * 2 * 4)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bufferBytes)
            .build()
    }

    /** RMS en dBFS del tono leído por Visualizer en la sesión propia (tap post-efecto). */
    private fun measureRms(
        track: AudioTrack,
        effectEnabled: Boolean,
        ceilingDb: Float,
        withDynamicsProcessing: Boolean = true,
        inputGainDb: Float = 0f
    ): Float {
        val signal = FloatArray(RATE * 3 * 2)
        for (frame in 0 until RATE * 3) {
            val sample = (sin(2.0 * Math.PI * TONE_HZ * frame / RATE) * AMPLITUDE).toFloat()
            signal[2 * frame] = sample
            signal[2 * frame + 1] = sample
        }
        val levels = CopyOnWriteArrayList<Float>()
        var visualizer: Visualizer? = null
        var dp: DynamicsProcessing? = null
        try {
            if (withDynamicsProcessing) {
                // Prioridad negativa: el DP queda ANTES del Visualizer (prioridad 0) en la
                // cadena, para medir la señal ya limitada. La prioridad no cambia el sonido.
                dp = DynamicsProcessing(-100, track.audioSessionId, buildConfig(effectEnabled, ceilingDb))
                    .also { it.enabled = true }
                dp.setInputGainbyChannel(0, inputGainDb)
                dp.setInputGainbyChannel(1, inputGainDb)
                Log.i(TAG, "DP sesión ${track.audioSessionId}: control=${dp.hasControl()} enabled=${dp.enabled} inputGain=$inputGainDb")
            }
            val vis = Visualizer(track.audioSessionId)
            visualizer = vis
            Log.i(TAG, "Visualizer prioridad por defecto: enabled=${vis.enabled}")
            vis.scalingMode = Visualizer.SCALING_MODE_AS_PLAYED
            vis.captureSize = 1024
            vis.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(
                        vis: Visualizer?,
                        waveform: ByteArray?,
                        samplingRate: Int
                    ) {
                        if (waveform == null || waveform.isEmpty()) return
                        var sum = 0.0
                        for (byte in waveform) {
                            val s = ((byte.toInt() and 0xFF) - 128) / 128.0
                            sum += s * s
                        }
                        val rms = sqrt(sum / waveform.size).coerceAtLeast(1e-6)
                        levels.add((20.0 * log10(rms)).toFloat())
                    }

                    override fun onFftDataCapture(
                        vis: Visualizer?,
                        fft: ByteArray?,
                        samplingRate: Int
                    ) = Unit
                },
                Visualizer.getMaxCaptureRate() / 2,
                true,
                false
            )
            vis.enabled = true
            track.write(signal, 0, signal.size, AudioTrack.WRITE_BLOCKING)
            track.play()
            Log.i(
                TAG,
                "playState=${track.playState} visualizer=${vis.enabled} muestrasRecibidas>0=${levels.isNotEmpty()}"
            )
            SystemClock.sleep(2_300)
            track.stop()
            track.flush()

            val window = levels.drop(8).dropLast(2)
            Log.i(TAG, "muestras=${levels.size} primeras=${levels.take(5)}")
            check(window.isNotEmpty()) { "Visualizer no entregó muestras" }
            val power = window.map { 10.0.pow(it / 10.0) }.average()
            return (10.0 * log10(power.coerceAtLeast(1e-12))).toFloat()
        } finally {
            runCatching { visualizer?.enabled = false; visualizer?.release() }
            dp?.let { runCatching { it.enabled = false; it.release() } }
        }
    }

    @Test
    fun probeLimiterArgumentOrderRealClampAndSessionZeroAvailability() {
        Log.i(TAG, "Modelo: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} API ${android.os.Build.VERSION.SDK_INT}")

        // --- 1. Lectura de vuelta del limitador tal cual lo construye AuraLineEngine ---
        val track = buildTrack()
        Log.i(TAG, "Sesión propia del AudioTrack: ${track.audioSessionId}")
        try {
            val dp = DynamicsProcessing(
                100, track.audioSessionId, buildConfig(limiterEnabled = true, ceilingDb = -12.5f)
            )
            dp.enabled = true
            val rb = dp.getLimiterByChannelIndex(0)
            val readback = Readback(
                rb.linkGroup, rb.attackTime, rb.releaseTime, rb.ratio, rb.threshold, rb.postGain
            )
            Log.i(
                TAG,
                "readback limitador: link=${readback.linkGroup} attack=${readback.attackTime}ms " +
                    "release=${readback.releaseTime}ms ratio=${readback.ratio} " +
                    "threshold=${readback.threshold}dB postGain=${readback.postGain}dB"
            )
            dp.enabled = false
            dp.release()
        } catch (t: Throwable) {
            Log.e(TAG, "Fallo creando/leyendo el limitador en sesión propia", t)
        }

        // --- 2. ¿El techo -12.5 dBFS recorta de verdad? RMS sin DP / con limitador on ---
        val dry = try {
            measureRms(track, effectEnabled = false, ceilingDb = -12.5f, withDynamicsProcessing = false)
        } catch (t: Throwable) {
            Log.e(TAG, "Medición sin DP falló", t); Float.NaN
        }
        val wet = try {
            measureRms(track, effectEnabled = true, ceilingDb = -12.5f, withDynamicsProcessing = true)
        } catch (t: Throwable) {
            Log.e(TAG, "Medición con limitador falló", t); Float.NaN
        }
        Log.i(TAG, "clamp: off=%.2f dBFS on=%.2f dBFS delta=%.2f dB".format(dry, wet, wet - dry))

        // --- 2b. ¿El Visualizer mide después del DP? Se aplica -12 dB de input gain:
        // si la lectura no baja, el Visualizer está antes del efecto y la sonda de clamp
        // anterior no era concluyente.
        val gainDry = try {
            measureRms(track, effectEnabled = false, ceilingDb = -12.5f, withDynamicsProcessing = false)
        } catch (t: Throwable) {
            Log.e(TAG, "Medición sin DP (ganancia) falló", t); Float.NaN
        }
        val gainWet = try {
            measureRms(
                track,
                effectEnabled = true,
                ceilingDb = -12.5f,
                withDynamicsProcessing = true,
                inputGainDb = -12f
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Medición con inputGain -12 dB falló", t); Float.NaN
        }
        Log.i(
            TAG,
            "orden DP: dry=%.2f dBFS conInputGain-12=%.2f dBFS delta=%.2f dB"
                .format(gainDry, gainWet, gainWet - gainDry)
        )

        // --- 3. Disponibilidad de la cadena global (sesión 0) en este dispositivo ---
        try {
            val dp0 = DynamicsProcessing(0, 0, buildConfig(limiterEnabled = false, ceilingDb = -12.5f))
            dp0.enabled = true
            Log.i(TAG, "DP sesión 0: creado y habilitado OK (control=${dp0.hasControl()})")
            dp0.enabled = false
            dp0.release()
        } catch (t: Throwable) {
            Log.e(TAG, "DP sesión 0: NO disponible: ${t.message}")
        }
        try {
            val eq0 = Equalizer(0, 0)
            Log.i(TAG, "Equalizer sesión 0: creado OK (bandas=${eq0.numberOfBands})")
            eq0.enabled = false
            eq0.release()
        } catch (t: Throwable) {
            Log.e(TAG, "Equalizer sesión 0: NO disponible: ${t.message}")
        }

        runCatching { track.stop(); track.release() }
    }
}
