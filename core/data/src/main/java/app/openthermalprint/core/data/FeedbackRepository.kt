package app.openthermalprint.core.data

import android.content.Context
import android.os.Build
import app.openthermalprint.core.logging.AppLog
import app.openthermalprint.core.logging.FeedbackLog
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

/** The printer model the feedback refers to; it is the only printer data sent. */
data class FeedbackPrompt(
    val printerModel: String,
)

/** Display name used for anonymous feedback; contains no printer name or address. */
fun feedbackPrinterModel(printer: PrinterConfig): String = cleanFeedbackText(
    PrinterModels.fromDriver(printer.driverId)?.name ?: printer.driverId,
    120,
).ifBlank { "unknown" }

private fun cleanFeedbackText(value: String, maxLength: Int): String =
    value.filter { it >= ' ' && it != '\u007f' }.trim().take(maxLength)

/**
 * Tracks the post-print feedback prompt and sends the anonymous answer.
 *
 * The automatic prompt is shown once per newly used printer model after its first finished
 * print, and can also be opened manually from Settings.
 *
 * Nothing is sent without an explicit Yes/No tap. The payload contains the answer, app
 * version and printer model. A negative answer also attaches the recent diagnostic log
 * tail with printer names, addresses, hosts and secret-like values redacted before upload.
 * There is no account, printer name, address, label content or app settings.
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
        explicitNulls = false
    }
    private val lock = Any()

    private val _pending = MutableStateFlow(readPending())
    val pending: StateFlow<FeedbackPrompt?> = _pending.asStateFlow()

    /**
     * Called after a non-cancelled print attempt finishes. Queues the prompt only for the
     * first finished print of a printer model that has not been prompted before.
     */
    fun onPrintFinished(printer: PrinterConfig) {
        if (!settings.state.value.feedbackPrompt) return
        synchronized(lock) {
            val key = modelKey(printer)
            if (key.isBlank() || wasPrompted(key)) return
            if (prefs.getBoolean(KEY_PENDING, false) || _pending.value != null) return
            queuePromptLocked(feedbackPrinterModel(printer), key)
            AppLog.i("Feedback", "first print for model finished; feedback prompt queued")
        }
    }

    /** Opens the prompt from the Settings button, regardless of automatic prompt state. */
    fun requestManual(printer: PrinterConfig?) {
        synchronized(lock) {
            if (prefs.getBoolean(KEY_PENDING, false) || _pending.value != null) return
            val model = printer?.let(::feedbackPrinterModel) ?: "unknown"
            val key = printer?.let(::modelKey)?.takeIf { it.isNotBlank() }
            queuePromptLocked(model, key)
        }
    }

    /** Changes the printer model shown in the pending prompt before the user answers. */
    fun selectPromptModel(model: String) {
        synchronized(lock) {
            if (_pending.value == null) return
            val cleaned = clean(model, 120).ifBlank { return }
            prefs.edit().putString(KEY_MODEL, cleaned).apply()
            _pending.value = FeedbackPrompt(printerModel = cleaned)
        }
    }

    /** Hides the prompt for good (user answered or dismissed it). */
    fun dismissPrompt() {
        synchronized(lock) {
            completePromptLocked()
        }
    }

    /** Sends the user's Yes/No answer (and a redacted log on failure) and clears the prompt. */
    suspend fun submit(worked: Boolean): Result<Unit> {
        val prompt = _pending.value ?: return Result.failure(IllegalStateException("No feedback pending"))
        val (version, build) = appVersion()
        return try {
            withContext(Dispatchers.IO) {
                val log = if (worked) {
                    null
                } else {
                    runCatching { FeedbackLog.build() }
                        .onFailure { AppLog.w("Feedback", "could not build diagnostic log", it) }
                        .getOrNull()
                }
                val payload = buildFeedbackPayload(
                    worked = worked,
                    appVersion = version,
                    appBuild = build,
                    printerModel = prompt.printerModel,
                    log = log,
                )
                send(payload)
            }
            synchronized(lock) { completePromptLocked() }
            AppLog.i("Feedback", if (worked) "feedback sent" else "feedback sent with diagnostic log")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w("Feedback", "feedback send failed", e)
            Result.failure(e)
        }
    }

    private fun queuePromptLocked(model: String, key: String?) {
        val editor = prefs.edit()
            .putBoolean(KEY_PENDING, true)
            .putString(KEY_MODEL, model)
        if (key != null) editor.putString(KEY_MODEL_KEY, key) else editor.remove(KEY_MODEL_KEY)
        editor.apply()
        _pending.value = FeedbackPrompt(printerModel = model)
    }

    private fun completePromptLocked() {
        val key = prefs.getString(KEY_MODEL_KEY, null)
        val editor = prefs.edit()
            .putBoolean(KEY_PENDING, false)
            .remove(KEY_MODEL)
            .remove(KEY_MODEL_KEY)
        if (!key.isNullOrBlank()) {
            val prompted = prefs.getStringSet(KEY_PROMPTED_MODELS, emptySet())
                .orEmpty()
                .toMutableSet()
            prompted.add(key)
            editor.putStringSet(KEY_PROMPTED_MODELS, prompted)
        }
        editor.apply()
        _pending.value = null
    }

    private fun wasPrompted(key: String): Boolean =
        prefs.getStringSet(KEY_PROMPTED_MODELS, emptySet()).orEmpty().contains(key)

    private fun modelKey(printer: PrinterConfig): String =
        clean(printer.driverId, 120).ifBlank { clean(printer.name, 120) }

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
        if (!prefs.getBoolean(KEY_PENDING, false)) return null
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
        const val KEY_PENDING = "prompt_pending"
        const val KEY_MODEL = "printer_model"
        const val KEY_MODEL_KEY = "printer_model_key"
        const val KEY_PROMPTED_MODELS = "prompted_models"
        const val TIMEOUT_MS = 20_000
    }
}
