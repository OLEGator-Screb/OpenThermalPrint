package app.openthermalprint.core.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Raw persisted settings. The app layer maps values to enums. */
data class RawSettings(
    val theme: String = "SYSTEM",
    val dynamicColor: Boolean = true,
    val haptics: String = "FULL",
    val animation: String = "NORMAL",
    val language: String = LANGUAGE_SYSTEM,
    val accent: String = "AMBER",
    val batteryDisplay: String = "TEXT",
    val wizardCompleted: Boolean = false,
    val autoUpdateCheck: Boolean = true,
    val feedbackPrompt: Boolean = true,
)

const val LANGUAGE_SYSTEM = "system"
const val LANGUAGE_ENGLISH = "en"
const val LANGUAGE_CUSTOM_PREFIX = "custom:"

/**
 * SharedPreferences-backed settings. Synchronous reads are intentional: the activity
 * needs the language before [android.app.Activity.attachBaseContext] returns.
 */
class OpenThermalPrintSettings(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(read())
    val state: StateFlow<RawSettings> = _state.asStateFlow()

    private fun read(): RawSettings = RawSettings(
        theme = prefs.getString(KEY_THEME, "SYSTEM") ?: "SYSTEM",
        dynamicColor = prefs.getBoolean(KEY_DYNAMIC_COLOR, true),
        haptics = prefs.getString(KEY_HAPTICS, "FULL") ?: "FULL",
        animation = prefs.getString(KEY_ANIMATION, "NORMAL") ?: "NORMAL",
        language = prefs.getString(KEY_LANGUAGE, LANGUAGE_SYSTEM) ?: LANGUAGE_SYSTEM,
        accent = prefs.getString(KEY_ACCENT, "AMBER") ?: "AMBER",
        batteryDisplay = prefs.getString(KEY_BATTERY_DISPLAY, "TEXT") ?: "TEXT",
        wizardCompleted = prefs.getBoolean(KEY_WIZARD_COMPLETED, false),
        autoUpdateCheck = prefs.getBoolean(KEY_AUTO_UPDATE_CHECK, true),
        feedbackPrompt = prefs.getBoolean(KEY_FEEDBACK_PROMPT, true),
    )

    fun setTheme(value: String) = update(transform = { it.copy(theme = value) }) {
        putString(KEY_THEME, value)
    }

    fun setDynamicColor(enabled: Boolean) =
        update(transform = { it.copy(dynamicColor = enabled) }) {
            putBoolean(KEY_DYNAMIC_COLOR, enabled)
        }

    fun setHaptics(value: String) = update(transform = { it.copy(haptics = value) }) {
        putString(KEY_HAPTICS, value)
    }

    fun setAnimation(value: String) = update(transform = { it.copy(animation = value) }) {
        putString(KEY_ANIMATION, value)
    }

    fun setLanguage(value: String) = update(transform = { it.copy(language = value) }) {
        putString(KEY_LANGUAGE, value)
    }

    fun setAccent(value: String) = update(transform = { it.copy(accent = value) }) {
        putString(KEY_ACCENT, value)
    }

    fun setBatteryDisplay(value: String) =
        update(transform = { it.copy(batteryDisplay = value) }) {
            putString(KEY_BATTERY_DISPLAY, value)
        }

    fun setWizardCompleted(value: Boolean) =
        update(transform = { it.copy(wizardCompleted = value) }) {
            putBoolean(KEY_WIZARD_COMPLETED, value)
        }

    fun setAutoUpdateCheck(enabled: Boolean) =
        update(transform = { it.copy(autoUpdateCheck = enabled) }) {
            putBoolean(KEY_AUTO_UPDATE_CHECK, enabled)
        }

    fun setFeedbackPrompt(enabled: Boolean) =
        update(transform = { it.copy(feedbackPrompt = enabled) }) {
            putBoolean(KEY_FEEDBACK_PROMPT, enabled)
        }

    private inline fun update(transform: (RawSettings) -> RawSettings, write: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(write).apply()
        _state.update(transform)
    }

    companion object {
        const val PREFS_NAME = "openthermalprint_settings"
        const val KEY_THEME = "theme"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
        const val KEY_HAPTICS = "haptics"
        const val KEY_ANIMATION = "animation"
        const val KEY_LANGUAGE = "language"
        const val KEY_ACCENT = "accent"
        const val KEY_BATTERY_DISPLAY = "battery_display"
        const val KEY_WIZARD_COMPLETED = "wizard_completed"
        const val KEY_AUTO_UPDATE_CHECK = "auto_update_check"
        const val KEY_FEEDBACK_PROMPT = "feedback_prompt"

        fun readLanguage(context: Context): String =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LANGUAGE, LANGUAGE_SYSTEM)
                ?: LANGUAGE_SYSTEM
    }
}
