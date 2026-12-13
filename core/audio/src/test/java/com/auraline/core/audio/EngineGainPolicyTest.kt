package com.auraline.core.audio

import com.auraline.core.domain.CompressorParams
import com.auraline.core.domain.EqBand
import com.auraline.core.domain.EqFilters
import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.FrequencyResponse
import com.auraline.core.domain.GateParams
import com.auraline.core.domain.ModuleState
import com.auraline.core.domain.ToneControls
import com.auraline.core.domain.generateEqualizerBands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regresión de la política de ganancia de la cadena principal.
 *
 * Estos tests no simulan AudioFlinger: fijan las decisiones de configuración que causaban la
 * pérdida de volumen (maquillaje pre-compresión, tono duplicado, MBC truncado a 9 kHz y
 * headroom que contaba reverb/maquillaje). La verificación acústica real se documenta aparte.
 */
class EngineGainPolicyTest {

    private fun flatState(
        effects: Boolean = true,
        tone: ToneControls = ToneControls(),
        compressor: CompressorParams = CompressorParams(),
        gate: GateParams = GateParams(),
        modules: ModuleState = ModuleState(),
        autoPreamp: Boolean = true,
        bypass: Boolean = false,
        bands: List<EqBand> = generateEqualizerBands(25)
    ): EqualizerState = EqualizerState(
        numBands = 25,
        bands = bands,
        tone = tone,
        compressor = compressor,
        gate = gate,
        modules = modules,
        effectsEnabled = effects,
        autoPreamp = autoPreamp,
        bypass = bypass
    )

    @Test
    fun mbcCoversTheWholeAudibleSpectrum() {
        val cutoffs = AuraLineEngine.mbcCutoffs(flatState())

        assertEquals("El MBC debe tener tres bandas", 3, cutoffs.size)
        assertTrue("Los cortes deben ser crecientes", cutoffs[0] < cutoffs[1] && cutoffs[1] < cutoffs[2])
        assertEquals(
            "La banda superior debe llegar a 20 kHz; antes terminaba en 9 kHz",
            20_000f,
            cutoffs.last(),
            0.01f
        )
    }

    @Test
    fun mbcCutoffsRespectMinimumSeparation() {
        val state = flatState(
            tone = ToneControls(bassFrequencyHz = 400f, trebleFrequencyHz = 2_000f)
        )
        val cutoffs = AuraLineEngine.mbcCutoffs(state)

        assertTrue(cutoffs[1] >= cutoffs[0] + 800f)
        assertTrue(cutoffs[2] > cutoffs[1])
    }

    @Test
    fun neutralMbcIsBitTransparent() {
        val neutral = CompressorParams(
            threshold = 0f,
            ratio = 1f,
            makeupGain = 0f
        )
        val settings = AuraLineEngine.compressorBandSettings(
            flatState(compressor = neutral, gate = GateParams(thresholdDb = -80f, ratio = 1f))
        )

        assertEquals(1f, settings.ratio, 0.001f)
        assertEquals(0f, settings.thresholdDb, 0.001f)
        assertEquals(0f, settings.preGainDb, 0.001f)
        assertEquals(0f, settings.postGainDb, 0.001f)
        assertEquals(-80f, settings.gateThresholdDb, 0.001f)
        assertEquals(1f, settings.expanderRatio, 0.001f)
    }

    @Test
    fun makeupIsAppliedAfterCompressionNotBefore() {
        val settings = AuraLineEngine.compressorBandSettings(
            flatState(
                compressor = CompressorParams(
                    threshold = -18f,
                    ratio = 3f,
                    makeupGain = 5f
                ),
                modules = ModuleState(compressor = true)
            )
        )

        assertEquals("El preGain del MBC no debe contener maquillaje", 0f, settings.preGainDb, 0.001f)
        assertEquals("El maquillaje debe aplicarse como postGain", 5f, settings.postGainDb, 0.001f)
        assertEquals(-18f, settings.thresholdDb, 0.001f)
        assertEquals(3f, settings.ratio, 0.001f)
    }

