package com.auraline.app.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.auraline.app.R
import com.auraline.app.ui.MainActivity

/**
 * Mantiene vivo el proceso mientras el motor está encendido y ofrece el control desde la
 * notificación. No reproduce audio: usa el tipo mediaPlayback porque el servicio existe
 * para procesar la salida del dispositivo.
 */
class AudioForegroundService : Service() {

    private var sessionReceiver: AudioEffectSessionReceiver? = null
    private var bootStarted = false

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        registerSessionReceiver()
    }

    private fun registerSessionReceiver() {
        try {
            val receiver = AudioEffectSessionReceiver()
            val filter = IntentFilter().apply {
                addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
                addAction("android.media.action.OPEN_AUDIO_EFFECT_CONTROL_SESSION")
                addAction("android.media.action.CLOSE_AUDIO_EFFECT_CONTROL_SESSION")
            }
            ContextCompat.registerReceiver(
                this,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            sessionReceiver = receiver
            android.util.Log.i("AudioForegroundService", "AudioEffectSessionReceiver registrado dinamicamente")
        } catch (t: Throwable) {
            android.util.Log.w("AudioForegroundService", "Fallo al registrar receiver dinamicamente: ${t.message}")
        }
    }

    override fun onDestroy() {
        sessionReceiver?.let {
            runCatching { unregisterReceiver(it) }
            sessionReceiver = null
        }
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_BOOT_START) bootStarted = true
        return try {
            startInForeground()
            if (bootStarted) {
                BootStartup.recordResult(applicationContext, "servicio en primer plano (specialUse)")
                android.util.Log.i(
                    "AuraLineBoot",
                    "Servicio de arranque en primer plano con tipo specialUse"
                )
            }
            START_STICKY
        } catch (error: Throwable) {
            // Si no se consigue entrar en primer plano el sistema mata la app por timeout:
            // mejor cerrar el servicio nosotros mismos y dejar el motor activo en segundo plano.
            android.util.Log.e("AuraLine", "No se pudo entrar en primer plano: ${error.message}")
            if (bootStarted) {
                BootStartup.recordResult(
                    applicationContext,
                    "error al entrar en primer plano: ${error.javaClass.simpleName}"
                )
            }
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf(startId)
            START_NOT_STICKY
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startInForeground() {
        val notification = runCatching { buildNotification() }.getOrElse { minimalNotification() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val type = if (bootStarted) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            }
            startForeground(NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun minimalNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_auraline)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_active))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopMotor = PendingIntent.getBroadcast(
            this,
            1,
            Intent(this, MotorToggleReceiver::class.java).setAction(MotorToggleReceiver.ACTION_STOP_MOTOR),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_auraline)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_active))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(
                R.drawable.ic_stat_auraline,
                getString(R.string.notification_stop),
                stopMotor
            )
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "auraline_engine"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "com.auraline.app.action.STOP_SERVICE"
        const val ACTION_BOOT_START = "com.auraline.app.action.BOOT_START"

        fun start(context: Context) {
            val intent = Intent(context, AudioForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /**
         * Arranque desde BOOT_COMPLETED. Android 15 no permite lanzar un servicio
         * mediaPlayback desde ese receptor, así que el servicio entra en primer plano
         * como specialUse (procesado continuo del audio de salida).
         */
        fun startAtBoot(context: Context) {
            val intent = Intent(context, AudioForegroundService::class.java)
                .setAction(ACTION_BOOT_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AudioForegroundService::class.java))
        }

        fun notificationsEnabled(context: Context): Boolean =
            NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
}
