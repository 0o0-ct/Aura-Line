package com.auraline.core.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.auraline.core.ui.R
import kotlin.math.pow

/** Barlow bundled font family para encabezados expresivos y cuerpo legible. */
val AuraDisplayFontFamily = FontFamily(
    Font(R.font.barlow_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_bold, FontWeight.Bold)
)

val AuraBodyFontFamily = FontFamily(
    Font(R.font.barlow_regular, FontWeight.Normal),
    Font(R.font.barlow_medium, FontWeight.Medium),
    Font(R.font.barlow_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_bold, FontWeight.Bold)
)

/** Alias retrocompatible sin DotGothic16. */
val AuraFontFamily = AuraBodyFontFamily

/** Tipografía monoespaciada tabular para todos los valores dB / Hz / ms. */
val AuraMonoFontFamily = FontFamily.Monospace

private const val TabularFigures = "tnum"

val AuraMonoNumericStyle = TextStyle(
    fontFamily = AuraMonoFontFamily,
    fontFeatureSettings = TabularFigures
)

private fun Color.calcLuminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

private fun srgbToLinear(channel: Float): Float {
    val c = channel.coerceIn(0f, 1f)
    return if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
}

/** Luminancia relativa WCAG 2.1. */
private fun Color.relativeLuminance(): Float =
    0.2126f * srgbToLinear(red) + 0.7152f * srgbToLinear(green) + 0.0722f * srgbToLinear(blue)

