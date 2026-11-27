package com.auraline.core.domain

/** Salida de audio activa en el dispositivo. */
enum class AudioRoute(val label: String) {
    SPEAKER("Altavoz"),
    WIRED_HEADSET("Auriculares con cable"),
    BLUETOOTH("Bluetooth"),
    USB("USB"),
    UNKNOWN("Salida desconocida")
}

/** Una etapa del procesamiento, con su estado real (no simulado). */
data class EffectStage(
    val name: String,
    val active: Boolean,
    val detail: String = ""
)

/** Sesión de audio a la que el motor está enganchado. */
data class AudioSession(
    val id: Int,
    val owner: String,
    val global: Boolean
)

/** Estados del procesamiento de audio (veraces, sin simulación). */
enum class AudioProcessingState(val label: String) {
    PROCESSING_AUDIO("PROCESANDO AUDIO"),
    /** La sesión está enganchada y bajo control, pero no hay reproducción media activa. */
    SESSION_CONTROLLED("SESIÓN CONTROLADA, SIN REPRODUCCIÓN"),
    AVAILABLE_NO_SESSION("DISPONIBLE, SIN SESIÓN"),
    LIMITED_COMPATIBILITY("COMPATIBILIDAD LIMITADA"),
    CAPTURE_AUTHORIZED("CAPTURA AUTORIZADA"),
    TEST_ENGINE("MOTOR DE PRUEBAS"),
    PROCESSING_ERROR("ERROR DE PROCESAMIENTO")
}

/**
 * Estado real del motor tal y como lo reporta el sistema.
 *
 * Importante: `effectCreated`, `effectEnabled` y `effectHasControl` describen el objeto
 * AudioEffect. No son prueba de que la señal de un reproductor externo esté pasando por él.
 * `processingConfirmed` sólo se activa cuando hay una sesión de reproductor con control y,
 * además, el sistema reporta reproducción media activa. Incluso entonces es una confirmación
 * por API (sesión + efecto + playback), nunca una verificación acústica.
 */
data class EngineStatus(
    val running: Boolean = false,
    val globalScope: Boolean = false,
    val route: AudioRoute = AudioRoute.UNKNOWN,
    val sampleRateHz: Int = 0,
    /** Nombre del dispositivo de salida cuando el sistema lo expone (BT/USB). */
    val outputName: String? = null,
    val channels: Int = 2,
    val stages: List<EffectStage> = emptyList(),
    val sessions: List<AudioSession> = emptyList(),
    val processingState: AudioProcessingState = AudioProcessingState.AVAILABLE_NO_SESSION,
    val stateDescription: String = "",
    val activePackageName: String? = null,
    val lastError: String? = null,
    /** La ruta se obtuvo de un reproductor activo; si es false es una estimación. */
    val outputRouteConfirmed: Boolean = false,
    val activeOutputDeviceId: Int? = null,
    val selectedOutputDeviceId: Int = 0,
    val selectedOutputDeviceName: String? = null,
    val outputSelectionApplied: Boolean = true,
    val outputSelectionMessage: String = "",
    /** Ciclo de vida explícito del efecto, separado de la señal de audio. */
    val effectCreated: Boolean = false,
    val effectEnabled: Boolean = false,
    val effectHasControl: Boolean = false,
    val sessionDetected: Boolean = false,
    val playerIdentified: Boolean = false,
    val processingConfirmed: Boolean = false,
    val confirmationNote: String = ""
) {
    val activeStages: Int get() = stages.count { it.active }

    /** Etiqueta honesta: no presenta una ruta estimada como si fuera la activa. */
    val routeLabel: String
        get() = if (outputRouteConfirmed) route.label else "${route.label} (estimada)"
}

/** Resultado de la comprobación acústica con el micrófono. */
data class AudioCheckResult(
    val referenceDb: Float = 0f,
    val processedDb: Float = 0f,
    val deltaDb: Float = 0f,
    val passed: Boolean = false,
    val message: String = ""
)
