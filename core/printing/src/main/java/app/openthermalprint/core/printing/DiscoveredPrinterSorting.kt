package app.openthermalprint.core.printing

import app.openthermalprint.core.model.PrinterModels

/**
 * Removes duplicate addresses and puts devices recognised as supported printers first.
 * Within each group paired devices come first, then alphabetical by display name.
 */
fun prioritizeDiscoveredPrinters(devices: List<DiscoveredPrinter>): List<DiscoveredPrinter> {
    val seen = HashSet<String>()
    return devices
        .filter { seen.add(it.address.lowercase()) }
        .sortedWith(
            compareByDescending<DiscoveredPrinter> { PrinterModels.detect(it.displayName) != null }
                .thenByDescending { it.bonded }
                .thenBy { it.displayName.lowercase() }
                .thenBy { it.address },
        )
}
