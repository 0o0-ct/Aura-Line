package com.auraline.core.domain

/** Restablece únicamente la ganancia y el estado enabled de la banda indicada. */
fun EqualizerState.resetBandValue(bandId: Int): EqualizerState {
    val baseBands = bands.ifEmpty { generateEqualizerBands(numBands) }
    return copy(
        bands = baseBands.map { band ->
            if (band.id == bandId) band.copy(gainDb = 0f, enabled = true) else band
        },
        presetName = "Personalizado"
    )
}

/** Restablece todas las bandas, sin alterar preamp, filtros, tono ni otros ajustes. */
fun EqualizerState.resetAllBandValues(): EqualizerState {
    val baseBands = bands.ifEmpty { generateEqualizerBands(numBands) }
    return copy(
        bands = baseBands.map { it.copy(gainDb = 0f, enabled = true) },
        presetName = "Personalizado"
    )
}