package com.auraline.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BandResetOperationsTest {

    @Test
    fun resettingOneBandPreservesOtherBandsAndControls() {
        val bands = generateEqualizerBands(25).mapIndexed { index, band ->
            band.copy(gainDb = index.toFloat() - 8f, enabled = index % 2 == 0)
        }
        val filters = EqFilters(hpfEnabled = false, lowShelfEnabled = true, lowShelfGainDb = 4f)
        val tone = ToneControls(bassDb = 3f, trebleDb = -2f)
        val state = EqualizerState(
            bands = bands,
            preampDb = 5f,
            filters = filters,
            tone = tone,
            presetName = "Custom"
        )

        val result = state.resetBandValue(10)

        assertEquals(0f, result.bands[10].gainDb, 0f)
        assertTrue(result.bands[10].enabled)
        bands.indices.filter { it != 10 }.forEach { index ->
            assertEquals(bands[index], result.bands[index])
        }
        assertEquals(5f, result.preampDb, 0f)
        assertEquals(filters, result.filters)
        assertEquals(tone, result.tone)
        assertEquals("Personalizado", result.presetName)
    }

    @Test
    fun resetAllBandsOnlyChangesBandValues() {
        val bands = generateEqualizerBands(25).mapIndexed { index, band ->
            band.copy(gainDb = if (index % 2 == 0) 7f else -5f, enabled = index % 3 != 0)
        }
        val filters = EqFilters(hpfEnabled = false, highShelfEnabled = true, highShelfGainDb = -3f)
        val tone = ToneControls(subDb = 2f, bassDb = 4f, midDb = -1f, trebleDb = 3f)
        val state = EqualizerState(
            bands = bands,
            preampDb = -6f,
            filters = filters,
            tone = tone,
            presetName = "Custom"
        )

        val result = state.resetAllBandValues()

        assertTrue(result.bands.all { it.gainDb == 0f && it.enabled })
        assertEquals(-6f, result.preampDb, 0f)
        assertEquals(filters, result.filters)
        assertEquals(tone, result.tone)
        assertEquals("Personalizado", result.presetName)
    }
}