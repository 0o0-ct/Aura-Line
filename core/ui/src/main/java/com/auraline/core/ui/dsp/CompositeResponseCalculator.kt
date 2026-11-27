package com.auraline.core.ui.dsp

import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.FrequencyResponse
import kotlin.math.log10
import kotlin.math.pow

/**
 * Calculador de la curva del ecualizador gráfico para la interfaz de usuario.
 *
 * La curva incluye las bandas gráficas, los filtros auxiliares y el headroom automático
 * derivado de esos ajustes. El preamp manual y los controles rápidos de tono son ajustes
 * independientes y no alteran esta gráfica, aunque siguen aplicándose al audio.
 */
object CompositeResponseCalculator {

    /**
     * Calcula la ganancia representada por la curva gráfica para una frecuencia dada en Hz.
     */
    fun calculateResponseDb(
        state: EqualizerState,
        frequencyHz: Float,
        sampleRateHz: Float = 48_000f,
        isBluetooth: Boolean = false,
        responseModel: FrequencyResponse.ResponseModel = FrequencyResponse.ResponseModel.ANDROID_DYNAMICS_PROCESSING
    ): Float {
        if (state.bypass) return 0f

        val graphState = state.copy(
            preampDb = 0f,
            tone = state.tone.copy(
                subDb = 0f,
                bassDb = 0f,
                midDb = 0f,
                trebleDb = 0f,
                bands = emptyList()
            )
        )
        val activeBands = FrequencyResponse.activeBands(graphState, graphState.bands)
        val gains = FrequencyResponse.effectiveBandGains(graphState, activeBands)
        val flatDb = FrequencyResponse.flatGainDb(graphState, gains, isBluetooth)
        val snapshot = FrequencyResponse.Snapshot(
            bands = activeBands,
            gainsDb = gains,
            flatDb = flatDb,
            sampleRateHz = if (sampleRateHz > 1000f) sampleRateHz else 48_000f,
            responseModel = responseModel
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
        isBluetooth: Boolean = false,
        responseModel: FrequencyResponse.ResponseModel = FrequencyResponse.ResponseModel.ANDROID_DYNAMICS_PROCESSING
    ): List<Pair<Float, Float>> {
        val minLog = log10(minHz)
        val maxLog = log10(maxHz)
        val step = (maxLog - minLog) / (numPoints - 1)

        return List(numPoints) { i ->
            val logFreq = minLog + i * step
            val freq = 10.0.pow(logFreq.toDouble()).toFloat()
            val db = calculateResponseDb(state, freq, sampleRateHz, isBluetooth, responseModel)
            freq to db
        }
    }
}
