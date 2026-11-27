package com.auraline.core.ui.dsp

import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.generateEqualizerBands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompositeResponseCalculatorTest {

    @Test
    fun preampAndQuickToneControlsDoNotChangeTheDisplayedCurve() {
        val bands = generateEqualizerBands(25)
        val neutral = EqualizerState(bands = bands)
        val adjusted = neutral.copy(
            preampDb = 9f,
            tone = neutral.tone.copy(
                subDb = 5f,
                bassDb = 7f,
                midDb = -4f,
                trebleDb = 6f,
                bands = neutral.tone.bands.map { band ->
                    when (band.id) {
                        "sub" -> band.copy(gainDb = 5f)
                        "bass" -> band.copy(gainDb = 7f)
                        "mid" -> band.copy(gainDb = -4f)
                        "treble" -> band.copy(gainDb = 6f)
                        else -> band
                    }
                }
            )
        )

        listOf(30f, 100f, 1_000f, 8_000f, 16_000f).forEach { frequencyHz ->
            assertEquals(
                CompositeResponseCalculator.calculateResponseDb(neutral, frequencyHz),
                CompositeResponseCalculator.calculateResponseDb(adjusted, frequencyHz),
                0.001f
            )
        }
    }

    @Test
    fun displayedCurveStillFollowsGraphicEqualizerBands() {
        val bands = generateEqualizerBands(25)
        val target = bands[bands.size / 2]
        val state = EqualizerState(bands = bands)
        val adjusted = state.copy(
            bands = bands.map { band ->
                if (band.id == target.id) band.copy(gainDb = 6f) else band
            }
        )

        val neutralResponse = CompositeResponseCalculator.calculateResponseDb(state, target.frequencyHz)
        val adjustedResponse = CompositeResponseCalculator.calculateResponseDb(adjusted, target.frequencyHz)

        assertTrue(adjustedResponse > neutralResponse + 5.9f)
    }
}