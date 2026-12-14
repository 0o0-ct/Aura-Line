package com.auraline.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.core.ui.theme.AuraMonoFontFamily
import com.auraline.core.ui.theme.AuraTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Dial rotatorio táctil (arco de 270°) con reinicio por doble toque y lectura tabular.
 */
@Composable
fun AuraRotaryKnob(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    unit: String = "",
    defaultValue: Float = ((valueRange.start + valueRange.endInclusive) / 2f).coerceIn(valueRange.start, valueRange.endInclusive),
    valueFormatter: (Float) -> String = { v -> "%.1f%s".format(v, if (unit.isNotEmpty()) " $unit" else "") },
    accentColor: Color = AuraTheme.colors.accent,
    enabled: Boolean = true,
    knobSize: Dp = 74.dp
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    var isDragging by remember { mutableStateOf(false) }
    var localValue by remember { mutableFloatStateOf(value) }
    LaunchedEffect(value) { if (!isDragging) localValue = value }

    val currentRange by rememberUpdatedState(valueRange)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentDefault by rememberUpdatedState(defaultValue)

    val fraction = ((localValue - valueRange.start) / span).coerceIn(0f, 1f)
    val activeAccent = if (enabled) accentColor else colors.textSecondary
    val displayText = remember(localValue, unit) { valueFormatter(localValue) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(knobSize)
                .semantics {
                    contentDescription = label
                    stateDescription = displayText
                    progressBarRangeInfo = ProgressBarRangeInfo(localValue, valueRange)
                    setProgress { target ->
                        if (!enabled) false else {
                            val clamped = target.coerceIn(currentRange.start, currentRange.endInclusive)
                            localValue = clamped
                            currentOnValueChange(clamped)
                            true
                        }
                    }
                }
                .pointerInput(enabled, valueRange) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onDoubleTap = {
                            val reset = currentDefault.coerceIn(currentRange.start, currentRange.endInclusive)
                            localValue = reset
                            currentOnValueChange(reset)
                            haptic()
                        }
                    )
                }
                .pointerInput(enabled, valueRange) {
                    if (!enabled) return@pointerInput
                    detectDragGestures(
                        onDragStart = { isDragging = true },
                        onDragEnd = {
                            isDragging = false
                            haptic()
                        },
                        onDragCancel = { isDragging = false },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val deltaNorm = (-dragAmount.y + dragAmount.x * 0.5f) / 180f
                            val next = (localValue + deltaNorm * span)
                                .coerceIn(currentRange.start, currentRange.endInclusive)
                            localValue = next
                            currentOnValueChange(next)
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stroke = 5.dp.toPx()
                val inset = stroke * 0.85f
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                val arcTopLeft = Offset(inset, inset)

                // Track 270°
                drawArc(
                    color = colors.surfaceSunken,
                    startAngle = 135f,
                    sweepAngle = 270f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )

                // Valor activo
                drawArc(
                    color = activeAccent,
                    startAngle = 135f,
                    sweepAngle = 270f * fraction,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round)
                )

                // Cuerpo sólido interior
                val innerRadius = size.minDimension * 0.34f
                val cx = size.width / 2f
                val cy = size.height / 2f
                drawCircle(
                    color = colors.surfaceElevated,
                    radius = innerRadius,
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = if (isDragging) activeAccent else colors.outline,
                    radius = innerRadius,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.2.dp.toPx())
                )

                // Indicador radial
                val angleRad = (135.0 + 270.0 * fraction) * (PI / 180.0)
                val ix = cx + (innerRadius * 0.72f) * cos(angleRad).toFloat()
                val iy = cy + (innerRadius * 0.72f) * sin(angleRad).toFloat()
                drawLine(
                    color = activeAccent,
                    start = Offset(cx + (innerRadius * 0.28f) * cos(angleRad).toFloat(), cy + (innerRadius * 0.28f) * sin(angleRad).toFloat()),
                    end = Offset(ix, iy),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
        Text(
            text = displayText,
            color = if (enabled) colors.textPrimary else colors.textSecondary,
            fontFamily = AuraMonoFontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(
            text = label,
            color = colors.textSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
