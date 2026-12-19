package app.openthermalprint.core.printing

import org.junit.Assert.assertEquals
import org.junit.Test

class DiscoveredPrinterSortingTest {

    @Test
    fun `recognised printers are listed before other bluetooth devices`() {
        val devices = listOf(
            DiscoveredPrinter("Speaker", "AA:00:00:00:00:01", bonded = true),
            DiscoveredPrinter("B21S-ABC", "AA:00:00:00:00:02"),
            DiscoveredPrinter("Random", "AA:00:00:00:00:03"),
            DiscoveredPrinter("D110-XYZ", "AA:00:00:00:00:04", bonded = true),
            // Duplicate address from a later BLE advertisement.
            DiscoveredPrinter("B21S-ABC", "AA:00:00:00:00:02", rssi = -50),
        )

        val sorted = prioritizeDiscoveredPrinters(devices)

        assertEquals(
            listOf("D110-XYZ", "B21S-ABC", "Speaker", "Random"),
            sorted.map { it.displayName },
        )
        assertEquals(4, sorted.size)
    }

    @Test
    fun `unpaired recognised printer still beats a paired unknown device`() {
        val sorted = prioritizeDiscoveredPrinters(
            listOf(
                DiscoveredPrinter("Mi Band", "BB:00:00:00:00:01", bonded = true),
                DiscoveredPrinter("Phomemo M220", "BB:00:00:00:00:02"),
            ),
        )

        assertEquals("Phomemo M220", sorted.first().displayName)
    }
}
