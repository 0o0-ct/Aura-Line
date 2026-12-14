package com.auraline.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/**
 * Formas expresivas Material 3 para AuraLine Expressive.
 * Mezcla píldoras (999dp), círculos, squircles (36dp) y cortes asimétricos (40dp / 8dp).
 */
object AuraShapes {
    val PillShape = RoundedCornerShape(999.dp)
    val SquircleTileShape = RoundedCornerShape(36.dp)
    val CutHeroShape = RoundedCornerShape(
        topStart = 40.dp,
        topEnd = 8.dp,
        bottomEnd = 40.dp,
        bottomStart = 8.dp
    )
    val CutAltShape = RoundedCornerShape(
        topStart = 8.dp,
        topEnd = 40.dp,
        bottomEnd = 8.dp,
        bottomStart = 40.dp
    )
    val CardShape = RoundedCornerShape(24.dp)
    val InnerCardShape = RoundedCornerShape(18.dp)
    val DockShape = RoundedCornerShape(999.dp)
    val RailShape = RoundedCornerShape(32.dp)
    val FloatingPillShape = RoundedCornerShape(999.dp)
    val SheetShape = RoundedCornerShape(
        topStart = 32.dp,
        topEnd = 32.dp,
        bottomStart = 0.dp,
        bottomEnd = 0.dp
    )
    val MeterShape = RoundedCornerShape(10.dp)
}
