package com.auraline.core.domain

/**
 * Acceso compartido al mismo cálculo de headroom utilizado por el motor y la respuesta gráfica.
 */
object AutoPreamp {

    fun calculateHeadroomDb(state: EqualizerState, isBluetooth: Boolean = false): Float {
        val peakBoostDb = FrequencyResponse.peakCurveBoostDb(state, sampleRateHz = 48_000f)
        return FrequencyResponse.headroomDb(state, peakBoostDb, isBluetooth)
    }
}
