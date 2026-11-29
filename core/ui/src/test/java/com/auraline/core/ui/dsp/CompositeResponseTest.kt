package com.auraline.core.ui.dsp

import com.auraline.core.domain.EqBand
import com.auraline.core.domain.EqFilters
import com.auraline.core.domain.EqualizerState
import org.junit.Assert.assertEquals
import org.junit.Test

class CompositeResponseTest {

    @Test
    fun flatStateGivesZeroDbAcrossEntireRange() {
        val state = EqualizerState(autoPreamp = false, filters = EqFilters(hpfEnabled = false))
        val testFrequencies = listOf(20f, 50f, 100f, 500f, 1000f, 5000f, 10000f, 20000f)

        for (freq in testFrequencies) {
            val db = CompositeResponseCalculator.calculateResponseDb(state, freq)
            assertEquals("Estado plano debe dar 0 dB a $freq Hz", 0f, db, 0.01f)
        }
    }

    @Test
    fun singleBoostedBandWithoutAutoPreampGivesExpectedPeak() {
        val band1k = EqBand(id = 10, frequencyHz = 1000f, gainDb = 6f, q = 3.46f, enabled = true)
        val state = EqualizerState(bands = listOf(band1k), autoPreamp = false)

        val dbAtPeak = CompositeResponseCalculator.calculateResponseDb(state, 1000f)
        assertEquals("Banda de +6 dB a 1 kHz sin autoPreamp debe tener un pico de +6 dB (±0.1 dB)", 6f, dbAtPeak, 0.1f)
    }

    @Test
    fun singleBoostedBandWithAutoPreampCalculatesHeadroom() {
        val band1k = EqBand(id = 10, frequencyHz = 1000f, gainDb = 6f, q = 3.46f, enabled = true)
        val state = EqualizerState(bands = listOf(band1k), autoPreamp = true)

        val dbAtPeak = CompositeResponseCalculator.calculateResponseDb(state, 1000f)
        // El objetivo de headroom es 6 dB; un refuerzo de +6 dB no atenúa la banda completa.
        assertEquals("Con un refuerzo de +6 dB no se necesita headroom", 6f, dbAtPeak, 0.1f)
    }

    @Test
    fun bypassReturnsZeroDb() {
        val band1k = EqBand(id = 10, frequencyHz = 1000f, gainDb = 6f, q = 3.46f, enabled = true)
        val state = EqualizerState(bands = listOf(band1k), bypass = true)

        val dbAtPeak = CompositeResponseCalculator.calculateResponseDb(state, 1000f)
        assertEquals("En bypass la respuesta debe ser exactamente 0 dB", 0f, dbAtPeak, 0.001f)
    }

    @Test
    fun sampledCurveMatchesDirectResponseCalculation() {
        val band1k = EqBand(id = 10, frequencyHz = 1000f, gainDb = 6f, q = 3.46f, enabled = true)
        val state = EqualizerState(bands = listOf(band1k), autoPreamp = false)
        val points = CompositeResponseCalculator.calculateCurvePoints(state, numPoints = 17)

        assertEquals(17, points.size)
        points.forEach { (frequencyHz, gainDb) ->
            assertEquals(
                CompositeResponseCalculator.calculateResponseDb(state, frequencyHz),
                gainDb,
                0.001f
            )
        }
    }
}
