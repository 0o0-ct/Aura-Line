package com.auraline.app.audio

import android.content.Context
import android.text.format.DateUtils
import android.text.format.DateFormat
import java.util.Date

/**
 * Registro local de los intentos de arranque automático.
 *
 * El usuario puede comprobar en Ajustes si el teléfono entregó BOOT_COMPLETED y si el
 * servicio llegó a entrar en primer plano, sin necesidad de conectar adb. También sirve
 * como evidencia objetiva de la prueba de reinicio.
 */
object BootStartup {

    private const val PREFS = "auraline_boot"
    private const val KEY_ATTEMPT_AT = "last_attempt_at"
    private const val KEY_AUTO_START = "last_auto_start"
    private const val KEY_RESULT = "last_result"

    data class Status(
        val attemptedAtMs: Long,
        val autoStartEnabled: Boolean,
        val result: String
    )

    fun recordAttempt(context: Context, autoStartEnabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_ATTEMPT_AT, System.currentTimeMillis())
            .putBoolean(KEY_AUTO_START, autoStartEnabled)
            .putString(KEY_RESULT, "receptor ejecutado")
            .apply()
    }

    fun recordResult(context: Context, result: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RESULT, result)
            .apply()
    }

    fun read(context: Context): Status? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val at = prefs.getLong(KEY_ATTEMPT_AT, 0L)
        if (at <= 0L) return null
        return Status(
            attemptedAtMs = at,
            autoStartEnabled = prefs.getBoolean(KEY_AUTO_START, false),
            result = prefs.getString(KEY_RESULT, "sin resultado") ?: "sin resultado"
        )
    }

    /** Texto corto para Ajustes: "hoy 19:19 · servicio en primer plano". */
    fun summary(context: Context): String? {
        val status = read(context) ?: return null
        val time = DateFormat.format("HH:mm", Date(status.attemptedAtMs)).toString()
        val day = if (DateUtils.isToday(status.attemptedAtMs)) {
            "hoy"
        } else {
            DateFormat.format("dd/MM", Date(status.attemptedAtMs)).toString()
        }
        val pref = if (status.autoStartEnabled) "" else " · interruptor estaba apagado"
        return "$day $time · ${status.result}$pref"
    }
}
