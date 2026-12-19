package app.openthermalprint.core.printing

import android.content.Context
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.core.model.PrinterConfig

/** Roll/label information reported by a Niimbot printer (RFID tag and/or paper info). */
data class DetectedRoll(
    /** Roll width across the print head. */
    val widthMm: Float? = null,
    /** Label length along the paper feed. */
    val lengthMm: Float? = null,
    val gapMm: Float? = null,
    val labelType: Int? = null,
    val tagPresent: Boolean = false,
    val labelsTotal: Int? = null,
    val labelsUsed: Int? = null,
    val labelsLeft: Int? = null,
    val tagBarcode: String? = null,
    val tagSerial: String? = null,
) {
    val hasSize: Boolean
        get() = (widthMm ?: 0f) > 0f && (lengthMm ?: 0f) > 0f
}

/** Status reported by the printer firmware: battery charge, firmware version and paper sensor. */
data class PrinterStatus(
    val batteryPercent: Int? = null,
    val firmwareVersion: String? = null,
    val serialNumber: String? = null,
    val paperOk: Boolean? = null,
    val lidOpen: Boolean? = null,
    val tagRead: Boolean? = null,
    val roll: DetectedRoll? = null,
    val rawHex: String = "",
) {
    val isEmpty: Boolean
        get() = batteryPercent == null && firmwareVersion == null &&
            serialNumber == null && paperOk == null && lidOpen == null &&
            tagRead == null && roll == null
}

/** Reads status frames from Phomemo (`1F 11 XX`) and Niimbot (heartbeat/RFID/paper-info) printers. */
class PrinterStatusReader(private val context: Context) {

    suspend fun read(printer: PrinterConfig): PrinterStatus? {
        if (Drivers.usesNiimbotProtocol(printer.driverId)) {
            return NiimbotPrinter(context, printer).readStatus()
        }
        if (!Drivers.usesPhomemoProtocol(printer.driverId)) return null
        val transport = TransportFactory.create(context, printer)
        val received = mutableListOf<ByteArray>()
        try {
            transport.connect()
            val firmware = query(transport, byteArrayOf(0x1F, 0x11, 0x07), received)
            val serial = query(transport, byteArrayOf(0x1F, 0x11, 0x13), received)
            val battery = query(transport, byteArrayOf(0x1F, 0x11, 0x08), received)
            val paper = query(transport, byteArrayOf(0x1F, 0x11, 0x11), received)
            val all = received.flatMap { it.toList() }.toByteArray()
            return PrinterStatus(
                batteryPercent = parseBattery(battery) ?: parseBattery(all),
                firmwareVersion = parseFirmware(firmware),
                serialNumber = parseSerial(serial) ?: parseSerial(all),
                paperOk = parsePaper(paper) ?: parsePaper(all),
                rawHex = all.joinToString(" ") { "%02X".format(it) },
            )
        } finally {
            runCatching { transport.close() }
        }
    }

    private suspend fun query(
        transport: PrinterTransport,
        command: ByteArray,
        received: MutableList<ByteArray>,
    ): ByteArray {
        transport.write(command)
        val bytes = transport.read(RESPONSE_TIMEOUT_MS)
        if (bytes.isNotEmpty()) received += bytes
        return bytes
    }

    private fun parseFirmware(bytes: ByteArray): String? {
        for (i in 0 until bytes.size - 4) {
            if (u(bytes[i]) == 0x1A && u(bytes[i + 1]) == 0x07) {
                val major = u(bytes[i + 2])
                val minor = u(bytes[i + 3])
                val patch = u(bytes[i + 4])
                if (major in 0..99) return "$major.$minor.$patch"
            }
        }
        return null
    }

    private fun parseBattery(bytes: ByteArray): Int? {
        for (i in 0 until bytes.size - 2) {
            if (u(bytes[i]) == 0x1A && u(bytes[i + 1]) == 0x04) {
                val percent = u(bytes[i + 2])
                if (percent in 0..100) return percent
            }
        }
        // Some firmwares answer battery as 1A 08 <percent>.
        for (i in 0 until bytes.size - 2) {
            if (u(bytes[i]) == 0x1A && u(bytes[i + 1]) == 0x08) {
                val percent = u(bytes[i + 2])
                if (percent in 1..100) return percent
            }
        }
        return null
    }

    private fun parsePaper(bytes: ByteArray): Boolean? {
        for (i in 0 until bytes.size - 2) {
            if (u(bytes[i]) == 0x1A && u(bytes[i + 1]) == 0x06) {
                return u(bytes[i + 2]) != 0
            }
        }
        return null
    }

    private fun parseSerial(bytes: ByteArray): String? {
        val printable = bytes.map { u(it).toChar() }
            .filter { it.code in 0x20..0x7E }
            .joinToString("")
        val run = Regex("[A-Za-z0-9-]{4,}").find(printable)?.value
        if (run != null && run.any { it.isDigit() }) return run
        return null
    }

    private fun u(value: Byte): Int = value.toInt() and 0xFF

    private companion object {
        const val RESPONSE_TIMEOUT_MS = 1200L
    }
}
