package com.auraline.core.ui.components

import android.graphics.Paint as AndroidPaint
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import com.auraline.core.ui.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.core.domain.EqBand
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.FrequencyResponse
import com.auraline.core.ui.theme.AuraTheme
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Cuando el motor está apagado los controles pierden el color de acento. */
val LocalPowered = androidx.compose.runtime.staticCompositionLocalOf { true }

@Composable
fun controlAccent(): Color =
    if (LocalPowered.current) AuraTheme.colors.accent else AuraTheme.colors.textSecondary


/**
 * Modificadores para sombras Neumórficas personalizadas (2.5D)
 */
fun Modifier.neumorphicConvex(
    radius: Dp,
    highlightColor: Color,
    shadowColor: Color,
    elevation: Dp = 8.dp
) = this.drawWithCache {
    val cornerRadius = radius.toPx()
    val blurRadius = (elevation.toPx() * 1.5f).coerceAtLeast(1f) // Blur más difuso como en el diseño de referencia
    val dx = elevation.toPx()
    val dy = elevation.toPx()

    val paintHighlight = Paint().apply {
        color = highlightColor
        asFrameworkPaint().apply {
            maskFilter = android.graphics.BlurMaskFilter(blurRadius, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
    }

    val paintShadow = Paint().apply {
        color = shadowColor
        asFrameworkPaint().apply {
            maskFilter = android.graphics.BlurMaskFilter(blurRadius, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
    }

    onDrawBehind {
        drawIntoCanvas { canvas ->
            // Sombra inferior derecha (Oscura)
            canvas.drawRoundRect(
                left = dx,
                top = dy,
                right = size.width + dx,
                bottom = size.height + dy,
                radiusX = cornerRadius,
                radiusY = cornerRadius,
                paint = paintShadow
            )
            // Brillo superior izquierdo (Claro)
            canvas.drawRoundRect(
                left = -dx,
                top = -dy,
                right = size.width - dx,
                bottom = size.height - dy,
                radiusX = cornerRadius,
                radiusY = cornerRadius,
                paint = paintHighlight
            )
        }
    }
}

fun Modifier.neumorphicConcave(
    radius: Dp,
    shadowColor: Color,
    highlightColor: Color,
    elevation: Dp = 4.dp
) = this.drawWithCache {
    val cornerRadius = radius.toPx()
    val blurRadius = elevation.toPx().coerceAtLeast(1f)
    val dx = (elevation / 1.5f).toPx()
    val dy = (elevation / 1.5f).toPx()
    val strokeW = elevation.toPx() * 2

    val paintShadow = Paint().apply {
        color = shadowColor
        style = androidx.compose.ui.graphics.PaintingStyle.Stroke
        strokeWidth = strokeW // Stroke más grueso para que se vea más natural al difuminar
        asFrameworkPaint().apply {
            maskFilter = android.graphics.BlurMaskFilter(blurRadius, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
    }

    val paintHighlight = Paint().apply {
        color = highlightColor
        style = androidx.compose.ui.graphics.PaintingStyle.Stroke
        strokeWidth = strokeW
        asFrameworkPaint().apply {
            maskFilter = android.graphics.BlurMaskFilter(blurRadius, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
    }

    onDrawBehind {
        drawIntoCanvas { canvas ->
            // Sombra interior superior izquierda (simulando que la luz viene de arriba a la izquierda y pega dentro)
            canvas.drawRoundRect(
                left = -dx,
                top = -dy,
                right = size.width + dx,
                bottom = size.height + dy,
                radiusX = cornerRadius,
                radiusY = cornerRadius,
                paint = paintShadow
            )
            // Brillo interior inferior derecho
            canvas.drawRoundRect(
                left = -dx,
                top = -dy,
                right = size.width + dx,
                bottom = size.height + dy,
                radiusX = cornerRadius,
                radiusY = cornerRadius,
                paint = paintHighlight
            )
        }
    }
}

/** Permite que Ajustes desactive la vibración de toda la app. */
val LocalHapticsEnabled = androidx.compose.runtime.staticCompositionLocalOf { true }

@Composable
fun hapticFeedback(): () -> Unit {
    val enabledState = rememberUpdatedState(LocalHapticsEnabled.current)
    val context = LocalContext.current
    val feedback = LocalHapticFeedback.current
    return {
        if (enabledState.value) {
            runCatching {
                val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    context.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                }
                if (vibrator != null && vibrator.hasVibrator()) {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        vibrator.vibrate(android.os.VibrationEffect.createPredefined(android.os.VibrationEffect.EFFECT_CLICK))
                    } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        vibrator.vibrate(android.os.VibrationEffect.createOneShot(15, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(15)
                    }
                } else {
                    feedback.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            }.onFailure {
                feedback.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }
}

/**
 * Contenedor Glassmorphism inspirado en Apple HIG y OpenDesign:
 * Superficie translúcida con degradado sutil de cristal esmerilado y
 * borde especular con luz superior (specular rim light).
 */
@Composable
fun AuraCard(
    modifier: Modifier = Modifier,
    shapeRadius: Dp = 22.dp,
    /** Borde de acento para tarjetas de primer nivel (estado del motor, héroe). */
    borderColor: Color? = null,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    val colors = AuraTheme.colors
    val shape = RoundedCornerShape(shapeRadius)

    // Glassmorphism adaptado: más oscuro y con relieve convexo
    val glassGradient = Brush.verticalGradient(
        listOf(
            colors.glassSurfaceStart,
            colors.glassSurfaceEnd
        )
    )
    // Simular el corte del cristal (10% opacity white on top)
    val borderGradient = Brush.verticalGradient(
        listOf(
            Color(0x1AFFFFFF),
            Color.Transparent,
            Color(0x05FFFFFF)
        )
    )

    Column(
        modifier = modifier
            .background(glassGradient, shape)
            .then(
                if (borderColor != null) Modifier.border(1.5.dp, borderColor, shape)
                else Modifier.border(1.dp, borderGradient, shape)
            )
            .padding(16.dp),
        content = content
    )
}

/**
 * Título de sección con tipografía Apple SF: mayúsculas compactas,
 * tracking expandido y soporte para badge / texto secundario con brillo.
 */
@Composable
fun SectionTitle(text: String, trailing: String? = null, modifier: Modifier = Modifier) {
    val colors = AuraTheme.colors
    val accent = controlAccent()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text.uppercase(),
            color = colors.textSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.1.sp
        )
        if (trailing != null) {
            Text(
                text = trailing,
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.1).sp
            )
        }
    }
}

/**
 * Píldora de estado estilo Dynamic Island / Apple Capsule:
 * Translucidez de vidrio, borde reflectante y punto de pulso con aura de neón.
 */
@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    val pillShape = RoundedCornerShape(999.dp)
    val colors = AuraTheme.colors
    Row(
        modifier = modifier
            // Relieve hundido tipo Dynamic Island
            .neumorphicConcave(
                radius = 999.dp,
                shadowColor = colors.neumorphicCavity,
                highlightColor = Color(0x0AFFFFFF),
                elevation = 2.dp
            )
            .background(colors.neumorphicCavity, pillShape)
            // Estado del motor: TalkBack anuncia cambios de estado sin interrumpir.
            .semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
            }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                // Efecto brillo/neón para el LED
                .shadow(elevation = 4.dp, shape = CircleShape, ambientColor = color)
                .background(color, CircleShape)
        )
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.1.sp
        )
    }
}

/**
 * Chip selector híbrido Neumorfismo + Glassmorphism:
 * En reposo: botón táctil extruido suave con doble sombra.
 * Seleccionado: cápsula de cristal translúcido con brillo de neón y borde especular Apple.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SelectableChip(
    text: String = "",
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    val colors = AuraTheme.colors
    val accent = controlAccent()
    val haptic = hapticFeedback()
    val shape = RoundedCornerShape(999.dp)

    val backgroundBrush = if (selected) {
        Brush.verticalGradient(
            listOf(accent.copy(alpha = 0.55f), accent.copy(alpha = 0.25f))
        )
    } else {
        Brush.verticalGradient(
            listOf(colors.glassSurfaceStart, colors.glassSurfaceEnd)
        )
    }

    val borderBrush = if (selected) {
        Brush.verticalGradient(
            listOf(accent, accent.copy(alpha = 0.5f))
        )
    } else {
        Brush.verticalGradient(
            listOf(Color(0x1AFFFFFF), Color.Transparent)
        )
    }

    // Inactivo = Convexo. Activo = Cóncavo + Brillo
    val interactionModifier = if (selected) {
        Modifier.neumorphicConcave(
            radius = 999.dp,
            shadowColor = colors.neumorphicCavity,
            highlightColor = accent.copy(alpha = 0.5f),
            elevation = 4.dp
        )
    } else {
        Modifier.neumorphicConvex(
            radius = 999.dp,
            highlightColor = colors.neumorphicHighlight,
            shadowColor = colors.neumorphicShadow,
            elevation = 3.dp
        )
    }

    val horizontalPadding = if (text.isEmpty()) 18.dp else 14.dp
    val verticalPadding = if (text.isEmpty()) 12.dp else 8.dp
    val iconSize = if (text.isEmpty()) 22.dp else 16.dp

    val chipStateDescription = stringResource(
        if (selected) R.string.aura_selected else R.string.aura_not_selected
    )
    val chipContentDescription = contentDescription

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .then(interactionModifier)
            .background(backgroundBrush, shape)
            .border(1.5.dp, borderBrush, shape)
            .clip(shape)
            .semantics {
                role = Role.Button
                stateDescription = chipStateDescription
                // Chips sin texto (solo icono): descripción obligatoria para TalkBack.
                if (text.isEmpty() && chipContentDescription != null) {
                    this.contentDescription = chipContentDescription
                }
            }
            .combinedClickable(
                onClick = {
                    haptic()
                    onClick()
                },
                onLongClick = onLongClick?.let {
                    {
                        haptic()
                        it()
                    }
                }
            )
            .padding(horizontal = horizontalPadding, vertical = verticalPadding)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            icon?.let {
                Icon(
                    imageVector = it,
                    contentDescription = text.ifEmpty { null },
                    tint = if (selected) colors.textPrimary else colors.textSecondary,
                    modifier = Modifier.size(iconSize)
                )
            }
            if (text.isNotEmpty()) {
                Text(
                    text = text,
                    color = if (selected) colors.textPrimary else colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Fader de precisión para consolas de audio profesionales:
 * - Ranura cóncava neumórfica (ranura hundida con sombra interior).
 * - Columna líquida de neón con resplandor (bloom) desde 0 dB hasta el valor actual.
 * - Marca fresada a 0 dB.
 * - Botón/deslizador extruido táctil con degradado metálico, borde superior especular
 *   y estrías de agarre antideslizante con iluminación de neón.
 */
@Composable
fun BandFader(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    height: Dp = 150.dp,
    label: String = "",
    valueText: String = "",
    highlighted: Boolean = false,
    faderWidth: Dp = 36.dp,
    subtitle: String = ""
) {
    val colors = AuraTheme.colors
    val accent = controlAccent()
    val haptic = hapticFeedback()
    val currentValue by rememberUpdatedState(value)
    val currentRange by rememberUpdatedState(valueRange)
    val currentOnChange by rememberUpdatedState(onValueChange)

    val span = (currentRange.endInclusive - currentRange.start).takeIf { it > 0f } ?: 1f
    val normalized = ((value - currentRange.start) / span).coerceIn(0f, 1f)
    val zeroFraction = ((0f - currentRange.start) / span).coerceIn(0f, 1f)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(faderWidth)
            // TalkBack: anuncia la banda y su ganancia, y permite ajustar
            // deslizando arriba/abajo sobre el fader (sin depender del gesto visual).
            .semantics(mergeDescendants = true) {
                if (label.isNotEmpty()) contentDescription = label
                if (valueText.isNotEmpty()) stateDescription = valueText
                setProgress { newValue ->
                    currentOnChange(newValue.coerceIn(currentRange.start, currentRange.endInclusive))
                    true
                }
            }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .width(faderWidth)
                .height(height)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { offset ->
                            haptic()
                            val paddingPx = 12.dp.toPx()
                            val usablePx = size.height - paddingPx * 2f
                            if (usablePx > 0f) {
                                val yPx = (offset.y - paddingPx).coerceIn(0f, usablePx)
                                val pct = 1f - (yPx / usablePx)
                                val span = currentRange.endInclusive - currentRange.start
                                val newValue = currentRange.start + (pct * span)
                                currentOnChange(newValue.coerceIn(currentRange.start, currentRange.endInclusive))
                            }
                        },
                        onDoubleTap = {
                            haptic()
                            currentOnChange(0f)
                        }
                    )
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { _ -> haptic() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val paddingPx = 12.dp.toPx()
                            val usablePx = size.height - paddingPx * 2f
                            if (usablePx > 0f) {
                                val deltaPct = -dragAmount.y / usablePx
                                val span = currentRange.endInclusive - currentRange.start
                                val newValue = (currentValue + deltaPct * span).coerceIn(currentRange.start, currentRange.endInclusive)
                                if (newValue.toInt() != currentValue.toInt()) {
                                    haptic()
                                }
                                currentOnChange(newValue)
                            }
                        }
                    )
                }
        ) {
            // Canal profundamente hundido 3D
            val cavityWidth = 14.dp
            Box(
                modifier = Modifier
                    .width(cavityWidth)
                    .fillMaxHeight()
                    .padding(vertical = 12.dp)
                    .neumorphicConcave(
                        radius = cavityWidth / 2,
                        shadowColor = colors.neumorphicCavity,
                        highlightColor = colors.neumorphicHighlight,
                        elevation = 5.dp
                    )
                    .background(colors.background, RoundedCornerShape(cavityWidth / 2))
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                val padding = 12.dp.toPx()
                val usable = size.height - padding * 2
                val centerX = size.width / 2f
                val zeroY = padding + usable * (1f - zeroFraction)
                val thumbY = padding + usable * (1f - normalized)

                val fillColor = if (highlighted) accent else accent.copy(alpha = 0.9f)
                val topY = min(zeroY, thumbY)
                val bottomY = max(zeroY, thumbY)
                val barWidth = 8.dp.toPx()

                if (kotlin.math.abs(thumbY - zeroY) > 1.5f) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(fillColor, fillColor.copy(alpha = 0.6f)),
                            startY = topY,
                            endY = bottomY
                        ),
                        topLeft = Offset(centerX - barWidth / 2f, topY),
                        size = Size(barWidth, bottomY - topY),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }

                // Marca de 0 dB
                drawLine(
                    color = colors.textSecondary.copy(alpha = 0.4f),
                    start = Offset(centerX - 16.dp.toPx(), zeroY),
                    end = Offset(centerX + 16.dp.toPx(), zeroY),
                    strokeWidth = 2.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Thumb 3D Fader (mayor volumen y relieve 3D)
            val thumbYPadding = 12.dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = thumbYPadding)
            ) {
                Box(
                    modifier = Modifier
                        .offset(
                            x = (faderWidth - 32.dp) / 2,
                            y = (height - thumbYPadding * 2 - 20.dp) * (1f - normalized)
                        )
                        .size(width = 32.dp, height = 20.dp)
                        .shadow(elevation = 8.dp, shape = RoundedCornerShape(8.dp))
                        .neumorphicConvex(
                            radius = 8.dp,
                            highlightColor = colors.neumorphicHighlight,
                            shadowColor = colors.neumorphicShadow,
                            elevation = 6.dp
                        )
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    colors.surfaceElevated,
                                    colors.background
                                )
                            ),
                            RoundedCornerShape(8.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    // Franja LED central brillante
                    Box(
                        modifier = Modifier
                            .size(width = 16.dp, height = 3.dp)
                            .shadow(elevation = 2.dp, shape = RoundedCornerShape(1.5.dp))
                            .background(if (highlighted) accent else colors.textSecondary, RoundedCornerShape(1.5.dp))
                    )
                }
            }
        }

        if (label.isNotEmpty()) {
            Text(
                text = label,
                color = if (highlighted) controlAccent() else colors.textPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        if (valueText.isNotEmpty()) {
            Text(
                text = valueText,
                color = if (highlighted) controlAccent() else colors.textSecondary.copy(alpha = 0.85f),
                fontSize = 10.sp,
                fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
        }
        if (subtitle.isNotEmpty()) {
            Text(
                text = subtitle,
                color = colors.textSecondary.copy(alpha = 0.85f),
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp)
            )
        }
    }
}

