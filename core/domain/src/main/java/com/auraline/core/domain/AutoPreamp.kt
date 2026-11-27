package com.auraline.core.domain

/**
 * Acceso compartido al mismo cálculo de headroom utilizado por el motor y la respuesta gráfica.
 */
object AutoPreamp {

    fun calculateHeadroomDb(state: EqualizerState, isBluetooth: Boolean = false): Float {
        val gains = FrequencyResponse.effectiveBandGains(state, state.bands)
        val peakBoostDb = gains.maxOfOrNull { it.coerceAtLeast(0f) } ?: 0f
        return FrequencyResponse.headroomDb(state, peakBoostDb, isBluetooth)
    }
}
