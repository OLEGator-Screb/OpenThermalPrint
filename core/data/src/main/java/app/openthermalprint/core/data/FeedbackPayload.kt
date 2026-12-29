package app.openthermalprint.core.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Minimal anonymous feedback payload. It intentionally contains nothing beyond the
 * user's answer, the app version and the printer model that was used.
 */
@Serializable
data class FeedbackPayload(
    val answer: String,
    @SerialName("app_version") val appVersion: String,
    @SerialName("app_build") val appBuild: Long,
    @SerialName("printer_model") val printerModel: String,
)

internal fun buildFeedbackPayload(
    worked: Boolean,
    appVersion: String,
    appBuild: Long,
    printerModel: String,
): FeedbackPayload = FeedbackPayload(
    answer = if (worked) "yes" else "no",
    appVersion = cleanFeedbackValue(appVersion, 40).ifBlank { "0" },
    appBuild = appBuild.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()),
    printerModel = cleanFeedbackValue(printerModel, 120).ifBlank { "unknown" },
)

private fun cleanFeedbackValue(value: String, maxLength: Int): String =
    value.filter { it >= ' ' && it != '\u007f' }.trim().take(maxLength)