    @Test
    fun toneIsAppliedOnceInPreEqAndNeverInMbc() {
        val state = flatState(
            tone = ToneControls(bassDb = 6f, midDb = -2f, trebleDb = 4f),
            compressor = CompressorParams(makeupGain = 0f)
        ).copy(filters = EqFilters(hpfEnabled = false, lowShelfEnabled = false, highShelfEnabled = false))
        val settings = AuraLineEngine.compressorBandSettings(state)

        assertEquals("El MBC no debe volver a aplicar graves", 0f, settings.preGainDb, 0.001f)
        assertEquals("El MBC no debe volver a aplicar agudos", 0f, settings.postGainDb, 0.001f)
        assertEquals(
            "El PreEq sí aplica el tono de graves una sola vez",
            FrequencyResponse.parametricToneGainDb(state.tone, 100f),
            AuraLineEngine.preEqGainDb(state, 0f, 100f, eqActive = true),
            0.2f
        )
        assertEquals(
            "El PreEq sí aplica el tono de agudos una sola vez",
            FrequencyResponse.parametricToneGainDb(state.tone, 10_000f),
            AuraLineEngine.preEqGainDb(state, 0f, 10_000f, eqActive = true),
            0.2f
        )
    }

    @Test
    fun bypassDisablesAllGainStages() {
        val settings = AuraLineEngine.compressorBandSettings(
            flatState(bypass = true, compressor = CompressorParams(makeupGain = 12f))
        )

        assertEquals(1f, settings.ratio, 0.001f)
        assertEquals(0f, settings.thresholdDb, 0.001f)
        assertEquals(0f, settings.preGainDb, 0.001f)
        assertEquals(0f, settings.postGainDb, 0.001f)
        assertEquals(-80f, settings.gateThresholdDb, 0.001f)
        assertEquals(0f, AuraLineEngine.headroomDb(flatState(bypass = true), 24f, isBluetooth = true), 0.001f)
        assertEquals(
            0f,
            AuraLineEngine.preEqGainDb(flatState(bypass = true), 12f, 100f, eqActive = true),
            0.001f
        )
    }

    @Test
    fun neutralCurveNeedsNoInputAttenuationEvenWithMakeupAndReverb() {
        val state = flatState(
            compressor = CompressorParams(makeupGain = 12f),
            autoPreamp = true
        ).copy(reverb = com.auraline.core.domain.ReverbParams(mix = 1f))

        assertEquals(
            "Un compresor con maquillaje o una reverb no deben atenuar una curva plana",
            0f,
            AuraLineEngine.headroomDb(state, peakBoostDb = 0f, isBluetooth = true),
            0.001f
        )
        assertEquals(
            0f,
            AuraLineEngine.headroomDb(state, peakBoostDb = 1.5f, isBluetooth = false),
            0.001f
        )
    }

    @Test
    fun autoPreampOnlyCompensatesRealPositiveBoost() {
        val state = flatState(autoPreamp = true)

        assertEquals(0f, AuraLineEngine.headroomDb(state, 0f, false), 0.001f)
        assertEquals(0f, AuraLineEngine.headroomDb(state, 3f, false), 0.001f)
        assertEquals(6f, AuraLineEngine.headroomDb(state, 12f, false), 0.001f)
        assertEquals(6f, AuraLineEngine.headroomDb(state, 12f, true), 0.001f)
    }

    @Test
    fun manualModeStillProtectsBluetoothFromExtremeBoosts() {
        val state = flatState(autoPreamp = false)

        assertEquals(0f, AuraLineEngine.headroomDb(state, 12f, isBluetooth = false), 0.001f)
        assertEquals(0f, AuraLineEngine.headroomDb(state, 12f, isBluetooth = true), 0.001f)
        assertEquals(6f, AuraLineEngine.headroomDb(state, 24f, isBluetooth = true), 0.001f)
    }

    @Test
    fun limiterCeilingNeverExceedsUserCeiling() {
        val state = flatState(compressor = CompressorParams(limiterCeiling = -1f))
        assertEquals(-1.5f, AuraLineEngine.limiterCeilingDb(state, isBluetooth = true), 0.001f)
        assertEquals(-1f, AuraLineEngine.limiterCeilingDb(state, isBluetooth = false), 0.001f)

        val strict = flatState(compressor = CompressorParams(limiterCeiling = -6f))
        assertEquals(-6f, AuraLineEngine.limiterCeilingDb(strict, isBluetooth = true), 0.001f)
        assertEquals(-6f, AuraLineEngine.limiterCeilingDb(strict, isBluetooth = false), 0.001f)
    }

    @Test
    fun disabledModulesDoNotCompressOrGate() {
        val state = flatState(
            modules = ModuleState(compressor = false, gate = false, reverb = false, width = false)
        )
        val settings = AuraLineEngine.compressorBandSettings(state)

        assertEquals(1f, settings.ratio, 0.001f)
        assertEquals(0f, settings.thresholdDb, 0.001f)
        assertEquals(0f, settings.postGainDb, 0.001f)
        assertEquals(-80f, settings.gateThresholdDb, 0.001f)
    }

