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
    fun preampShiftsTheWholeCurveAndHeadroomIsOnlyInformative() {
        val boosted = bands.mapIndexed { index, band ->
            if (index == 10) band.copy(gainDb = 12f) else band
        }
        val state = EqualizerState(bands = boosted, preampDb = 6f, autoPreamp = true)

        val snapshot = FrequencyResponse.snapshot(state, boosted, 48_000, false)
        // El headroom se sigue calculando como referencia, pero ya no se resta:
        // el nivel global lo decide únicamente el Preamp manual.
        assertEquals(6f, AutoPreamp.calculateHeadroomDb(state), 0.01f)
        assertEquals(6f, snapshot.flatDb, 0.01f)
        assertEquals(
            snapshot.flatDb + snapshot.gainsDb[10],
            snapshot.gainAt(bands[10].frequencyHz),
            0.01f
        )
    }

    @Test
    fun androidResponseUsesTheSameCenteredBiquadCurveAsTheAudioTarget() {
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
        val nextFrequency = Math.nextUp(boosted[10].frequencyHz)

        assertEquals(12f, snapshot.gainAt(boosted[10].frequencyHz), 0.001f)
        assertEquals(
            FrequencyResponse.peakingMagnitudeDb(nextFrequency, boosted[10].frequencyHz, 12f, boosted[10].q, 48_000f),
            snapshot.gainAt(nextFrequency),
            0.001f
        )
    }

    @Test
    fun androidResponseMatchesTheCenteredParametricCurveBetweenFaders() {
        val target = bands[10]
        val boosted = bands.mapIndexed { index, band ->
            if (index == 10) band.copy(gainDb = 6f) else band.copy(gainDb = 0f)
        }
        val neutralFilters = EqFilters(
            hpfEnabled = false,
            lpfEnabled = false,
            lowShelfEnabled = false,
            highShelfEnabled = false
        )
        val state = EqualizerState(
            bands = boosted,
            filters = neutralFilters,
            tone = ToneControls(bands = emptyList()),
            autoPreamp = false
        )
        val snapshot = FrequencyResponse.snapshot(state, boosted, 48_000, false)
        val probeHz = 300f
        val expected = FrequencyResponse.peakingMagnitudeDb(
            frequencyHz = probeHz,
            centerHz = target.frequencyHz,
            gainDb = 6f,
            q = target.q,
            sampleRateHz = 48_000f
        )

        assertEquals(expected, snapshot.gainAt(probeHz), 0.05f)
    }

    @Test
    fun androidHighDensityGridSamplesTheSharedCurveAtGeometricBandCenters() {
        val centersHz = listOf(200f, 1_125f, 6_325f)

        centersHz.forEach { centerHz ->
            val targetIndex = bands.indices.minByOrNull {
                kotlin.math.abs(bands[it].frequencyHz - centerHz)
            } ?: error("No hay banda para $centerHz Hz")
            val boosted = bands.mapIndexed { index, band ->
                if (index == targetIndex) band.copy(gainDb = 6f) else band.copy(gainDb = 0f)
            }
            val state = EqualizerState(
                bands = boosted,
                autoPreamp = false,
                filters = EqFilters(hpfEnabled = false, lpfEnabled = false),
                tone = ToneControls(bands = emptyList())
            )
            val grid = FrequencyResponse.androidPreEqGrid(state, 64, 48_000f)
            val sampledBand = grid.minByOrNull { kotlin.math.abs(it.centerFrequencyHz - centerHz) }
                ?: error("La rejilla Android está vacía")
            val expected = FrequencyResponse.curveGainDb(
                state,
                sampledBand.centerFrequencyHz,
                48_000f
            )

            assertEquals(expected, sampledBand.gainDb, 0.001f)
            assertEquals(20_000f, grid.last().cutoffFrequencyHz, 0.01f)
        }
    }

    @Test
    fun androidGridPreservesThe63HzFaderBoostInItsWideLowBand() {
        val targetIndex = bands.indexOfFirst { it.frequencyHz == 63f }
        val boosted = bands.mapIndexed { index, band ->
            band.copy(gainDb = if (index == targetIndex) 6f else 0f)
        }
        val state = EqualizerState(
            bands = boosted,
            filters = EqFilters(
                hpfEnabled = false,
                lpfEnabled = false,
                lowShelfEnabled = false,
                highShelfEnabled = false
            ),
            tone = ToneControls(bands = emptyList()),
            autoPreamp = false
        )

        val band = FrequencyResponse.androidPreEqGrid(state, 64, 48_000f)
            .first { it.cutoffFrequencyHz >= 63f }

        assertTrue("63 Hz should retain at least +4 dB", band.gainDb >= 4f)
    }

    @Test
    fun androidGridDoesNotReplaceCenterSamplesAbove150Hz() {
        val targetIndex = bands.indexOfFirst { it.frequencyHz == 200f }
        val boosted = bands.mapIndexed { index, band ->
            band.copy(gainDb = if (index == targetIndex) 6f else 0f)
        }
        val state = EqualizerState(
            bands = boosted,
            filters = EqFilters(hpfEnabled = false, lpfEnabled = false),
            tone = ToneControls(bands = emptyList()),
            autoPreamp = false
        )
        listOf(64, 48, 32, 25, 24, 20).forEach { bandCount ->
            val grid = FrequencyResponse.androidPreEqGrid(state, bandCount, 48_000f)

            grid.forEachIndexed { index, band ->
                val lowerHz = if (index == 0) 20f else grid[index - 1].cutoffFrequencyHz
                if (lowerHz >= 150f) {
                    assertEquals(
                        FrequencyResponse.curveGainDb(state, band.centerFrequencyHz, 48_000f),
                        band.gainDb,
                        0.001f
                    )
                }
            }
        }
    }

    @Test
    fun nativeTonePeakIsCountedAndProfileHeadroomDoesNotAttenuateOutput() {
        val state = EqualizerState(
            bands = bands,
            tone = ToneControls(bassDb = 12f),
            filters = EqFilters(
                hpfEnabled = false,
                lpfEnabled = false,
                lowShelfEnabled = false,
                highShelfEnabled = false
            ),
            autoPreamp = true,
            outputExtraHeadroomDb = 2f
        )
        val nativeGains = FloatArray(state.numBands)

        val peak = FrequencyResponse.nativePeakResponseBoostDb(
            state,
            nativeGains,
            FrequencyResponse.activeBands(state, state.bands),
            48_000f
        )
        val flatGain = FrequencyResponse.flatGainDb(
            state,
            nativeGains,
            isBluetooth = false,
            responseModel = FrequencyResponse.ResponseModel.NATIVE_BIQUAD,
            sampleRateHz = 48_000f
        )

        assertEquals(12f, peak, 0.1f)
        // Sin Preamp manual no hay atenuación global, aunque el perfil sume margen
        // de headroom informativo: el limitador es quien protege la salida.
        assertEquals(0f, flatGain, 0.2f)
    }

    @Test
    fun displayedBandCutoffsAreGeometricMidpointsAndEndAtTwentyKilohertz() {
        val cutoffs = FrequencyResponse.bandCutoffsForCenters(bands.map { it.frequencyHz })

        assertEquals(kotlin.math.sqrt(47f * 63f), cutoffs[3], 0.01f)
        assertEquals(kotlin.math.sqrt(63f * 84f), cutoffs[4], 0.01f)
        assertEquals(20_000f, cutoffs.last(), 0.01f)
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
    fun positiveAndNegativeBandsKeepOnlyTheManualPreampAsGlobalGain() {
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

        // El realce de +8 dB no se compensa bajando todo el espectro: la ganancia
        // global es solo el Preamp manual (-6 dB).
        assertEquals(-6f, snapshot.flatDb, 0.01f)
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

        // A 20 Hz, el HPF Butterworth de 2.º orden a 20 Hz atenúa aproximadamente 3.01 dB.
        assertEquals(-3.01f, FrequencyResponse.auxiliaryFilterGainDb(state.filters, 20f), 0.05f)
        assertTrue(snapshot.gainAt(20f) < -1f)
    }

    @Test
    fun auxiliaryPassFiltersUseTheirDeclaredCutoffAndButterworthSlope() {
        val filters = EqFilters(hpfEnabled = true, hpfCutoffHz = 100f, lpfEnabled = false)

        assertEquals(-3.01f, FrequencyResponse.auxiliaryFilterGainDb(filters, 100f), 0.05f)
        assertTrue(FrequencyResponse.auxiliaryFilterGainDb(filters, 50f) < -11f)
        assertEquals(
            -3.01f,
            FrequencyResponse.auxiliaryFilterGainDb(
                filters.copy(hpfEnabled = false, lpfEnabled = true, lpfCutoffHz = 8_000f),
                8_000f
            ),
            0.05f
        )
    }

    @Test
    fun parametricShelfIsHalfItsGainAtTheRbjCornerFrequency() {
        val filters = EqFilters(
            hpfEnabled = false,
            lpfEnabled = false,
            lowShelfEnabled = true,
            lowShelfHz = 200f,
            lowShelfGainDb = 8f,
            highShelfEnabled = false
        )

        assertEquals(4f, FrequencyResponse.auxiliaryFilterGainDb(filters, 200f), 0.05f)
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

        assertTrue(snapshot.gainAt(100f) < -4f)
        assertTrue(kotlin.math.abs(snapshot.gainAt(2_000f)) < 1f)
    }

    @Test
    fun quickToneSlidersDriveTheCurveEvenWithDefaultParametricBands() {
        val neutral = EqualizerState(
            bands = bands,
            filters = EqFilters(hpfEnabled = false),
            tone = ToneControls(subDb = 0f, bassDb = 0f, midDb = 0f, trebleDb = 0f)
        )

        fun gainAt(tone: ToneControls, frequencyHz: Float): Float =
            FrequencyResponse.snapshot(neutral.copy(tone = tone), bands, 48_000, false)
                .gainAt(frequencyHz)

        val tone = neutral.tone
        assertTrue(gainAt(tone.copy(subDb = 12f), 30f) > 4f)
        assertTrue(gainAt(tone.copy(bassDb = 12f), 100f) > 4f)
        assertTrue(gainAt(tone.copy(midDb = 12f), 1_000f) > 4f)
        assertTrue(gainAt(tone.copy(trebleDb = 12f), 12_000f) > 4f)
    }

    @Test
    fun quickToneSlidersIgnoreTheParametricBandEnableSwitch() {
        val neutral = EqualizerState(
            bands = bands,
            filters = EqFilters(hpfEnabled = false),
            tone = ToneControls(subDb = 0f, bassDb = 0f, midDb = 0f, trebleDb = 0f)
        )
        val disabledBands = neutral.tone.bands.map {
            if (it.id == "bass") it.copy(enabled = false, gainDb = 0f) else it
        }
        val tone = neutral.tone.copy(bands = disabledBands, bassDb = 12f)

        val gain = FrequencyResponse.snapshot(neutral.copy(tone = tone), bands, 48_000, false)
            .gainAt(100f)
        assertTrue(gain > 4f)
    }

    @Test
    fun deepGraphicBandsAreAudibleWithAdaptiveQ() {
        val boosted = bands.mapIndexed { index, band ->
            if (index == 0 || index == 1) band.copy(gainDb = 12f) else band
        }
        val state = EqualizerState(
            bands = boosted,
            filters = EqFilters(hpfEnabled = false),
            tone = ToneControls(bands = emptyList())
        )
        val snapshot = FrequencyResponse.snapshot(state, boosted, 48_000, false)

        assertTrue(snapshot.gainAt(40f) > 3f)
        assertTrue(snapshot.gainAt(60f) > 3f)
    }

    @Test
    fun androidPreEqGridKeepsLowBandsWiderThanOneFftBin() {
        val grid = FrequencyResponse.androidPreEqGrid(EqualizerState(), 25, 48_000f)
        var previousCutoff = FrequencyResponse.MIN_HZ
        for (index in 0 until 5) {
            assertTrue(grid[index].cutoffFrequencyHz - previousCutoff >= 47f)
            previousCutoff = grid[index].cutoffFrequencyHz
        }
        assertTrue(grid.last().cutoffFrequencyHz >= 19_000f)
    }

    @Test
    fun subBoostIsDeeperThanBassBoost() {
        val base = EqualizerState(
            bands = bands,
            filters = EqFilters(hpfEnabled = false),
            tone = ToneControls(subDb = 0f, bassDb = 0f, midDb = 0f, trebleDb = 0f)
        )
        fun snapshot(tone: ToneControls) =
            FrequencyResponse.snapshot(base.copy(tone = tone), bands, 48_000, false)

        val sub = snapshot(base.tone.copy(subDb = 12f))
        val bass = snapshot(base.tone.copy(bassDb = 12f))

        assertTrue(sub.gainAt(30f) > bass.gainAt(30f) + 2f)
        assertTrue(bass.gainAt(100f) > sub.gainAt(100f) + 2f)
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
        assertTrue(snapshot.gainAt(100f) < -4f)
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

    @Test
    fun unknownOutputDoesNotForceHighPassOverDisabledUserSetting() {
        val state = EqualizerState(
            bands = bands,
            filters = EqFilters(hpfEnabled = false),
            tone = ToneControls(bands = emptyList())
        )

        assertEquals(0f, FrequencyResponse.curveGainDb(state, 20f, 48_000f), 0.01f)
    }

    @Test
    fun userSubCutoffIsUsedByCurveAndPreEq() {
        val state = EqualizerState(
            bands = bands,
            filters = EqFilters(hpfEnabled = false),
            tone = ToneControls(subDb = 6f, subCutoffHz = 80f)
        )
        val expected = FrequencyResponse.parametricToneGainDb(state.tone, 80f)

        assertEquals(expected, FrequencyResponse.curveGainDb(state, 80f, 48_000f), 0.05f)
        assertEquals(expected, FrequencyResponse.preEqBandGainDb(state, 0f, 80f, eqActive = true), 0.05f)
    }

    @Test
    fun auxiliaryShelvesRemainActiveWhenGraphicEqModuleIsDisabled() {
        val state = EqualizerState(
            bands = bands,
            filters = EqFilters(
                hpfEnabled = false,
                lpfEnabled = false,
                lowShelfEnabled = true,
                lowShelfGainDb = 6f,
                highShelfEnabled = true,
                highShelfGainDb = -4f
            ),
            modules = ModuleState(equalizer = false),
            tone = ToneControls(bands = emptyList(), subDb = 0f, bassDb = 0f, midDb = 0f, trebleDb = 0f)
        )
        val snapshot = FrequencyResponse.snapshot(state, bands, 48_000, false)

        assertTrue(snapshot.gainAt(40f) > 4f)
        assertTrue(snapshot.gainAt(16_000f) < -2f)
    }

    @Test
    fun safetyLimiterIsDeterministicWithAutoProtection() {
        val flat = EqualizerState(bands = bands, preampDb = 0f, autoPreamp = false)

        // Sin Auto-Protección el limitador de seguridad no se arma, aunque haya realce.
        assertTrue(!FrequencyResponse.safetyLimiterRequired(flat, peakBoostDb = 0f))
        assertTrue(!FrequencyResponse.safetyLimiterRequired(flat.copy(preampDb = 6f), 0f))
        assertTrue(!FrequencyResponse.safetyLimiterRequired(flat, peakBoostDb = 6f))
        // Con Auto-Protección se arma siempre: también con curva plana y Preamp a 0.
        assertTrue(FrequencyResponse.safetyLimiterRequired(flat.copy(autoPreamp = true), 0f))
        assertTrue(
            FrequencyResponse.safetyLimiterRequired(
                flat.copy(autoPreamp = true, preampDb = 6f),
                peakBoostDb = 0f
            )
        )
        assertTrue(
            FrequencyResponse.safetyLimiterRequired(
                flat.copy(autoPreamp = true),
                peakBoostDb = 6f
            )
        )
        // El bypass A/B desarma la cadena completa, incluido el limitador.
        assertTrue(
            !FrequencyResponse.safetyLimiterRequired(
                flat.copy(bypass = true, autoPreamp = true, preampDb = 6f),
                peakBoostDb = 6f
            )
        )
    }

    @Test
    fun quickToneFadersTargetSeparateFrequencyRegionsWithoutCouplingBassToSubBass() {
        val subOnly = ToneControls(bands = emptyList(), subDb = 6f)
        val bassOnly = ToneControls(bands = emptyList(), bassDb = 6f)
        val midOnly = ToneControls(bands = emptyList(), midDb = 6f)
        val trebleOnly = ToneControls(bands = emptyList(), trebleDb = 6f)
        val midCenterHz = kotlin.math.sqrt(100f * 8_000f)

        val subAtCenter = FrequencyResponse.parametricToneGainDb(subOnly, 30f)
        val subAtBass = FrequencyResponse.parametricToneGainDb(subOnly, 100f)
        val bassAtCenter = FrequencyResponse.parametricToneGainDb(bassOnly, 100f)
        val bassAtSub = FrequencyResponse.parametricToneGainDb(bassOnly, 30f)
        val midAtCenter = FrequencyResponse.parametricToneGainDb(midOnly, midCenterHz)
        val midAtBass = FrequencyResponse.parametricToneGainDb(midOnly, 100f)
        val trebleAtCenter = FrequencyResponse.parametricToneGainDb(trebleOnly, 16_000f)
        val trebleAtMid = FrequencyResponse.parametricToneGainDb(trebleOnly, 1_000f)

        assertTrue("Sub-bajo should target the sub region", subAtCenter > subAtBass + 2f)
        assertTrue("Graves should not boost the sub region like a second shelf", bassAtCenter > bassAtSub + 3f)
        assertTrue("Medios should target their center region", midAtCenter > midAtBass + 3f)
        assertTrue("Agudos should target the high-frequency region", trebleAtCenter > trebleAtMid + 3f)
    }
}
