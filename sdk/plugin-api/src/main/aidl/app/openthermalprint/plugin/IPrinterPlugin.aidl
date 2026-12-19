package app.openthermalprint.plugin;

import app.openthermalprint.plugin.IPrinterDriver;

/** Service implemented by an APK plugin. */
interface IPrinterPlugin {
    int getSdkVersion();
    String getDescriptorJson();
    IPrinterDriver createDriver(String profileId);
}
