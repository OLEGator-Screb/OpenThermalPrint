package app.openthermalprint.core.data

import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.TransportType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrinterRulesTest {

    @Test
    fun validatesTcpPortRange() {
        assertTrue(PrinterRules.isValidPort(1))
        assertTrue(PrinterRules.isValidPort(9100))
        assertTrue(PrinterRules.isValidPort(65535))
        assertFalse(PrinterRules.isValidPort(0))
        assertFalse(PrinterRules.isValidPort(-1))
        assertFalse(PrinterRules.isValidPort(65536))
        assertFalse(PrinterRules.isValidPort(99999))
    }

    @Test
    fun tcpEndpointsIncludePortWhileBluetoothEndpointsIgnoreIt() {
        val first = PrinterConfig(
            id = "a",
            name = "First",
            transport = TransportType.TCP,
            address = "Printer.Local",
            port = 9100,
        )
        val second = first.copy(id = "b", address = " printer.local ", port = 9101)
        val same = first.copy(id = "c", address = "PRINTER.LOCAL", port = 9100)

        assertFalse(PrinterRules.sameEndpoint(first, second))
        assertTrue(PrinterRules.sameEndpoint(first, same))

        val ble = first.copy(transport = TransportType.BLE, address = "AA:BB:CC:DD:EE:FF", port = 9100)
        val bleOtherPort = ble.copy(id = "d", address = "aa:bb:cc:dd:ee:ff", port = 9101)
        assertTrue(PrinterRules.sameEndpoint(ble, bleOtherPort))
        assertFalse(PrinterRules.sameEndpoint(ble, ble.copy(transport = TransportType.SPP)))
    }

    @Test
    fun sanitizesImportedPrinters() {
        val tcp = PrinterConfig(
            id = "tcp",
            name = "Net",
            transport = TransportType.TCP,
            address = " 192.168.1.50 ",
            port = 99999,
        )
        val sanitized = PrinterRules.sanitizeImported(tcp)
        assertNotNull(sanitized)
        assertEquals("192.168.1.50", sanitized!!.address)
        assertEquals(PrinterRules.DEFAULT_TCP_PORT, sanitized.port)

        val validPort = tcp.copy(port = 515)
        assertEquals(515, PrinterRules.sanitizeImported(validPort)!!.port)

        val blank = tcp.copy(address = "   ")
        assertNull(PrinterRules.sanitizeImported(blank))

        val ble = tcp.copy(transport = TransportType.BLE, address = "AA:BB:CC:DD:EE:FF", port = 0)
        assertEquals(0, PrinterRules.sanitizeImported(ble)!!.port)
    }

    @Test
    fun checksEndpointValidity() {
        assertTrue(PrinterRules.isValidEndpoint(TransportType.TCP, "192.168.1.50", 9100))
        assertFalse(PrinterRules.isValidEndpoint(TransportType.TCP, "192.168.1.50", 0))
        assertFalse(PrinterRules.isValidEndpoint(TransportType.TCP, " ", 9100))
        assertTrue(PrinterRules.isValidEndpoint(TransportType.BLE, "AA:BB:CC:DD:EE:FF", 0))
        assertFalse(PrinterRules.isValidEndpoint(TransportType.BLE, "", 9100))
    }
}
