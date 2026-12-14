package com.auraline.core.ui.icons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Familia de iconos duotono vectoriales de AuraLine Expressive (trazos redondeados de 2.5dp,
 * dos acentos por icono, temática de ingeniería de audio).
 */

@Composable
fun AhoraIcon(
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 2.5.dp.toPx()
        val rOuter = this.size.minDimension * 0.40f
        val rInner = this.size.minDimension * 0.16f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)

        drawArc(
            color = secondary.copy(alpha = 0.72f),
            startAngle = -55f,
            sweepAngle = 240f,
            useCenter = false,
            topLeft = Offset(center.x - rOuter, center.y - rOuter),
            size = Size(rOuter * 2f, rOuter * 2f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawCircle(
            color = primary,
            radius = rInner,
            center = center
        )
        drawCircle(
            color = secondary,
            radius = stroke * 0.55f,
            center = Offset(
                center.x + rOuter * cos((-55.0 * PI / 180.0)).toFloat(),
                center.y + rOuter * sin((-55.0 * PI / 180.0)).toFloat()
            )
        )
    }
}

@Composable
fun AjustarIcon(
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 2.4.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val xs = floatArrayOf(w * 0.22f, w * 0.50f, w * 0.78f)
        val thumbYs = floatArrayOf(h * 0.34f, h * 0.66f, h * 0.28f)
        val r = 2.6.dp.toPx()

        for (i in 0..2) {
            val x = xs[i]
            drawLine(
                color = if (i == 1) secondary.copy(alpha = 0.65f) else primary.copy(alpha = 0.55f),
                start = Offset(x, h * 0.14f),
                end = Offset(x, h * 0.86f),
                strokeWidth = stroke * 0.8f,
                cap = StrokeCap.Round
            )
            drawCircle(
                color = if (i == 1) secondary else primary,
                radius = r,
                center = Offset(x, thumbYs[i])
            )
        }
    }
}

@Composable
fun SonidoIcon(
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 2.4.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val cy = h * 0.5f

        val path = Path().apply {
            moveTo(w * 0.10f, cy)
            lineTo(w * 0.26f, cy)
            lineTo(w * 0.38f, h * 0.20f)
            lineTo(w * 0.52f, h * 0.80f)
            lineTo(w * 0.66f, h * 0.34f)
            lineTo(w * 0.78f, cy)
            lineTo(w * 0.90f, cy)
        }
        drawPath(
            path = path,
            color = primary,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawCircle(color = secondary, radius = 2.4.dp.toPx(), center = Offset(w * 0.16f, cy))
        drawCircle(color = secondary, radius = 2.4.dp.toPx(), center = Offset(w * 0.84f, cy))
    }
}

@Composable
fun PerfilesIcon(
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 2.3.dp.toPx()
        val w = this.size.width
        val h = this.size.height

        drawRoundRect(
            color = secondary.copy(alpha = 0.78f),
            topLeft = Offset(w * 0.26f, h * 0.14f),
            size = Size(w * 0.58f, h * 0.58f),
            cornerRadius = CornerRadius(5.dp.toPx()),
            style = Stroke(width = stroke)
        )
        drawRoundRect(
            color = primary,
            topLeft = Offset(w * 0.14f, h * 0.28f),
            size = Size(w * 0.58f, h * 0.58f),
            cornerRadius = CornerRadius(5.dp.toPx()),
            style = Stroke(width = stroke)
        )
        drawLine(
            color = secondary,
            start = Offset(w * 0.28f, h * 0.57f),
            end = Offset(w * 0.58f, h * 0.57f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun SettingsGearIcon(
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 2.3.dp.toPx()
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val innerR = this.size.minDimension * 0.18f
        val ringR = this.size.minDimension * 0.30f
        val toothOuter = this.size.minDimension * 0.43f

        for (i in 0 until 6) {
            val angle = i * (PI / 3.0)
            val sx = cx + ringR * cos(angle).toFloat()
            val sy = cy + ringR * sin(angle).toFloat()
            val ex = cx + toothOuter * cos(angle).toFloat()
            val ey = cy + toothOuter * sin(angle).toFloat()
            drawLine(
                color = if (i % 2 == 0) primary else secondary,
                start = Offset(sx, sy),
                end = Offset(ex, ey),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
        drawCircle(
            color = primary,
            radius = ringR,
            center = Offset(cx, cy),
            style = Stroke(width = stroke)
        )
        drawCircle(
            color = secondary,
            radius = innerR,
            center = Offset(cx, cy)
        )
    }
}

@Composable
fun PowerOrbIcon(
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 2.8.dp.toPx()
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val r = this.size.minDimension * 0.36f

        drawArc(
            color = primary,
            startAngle = -55f,
            sweepAngle = 290f,
            useCenter = false,
            topLeft = Offset(cx - r, cy - r),
            size = Size(r * 2f, r * 2f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawLine(
            color = secondary,
            start = Offset(cx, cy - r * 1.15f),
            end = Offset(cx, cy - r * 0.18f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
fun WaveformIcon(
    primary: Color,
    secondary: Color,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val stroke = 2.3.dp.toPx()
        val w = this.size.width
        val h = this.size.height
        val heights = floatArrayOf(0.28f, 0.62f, 0.86f, 0.48f, 0.72f)
        heights.forEachIndexed { idx, frac ->
            val x = w * (0.14f + idx * 0.18f)
            val half = h * frac * 0.42f
            drawLine(
                color = if (idx % 2 == 0) primary else secondary,
                start = Offset(x, h * 0.5f - half),
                end = Offset(x, h * 0.5f + half),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        }
    }
}