/** Ratio de contraste WCAG entre dos colores opacos. */
fun contrastRatio(a: Color, b: Color): Float {
    val la = a.relativeLuminance()
    val lb = b.relativeLuminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/** Color de texto óptimo (negro o blanco) sobre cualquier fondo opaco. */
fun readableOn(background: Color): Color =
    if (contrastRatio(Color.White, background) >= contrastRatio(Color.Black, background)) {
        Color.White
    } else {
        Color.Black
    }

/**
 * Ajusta un candidato para alcanzar contraste WCAG AA (>= 4.5:1) frente a todas las superficies.
 */
private fun readableTextOn(candidate: Color, backgrounds: List<Color>): Color {
    fun isReadable(c: Color) = backgrounds.all { contrastRatio(c, it) >= 4.5f }
    if (isReadable(candidate)) return candidate

    val averageLuminance = backgrounds.map { it.relativeLuminance() }.average().toFloat()
    val target = if (averageLuminance < 0.5f) Color.White else Color.Black
    var ratio = 0.05f
    while (ratio <= 1.0f) {
        val adjusted = blendColors(candidate, target, ratio).copy(alpha = 1f)
        if (isReadable(adjusted)) return adjusted
        ratio += 0.05f
    }
    return listOf(Color.White, Color.Black).maxByOrNull { c ->
        backgrounds.minOf { contrastRatio(c, it) }
    } ?: Color.White
}

private fun blendColors(c1: Color, c2: Color, ratio: Float): Color {
    val inv = 1f - ratio
    return Color(
        red = c1.red * inv + c2.red * ratio,
        green = c1.green * inv + c2.green * ratio,
        blue = c1.blue * inv + c2.blue * ratio,
        alpha = c1.alpha * inv + c2.alpha * ratio
    )
}

@Immutable
data class AuraPalette(
    val key: String,
    val label: String,
    val bg: Color,
    val surface: Color,
    val a1: Color,
    val a2: Color,
    val a3: Color,
    val a4: Color
) {
    val colors: List<Color> get() = listOf(a1, a2, a3, a4)
    val rawColors: List<Color> get() = colors
    val accent: Color get() = a1
}

/**
 * 10 paletas expresivas con superficies neutras y 4 acentos diferenciados (A1..A4):
 * A1 = Ahora, A2 = Ajustar, A3 = Sonido, A4 = Perfiles.
 */
val AuraPalettes = listOf(
    AuraPalette(
        key = "cuadruple_dinamico",
        label = "Cuádruple Dinámico",
        bg = Color(0xFF080B10),
        surface = Color(0xFF131922),
        a1 = Color(0xFF3DA5FF),
        a2 = Color(0xFFF43F8E),
        a3 = Color(0xFFFFCC33),
        a4 = Color(0xFF10D48E)
    ),
    AuraPalette(
        key = "frambuesa",
        label = "Frambuesa",
        bg = Color(0xFF0B0812),
        surface = Color(0xFF171224),
        a1 = Color(0xFF9C6BFF),
        a2 = Color(0xFFFF5CA8),
        a3 = Color(0xFFFF857D),
        a4 = Color(0xFFFFC482)
    ),
    AuraPalette(
        key = "ambar_dorado",
        label = "Ámbar Dorado",
        bg = Color(0xFF0A0912),
        surface = Color(0xFF161423),
        a1 = Color(0xFF8E7BFF),
        a2 = Color(0xFFEA66BE),
        a3 = Color(0xFFFF8A65),
        a4 = Color(0xFFFFD154)
    ),
    AuraPalette(
        key = "sol_poniente",
        label = "Sol Poniente",
        bg = Color(0xFF070C12),
        surface = Color(0xFF111B27),
        a1 = Color(0xFF38BDF8),
        a2 = Color(0xFFFFB703),
        a3 = Color(0xFFFB8500),
        a4 = Color(0xFF8ECAE6)
    ),
    AuraPalette(
        key = "azul_electrico",
        label = "Azul Eléctrico",
        bg = Color(0xFF070B16),
        surface = Color(0xFF11192E),
        a1 = Color(0xFF56E1E9),
        a2 = Color(0xFF7B78FF),
        a3 = Color(0xFFC471FF),
        a4 = Color(0xFF4DA3FF)
    ),
    AuraPalette(
        key = "bruma_magenta",
        label = "Bruma Magenta",
        bg = Color(0xFF080E10),
        surface = Color(0xFF121D21),
        a1 = Color(0xFF3CC7D6),
        a2 = Color(0xFFF49BD5),
        a3 = Color(0xFF6EE7B7),
        a4 = Color(0xFFF1BFE2)
    ),
    AuraPalette(
        key = "esmeralda_menta",
        label = "Esmeralda Menta",
        bg = Color(0xFF07100E),
        surface = Color(0xFF111E1B),
        a1 = Color(0xFF4DD4AC),
        a2 = Color(0xFF81D47E),
        a3 = Color(0xFFF5E9B8),
        a4 = Color(0xFF38BDF8)
    ),
    AuraPalette(
        key = "lima_electrica",
        label = "Lima Eléctrica",
        bg = Color(0xFF08100A),
        surface = Color(0xFF121D15),
        a1 = Color(0xFF34D399),
        a2 = Color(0xFFA3E635),
        a3 = Color(0xFFD9F99D),
        a4 = Color(0xFF2DD4BF)
    ),
    AuraPalette(
        key = "brisa_marina",
        label = "Brisa Marina",
        bg = Color(0xFF080D12),
        surface = Color(0xFF121B24),
        a1 = Color(0xFF7DD3FC),
        a2 = Color(0xFF2DD4BF),
        a3 = Color(0xFF98FF98),
        a4 = Color(0xFFB39DDB)
    ),
    AuraPalette(
        key = "rosa_pastel",
        label = "Rosa Pastel",
        bg = Color(0xFF0C0A12),
        surface = Color(0xFF191524),
        a1 = Color(0xFF97CBFB),
        a2 = Color(0xFFFF8AB8),
        a3 = Color(0xFFFFC2D9),
        a4 = Color(0xFFC2E1FD)
    )
)

private val LegacyPaletteAliases: Map<String, String> = mapOf(
    "" to "cuadruple_dinamico",
    "aura" to "cuadruple_dinamico",
    "p1" to "brisa_marina",
    "p2" to "brisa_marina",
    "p3" to "frambuesa",
    "p4" to "esmeralda_menta",
    "p5" to "esmeralda_menta",
    "p6" to "azul_electrico",
    "p7" to "frambuesa",
    "p8" to "bruma_magenta",
    "p9" to "bruma_magenta",
    "p10" to "brisa_marina",
    "p11" to "azul_electrico",
    "p12" to "bruma_magenta",
    "p13" to "lima_electrica",
    "p14" to "azul_electrico",
    "p15" to "ambar_dorado",
    "p16" to "sol_poniente",
    "p17" to "esmeralda_menta",
    "p18" to "frambuesa",
    "p19" to "lima_electrica",
    "p20" to "azul_electrico",
    "p21" to "rosa_pastel",
    "p22" to "rosa_pastel",
    "p23" to "bruma_magenta",
    "p24" to "rosa_pastel",
    "p25" to "brisa_marina",
    "p26" to "azul_electrico",
    "p27" to "azul_electrico",
    "p28" to "cuadruple_dinamico",
    "p29" to "bruma_magenta",
    "p30" to "brisa_marina"
)

fun paletteFor(key: String): AuraPalette {
    val trimmed = key.trim().lowercase()
    AuraPalettes.firstOrNull { it.key == trimmed }?.let { return it }
    val normalized = if (trimmed.all { it.isDigit() } && trimmed.isNotEmpty()) "p$trimmed" else trimmed
    LegacyPaletteAliases[normalized]?.let { mapped ->
        AuraPalettes.firstOrNull { it.key == mapped }?.let { return it }
    }
    return AuraPalettes.firstOrNull { it.label.lowercase().contains(trimmed) } ?: AuraPalettes.first()
}

@Immutable
data class AuraColors(
    val accent: Color,
    val onAccent: Color = readableOn(accent),
    val a1: Color = accent,
    val a2: Color = accent,
    val a3: Color = accent,
    val a4: Color = accent,
    val a1Text: Color = accent,
    val a2Text: Color = accent,
    val a3Text: Color = accent,
    val a4Text: Color = accent,
    val onA1: Color = readableOn(a1),
    val onA2: Color = readableOn(a2),
    val onA3: Color = readableOn(a3),
    val onA4: Color = readableOn(a4),
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceSunken: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val positive: Color,
    val warning: Color,
    val danger: Color,
    val glassSurfaceStart: Color,
    val glassSurfaceEnd: Color,
    val glassBorderTop: Color,
    val glassBorderBottom: Color,
    val neumorphicCavity: Color,
    val neumorphicHighlight: Color,
    val neumorphicShadow: Color,
    val ambientGlow: Color = accent.copy(alpha = 0.22f)
) {
    val auraLineStops: List<Color> get() = listOf(a1, a2, a3, a4)
    val auraLineBrush: Brush get() = Brush.linearGradient(auraLineStops)

    fun accentForSection(index: Int): Color = when (index) {
        0 -> a1
        1 -> a2
        2 -> a3
        else -> a4
    }

    fun textAccentForSection(index: Int): Color = when (index) {
        0 -> a1Text
        1 -> a2Text
        2 -> a3Text
        else -> a4Text
    }

    fun bandAccent(frequencyHz: Float): Color = when {
        frequencyHz < 60f -> a3
        frequencyHz < 250f -> a1
        frequencyHz < 4_000f -> a2
        else -> a4
    }
}

fun buildMonochromaticTheme(palette: AuraPalette, activeSectionIndex: Int = 0): AuraColors {
    val background = palette.bg
    val surface = palette.surface
    val surfaceElevated = blendColors(surface, Color(0xFF283344), 0.34f)
    val surfaceSunken = blendColors(background, Color(0xFF030508), 0.62f)
    val surfaces = listOf(background, surface, surfaceElevated, surfaceSunken)

    // Near-white texto tintado suavemente con A1 de la paleta
    val textPrimary = readableTextOn(blendColors(palette.a1, Color(0xFFF6F9FD), 0.86f), surfaces)
    val textSecondary = readableTextOn(
        blendColors(palette.a1, Color(0xFFA7B7CB), 0.85f),
        listOf(background, surface, surfaceElevated)
    )

    val a1Text = readableTextOn(palette.a1, surfaces)
    val a2Text = readableTextOn(palette.a2, surfaces)
    val a3Text = readableTextOn(palette.a3, surfaces)
    val a4Text = readableTextOn(palette.a4, surfaces)

    val sectionAccent = when (activeSectionIndex) {
        0 -> palette.a1
        1 -> palette.a2
        2 -> palette.a3
        else -> palette.a4
    }

    val glassStart = blendColors(surface, sectionAccent, 0.10f).copy(alpha = 0.86f)
    val glassEnd = blendColors(background, surface, 0.45f).copy(alpha = 0.78f)

    return AuraColors(
        accent = sectionAccent,
        onAccent = readableOn(sectionAccent),
        a1 = palette.a1,
        a2 = palette.a2,
        a3 = palette.a3,
        a4 = palette.a4,
        a1Text = a1Text,
        a2Text = a2Text,
        a3Text = a3Text,
        a4Text = a4Text,
        onA1 = readableOn(palette.a1),
        onA2 = readableOn(palette.a2),
        onA3 = readableOn(palette.a3),
        onA4 = readableOn(palette.a4),
        background = background,
        surface = surface,
        surfaceElevated = surfaceElevated,
        surfaceSunken = surfaceSunken,
        outline = Color(0x33D4E4F7),
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        positive = Color(0xFF34D399),
        warning = Color(0xFFFBBF24),
        danger = Color(0xFFF87171),
        glassSurfaceStart = glassStart,
        glassSurfaceEnd = glassEnd,
        glassBorderTop = Color.White.copy(alpha = 0.34f),
        glassBorderBottom = Color.White.copy(alpha = 0.07f),
        neumorphicCavity = surfaceSunken,
        neumorphicHighlight = Color.White.copy(alpha = 0.14f),
        neumorphicShadow = Color(0xFF000000).copy(alpha = 0.84f),
        ambientGlow = sectionAccent.copy(alpha = 0.28f)
    )
}

val LocalAuraColors = staticCompositionLocalOf { buildMonochromaticTheme(AuraPalettes.first()) }
val LocalSectionAccent = staticCompositionLocalOf { AuraPalettes.first().a1 }
val LocalGlassIntensity = staticCompositionLocalOf { 70 }
val LocalReduceTransparency = staticCompositionLocalOf { false }

object AuraTheme {
    val colors: AuraColors
        @Composable get() = LocalAuraColors.current
}

private val SystemTypography = Typography()
private val AuraTypography = Typography(
    displayLarge = SystemTypography.displayLarge.copy(fontFamily = AuraDisplayFontFamily, fontWeight = FontWeight.Bold),
    displayMedium = SystemTypography.displayMedium.copy(fontFamily = AuraDisplayFontFamily, fontWeight = FontWeight.Bold),
    displaySmall = SystemTypography.displaySmall.copy(fontFamily = AuraDisplayFontFamily, fontWeight = FontWeight.Bold),
    headlineLarge = SystemTypography.headlineLarge.copy(fontFamily = AuraDisplayFontFamily, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(
        fontFamily = AuraDisplayFontFamily,
        fontSize = 26.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.6).sp,
        fontFeatureSettings = TabularFigures
    ),
    headlineSmall = SystemTypography.headlineSmall.copy(fontFamily = AuraDisplayFontFamily, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(
        fontFamily = AuraDisplayFontFamily,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        fontFeatureSettings = TabularFigures
    ),
    titleSmall = SystemTypography.titleSmall.copy(fontFamily = AuraBodyFontFamily, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(
        fontFamily = AuraDisplayFontFamily,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp,
        fontFeatureSettings = TabularFigures
    ),
    bodyLarge = TextStyle(
        fontFamily = AuraBodyFontFamily,
        fontSize = 16.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = (-0.1).sp,
        fontFeatureSettings = TabularFigures
    ),
    bodyMedium = TextStyle(
        fontFamily = AuraBodyFontFamily,
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = (-0.1).sp,
        fontFeatureSettings = TabularFigures
    ),
    bodySmall = TextStyle(
        fontFamily = AuraBodyFontFamily,
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
        fontFeatureSettings = TabularFigures
    ),
    labelLarge = TextStyle(
        fontFamily = AuraBodyFontFamily,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        fontFeatureSettings = TabularFigures
    ),
    labelMedium = TextStyle(
        fontFamily = AuraBodyFontFamily,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.4.sp,
        fontFeatureSettings = TabularFigures
    ),
    labelSmall = TextStyle(
        fontFamily = AuraBodyFontFamily,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        fontFeatureSettings = TabularFigures
    )
)

@Composable
fun AuraLineTheme(
    accentColor: Color = AuraPalettes.first().accent,
    paletteKey: String = "",
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    sectionIndex: Int = 0,
    glassIntensity: Int = 70,
    reduceTransparency: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val palette = paletteFor(paletteKey)
    val baseColors = buildMonochromaticTheme(palette, activeSectionIndex = sectionIndex)
    val animatedSectionAccent by animateColorAsState(
        targetValue = baseColors.accentForSection(sectionIndex),
        animationSpec = tween(durationMillis = 280),
        label = "sectionAccent"
    )
    val colors = baseColors.copy(
        accent = animatedSectionAccent,
        onAccent = readableOn(animatedSectionAccent),
        ambientGlow = animatedSectionAccent.copy(alpha = 0.28f)
    )

    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = blendColors(colors.accent, colors.surface, 0.35f),
            onPrimaryContainer = colors.textPrimary,
            secondary = colors.a2,
            onSecondary = colors.onA2,
            tertiary = colors.a3,
            onTertiary = colors.onA3,
            secondaryContainer = colors.surfaceElevated,
            onSecondaryContainer = colors.textPrimary,
            background = colors.background,
            onBackground = colors.textPrimary,
            surface = colors.surface,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceElevated,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.outline,
            outlineVariant = colors.outline.copy(alpha = 0.5f),
            error = colors.danger
        )
        else -> lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = blendColors(colors.accent, Color.White, 0.8f),
            onPrimaryContainer = Color.Black,
            secondary = colors.a2,
            onSecondary = colors.onA2,
            tertiary = colors.a3,
            onTertiary = colors.onA3,
            background = Color(0xFFFCFDFD),
            onBackground = Color(0xFF1A1C1E),
            surface = Color(0xFFFDF8F8),
            onSurface = Color(0xFF1A1C1E),
            surfaceVariant = Color(0xFFE7E0EC),
            onSurfaceVariant = Color(0xFF49454F),
            outline = Color(0xFF79747E),
            outlineVariant = Color(0xFFCAC4D0),
            error = Color(0xFFBA1A1A)
        )
    }

    CompositionLocalProvider(
        LocalAuraColors provides colors,
        LocalSectionAccent provides animatedSectionAccent,
        LocalGlassIntensity provides glassIntensity.coerceIn(0, 100),
        LocalReduceTransparency provides reduceTransparency
    ) {
        MaterialTheme(colorScheme = scheme, typography = AuraTypography, content = content)
    }
}