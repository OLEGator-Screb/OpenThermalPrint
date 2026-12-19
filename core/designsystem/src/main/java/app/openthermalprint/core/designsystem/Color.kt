package app.openthermalprint.core.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * Brand palette "Thermal Amber": fallback scheme used when dynamic color
 * (Material You) is unavailable or disabled. Seed color: #FF7A00.
 */
internal val LightColors = lightColorScheme(
    primary = Color(0xFF8F4E00),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDCBF),
    onPrimaryContainer = Color(0xFF2E1500),
    secondary = Color(0xFF745843),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDCC4),
    onSecondaryContainer = Color(0xFF2B1707),
    tertiary = Color(0xFF5E6135),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE3E6AF),
    onTertiaryContainer = Color(0xFF1B1D00),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFFF8F5),
    onBackground = Color(0xFF211A15),
    surface = Color(0xFFFFF8F5),
    onSurface = Color(0xFF211A15),
    surfaceVariant = Color(0xFFF2DFD2),
    onSurfaceVariant = Color(0xFF51443A),
    outline = Color(0xFF837469),
    outlineVariant = Color(0xFFD5C3B6),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF362F2A),
    inverseOnSurface = Color(0xFFFBEEE5),
    inversePrimary = Color(0xFFFFB77A),
    surfaceDim = Color(0xFFE6D7CD),
    surfaceBright = Color(0xFFFFF8F5),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFF2EA),
    surfaceContainer = Color(0xFFFAECE2),
    surfaceContainerHigh = Color(0xFFF4E6DC),
    surfaceContainerHighest = Color(0xFFEEE0D6),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB77A),
    onPrimary = Color(0xFF4C2700),
    primaryContainer = Color(0xFF6D3A00),
    onPrimaryContainer = Color(0xFFFFDCBF),
    secondary = Color(0xFFE3C0A6),
    onSecondary = Color(0xFF422C1A),
    secondaryContainer = Color(0xFF5A422E),
    onSecondaryContainer = Color(0xFFFFDCC4),
    tertiary = Color(0xFFC7CA96),
    onTertiary = Color(0xFF303200),
    tertiaryContainer = Color(0xFF46491D),
    onTertiaryContainer = Color(0xFFE3E6AF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF19120D),
    onBackground = Color(0xFFEEE0D6),
    surface = Color(0xFF19120D),
    onSurface = Color(0xFFEEE0D6),
    surfaceVariant = Color(0xFF51443A),
    onSurfaceVariant = Color(0xFFD5C3B6),
    outline = Color(0xFF9E8E81),
    outlineVariant = Color(0xFF51443A),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFEEE0D6),
    inverseOnSurface = Color(0xFF362F2A),
    inversePrimary = Color(0xFF8F4E00),
    surfaceDim = Color(0xFF19120D),
    surfaceBright = Color(0xFF403731),
    surfaceContainerLowest = Color(0xFF140D08),
    surfaceContainerLow = Color(0xFF211A15),
    surfaceContainer = Color(0xFF261E19),
    surfaceContainerHigh = Color(0xFF302822),
    surfaceContainerHighest = Color(0xFF3B332D),
)

/** Selectable brand accents. [AMBER] is the hand-tuned "Thermal Amber" default. */
enum class AccentColor(val seed: Color) {
    AMBER(Color(0xFFFF7A00)),
    TEAL(Color(0xFF00897B)),
    BLUE(Color(0xFF2F6FED)),
    VIOLET(Color(0xFF7C4DFF)),
    ROSE(Color(0xFFE91E63)),
    GREEN(Color(0xFF2E7D32)),
}

private data class Hsl(val hue: Float, val saturation: Float, val lightness: Float)

private fun Color.toHsl(): Hsl {
    val r = red
    val g = green
    val b = blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val lightness = (max + min) / 2f
    if (max == min) return Hsl(0f, 0f, lightness)
    val delta = max - min
    val saturation = if (lightness > 0.5f) {
        delta / (2f - max - min)
    } else {
        delta / (max + min)
    }
    val hue = when (max) {
        r -> ((g - b) / delta + if (g < b) 6f else 0f)
        g -> ((b - r) / delta + 2f)
        else -> ((r - g) / delta + 4f)
    } * 60f
    return Hsl(hue, saturation, lightness)
}

private fun hslToColor(hue: Float, saturation: Float, lightness: Float): Color {
    val h = (((hue % 360f) + 360f) % 360f) / 360f
    val s = saturation.coerceIn(0f, 1f)
    val l = lightness.coerceIn(0f, 1f)
    if (s == 0f) return Color(l, l, l)

    fun channel(t0: Float, q: Float, p: Float): Float {
        var t = t0
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 1f / 2f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }

    val q = if (l < 0.5f) l * (1 + s) else l + s - l * s
    val p = 2 * l - q
    return Color(
        channel(h + 1f / 3f, q, p),
        channel(h, q, p),
        channel(h - 1f / 3f, q, p),
    )
}

/** Replaces the brand roles of a base scheme with tones derived from [seed]. */
internal fun ColorScheme.withAccent(seed: Color): ColorScheme {
    val dark = background.luminance() < 0.5f
    val hsl = seed.toHsl()
    fun tone(lightness: Float, saturation: Float = hsl.saturation, hueShift: Float = 0f): Color =
        hslToColor(hsl.hue + hueShift, saturation, lightness)

    return if (dark) {
        copy(
            primary = tone(0.80f, 0.60f),
            onPrimary = tone(0.20f, 0.90f),
            primaryContainer = tone(0.34f, 0.70f),
            onPrimaryContainer = tone(0.90f, 0.55f),
            inversePrimary = tone(0.38f, 0.85f),
            secondary = tone(0.80f, 0.30f),
            onSecondary = tone(0.20f, 0.40f),
            secondaryContainer = tone(0.32f, 0.35f),
            onSecondaryContainer = tone(0.90f, 0.30f),
            tertiary = tone(0.82f, 0.40f, 55f),
            onTertiary = tone(0.20f, 0.50f, 55f),
            tertiaryContainer = tone(0.34f, 0.45f, 55f),
            onTertiaryContainer = tone(0.90f, 0.50f, 55f),
        )
    } else {
        copy(
            primary = tone(0.38f, 0.85f),
            onPrimary = Color.White,
            primaryContainer = tone(0.90f, 0.75f),
            onPrimaryContainer = tone(0.16f, 0.90f),
            inversePrimary = tone(0.78f, 0.55f),
            secondary = tone(0.38f, 0.30f),
            onSecondary = Color.White,
            secondaryContainer = tone(0.90f, 0.35f),
            onSecondaryContainer = tone(0.16f, 0.40f),
            tertiary = tone(0.36f, 0.45f, 55f),
            onTertiary = Color.White,
            tertiaryContainer = tone(0.90f, 0.45f, 55f),
            onTertiaryContainer = tone(0.16f, 0.50f, 55f),
        )
    }
}
