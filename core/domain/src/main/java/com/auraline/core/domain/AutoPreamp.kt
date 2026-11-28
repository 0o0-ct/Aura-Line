package com.auraline.core.domain

/**
 * Acceso compartido al mismo cálculo de headroom utilizado por el motor y la respuesta gráfica.
 */
object AutoPreamp {

    fun calculateHeadroomDb(state: EqualizerState, isBluetooth: Boolean = false): Float {
        val gains = FrequencyResponse.effectiveBandGains(state, state.bands)
        val bands = FrequencyResponse.activeBands(state, state.bands)
        val peakBoostDb = FrequencyResponse.peakResponseBoostDb(
            gains,
            bands,
            sampleRateHz = 48_000f,
            responseModel = FrequencyResponse.ResponseModel.ANDROID_DYNAMICS_PROCESSING
        )
        return FrequencyResponse.headroomDb(state, peakBoostDb, isBluetooth)
    }
}
