package com.auraline.core.ui.components

import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.auraline.core.audio.AuraLineSpectrum
import com.auraline.core.ui.theme.AuraTheme
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Fondo luminoso reactivo al audio con 4 fuentes radiales suaves (A1..A4):
 * Sub-bajo -> A3, Medios-graves -> A1, Medios -> A2, Agudos -> A4.
 * Si no hay audio reproduciéndose, realiza una deriva sinusoidal tranquila.
 */
@Composable
fun AuraBackdrop(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    spectrumFlow: StateFlow<FloatArray> = AuraLineSpectrum.responseLevels
) {
    val colors = AuraTheme.colors
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val reduceMotion = remember(context) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE) == 0f }
            .getOrDefault(false)
    }

    var isForeground by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isForeground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var subEnergy by remember { mutableFloatStateOf(0f) }
    var lowMidEnergy by remember { mutableFloatStateOf(0f) }
    var midEnergy by remember { mutableFloatStateOf(0f) }
    var highEnergy by remember { mutableFloatStateOf(0f) }
    var phase by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(enabled, isForeground, reduceMotion) {
        if (!enabled || !isForeground || reduceMotion) {
            subEnergy = 0f
            lowMidEnergy = 0f
            midEnergy = 0f
            highEnergy = 0f
            return@LaunchedEffect
        }
        var lastNanos = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (lastNanos != 0L && now - lastNanos < 33_333_333L) continue // ~30 fps ahorro batería
            val dt = if (lastNanos == 0L) 0.033f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
            lastNanos = now
            phase = (phase + dt * 0.45f) % (2f * PI.toFloat())

            val levels = spectrumFlow.value
            val n = levels.size.coerceAtLeast(1)
            val sEnd = (n * 0.14f).toInt().coerceIn(1, n)
            val lEnd = (n * 0.36f).toInt().coerceIn(sEnd + 1, n)
            val mEnd = (n * 0.72f).toInt().coerceIn(lEnd + 1, n)

            fun avgRange(start: Int, end: Int): Float {
                if (end <= start) return 0f
                var sum = 0f
                for (i in start until end) sum += levels[i]
                return (sum / (end - start)).coerceIn(0f, 1f)
            }

            val smooth = (dt * 7f).coerceIn(0.05f, 0.45f)
            subEnergy += (avgRange(0, sEnd) - subEnergy) * smooth
            lowMidEnergy += (avgRange(sEnd, lEnd) - lowMidEnergy) * smooth
            midEnergy += (avgRange(lEnd, mEnd) - midEnergy) * smooth
            highEnergy += (avgRange(mEnd, n) - highEnergy) * smooth
        }
    }

    Box(modifier = modifier.fillMaxSize().background(colors.background)) {
        if (enabled) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val baseRadius = max(w, h) * 0.62f

                fun drawOrb(color: Color, cx: Float, cy: Float, energy: Float, baseAlpha: Float) {
                    val radius = baseRadius * (0.72f + energy * 0.44f)
                    val alpha = (baseAlpha + energy * 0.24f).coerceIn(0.04f, 0.48f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(color.copy(alpha = alpha), Color.Transparent),
                            center = Offset(cx, cy),
                            radius = radius
                        ),
                        center = Offset(cx, cy),
                        radius = radius
                    )
                }

                // Sub-bass -> A3 (abajo izquierda)
                drawOrb(
                    color = colors.a3,
                    cx = w * (0.18f + 0.05f * sin(phase)),
                    cy = h * (0.78f + 0.04f * cos(phase * 0.8f)),
                    energy = subEnergy,
                    baseAlpha = 0.14f
                )
                // Low-mids -> A1 (arriba izquierda)
                drawOrb(
                    color = colors.a1,
                    cx = w * (0.24f + 0.06f * cos(phase * 0.9f)),
                    cy = h * (0.18f + 0.05f * sin(phase)),
                    energy = lowMidEnergy,
                    baseAlpha = 0.18f
                )
                // Mids -> A2 (centro derecha)
                drawOrb(
                    color = colors.a2,
                    cx = w * (0.82f + 0.05f * sin(phase * 1.1f)),
                    cy = h * (0.42f + 0.06f * cos(phase)),
                    energy = midEnergy,
                    baseAlpha = 0.15f
                )
                // Highs -> A4 (abajo derecha)
                drawOrb(
                    color = colors.a4,
                    cx = w * (0.76f + 0.05f * cos(phase * 1.2f)),
                    cy = h * (0.84f + 0.04f * sin(phase * 0.7f)),
                    energy = highEnergy,
                    baseAlpha = 0.14f
                )
            }
        }
    }
}
