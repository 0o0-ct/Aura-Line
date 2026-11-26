package com.auraline.core.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La curva que se dibuja debe ser la misma cadena que se escucha.
 * Estos tests blindan los términos que antes faltaban: preamp/headroom,
 * HPF por defecto, shelves, tono y sample rate real.
 */
class FrequencyResponseTest {

    private val bands = generateEqualizerBands(25)

    @Test
    fun bypassIsFlatEvenWithGainsAndPreamp() {
        val boosted = bands.mapIndexed { index, band ->
            if (index == 10) band.copy(gainDb = 12f) else band
        }
        val state = EqualizerState(
            bands = boosted,
            preampDb = 12f,
            bypass = true,
            filters = EqFilters(lowShelfGainDb = 10f, highShelfGainDb = 8f),
            tone = ToneControls(bassDb = 9f, trebleDb = 7f, subDb = 6f)
        )

        val snapshot = FrequencyResponse.snapshot(state, boosted, 48_000, false)
        assertEquals(0f, snapshot.flatDb, 0.0001f)
        assertTrue(snapshot.gainsDb.all { it == 0f })
        assertEquals(0f, snapshot.gainAt(1_000f), 0.0001f)
        assertEquals(0f, snapshot.gainAt(50f), 0.0001f)
    }

    @Test
    fun preampAndAutoHeadroomShiftTheWholeCurve() {
        val boosted = bands.mapIndexed { index, band ->
            if (index == 10) band.copy(gainDb = 12f) else band
        }
        val state = EqualizerState(bands = boosted, preampDb = 6f, autoPreamp = true)

        val snapshot = FrequencyResponse.snapshot(state, boosted, 48_000, false)
        // pico +12 dB -> headroom = 12 - 3 + 0.5 = 9.5 dB; preamp 6 - 9.5 = -3.5 dB.
        assertEquals(-3.5f, snapshot.flatDb, 0.01f)
        val peakingAtCenter = FrequencyResponse.peakingMagnitudeDb(
            frequencyHz = bands[10].frequencyHz,
            centerHz = bands[10].frequencyHz,
            gainDb = 12f,
            q = bands[10].q,
            sampleRateHz = 48_000f
        )
        assertEquals(
            snapshot.flatDb + peakingAtCenter,
            snapshot.gainAt(bands[10].frequencyHz),
            0.05f
        )
    }

    @Test
    fun defaultHighPassIsVisibleAtSubBass() {
        val state = EqualizerState(bands = bands)
        val snapshot = FrequencyResponse.snapshot(state, bands, 48_000, false)

        // HPF por defecto (25 Hz): -12 * (1 - 20/25) = -2.4 dB a 20 Hz.
        assertEquals(-2.4f, FrequencyResponse.auxiliaryFilterGainDb(state.filters, 20f), 0.01f)
        assertTrue(snapshot.gainAt(20f) < -1f)
    }

    @Test
    fun shelvesAreFoldedIntoTheResponse() {
        val state = EqualizerState(
            bands = bands,
            autoPreamp = false,
            filters = EqFilters(hpfEnabled = false, lowShelfGainDb = 6f, highShelfGainDb = -4f)
        )
        val snapshot = FrequencyResponse.snapshot(state, bands, 48_000, false)

        assertTrue(snapshot.gainAt(20f) > 5f)
        assertTrue(snapshot.gainAt(20_000f) < -3f)
        assertTrue(kotlin.math.abs(snapshot.gainAt(1_000f)) < 1f)
    }

    @Test
    fun toneControlsAreFoldedIntoTheResponse() {
        val state = EqualizerState(
            bands = bands,
            filters = EqFilters(hpfEnabled = false),
            tone = ToneControls(
                bands = emptyList(),
                subDb = 0f,
                bassDb = -6f,
                trebleDb = 0f,
                midDb = 0f
            )
        )
        val snapshot = FrequencyResponse.snapshot(state, bands, 48_000, false)

        assertTrue(snapshot.gainAt(50f) < -4f)
        assertTrue(kotlin.math.abs(snapshot.gainAt(2_000f)) < 1f)
    }

    @Test
    fun sampleRateChangesTheDisplayedCurve() {
        val f = 19_000f
        val center = 20_000f
        val at48k = FrequencyResponse.peakingMagnitudeDb(f, center, 12f, 3.46f, 48_000f)
        val at32k = FrequencyResponse.peakingMagnitudeDb(f, center, 12f, 3.46f, 32_000f)

        assertTrue("fs=48k -> $at48k dB, fs=32k -> $at32k dB", kotlin.math.abs(at48k - at32k) > 1f)
    }

    @Test
    fun logarithmicalAxisIsReversible() {
        listOf(20f, 100f, 1_000f, 10_000f, 20_000f).forEach { hz ->
            assertEquals(hz, FrequencyResponse.frequencyAt(FrequencyResponse.fractionFor(hz)), 0.01f)
        }
    }
}
