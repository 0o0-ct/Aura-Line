package com.auraline.core.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auraline.core.ui.icons.PowerOrbIcon
import com.auraline.core.ui.theme.AuraTheme

/**
 * Orbe de encendido circular concéntrico con anillo luminoso Aura Line (A1 → A2 → A3 → A4).
 */
@Composable
fun AuraPowerOrb(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 82.dp
) {
    val colors = AuraTheme.colors
    val haptic = hapticFeedback()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.94f
            enabled -> 1.0f
            else -> 0.96f
        },
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 420f),
        label = "orbScale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "orbAura")
    val spinDeg by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbSpin"
    )

    val auraStops = remember(colors.a1, colors.a2, colors.a3, colors.a4) {
        listOf(colors.a1, colors.a2, colors.a3, colors.a4, colors.a1)
    }

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = if (enabled) 18.dp else 4.dp,
                shape = CircleShape,
                ambientColor = colors.a1.copy(alpha = if (enabled) 0.55f else 0.12f),
                spotColor = colors.a2.copy(alpha = if (enabled) 0.65f else 0.12f)
            )
            .clip(CircleShape)
            .background(if (enabled) colors.surfaceElevated else colors.surfaceSunken, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch,
                onClick = {
                    haptic()
                    onToggle(!enabled)
                }
            )
            .semantics {
                role = Role.Switch
                contentDescription = "Interruptor maestro de AuraLine"
                stateDescription = if (enabled) "Motor activo" else "Motor detenido"
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 3.5.dp.toPx()
            val inset = stroke * 0.9f
            if (enabled) {
                rotate(degrees = spinDeg) {
                    drawCircle(
                        brush = Brush.sweepGradient(auraStops),
                        radius = (this.size.minDimension - inset * 2f) * 0.5f,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(colors.a1.copy(alpha = 0.24f), Color.Transparent)
                    ),
                    radius = this.size.minDimension * 0.44f
                )
            } else {
                drawCircle(
                    color = colors.outline.copy(alpha = 0.55f),
                    radius = (this.size.minDimension - inset * 2f) * 0.5f,
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PowerOrbIcon(
                primary = if (enabled) colors.a1 else colors.textSecondary,
                secondary = if (enabled) colors.a4 else colors.outline,
                size = size * 0.34f
            )
            Text(
                text = if (enabled) "ACTIVO" else "PAUSA",
                color = if (enabled) colors.a1Text else colors.textSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        }
    }
}
