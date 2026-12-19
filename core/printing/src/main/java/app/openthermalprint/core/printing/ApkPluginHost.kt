package app.openthermalprint.core.printing

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.ParcelFileDescriptor
import app.openthermalprint.core.model.ApkPluginDescriptor
import app.openthermalprint.core.model.ApkPluginInfo
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.plugin.IPrinterPlugin
import app.openthermalprint.plugin.PluginContract
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json

/**
 * Discovers and runs APK printer plugins. A plugin is a separate app publishing a Service with
 * [PluginContract.ACTION_PRINTER_PLUGIN]. Raster pages go through temporary files, never through
 * a Binder transaction, so large labels do not hit the Binder size limit.
 */
class ApkPluginHost(private val context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _plugins = MutableStateFlow<List<ApkPluginInfo>>(emptyList())
    val plugins: StateFlow<List<ApkPluginInfo>> = _plugins.asStateFlow()

    private fun enabledPackages(): Set<String> =
        prefs.getStringSet(KEY_ENABLED, emptySet())?.toSet() ?: emptySet()

    fun isEnabled(packageName: String): Boolean = packageName in enabledPackages()

    fun setEnabled(packageName: String, enabled: Boolean) {
        val next = enabledPackages().toMutableSet()
        if (enabled) next += packageName else next -= packageName
        prefs.edit().putStringSet(KEY_ENABLED, next).apply()
        _plugins.value = _plugins.value.map {
            if (it.packageName == packageName) it.copy(enabled = enabled) else it
        }
    }

    fun isDriverEnabled(driverId: String): Boolean {
        val pkg = Drivers.pluginPackage(driverId) ?: return false
        return isEnabled(pkg)
    }

    /** Re-reads the list of installed plugin services. */
    suspend fun refresh(): List<ApkPluginInfo> = withContext(Dispatchers.IO) {
        val intent = Intent(PluginContract.ACTION_PRINTER_PLUGIN)
        val services = runCatching {
            appContext.packageManager.queryIntentServices(intent, 0)
        }.getOrDefault(emptyList())
        val enabled = enabledPackages()
        val found = mutableListOf<ApkPluginInfo>()
        services.mapNotNull { it.serviceInfo }.forEach { info ->
            if (info.packageName == appContext.packageName) return@forEach
            val component = ComponentName(info.packageName, info.name)
            val descriptor = runCatching {
                withTimeout(BIND_TIMEOUT_MS) { readDescriptor(component) }
            }.getOrNull() ?: return@forEach
            found += ApkPluginInfo(
                packageName = info.packageName,
                descriptor = descriptor,
                enabled = info.packageName in enabled,
            )
        }
        _plugins.value = found
        found
    }

    private suspend fun readDescriptor(component: ComponentName): ApkPluginDescriptor =
        bindPlugin(component) { plugin ->
            val sdk = plugin.sdkVersion
            if (sdk != PluginContract.SDK_VERSION) {
                throw IOException("Unsupported plugin SDK: $sdk")
            }
            val raw = plugin.descriptorJson ?: ""
            json.decodeFromString(ApkPluginDescriptor.serializer(), raw)
        }

    /** Encodes a label with the APK plugin driver referenced by [driverId]. */
    suspend fun encode(driverId: String, raster: RasterImage, jobJson: String): ByteArray =
        withContext(Dispatchers.IO) {
            val packageName = Drivers.pluginPackage(driverId)
                ?: throw IOException("Invalid plugin driver: $driverId")
            val localDriver = Drivers.pluginLocalDriver(driverId)
                ?: throw IOException("Invalid plugin driver: $driverId")
            if (!isEnabled(packageName)) throw IOException("Plugin is disabled: $packageName")
            val intent = Intent(PluginContract.ACTION_PRINTER_PLUGIN).setPackage(packageName)
            val services = appContext.packageManager.queryIntentServices(intent, 0)
            val info = services.firstOrNull()?.serviceInfo
                ?: throw IOException("Plugin is not installed: $packageName")
            val component = ComponentName(info.packageName, info.name)
            val inputFile = File.createTempFile("otp-in-", ".bin", appContext.cacheDir)
            val outputFile = File.createTempFile("otp-out-", ".bin", appContext.cacheDir)
            try {
                inputFile.writeBytes(raster.data)
                val input = ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val output = ParcelFileDescriptor.open(
                    outputFile,
                    ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_TRUNCATE,
                )
                try {
                    val ok = withTimeout(ENCODE_TIMEOUT_MS) {
                        bindPlugin(component) { plugin ->
                            val driver = plugin.createDriver(localDriver)
                                ?: throw IOException("Plugin driver not found: $localDriver")
                            driver.encode(input, output, jobJson)
                        }
                    }
                    if (!ok) throw IOException("Plugin encoding failed")
                } finally {
                    runCatching { input.close() }
                    runCatching { output.close() }
                }
                outputFile.readBytes()
            } finally {
                runCatching { inputFile.delete() }
                runCatching { outputFile.delete() }
            }
        }

    private suspend fun <T> bindPlugin(component: ComponentName, block: (IPrinterPlugin) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    val plugin = IPrinterPlugin.Stub.asInterface(binder)
                    if (plugin == null) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(IOException("Plugin service is unavailable"))
                        }
                        runCatching { appContext.unbindService(this) }
                        return
                    }
                    try {
                        val result = block(plugin)
                        if (continuation.isActive) continuation.resume(result)
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    } finally {
                        runCatching { appContext.unbindService(this) }
                    }
                }

                override fun onServiceDisconnected(name: ComponentName?) = Unit
            }
            val intent = Intent(PluginContract.ACTION_PRINTER_PLUGIN).setComponent(component)
            val started = runCatching {
                appContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
            }.getOrDefault(false)
            if (!started) {
                continuation.resumeWithException(IOException("Cannot bind plugin ${component.packageName}"))
                return@suspendCancellableCoroutine
            }
            continuation.invokeOnCancellation { runCatching { appContext.unbindService(connection) } }
        }

    private companion object {
        const val PREFS_NAME = "openthermalprint_apk_plugins"
        const val KEY_ENABLED = "enabled_packages"
        const val BIND_TIMEOUT_MS = 5_000L
        const val ENCODE_TIMEOUT_MS = 15_000L
    }
}
