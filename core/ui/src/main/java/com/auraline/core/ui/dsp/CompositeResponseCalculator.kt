package com.auraline.core.ui.dsp

import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.FrequencyResponse
import kotlin.math.log10
import kotlin.math.pow

/**
 * Calculador de respuesta en frecuencia compuesta para la interfaz de usuario.
 *
 * Combina en una única función pura y testable la respuesta real producida por el
 * motor: Preamp (menos headroom automático), las bandas del ecualizador gráfico (peaking con su Q),
 * controles de tono (sub-bajo, graves, medios, agudos y paramétrico), y filtros auxiliares (HPF, LPF, Low/High Shelf).
 */
object CompositeResponseCalculator {

    /**
     * Calcula la ganancia compuesta en dB para una frecuencia dada en Hz.
     */
    fun calculateResponseDb(
        state: EqualizerState,
        frequencyHz: Float,
        sampleRateHz: Float = 48_000f,
        isBluetooth: Boolean = false
    ): Float {
        if (state.bypass) return 0f

        val gains = FrequencyResponse.effectiveBandGains(state, state.bands)
        val flatDb = FrequencyResponse.flatGainDb(state, gains, isBluetooth)
        val snapshot = FrequencyResponse.Snapshot(
            bands = state.bands,
            gainsDb = gains,
            flatDb = flatDb,
            sampleRateHz = if (sampleRateHz > 1000f) sampleRateHz else 48_000f
        )
        return snapshot.gainAt(frequencyHz)
    }

    /**
     * Genera la curva de respuesta evaluada en [numPoints] distribuidos logarítmicamente.
     */
    fun calculateCurvePoints(
        state: EqualizerState,
        numPoints: Int = 120,
        minHz: Float = 20f,
        maxHz: Float = 20_000f,
        sampleRateHz: Float = 48_000f,
        isBluetooth: Boolean = false
    ): List<Pair<Float, Float>> {
        val minLog = log10(minHz)
        val maxLog = log10(maxHz)
        val step = (maxLog - minLog) / (numPoints - 1)

        return List(numPoints) { i ->
            val logFreq = minLog + i * step
            val freq = 10.0.pow(logFreq.toDouble()).toFloat()
            val db = calculateResponseDb(state, freq, sampleRateHz, isBluetooth)
            freq to db
        }
    }
}
