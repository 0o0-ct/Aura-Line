package com.auraline.core.ui.components

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.auraline.core.ui.theme.AuraTheme
import com.auraline.core.ui.theme.LocalGlassIntensity
import com.auraline.core.ui.theme.LocalReduceTransparency
import kotlin.math.max

/**
 * Superficie "Cristal Líquido" reservada SOLO para capas flotantes:
 * dock / navigation rail, controles superiores flotantes, burbujas de valor sobre faders,
 * píldora inspectora, sheets, diálogos y tarjetas de recorrido.
 *
 * El desenfoque `RenderEffect` (Android 12+ / API 31+) se aplica únicamente sobre una
 * capa de fondo aislada detrás del contenido para que textos e iconos queden siempre 100% nítidos.
 */
@Composable
fun AuraGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    accentGlow: Color = AuraTheme.colors.accent,
    glassIntensityOverride: Int? = null,
    pressSquish: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = AuraTheme.colors
    val density = LocalDensity.current
    val intensity = (glassIntensityOverride ?: LocalGlassIntensity.current).coerceIn(0, 100)
    val reduceTransparency = LocalReduceTransparency.current
    val g = if (reduceTransparency) 0f else intensity / 100f

    var touchGlint by remember { mutableStateOf<Offset?>(null) }
    var isPressed by remember { mutableStateOf(false) }

    val scale by animateFloatAsState(
        targetValue = if (pressSquish && isPressed) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 550f),
        label = "glassSquish"
    )

    val tintAlpha = if (g <= 0.001f) 0.98f else (0.86f - 0.54f * g).coerceIn(0.28f, 0.98f)
    val rimAlpha = if (g <= 0.001f) 0.22f else (0.16f + 0.62f * g).coerceIn(0.16f, 0.85f)
    val blurPx = with(density) { (4f + 22f * g).dp.toPx() }
    val elevationDp = if (g <= 0.001f) 4.dp else (8 + 10 * g).dp

    val surfaceBase = colors.surfaceElevated
    val rimBrush = remember(accentGlow, rimAlpha, g) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = rimAlpha),
                accentGlow.copy(alpha = rimAlpha * 0.65f),
                Color.White.copy(alpha = rimAlpha * 0.14f)
            )
        )
    }

    val pointerModifier = Modifier.pointerInput(g, pressSquish) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val active = event.changes.firstOrNull { it.pressed }
                if (active != null) {
                    isPressed = true
                    touchGlint = active.position
                } else {
                    isPressed = false
                    touchGlint = null
                }
            }
        }
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = elevationDp,
                shape = shape,
                ambientColor = accentGlow.copy(alpha = 0.28f),
                spotColor = accentGlow.copy(alpha = 0.36f)
            )
            .clip(shape)
            .then(pointerModifier)
    ) {
        // Capa de fondo aislada: aquí se aplica el tinte y el RenderEffect en API 31+ sin
        // afectar la nitidez del texto ni los controles en primer plano.
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(surfaceBase.copy(alpha = tintAlpha))
                .then(
                    if (g > 0.02f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Modifier.graphicsLayer {
                            renderEffect = AndroidRenderEffect
                                .createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
                                .asComposeRenderEffect()
                        }
                    } else {
                        Modifier
                    }
                )
        )

        // Brillo interior sutil + destello especular que sigue el dedo
        Box(
            modifier = Modifier
                .matchParentSize()
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.08f + 0.10f * g),
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.18f)
                            )
                        )
                    )
                    touchGlint?.let { pos ->
                        if (g > 0.05f) {
                            val r = max(size.width, size.height) * 0.45f
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.20f * g),
                                        accentGlow.copy(alpha = 0.10f * g),
                                        Color.Transparent
                                    ),
                                    center = pos,
                                    radius = r
                                ),
                                center = pos,
                                radius = r
                            )
                        }
                    }
                }
                .border(width = 1.dp, brush = rimBrush, shape = shape)
        )

        content()
    }
}

/** Línea divisoria luminosa característica ("Aura Line") con ciclo A1 → A2 → A3 → A4. */
@Composable
fun AuraLineDivider(
    modifier: Modifier = Modifier,
    thickness: Dp = 1.5.dp,
    alpha: Float = 0.85f
) {
    val colors = AuraTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(thickness)
            .background(
                Brush.horizontalGradient(
                    colors.auraLineStops.map { it.copy(alpha = alpha) }
                )
            )
    )
}

/** Borde fino ciclante A1 → A2 → A3 → A4 para tarjetas destacadas u orbes. */
fun Modifier.auraLineBorder(
    width: Dp = 1.5.dp,
    shape: Shape = RoundedCornerShape(24.dp),
    alpha: Float = 0.9f
): Modifier = composed {
    val stops = AuraTheme.colors.auraLineStops.map { it.copy(alpha = alpha) }
    border(width = width, brush = Brush.linearGradient(stops), shape = shape)
}
