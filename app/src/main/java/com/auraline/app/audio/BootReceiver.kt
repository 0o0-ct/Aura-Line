package com.auraline.app.audio

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import com.auraline.app.di.AuraLineModule

/**
 * Arranque automático opcional.
 *
 * El receptor está SIEMPRE habilitado en el manifest y aquí se decide leyendo la
 * preferencia `auto_start`. Antes se habilitaba/deshabilitaba desde la UI; al reinstalar
 * con installDebug el estado de componente volvía al manifest (`enabled=false`) mientras
 * la preferencia seguía en true, así que el teléfono no entregaba BOOT_COMPLETED y el
 * interruptor parecía no hacer nada.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return

        // Lectura directa y barata en el hilo del receptor: la decisión no debe depender
        // de construir el repositorio completo antes de arrancar el servicio.
        val autoStart = context
            .getSharedPreferences("auraline_settings", Context.MODE_PRIVATE)
            .getBoolean("auto_start", false)
        BootStartup.recordAttempt(context, autoStart)
        Log.i(TAG, "BOOT_COMPLETED recibido: autoStart=$autoStart sdk=${android.os.Build.VERSION.SDK_INT}")

        if (!autoStart) {
            BootStartup.recordResult(context, "desactivado en Ajustes")
            Log.i(TAG, "Inicio automático desactivado: no se arranca el servicio")
            return
        }

        try {
            AudioForegroundService.startAtBoot(context)
            BootStartup.recordResult(context, "servicio solicitado")
            Log.i(TAG, "Servicio de arranque solicitado (specialUse)")
        } catch (error: Throwable) {
            BootStartup.recordResult(context, "error al arrancar: ${error.javaClass.simpleName}")
            Log.e(TAG, "No se pudo iniciar el servicio al arrancar", error)
            return
        }

        // El motor debe quedar activo aunque la preferencia state_motor se hubiera
        // guardado apagada. Se hace fuera del hilo principal para no arriesgar el ANR
        // del broadcast; goAsync mantiene el receptor vivo hasta terminar.
        val pendingResult = goAsync()
        Thread {
            try {
                AuraLineModule.repository(context).toggleMotor(true)
                Log.i(TAG, "Motor activado tras el arranque")
            } catch (error: Throwable) {
                BootStartup.recordResult(context, "error al activar el motor")
                Log.e(TAG, "No se pudo activar el motor tras el arranque", error)
            } finally {
                pendingResult.finish()
            }
        }.apply { name = "auraline-boot-motor" }.start()
    }

    companion object {
        private const val TAG = "AuraLineBoot"

        private fun componentName(context: Context) =
            ComponentName(context, BootReceiver::class.java)

        /**
         * Repara instalaciones antiguas que dejaron el receptor deshabilitado en
         * PackageManager. Con el manifest en `enabled=true` este estado explícito ya no
         * es necesario, pero se limpia al abrir la app para no arrastrarlo.
         */
        fun setEnabled(context: Context, enabled: Boolean) {
            val state = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            runCatching {
                context.packageManager.setComponentEnabledSetting(
                    componentName(context),
                    state,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }
}
