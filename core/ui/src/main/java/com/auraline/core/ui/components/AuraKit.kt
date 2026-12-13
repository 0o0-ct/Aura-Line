package com.auraline.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlin.math.roundToInt

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.core.ui.R
import com.auraline.core.ui.theme.AuraTheme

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
    shapeRadius: Dp = 24.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = AuraTheme.colors
    val shape = RoundedCornerShape(shapeRadius)
    val surface = when (depth) {
        AuraDepth.Surface -> colors.surface
        AuraDepth.Raised -> colors.surfaceElevated
        AuraDepth.Floating -> colors.surfaceElevated
        AuraDepth.Overlay -> colors.surfaceElevated
    }
    val border = when (depth) {
        AuraDepth.Surface -> colors.outline.copy(alpha = 0.55f)
        AuraDepth.Raised -> colors.outline.copy(alpha = 0.72f)
        AuraDepth.Floating, AuraDepth.Overlay -> colors.accent.copy(alpha = 0.36f)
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
    val container = when (state) {
        AuraChipState.Selected -> colors.accent
        AuraChipState.Preview -> colors.accent.copy(alpha = 0.22f)
        AuraChipState.Disabled -> colors.surfaceSunken
        AuraChipState.Default -> colors.surfaceElevated
    }
    val fg = when (state) {
        AuraChipState.Selected -> colors.onAccent
        AuraChipState.Preview -> colors.accent
        AuraChipState.Disabled -> colors.textSecondary
        AuraChipState.Default -> colors.textPrimary
    }

    Box(
        modifier = modifier
            .height(40.dp)
            .clip(shape)
            .background(container, shape)
            .border(
                1.dp,
                if (selected) colors.accent else colors.outline.copy(alpha = 0.55f),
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
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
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
            .background(colors.surfaceElevated, shape)
            .border(1.dp, statusColor.copy(alpha = 0.40f), shape)
            .semantics {
                contentDescription = "${status.text}: ${status.state.name}"
            }
            .padding(horizontal = 11.dp, vertical = 7.dp),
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

/** Paso del ajuste fino visible y permanente (±0,1 dB). */
private const val FINE_STEP_DB = 0.1f

/** Agrupación de escrituras al ViewModel durante el arrastre (el panel se actualiza siempre). */
private const val COMMIT_THROTTLE_MS = 30L

@Composable
fun AuraBandFader(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Fader",
    isSelected: Boolean = false,
    onSelect: () -> Unit = {},
    onLiveValue: (Float) -> Unit = {},
    onInteractionStart: () -> Unit = {},
    onInteractionEnd: () -> Unit = {},
    onDragStart: () -> Unit = {},
    onDragEnd: () -> Unit = {},
    accentColor: Color = AuraTheme.colors.accent,
    showDragBubble: Boolean = true
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val activeTrackBrush = remember(accentColor, isSelected) {
        if (isSelected) {
            Brush.verticalGradient(listOf(accentColor, accentColor.copy(alpha = 0.72f)))
        } else {
            Brush.verticalGradient(
                listOf(accentColor.copy(alpha = 0.68f), accentColor.copy(alpha = 0.36f))
            )
        }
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
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnLiveValue by rememberUpdatedState(onLiveValue)
    val currentOnInteractionStart by rememberUpdatedState(onInteractionStart)
    val currentOnInteractionEnd by rememberUpdatedState(onInteractionEnd)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentTrackHeight by rememberUpdatedState(trackHeight)
    val currentRangeStart by rememberUpdatedState(rangeStart)
    val currentRangeEnd by rememberUpdatedState(rangeEnd)
    val currentRange by rememberUpdatedState(range)
    val currentZeroValue by rememberUpdatedState(zeroValue)

    /**
     * Emite en CADA evento de movimiento: el panel de «Banda seleccionada» lee el mismo
     * estado que el pulgar (±0,1 dB). Cuantizar a décimas hace que el dB mostrado y la
     * posición del tirador coincidan exactamente. La persistencia ya no va por aquí.
     */
    val lastCommitMs = remember { java.util.concurrent.atomic.AtomicLong(0L) }

    fun emit(v: Float, forceCommit: Boolean = false) {
        val clamped = v.coerceIn(currentRangeStart, currentRangeEnd)
        val stepped = (clamped * 10f).roundToInt() / 10f
        val quantized = stepped.coerceIn(currentRangeStart, currentRangeEnd)
        if (quantized != localValue) {
            localValue = quantized
            // El panel siempre ve el valor exacto (sincronía ±0,1 dB durante todo el gesto).
            currentOnLiveValue(quantized)
            // El estado del ViewModel (y por tanto la persistencia) se agrupa a ~30 ms;
            // al soltar y en los botones ±0,1 dB se envía siempre.
            val now = android.os.SystemClock.uptimeMillis()
            if (forceCommit || now - lastCommitMs.get() >= COMMIT_THROTTLE_MS) {
                lastCommitMs.set(now)
                currentOnValueChange(quantized)
            }
        }
    }

    fun finishDrag() {
        // Imán a 0 dB + commit final SIEMPRE (aunque el último evento no superara el throttle).
        val finalValue = if (abs(localValue) < SNAP_TO_ZERO_DB) currentZeroValue else localValue
        localValue = finalValue
        currentOnLiveValue(finalValue)
        lastCommitMs.set(android.os.SystemClock.uptimeMillis())
        currentOnValueChange(finalValue)
        isDragging = false
        haptic()
        currentOnDragEnd()
    }

    Column(
        modifier = modifier
            .width(64.dp)
            .semantics {
                contentDescription = label
                stateDescription = "%.1f dB".format(value)
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                // Altura fija: el fader no ocupa todo el alto y la frecuencia queda visible debajo.
                .height(200.dp)
                .width(48.dp)
                .onSizeChanged { trackHeight = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(rangeStart, rangeEnd, touchSlop) {
                    awaitPointerEventScope {
                        gestureLoop@ while (true) {
                        val down = awaitPointerEvent(PointerEventPass.Initial)
                            .changes.firstOrNull { change ->
                                change.pressed && !change.isConsumed &&
                                    change.position.x >= 0f && change.position.x <= size.width &&
                                    change.position.y >= 0f && change.position.y <= size.height
                            } ?: continue@gestureLoop
                        // Solo el fader tocado consume el down: los otros 24 no deben
                        // seleccionar bandas ni emitir valores en cada evento de movimiento.
                        down.consume()
                        val pointerId = down.id
                        val startX = down.position.x
                        val startY = down.position.y

                        // Primer toque: seleccionar la banda y bloquear el scroll de la página
                        // (enabled = false, conservando el ScrollState).
                        currentOnSelect()
                        currentOnInteractionStart()

                        var dragging = false
                        var lastY = startY
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!change.pressed) break

                                val totalDx = change.position.x - startX
                                val totalDy = change.position.y - startY
                                if (!dragging) {
                                    // El fader solo se queda el gesto cuando manda el eje vertical.
                                    if (abs(totalDy) > abs(totalDx) && abs(totalDy) >= touchSlop) {
                                        dragging = true
                                        isDragging = true
                                        lastY = change.position.y
                                        currentOnDragStart()
                                    } else {
                                        // Movimiento horizontal: se lo dejamos al banco de faders.
                                        continue
                                    }
                                }

                                // Consumir en la pasada Initial. Los scrolls del padre detectan
                                // el gesto en Main y ven el evento consumido => se cancelan.
                                change.consume()
                                val deltaY = change.position.y - lastY
                                lastY = change.position.y
                                // dragAmount > 0 = dedo hacia abajo => reducir ganancia.
                                emit(localValue - (deltaY / currentTrackHeight) * currentRange)
                            }
                        } finally {
                            if (dragging) finishDrag()
                            currentOnInteractionEnd()
                        }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            // La cápsula define el recorrido y el relleno bipolar muestra el nivel actual.
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val centerY = h * 0.5f                                  // 0 dB exactamente en el centro
                val thumbY = (h * (1f - normalized)).coerceIn(0f, h)    // mismo cálculo que el arrastre
                val trackPx = 24.dp.toPx().coerceAtMost(w - 4.dp.toPx())
                val trackX = (w - trackPx) / 2f
                val trackCorner = CornerRadius(trackPx / 2f)

                if (isSelected) {
                    val glowPadding = 3.dp.toPx()
                    drawRoundRect(
                        color = accentColor.copy(alpha = 0.16f),
                        topLeft = Offset(trackX - glowPadding, 0f),
                        size = Size(trackPx + glowPadding * 2f, h),
                        cornerRadius = CornerRadius((trackPx + glowPadding * 2f) / 2f)
                    )
                }

                drawRoundRect(
                    color = colors.surfaceSunken,
                    topLeft = Offset(trackX, 0f),
                    size = Size(trackPx, h),
                    cornerRadius = trackCorner
                )

                val fillTop = kotlin.math.min(centerY, thumbY)
                val fillBottom = kotlin.math.max(centerY, thumbY)
                if (fillBottom - fillTop > 0.5f) {
                    drawRoundRect(
                        brush = activeTrackBrush,
                        topLeft = Offset(trackX, fillTop),
                        size = Size(trackPx, fillBottom - fillTop),
                        cornerRadius = trackCorner
                    )
                }
                drawRoundRect(
                    color = if (isSelected) accentColor.copy(alpha = 0.92f) else colors.outline.copy(alpha = 0.42f),
                    topLeft = Offset(trackX, 0f),
                    size = Size(trackPx, h),
                    cornerRadius = trackCorner,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())
                )
                drawLine(
                    color = if (isSelected) accentColor.copy(alpha = 0.90f) else colors.textSecondary.copy(alpha = 0.62f),
                    start = Offset(trackX + 4.dp.toPx(), centerY),
                    end = Offset(trackX + trackPx - 4.dp.toPx(), centerY),
                    strokeWidth = 1.dp.toPx()
                )

                val thumbHeight = 16.dp.toPx()
                val thumbWidth = (trackPx + 6.dp.toPx()).coerceAtMost(w)
                val thumbTop = (thumbY - thumbHeight / 2f).coerceIn(0f, h - thumbHeight)
                val thumbX = (w - thumbWidth) / 2f
                val thumbCorner = CornerRadius(thumbHeight / 2f)
                val onThumb = com.auraline.core.ui.theme.readableOn(accentColor)
                drawRoundRect(
                    color = if (isSelected || isDragging) accentColor else colors.surfaceElevated,
                    topLeft = Offset(thumbX, thumbTop),
                    size = Size(thumbWidth, thumbHeight),
                    cornerRadius = thumbCorner
                )
                drawRoundRect(
                    color = if (isSelected || isDragging) onThumb.copy(alpha = 0.85f) else accentColor.copy(alpha = 0.65f),
                    topLeft = Offset(thumbX, thumbTop),
                    size = Size(thumbWidth, thumbHeight),
                    cornerRadius = thumbCorner,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())
                )
                drawLine(
                    color = if (isSelected || isDragging) onThumb else accentColor,
                    start = Offset(thumbX + thumbWidth * 0.36f, thumbY),
                    end = Offset(thumbX + thumbWidth * 0.64f, thumbY),
                    strokeWidth = 1.6.dp.toPx()
                )
            }

            if (isDragging && showDragBubble) {
                AuraGlassSurface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 4.dp),
                    shape = RoundedCornerShape(999.dp),
                    accentGlow = accentColor
                ) {
                    Text(
                        text = "%+.1f".format(localValue).replace('.', ','),
                        color = colors.textPrimary,
                        fontFamily = com.auraline.core.ui.theme.AuraMonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }
        Text(
            text = label,
            color = colors.textSecondary,
            fontSize = 11.sp,
            maxLines = 1
        )
        // Ajuste fino siempre visible: −/+ 0,1 dB
        Row(
            modifier = Modifier.width(64.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FineStepButton(
                label = "−",
                onClick = { emit(localValue - FINE_STEP_DB, forceCommit = true); haptic() }
            )
            Text(
                text = "0,1 dB",
                color = colors.textSecondary,
                fontSize = 9.sp,
                maxLines = 1
            )
            FineStepButton(
                label = "+",
                onClick = { emit(localValue + FINE_STEP_DB, forceCommit = true); haptic() }
            )
        }
    }
}

@Composable
private fun FineStepButton(label: String, onClick: () -> Unit) {
    val colors = AuraTheme.colors
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(colors.surfaceElevated)
            .border(1.dp, colors.outline.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun AuraABButton(
    active: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val shape = RoundedCornerShape(14.dp)
    val containerColor = if (active) colors.warning.copy(alpha = 0.20f) else colors.surfaceElevated
    val borderColor = if (active) colors.warning else colors.outline.copy(alpha = 0.35f)
    val textColor = if (active) colors.warning else colors.textPrimary

    Row(
        modifier = modifier
            .height(if (compact) 36.dp else 44.dp)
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
            .padding(horizontal = if (compact) 10.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 6.dp else 8.dp)
                .background(if (active) colors.warning else colors.positive, CircleShape)
        )
        Text(
            text = if (compact) {
                if (active) "A/B PLANO" else "A/B EQ"
            } else if (active) {
                "A/B: Señal Plana"
            } else {
                "A/B: Ecualizado"
            },
            color = textColor,
            fontSize = if (compact) 11.sp else 13.sp,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AuraFilledSlider(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    label: String = "",
    trackHeight: androidx.compose.ui.unit.Dp = 14.dp,
    onValueChangeFinished: () -> Unit = {}
) {
    val colors = AuraTheme.colors
    val currentRange by rememberUpdatedState(valueRange)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    val currentOnValueChangeFinished by rememberUpdatedState(onValueChangeFinished)
    val rangeSpan = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / rangeSpan).coerceIn(0f, 1f)

    val containerHeight = (trackHeight * 2.2f).coerceAtLeast(40.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(containerHeight)
            .semantics {
                contentDescription = label
                stateDescription = "%.1f".format(value)
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
                setProgress { target ->
                    if (!enabled) {
                        false
                    } else {
                        currentOnValueChange(target.coerceIn(currentRange.start, currentRange.endInclusive))
                        currentOnValueChangeFinished()
                        true
                    }
                }
            }
            .pointerInput(enabled, valueRange) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val sliderWidth = size.width.toFloat().coerceAtLeast(1f)

                    fun emitAt(positionX: Float) {
                        val progress = (positionX / sliderWidth).coerceIn(0f, 1f)
                        val range = currentRange
                        currentOnValueChange(range.start + progress * (range.endInclusive - range.start))
                    }

                    val dragStart = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                    }
                    if (dragStart == null) {
                        val up = waitForUpOrCancellation()
                        if (up != null) {
                            emitAt(up.position.x)
                            currentOnValueChangeFinished()
                        }
                    } else {
                        emitAt(dragStart.position.x)
                        horizontalDrag(dragStart.id) { change ->
                            change.consume()
                            emitAt(change.position.x)
                        }
                        currentOnValueChangeFinished()
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val trackHeightPx = trackHeight.toPx()
            val trackTop = (size.height - trackHeightPx) / 2f
            val trackCorner = CornerRadius(trackHeightPx / 2f)
            drawRoundRect(
                color = if (enabled) colors.surfaceSunken else colors.textSecondary.copy(alpha = 0.35f),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackHeightPx),
                cornerRadius = trackCorner
            )
            val filledWidth = size.width * fraction
            if (filledWidth > 0f) {
                drawRoundRect(
                    color = if (enabled) colors.accent else colors.textSecondary,
                    topLeft = Offset(0f, trackTop),
                    size = Size(filledWidth, trackHeightPx),
                    cornerRadius = trackCorner
                )
            }
        }
    }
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
