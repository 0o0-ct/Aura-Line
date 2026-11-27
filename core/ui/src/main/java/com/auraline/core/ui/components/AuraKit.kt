package com.auraline.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.core.ui.R
import com.auraline.core.ui.theme.AuraTheme
import kotlin.math.abs

enum class AuraDepth {
    Surface,
    Raised,
    Floating,
    Overlay
}

enum class AuraChipState {
    Default,
    Selected,
    Preview,
    Disabled
}

enum class AuraStatusState {
    Active,
    Neutral,
    Warning,
    Error
}

@Immutable
data class AuraStatus(
    val text: String,
    val state: AuraStatusState
)

@Composable
fun AuraSurface(
    modifier: Modifier = Modifier,
    depth: AuraDepth = AuraDepth.Surface,
    shapeRadius: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = AuraTheme.colors
    val shape = RoundedCornerShape(shapeRadius)
    val surface = when (depth) {
        AuraDepth.Surface -> colors.glassSurfaceEnd
        AuraDepth.Raised -> colors.surfaceElevated
        AuraDepth.Floating -> colors.glassSurfaceStart
        AuraDepth.Overlay -> colors.surfaceElevated.copy(alpha = 0.97f)
    }
    val border = when (depth) {
        AuraDepth.Surface -> colors.glassBorderBottom
        AuraDepth.Raised, AuraDepth.Floating, AuraDepth.Overlay -> colors.glassBorderTop
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(surface, shape)
            .border(1.dp, border, shape)
            .padding(16.dp),
        content = content
    )
}

