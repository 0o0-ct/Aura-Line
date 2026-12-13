package com.auraline.core.domain

import kotlin.math.log10

enum class AcousticRegion(
    val label: String,
    val rangeHz: ClosedRange<Float>,
    val colorHex: Long,
    val description: String
) {
    SUBBASS("Subgraves", 20f..60f, 0xFF9C27B0L, "Frecuencias sub-bajas (20-60 Hz). Aportan impacto físico, sensación de profundidad y peso en el pecho."),
    DEEP_BASS("Graves profundos", 60f..150f, 0xFF3F51B5L, "Graves fundamentales (60-150 Hz). Dan cuerpo al bombo, bajo eléctrico y contrabajo."),
    UPPER_BASS("Graves superiores", 150f..300f, 0xFF00838FL, "Calidez y pegada (150-300 Hz). Dan grosor a guitarras y vocales masculinas, pero un exceso produce enturbiamiento."),
    LOW_MID("Medios bajos", 300f..800f, 0xFF00BCD4L, "Cuerpo instrumental (300-800 Hz). Define la madera del piano, la caja de resonancia y la plenitud sin sonido hueco."),
    MID("Medios", 800f..2000f, 0xFF4CAF50L, "Núcleo vocal e instrumental (800-2000 Hz). Zona sensible donde residen voces principales, guitarras y metales."),
    HIGH_MID("Medios altos", 2000f..4000f, 0xFFFFC107L, "Ataque y nitidez (2-4 kHz). Clave para la inteligibilidad de la voz y el chasquido del bombo o caja."),
    PRESENCE("Presencia", 4000f..7000f, 0xFFFF9800L, "Presencia y mordida (4-7 kHz). Aporta cercanía y definición a platillos y voces. Un exceso genera fatiga auditiva."),
    TREBLE("Agudos", 7000f..12000f, 0xFFE91E63L, "Brillo y detalle (7-12 kHz). Aporta nitidez cristalina, separación de instrumentos y definición de textura."),
    AIR("Aire", 12000f..20000f, 0xFFAA00FFL, "Aire y apertura (12-20 kHz). Brillo superior holográfico y extensión de armónicos agudos.")
}

/**
 * Q usado por los backends biquad (Oboe/Web/Rust). Android DynamicsProcessing usa
 * bandas delimitadas por cutoff y no expone Q para su etapa PreEQ.
 */
const val EQ_BAND_Q: Float = 3.46f

/** Q ancho para la zona grave: un pico de 6 Hz en 20 Hz es inaudible con música real. */
const val LOW_EQ_BAND_Q: Float = 1.4f

/** Margen propio del sub-bajo, independiente del rango del ecualizador gráfico. */
const val SUB_BOOST_MAX_DB: Float = 24f

/**
 * Q adaptativo por frecuencia. Las bandas profundas y graves son anchas y musicales;
 * a partir de 500 Hz se mantiene el Q quirúrgico de la rejilla original.
 */
fun eqBandQForFrequency(frequencyHz: Float): Float = when {
    frequencyHz <= 120f -> LOW_EQ_BAND_Q
    frequencyHz >= 500f -> EQ_BAND_Q
    else -> LOW_EQ_BAND_Q + (EQ_BAND_Q - LOW_EQ_BAND_Q) * ((frequencyHz - 120f) / 380f)
}

/** Rejilla canónica de 25 centros de banda: logarítmica uniforme entre 20 Hz y 20 kHz. */
val EQUALIZER_BAND_CENTERS_HZ: List<Float> = listOf(
    20f, 27f, 36f, 47f, 63f, 84f, 112f, 150f, 200f, 267f, 356f, 474f, 632f, 843f, 1125f, 1500f, 2000f, 2667f, 3557f, 4743f, 6325f, 8434f, 11247f, 14998f, 20000f
)

data class EqBand(
    val id: Int,
    val frequencyHz: Float,
    val gainDb: Float = 0f,
    val q: Float = 3.46f,
    val enabled: Boolean = true
)

/**
 * Filtros auxiliares independientes de las 25 bandas: HPF (elimina subgraves y vibraciones),
 * LPF (controla el extremo superior) y Low/High Shelf (refuerzo o corte amplio de los extremos).
 */
