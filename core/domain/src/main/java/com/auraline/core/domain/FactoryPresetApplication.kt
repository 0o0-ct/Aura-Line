package com.auraline.core.domain

import kotlin.math.ln

private val FACTORY_PRESET_BALANCE_POINTS = listOf(
    20f to 3f,
    60f to 3f,
    120f to 2.5f,
    250f to 2f,
    500f to 1f,
    1_000f to 0f,
    3_000f to -1.5f,
    6_000f to -3f,
    10_000f to -3.5f,
    20_000f to -4f
)

private fun factoryPresetBalanceOffsetDb(frequencyHz: Float): Float {
    val frequency = frequencyHz.coerceIn(20f, 20_000f)
    val upperIndex = FACTORY_PRESET_BALANCE_POINTS.indexOfFirst { it.first >= frequency }
    if (upperIndex <= 0) return FACTORY_PRESET_BALANCE_POINTS.first().second

    val lower = FACTORY_PRESET_BALANCE_POINTS[upperIndex - 1]
    val upper = FACTORY_PRESET_BALANCE_POINTS[upperIndex]
    val progress = (
        ln(frequency.toDouble() / lower.first) /
            ln(upper.first.toDouble() / lower.first)
        ).toFloat().coerceIn(0f, 1f)
    return lower.second + (upper.second - lower.second) * progress
}

/** Aplica la curva de fábrica y deja activa la etapa que debe procesarla. */
fun EqualizerState.withFactoryPreset(preset: FactoryPreset): EqualizerState {
    val bandsToTune = bands.ifEmpty { generateEqualizerBands(numBands) }
    val limit = gainRangeDb.coerceIn(6f, 36f)
    val gains = FloatArray(bandsToTune.size)

    if (preset.gains.isNotEmpty()) {
        val scale = limit / 12f
        preset.gains.forEach { (frequency, gain) ->
            val index = bandsToTune.indices.minByOrNull {
                kotlin.math.abs(bandCenterHz(bandsToTune, it) - frequency)
            } ?: return@forEach
            val scaled = (gain * scale).coerceIn(-limit, limit)
            val rounded = Math.round(scaled * 10f) / 10f
            gains[index] = (gains[index] + rounded).coerceIn(-limit, limit)
        }
        gains.indices.forEach { index ->
            val balanceOffset = factoryPresetBalanceOffsetDb(bandCenterHz(bandsToTune, index))
            gains[index] = (gains[index] + balanceOffset).coerceIn(-limit, limit)
        }
    }

    return copy(
        bands = bandsToTune.mapIndexed { index, band ->
            band.copy(gainDb = gains[index], enabled = true)
        },
        modules = modules.copy(equalizer = true),
        bypass = false,
        presetName = preset.name
    )
}