/**
 * Control rotativo 3D de alta precisión tipo consola de estudio de gama alta (AuraKnob):
 * Diseño minimalista profesional con canal cóncavo, arco LED de progreso limpio,
 * marcas cardinales sutiles y perilla central 3D con indicador de orientación.
 */
@Composable
fun AuraKnob(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    diameter: Dp = 92.dp,
    label: String = "",
    valueText: String = "",
    enabled: Boolean = true
) {
    val colors = AuraTheme.colors
    val accent = controlAccent()
    val haptic = hapticFeedback()
    val currentValue by rememberUpdatedState(value)
    val currentRange by rememberUpdatedState(valueRange)
    val currentOnChange by rememberUpdatedState(onValueChange)

    val startAngle = 135f
    val sweepAngle = 270f
    val span = (valueRange.endInclusive - valueRange.start).takeIf { it > 0f } ?: 1f
    val normalized = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val animated = animateFloatAsState(targetValue = normalized, label = "knob").value
    val currentAngle = startAngle + sweepAngle * animated

    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(diameter)
                .neumorphicConvex(
                    radius = diameter / 2,
                    highlightColor = colors.neumorphicHighlight,
                    shadowColor = colors.neumorphicShadow,
                    elevation = 8.dp
                )
                .background(colors.surfaceElevated, CircleShape)
                .pointerInput(enabled) {
                    detectTapGestures(onDoubleTap = {
                        if (!enabled) return@detectTapGestures
                        haptic()
                        currentOnChange(((currentRange.start + currentRange.endInclusive) / 2f))
                    })
                }
                .pointerInput(enabled) {
                    var accumulated = 0f
                    detectDragGestures(
                        onDragStart = {
                            haptic()
                            accumulated = 0f
                        },
                        onDrag = { change, drag ->
                            if (!enabled) return@detectDragGestures
                            change.consume()
                            accumulated -= drag.y
                            val delta = (accumulated / 200f) * span
                            val newValue = (currentValue + delta).coerceIn(currentRange.start, currentRange.endInclusive)
                            if (newValue.toInt() != currentValue.toInt()) {
                                haptic()
                            }
                            currentOnChange(newValue)
                            accumulated = 0f
                        }
                    )
                }
        ) {
            // Fondo cóncavo exterior (pista del dial)
            Box(
                modifier = Modifier
                    .size(diameter - 20.dp)
                    .neumorphicConcave(
                        radius = (diameter - 20.dp) / 2,
                        shadowColor = colors.neumorphicCavity,
                        highlightColor = colors.neumorphicHighlight,
                        elevation = 4.dp
                    )
                    .background(colors.background, CircleShape)
            )

            // Arco LED de progreso y marcas cardinales
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 5.dp.toPx()
                val topLeft = Offset(10.dp.toPx(), 10.dp.toPx())
                val sizeArc = Size(size.width - 20.dp.toPx(), size.height - 20.dp.toPx())

                // Pista de fondo del arco
                drawArc(
                    color = accent.copy(alpha = 0.12f),
                    startAngle = startAngle,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    topLeft = topLeft,
                    size = sizeArc,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )

                // Arco de progreso activo
                if (animated > 0.01f) {
                    drawArc(
                        color = accent,
                        startAngle = startAngle,
                        sweepAngle = sweepAngle * animated,
                        useCenter = false,
                        topLeft = topLeft,
                        size = sizeArc,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }

                // 5 marcas cardinales sutiles
                val cardinalSteps = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)
                for (step in cardinalSteps) {
                    val deg = startAngle + sweepAngle * step
                    val rad = Math.toRadians(deg.toDouble())
                    val rOuter = size.width / 2f - 4.dp.toPx()
                    val rInner = rOuter - 4.dp.toPx()
                    val start = Offset(
                        (center.x + rInner * cos(rad)).toFloat(),
                        (center.y + rInner * sin(rad)).toFloat()
                    )
                    val end = Offset(
                        (center.x + rOuter * cos(rad)).toFloat(),
                        (center.y + rOuter * sin(rad)).toFloat()
                    )
                    drawLine(
                        color = colors.textSecondary.copy(alpha = 0.5f),
                        start = start,
                        end = end,
                        strokeWidth = 1.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // Perilla central 3D giratoria (Dial Cap)
            Box(
                modifier = Modifier
                    .size(diameter - 40.dp)
                    .shadow(elevation = 6.dp, shape = CircleShape)
                    .neumorphicConvex(
                        radius = (diameter - 40.dp) / 2,
                        highlightColor = colors.neumorphicHighlight,
                        shadowColor = colors.neumorphicShadow,
                        elevation = 5.dp
                    )
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                colors.surfaceElevated,
                                colors.background
                            )
                        ),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                // Indicador visual 3D (punto indicador en el borde de la perilla)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val rad = Math.toRadians(currentAngle.toDouble())
                            val distFromCenter = (size.width / 2f) - 10.dp.toPx()
                            val dotX = center.x + distFromCenter * cos(rad).toFloat()
                            val dotY = center.y + distFromCenter * sin(rad).toFloat()
                            drawCircle(
                                color = accent,
                                radius = 3.5.dp.toPx(),
                                center = Offset(dotX, dotY)
                            )
                        }
                )

                if (valueText.isNotEmpty()) {
                    Text(
                        text = valueText,
                        color = colors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
        if (label.isNotEmpty()) {
            Text(
                text = label,
                color = colors.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 6.dp),
                maxLines = 1
            )
        }
    }
}

