package app.openthermalprint.core.logging

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Builds a plain-text diagnostic report and hands it to Android's share sheet or a file picker. */
object LogExporter {

    const val MIME_TYPE = "text/plain"
    private const val EXPORT_DIR_NAME = "log_exports"
    private const val PROVIDER_SUFFIX = ".logprovider"

    fun exportFileName(now: Long = System.currentTimeMillis()): String =
        "openthermalprint-logs-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(now))}.txt"

    fun buildReport(context: Context): String = buildString {
        appendLine("OpenThermalPrint diagnostic logs")
        appendLine("Generated: ${formatTimestamp(System.currentTimeMillis())}")
        appendLine(appMetadata(context))
        appendLine("Log file: ${AppLog.logDirectory()?.absolutePath ?: "<not initialized>"}")
        appendLine("===== LOG START =====")
        val body = AppLog.readAll()
        append(if (body.isBlank()) "<no log entries yet>\n" else body)
        if (!body.endsWith('\n')) appendLine()
        appendLine("===== LOG END =====")
    }

    /** Writes the report into app cache and returns the file. */
    fun createExportFile(context: Context, now: Long = System.currentTimeMillis()): File {
        val dir = File(context.cacheDir, EXPORT_DIR_NAME).apply { mkdirs() }
        val file = File(dir, exportFileName(now))
        file.writeText(buildReport(context))
        return file
    }

    /** Saves the report to a user-picked document URI. */
    fun writeReportTo(context: Context, uri: Uri) {
        val text = buildReport(context)
        context.contentResolver.openOutputStream(uri)?.use { output ->
            output.write(text.toByteArray(Charsets.UTF_8))
            output.flush()
        } ?: error("Cannot open the destination file")
    }

    /** Share intent with the report attached via FileProvider. */
    fun createShareIntent(context: Context): Intent {
        val file = createExportFile(context)
        val uri = FileProvider.getUriForFile(context, context.packageName + PROVIDER_SUFFIX, file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = MIME_TYPE
            putExtra(Intent.EXTRA_SUBJECT, "OpenThermalPrint logs")
            putExtra(Intent.EXTRA_TEXT, "OpenThermalPrint diagnostic logs attached.")
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("OpenThermalPrint logs", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, "Share logs")
    }

    fun appMetadata(context: Context): String {
        val appContext = context.applicationContext
        val packageInfo = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        }.getOrNull()
        val label = runCatching {
            appContext.packageManager.getApplicationLabel(appContext.applicationInfo).toString()
        }.getOrDefault("OpenThermalPrint")
        val versionName = packageInfo?.versionName ?: "?"
        val versionCode = packageInfo?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L
        return buildString {
            appendLine("App: $label $versionName (build $versionCode)")
            appendLine("Package: ${appContext.packageName}")
            appendLine(
                "Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}); " +
                    "ABIs=${Build.SUPPORTED_ABIS.joinToString(",")}",
            )
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Locale: ${Locale.getDefault()}; timezone=${TimeZone.getDefault().id}")
        }.trimEnd()
    }

    private fun formatTimestamp(now: Long): String {
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US)
        return format.format(Date(now))
    }
}