data class EqFilters(
    val hpfEnabled: Boolean = true,
    val hpfCutoffHz: Float = 20f,
    val lpfEnabled: Boolean = false,
    val lpfCutoffHz: Float = 18000f,
    val lowShelfEnabled: Boolean = true,
    val lowShelfHz: Float = 100f,
    val lowShelfGainDb: Float = 0f,
    val highShelfEnabled: Boolean = true,
    val highShelfHz: Float = 12000f,
    val highShelfGainDb: Float = 0f
)

data class BandAcousticInfo(
    val region: AcousticRegion,
    val primaryInstrument: String,
    val secondaryInstruments: List<String>,
    val boostEffect: String,
    val cutEffect: String,
    val recommendation: String
)

fun getAcousticRegionFor(freqHz: Float): AcousticRegion {
    return AcousticRegion.values().firstOrNull { freqHz >= it.rangeHz.start && freqHz <= it.rangeHz.endInclusive }
        ?: if (freqHz < 20f) AcousticRegion.SUBBASS else AcousticRegion.AIR
}

fun getBandAcousticInfo(freqHz: Float): BandAcousticInfo {
    val region = getAcousticRegionFor(freqHz)
    return when (region) {
        AcousticRegion.SUBBASS -> BandAcousticInfo(
            region = region,
            primaryInstrument = "Sub-bajo / Sintetizador 808",
            secondaryInstruments = listOf("Órgano de tubos", "Bombo electrónico", "Efectos cinemáticos"),
            boostEffect = "Aumenta la pegada sub-baja y el impacto físico en pecho y subwoofers.",
            cutEffect = "Elimina vibraciones molestas, retumbe excesivo y protege altavoces pequeños.",
            recommendation = "Realce moderado (+2 a +4 dB) para géneros urbanos y cine. Atenuar en altavoces de móvil."
        )
        AcousticRegion.DEEP_BASS -> BandAcousticInfo(
            region = region,
            primaryInstrument = "Bombo acústico / Bajo eléctrico",
            secondaryInstruments = listOf("Contrabajo", "Toms de piso", "Sintetizador analógico"),
            boostEffect = "Engorda la nota fundamental del bajo y da fuerza y solidez al golpe de bombo.",
            cutEffect = "Limpia la mezcla cuando el grave enmascara otros instrumentos.",
            recommendation = "Ajustar entre +2 y +5 dB para dar cuerpo rítmico sin saturar la etapa de entrada."
        )
        AcousticRegion.UPPER_BASS -> BandAcousticInfo(
            region = region,
            primaryInstrument = "Cuerpo de bajo / Guitarra rítmica",
            secondaryInstruments = listOf("Voces masculinas graves", "Trompeta", "Trombón", "Violonchelo"),
            boostEffect = "Añade calidez, resonancia de madera y grosor al sonido general.",
            cutEffect = "Reduce el sonido encajonado o enturbiado entre 200 y 300 Hz.",
            recommendation = "Si la música suena 'oscura' o 'embarrada', atenúa esta zona entre -1 y -3 dB."
        )
        AcousticRegion.LOW_MID -> BandAcousticInfo(
            region = region,
            primaryInstrument = "Caja de batería / Guitarra acústica",
            secondaryInstruments = listOf("Piano de cola", "Saxofón tenor", "Sintetizadores pad"),
            boostEffect = "Refuerza la plenitud instrumental y la resonancia armónica natural.",
            cutEffect = "Previene el sonido denso o pesado en pasajes orquestales y acústicos.",
            recommendation = "Mantener cerca de 0 dB o realzar moderadamente para guitarras acústicas y pianos."
        )
        AcousticRegion.MID -> BandAcousticInfo(
            region = region,
            primaryInstrument = "Voz principal / Guitarra solista",
            secondaryInstruments = listOf("Piano", "Violín", "Clarinetes", "Sintetizador lead"),
            boostEffect = "Adelanta la voz en la mezcla y da cuerpo proyectado a instrumentos solistas.",
            cutEffect = "Aleja los instrumentos centrales, dando espacio y profundidad a la mezcla.",
            recommendation = "Es la zona más sensible al oído humano. Ajustes suaves de ±1 a ±3 dB máximo."
        )
        AcousticRegion.HIGH_MID -> BandAcousticInfo(
            region = region,
            primaryInstrument = "Presencia vocal / Ataque de caja",
            secondaryInstruments = listOf("Punta de guitarra eléctrica", "Ataque de bombo", "Saxofón alto"),
            boostEffect = "Mejora la articulación de palabras en diálogos y da 'chasquido' al golpe.",
            cutEffect = "Suaviza grabaciones agresivas o chillonas que producen fatiga auditiva.",
            recommendation = "Ideal para podcast (+2 a +4 dB en 3 kHz) para resaltar conversaciones claramente."
        )
        AcousticRegion.PRESENCE -> BandAcousticInfo(
            region = region,
            primaryInstrument = "Platillos (Charles/Crash) / Claridad vocal",
            secondaryInstruments = listOf("Guitarra acústica", "Caja", "Percusión brillante"),
            boostEffect = "Aporta nitidez, frescura y sensación de cercanía con el intérprete.",
            cutEffect = "Reduce sibilancias vocales molestos ('S' dura) y platillos estridentes.",
            recommendation = "Un ajuste de +2 dB aporta gran definición vocal. Evitar excesos por encima de +5 dB."
        )
        AcousticRegion.TREBLE -> BandAcousticInfo(
            region = region,
            primaryInstrument = "Platillos Ride / Armónicos de guitarra",
            secondaryInstruments = listOf("Triángulo", "Arpa", "Sintetizadores arpegiados"),
            boostEffect = "Proporciona detalle fino, brillo metálico limpio y articulación cristalina.",
            cutEffect = "Reduce el siseo de cinta o el ruido de fondo en grabaciones antiguas.",
            recommendation = "Excelente para dar brillo comercial a pop, rock y música electrónica."
        )
        AcousticRegion.AIR -> BandAcousticInfo(
            region = region,
            primaryInstrument = "Aire atmosférico / Armónicos superiores",
            secondaryInstruments = listOf("Reverberación de sala", "Respiración vocal", "Super-altos"),
            boostEffect = "Sensación de espacio tridimensional, apertura acústica y sofisticación.",
            cutEffect = "Elimina artefactos digitales de alta frecuencia y aspereza en compresión MP3.",
            recommendation = "Subir de +2 a +4 dB en equipos de alta fidelidad para mayor tridimensionalidad."
        )
    }
}