/**
 * Fila deslizadora táctil con estética Apple / Neumorphic:
 * Canal empotrado, cursor de cápsula con sombra física y brillo de luz superior.
 */
/**
 * Analizador de espectro en tiempo real con estética Apple / Glassmorphism:
 * 25 barras de ancho uniforme y esquinas redondeadas tipo cápsula, ranuras empotradas
 * de precisión (hardware meter wells), degradado luminoso cian-azul y resaltado de pico.
 */
@Composable
fun SpectrumBars(
    levels: FloatArray,
    edges: List<Float> = emptyList(),
    modifier: Modifier = Modifier,
    height: Dp = 62.dp
) {
    val accent = controlAccent()
    val shape = RoundedCornerShape(16.dp)

    val colors = AuraTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            // Panel cóncavo (hundido)
            .neumorphicConcave(
                radius = 16.dp,
                shadowColor = colors.neumorphicCavity,
                highlightColor = Color(0x0AFFFFFF),
                elevation = 6.dp
            )
            .background(
                Brush.verticalGradient(
                    listOf(colors.neumorphicCavity, colors.background)
                ),
                shape
            )
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val count = levels.size
            if (count == 0) return@Canvas

            val gap = 2.2.dp.toPx()
            val totalGaps = gap * (count - 1)
            val barWidth = ((size.width - totalGaps) / count).coerceAtLeast(1.5f)
            val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
            val minBarHeight = (barWidth * 0.85f).coerceAtMost(size.height * 0.2f)
            val slotColor = colors.outline.copy(alpha = 0.16f)
            val barBrush = Brush.verticalGradient(
                colors = listOf(colors.textPrimary, accent),
                startY = 0f,
                endY = size.height
            )

            for (index in 0 until count) {
                val left = index * (barWidth + gap)
                val level = levels[index].coerceIn(0f, 1f)

                // 1. Ranura física empotrada de fondo (canal inactivo visible)
                drawRoundRect(
                    color = slotColor,
                    topLeft = Offset(left, 0f),
                    size = Size(barWidth, size.height),
                    cornerRadius = radius
                )

                // 2. Barra activa con altura proporcional y degradado luminoso
                val barHeight = minBarHeight + level * (size.height - minBarHeight)
                val top = size.height - barHeight

                drawRoundRect(
                    brush = barBrush,
                    topLeft = Offset(left, top),
                    size = Size(barWidth, barHeight),
                    cornerRadius = radius,
                    alpha = 0.35f + 0.65f * level
                )

                // 3. Resaltado de cúspide (LED glow en la cresta de la barra)
                if (level > 0.04f) {
                    val capHeight = (barWidth * 0.55f).coerceAtLeast(1.5.dp.toPx())
                    drawRoundRect(
                        color = colors.textPrimary.copy(alpha = (0.50f + 0.50f * level).coerceIn(0f, 1f)),
                        topLeft = Offset(left, top),
                        size = Size(barWidth, capHeight),
                        cornerRadius = radius
                    )
                }
            }

            // Línea sutil de referencia base
            drawLine(
                color = colors.textSecondary.copy(alpha = 0.12f),
                start = Offset(0f, size.height),
                end = Offset(size.width, size.height),
                strokeWidth = 1.dp.toPx()
            )
        }
    }
}

