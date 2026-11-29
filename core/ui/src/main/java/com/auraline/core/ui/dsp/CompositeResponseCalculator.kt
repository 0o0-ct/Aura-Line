package com.auraline.core.ui.dsp

import com.auraline.core.domain.EqualizerState
import com.auraline.core.domain.FrequencyResponse
import kotlin.math.log10
import kotlin.math.pow

/**
 * Calculador de la curva del ecualizador gráfico para la interfaz de usuario.
 *
 * La curva delega en el modelo compartido de dominio: bandas, filtros, tono, preamp,
 * headroom y bypass usan la misma respuesta que se muestrea para el PreEq Android.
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
        val effectiveSampleRate = if (sampleRateHz > 1_000f) sampleRateHz.toInt() else 48_000
        return FrequencyResponse.snapshot(
            state = state,
            bands = state.bands,
            sampleRateHz = effectiveSampleRate,
            isBluetooth = isBluetooth,
            responseModel = responseModel
        ).gainAt(frequencyHz)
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
        val effectiveSampleRate = if (sampleRateHz > 1_000f) sampleRateHz.toInt() else 48_000
        val snapshot = FrequencyResponse.snapshot(
            state = state,
            bands = state.bands,
            sampleRateHz = effectiveSampleRate,
            isBluetooth = isBluetooth,
            responseModel = responseModel
        )

        return List(numPoints) { i ->
            val logFreq = minLog + i * step
            val freq = 10.0.pow(logFreq.toDouble()).toFloat()
            freq to snapshot.gainAt(freq)
        }
    }
}
