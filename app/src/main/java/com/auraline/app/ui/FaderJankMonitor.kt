package com.auraline.app.ui

import android.app.Activity
import android.util.Log
import androidx.metrics.performance.JankStats

/**
 * Monitor de frames para comparar el arrastre de faders con la versión anterior (b526971).
 *
 * Solo escribe en logcat cuando se habilita explícitamente con:
 *   adb shell setprop log.tag.FaderJank DEBUG
 * Cada línea es `FaderJank frameMs=<ms>,jank=<bool>`; el script de medición filtra
 * las líneas comprendidas entre las 20 pasadas (`adb shell input swipe`).
 */
object FaderJankMonitor {
    private const val TAG = "FaderJank"
    private var stats: JankStats? = null

    fun install(activity: Activity) {
        if (stats != null) return
        stats = JankStats.createAndTrack(activity.window) { frame ->
            if (Log.isLoggable(TAG, Log.DEBUG)) {
                val ms = frame.frameDurationUiNanos / 1_000_000.0
                Log.d(TAG, "frameMs=${"%.3f".format(ms)},jank=${frame.isJank}")
            }
        }
    }
}
