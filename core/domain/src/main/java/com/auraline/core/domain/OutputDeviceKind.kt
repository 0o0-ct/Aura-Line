package com.auraline.core.domain

import android.media.AudioDeviceInfo
import java.util.Locale

/** Categoría acústica declarada por el usuario para una salida de audio. */
enum class OutputDeviceKind(val label: String) {
    PHONE_SPEAKER("Altavoz del teléfono"),
    EARBUDS("Auriculares intrauriculares"),
    HEADPHONES("Auriculares de diadema"),
    PORTABLE_SPEAKER("Parlante portátil"),
    HOME_SYSTEM("Equipo de sonido / TV"),
    CAR("Sistema de audio del auto"),
    UNKNOWN("No sé / omitir")
}

/** Clave estable entre reconexiones: no usa el ID efímero que Android asigna al dispositivo. */
fun stableOutputDeviceKey(address: String?, productName: String?, type: Int): String {
    val stableAddress = address?.trim()?.uppercase(Locale.ROOT).orEmpty()
    if (stableAddress.isNotEmpty()) return "address:$stableAddress"
    val name = productName?.trim()?.lowercase(Locale.ROOT).orEmpty()
    return "product:$name:$type"
}

/**
 * Sugerencia inicial no vinculante. USB queda deliberadamente sin sugerencia y el altavoz
 * integrado siempre se identifica como altavoz del teléfono, sin abrir el diálogo.
 */
fun suggestedOutputDeviceKind(type: Int, productName: String?): OutputDeviceKind? {
    if (type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) return OutputDeviceKind.PHONE_SPEAKER
    if (type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_WIRED_HEADSET) {
        return OutputDeviceKind.HEADPHONES
    }
    if (type == AudioDeviceInfo.TYPE_USB_DEVICE ||
        type == AudioDeviceInfo.TYPE_USB_ACCESSORY ||
        type == AudioDeviceInfo.TYPE_USB_HEADSET
    ) return null

    val name = productName?.lowercase(Locale.ROOT).orEmpty()
    return when {
        listOf("buds", "pods", "airpods", "ear").any(name::contains) -> OutputDeviceKind.EARBUDS
        listOf("soundbar", "tv", "hifi").any(name::contains) -> OutputDeviceKind.HOME_SYSTEM
        listOf("flip", "charge", "boom", "speaker", "parlante", "altavoz").any(name::contains) ->
            OutputDeviceKind.PORTABLE_SPEAKER
        listOf("car", "auto").any(name::contains) -> OutputDeviceKind.CAR
        else -> null
    }
}

fun requiresOutputDeviceKindPrompt(type: Int): Boolean =
    type != AudioDeviceInfo.TYPE_BUILTIN_SPEAKER && type != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE

data class PendingDeviceKindPrompt(
    val deviceKey: String,
    val deviceName: String,
    val suggestedKind: OutputDeviceKind?
)