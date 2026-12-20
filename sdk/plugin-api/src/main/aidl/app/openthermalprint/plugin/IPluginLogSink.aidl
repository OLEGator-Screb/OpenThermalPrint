package app.openthermalprint.plugin;

/** Optional host-side callback that APK plugins use to include their logs in app diagnostics. */
oneway interface IPluginLogSink {
    /** level: 0 = debug, 1 = info, 2 = warn, 3 = error. */
    void log(int level, String tag, String message);
}
