package com.auraline.core.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Las 30 paletas deben ser legibles sin excepciones: ni texto cian sobre
 * teal ni pulgar negro sobre cian. Estos tests son la red de seguridad que
 * faltaba cuando los colores se derivaban sólo por luminancia.
 */
class AuraThemeContrastTest {

    @Test
    fun allThirtyPalettesArePresent() {
        assertEquals(30, AuraPalettes.size)
        assertEquals(AuraPalettes.map { it.key }, (1..30).map { "p$it" })
    }

    @Test
    fun secondaryTextReachesAaOnEverySurface() {
        AuraPalettes.forEach { palette ->
            val colors = buildMonochromaticTheme(palette)
            listOf(colors.background, colors.surface, colors.surfaceElevated).forEach { surface ->
                val ratio = contrastRatio(colors.textSecondary, surface)
                assertTrue(
                    "${palette.key}: textSecondary vs superficie = $ratio (necesita >= 4.5)",
                    ratio >= 4.5f
                )
            }
        }
    }

    @Test
    fun onAccentIsReadableForEveryAccent() {
        AuraPalettes.forEach { palette ->
            val colors = buildMonochromaticTheme(palette)
            val ratio = contrastRatio(colors.onAccent, colors.accent)
            assertTrue(
                "${palette.key}: onAccent vs acento = $ratio (necesita >= 4.5)",
                ratio >= 4.5f
            )
        }
    }

    @Test
    fun readableOnChoosesTheBestColor() {
        assertTrue(contrastRatio(readableOn(androidx.compose.ui.graphics.Color(0xFF00E5CC)), androidx.compose.ui.graphics.Color(0xFF00E5CC)) >= 4.5f)
        assertTrue(contrastRatio(readableOn(androidx.compose.ui.graphics.Color(0xFFF5EBFA)), androidx.compose.ui.graphics.Color(0xFFF5EBFA)) >= 4.5f)
    }
}
