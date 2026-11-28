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
        // The global compensation is capped at 6 dB so the limiter can handle remaining peaks.
        assertEquals(6f, AutoPreamp.calculateHeadroomDb(state), 0.01f)
        assertEquals(0f, snapshot.flatDb, 0.01f)
        assertEquals(
            snapshot.flatDb + snapshot.gainsDb[10],
            snapshot.gainAt(bands[10].frequencyHz),
            0.01f
        )
    }

    @Test
    fun androidDynamicsResponseUsesCutoffBandsWithoutBiquadOverlap() {
        val boosted = bands.mapIndexed { index, band ->
            if (index == 10) band.copy(gainDb = 12f) else band.copy(gainDb = 0f)
        }
        val state = EqualizerState(
            bands = boosted,
            autoPreamp = false,
            filters = EqFilters(hpfEnabled = false, lpfEnabled = false, lowShelfEnabled = false, highShelfEnabled = false),
            tone = ToneControls(bands = emptyList(), subDb = 0f, bassDb = 0f, midDb = 0f, trebleDb = 0f)
        )
        val snapshot = FrequencyResponse.snapshot(state, boosted, 48_000, false)

        assertEquals(12f, snapshot.gainAt(boosted[10].frequencyHz), 0.001f)
        assertEquals(0f, snapshot.gainAt(Math.nextUp(boosted[10].frequencyHz)), 0.001f)
    }

    @Test
    fun manualPreampIsAppliedOnceWhenHeadroomIsDisabled() {
        val flatBands = bands.map { it.copy(gainDb = 0f) }
        val neutralTone = ToneControls(
            bands = emptyList(),
            subDb = 0f,
            bassDb = 0f,
            midDb = 0f,
            trebleDb = 0f
        )
        val neutralFilters = EqFilters(
            hpfEnabled = false,
            lpfEnabled = false,
            lowShelfEnabled = false,
            highShelfEnabled = false
        )

        listOf(0f, 6f, -6f).forEach { preampDb ->
            val state = EqualizerState(
                bands = flatBands,
                preampDb = preampDb,
                autoPreamp = false,
                filters = neutralFilters,
                tone = neutralTone
            )
            val snapshot = FrequencyResponse.snapshot(state, flatBands, 48_000, false)

            assertEquals(preampDb, snapshot.flatDb, 0.001f)
            assertEquals(preampDb, snapshot.gainAt(1_000f), 0.01f)
        }
    }

    @Test
    fun disabledBandsDoNotContributeGainOrHeadroom() {
        val disabledBands = bands.mapIndexed { index, band ->
            band.copy(gainDb = if (index == 10) 12f else -8f, enabled = false)
        }
        val state = EqualizerState(
            bands = disabledBands,
            preampDb = 6f,
            autoPreamp = true,
            filters = EqFilters(
                hpfEnabled = false,
                lpfEnabled = false,
                lowShelfEnabled = false,
                highShelfEnabled = false
            ),
            tone = ToneControls(bands = emptyList(), subDb = 0f, bassDb = 0f, midDb = 0f, trebleDb = 0f)
        )
        val snapshot = FrequencyResponse.snapshot(state, disabledBands, 48_000, false)

        assertTrue(snapshot.gainsDb.all { it == 0f })
        assertEquals(6f, snapshot.flatDb, 0.001f)
        assertEquals(6f, snapshot.gainAt(1_000f), 0.01f)
    }

    @Test
    fun positiveAndNegativeBandsUseOnlyThePositivePeakForHeadroom() {
        val mixedBands = bands.mapIndexed { index, band ->
            when (index) {
                5 -> band.copy(gainDb = 8f)
                17 -> band.copy(gainDb = -10f)
                else -> band.copy(gainDb = 0f)
            }
        }
        val state = EqualizerState(
            bands = mixedBands,
            preampDb = -6f,
            autoPreamp = true,
            filters = EqFilters(
                hpfEnabled = false,
                lpfEnabled = false,
                lowShelfEnabled = false,
                highShelfEnabled = false
            ),
            tone = ToneControls(bands = emptyList(), subDb = 0f, bassDb = 0f, midDb = 0f, trebleDb = 0f)
        )
        val snapshot = FrequencyResponse.snapshot(state, mixedBands, 48_000, false)

        // +8 dB peak -> 8 - 6 + 0.5 = 2.5 dB headroom; the -10 dB band does not cancel it.
        assertEquals(-8.5f, snapshot.flatDb, 0.01f)
        assertTrue(snapshot.gainAt(mixedBands[5].frequencyHz) > snapshot.flatDb)
        assertTrue(snapshot.gainAt(mixedBands[17].frequencyHz) < snapshot.flatDb)
    }

    @Test
    fun disablingAutoHeadroomLeavesManualPreampAndPositiveEqBoostUnattenuated() {
        val boosted = bands.mapIndexed { index, band ->
            if (index == 10) band.copy(gainDb = 12f) else band.copy(gainDb = 0f)
        }
        val state = EqualizerState(
            bands = boosted,
            preampDb = 6f,
            autoPreamp = false,
            filters = EqFilters(hpfEnabled = false),
            tone = ToneControls(bands = emptyList(), subDb = 0f, bassDb = 0f, midDb = 0f, trebleDb = 0f)
        )
        val snapshot = FrequencyResponse.snapshot(state, boosted, 48_000, false)

        assertEquals(6f, snapshot.flatDb, 0.001f)
    }

    @Test
    fun autoHeadroomDoesNotGloballyAttenuateASingleBandByMoreThanSixDb() {
        val boosted = bands.mapIndexed { index, band ->
            if (index == 10) band.copy(gainDb = 12f) else band.copy(gainDb = 0f)
        }
        val state = EqualizerState(bands = boosted, autoPreamp = true)

        assertEquals(6f, AutoPreamp.calculateHeadroomDb(state), 0.01f)
        assertEquals(6f, AutoPreamp.calculateHeadroomDb(state, isBluetooth = true), 0.01f)
    }

    @Test
    fun moderateSixDbBoostKeepsItsCenterGainWithoutGlobalAttenuation() {
        val boosted = bands.mapIndexed { index, band ->
            if (index == 10) band.copy(gainDb = 6f) else band.copy(gainDb = 0f)
        }
        val state = EqualizerState(bands = boosted, autoPreamp = true)
        val snapshot = FrequencyResponse.snapshot(state, boosted, 48_000, false)

        assertEquals(0f, snapshot.flatDb, 0.01f)
        assertEquals(6f, snapshot.gainAt(boosted[10].frequencyHz), 0.01f)
    }

    @Test
    fun nativePeakingFilterProducesRequestedCenterGainForBoostAndCut() {
        listOf(6f, -6f).forEach { gainDb ->
            assertEquals(
                gainDb,
                FrequencyResponse.peakingMagnitudeDb(
                    frequencyHz = 1_000f,
                    centerHz = 1_000f,
                    gainDb = gainDb,
                    q = 3.46f,
                    sampleRateHz = 48_000f
                ),
                0.05f
            )
        }
        assertEquals(
            0f,
            FrequencyResponse.peakingMagnitudeDb(1_000f, 1_000f, 0f, sampleRateHz = 48_000f),
            0.001f
        )
    }

    @Test
    fun nativeHeadroomUsesTheCombinedResponseOfOverlappingBands() {
        val overlappingBands = listOf(
            EqBand(id = 0, frequencyHz = 1_000f, gainDb = 6f),
            EqBand(id = 1, frequencyHz = 1_100f, gainDb = 6f)
        )

        val combinedPeak = FrequencyResponse.peakResponseBoostDb(
            gainsDb = floatArrayOf(6f, 6f),
            bands = overlappingBands,
            sampleRateHz = 48_000f,
            responseModel = FrequencyResponse.ResponseModel.NATIVE_BIQUAD
        )

        assertTrue("Los picos solapados deben combinarse en el cálculo de headroom", combinedPeak > 6f)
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
    fun toneRemainsActiveWhenGraphicEqModuleIsDisabled() {
        val state = EqualizerState(
            bands = bands,
            filters = EqFilters(hpfEnabled = false),
            modules = ModuleState(equalizer = false),
            tone = ToneControls(
                bands = emptyList(),
                bassDb = -6f,
                midDb = 0f,
                trebleDb = 0f,
                subDb = 0f
            )
        )
        val snapshot = FrequencyResponse.snapshot(state, bands, 48_000, false)

        assertTrue(snapshot.gainsDb.any { it < -4f })
        assertTrue(snapshot.gainAt(50f) < -4f)
    }

    @Test
    fun sampleRateChangesNativeBiquadResponseNearNyquist() {
        val f = 15_600f
        val boosted = bands.mapIndexed { index, band ->
            if (index == bands.lastIndex) band.copy(gainDb = 12f) else band.copy(gainDb = 0f)
        }
        val state = EqualizerState(bands = boosted, autoPreamp = false)
        val at48k = FrequencyResponse.snapshot(
            state,
            boosted,
            48_000,
            false,
            FrequencyResponse.ResponseModel.NATIVE_BIQUAD
        ).gainAt(f)
        val at32k = FrequencyResponse.snapshot(
            state,
            boosted,
            32_000,
            false,
            FrequencyResponse.ResponseModel.NATIVE_BIQUAD
        ).gainAt(f)

        assertTrue("fs=48k -> $at48k dB, fs=32k -> $at32k dB", kotlin.math.abs(at48k - at32k) > 1f)
    }

    @Test
    fun logarithmicalAxisIsReversible() {
        listOf(20f, 100f, 1_000f, 10_000f, 20_000f).forEach { hz ->
            assertEquals(hz, FrequencyResponse.frequencyAt(FrequencyResponse.fractionFor(hz)), 0.01f)
        }
    }
}
