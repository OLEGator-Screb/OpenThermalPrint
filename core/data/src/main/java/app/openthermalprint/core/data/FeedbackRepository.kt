package app.openthermalprint.core.data

import android.content.Context
import android.os.Build
import app.openthermalprint.core.logging.AppLog
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.PrinterModels
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The printer the first finished print used; it is the only printer data sent. */
data class FeedbackPrompt(
    val printerModel: String,
)

/**
 * Tracks the one-time post-print feedback prompt and sends the anonymous answer.
 *
 * Nothing is sent without an explicit Yes/No tap. The payload contains only the app version,
 * app settings and printer model; there is no account, device ID, printer name, address,
 * label content or diagnostic log.
 */
class FeedbackRepository(
    context: Context,
    private val settings: OpenThermalPrintSettings,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()

    private val _pending = MutableStateFlow(readPending())
    val pending: StateFlow<FeedbackPrompt?> = _pending.asStateFlow()

    /** Called once after the first non-cancelled print attempt finishes. */
    fun onPrintFinished(printer: PrinterConfig) {
        if (!settings.state.value.feedbackPrompt) return
        synchronized(lock) {
            if (prefs.getBoolean(KEY_SHOWN, false) ||
                prefs.getBoolean(KEY_PENDING, false) ||
                _pending.value != null
            ) {
                return
            }
            val model = clean(
                PrinterModels.fromDriver(printer.driverId)?.name ?: printer.driverId,
                120,
            ).ifBlank { "unknown" }
            prefs.edit()
                .putBoolean(KEY_PENDING, true)
                .putString(KEY_MODEL, model)
                .apply()
            _pending.value = FeedbackPrompt(printerModel = model)
            AppLog.i("Feedback", "first print finished; feedback prompt queued")
        }
    }

    /** Hides the prompt for good (user answered or dismissed it, or disabled the prompt). */
    fun dismissPrompt() {
        synchronized(lock) {
            prefs.edit()
                .putBoolean(KEY_PENDING, false)
                .putBoolean(KEY_SHOWN, true)
                .apply()
            _pending.value = null
        }
    }

    /** Sends the user's Yes/No answer and clears the prompt on success. */
    suspend fun submit(worked: Boolean): Result<Unit> {
        val prompt = _pending.value ?: return Result.failure(IllegalStateException("No feedback pending"))
        if (!settings.state.value.feedbackPrompt) {
            return Result.failure(IllegalStateException("Feedback is disabled"))
        }
        val (version, build) = appVersion()
        val payload = buildFeedbackPayload(
            worked = worked,
            appVersion = version,
            appBuild = build,
            printerModel = prompt.printerModel,
            settings = settings.state.value,
        )
        return try {
            withContext(Dispatchers.IO) { send(payload) }
            dismissPrompt()
            AppLog.i("Feedback", "feedback sent")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("Feedback", "feedback send failed", e)
            Result.failure(e)
        }
    }

    private fun send(payload: FeedbackPayload) {
        val body = json.encodeToString(FeedbackPayload.serializer(), payload).toByteArray(Charsets.UTF_8)
        val connection = (URL(AppLinks.FEEDBACK_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "OpenThermalPrint/${payload.appVersion}")
            setFixedLengthStreamingMode(body.size)
        }
        try {
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = runCatching {
                    connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull().orEmpty().trim().take(200)
                throw IOException("Feedback server returned HTTP $code" + if (detail.isNotBlank()) ": $detail" else "")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun readPending(): FeedbackPrompt? {
        if (!prefs.getBoolean(KEY_PENDING, false) || prefs.getBoolean(KEY_SHOWN, false)) return null
        val model = prefs.getString(KEY_MODEL, null).orEmpty()
        if (model.isBlank()) return null
        return FeedbackPrompt(printerModel = model)
    }

    private fun appVersion(): Pair<String, Long> = runCatching {
        val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        val name = info.versionName?.takeIf { it.isNotBlank() } ?: "0"
        val build = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        name to build
    }.getOrDefault("0" to 0L)

    private fun clean(value: String, maxLength: Int): String =
        value.filter { it >= ' ' && it != '\u007f' }.trim().take(maxLength)

    private companion object {
        const val PREFS_NAME = "openthermalprint_feedback"
        const val KEY_SHOWN = "prompt_shown"
        const val KEY_PENDING = "prompt_pending"
        const val KEY_MODEL = "printer_model"
        const val TIMEOUT_MS = 10_000
    }
}
