package app.openthermalprint.flashtoyyplplugin

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import app.openthermalprint.plugin.IPluginLogSink
import app.openthermalprint.plugin.IPrinterDriver
import app.openthermalprint.plugin.IPrinterPlugin
import app.openthermalprint.plugin.PluginContract
import java.io.FileInputStream
import java.io.FileOutputStream
import org.json.JSONObject

/**
 * Test plugin that adds YPL v1 protocol profiles for FlashToy / KNAON label printers.
 * The profile paper width selects the print head; the actual raster width is also read
 * from jobJson so 48, 50 and 58 mm heads get matching canvas/print width commands.
 *
 * Diagnostic lines are sent to the host's optional [IPluginLogSink] so they appear in the
 * app's exported log file together with transport and print engine events.
 */
class FlashToyYplPluginService : Service() {

    @Volatile
    private var logSink: IPluginLogSink? = null

    private val binder = object : IPrinterPlugin.Stub() {
        override fun getSdkVersion(): Int = PluginContract.SDK_VERSION

        override fun getDescriptorJson(): String =
            """{"id":"flashtoy_ypl","name":"FlashToy YPL test plugin","version":"1.0.0-test","author":"OpenThermalPrint","description":"Experimental YPL v1 encoder for FlashToy / KNAON label printers (F2, U8, Y50).","drivers":[{"id":"flashtoy_ypl_48","name":"FlashToy YPL · 48 mm (384 dots)","paperWidthDots":384},{"id":"flashtoy_ypl_50","name":"FlashToy YPL · 50 mm (400 dots)","paperWidthDots":400},{"id":"flashtoy_ypl_58","name":"FlashToy YPL · 58 mm (464 dots)","paperWidthDots":464}]}"""

        override fun createDriver(profileId: String): IPrinterDriver? =
            if (profileId in PROFILES) FlashToyYplDriver(profileId) else null

        override fun setLogSink(sink: IPluginLogSink?) {
            logSink = sink
            pluginLog(PluginContract.LOG_LEVEL_INFO, "Service", "FlashToy YPL test plugin log sink connected")
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private fun pluginLog(level: Int, tag: String, message: String) {
        runCatching { logSink?.log(level, tag, message) }
        val fullTag = "OTPP.$tag".take(23)
        when (level) {
            PluginContract.LOG_LEVEL_ERROR -> Log.e(fullTag, message)
            PluginContract.LOG_LEVEL_WARN -> Log.w(fullTag, message)
            PluginContract.LOG_LEVEL_DEBUG -> Log.d(fullTag, message)
            else -> Log.i(fullTag, message)
        }
    }

    private inner class FlashToyYplDriver(private val profileId: String) : IPrinterDriver.Stub() {
        override fun getProfileId(): String = profileId

        override fun encode(
            input: ParcelFileDescriptor,
            output: ParcelFileDescriptor,
            jobJson: String,
        ): Boolean = try {
            val job = JSONObject(jobJson)
            val width = job.getInt("width")
            val height = job.getInt("height")
            val stride = job.getInt("stride")
            val raster = FileInputStream(input.fileDescriptor).use { it.readBytes() }
            val profileWidth = PROFILES[profileId]
            pluginLog(
                PluginContract.LOG_LEVEL_INFO,
                "YplDriver",
                "encode start profile=$profileId profileWidth=$profileWidth dots " +
                    "raster=${width}x${height} stride=$stride raw=${raster.size} B " +
                    "widthMm=${width / 8} job=$jobJson",
            )
            if (profileWidth != null && profileWidth != width) {
                pluginLog(
                    PluginContract.LOG_LEVEL_WARN,
                    "YplDriver",
                    "profile width $profileWidth dots differs from raster width $width dots",
                )
            }
            val startMs = System.currentTimeMillis()
            val stream = YplEncoder.encode(raster, width, height, stride)
            val elapsedMs = System.currentTimeMillis() - startMs
            FileOutputStream(output.fileDescriptor).use { out ->
                out.write(stream)
                out.flush()
            }
            pluginLog(
                PluginContract.LOG_LEVEL_INFO,
                "YplDriver",
                "encode ok profile=$profileId output=${stream.size} B " +
                    "encodeMs=$elapsedMs prefix=${hexPreview(stream, 48)}",
            )
            true
        } catch (error: Throwable) {
            pluginLog(
                PluginContract.LOG_LEVEL_ERROR,
                "YplDriver",
                "encode failed profile=$profileId: ${error.stackTraceToString()}",
            )
            false
        }
    }

    private companion object {
        val PROFILES = mapOf(
            "flashtoy_ypl_48" to 384,
            "flashtoy_ypl_50" to 400,
            "flashtoy_ypl_58" to 464,
        )

        fun hexPreview(bytes: ByteArray, maxBytes: Int): String {
            val shown = bytes.size.coerceAtMost(maxBytes)
            val hex = buildString(shown * 3) {
                for (i in 0 until shown) {
                    if (i > 0) append(' ')
                    val value = bytes[i].toInt() and 0xFF
                    append(HEX[value ushr 4])
                    append(HEX[value and 0x0F])
                }
            }
            return if (bytes.size > shown) "$hex …(+${bytes.size - shown} B)" else hex
        }

        const val HEX = "0123456789ABCDEF"
    }
}