@Composable
fun AuraSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = AuraTheme.colors
    val accent = if (enabled) controlAccent() else colors.textSecondary
    val haptic = hapticFeedback()
    val currentValue by rememberUpdatedState(value)
    val currentRange by rememberUpdatedState(valueRange)
    val currentOnChange by rememberUpdatedState(onValueChange)

    val span = (currentRange.endInclusive - currentRange.start).takeIf { it > 0f } ?: 1f
    val fraction = ((value - currentRange.start) / span).coerceIn(0f, 1f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            // TalkBack: lee etiqueta + valor y permite ajustar con deslizamiento.
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = valueText
                setProgress { newValue ->
                    currentOnChange(newValue.coerceIn(currentRange.start, currentRange.endInclusive))
                    true
                }
            }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = if (enabled) colors.textPrimary else colors.textSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = valueText,
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .padding(top = 4.dp)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val thumbRadiusPx = 14.dp.toPx()
                        val usable = (size.width - thumbRadiusPx * 2f).coerceAtLeast(1f)
                        val pos = (offset.x - thumbRadiusPx).coerceIn(0f, usable)
                        val newValue = currentRange.start + (pos / usable) * span
                        haptic()
                        currentOnChange(newValue.coerceIn(currentRange.start, currentRange.endInclusive))
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectDragGestures(
                        onDragStart = { _ -> haptic() },
                        onDrag = { change, _ ->
                            change.consume()
                            val thumbRadiusPx = 14.dp.toPx()
                            val usable = (size.width - thumbRadiusPx * 2f).coerceAtLeast(1f)
                            val pos = (change.position.x - thumbRadiusPx).coerceIn(0f, usable)
                            val newValue = currentRange.start + (pos / usable) * span
                            val clamped = newValue.coerceIn(currentRange.start, currentRange.endInclusive)
                            if (clamped.toInt() != currentValue.toInt()) {
                                haptic()
                            }
                            currentOnChange(clamped)
                        }
                    )
                },
            contentAlignment = Alignment.CenterStart
        ) {
            // 1. Canal neumórfico cóncavo 3D horizontal (ranura profunda)
            val trackHeight = 12.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(trackHeight)
                    .neumorphicConcave(
                        radius = trackHeight / 2,
                        shadowColor = colors.neumorphicCavity,
                        highlightColor = colors.neumorphicHighlight,
                        elevation = 4.dp
                    )
                    .background(colors.background, RoundedCornerShape(trackHeight / 2))
            )

            // Progreso LED activo con gradiente horizontal
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(trackHeight)
                    .clip(RoundedCornerShape(trackHeight / 2))
                    .background(
                        Brush.horizontalGradient(
                            listOf(accent.copy(alpha = 0.6f), accent)
                        )
                    )
            )

            // Layout custom para el thumb 3D deslizante
            var widthPx by remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
            val currentDensity = androidx.compose.ui.platform.LocalDensity.current
            val density = currentDensity.density
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { widthPx = it.width.toFloat() }
            ) {
                val thumbWidth = 30.dp
                val thumbHeight = 22.dp
                val thumbRadiusPx = 15.dp
                val usableWidth = max(0f, widthPx - (thumbRadiusPx.value * 2 * density))

                Box(
                    modifier = Modifier
                        .offset(
                            x = with(androidx.compose.ui.platform.LocalDensity.current) { (thumbRadiusPx.toPx() + (usableWidth * fraction) - (thumbWidth.toPx() / 2)).toDp() },
                            y = 9.dp
                        )
                        .size(width = thumbWidth, height = thumbHeight)
                        .shadow(elevation = 6.dp, shape = RoundedCornerShape(8.dp))
                        .neumorphicConvex(
                            radius = 8.dp,
                            highlightColor = colors.neumorphicHighlight,
                            shadowColor = colors.neumorphicShadow,
                            elevation = 5.dp
                        )
                        .background(
                            Brush.verticalGradient(
                                listOf(colors.surfaceElevated, colors.background)
                            ),
                            RoundedCornerShape(8.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    // Franja LED central vertical en el thumb horizontal
                    Box(
                        modifier = Modifier
                            .size(width = 3.dp, height = 12.dp)
                            .shadow(elevation = 1.dp, shape = RoundedCornerShape(1.5.dp))
                            .background(accent, RoundedCornerShape(1.5.dp))
                    )
                }
            }
        }
    }
}