data class ToneParametricBand(
    val id: String,
    val name: String,
    val frequencyHz: Float,
    val gainDb: Float = 0f,
    val q: Float = 0.707f,
    val filterType: String = "PEAKING", // LOW_SHELF, HIGH_SHELF, PEAKING, LOW_PASS, HIGH_PASS, NOTCH
    val enabled: Boolean = true,
    val colorHex: Long = 0xFF2196F3L
)

fun defaultToneParametricBands(): List<ToneParametricBand> = listOf(
    // Sub: estantería profunda hasta 30 Hz. Graves: campana de cuerpo en 100 Hz.
    // Así Sub no suena igual que Graves (la estantería de Graves llegaba hasta DC).
    ToneParametricBand("sub", "Subgraves", 50f, 0f, 0.707f, "LOW_SHELF", true, 0xFF9C27B0L),
    ToneParametricBand("deep_bass", "Grave profundo", 50f, 0f, 1.0f, "PEAKING", true, 0xFF3F51B5L),
    ToneParametricBand("bass", "Graves", 100f, 0f, 1.0f, "PEAKING", true, 0xFF2196F3L),
    ToneParametricBand("low_mid", "Medios graves", 250f, 0f, 1.0f, "PEAKING", true, 0xFF00BCD4L),
    ToneParametricBand("mid", "Medios", 1000f, 0f, 1.0f, "PEAKING", true, 0xFF4CAF50L),
    ToneParametricBand("upper_mid", "Medios altos", 2500f, 0f, 1.0f, "PEAKING", true, 0xFFFFC107L),
    ToneParametricBand("presence", "Presencia", 4000f, 0f, 1.2f, "PEAKING", true, 0xFFFF9800L),
    ToneParametricBand("brilliance", "Brillo", 8000f, 0f, 1.0f, "PEAKING", true, 0xFFE91E63L),
    ToneParametricBand("treble", "Agudos", 12000f, 0f, 0.707f, "HIGH_SHELF", true, 0xFFF50057L),
    ToneParametricBand("air", "Aire", 18000f, 0f, 0.707f, "HIGH_SHELF", true, 0xFFAA00FFL)
)

