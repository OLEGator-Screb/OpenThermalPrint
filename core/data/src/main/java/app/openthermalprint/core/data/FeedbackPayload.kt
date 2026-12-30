package app.openthermalprint.core.data

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Minimal anonymous feedback payload. A normal answer contains only the user's answer,
 * the app version and the printer model. When printing failed (`answer == "no"`), a
 * sanitized diagnostic [log] tail may be attached; it is never sent with a positive answer.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class FeedbackPayload(
    val answer: String,
    @SerialName("app_version") val appVersion: String,
    @SerialName("app_build") val appBuild: Long,
    @SerialName("printer_model") val printerModel: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val log: String? = null,
)

internal fun buildFeedbackPayload(
    worked: Boolean,
    appVersion: String,
    appBuild: Long,
    printerModel: String,
    log: String? = null,
): FeedbackPayload = FeedbackPayload(
    answer = if (worked) "yes" else "no",
    appVersion = cleanFeedbackValue(appVersion, 40).ifBlank { "0" },
    appBuild = appBuild.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()),
    printerModel = cleanFeedbackValue(printerModel, 120).ifBlank { "unknown" },
    log = if (worked) null else log?.trim()?.takeIf { it.isNotEmpty() },
)

private fun cleanFeedbackValue(value: String, maxLength: Int): String =
    value.filter { it >= ' ' && it != '\u007f' }.trim().take(maxLength)