/**
 * Instrumento principal del ecualizador: curva de respuesta veraz con ejes
 * Hz/dB, nodos arrastrables y el analizador de espectro superpuesto en el
 * MISMO eje logarítmico. Sustituye al parche de 8 faders como vista principal.
 *
 * La curva se calcula con [FrequencyResponse], que refleja la cadena audible
 * real: preamp con headroom, bandas, HPF/LPF, shelves, tono, sub-bajo y bypass.
 */
@Composable
fun ResponseCurve(
    state: EqualizerState,
    bands: List<EqBand>,
    modifier: Modifier = Modifier,
    gainRangeDb: Float = 12f,
    sampleRateHz: Int = 48_000,
    isBluetooth: Boolean = false,
    spectrum: FloatArray = FloatArray(0),
    height: Dp = 250.dp,
    onBandGainChange: (bandId: Int, gainDb: Float) -> Unit = { _, _ -> },
    onBandSelected: (EqBand) -> Unit = {}
) {
    val colors = AuraTheme.colors
    val accent = controlAccent()
    val shape = RoundedCornerShape(18.dp)
    val haptic = hapticFeedback()
    val density = LocalDensity.current

    val currentOnGainChange by rememberUpdatedState(onBandGainChange)
    val currentOnSelected by rememberUpdatedState(onBandSelected)
    val currentBands by rememberUpdatedState(bands)

    val rangeDb = gainRangeDb.coerceIn(3f, 36f)
    val snapshot = remember(state, bands, sampleRateHz, isBluetooth) {
        FrequencyResponse.snapshot(state, bands, sampleRateHz, isBluetooth)
    }
    val curveDb = remember(snapshot) { FrequencyResponse.sampleCurve(snapshot, 128) }
    val currentSnapshot by rememberUpdatedState(snapshot)

    var draggedBandId by remember { mutableStateOf(-1) }
    var dragStartY by remember { mutableFloatStateOf(0f) }
    var dragStartGain by remember { mutableFloatStateOf(0f) }

    val axisLeft = with(density) { 34.dp.toPx() }
    val axisRight = with(density) { 10.dp.toPx() }
    val axisTop = with(density) { 10.dp.toPx() }
    val axisBottom = with(density) { 22.dp.toPx() }
    val labelSize = with(density) { 11.sp.toPx() }
    val labelPaint = remember { AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG) }

    val frequencyTicks = listOf(20f, 50f, 100f, 200f, 500f, 1_000f, 2_000f, 5_000f, 10_000f, 20_000f)
    val dbTicks = listOf(-rangeDb, -rangeDb / 2f, 0f, rangeDb / 2f, rangeDb)

    fun xFor(frequencyHz: Float, plotWidth: Float): Float =
        axisLeft + FrequencyResponse.fractionFor(frequencyHz) * plotWidth

    fun yFor(db: Float, plotHeight: Float, centerY: Float): Float =
        centerY - (db / rangeDb).coerceIn(-1.15f, 1.15f) * (plotHeight / 2.3f)

    fun nearestBand(
        bandList: List<EqBand>,
        snap: FrequencyResponse.Snapshot,
        x: Float,
        y: Float,
        plotWidth: Float,
        plotHeight: Float,
        centerY: Float
    ): EqBand? {
        if (plotWidth <= 0f || plotHeight <= 0f) return null
        var best: EqBand? = null
        var bestDistance = Float.MAX_VALUE
        for (band in bandList) {
            val nodeX = xFor(band.frequencyHz, plotWidth)
            val nodeY = yFor(snap.gainAt(band.frequencyHz), plotHeight, centerY)
            val distance = kotlin.math.hypot(nodeX - x, (nodeY - y) * 0.45f)
            if (distance < bestDistance) {
                bestDistance = distance
                best = band
            }
        }
        // Permite tocar cerca del nodo, no hace falta precisión quirúrgica.
        val maxDistance = with(density) { 26.dp.toPx() }
        if (best == null || bestDistance > maxDistance) return null
        return best
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(height)
                .neumorphicConcave(
                    radius = 18.dp,
                    shadowColor = colors.neumorphicCavity,
                    highlightColor = Color(0x0AFFFFFF),
                    elevation = 6.dp
                )
                .background(
                    Brush.verticalGradient(listOf(colors.neumorphicCavity, colors.background)),
                    shape
                )
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Curva de respuesta. Arrastra los nodos para ajustar las bandas."
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                val plotWidth = size.width - axisLeft - axisRight
                                val plotHeight = size.height - axisTop - axisBottom
                                val centerY = axisTop + plotHeight / 2f
                                val band = nearestBand(
                                    currentBands, currentSnapshot,
                                    offset.x, offset.y, plotWidth, plotHeight, centerY
                                )
                                draggedBandId = band?.id ?: -1
                                if (band != null) {
                                    dragStartY = offset.y
                                    dragStartGain = band.gainDb
                                    currentOnSelected(band)
                                    haptic()
                                }
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val id = draggedBandId
                                val band = currentBands.firstOrNull { it.id == id }
                                val plotHeight = size.height - axisTop - axisBottom
                                if (band != null && plotHeight > 0f) {
                                    val pxPerDb = plotHeight / (2.3f * rangeDb)
                                    val gain = (dragStartGain + (dragStartY - change.position.y) / pxPerDb)
                                        .coerceIn(-rangeDb, rangeDb)
                                    currentOnGainChange(band.id, gain)
                                }
                            },
                            onDragEnd = { draggedBandId = -1 },
                            onDragCancel = { draggedBandId = -1 }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = { offset ->
                                val plotWidth = size.width - axisLeft - axisRight
                                val plotHeight = size.height - axisTop - axisBottom
                                val centerY = axisTop + plotHeight / 2f
                                nearestBand(
                                    currentBands, currentSnapshot,
                                    offset.x, offset.y, plotWidth, plotHeight, centerY
                                )?.let { band ->
                                    haptic()
                                    currentOnGainChange(band.id, 0f)
                                }
                            }
                        )
                    }
            ) {
                        val plotWidth = size.width - axisLeft - axisRight
                        val plotHeight = size.height - axisTop - axisBottom
                        val centerY = axisTop + plotHeight / 2f
                        val bottomY = axisTop + plotHeight

                        val path = Path()
                        curveDb.forEachIndexed { index, db ->
                            val x = axisLeft + (index.toFloat() / (curveDb.size - 1)) * plotWidth
                            val y = yFor(db, plotHeight, centerY)
                            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        val fill = Path().apply {
                            addPath(path)
                            lineTo(axisLeft + plotWidth, bottomY)
                            lineTo(axisLeft, bottomY)
                            close()
                        }
                        val nodes = bands.map { band ->
                            Offset(
                                x = xFor(band.frequencyHz, plotWidth),
                                y = yFor(snapshot.gainAt(band.frequencyHz), plotHeight, centerY)
                            )
                        }
                        val fillBrush = Brush.verticalGradient(
                            colors = listOf(accent.copy(alpha = 0.24f), Color.Transparent),
                            startY = axisTop,
                            endY = bottomY
                        )
                        val glowStroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                        val lineStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                        val gridStroke = 1.dp.toPx()
                        val zeroDash = PathEffect.dashPathEffect(floatArrayOf(5f, 6f))

                        if (plotWidth <= 0f || plotHeight <= 0f) return@Canvas

                            // 1. Retícula: octavas y niveles en dB.
                            frequencyTicks.forEach { hz ->
                                val x = xFor(hz, plotWidth)
                                drawLine(
                                    color = colors.textSecondary.copy(alpha = 0.10f),
                                    start = Offset(x, axisTop),
                                    end = Offset(x, bottomY),
                                    strokeWidth = gridStroke
                                )
                            }
                            dbTicks.forEach { db ->
                                val y = yFor(db, plotHeight, centerY)
                                drawLine(
                                    color = colors.textSecondary.copy(alpha = if (db == 0f) 0.30f else 0.08f),
                                    start = Offset(axisLeft, y),
                                    end = Offset(axisLeft + plotWidth, y),
                                    strokeWidth = gridStroke,
                                    pathEffect = if (db == 0f) zeroDash else null
                                )
                            }

                            // 2. Analizador en el mismo eje que la curva.
                            if (spectrum.isNotEmpty()) {
                                val count = minOf(spectrum.size, bands.size)
                                for (i in 0 until count) {
                                    val level = spectrum[i].coerceIn(0f, 1f)
                                    if (level <= 0.01f) continue
                                    val center = bands[i].frequencyHz
                                    val lower = if (i == 0) {
                                        FrequencyResponse.MIN_HZ
                                    } else {
                                        kotlin.math.sqrt(center * bands[i - 1].frequencyHz)
                                    }
                                    val upper = if (i == count - 1) {
                                        FrequencyResponse.MAX_HZ
                                    } else {
                                        kotlin.math.sqrt(center * bands[i + 1].frequencyHz)
                                    }
                                    val left = xFor(lower, plotWidth)
                                    val right = xFor(upper, plotWidth)
                                    val barHeight = level * plotHeight * 0.3f
                                    drawRect(
                                        color = accent.copy(alpha = 0.10f + 0.20f * level),
                                        topLeft = Offset(left + 1f, bottomY - barHeight),
                                        size = Size((right - left - 2f).coerceAtLeast(1f), barHeight)
                                    )
                                }
                            }

                            // 3. Curva y relleno.
                            drawPath(path = fill, brush = fillBrush)
                            drawPath(path = path, color = accent.copy(alpha = 0.32f), style = glowStroke)
                            drawPath(path = path, color = accent, style = lineStroke)

                            // 4. Nodos arrastrables.
                            nodes.forEachIndexed { index, node ->
                                val active = bands.getOrNull(index)?.id == draggedBandId
                                drawCircle(
                                    color = if (active) colors.onAccent else colors.background,
                                    radius = if (active) 7.dp.toPx() else 4.dp.toPx(),
                                    center = node
                                )
                                drawCircle(
                                    color = accent,
                                    radius = if (active) 5.dp.toPx() else 2.5.dp.toPx(),
                                    center = node
                                )
                            }

                            // 5. Etiquetas de ejes (Hz / dB) y marcas de 0 dB.
                            labelPaint.color = colors.textSecondary.toArgb()
                            labelPaint.textSize = labelSize
                            labelPaint.textAlign = AndroidPaint.Align.RIGHT
                            dbTicks.forEach { db ->
                                val text = when {
                                    db > 0f -> "+${db.toInt()}"
                                    else -> db.toInt().toString()
                                }
                                drawContext.canvas.nativeCanvas.drawText(
                                    text,
                                    axisLeft - 6.dp.toPx(),
                                    yFor(db, plotHeight, centerY) + labelSize * 0.35f,
                                    labelPaint
                                )
                            }
                            labelPaint.textAlign = AndroidPaint.Align.CENTER
                            frequencyTicks.forEach { hz ->
                                drawContext.canvas.nativeCanvas.drawText(
                                    formatFrequency(hz),
                                    xFor(hz, plotWidth),
                                    size.height - 5.dp.toPx(),
                                    labelPaint
                                )
                            }
                        }
            }
        bands.firstOrNull { it.id == draggedBandId }?.let { active ->
            Text(
                text = "${formatFrequency(active.frequencyHz)} Hz · ${formatGain(active.gainDb)} dB",
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        Text(
            text = "Hz → · Ganancia en dB · Arrastra un nodo · doble toque = 0 dB",
            color = colors.textSecondary,
            fontSize = 10.sp,
            modifier = Modifier.padding(top = 4.dp)
        )
        Text(
            text = "Curva estática: preamp, bandas, HPF/LPF, shelves y tono. " +
                "Compresor, puerta, limitador y reverb son dinámicos y no se dibujan.",
            color = colors.textSecondary,
            fontSize = 9.sp
        )
    }
}

