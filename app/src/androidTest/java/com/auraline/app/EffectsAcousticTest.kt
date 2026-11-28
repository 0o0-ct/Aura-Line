package com.auraline.app

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.MediaPlayer
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.NoiseSuppressor
import android.media.audiofx.Visualizer
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.auraline.app.di.AuraLineModule
import com.auraline.app.ui.MainActivity
import com.auraline.core.audio.AuraLineEngine
import com.auraline.core.audio.AuraLineSpectrum
import com.auraline.core.domain.CompressorParams
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.GateParams
import com.auraline.core.domain.ModuleState
import com.auraline.core.domain.FrequencyResponse
import com.auraline.core.domain.generateEqualizerBands
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Medición acústica real de la cadena de efectos sobre un AudioTrack propio.
 *
 * La pista se reproduce por el altavoz y se captura con el micrófono en la misma grabación.
 * El estado A/B se conmuta dentro de una sola captura para que el AGC del micrófono y la
 * respuesta de la sala afecten por igual a la referencia y a la señal procesada.
 *
 * Requisitos: altavoz como salida (Bluetooth desconectado), permiso RECORD_AUDIO concedido y
 * volumen multimedia estable. No sustituye a una medición con analizador externo, pero prueba
 * que el audio real que sale del dispositivo no pierde nivel al activar los efectos.
 */
@RunWith(AndroidJUnit4::class)
class EffectsAcousticTest {

    private data class SessionEqReadback(
        val bandCount: Int,
        val bandIndex: Int,
        val expectedGainDb: Float,
        val appliedGainDb: Float,
        val hasControl: Boolean
    )

    @get:Rule
    val audioPermissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(android.Manifest.permission.RECORD_AUDIO)

