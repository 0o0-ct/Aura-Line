package com.auraline.core.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Red de seguridad WCAG AA para las 10 paletas expresivas (4 acentos) y la
 * migración de claves legadas `p1..p30` / `aura`.
 */
class AuraThemeContrastTest {

    @Test
    fun allTenExpressivePalettesArePresent() {
        assertEquals(10, AuraPalettes.size)
        assertEquals("cuadruple_dinamico", AuraPalettes.first().key)
    }

    @Test
    fun legacyPaletteKeysMigrateSafely() {
        assertEquals("cuadruple_dinamico", paletteFor("aura").key)
        assertEquals("cuadruple_dinamico", paletteFor("p28").key)
        for (i in 1..30) {
            val migrated = paletteFor("p$i")
            assertTrue("p$i debe migrar a una de las 10 paletas", AuraPalettes.any { it.key == migrated.key })
        }
    }

    @Test
    fun primaryAndSecondaryTextReachAaOnEverySurface() {
        AuraPalettes.forEach { palette ->
            val colors = buildMonochromaticTheme(palette)
            listOf(colors.background, colors.surface, colors.surfaceElevated).forEach { surface ->
                val primaryRatio = contrastRatio(colors.textPrimary, surface)
                assertTrue(
                    "${palette.key}: textPrimary vs superficie = $primaryRatio (necesita >= 4.5)",
                    primaryRatio >= 4.5f
                )
                val secondaryRatio = contrastRatio(colors.textSecondary, surface)
                assertTrue(
                    "${palette.key}: textSecondary vs superficie = $secondaryRatio (necesita >= 4.5)",
                    secondaryRatio >= 4.5f
                )
            }
        }
    }

    @Test
    fun allFourAccentTextTokensAndOnAccentsReachAa() {
        AuraPalettes.forEach { palette ->
            val colors = buildMonochromaticTheme(palette)
            val surfaces = listOf(colors.background, colors.surface, colors.surfaceElevated)
            listOf(
                "a1Text" to colors.a1Text,
                "a2Text" to colors.a2Text,
                "a3Text" to colors.a3Text,
                "a4Text" to colors.a4Text
            ).forEach { (name, token) ->
                surfaces.forEach { surface ->
                    val ratio = contrastRatio(token, surface)
                    assertTrue(
                        "${palette.key}: $name vs superficie = $ratio (necesita >= 4.5)",
                        ratio >= 4.5f
                    )
                }
            }
            listOf(
                "a1" to (colors.onA1 to colors.a1),
                "a2" to (colors.onA2 to colors.a2),
                "a3" to (colors.onA3 to colors.a3),
                "a4" to (colors.onA4 to colors.a4)
            ).forEach { (name, pair) ->
                val ratio = contrastRatio(pair.first, pair.second)
                assertTrue(
                    "${palette.key}: on_$name vs $name = $ratio (necesita >= 4.5)",
                    ratio >= 4.5f
                )
            }
        }
    }

    @Test
    fun readableOnChoosesTheBestColor() {
        assertTrue(contrastRatio(readableOn(Color(0xFF3DA5FF)), Color(0xFF3DA5FF)) >= 4.5f)
        assertTrue(contrastRatio(readableOn(Color(0xFFFFCC33)), Color(0xFFFFCC33)) >= 4.5f)
    }
}