/**
 * Respuesta en frecuencia de un Biquad Peaking Filter (fórmula RBJ cookbook en dB).
 * Delegado al modelo de dominio para que la curva y el motor compartan fórmula.
 */
fun calculateBiquadMagnitudeDb(
    f: Float,
    f0: Float,
    gainDb: Float,
    q: Float = 3.46f,
    fs: Float = 48_000f
): Float = FrequencyResponse.peakingMagnitudeDb(f, f0, gainDb, q, fs)

/**
 * Interruptor táctil estilo Apple iOS / Control Center con Neumorfismo y Cristal:
 * Cápsula translúcida con brillo reactivo y cursor esférico táctil extruido.
 */
@Composable
fun AuraSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = AuraTheme.colors
    val accent = if (enabled) colors.accent else colors.textSecondary
    val haptic = hapticFeedback()

    val trackWidth = 50.dp
    val trackHeight = 28.dp
    val thumbSize = 22.dp

    val targetOffset = if (checked) trackWidth - thumbSize - 3.dp else 3.dp
    val thumbOffset by animateDpAsState(
        targetValue = targetOffset,
        animationSpec = tween(durationMillis = 180),
        label = "switchThumb"
    )

    // Pista con el acento a plenitud y pulgar con el color legible calculado
    // desde el contraste (blanco o negro según la paleta). Nada de pulgar
    // oscuro sobre cian: funciona igual con las 30 paletas.
    val trackColor by animateColorAsState(
        targetValue = if (checked) accent else colors.surfaceElevated,
        animationSpec = tween(durationMillis = 180),
        label = "switchBg"
    )
    val thumbColor = if (!enabled) {
        colors.textSecondary
    } else if (checked) {
        colors.onAccent
    } else {
        colors.textPrimary
    }

    // En el diseño de referencia, los toggles son cóncavos/hundidos (como pistas).
    val interactionModifier = Modifier.neumorphicConcave(
        radius = trackHeight / 2,
        shadowColor = colors.neumorphicCavity,
        highlightColor = colors.neumorphicHighlight,
        elevation = 3.dp
    )

    val stateLabel = stringResource(if (checked) R.string.aura_on else R.string.aura_off)

    Box(
        modifier = modifier
            .width(trackWidth)
            .height(trackHeight)
            .then(interactionModifier)
            .background(trackColor, RoundedCornerShape(999.dp))
            .semantics {
                role = Role.Switch
                stateDescription = stateLabel
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled
            ) {
                haptic()
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // En el diseño, cuando esta ON, se ve un pequeño punto interior en el thumb.
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(thumbSize)
                .neumorphicConvex(
                    radius = thumbSize / 2,
                    highlightColor = colors.neumorphicHighlight,
                    shadowColor = colors.neumorphicShadow,
                    elevation = 2.dp
                )
                .background(thumbColor, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(if (checked) accent else colors.background, CircleShape)
            )
        }
    }
}

fun formatFrequency(hz: Float): String = when {
    hz >= 1000f -> {
        val k = hz / 1000f
        if (k % 1f == 0f) "${k.toInt()}k" else String.format(java.util.Locale.US, "%.1fk", k)
    }
    else -> hz.toInt().toString()
}

fun formatGain(db: Float): String {
    val rounded = (db * 10).toInt() / 10f
    return if (rounded > 0f) "+$rounded" else "$rounded"
}