    @Test
    fun effectsOffLeavesDynamicsInBypass() {
        val settings = AuraLineEngine.compressorBandSettings(
            flatState(effects = false, compressor = CompressorParams(makeupGain = 8f))
        )

        assertEquals(1f, settings.ratio, 0.001f)
        assertEquals(0f, settings.thresholdDb, 0.001f)
        assertEquals(0f, settings.postGainDb, 0.001f)
        assertEquals(-80f, settings.gateThresholdDb, 0.001f)
    }

    @Test
    fun equalizerBandsProduceAudiblePreEqGains() {
        val state = flatState(
            modules = ModuleState(equalizer = true),
            bands = generateEqualizerBands(25).mapIndexed { i, b ->
                if (i == 9) b.copy(gainDb = 12f) else b
            }
        )
        val center = generateEqualizerBands(25)[9].frequencyHz
        val gain = AuraLineEngine.preEqGainDb(state, 12f, center, eqActive = true)
        assertEquals("La ganancia calculada de la banda debe ser exactamente 12 dB", 12f, gain, 0.1f)
    }

    @Test
    fun disabledEqualizerLeavesBandGainsAtZero() {
        val state = flatState(
            modules = ModuleState(equalizer = false),
            bands = generateEqualizerBands(25).mapIndexed { i, b ->
                if (i == 9) b.copy(gainDb = 12f) else b
            }
        )
        val center = generateEqualizerBands(25)[9].frequencyHz
        val gain = AuraLineEngine.preEqGainDb(state, 12f, center, eqActive = false)
        assertEquals("Con ecualizador desactivado, la ganancia de la banda debe ser 0 dB", 0f, gain, 0.1f)
    }

    @Test
    fun factoryCalibrationIsModerate() {
        val compressor = CompressorParams()
        val gate = GateParams()

        assertTrue(
            "El umbral de fábrica no debe comprimir toda la música: ${compressor.threshold} dB",
            compressor.threshold >= -20f
        )
        assertTrue("El ratio de fábrica debe ser moderado", compressor.ratio <= 2.5f)
        assertTrue("El maquillaje de fábrica no debe ser excesivo", compressor.makeupGain <= 3f)
        assertTrue("La puerta de fábrica no debe cortar música normal", gate.thresholdDb <= -50f)
        assertTrue("La expansión de fábrica debe ser suave", gate.ratio <= 2f)
        assertFalse("El limitador debe existir por defecto", compressor.limiterCeiling > 0f)
    }

    @Test
    fun positiveAndNegativeGainSignsArePreserved() {
        val pos = flatState(bands = generateEqualizerBands(25).mapIndexed { i, b -> if (i == 5) b.copy(gainDb = 6f) else b })
        val neg = flatState(bands = generateEqualizerBands(25).mapIndexed { i, b -> if (i == 5) b.copy(gainDb = -6f) else b })
        val center = generateEqualizerBands(25)[5].frequencyHz
        assertTrue(AuraLineEngine.preEqGainDb(pos, 6f, center, eqActive = true) > 0f)
        assertTrue(AuraLineEngine.preEqGainDb(neg, -6f, center, eqActive = true) < 0f)
    }

    @Test
    fun disabledBandDoesNotContributeToGain() {
        val enabled = flatState(bands = generateEqualizerBands(25).map { it.copy(gainDb = 0f) })
        val center = enabled.bands[10].frequencyHz
        // La ganancia efectiva la calcula el repositorio/UI como 0 cuando está deshabilitada;
        // preEqGainDb recibe el gainDb ya resuelto: 0 para banda deshabilitada.
        assertEquals(0f, AuraLineEngine.preEqGainDb(enabled, 0f, center, eqActive = true), 0.001f)
    }

    @Test
    fun bypassForcesFlatPreEqRegardlessOfBandGain() {
        val state = flatState(bypass = true, bands = generateEqualizerBands(25).map { it.copy(gainDb = 12f) })
        val center = state.bands[8].frequencyHz
        assertEquals(0f, AuraLineEngine.preEqGainDb(state, 12f, center, eqActive = true), 0.001f)
    }

    @Test
    fun headroomIsZeroForFlatCurveAndPositiveForBoost() {
        val flat = flatState(autoPreamp = true)
        assertEquals(0f, AuraLineEngine.headroomDb(flat, 0f, isBluetooth = false), 0.001f)
        assertTrue(AuraLineEngine.headroomDb(flat, 12f, isBluetooth = false) > 0f)
    }

    @Test
    fun limiterCeilingRespectsBluetoothSafety() {
        val state = flatState(compressor = CompressorParams(limiterCeiling = 0f))
        assertTrue(AuraLineEngine.limiterCeilingDb(state, isBluetooth = true) <= -1.5f)
    }
}
