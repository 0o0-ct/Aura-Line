package com.auraline.core.domain

/**
 * Salida física que el sistema declara como conectada.
 *
 * `isActiveRoute` sólo se marca cuando el stream Oboe de AuraLine devuelve el mismo ID
 * mediante `AudioStream.getDeviceId()`. Que un dispositivo esté conectado no basta.
 */
data class AudioOutputDevice(
    val id: Int,
    val name: String,
    val typeLabel: String,
    val route: AudioRoute,
    val isActiveRoute: Boolean = false,
    val isSelected: Boolean = false,
    val stableKey: String = "",
    val deviceType: Int = 0,
    val kind: OutputDeviceKind = OutputDeviceKind.UNKNOWN,
    val isBuiltInSpeaker: Boolean = false
) {
    val displayName: String
        get() = name.ifBlank { typeLabel }
}

/** Orden estable para la lista de Ajustes: ruta activa, selección y luego tipo. */
fun List<AudioOutputDevice>.sortedForDisplay(): List<AudioOutputDevice> =
    sortedWith(
        compareByDescending<AudioOutputDevice> { it.isActiveRoute }
            .thenByDescending { it.isSelected }
            .thenBy { routeDisplayOrder(it.route) }
            .thenBy { it.name.lowercase() }
    )

/** Marca la selección y la ruta activa sin inventar ninguna de las dos. */
fun List<AudioOutputDevice>.withSelectionState(
    selectedId: Int,
    activeId: Int?
): List<AudioOutputDevice> = map { device ->
    device.copy(
        isSelected = selectedId != 0 && device.id == selectedId,
        isActiveRoute = activeId != null && device.id == activeId
    )
}

/**
 * Devuelve el dispositivo guardado únicamente si sigue conectado. Si no, null: el llamador
 * debe usar la salida predeterminada y conservar la preferencia para cuando reconecte.
 */
fun resolveSelectedOutputDevice(
    devices: List<AudioOutputDevice>,
    selectedId: Int
): AudioOutputDevice? {
    if (selectedId == 0) return null
    return devices.firstOrNull { it.id == selectedId }
}

/**
 * Preferencia determinista para consumidores que necesiten elegir una salida conectada.
 * No predice la salida multimedia predeterminada de Android ni confirma una ruta abierta.
 */
fun resolveOutputFallback(devices: List<AudioOutputDevice>): AudioOutputDevice? =
    devices.firstOrNull { it.route == AudioRoute.SPEAKER }
        ?: devices.firstOrNull()

private fun routeDisplayOrder(route: AudioRoute): Int = when (route) {
    AudioRoute.BLUETOOTH -> 0
    AudioRoute.USB -> 1
    AudioRoute.WIRED_HEADSET -> 2
    AudioRoute.SPEAKER -> 3
    AudioRoute.UNKNOWN -> 4
}