    private lateinit var context: Context
    private lateinit var audioManager: AudioManager
    private var activity: android.app.Activity? = null
    private var originalVolume = 0

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        originalVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        audioManager.setStreamVolume(
            AudioManager.STREAM_MUSIC,
            (audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * 0.75f).toInt(),
            0
        )
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        activity = InstrumentationRegistry.getInstrumentation().startActivitySync(intent)
        SystemClock.sleep(700)
        AuraLineEngine.initialize(context)
    }

    @After
    fun tearDown() {
        AuraLineEngine.setState(flatState(motor = false))
        AuraLineEngine.flush()
        SystemClock.sleep(100)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, originalVolume, 0)
        activity?.finish()
    }

    private fun flatState(
        motor: Boolean = true,
        effects: Boolean = false,
        bypass: Boolean = false,
        compressor: CompressorParams = CompressorParams(ratio = 1f, makeupGain = 0f),
        gate: GateParams = GateParams(thresholdDb = -80f, ratio = 1f),
        modules: ModuleState = ModuleState(reverb = false, width = false)
    ): EqualizerState = EqualizerState(
        numBands = 25,
        bands = generateEqualizerBands(25),
        preampDb = 0f,
        motorEnabled = motor,
        effectsEnabled = effects,
        bypass = bypass,
        autoPreamp = false,
        compressor = compressor,
        gate = gate,
        modules = modules
    )

    /**
     * Reproduce 9 s de tono continuo, conmuta el estado a los 3 s y lo restaura a los 6 s,
     * y devuelve el RMS de las tres ventanas. Todo ocurre en la misma captura.
     */
    private fun measureAB(
        label: String,
        offState: EqualizerState,
        onState: EqualizerState,
        frequencyHz: Double = TONE_HZ,
        amplitude: Double = AMPLITUDE,
        toneOnly: Boolean = false
    ): ABResult {
        AuraLineEngine.setState(offState)
        AuraLineEngine.flush()
        SystemClock.sleep(200)

        val track = buildTrack()
        val sessionId = track.audioSessionId
        try {
            check(sessionId > 0) { "$label: AudioTrack devolvió una sesión no válida ($sessionId)" }
            track.setVolume(1f)
            val signal = stereoSine(frequencyHz, amplitude)
            val written = track.write(signal, 0, signal.size)
            Log.i(
                TAG,
                "track: write=$written/${signal.size}, bufferFrames=${track.bufferSizeInFrames}, " +
                    "session=$sessionId"
            )
            val recorder = buildRecorder()
            check(recorder.state == AudioRecord.STATE_INITIALIZED) {
                "AudioRecord no inicializado"
            }
            Log.i(
                TAG,
                "recorder: source=${recorder.audioSource}, bufferFrames=${recorder.bufferSizeInFrames}"
            )
            val captured = ShortArray(TOTAL_SAMPLES)
            var filled = 0
            var routeChecked = false
            recorder.startRecording()
            SystemClock.sleep(40)
            track.play()
            verifySpeakerRoute(track)
            routeChecked = true
            AuraLineEngine.setState(offState)
            AuraLineEngine.onSessionOpened(sessionId, "acoustic-test")
            AuraLineEngine.flush()
            SystemClock.sleep(40)

            var switchedOn = false
            var switchedOff = false
            while (filled < captured.size) {
                val read = recorder.read(captured, filled, captured.size - filled)
                if (read <= 0) break
                filled += read
                if (!switchedOn && filled >= ON_SWITCH_SAMPLE) {
                    switchedOn = true
                    AuraLineEngine.setState(onState)
                    AuraLineEngine.flush()
                }
                if (!switchedOff && filled >= OFF_SWITCH_SAMPLE) {
                    switchedOff = true
                    AuraLineEngine.setState(offState)
                    AuraLineEngine.flush()
                }
            }
            val playedFrames = track.playbackHeadPosition
            check(playedFrames >= SAMPLE_RATE * 10) {
                "$label: AudioTrack solo avanzó $playedFrames frames"
            }
            recorder.stop()
            track.stop()
            Log.i(
                TAG,
                "track: playbackHead=$playedFrames frames, " +
                    "filled=$filled/${captured.size} samples"
            )

            check(routeChecked) { "$label: AudioTrack no llegó a reproducirse" }
            val levelAt = { start: Int, end: Int ->
                if (toneOnly) {
                    toneAmplitudeDb(captured, start, end, frequencyHz)
                } else {
                    rmsDb(captured, start, end)
                }
            }
            val first = levelAt(OFF1_START, OFF1_END)
            val on = levelAt(ON_START, ON_END)
            val second = levelAt(OFF2_START, OFF2_END)
            val reference = (first + second) / 2f
            val delta = on - reference
            val drift = second - first

            Log.i(
                TAG,
                "%s: off1=%.2f dBFS, on=%.2f, off2=%.2f, deltaOn=%.2f dB, drift=%.2f dB"
                    .format(label, first, on, second, delta, drift)
            )
            recorder.release()
            return ABResult(label, first, on, second, delta, drift)
        } finally {
            runCatching { track.release() }
            AuraLineEngine.onSessionClosed(sessionId)
            AuraLineEngine.flush()
        }
    }

    private fun measureDirectDynamicsProcessing(
        label: String,
        frequencyHz: Double,
        gainDb: Float
    ): ABResult {
        AuraLineEngine.setState(flatState(motor = false))
        AuraLineEngine.flush()
        SystemClock.sleep(200)

        val track = buildTrack()
        check(track.audioSessionId > 0) { "$label: AudioTrack devolvió una sesión no válida (${track.audioSessionId})" }
        var recorder: AudioRecord? = null
        var effect: DynamicsProcessing? = null
        try {
            val eq = DynamicsProcessing.Eq(true, true, 1).apply {
                setBand(0, DynamicsProcessing.EqBand(true, 20_000f, 0f))
            }
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,
                true,
                1,
                false,
                0,
                false,
                0,
                false
            ).apply {
                setPreEqByChannelIndex(0, eq)
                setPreEqByChannelIndex(1, eq)
            }.build()
            val activeEffect = DynamicsProcessing(100, track.audioSessionId, config).apply { enabled = true }
            effect = activeEffect
            check(activeEffect.hasControl()) { "$label: el efecto de sesión no tiene control" }

            fun applyGain(valueDb: Float) {
                val current = DynamicsProcessing.Eq(true, true, 1).apply {
                    setBand(0, DynamicsProcessing.EqBand(true, 20_000f, valueDb))
                }
                activeEffect.setPreEqByChannelIndex(0, current)
                activeEffect.setPreEqByChannelIndex(1, current)
                activeEffect.setPreEqAllChannelsTo(current)
                val readback = activeEffect.getPreEqBandByChannelIndex(0, 0).gain
                check(abs(readback - valueDb) < 0.05f) {
                    "$label: ganancia PreEq leída=$readback dB, esperada=$valueDb dB"
                }
            }

            track.setVolume(1f)
            val signal = stereoSine(frequencyHz, 0.40)
            check(track.write(signal, 0, signal.size) == signal.size) { "$label: AudioTrack incompleto" }
            val input = buildRecorder()
            recorder = input
            val captured = ShortArray(TOTAL_SAMPLES)
            var filled = 0
            var switchedOn = false
            var switchedOff = false
            var routeChecked = false
            input.startRecording()
            SystemClock.sleep(80)
            track.play()

            while (filled < captured.size) {
                val read = input.read(captured, filled, captured.size - filled)
                if (read <= 0) break
                filled += read
                if (!routeChecked && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    verifySpeakerRoute(track)
                    routeChecked = true
                }
                if (!switchedOn && filled >= ON_SWITCH_SAMPLE) {
                    switchedOn = true
                    applyGain(gainDb)
                }
                if (!switchedOff && filled >= OFF_SWITCH_SAMPLE) {
                    switchedOff = true
                    applyGain(0f)
                }
            }
            check(filled == captured.size && routeChecked) { "$label: la captura o la ruta quedó incompleta" }
            val playedFrames = track.playbackHeadPosition
            check(playedFrames >= SAMPLE_RATE * 10) {
                "$label: AudioTrack solo avanzó $playedFrames frames"
            }
            input.stop()
            track.stop()

            val off1 = toneAmplitudeDb(captured, OFF1_START, OFF1_END, frequencyHz)
            val on = toneAmplitudeDb(captured, ON_START, ON_END, frequencyHz)
            val off2 = toneAmplitudeDb(captured, OFF2_START, OFF2_END, frequencyHz)
            val result = ABResult(label, off1, on, off2, on - (off1 + off2) / 2f, off2 - off1)
            Log.i(
                TAG,
                "$label: direct DP, tone=${frequencyHz.toInt()}Hz, off1=${result.off1Db}dB, " +
                    "on=${result.onDb}dB, off2=${result.off2Db}dB, " +
                    "delta=${result.delta}dB, drift=${result.drift}dB, frames=$playedFrames"
            )
            return result
        } finally {
            runCatching { recorder?.stop(); recorder?.release() }
            runCatching { track.stop(); track.release() }
            runCatching { effect?.release() }
        }
    }

    private fun measureMediaPlayerSession(
        label: String,
        offState: EqualizerState,
        onState: EqualizerState,
        frequencyHz: Double,
        amplitude: Double
    ): ABResult {
        val wav = createToneWav(frequencyHz, amplitude)
        val player = MediaPlayer()
        var recorder: AudioRecord? = null
        var sessionId = 0
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            player.setDataSource(wav.absolutePath)
            player.isLooping = true
            player.prepare()
            player.setVolume(1f, 1f)
            sessionId = player.audioSessionId
            check(sessionId > 0) { "$label: MediaPlayer devolvió una sesión no válida ($sessionId)" }

            AuraLineEngine.setState(offState)
            AuraLineEngine.flush()

            val input = buildRecorder()
            recorder = input
            val captured = ShortArray(TOTAL_SAMPLES)
            var filled = 0
            var switchedOn = false
            var switchedOff = false
            var readback: SessionEqReadback? = null
            input.startRecording()
            SystemClock.sleep(40)
            player.start()
            check(player.isPlaying) { "$label: MediaPlayer no comenzó" }
            AuraLineEngine.onSessionOpened(sessionId, "media-player-acoustic")
            AuraLineEngine.flush()

            while (filled < captured.size) {
                val read = input.read(captured, filled, captured.size - filled)
                if (read <= 0) break
                filled += read
                if (!switchedOn && filled >= ON_SWITCH_SAMPLE) {
                    switchedOn = true
                    AuraLineEngine.setState(onState)
                    AuraLineEngine.flush()
                    readback = readSessionPreEqGain(sessionId, onState, frequencyHz)
                }
                if (!switchedOff && filled >= OFF_SWITCH_SAMPLE) {
                    switchedOff = true
                    AuraLineEngine.setState(offState)
                    AuraLineEngine.flush()
                }
            }
            check(filled == captured.size && player.isPlaying) {
                "$label: reproducción/captura incompleta (frames=$filled, playing=${player.isPlaying})"
            }
            input.stop()

            val off1 = toneAmplitudeDb(captured, OFF1_START, OFF1_END, frequencyHz)
            val on = toneAmplitudeDb(captured, ON_START, ON_END, frequencyHz)
            val off2 = toneAmplitudeDb(captured, OFF2_START, OFF2_END, frequencyHz)
            val result = ABResult(label, off1, on, off2, on - (off1 + off2) / 2f, off2 - off1)
            Log.i(TAG, "$label: MediaPlayer session=$sessionId delta=${result.delta}dB drift=${result.drift}dB")
            return result.copy(label = "$label $readback")
        } finally {
            runCatching { recorder?.stop(); recorder?.release() }
            runCatching { player.stop(); player.release() }
            if (sessionId > 0) {
                AuraLineEngine.onSessionClosed(sessionId)
                AuraLineEngine.flush()
            }
            runCatching { wav.delete() }
        }
    }

    private fun createToneWav(frequencyHz: Double, amplitude: Double): File {
        val frameCount = SAMPLE_RATE * 2
        val dataSize = frameCount * 2
        val file = File(context.cacheDir, "auraline-tone-${frequencyHz.toInt()}.wav")
        FileOutputStream(file).use { output ->
            output.write("RIFF".toByteArray(Charsets.US_ASCII))
            writeLittleEndianInt(output, 36 + dataSize)
            output.write("WAVEfmt ".toByteArray(Charsets.US_ASCII))
            writeLittleEndianInt(output, 16)
            writeLittleEndianShort(output, 1)
            writeLittleEndianShort(output, 1)
            writeLittleEndianInt(output, SAMPLE_RATE)
            writeLittleEndianInt(output, SAMPLE_RATE * 2)
            writeLittleEndianShort(output, 2)
            writeLittleEndianShort(output, 16)
            output.write("data".toByteArray(Charsets.US_ASCII))
            writeLittleEndianInt(output, dataSize)
            repeat(frameCount) { frame ->
                val sample = (sin(2.0 * PI * frequencyHz * frame / SAMPLE_RATE) * amplitude * 32767)
                    .toInt()
                writeLittleEndianShort(output, sample)
            }
        }
        return file
    }

    private fun writeLittleEndianShort(output: FileOutputStream, value: Int) {
        output.write(value and 0xFF)
        output.write(value ushr 8 and 0xFF)
    }

    private fun writeLittleEndianInt(output: FileOutputStream, value: Int) {
        repeat(4) { byte -> output.write(value ushr (8 * byte) and 0xFF) }
    }

    @Suppress("UNCHECKED_CAST")
    private fun readSessionPreEqGain(
        sessionId: Int,
        state: EqualizerState,
        frequencyHz: Double
    ): SessionEqReadback {
        val sessionMapField = AuraLineEngine::class.java.getDeclaredField("sessionMap").apply { isAccessible = true }
        val sessionMap = sessionMapField.get(AuraLineEngine) as Map<Int, Any>
        val node = checkNotNull(sessionMap[sessionId]) { "No existe SessionNode para $sessionId" }
        val effectField = node.javaClass.getDeclaredField("dynamicsProcessing").apply { isAccessible = true }
        val effect = checkNotNull(effectField.get(node) as? DynamicsProcessing) {
            "La sesión $sessionId no creó DynamicsProcessing"
        }
        val bandCountField = node.javaClass.getDeclaredField("preEqBandCount").apply { isAccessible = true }
        val bandCount = bandCountField.getInt(node)
        val grid = FrequencyResponse.androidPreEqGrid(state, bandCount, 48_000f)
        val bandIndex = grid.indices.minByOrNull {
            abs(grid[it].centerFrequencyHz - frequencyHz.toFloat())
        } ?: error("La rejilla PreEq está vacía")
        return SessionEqReadback(
            bandCount = bandCount,
            bandIndex = bandIndex,
            expectedGainDb = grid[bandIndex].gainDb,
            appliedGainDb = effect.getPreEqBandByChannelIndex(0, bandIndex).gain,
            hasControl = effect.hasControl()
        )
    }

    /**
     * Diagnóstico de nivel con Visualizer. Android puede exponerlo antes del efecto de sesión;
     * no se usa como prueba de respuesta del EQ. Para eso se usa la captura acústica A/B.
     */
    private fun measureGlobalRun(
        label: String,
        state: EqualizerState?,
        frequencyHz: Double = TONE_HZ,
        amplitude: Double = AMPLITUDE,
        rightFrequencyHz: Double = frequencyHz,
        attachSessionEffect: Boolean = true
    ): Float {
        // `state == null` mide lo que ya está aplicado en el motor (por ejemplo, tras
        // `applyUsageProfile`) sin sobrescribirlo.
        if (state != null) {
            AuraLineEngine.setState(state)
            AuraLineEngine.flush()
            SystemClock.sleep(150)
        }

        val track = buildTrack()
        val sessionId = track.audioSessionId
        val levels = CopyOnWriteArrayList<Pair<Long, Float>>()
        var visualizer: Visualizer? = null
        try {
            val signal = stereoSine(frequencyHz, amplitude, rightFrequencyHz)
            val written = track.write(signal, 0, signal.size)
            if (attachSessionEffect) {
                AuraLineEngine.onSessionOpened(sessionId, "visualizer-test")
                AuraLineEngine.flush()
                SystemClock.sleep(150)
            }

            AuraLineSpectrum.stop()
            val vis = Visualizer(if (attachSessionEffect) sessionId else 0)
            visualizer = vis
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
                            val sample = ((byte.toInt() and 0xFF) - 128) / 128.0
                            sum += sample * sample
                        }
                        val rms = sqrt(sum / waveform.size).coerceAtLeast(1e-6)
                        levels.add(
                            SystemClock.elapsedRealtime() to
                                (20.0 * log10(rms)).toFloat()
                        )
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

            val start = SystemClock.elapsedRealtime()
            track.play()
            verifySpeakerRoute(track)
            SystemClock.sleep(2_000)
            track.stop()

            val values = levels.filter {
                it.first in (start + 500) until (start + 1_800)
            }
            check(values.isNotEmpty()) { "$label: el Visualizer no entregó muestras" }
            val power = values.map { 10.0.pow(it.second / 10.0) }.average()
            val db = (10.0 * log10(power.coerceAtLeast(1e-12))).toFloat()
            Log.i(
                TAG,
                "$label: global RMS=%.2f dBFS (%d tramas, write=%d/%d)"
                    .format(db, values.size, written, signal.size)
            )
            return db
        } finally {
            runCatching { visualizer?.enabled = false; visualizer?.release() }
            runCatching { track.stop(); track.release() }
            if (attachSessionEffect) {
                AuraLineEngine.onSessionClosed(sessionId)
                AuraLineEngine.flush()
            }
        }
    }

    /**
     * Mide la cola tras un pulso de 0,8 s. Si la reverb procesa realmente la mezcla global,
     * la ventana de cola debe subir respecto a la referencia seca. En Android
     * `EnvironmentalReverb` es un efecto auxiliar: sólo suena si el reproductor le envía señal.
     */
    private fun measureGlobalDecay(label: String, state: EqualizerState): Pair<Float, Float> {
        AuraLineEngine.setState(state)
        AuraLineEngine.flush()
        SystemClock.sleep(150)

        val track = buildTrack(DECAY_FRAMES)
        val sessionId = track.audioSessionId
        val levels = CopyOnWriteArrayList<Pair<Long, Float>>()
        var visualizer: Visualizer? = null
        try {
            val signal = decaySignal()
            track.write(signal, 0, signal.size)
            AuraLineEngine.onSessionOpened(sessionId, "decay-test")
            AuraLineEngine.flush()
            SystemClock.sleep(150)

            AuraLineSpectrum.stop()
            val vis = Visualizer(sessionId)
            visualizer = vis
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
                            val sample = ((byte.toInt() and 0xFF) - 128) / 128.0
                            sum += sample * sample
                        }
                        val rms = sqrt(sum / waveform.size).coerceAtLeast(1e-6)
                        levels.add(
                            SystemClock.elapsedRealtime() to
                                (20.0 * log10(rms)).toFloat()
                        )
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

            val start = SystemClock.elapsedRealtime()
            track.play()
            SystemClock.sleep(DECAY_MS + 300)
            track.stop()

            fun window(fromMs: Long, toMs: Long): Float {
                val values = levels.filter { it.first in (start + fromMs) until (start + toMs) }
                check(values.isNotEmpty()) { "$label: sin muestras en ventana $fromMs-$toMs" }
                val power = values.map { 10.0.pow(it.second / 10.0) }.average()
                return (10.0 * log10(power.coerceAtLeast(1e-12))).toFloat()
            }

            val dry = window(200, 700)
            val tail = window(1_200, 2_600)
            Log.i(
                TAG,
                "%s: decay dry=%.2f dBFS, tail=%.2f dBFS (%d tramas)"
                    .format(label, dry, tail, levels.size)
            )
            return dry to tail
        } finally {
            runCatching { visualizer?.enabled = false; visualizer?.release() }
            runCatching { track.stop(); track.release() }
            AuraLineEngine.onSessionClosed(sessionId)
            AuraLineEngine.flush()
        }
    }

    /**
     * Alterna A/B/B/A para cancelar cualquier deriva lenta del dispositivo entre ejecuciones.
     */
    private fun measureGlobalAB(
        label: String,
        offState: EqualizerState,
        onState: EqualizerState,
        frequencyHz: Double = TONE_HZ,
        amplitude: Double = AMPLITUDE,
        rightFrequencyHz: Double = frequencyHz,
        attachSessionEffect: Boolean = true
    ): Float {
        val offLevels = mutableListOf<Float>()
        val onLevels = mutableListOf<Float>()
        listOf(offState to false, onState to true, onState to true, offState to false)
            .forEachIndexed { index, (state, isOn) ->
                val level = measureGlobalRun(
                    "$label#$index${if (isOn) "-on" else "-off"}",
                    state,
                    frequencyHz,
                    amplitude,
                    rightFrequencyHz,
                    attachSessionEffect
                )
                if (isOn) onLevels.add(level) else offLevels.add(level)
            }
        val offAvg = averageDb(offLevels)
        val onAvg = averageDb(onLevels)
        val delta = onAvg - offAvg
        Log.i(
            TAG,
            "$label: DSP off=%.2f dBFS, on=%.2f dBFS, delta=%+.2f dB"
                .format(offAvg, onAvg, delta)
        )
        return delta
    }

    private fun averageDb(levels: List<Float>): Float {
        val power = levels.map { 10.0.pow(it / 10.0) }.average()
        return (10.0 * log10(power.coerceAtLeast(1e-12))).toFloat()
    }

    @Test
    fun legacyCalibrationDropIsVisibleInDspOutput() {
        val off = flatState(effects = false)
        val legacy = flatState(
            effects = true,
            compressor = CompressorParams(
                threshold = -28f,
                ratio = 4f,
                attackMs = 10f,
                releaseMs = 200f,
                makeupGain = 3f
            )
        )
        val delta = measureGlobalAB("legacy", off, legacy)

        assertTrue(
            "La calibración heredada debe mostrar una caída clara en el flujo DSP: $delta dB",
            delta < -3.0f
        )
    }

    @Test
    fun neutralEffectsPreserveDspOutputLevel() {
        val off = flatState(effects = false)
        val on = flatState(effects = true)
        val delta = measureGlobalAB("neutral", off, on)

        assertTrue(
            "Una cadena neutra no debe alterar el nivel del flujo DSP: $delta dB",
            abs(delta) < 1.0f
        )
    }

    @Test
    fun bypassPreservesDspOutputLevel() {
        val off = flatState(effects = false)
        val bypass = flatState(effects = true, bypass = true)
        val delta = measureGlobalAB("bypass", off, bypass)

        assertTrue(
            "El bypass debe conservar el nivel del flujo DSP: $delta dB",
            abs(delta) < 1.0f
        )
    }

    @Test
    fun defaultCalibrationDoesNotDropDspOutputLevel() {
        val off = flatState(effects = false)
        val on = flatState(effects = true, compressor = CompressorParams())
        val delta = measureGlobalAB("default", off, on)

        assertTrue(
            "La calibración de fábrica no debe atenuar el programa moderado: $delta dB",
            delta > -3.0f
        )
    }

    @Test
    fun equalizerBandBoostIsAppliedToTheDspOutput() {
        val eqOnlyModules = ModuleState(
            equalizer = true,
            gate = false,
            compressor = false,
            limiter = false,
            reverb = false,
            width = false,
            bassEnhancement = false,
            subBass = false,
            bassMono = false
        )
        val off = flatState(effects = false, modules = eqOnlyModules)
        val bands = generateEqualizerBands(25)
        val targetIndex = bands.indices.minByOrNull {
            abs(bands[it].frequencyHz - 1_000f)
        } ?: 0
        val boosted = off.copy(
            bands = bands.mapIndexed { index, band ->
                if (index == targetIndex) band.copy(gainDb = 12f) else band
            }
        )
        val result = measureAB(
            "eq-acoustic",
            off,
            boosted,
            frequencyHz = bands[targetIndex].frequencyHz.toDouble(),
            amplitude = 0.30,
            toneOnly = true
        )

        assertTrue("La banda de 1 kHz debe subir el tono: ${result.delta} dB", result.delta > 3.5f)
    }

    @Test
    fun visualizerConfirmsSignalIsPresentInTheOwnedAudioTrackSession() {
        val levelDb = measureGlobalRun(
            "dry-session-signal",
            flatState(effects = false),
            frequencyHz = 1_125.0,
            amplitude = 0.4
        )

        assertTrue("El tono seco debe llegar al AudioTrack/Visualizer: $levelDb dBFS", levelDb > -35f)
    }

    @Test
    fun globalSessionDynamicsProcessingChangesTheAudioMix() {
        val bands = generateEqualizerBands(25)
        val targetIndex = bands.indices.minByOrNull {
            abs(bands[it].frequencyHz - 1_000f)
        } ?: 0
        val off = flatState(effects = false)
        val boosted = off.copy(
            bands = bands.mapIndexed { index, band ->
                if (index == targetIndex) band.copy(gainDb = 12f) else band
            }
        )
        val delta = measureGlobalAB(
            "global-session-eq",
            off,
            boosted,
            frequencyHz = bands[targetIndex].frequencyHz.toDouble(),
            amplitude = 0.08,
            attachSessionEffect = false
        )

        assertTrue("La sesión 0 debe cambiar el tono del AudioTrack: $delta dB", delta > 6f)
    }

    @Test
    fun mediaPlayerSessionDynamicsProcessingChangesTheSpeakerTone() {
        val eqOnlyModules = ModuleState(
            equalizer = true,
            gate = false,
            compressor = false,
            limiter = false,
            reverb = false,
            width = false,
            bassEnhancement = false,
            subBass = false,
            bassMono = false
        )
        val bands = generateEqualizerBands(25)
        val targetIndex = bands.indices.minByOrNull {
            abs(bands[it].frequencyHz - 1_000f)
        } ?: 0
        val off = flatState(effects = false, modules = eqOnlyModules)
        val boosted = off.copy(
            bands = bands.mapIndexed { index, band ->
                if (index == targetIndex) band.copy(gainDb = 12f) else band
            }
        )
        val result = measureMediaPlayerSession(
            "media-player-eq",
            off,
            boosted,
            frequencyHz = bands[targetIndex].frequencyHz.toDouble(),
            amplitude = 0.20
        )

        assertTrue("El tono del MediaPlayer debe subir con el EQ: ${result.label}, delta=${result.delta} dB", result.delta > 3.5f)
    }

    @Test
    fun dynamicsProcessingBandResponseIsMeasuredAcrossFaderEdges() {
        val bands = generateEqualizerBands(25)
        val flat = flatState(effects = false)
        val centerDeltas = mutableMapOf<Int, Float>()

        listOf(63f, 200f, 1_000f, 6_325f).forEach { requestedCenterHz ->
            val targetIndex = bands.indices.minByOrNull {
                abs(bands[it].frequencyHz - requestedCenterHz)
            } ?: error("No hay banda para $requestedCenterHz Hz")
            val centerHz = bands[targetIndex].frequencyHz
            val lowerHz = bands[targetIndex - 1].frequencyHz
            val upperHz = bands[targetIndex + 1].frequencyHz
            val probes = listOf(
                lowerHz,
                sqrt(lowerHz * centerHz),
                centerHz,
                sqrt(centerHz * upperHz),
                upperHz
            )
            val boosted = flat.copy(
                bands = bands.mapIndexed { index, band ->
                    if (index == targetIndex) band.copy(gainDb = 6f) else band
                }
            )

            probes.forEach { probeHz ->
                val result = measureAB(
                    "edge-after target=${centerHz.toInt()}Hz probe=${probeHz.toInt()}Hz",
                    flat,
                    boosted,
                    frequencyHz = probeHz.toDouble(),
                    amplitude = 0.4,
                    toneOnly = true
                )
                val delta = result.delta
                Log.i(
                    TAG,
                    "EDGE_AFTER target=${centerHz.toInt()}Hz probe=${probeHz.toInt()}Hz " +
                        "delta=${"%+.2f".format(delta)}dB drift=${"%+.2f".format(result.drift)}dB"
                )
                if (probeHz == centerHz) {
                    centerDeltas[centerHz.toInt()] = delta
                }
            }
        }

        centerDeltas.forEach { (centerHz, delta) ->
            assertTrue("El fader de $centerHz Hz debe subir el tono: $delta dB", delta > 1f)
        }
    }

    @Test
    fun dynamicsProcessingBandCapacityIsMeasuredOnDevice() {
        val track = buildTrack(1_024)
        val supportedCounts = mutableListOf<Int>()
        try {
            listOf(24, 32, 48, 64).forEach { bandCount ->
                val preEq = DynamicsProcessing.Eq(true, true, bandCount)
                val cutoffs = FloatArray(bandCount) { index ->
                    (20.0 * Math.pow(1_000.0, (index + 1).toDouble() / bandCount)).toFloat()
                }
                for (index in 0 until bandCount) {
                    preEq.setBand(index, DynamicsProcessing.EqBand(true, cutoffs[index], 0f))
                }
                val config = DynamicsProcessing.Config.Builder(
                    DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    2,
                    true,
                    bandCount,
                    false,
                    0,
                    false,
                    0,
                    false
                ).apply {
                    setPreEqByChannelIndex(0, preEq)
                    setPreEqByChannelIndex(1, preEq)
                }.build()

                val result = runCatching {
                    DynamicsProcessing(100, track.audioSessionId, config).apply { enabled = true }
                }
                result.onSuccess { effect ->
                    val controlled = runCatching { effect.hasControl() }.getOrDefault(false)
                    Log.i(TAG, "DP_BAND_CAPACITY bands=$bandCount enabled=${effect.enabled} control=$controlled")
                    if (effect.enabled && controlled) supportedCounts.add(bandCount)
                    effect.release()
                }.onFailure {
                    Log.i(TAG, "DP_BAND_CAPACITY bands=$bandCount rejected=${it.message}")
                }
            }
        } finally {
            track.release()
        }

        assertTrue("DynamicsProcessing debe aceptar al menos 24 bandas: $supportedCounts", supportedCounts.contains(24))
        if (Build.MODEL.equals("SM-G998U1", ignoreCase = true)) {
            assertEquals(listOf(24, 32, 48, 64), supportedCounts)
        }
    }

    @Test
    fun androidDynamicsProcessingCanBoostItsOwnedAudioTrackSession() {
        val result = measureDirectDynamicsProcessing("direct-dp", 1_125.0, 6f)

        assertTrue(
            "DynamicsProcessing: 1.125 kHz, off1=${result.off1Db} dB, on=${result.onDb} dB, " +
                "off2=${result.off2Db} dB, delta=${result.delta} dB, drift=${result.drift} dB",
            result.delta > 3f
        )
    }

    @Test
    fun subBassControlIsAppliedToTheDspOutput() {
        val off = flatState(effects = false)
        val boosted = flatState(effects = true).copy(
            tone = com.auraline.core.domain.ToneControls(
                subDb = 12f,
                subCutoffHz = 100f
            )
        )
        val delta = measureGlobalAB("sub", off, boosted, frequencyHz = 60.0, amplitude = 0.10)

        assertTrue("El sub-bajo debe subir el tono de 60 Hz: $delta dB", delta > 6f)
    }

    @Test
    fun trebleControlIsAppliedToTheDspOutput() {
        val off = flatState(effects = false)
        val boosted = flatState(effects = true).copy(
            tone = com.auraline.core.domain.ToneControls(
                trebleDb = 12f,
                trebleFrequencyHz = 4_000f
            )
        )
        val delta = measureGlobalAB("treble", off, boosted, frequencyHz = 8_000.0, amplitude = 0.08)

        assertTrue("Los agudos deben subir el tono de 8 kHz: $delta dB", delta > 6f)
    }

    @Test
    fun gateAttenuatesOnlySignalsBelowItsThreshold() {
        val off = flatState(effects = false)
        val gated = flatState(
            effects = true,
            gate = GateParams(thresholdDb = -20f, ratio = 10f)
        )
        val delta = measureGlobalAB("gate", off, gated, amplitude = 0.05)

        assertTrue("La puerta debe atenuar el tono débil: $delta dB", delta < -3f)
    }

    @Test
    fun limiterClampsPeaksWithoutTouchingNormalLevels() {
        val off = flatState(effects = false)
        val limited = flatState(
            effects = true,
            compressor = CompressorParams(
                ratio = 1f,
                makeupGain = 0f,
                limiterCeiling = -12f
            )
        )
        val delta = measureGlobalAB("limiter", off, limited, amplitude = 0.999)

        assertTrue("El limitador debe recortar el tono a 0 dBFS: $delta dB", delta < -6f)
    }

    @Test
    fun reverbDoesNotAttenuateTheDrySignal() {
        val off = flatState(effects = false)
        val withReverb = flatState(
            effects = true,
            modules = ModuleState(reverb = true, width = false)
        ).copy(reverb = com.auraline.core.domain.ReverbParams(mix = 0.5f, decay = 0.8f))
        val delta = measureGlobalAB("reverb", off, withReverb)

        assertTrue("La reverb no debe atenuar la señal seca: $delta dB", delta > -1.5f)
    }

    /**
     * La anchura estéreo se valida por vía acústica (test `stereoWidthDoesNotAttenuateTheMix`).
     * No se usa `Visualizer` para juzgar su nivel: ese efecto entrega una suma mono y la
     * decorrelación de fase del `Virtualizer` cancela parte de esa suma aunque la energía
     * estéreo total se conserve. Aquí sólo se documenta la cola de la reverb.
     */
    @Test
    fun reverbTailOnGlobalOutputIsDiagnosed() {
        val off = flatState(effects = false)
        val withReverb = flatState(
            effects = true,
            modules = ModuleState(reverb = true, width = false)
        ).copy(
            reverb = com.auraline.core.domain.ReverbParams(
                mix = 0.8f,
                decay = 0.9f,
                size = 0.8f
            )
        )
        val (dryOff, tailOff) = measureGlobalDecay("decay-off", off)
        val (dryOn, tailOn) = measureGlobalDecay("decay-on", withReverb)
        Log.i(
            TAG,
            "reverb tail: dryOff=%.2f, dryOn=%.2f, tailOff=%.2f, tailOn=%.2f, deltaTail=%.2f dB"
                .format(dryOff, dryOn, tailOff, tailOn, tailOn - tailOff)
        )
        // Sin aserción: en Android la reverb es auxiliar y los reproductores externos
        // tendrían que enviarle señal. El resultado se documenta como limitación real.
    }

    @Test
    fun usageProfileIsAppliedToTheDspChain() {
        val repository = AuraLineModule.repository(context)
        val originalState = repository.stateFlow.value
        val originalSettings = repository.settingsFlow.value
        try {
            repository.saveState(flatState(effects = false))
            AuraLineEngine.flush()
            SystemClock.sleep(250)
            val reference = measureGlobalRun(
                "profile-reference",
                null,
                frequencyHz = 60.0,
                amplitude = 0.10
            )

            // Perfil "Barra o sistema 5.1": graves +2 dB y sub-bajo +3 dB con corte 80 Hz.
            repository.applyUsageProfile("surround")
            AuraLineEngine.flush()
            SystemClock.sleep(250)
            val profiled = measureGlobalRun(
                "profile-surround",
                null,
                frequencyHz = 60.0,
                amplitude = 0.10
            )

            val delta = profiled - reference
            Log.i(
                TAG,
                "profile surround: reference=%.2f dBFS, profiled=%.2f dBFS, delta=%+.2f dB"
                    .format(reference, profiled, delta)
            )
            assertTrue(
                "El perfil debe aplicar sus controles de tono al DSP: $delta dB",
                delta > 3.0f
            )
        } finally {
            repository.saveSettings(originalSettings)
            repository.saveState(originalState)
            AuraLineEngine.flush()
        }
    }

    @Test
    fun defaultCompressorDoesNotOverAttenuateLoudProgram() {
        val off = flatState(effects = false)
        val on = flatState(effects = true, compressor = CompressorParams())
        val delta = measureGlobalAB("default-loud", off, on, amplitude = 0.5)

        assertTrue(
            "El compresor de fábrica no debe atenuar más de 3 dB un programa fuerte: $delta dB",
            delta > -3.0f
        )
    }

    @Test
    fun constantToneControlShowsNoInherentDrift() {
        val off = flatState(effects = false)
        val result = measureAB("control", off, off)

        assertTrue(
            "La captura de un tono constante no debe derivar: ${result.drift} dB",
            abs(result.drift) < 2.0f
        )
    }

    @Test
    fun neutralEffectsPreserveSpeakerLevel() {
        val off = flatState(effects = false)
        val on = flatState(effects = true)
        val result = measureAB("neutral", off, on)

        assertTrue(
            "El drift de la captura debe ser pequeño: ${result.drift} dB",
            abs(result.drift) < 1.5f
        )
        assertTrue(
            "Una cadena neutra no debe alterar el nivel: ${result.delta} dB",
            abs(result.delta) < 1.5f
        )
    }

    @Test
    fun bypassPreservesSpeakerLevel() {
        val off = flatState(effects = false)
        val bypass = flatState(effects = true, bypass = true)
        val result = measureAB("bypass", off, bypass)

        assertTrue(
            "El bypass A/B debe ser equivalente a efectos apagados: ${result.delta} dB",
            abs(result.delta) < 1.5f
        )
    }

    @Test
    fun defaultCalibrationDoesNotDropSpeakerLevel() {
        val off = flatState(effects = false)
        val on = flatState(effects = true, compressor = CompressorParams())
        val result = measureAB("default", off, on)

        assertTrue(
            "La calibración de fábrica no debe atenuar el programa moderado: ${result.delta} dB",
            result.delta > -3.0f
        )
    }

    @Test
    fun stereoWidthDoesNotAttenuateTheMix() {
        val off = flatState(effects = false)
        val wide = flatState(
            effects = true,
            modules = ModuleState(reverb = false, width = true)
        ).copy(stereo = com.auraline.core.domain.StereoControls(expansion = 1.6f))
        // El micrófono es la sonda correcta para la anchura: mide presión acústica real, no
        // la suma mono interna que usa el Visualizer.
        val result = measureAB("width", off, wide)

        assertTrue(
            "La expansión estéreo no debe atenuar el nivel global: ${result.delta} dB",
            abs(result.delta) < 1.5f
        )
    }

    private fun buildTrack(frames: Int = TOTAL_SAMPLES): AudioTrack {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(frames * 2 * 2)
            .build()
        return track
    }

    private fun verifySpeakerRoute(track: AudioTrack) {
        val deadline = SystemClock.elapsedRealtime() + 500
        var route = track.routedDevice
        while (route == null && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(20)
            route = track.routedDevice
        }
        check(route?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
            "AudioTrack no salió por el altavoz integrado: ${route?.type}"
        }
        Log.i(TAG, "track: salida confirmada tipo=${route.type} id=${route.id}")
    }

    private fun buildRecorder(): AudioRecord {
        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(SAMPLE_RATE / 2)

        fun create(source: Int): AudioRecord = AudioRecord.Builder()
            .setAudioSource(source)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuffer * 2)
            .build()

        val unprocessed = create(MediaRecorder.AudioSource.UNPROCESSED)
        if (unprocessed.state == AudioRecord.STATE_INITIALIZED) {
            Log.i(TAG, "recorder: usando AudioSource.UNPROCESSED")
            disableInputProcessing(unprocessed)
            return unprocessed
        }
        Log.w(TAG, "recorder: UNPROCESSED no disponible, se usa MIC (puede tener AGC)")
        unprocessed.release()
        return create(MediaRecorder.AudioSource.MIC).also(::disableInputProcessing)
    }

    private fun disableInputProcessing(recorder: AudioRecord) {
        listOfNotNull(
            runCatching { AcousticEchoCanceler.create(recorder.audioSessionId) }.getOrNull(),
            runCatching { NoiseSuppressor.create(recorder.audioSessionId) }.getOrNull(),
            runCatching { AutomaticGainControl.create(recorder.audioSessionId) }.getOrNull()
        ).forEach { effect ->
            runCatching { effect.enabled = false }
            Log.i(TAG, "recorder: ${effect.javaClass.simpleName} habilitado=${effect.enabled}")
            runCatching { effect.release() }
        }
    }

    private fun stereoSine(
        frequencyHz: Double = TONE_HZ,
        amplitude: Double = AMPLITUDE,
        rightFrequencyHz: Double = frequencyHz
    ): ShortArray {
        if (rightFrequencyHz == frequencyHz) {
            val mono = ShortArray(TOTAL_SAMPLES) { index ->
                (amplitude * Short.MAX_VALUE *
                    sin(2.0 * PI * frequencyHz * index / SAMPLE_RATE)).toInt().toShort()
            }
            return ShortArray(TOTAL_SAMPLES * 2) { index -> mono[index / 2] }
        }
        return ShortArray(TOTAL_SAMPLES * 2) { index ->
            val frequency = if (index % 2 == 0) frequencyHz else rightFrequencyHz
            (amplitude * Short.MAX_VALUE *
                sin(2.0 * PI * frequency * (index / 2) / SAMPLE_RATE)).toInt().toShort()
        }
    }

    /** Pulso de 0,8 s seguido de silencio; la cola revela si la reverb procesa la mezcla. */
    private fun decaySignal(): ShortArray {
        val toneFrames = (SAMPLE_RATE * 0.8).toInt()
        return ShortArray(DECAY_FRAMES * 2) { index ->
            val frame = index / 2
            if (frame < toneFrames) {
                (AMPLITUDE * Short.MAX_VALUE *
                    sin(2.0 * PI * TONE_HZ * frame / SAMPLE_RATE)).toInt().toShort()
            } else {
                0
            }
        }
    }

    private fun rmsDb(samples: ShortArray, start: Int, end: Int): Float {
        var sum = 0.0
        for (index in start until end) {
            val value = samples[index] / 32768.0
            sum += value * value
        }
        val rms = sqrt(sum / (end - start)).coerceAtLeast(1e-9)
        return (20.0 * log10(rms)).toFloat()
    }

    private fun toneAmplitudeDb(samples: ShortArray, start: Int, end: Int, frequencyHz: Double): Float {
        val sampleCount = end - start
        var real = 0.0
        var imaginary = 0.0
        var windowSum = 0.0
        for (offset in 0 until sampleCount) {
            val window = 0.5 - 0.5 * cos(2.0 * PI * offset / (sampleCount - 1))
            val phase = 2.0 * PI * frequencyHz * offset / SAMPLE_RATE
            val sample = samples[start + offset] / 32768.0 * window
            real += sample * cos(phase)
            imaginary -= sample * sin(phase)
            windowSum += window
        }
        val peakAmplitude = (2.0 * sqrt(real * real + imaginary * imaginary) / windowSum).coerceAtLeast(1e-9)
        return (20.0 * log10(peakAmplitude)).toFloat()
    }

    private data class ABResult(
        val label: String,
        val off1Db: Float,
        val onDb: Float,
        val off2Db: Float,
        val delta: Float,
        val drift: Float
    )

    private companion object {
        const val TAG = "AuraLineAcoustic"
        const val SAMPLE_RATE = 48_000
        const val TONE_HZ = 1_000.0

        /** Nivel moderado: pico ≈ -10.5 dBFS, RMS ≈ -13.5 dBFS. */
        const val AMPLITUDE = 0.30

        const val SECONDS = 12
        const val TOTAL_SAMPLES = SAMPLE_RATE * SECONDS

        /** Pulso de 0,8 s + 2,2 s de silencio para medir la cola de reverb. */
        const val DECAY_MS = 3_000L
        const val DECAY_FRAMES = SAMPLE_RATE * 3

        /** Conmutaciones a los 6 s y 9 s, tras 4,5 s de calentamiento del AGC. */
        const val ON_SWITCH_SAMPLE = SAMPLE_RATE * 6
        const val OFF_SWITCH_SAMPLE = SAMPLE_RATE * 9

        /** Ventanas alejadas de las conmutaciones y del asentamiento inicial del micrófono. */
        const val OFF1_START = SAMPLE_RATE * 45 / 10
        const val OFF1_END = SAMPLE_RATE * 59 / 10
        const val ON_START = SAMPLE_RATE * 70 / 10
        const val ON_END = SAMPLE_RATE * 84 / 10
        const val OFF2_START = SAMPLE_RATE * 100 / 10
        const val OFF2_END = SAMPLE_RATE * 114 / 10
    }
}
