package com.auraline.core.domain

/** Valores iniciales ajustables de oído; son protecciones y puntos de partida, no mediciones. */
data class OutputAcousticProfile(
    val hpfEnabled: Boolean,
    val hpfCutoffHz: Float,
    val subCutoffHz: Float,
    val extraHeadroomDb: Float = 0f,
    val limiterCeilingDb: Float = 0f
)

object OutputAcousticProfiles {
    const val PHONE_SPEAKER_HPF_HZ = 90f
    const val PHONE_SPEAKER_SUB_HZ = 60f
    const val PHONE_SPEAKER_EXTRA_HEADROOM_DB = 2f
    const val EARBUDS_HPF_HZ = 20f
    const val EARBUDS_SUB_HZ = 50f
    const val HEADPHONES_HPF_HZ = 20f
    const val HEADPHONES_SUB_HZ = 50f
    const val PORTABLE_SPEAKER_HPF_HZ = 50f
    const val PORTABLE_SPEAKER_SUB_HZ = 70f
    const val PORTABLE_SPEAKER_LIMITER_DB = -2f
    const val HOME_SYSTEM_HPF_HZ = 20f
    const val HOME_SYSTEM_SUB_HZ = 60f
    const val CAR_HPF_HZ = 30f
    const val CAR_SUB_HZ = 60f
    const val UNKNOWN_HPF_HZ = 20f
    const val UNKNOWN_SUB_HZ = 50f

    fun forKind(kind: OutputDeviceKind): OutputAcousticProfile = when (kind) {
        OutputDeviceKind.PHONE_SPEAKER -> OutputAcousticProfile(
            hpfEnabled = true,
            hpfCutoffHz = PHONE_SPEAKER_HPF_HZ,
            subCutoffHz = PHONE_SPEAKER_SUB_HZ,
            extraHeadroomDb = PHONE_SPEAKER_EXTRA_HEADROOM_DB
        )
        OutputDeviceKind.EARBUDS -> OutputAcousticProfile(true, EARBUDS_HPF_HZ, EARBUDS_SUB_HZ)
        OutputDeviceKind.HEADPHONES -> OutputAcousticProfile(true, HEADPHONES_HPF_HZ, HEADPHONES_SUB_HZ)
        OutputDeviceKind.PORTABLE_SPEAKER -> OutputAcousticProfile(
            true,
            PORTABLE_SPEAKER_HPF_HZ,
            PORTABLE_SPEAKER_SUB_HZ,
            limiterCeilingDb = PORTABLE_SPEAKER_LIMITER_DB
        )
        OutputDeviceKind.HOME_SYSTEM -> OutputAcousticProfile(true, HOME_SYSTEM_HPF_HZ, HOME_SYSTEM_SUB_HZ)
        OutputDeviceKind.CAR -> OutputAcousticProfile(true, CAR_HPF_HZ, CAR_SUB_HZ)
        OutputDeviceKind.UNKNOWN -> OutputAcousticProfile(true, UNKNOWN_HPF_HZ, UNKNOWN_SUB_HZ)
    }
}