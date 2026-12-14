package com.auraline.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.auraline.core.ui.theme.AuraShapes
import com.auraline.core.ui.theme.AuraTheme

/**
 * Superficie táctil 2D para balance (eje X: -1..1) y anchura estéreo (eje Y: 0..2).
 */
@Composable
fun AuraXYPad(
    balance: Float,
    expansion: Float,
    onChange: (balance: Float, expansion: Float) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 188.dp,
    accentColor: Color = AuraTheme.colors.a3
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val currentOnChange by rememberUpdatedState(onChange)

    val normX = ((balance.coerceIn(-1f, 1f) + 1f) / 2f)
    // Y arriba = máxima anchura (2.0), Y abajo = mono (0.0)
    val normY = 1f - (expansion.coerceIn(0f, 2f) / 2f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(AuraShapes.CardShape)
            .background(colors.surfaceSunken, AuraShapes.CardShape)
            .border(1.2.dp, accentColor.copy(alpha = 0.45f), AuraShapes.CardShape)
            .semantics {
                contentDescription = "Panel espacial XY de balance y anchura estéreo"
                stateDescription = "Balance ${(balance * 100).toInt()}%, Anchura ${(expansion * 100).toInt()}%"
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        currentOnChange(0f, 1f)
                        haptic()
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val bx = ((offset.x / size.width.toFloat()).coerceIn(0f, 1f) * 2f) - 1f
                        val ey = (1f - (offset.y / size.height.toFloat()).coerceIn(0f, 1f)) * 2f
                        currentOnChange(bx, ey)
                    },
                    onDragEnd = { haptic() },
                    onDrag = { change, _ ->
                        change.consume()
                        val bx = ((change.position.x / size.width.toFloat()).coerceIn(0f, 1f) * 2f) - 1f
                        val ey = (1f - (change.position.y / size.height.toFloat()).coerceIn(0f, 1f)) * 2f
                        currentOnChange(bx, ey)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Rejilla suave
            for (i in 1..3) {
                val gx = w * i / 4f
                val gy = h * i / 4f
                drawLine(
                    color = colors.outline.copy(alpha = if (i == 2) 0.42f else 0.16f),
                    start = Offset(gx, 0f),
                    end = Offset(gx, h),
                    strokeWidth = if (i == 2) 1.2.dp.toPx() else 0.8.dp.toPx()
                )
                drawLine(
                    color = colors.outline.copy(alpha = if (i == 2) 0.42f else 0.16f),
                    start = Offset(0f, gy),
                    end = Offset(w, gy),
                    strokeWidth = if (i == 2) 1.2.dp.toPx() else 0.8.dp.toPx()
                )
            }

            val px = (w * normX).coerceIn(14.dp.toPx(), w - 14.dp.toPx())
            val py = (h * normY).coerceIn(14.dp.toPx(), h - 14.dp.toPx())

            // Mira luminosa
            drawLine(
                brush = Brush.horizontalGradient(colors.auraLineStops.map { it.copy(alpha = 0.45f) }),
                start = Offset(0f, py),
                end = Offset(w, py),
                strokeWidth = 1.4.dp.toPx()
            )
            drawLine(
                brush = Brush.verticalGradient(colors.auraLineStops.map { it.copy(alpha = 0.45f) }),
                start = Offset(px, 0f),
                end = Offset(px, h),
                strokeWidth = 1.4.dp.toPx()
            )

            // Halo + tirador sólido
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accentColor.copy(alpha = 0.36f), Color.Transparent),
                    center = Offset(px, py),
                    radius = 30.dp.toPx()
                ),
                center = Offset(px, py),
                radius = 30.dp.toPx()
            )
            drawCircle(
                color = colors.surfaceElevated,
                radius = 11.dp.toPx(),
                center = Offset(px, py)
            )
            drawCircle(
                color = accentColor,
                radius = 11.dp.toPx(),
                center = Offset(px, py),
                style = Stroke(width = 2.6.dp.toPx())
            )
            drawCircle(
                color = accentColor,
                radius = 4.dp.toPx(),
                center = Offset(px, py)
            )
        }
    }
}