data class ToneControls(
    /** Refuerzo extra de la zona sub-baja (0-100 Hz). */
    val subDb: Float = 0f,
    val bassDb: Float = 0f,
    val trebleDb: Float = 0f,
    /** Medios: cuerpo (200-400 Hz) y presencia (2,5 kHz). */
    val midDb: Float = 0f,
    /** Frontera graves/medios. */
    val bassFrequencyHz: Float = 100f,
    /** Frontera medios/agudos. */
    val trebleFrequencyHz: Float = 8000f,
    /**
     * Corte del paso bajo del sub-bajo (Hz). El refuerzo de sub no se limita ya a la primera
     * banda del ecualizador: se aplica como shelf propio hasta esta frecuencia, ajustable.
     */
    val subCutoffHz: Float = 50f,
    /** Intensidad del Bass Enhancement (0-1). */
    val bassEnhancementAmount: Float = 0.5f,
    /** Frecuencia de corte para Bass Enhancement (Hz). */
    val bassCutoffHz: Float = 150f,
    /** Intensidad del Sub-bass generator (0-1). */
    val subBassAmount: Float = 0.3f,
    /** Frecuencia de corte para Sub-bass (Hz). */
    val subBassCutoffHz: Float = 60f,
    /** Bandas paramétricas detalladas para el módulo de tono avanzado. */
    val bands: List<ToneParametricBand> = defaultToneParametricBands().map { band ->
        when (band.id) {
            "sub" -> if (subDb != 0f) band.copy(gainDb = subDb) else band
            "bass" -> if (bassDb != 0f) band.copy(gainDb = bassDb) else band
            "mid" -> if (midDb != 0f) band.copy(gainDb = midDb) else band
            "treble" -> if (trebleDb != 0f) band.copy(gainDb = trebleDb) else band
            else -> band
        }
    }
)

data class StereoControls(
    val balance: Float = 0f,        // -100..100
    val expansion: Float = 1.0f,    // 1.0..2.0
    val mono: Boolean = false,
    val swapChannels: Boolean = false,
    val invertPhase: Boolean = false
)

data class VolumeControls(
    val percent: Float = 100f,
    val linkedToSystem: Boolean = true
)

data class ReverbParams(
    val damping: Float = 0.5f,
    val filter: Float = 0.5f,
    val decay: Float = 0.5f,
    val preDelay: Float = 0.0f,
    val predelayMix: Float = 0.5f,
    val size: Float = 0.5f,
    val mix: Float = 0.25f
)

data class CompressorParams(
    /**
     * Umbral moderado: solo comprime los picos y las partes más fuertes. Un umbral de -28 dB
     * con ratio 4 comprimía toda la música y era la principal causa de la caída de volumen.
     */
    val threshold: Float = -16f,
    val ratio: Float = 2f,
    val attackMs: Float = 10f,
    val releaseMs: Float = 180f,
    /**
     * Ganancia de maquillaje aplicada DESPUÉS de comprimir. Restaura el nivel medio sin
     * aumentar la reducción de ganancia del propio compresor.
     */
    val makeupGain: Float = 2f,
    /** Techo del limitador final en dBFS (≤ 0): ningún pico debe superarlo. */
    val limiterCeiling: Float = -1f
)

/** Cada etapa de la cadena se puede desactivar por separado. */
data class ModuleState(
    val equalizer: Boolean = true,
    val gate: Boolean = false,
    val compressor: Boolean = false,
    val limiter: Boolean = false,
    val reverb: Boolean = false,
    val width: Boolean = false,
    val bassEnhancement: Boolean = false,
    val subBass: Boolean = false,
    val bassMono: Boolean = true
)

/** Puerta de ruido y expansor, aplicados en las bandas del compresor multibanda. */
data class GateParams(
    /** Por debajo de este nivel la señal se atenúa. */
    val thresholdDb: Float = -60f,
    /** 1 = puerta cerrada; valores mayores expansión más agresiva. */
    val ratio: Float = 2f,
    /** Tiempo de cierre (ms). */
    val attackMs: Float = 10f,
    /** Tiempo de apertura (ms). */
    val releaseMs: Float = 100f
)

