package app.openthermalprint.data

import app.openthermalprint.core.data.LANGUAGE_SYSTEM
import app.openthermalprint.core.data.RawSettings
import app.openthermalprint.core.model.BatteryDisplay
import app.openthermalprint.core.designsystem.AccentColor
import app.openthermalprint.core.designsystem.AnimationSpeed
import app.openthermalprint.core.designsystem.ThemeMode
import app.openthermalprint.core.haptics.HapticIntensity

/** Settings ready for the UI: enums instead of persisted names. */
data class UiSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val hapticsIntensity: HapticIntensity = HapticIntensity.FULL,
    val animationSpeed: AnimationSpeed = AnimationSpeed.NORMAL,
    val language: String = LANGUAGE_SYSTEM,
    val accent: AccentColor = AccentColor.AMBER,
    val batteryDisplay: BatteryDisplay = BatteryDisplay.TEXT,
    val wizardCompleted: Boolean = false,
    val autoUpdateCheck: Boolean = true,
    val feedbackPrompt: Boolean = true,
)

fun RawSettings.toUiSettings(): UiSettings = UiSettings(
    themeMode = ThemeMode.entries.firstOrNull { it.name == theme } ?: ThemeMode.SYSTEM,
    dynamicColor = dynamicColor,
    hapticsIntensity = HapticIntensity.entries.firstOrNull { it.name == haptics } ?: HapticIntensity.FULL,
    animationSpeed = AnimationSpeed.entries.firstOrNull { it.name == animation } ?: AnimationSpeed.NORMAL,
    language = language,
    accent = AccentColor.entries.firstOrNull { it.name == accent } ?: AccentColor.AMBER,
    batteryDisplay = BatteryDisplay.entries.firstOrNull { it.name == batteryDisplay }
        ?: BatteryDisplay.TEXT,
    wizardCompleted = wizardCompleted,
    autoUpdateCheck = autoUpdateCheck,
    feedbackPrompt = feedbackPrompt,
)
