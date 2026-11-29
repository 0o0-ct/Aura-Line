package com.auraline.core.domain

/** Controles de ecualización que se aíslan por salida física. */
data class DeviceAudioProfile(
    val bands: List<EqBand>,
    val tone: ToneControls,
    val filters: EqFilters,
    val preampDb: Float
)

/** Migra únicamente las ganancias antiguas, conservando el resto de la curva actual. */
fun DeviceAudioProfile.withLegacyBandGains(gains: List<Float>): DeviceAudioProfile = copy(
    bands = bands.mapIndexed { index, band ->
        band.copy(gainDb = gains.getOrNull(index) ?: band.gainDb)
    }
)

fun deviceKindPreferenceKey(stableDeviceKey: String): String = "device_kind_$stableDeviceKey"

fun deviceAudioProfilePreferenceKey(stableDeviceKey: String): String = "profile_device_$stableDeviceKey"