@Composable
fun AuraChip(
    label: String,
    state: AuraChipState = AuraChipState.Default,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val selected = state == AuraChipState.Selected || state == AuraChipState.Preview
    val enabled = state != AuraChipState.Disabled
    val shape = RoundedCornerShape(999.dp)
    val stateLabel = stringResource(
        when (state) {
            AuraChipState.Selected -> R.string.aura_selected
            AuraChipState.Preview -> R.string.aura_preview
            AuraChipState.Disabled -> R.string.aura_unavailable
            AuraChipState.Default -> R.string.aura_not_selected
        }
    )
    val container = if (selected) {
        colors.accent.copy(alpha = if (state == AuraChipState.Preview) 0.16f else 0.24f)
    } else {
        colors.surfaceElevated.copy(alpha = 0.68f)
    }

    Box(
        modifier = modifier
            .height(40.dp)
            .clip(shape)
            .background(container, shape)
            .border(
                1.dp,
                if (selected) colors.accent.copy(alpha = 0.75f) else colors.outline.copy(alpha = 0.45f),
                shape
            )
            .clickable(enabled = enabled, onClick = {
                haptic()
                onClick()
            })
            .semantics {
                role = Role.Button
                stateDescription = stateLabel
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) colors.accent else colors.textPrimary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}

@Composable
fun AuraStatusPill(
    status: AuraStatus,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    val statusColor = when (status.state) {
        AuraStatusState.Active -> colors.positive
        AuraStatusState.Neutral -> colors.textSecondary
        AuraStatusState.Warning -> colors.warning
        AuraStatusState.Error -> colors.danger
    }
    val shape = RoundedCornerShape(999.dp)

    Row(
        modifier = modifier
            .clip(shape)
            .background(colors.neumorphicCavity, shape)
            .border(1.dp, statusColor.copy(alpha = 0.32f), shape)
            .semantics {
                contentDescription = "${status.text}: ${status.state.name}"
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .background(statusColor, CircleShape)
        )
        Text(
            text = status.text,
            color = statusColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** Umbral (dB) para imantar el pulgar exactamente a 0 dB al soltar. */
private const val SNAP_TO_ZERO_DB = 0.05f

@Composable
fun AuraBandFader(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Fader",
    onDragStart: () -> Unit = {},
    onDragEnd: () -> Unit = {}
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val view = LocalView.current
    val activeTrackBrush = remember(colors.accent) {
        Brush.verticalGradient(listOf(colors.accent, colors.accent.copy(alpha = 0.45f)))
    }
    // Rango con captura viva: si el usuario cambia ±dB el gesto usa el rango nuevo sin recrearlo.
    val rangeStart = valueRange.start
    val rangeEnd = valueRange.endInclusive
    val range = (rangeEnd - rangeStart).coerceAtLeast(0.001f)
    val zeroValue = 0f.coerceIn(rangeStart, rangeEnd)

    var trackHeight by remember { mutableFloatStateOf(1f) }

    // Estado local: el pulgar se mueve al instante sin esperar la respuesta del motor (cero lag).
    var isDragging by remember { mutableStateOf(false) }
    var localValue by remember { mutableFloatStateOf(value) }
    LaunchedEffect(value) { if (!isDragging) localValue = value }
    val normalized = ((localValue - rangeStart) / range).coerceIn(0f, 1f)

    // Capturas vivas para no leer valores obsoletos dentro del gesto.
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentTrackHeight by rememberUpdatedState(trackHeight)
    val currentRangeStart by rememberUpdatedState(rangeStart)
    val currentRangeEnd by rememberUpdatedState(rangeEnd)
    val currentRange by rememberUpdatedState(range)
    val currentZeroValue by rememberUpdatedState(zeroValue)

    Column(
        modifier = modifier
            .width(64.dp)
            .semantics {
                contentDescription = label
                stateDescription = "%.1f dB".format(value)
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .height(180.dp)
                .width(48.dp)
                .onSizeChanged { trackHeight = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(rangeStart, rangeEnd) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            isDragging = true
                            // Impide que el scroll vertical/horizontal del padre robe el gesto del fader.
                            view.parent?.requestDisallowInterceptTouchEvent(true)
                            currentOnDragStart()
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            // dragAmount > 0 = dedo hacia abajo => reducir ganancia.
                            val next = localValue - (dragAmount / currentTrackHeight) * currentRange
                            val clamped = next.coerceIn(currentRangeStart, currentRangeEnd)
                            if (clamped != localValue) {
                                localValue = clamped
                                // Aplicación en tiempo real al dispositivo en cada evento, sin throttling.
                                currentOnValueChange(clamped)
                            }
                        },
                        onDragEnd = {
                            // Imán a 0 dB: suelta cerca del centro => exactamente 0 dB.
                            if (abs(localValue) < SNAP_TO_ZERO_DB) {
                                localValue = currentZeroValue
                                currentOnValueChange(currentZeroValue)
                            }
                            isDragging = false
                            view.parent?.requestDisallowInterceptTouchEvent(false)
                            haptic()
                            currentOnDragEnd()
                        },
                        onDragCancel = {
                            isDragging = false
                            view.parent?.requestDisallowInterceptTouchEvent(false)
                            currentOnDragEnd()
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxHeight().width(4.dp)) {
                val centerY = size.height * (1f - 0.5f) // centro = 0 dB (rango simétrico)
                val thumbY = size.height * (1f - normalized)
                // Pista de fondo
                drawLine(
                    color = colors.neumorphicCavity,
                    start = Offset(size.width / 2f, 0f),
                    end = Offset(size.width / 2f, size.height),
                    strokeWidth = size.width
                )
                // Relleno desde el centro (0 dB) hasta el pulgar
                if (thumbY < centerY) {
                    drawLine(
                        brush = activeTrackBrush,
                        start = Offset(size.width / 2f, thumbY),
                        end = Offset(size.width / 2f, centerY),
                        strokeWidth = size.width
                    )
                } else if (thumbY > centerY) {
                    drawLine(
                        brush = activeTrackBrush,
                        start = Offset(size.width / 2f, centerY),
                        end = Offset(size.width / 2f, thumbY),
                        strokeWidth = size.width
                    )
                }
                // Marca de 0 dB
                drawLine(
                    color = colors.textSecondary.copy(alpha = 0.6f),
                    start = Offset(0f, centerY),
                    end = Offset(size.width, centerY),
                    strokeWidth = 1.dp.toPx()
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = ((180.dp * (1f - normalized)) - 6.dp).coerceIn(0.dp, 168.dp))
                    .width(36.dp)
                    .height(12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.surfaceElevated)
                    .border(1.dp, colors.outline, RoundedCornerShape(2.dp)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .height(8.dp)
                        .background(colors.textPrimary)
                )
            }
        }
        Text(
            text = label,
            color = colors.textSecondary,
            fontSize = 11.sp,
            maxLines = 1
        )
    }
}

@Composable
fun AuraABButton(
    active: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val shape = RoundedCornerShape(14.dp)
    val containerColor = if (active) colors.warning.copy(alpha = 0.20f) else colors.surfaceElevated
    val borderColor = if (active) colors.warning else colors.outline.copy(alpha = 0.35f)
    val textColor = if (active) colors.warning else colors.textPrimary

    Row(
        modifier = modifier
            .height(44.dp)
            .clip(shape)
            .background(containerColor, shape)
            .border(1.dp, borderColor, shape)
            .clickable {
                haptic()
                onToggle(!active)
            }
            .semantics {
                role = Role.Button
                stateDescription = if (active) "Bypass A/B activo (Señal plana)" else "Procesado activo"
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(if (active) colors.warning else colors.positive, CircleShape)
        )
        Text(
            text = if (active) "A/B: Señal Plana" else "A/B: Ecualizado",
            color = textColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun <T> AuraSegmentedButton(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val shape = RoundedCornerShape(999.dp)

    Row(
        modifier = modifier
            .height(38.dp)
            .clip(shape)
            .background(colors.surfaceElevated.copy(alpha = 0.7f), shape)
            .border(1.dp, colors.outline.copy(alpha = 0.3f), shape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (option, label) ->
            val isSelected = option == selected
            val itemShape = RoundedCornerShape(999.dp)
            val bg = if (isSelected) colors.accent else Color.Transparent
            val fg = if (isSelected) colors.onAccent else colors.textSecondary

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(itemShape)
                    .background(bg, itemShape)
                    .clickable {
                        if (!isSelected) {
                            haptic()
                            onSelect(option)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    color = fg,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

@Composable
fun AuraSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String = ""
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()

    androidx.compose.material3.Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = { haptic() },
        valueRange = valueRange,
        enabled = enabled,
        colors = androidx.compose.material3.SliderDefaults.colors(
            thumbColor = colors.accent,
            activeTrackColor = colors.accent,
            inactiveTrackColor = colors.neumorphicCavity,
            disabledThumbColor = colors.textSecondary,
            disabledActiveTrackColor = colors.textSecondary,
            disabledInactiveTrackColor = colors.neumorphicCavity
        ),
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = label
                stateDescription = "%.1f".format(value)
            }
    )
}

@Composable
fun AuraKitPreviewTheme(content: @Composable () -> Unit) {
    val colors = AuraTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background)
            .padding(16.dp)
    ) {
        content()
    }
}
