package com.auraline.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.semantics.role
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
    onSelect: () -> Unit = {},
    onLiveValue: (Float) -> Unit = {},
    onInteractionStart: () -> Unit = {},
    onInteractionEnd: () -> Unit = {},
    onDragStart: () -> Unit = {},
    onDragEnd: () -> Unit = {}
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val touchSlop = LocalViewConfiguration.current.touchSlop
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
            // Un solo Canvas dibuja pista + relleno + línea de 0 dB + tirador con la MISMA
            // altura medida (size.height). Tirador, relleno y 0 dB quedan siempre alineados (±1px).
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val centerY = h * 0.5f                                  // 0 dB exactamente en el centro
                val thumbY = (h * (1f - normalized)).coerceIn(0f, h)    // mismo cálculo que el arrastre
                val trackPx = 4.dp.toPx()
                val trackX = (w - trackPx) / 2f

                // Pista de fondo
                drawRoundRect(
                    color = colors.neumorphicCavity,
                    topLeft = Offset(trackX, 0f),
                    size = Size(trackPx, h),
                    cornerRadius = CornerRadius(trackPx / 2f)
                )
                // Relleno desde el centro (0 dB) hasta el tirador, mismo extremo que el tirador
                val fillTop = kotlin.math.min(centerY, thumbY)
                val fillBottom = kotlin.math.max(centerY, thumbY)
                if (fillBottom - fillTop > 0.5f) {
                    drawRoundRect(
                        brush = activeTrackBrush,
                        topLeft = Offset(trackX, fillTop),
                        size = Size(trackPx, fillBottom - fillTop),
                        cornerRadius = CornerRadius(trackPx / 2f)
                    )
                }
                // Marca de 0 dB en la línea central
                drawLine(
                    color = colors.textSecondary.copy(alpha = 0.6f),
                    start = Offset(0f, centerY),
                    end = Offset(w, centerY),
                    strokeWidth = 1.dp.toPx()
                )
                // Tirador (mismo lienzo, misma altura medida)
                val thumbW = 36.dp.toPx()
                val thumbH = 12.dp.toPx()
                val thumbTop = (thumbY - thumbH / 2f).coerceIn(0f, (h - thumbH).coerceAtLeast(0f))
                drawRoundRect(
                    color = colors.surfaceElevated,
                    topLeft = Offset((w - thumbW) / 2f, thumbTop),
                    size = Size(thumbW, thumbH),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )
                drawRoundRect(
                    color = colors.outline,
                    topLeft = Offset((w - thumbW) / 2f, thumbTop),
                    size = Size(thumbW, thumbH),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx())
                )
                // marca central del tirador
                drawLine(
                    color = colors.textPrimary,
                    start = Offset(w / 2f, thumbTop + 2.dp.toPx()),
                    end = Offset(w / 2f, thumbTop + thumbH - 2.dp.toPx()),
                    strokeWidth = 2.dp.toPx()
                )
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
