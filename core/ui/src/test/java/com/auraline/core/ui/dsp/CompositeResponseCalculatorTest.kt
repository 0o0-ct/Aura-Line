package com.auraline.core.ui.dsp

import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.FrequencyResponse
import com.auraline.core.domain.generateEqualizerBands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CompositeResponseCalculatorTest {

    @Test
    fun displayedCurveMatchesSharedSnapshotIncludingPreampAndQuickTone() {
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

        val sharedSnapshot = FrequencyResponse.snapshot(adjusted, bands, 48_000, false)
        var changedCurve = false
        listOf(30f, 100f, 1_000f, 8_000f, 16_000f).forEach { frequencyHz ->
            val displayed = CompositeResponseCalculator.calculateResponseDb(adjusted, frequencyHz)
            assertEquals(
                sharedSnapshot.gainAt(frequencyHz),
                displayed,
                0.001f
            )
            changedCurve = changedCurve || abs(
                displayed - CompositeResponseCalculator.calculateResponseDb(neutral, frequencyHz)
            ) > 1f
        }
        assertTrue("El tono y el preamp deben ser visibles en la curva", changedCurve)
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