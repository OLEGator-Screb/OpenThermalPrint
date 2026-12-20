package app.openthermalprint.plugin;

import app.openthermalprint.plugin.IPrinterDriver;
import app.openthermalprint.plugin.IPluginLogSink;

/** Service implemented by an APK plugin. */
interface IPrinterPlugin {
    int getSdkVersion();
    String getDescriptorJson();
    IPrinterDriver createDriver(String profileId);

    /**
     * Optional: called by newer hosts before createDriver/encode. Older plugins may ignore
     * unknown transactions; newer plugins forward diagnostic lines to the host log.
     */
    void setLogSink(IPluginLogSink sink);
}
