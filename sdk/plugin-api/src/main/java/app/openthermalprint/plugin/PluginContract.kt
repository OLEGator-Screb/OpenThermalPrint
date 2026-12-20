package app.openthermalprint.plugin

/** Public contract between the OpenThermalPrint host and APK printer plugins. */
object PluginContract {
    const val ACTION_PRINTER_PLUGIN = "app.openthermalprint.action.PRINTER_PLUGIN"
    const val SDK_VERSION = 1

    /** Plugin log levels passed to [IPluginLogSink.log]. */
    const val LOG_LEVEL_DEBUG = 0
    const val LOG_LEVEL_INFO = 1
    const val LOG_LEVEL_WARN = 2
    const val LOG_LEVEL_ERROR = 3
}