data class EqualizerState(
    val numBands: Int = 25,
    val gainRangeDb: Float = 12f,
    val preampDb: Float = 0f,
    val bands: List<EqBand> = emptyList(),
    val filters: EqFilters = EqFilters(),
    val tone: ToneControls = ToneControls(),
    val stereo: StereoControls = StereoControls(),
    val volume: VolumeControls = VolumeControls(),
    val reverb: ReverbParams = ReverbParams(),
    val compressor: CompressorParams = CompressorParams(),
    val gate: GateParams = GateParams(),
    val modules: ModuleState = ModuleState(),
    val motorEnabled: Boolean = false,
    val effectsEnabled: Boolean = false,
    /** Comparación A/B: procesa la cadena pero con la curva plana. */
    val bypass: Boolean = false,
    val autoPreamp: Boolean = false,
    val selectedRoute: Int = 0, // 0=speaker, 1=headphones, 2=bluetooth, 3=usb
    val presetName: String = "Plano",
    /** Margen de realce de Graves y Sub-bajo según el perfil de uso activo. */
    val toneBoostMarginDb: Float = 12f,
    /** Protección transitoria del dispositivo conectado; no forma parte del preset del usuario. */
    val outputExtraHeadroomDb: Float = 0f,
    /** Techo acústico transitorio; 0 deja intacto el techo elegido por el usuario. */
    val outputLimiterCeilingDb: Float = 0f
)

/**
 * Limitador manual (interruptor de la cadena) o protección acústica del dispositivo.
 * No depende de Auto-Protección: son causas independientes.
 */
fun EqualizerState.isOutputLimiterEnabled(): Boolean =
    !bypass && (modules.limiter || outputLimiterCeilingDb < 0f)

/**
 * Auto-Protección: arma SIEMPRE el limitador de seguridad, haya o no realce positivo.
 *
 * Antes sólo se activaba cuando `preampDb` o la curva tenían ganancia positiva; con una
 * curva plana o un Preamp a 0 el interruptor no cambiaba nada en el efecto. Ahora el
 * estado es determinista: encendido = limitador armado en todas las cadenas.
 */
fun EqualizerState.isAutoProtectionEnabled(): Boolean = !bypass && autoPreamp

/** Cualquier causa que deba armar el limitador en DynamicsProcessing y en el motor nativo. */
fun EqualizerState.isLimiterEngaged(): Boolean =
    isOutputLimiterEnabled() || isAutoProtectionEnabled()

// ---------------------------------------------------------------------------
// Rangos seguros: la UI y el repositorio usan SIEMPRE estas funciones. Así un
// slider no puede guardar valores imposibles y compile/aplicar recibe datos
// válidos por construcción (dB reales, Hz reales, nunca valores normalizados).
// ---------------------------------------------------------------------------

fun clampPreampDb(db: Float): Float = db.coerceIn(-36f, 36f)
fun clampBandGainDb(db: Float, rangeDb: Float): Float = db.coerceIn(-rangeDb, rangeDb)
fun clampToneDb(db: Float, marginDb: Float): Float = db.coerceIn(-marginDb, marginDb)
fun clampBassCrossHz(hz: Float): Float = hz.coerceIn(40f, 400f)
fun clampTrebleCrossHz(hz: Float): Float = hz.coerceIn(2_000f, 16_000f)
fun clampSubCutoffHz(hz: Float): Float = hz.coerceIn(20f, 100f)
fun clampHpfHz(hz: Float): Float = hz.coerceIn(5f, 500f)
fun clampLpfHz(hz: Float): Float = hz.coerceIn(4_000f, 24_000f)
fun clampShelfDb(db: Float): Float = db.coerceIn(-15f, 15f)
fun clampRatio(ratio: Float): Float = ratio.coerceIn(1f, 20f)
fun clampThresholdDb(db: Float): Float = db.coerceIn(-60f, 0f)
fun clampAttackMs(ms: Float): Float = ms.coerceIn(0.1f, 100f)
fun clampReleaseMs(ms: Float): Float = ms.coerceIn(10f, 1_000f)
fun clampMakeupDb(db: Float): Float = db.coerceIn(-12f, 24f)
fun clampLimiterCeilingDb(db: Float): Float = db.coerceIn(-20f, 0f)
fun clampGateThresholdDb(db: Float): Float = db.coerceIn(-90f, -20f)
fun clampGateRatio(ratio: Float): Float = ratio.coerceIn(1f, 10f)
fun clampReverbMix(mix: Float): Float = mix.coerceIn(0f, 1f)
fun clampStereoExpansion(width: Float): Float = width.coerceIn(0f, 2f)

