package com.auraline.core.domain

/** Ruta reportada por el stream Oboe de AuraLine, o estimación de la preferencia del usuario. */
enum class AudioRoute(val label: String) {
    SPEAKER("Altavoz"),
    WIRED_HEADSET("Auriculares con cable"),
    BLUETOOTH("Bluetooth"),
    USB("USB"),
    UNKNOWN("Salida desconocida")
}

/** Si no se conoce el tipo de salida, se reserva el margen más conservador para audio digital. */
fun AudioRoute.requiresBluetoothHeadroom(): Boolean =
    this == AudioRoute.BLUETOOTH || this == AudioRoute.UNKNOWN

/** Fuente usada para resolver la salida multimedia; solo Oboe confirma un stream abierto. */
enum class OutputRouteSource {
    CONFIRMADA_OBOE,
    CONSULTA_SISTEMA,
    ESTIMADA_PRIORIDAD,
    SELECCION_USUARIO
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

/** Resultado observable de la apertura del stream de salida de Oboe. */
data class OboeOutputStatus(
    val requestedDeviceId: Int = 0,
    val openedDeviceId: Int? = null,
    val streamStarted: Boolean = false
) {
    val selectionApplied: Boolean
        get() = routeConfirmed && (requestedDeviceId == 0 || openedDeviceId == requestedDeviceId)

    val routeConfirmed: Boolean
        get() = streamStarted && (openedDeviceId ?: 0) > 0
}

/** Solo confirma procesamiento si el reproductor activo y el efecto comparten sesión verificable. */
internal fun isExternalProcessingConfirmed(
    effectSessionId: Int,
    playbackSessionId: Int?,
    playbackIsActive: Boolean,
    effectCreated: Boolean,
    effectEnabled: Boolean,
    effectHasControl: Boolean
): Boolean =
    effectSessionId > 0 && playbackSessionId == effectSessionId && playbackIsActive &&
        effectCreated && effectEnabled && effectHasControl

/** Estados del procesamiento de audio (veraces, sin simulación). */
enum class AudioProcessingState(val label: String) {
    PROCESSING_AUDIO("PROCESANDO AUDIO"),
    /** La sesión está enganchada, pero la reproducción correspondiente no puede confirmarse. */
    SESSION_CONTROLLED("SESIÓN CONTROLADA, PROCESAMIENTO NO CONFIRMADO"),
    SESSION_DETECTED_UNVERIFIED("SESIÓN DETECTADA, CONTROL NO VERIFICADO"),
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
 * `processingConfirmed` sólo se activa si una API pública vincula el ID de sesión del reproductor
 * activo con el ID del efecto. `AudioPlaybackConfiguration` no expone ese ID, así que detectar
 * una sesión y un playback por separado no basta para confirmarlo.
 */
data class EngineStatus(
    val running: Boolean = false,
    val globalScope: Boolean = false,
    val route: AudioRoute = AudioRoute.UNKNOWN,
    val sampleRateHz: Int = 0,
    /** Nombre del dispositivo abierto por Oboe cuando se pudo resolver su ID. */
    val outputName: String? = null,
    val channels: Int = 2,
    val stages: List<EffectStage> = emptyList(),
    val sessions: List<AudioSession> = emptyList(),
    val processingState: AudioProcessingState = AudioProcessingState.AVAILABLE_NO_SESSION,
    val stateDescription: String = "",
    /** Solo se informa si se pudo asociar públicamente el reproductor activo con la sesión. */
    val activePackageName: String? = null,
    val lastError: String? = null,
    /** La ruta corresponde al ID de dispositivo que el stream Oboe abrió; si no, es estimada. */
    val outputRouteConfirmed: Boolean = false,
    val activeOutputDeviceId: Int? = null,
    val selectedOutputDeviceId: Int = 0,
    val selectedOutputDeviceName: String? = null,
    val connectedOutputDeviceIds: List<Int> = emptyList(),
    /** ID que NativeEngine/Oboe recibió del estado seleccionado en preferencias. */
    val requestedOutputDeviceId: Int = 0,
    /** Ruta multimedia resuelta; no es una confirmación Oboe salvo que outputRouteConfirmed sea true. */
    val predictedOutputDeviceId: Int? = null,
    val outputRouteSource: OutputRouteSource? = null,
    val openedOutputDeviceId: Int? = null,
    val outputSelectionApplied: Boolean = false,
    val outputSelectionMessage: String = "",
    /** Ciclo de vida explícito del efecto, separado de la señal de audio. */
    val effectCreated: Boolean = false,
    val effectEnabled: Boolean = false,
    val effectHasControl: Boolean = false,
    val sessionDetected: Boolean = false,
    val playerIdentified: Boolean = false,
    val processingConfirmed: Boolean = false,
    val confirmationNote: String = "",
    /**
     * Estado del limitador leído de vuelta del efecto real (`getLimiterByChannelIndex`),
     * no de la preferencia. Sirve como indicador visible y como evidencia de que el
     * interruptor de Auto-Protección llega a la cadena de audio.
     */
    val limiterActive: Boolean = false,
    val limiterThresholdDb: Float = 0f,
    val limiterRatio: Float = 1f,
    /** Cadenas (global y por sesión) con el limitador habilitado. */
    val limiterChains: Int = 0
) {
    val activeStages: Int get() = stages.count { it.active }

    /** Etiqueta honesta: no presenta una ruta estimada como si Oboe la hubiera abierto. */
    val routeLabel: String
        get() = when {
            outputRouteSource == OutputRouteSource.CONFIRMADA_OBOE && route == AudioRoute.UNKNOWN ->
                "${route.label} (ID de Oboe confirmado)"
            outputRouteSource == OutputRouteSource.CONFIRMADA_OBOE -> route.label
            outputRouteSource == OutputRouteSource.CONSULTA_SISTEMA -> "${route.label} (consulta del sistema)"
            outputRouteSource == OutputRouteSource.ESTIMADA_PRIORIDAD ||
                outputRouteSource == OutputRouteSource.SELECCION_USUARIO -> "${route.label} (preferencia estimada)"
            else -> route.label
        }
}

/** Resultado de la comprobación acústica con el micrófono. */
data class AudioCheckResult(
    val referenceDb: Float = 0f,
    val processedDb: Float = 0f,
    val deltaDb: Float = 0f,
    val passed: Boolean = false,
    val message: String = ""
)
