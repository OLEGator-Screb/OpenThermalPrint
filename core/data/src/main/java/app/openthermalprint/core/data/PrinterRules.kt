package app.openthermalprint.core.data

import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.TransportType

/** Validation and endpoint identity helpers shared by printer UI, storage and config import. */
object PrinterRules {

    const val DEFAULT_TCP_PORT = 9100

    fun isValidPort(port: Int): Boolean = port in 1..65535

    /**
     * Stable identity of the physical endpoint a printer config points at.
     *
     * Bluetooth endpoints are identified by transport and address; TCP endpoints also need the
     * port, because the same host can expose several printers on different ports.
     */
    fun endpointKey(transport: TransportType, address: String, port: Int): String {
        val normalizedAddress = address.trim().lowercase()
        val normalizedPort = if (transport == TransportType.TCP) port else 0
        return "${transport.name}:$normalizedAddress:$normalizedPort"
    }

    fun endpointKey(printer: PrinterConfig): String =
        endpointKey(printer.transport, printer.address, printer.port)

    fun sameEndpoint(first: PrinterConfig, second: PrinterConfig): Boolean =
        endpointKey(first) == endpointKey(second)

    fun isValidEndpoint(transport: TransportType, address: String, port: Int): Boolean =
        address.isNotBlank() && (transport != TransportType.TCP || isValidPort(port))

    /**
     * Normalizes an imported printer, or returns null when the entry is unusable.
     *
     * Blank addresses are rejected; TCP ports outside `1..65535` fall back to [DEFAULT_TCP_PORT]
     * so a malformed file cannot create a printer that crashes the transport layer.
     */
    fun sanitizeImported(printer: PrinterConfig): PrinterConfig? {
        val address = printer.address.trim()
        if (address.isBlank()) return null
        val port = if (printer.transport == TransportType.TCP && !isValidPort(printer.port)) {
            DEFAULT_TCP_PORT
        } else {
            printer.port
        }
        return printer.copy(address = address, port = port)
    }
}
