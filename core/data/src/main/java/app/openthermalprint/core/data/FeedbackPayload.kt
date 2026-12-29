package app.openthermalprint.core.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Minimal anonymous feedback payload. It intentionally contains nothing beyond the app
 * version, the current app settings and the printer model that was used.
 */
@Serializable
data class FeedbackPayload(
    val answer: String,
    @SerialName("app_version") val appVersion: String,
    @SerialName("app_build") val appBuild: Long,
    @SerialName("printer_model") val printerModel: String,
    val settings: FeedbackSettings,
)

@Serializable
data class FeedbackSettings(
    val theme: String,
    @SerialName("dynamic_color") val dynamicColor: Boolean,
    val haptics: String,
    val animation: String,
    val language: String,
    val accent: String,
    @SerialName("battery_display") val batteryDisplay: String,
    @SerialName("auto_update_check") val autoUpdateCheck: Boolean,
)

internal fun buildFeedbackPayload(
    worked: Boolean,
    appVersion: String,
    appBuild: Long,
    printerModel: String,
    settings: RawSettings,
): FeedbackPayload = FeedbackPayload(
    answer = if (worked) "yes" else "no",
    appVersion = cleanFeedbackValue(appVersion, 40).ifBlank { "0" },
    appBuild = appBuild.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()),
    printerModel = cleanFeedbackValue(printerModel, 120).ifBlank { "unknown" },
    settings = FeedbackSettings(
        theme = cleanFeedbackValue(settings.theme, 40).ifBlank { "SYSTEM" },
        dynamicColor = settings.dynamicColor,
        haptics = cleanFeedbackValue(settings.haptics, 40).ifBlank { "FULL" },
        animation = cleanFeedbackValue(settings.animation, 40).ifBlank { "NORMAL" },
        language = cleanFeedbackLanguage(settings.language),
        accent = cleanFeedbackValue(settings.accent, 40).ifBlank { "AMBER" },
        batteryDisplay = cleanFeedbackValue(settings.batteryDisplay, 40).ifBlank { "TEXT" },
        autoUpdateCheck = settings.autoUpdateCheck,
    ),
)

private fun cleanFeedbackLanguage(value: String): String = when {
    value == LANGUAGE_SYSTEM -> "system"
    value == LANGUAGE_ENGLISH -> "en"
    value.startsWith(LANGUAGE_CUSTOM_PREFIX) -> "custom"
    else -> cleanFeedbackValue(value, 20).ifBlank { "system" }
}

private fun cleanFeedbackValue(value: String, maxLength: Int): String =
    value.filter { it >= ' ' && it != '\u007f' }.trim().take(maxLength)
