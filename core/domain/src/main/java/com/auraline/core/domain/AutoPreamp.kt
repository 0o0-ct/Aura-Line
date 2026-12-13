package com.auraline.core.domain

/**
 * Cálculo informativo del headroom que necesitaría la curva.
 *
 * El motor ya NO resta este valor de la ganancia global: hacerlo atenuaba todo el
 * espectro al subir un fader y era la causa de que el audio se escuchara más bajo
 * y opaco. La protección contra saturación la aplica el limitador de picos.
 */
object AutoPreamp {

    fun calculateHeadroomDb(state: EqualizerState, isBluetooth: Boolean = false): Float {
        val peakBoostDb = FrequencyResponse.peakCurveBoostDb(state, sampleRateHz = 48_000f)
        return FrequencyResponse.headroomDb(state, peakBoostDb, isBluetooth)
    }
}
