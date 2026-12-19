package app.openthermalprint.core.printing

import java.util.Locale
import kotlin.math.max

/** Parsed label RFID payload (`0x1A` → `0x1B`). */
internal data class NiimbotRfidInfo(
    val barcode: String,
    val serialNumber: String,
    val totalLabels: Int,
    val usedLabels: Int,
    val labelType: Int,
    val capacity: Int?,
)

/** Parsed paper-info payload (`0x59` → `0x69`). */
internal data class NiimbotPaperInfo(
    val gapHeightMm: Float,
    val totalHeightMm: Float,
    val labelHeightMm: Float,
    val labelType: Int,
    val widthMm: Float,
    val direction: Int,
    val tailLengthMm: Float,
) {
    val hasSize: Boolean get() = widthMm > 0f && labelHeightMm > 0f
}

/** Heartbeat fields used by the status screen. */
internal data class NiimbotHeartbeat(
    val batteryPercent: Int? = null,
    val lidClosed: Boolean? = null,
    val paperInserted: Boolean? = null,
    val paperRfidSuccess: Boolean? = null,
)

internal fun parseNiimbotRfidInfo(data: ByteArray): NiimbotRfidInfo? {
    // A one-byte answer means no tag is present (the byte itself is not a success flag).
    if (data.size <= 1) return null
    // UUID (8) + barcode length (1) + serial length (1) + counters/type (5).
    if (data.size < 16) return null
    var index = 8

    val barcodeLength = data.u8(index++)
    if (barcodeLength <= 0 || index + barcodeLength > data.size) return null
    val barcode = data.copyOfRange(index, index + barcodeLength).toString(Charsets.UTF_8)
    index += barcodeLength

    if (index >= data.size) return null
    val serialLength = data.u8(index++)
    if (index + serialLength > data.size) return null
    val serial = data.copyOfRange(index, index + serialLength).toString(Charsets.UTF_8)
    index += serialLength

    if (index + 5 > data.size) return null
    val total = data.u16(index)
    val used = data.u16(index + 2)
    val type = data.u8(index + 4)
    index += 5

    val capacity = if (index + 2 <= data.size) data.u16(index) else null
    return NiimbotRfidInfo(
        barcode = barcode,
        serialNumber = serial,
        totalLabels = total,
        usedLabels = used,
        labelType = type,
        capacity = capacity,
    )
}

internal fun parseNiimbotPaperInfo(
    data: ByteArray,
    totalHeightIncludesGap: Boolean = false,
): NiimbotPaperInfo? {
    // Standard payload is 18 bytes; some firmware appends optional trailing bytes.
    if (data.size < 18) return null
    val gapHeightMm = data.u16(5) / 10f
    val totalHeightMm = data.u16(7) / 10f
    val widthMm = data.u16(11) / 10f
    val labelHeightMm = if (totalHeightIncludesGap) {
        max(0f, totalHeightMm - gapHeightMm)
    } else {
        totalHeightMm
    }
    return NiimbotPaperInfo(
        gapHeightMm = gapHeightMm,
        totalHeightMm = totalHeightMm,
        labelHeightMm = labelHeightMm,
        labelType = data.u8(4),
        widthMm = widthMm,
        direction = data.u8(13),
        tailLengthMm = data.u16(16) / 10f,
    )
}

/** Prints protocol version from PrinterStatusData (`0xA5` → `0xB5`). */
internal fun parseNiimbotProtocolVersion(data: ByteArray): Int? {
    if (data.size <= 12) return null
    val value = data.u8(11) * 100 + data.u8(12)
    return when {
        value in 204..299 -> 3
        value in 300..301 -> 4
        value >= 302 -> 5
        else -> 0
    }
}

internal fun parseNiimbotBatteryLevel(data: ByteArray): Int? {
    if (data.isEmpty()) return null
    return batteryPercent(data.u8(0)).coerceIn(0, 100)
}

internal fun parseNiimbotSoftwareVersion(data: ByteArray): String? {
    if (data.size < 2) return null
    return String.format(Locale.US, "%d.%02d", data.u8(0), data.u8(1))
}

internal fun parseNiimbotHeartbeat(type: Int, data: ByteArray): NiimbotHeartbeat? {
    return when (type) {
        // Advanced2 (protocol version >= 3).
        0xD9 -> {
            if (data.size < 9) return null
            NiimbotHeartbeat(
                batteryPercent = batteryPercent(data.u8(2)),
                lidClosed = data.u8(4) == 0,
                paperInserted = data.u8(5) == 0,
                paperRfidSuccess = data.u8(6) != 0,
            )
        }
        // Advanced1: layout depends on the payload length.
        0xDD -> when (data.size) {
            10 -> NiimbotHeartbeat(
                batteryPercent = batteryPercent(data.u8(9)),
                lidClosed = data.u8(8) == 0,
            )
            13 -> NiimbotHeartbeat(
                batteryPercent = batteryPercent(data.u8(10)),
                lidClosed = data.u8(9) == 0,
                paperInserted = data.u8(11) == 0,
                paperRfidSuccess = data.u8(12) != 0,
            )
            19 -> NiimbotHeartbeat(
                batteryPercent = batteryPercent(data.u8(16)),
                lidClosed = data.u8(15) == 0,
                paperInserted = data.u8(17) == 0,
                paperRfidSuccess = data.u8(18) != 0,
            )
            20 -> NiimbotHeartbeat(
                paperInserted = data.u8(18) == 0,
                paperRfidSuccess = data.u8(19) != 0,
            )
            else -> null
        }
        else -> null
    }
}

internal fun parseNiimbotFirmware(data: ByteArray): String? {
    if (data.size < 4) return null
    val major = data.u8(2)
    val minor = data.u8(3)
    return String.format(Locale.US, "%.2f", major + minor / 100.0)
}

internal fun parseNiimbotModelId(data: ByteArray): Int? = when {
    data.isEmpty() -> null
    data.size == 1 -> data.u8(0) shl 8
    else -> data.u16(0)
}

private fun batteryPercent(raw: Int): Int = if (raw <= 4) raw * 25 else raw

private fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xFF

private fun ByteArray.u16(index: Int): Int = (u8(index) shl 8) or u8(index + 1)
