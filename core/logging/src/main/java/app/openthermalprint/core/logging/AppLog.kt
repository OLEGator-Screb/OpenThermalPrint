package app.openthermalprint.core.logging

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Persistent diagnostic log shared by the app, transports and APK plugins.
 *
 * Lines are appended to `filesDir/logs/app.log` (rotated at [MAX_LOG_BYTES], keeping
 * [MAX_ARCHIVES] old files) and mirrored to Logcat under the `OTP` tag. File writes are
 * synchronous and thread-safe; keep high-frequency transport loops logged as summaries.
 */
object AppLog {

    enum class Level(val code: String) {
        DEBUG("D"),
        INFO("I"),
        WARN("W"),
        ERROR("E"),
    }

    private const val LOG_DIR_NAME = "logs"
    private const val LOG_FILE_NAME = "app.log"
    private const val MAX_LOG_BYTES = 512 * 1024L
    private const val MAX_ARCHIVES = 2
    private const val MAX_RECENT_ENTRIES = 400
    private const val MAX_MESSAGE_CHARS = 16_000

    private val lock = Any()
    private val timestampFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }

    private var logDir: File? = null
    private var versionInfo: String = ""
    private val recent = ArrayDeque<String>()

    /** Initializes persistent storage. Safe to call more than once. */
    fun init(context: Context, version: String = "") {
        synchronized(lock) {
            val dir = File(context.applicationContext.filesDir, LOG_DIR_NAME)
            if (!dir.exists()) runCatching { dir.mkdirs() }
            logDir = dir.takeIf { it.isDirectory }
            if (version.isNotBlank()) versionInfo = version
        }
    }

    fun isInitialized(): Boolean = synchronized(lock) { logDir != null }

    fun debug(tag: String, message: String) = log(Level.DEBUG, tag, message)

    fun info(tag: String, message: String) = log(Level.INFO, tag, message)

    fun warn(tag: String, message: String, error: Throwable? = null) =
        log(Level.WARN, tag, message, error)

    fun error(tag: String, message: String, error: Throwable? = null) =
        log(Level.ERROR, tag, message, error)

    /** Short aliases used throughout the print pipeline. */
    fun d(tag: String, message: String) = debug(tag, message)

    fun i(tag: String, message: String) = info(tag, message)

    fun w(tag: String, message: String, error: Throwable? = null) = warn(tag, message, error)

    fun e(tag: String, message: String, error: Throwable? = null) = error(tag, message, error)

    fun log(level: Level, tag: String, message: String, error: Throwable? = null) {
        val safeTag = tag.ifBlank { "App" }.replace('\n', ' ').take(64)
        val safeMessage = message.replace("\r\n", "\n").replace('\r', '\n').take(MAX_MESSAGE_CHARS)
        val line = buildString {
            append(currentTimestamp())
            append(' ')
            append(level.code)
            append('/')
            append(safeTag)
            append(": ")
            append(safeMessage)
            if (error != null) {
                append('\n')
                append(Log.getStackTraceString(error).trimEnd())
            }
        }
        val bytes = (line + "\n").toByteArray(Charsets.UTF_8)

        synchronized(lock) {
            recent.addLast(line)
            while (recent.size > MAX_RECENT_ENTRIES) recent.removeFirst()
            val dir = logDir
            if (dir != null) writeLocked(dir, bytes)
        }

        val logcatTag = "OTP/$safeTag".take(23)
        when (level) {
            Level.DEBUG -> if (error == null) Log.d(logcatTag, safeMessage) else Log.d(logcatTag, safeMessage, error)
            Level.INFO -> if (error == null) Log.i(logcatTag, safeMessage) else Log.i(logcatTag, safeMessage, error)
            Level.WARN -> if (error == null) Log.w(logcatTag, safeMessage) else Log.w(logcatTag, safeMessage, error)
            Level.ERROR -> if (error == null) Log.e(logcatTag, safeMessage) else Log.e(logcatTag, safeMessage, error)
        }
    }

    /** Appends a log line forwarded by an APK plugin (0=debug, 1=info, 2=warn, 3=error). */
    fun plugin(packageName: String, level: Int, tag: String?, message: String?) {
        val mapped = when (level) {
            0 -> Level.DEBUG
            2 -> Level.WARN
            3 -> Level.ERROR
            else -> Level.INFO
        }
        val pluginTag = "Plugin/${packageName.ifBlank { "unknown" }}/${tag.orEmpty().ifBlank { "Log" }}"
        log(mapped, pluginTag, message.orEmpty())
    }

    /** Full log history in chronological order (oldest archive first). */
    fun readAll(): String = synchronized(lock) {
        val dir = logDir ?: return ""
        val out = StringBuilder()
        for (index in MAX_ARCHIVES downTo 1) {
            val archive = File(dir, "$LOG_FILE_NAME.$index")
            if (archive.isFile) runCatching { out.append(archive.readText()) }
        }
        val current = File(dir, LOG_FILE_NAME)
        if (current.isFile) runCatching { out.append(current.readText()) }
        out.toString()
    }

    /** Last [limit] text lines from archives + current file, for the in-app log viewer. */
    fun readTail(limit: Int = 500): List<String> {
        val all = readAll()
        if (all.isEmpty()) return emptyList()
        val lines = all.lines()
        return if (lines.size <= limit) lines else lines.takeLast(limit)
    }

    /** Session-local recent entries (including entries from before [init] in tests). */
    fun recentEntries(limit: Int = MAX_RECENT_ENTRIES): List<String> = synchronized(lock) {
        if (recent.size <= limit) recent.toList() else recent.toList().takeLast(limit)
    }

    fun clear() = synchronized(lock) {
        recent.clear()
        val dir = logDir ?: return
        runCatching { File(dir, LOG_FILE_NAME).delete() }
        for (index in 1..MAX_ARCHIVES) {
            runCatching { File(dir, "$LOG_FILE_NAME.$index").delete() }
        }
    }

    fun logFile(): File? = synchronized(lock) {
        logDir?.let { File(it, LOG_FILE_NAME) }
    }

    fun logDirectory(): File? = synchronized(lock) { logDir }

    private fun writeLocked(dir: File, bytes: ByteArray) {
        val file = File(dir, LOG_FILE_NAME)
        if (file.length() + bytes.size > MAX_LOG_BYTES) rotateLocked(dir)
        try {
            FileOutputStream(file, true).use { out ->
                out.write(bytes)
                out.flush()
            }
        } catch (_: IOException) {
            // Logging must never break printing or the UI.
        }
    }

    private fun rotateLocked(dir: File) {
        for (index in MAX_ARCHIVES downTo 2) {
            val source = File(dir, "$LOG_FILE_NAME.${index - 1}")
            val target = File(dir, "$LOG_FILE_NAME.$index")
            if (source.isFile) {
                runCatching { target.delete() }
                runCatching { source.renameTo(target) }
            }
        }
        val current = File(dir, LOG_FILE_NAME)
        if (current.isFile) {
            val first = File(dir, "$LOG_FILE_NAME.1")
            runCatching { first.delete() }
            runCatching { current.renameTo(first) }
        }
    }

    private fun currentTimestamp(): String =
        timestampFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
}
