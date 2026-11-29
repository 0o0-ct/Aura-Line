package com.auraline.core.domain

import android.media.AudioDeviceInfo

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

/** Prioridad determinista para estimar la salida multimedia cuando Android no la informa. */
fun resolvePriorityOutputDevice(devices: List<AudioOutputDevice>): AudioOutputDevice? =
    devices.asSequence()
        .filter { it.deviceType != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
        .minByOrNull { outputDevicePriority(it.deviceType) }

/** Elige el perfil activo respetando la confianza de cada fuente y la preferencia conectada. */
fun resolveActiveProfileDevice(
    devices: List<AudioOutputDevice>,
    oboeConfirmedDeviceId: Int?,
    systemDeviceId: Int?,
    selectedDeviceId: Int,
    estimatedDeviceId: Int?
): AudioOutputDevice? =
    devices.firstOrNull { it.id == oboeConfirmedDeviceId }
        ?: devices.firstOrNull { it.id == systemDeviceId }
        ?: resolveSelectedOutputDevice(devices, selectedDeviceId)
        ?: devices.firstOrNull { it.id == estimatedDeviceId }

private fun outputDevicePriority(type: Int): Int = when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_HEARING_AID,
    26, // TYPE_BLE_HEADSET
    27, // TYPE_BLE_SPEAKER
    30 -> 0 // TYPE_BLE_BROADCAST
    AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_USB_ACCESSORY,
    AudioDeviceInfo.TYPE_USB_HEADSET -> 1
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> 2
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> 3
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> 5
    else -> 4
}

private fun routeDisplayOrder(route: AudioRoute): Int = when (route) {
    AudioRoute.BLUETOOTH -> 0
    AudioRoute.USB -> 1
    AudioRoute.WIRED_HEADSET -> 2
    AudioRoute.SPEAKER -> 3
    AudioRoute.UNKNOWN -> 4
}
