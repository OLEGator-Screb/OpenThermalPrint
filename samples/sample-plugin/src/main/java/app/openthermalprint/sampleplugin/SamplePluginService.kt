package app.openthermalprint.sampleplugin

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.ParcelFileDescriptor
import app.openthermalprint.plugin.IPluginLogSink
import app.openthermalprint.plugin.IPrinterDriver
import app.openthermalprint.plugin.IPrinterPlugin
import app.openthermalprint.plugin.PluginContract
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Minimal example APK plugin. It adds one protocol driver that wraps the raster in a tiny
 * init + data + feed stream and forwards optional diagnostics to the host log.
 */
class SamplePluginService : Service() {

    @Volatile
    private var logSink: IPluginLogSink? = null

    private val binder = object : IPrinterPlugin.Stub() {
        override fun getSdkVersion(): Int = PluginContract.SDK_VERSION

        override fun getDescriptorJson(): String =
            """{"id":"sample_plugin","name":"Sample printer plugin","version":"1.0.0","author":"OpenThermalPrint","description":"Example plugin with a raw raster driver.","drivers":[{"id":"sample_raw","name":"Sample Raw 58 mm","paperWidthDots":384}]}"""

        override fun createDriver(profileId: String): IPrinterDriver? =
            if (profileId == "sample_raw") SampleRawDriver() else null

        override fun setLogSink(sink: IPluginLogSink?) {
            logSink = sink
            runCatching {
                sink?.log(PluginContract.LOG_LEVEL_INFO, "SamplePlugin", "Log sink connected")
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    private inner class SampleRawDriver : IPrinterDriver.Stub() {
        override fun getProfileId(): String = "sample_raw"

        override fun encode(
            input: ParcelFileDescriptor,
            output: ParcelFileDescriptor,
            jobJson: String,
        ): Boolean = runCatching {
            val raster = FileInputStream(input.fileDescriptor).use { it.readBytes() }
            runCatching {
                logSink?.log(
                    PluginContract.LOG_LEVEL_INFO,
                    "SampleRaw",
                    "encode raster=${raster.size} B job=$jobJson",
                )
            }
            FileOutputStream(output.fileDescriptor).use { out ->
                out.write(byteArrayOf(0x1B, 0x40))
                out.write(raster)
                out.write(byteArrayOf(0x1B, 0x64, 0x03))
                out.flush()
            }
            true
        }.onFailure { error ->
            runCatching {
                logSink?.log(
                    PluginContract.LOG_LEVEL_ERROR,
                    "SampleRaw",
                    "encode failed: ${error.stackTraceToString()}",
                )
            }
        }.getOrDefault(false)
    }
}
