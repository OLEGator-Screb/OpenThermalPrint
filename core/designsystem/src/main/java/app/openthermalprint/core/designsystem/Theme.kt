package app.openthermalprint.core.designsystem

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** User preference for light/dark appearance. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Resolves [ThemeMode] against the current system setting. */
@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/**
 * OpenThermalPrint Material 3 theme.
 *
 * @param dynamicColor Material You wallpaper colors on Android 12+; falls back to
 *   the "Thermal Amber" brand palette when disabled or unavailable.
 */
@Composable
fun OpenThermalPrintTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    accent: AccentColor = AccentColor.AMBER,
    content: @Composable () -> Unit,
) {
    val dark = themeMode.isDark()
    val context = LocalContext.current
    // Building a dynamic scheme reads the wallpaper palette and is expensive; it must not run
    // on every recomposition of the theme scope (which happens on every navigation/state change).
    val colorScheme = remember(dark, dynamicColor, accent, context) {
        when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            accent == AccentColor.AMBER ->
                if (dark) DarkColors else LightColors
            else ->
                (if (dark) DarkColors else LightColors).withAccent(accent.seed)
        }
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = OpenThermalPrintTypography,
        shapes = OpenThermalPrintShapes,
        content = content,
    )
}
