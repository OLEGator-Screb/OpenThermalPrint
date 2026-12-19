package app.openthermalprint.plugin;

import android.os.ParcelFileDescriptor;

/**
 * Encodes one print job for a printer profile.
 *
 * input  - read-only file with raw 1-bit raster rows (width is in jobJson or the call header).
 * output - writable file where the plugin writes the printer command stream.
 */
interface IPrinterDriver {
    String getProfileId();
    boolean encode(in ParcelFileDescriptor input, in ParcelFileDescriptor output, String jobJson);
}
