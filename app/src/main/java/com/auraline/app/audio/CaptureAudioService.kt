package com.auraline.app.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.media.projection.MediaProjectionConfig
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.auraline.app.R
import com.auraline.app.di.AuraLineModule

/**
 * Servicio experimental de "Modo captura": captura el audio de otras apps con
 * AudioPlaybackCapture, lo procesa con el motor nativo (NativeEngine) y lo reproduce.
 *
 * Es un primer paso funcional para validar el camino de captura + salida propia en el
 * dispositivo. No sustituye todavía a DynamicsProcessing: se activa manualmente desde
 * Ajustes y se detiene al cerrar el servicio.
 */
class CaptureAudioService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var audioRecord: AudioRecord? = null
    private var running = false
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification("Modo captura activo")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "No se pudo iniciar el servicio de captura en primer plano", t)
            setCaptureModeSetting(false)
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, android.app.Activity.RESULT_CANCELED)
            ?: android.app.Activity.RESULT_CANCELED
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_DATA)
        }

        if (data != null && resultCode == android.app.Activity.RESULT_OK) {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mpm.getMediaProjection(resultCode, data)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                mediaProjection?.registerCallback(object : MediaProjection.Callback() {
                    override fun onStop() {
                        stopCapture()
                        stopSelf()
                    }
                }, android.os.Handler(android.os.Looper.getMainLooper()))
            }
            startCapture()
        } else {
            setCaptureModeSetting(false)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startCapture() {
        if (running) return
        val projection = mediaProjection ?: run {
            setCaptureModeSetting(false)
            stopSelf()
            return
        }

        try {
            val sampleRate = 48000
            val channelMaskIn = AudioFormat.CHANNEL_IN_STEREO
            val encoding = AudioFormat.ENCODING_PCM_16BIT

            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelMaskIn, encoding)
            val bufferSize = (minBuf * 2).coerceAtLeast(4096)

            val captureConfig = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                android.media.AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(android.media.AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(android.media.AudioAttributes.USAGE_UNKNOWN)
                    .excludeUid(android.os.Process.myUid())
                    .build()
            } else {
                null
            }

            val recordBuilder = AudioRecord.Builder()
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(encoding)
                        .setSampleRate(sampleRate)
                        .setChannelMask(channelMaskIn)
                        .build()
                )
                .setBufferSizeInBytes(bufferSize)

            if (captureConfig != null) {
                recordBuilder.setAudioPlaybackCaptureConfig(captureConfig)
            }

            val rec = recordBuilder.build()
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { rec.release() }
                error("AudioRecord no pudo inicializarse para la captura")
            }

            val repo = AuraLineModule.repository(this)
            NativeEngineBridge.initialize(this)
            NativeEngineBridge.ensureRunning(sampleRate)
            NativeEngineBridge.setOutputDevice(repo.getSettings().selectedOutputDeviceId)
            NativeEngineBridge.syncState(repo.getState().copy(motorEnabled = true, bypass = false))
            NativeEngineBridge.setGeneratorMode(GeneratorMode.OFF)

            audioRecord = rec
            rec.startRecording()

            running = true
            worker = Thread {
                val shortBuf = ShortArray(bufferSize / 2)
                val floatBuf = FloatArray(shortBuf.size)
                while (running) {
                    val read = rec.read(shortBuf, 0, shortBuf.size)
                    if (read > 0) {
                        for (i in 0 until read) {
                            floatBuf[i] = shortBuf[i] / 32768f
                        }
                        // writeInputPcm espera muestras intercaladas (L,R,L,R...), no frames.
                        NativeEngine.writeInputPcm(floatBuf, 0, read)
                    }
                }
            }.apply { name = "auraline-capture"; start() }
        } catch (t: Throwable) {
            Log.e(TAG, "No se pudo iniciar el modo captura", t)
            setCaptureModeSetting(false)
            stopCapture()
            stopSelf()
        }
    }

    private fun stopCapture() {
        running = false
        worker?.join(1000)
        worker = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        NativeEngineBridge.syncState(
            AuraLineModule.repository(this).getState().copy(motorEnabled = false)
        )
        // El interruptor de Ajustes debe reflejar el estado real del servicio: si la
        // captura termina por la notificación, el sistema o un error, se apaga solo.
        setCaptureModeSetting(false)
    }

    private fun setCaptureModeSetting(enabled: Boolean) {
        runCatching {
            val repository = AuraLineModule.repository(this)
            val settings = repository.getSettings()
            if (settings.captureMode != enabled) {
                repository.saveSettings(settings.copy(captureMode = enabled))
            }
        }
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Modo captura AuraLine",
                NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val stopIntent = Intent(this, CaptureAudioService::class.java).apply { action = ACTION_STOP }
        val stopPending = android.app.PendingIntent.getService(
            this, 0, stopIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("AuraLine")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_delete, "Detener", stopPending)
            .build()
    }

    companion object {
        private const val TAG = "AuraLineCapture"
        const val CHANNEL_ID = "auraline_capture"
        const val NOTIFICATION_ID = 42
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "com.auraline.app.audio.CaptureAudioService.STOP"
    }
}