/** Margen de realce de Graves/Sub que corresponde al perfil de uso elegido. */
fun toneBoostMarginFor(usageProfileKey: String): Float =
    usageProfileByKey(usageProfileKey).toneBoostMarginDb

data class UserPreset(
    val name: String,
    val state: EqualizerState,
    val category: String = "Personalizado",
    val description: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

data class AppTheme(
    val paletteKey: String = "cuadruple_dinamico",
    val accentColor: Int = 0xFF3DA5FF.toInt(),
    val isDark: Boolean = true,
    val followSystem: Boolean = true,
    val highContrast: Boolean = false
)

data class AppSettings(
    val numBands: Int = 25,
    val gainRangeDb: Float = 12f,
    val motorMode: String = "automatic",
    val autoStart: Boolean = false,
    val hapticFeedback: Boolean = true,
    val showValues: Boolean = true,
    val spectrumAnalyzer: String = "off",
    val profilesByOutput: Boolean = true,
    val excludedApps: List<String> = emptyList(),
    /** Si está activo, la app verifica el motor al encenderlo. */
    val autoCheck: Boolean = false,
    /** Perfil de uso elegido por el usuario (ver [UsageProfiles]). */
    val usageProfile: String = "",
    val language: String = "system",
    val theme: AppTheme = AppTheme(),
    /** Modo captura (experimental): captura el audio de otras apps y lo procesa con el motor nativo. */
    val captureMode: Boolean = false,
    /**
     * ID estable de [android.media.AudioDeviceInfo] elegido en Ajustes.
     * 0 = salida predeterminada del sistema. Si el dispositivo ya no está conectado,
     * la preferencia se conserva y el motor usa el fallback del sistema.
     */
    val selectedOutputDeviceId: Int = 0,
    /** Intensidad del cristal líquido (0 = Mate, 100 = Líquido). */
    val glassIntensity: Int = 70,
    /** Iluminación de fondo reactiva al espectro de audio. */
    val reactiveBackdrop: Boolean = true,
    /** Si el usuario completó el recorrido guiado inicial. */
    val hasCompletedTour: Boolean = false
)

/**
 * Rejilla de cortes para un ecualizador gráfico realizable.
 *
 * `DynamicsProcessing` reparte el espectro en bins de FFT (~47 Hz con bloque de 1024 a 48 kHz)
 * y descarta en silencio toda banda cuya rango quede vacío. Por eso la rejilla se define con
 * centros logarítmicos uniformes entre 20 Hz y 20 kHz (25 bandas) y ninguna banda queda muerta.
 */
fun generateEqualizerBands(count: Int, gainRangeDb: Float = 12f): List<EqBand> {
    val bandCount = count.coerceIn(20, 25)
    val centers: List<Float> =
        if (bandCount >= EQUALIZER_BAND_CENTERS_HZ.size) {
            EQUALIZER_BAND_CENTERS_HZ
        } else {
            val low = 20f
            val high = 20000f
            val ratio = Math.pow((high / low).toDouble(), 1.0 / (bandCount - 1).toDouble())
            (0 until bandCount).map { (low * Math.pow(ratio, it.toDouble())).toFloat() }.toList()
        }

    return centers.mapIndexed { index, frequencyHz ->
        EqBand(
            id = index,
            frequencyHz = frequencyHz.coerceIn(20f, 20000f),
            gainDb = 0f,
            q = eqBandQForFrequency(frequencyHz),
            enabled = true
        )
    }
}

/**
 * Frecuencia de sondeo dentro de la banda: el centro audible donde se aplica la ganancia.
 */
fun bandProbeHz(bands: List<EqBand>, index: Int): Float {
    return bands.getOrNull(index)?.frequencyHz ?: 0f
}

/**
 * Centro audible de la banda, el valor que tiene sentido mostrar al usuario y procesar en el DSP.
 * `frequencyHz` ya contiene el centro de la banda (rejilla logarítmica), por lo que el valor se
 * devuelve tal cual: la frecuencia mostrada y la aplicada son exactamente la misma.
 */
fun bandCenterHz(bands: List<EqBand>, index: Int): Float {
    return bands.getOrNull(index)?.frequencyHz ?: 0f
}
