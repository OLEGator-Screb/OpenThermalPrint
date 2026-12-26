package app.openthermalprint.core.printing

import app.openthermalprint.core.model.BuiltinDriverSpec
import app.openthermalprint.core.model.BuiltinPaperMode
import app.openthermalprint.core.model.LabelSize
import app.openthermalprint.core.model.PrinterConfig
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import kotlinx.coroutines.delay

/**
 * Print path for the expanded built-in model catalog.
 *
 * The engine connects [PrinterTransport] using the BLE/SPP/TCP profile supplied by
 * [BuiltinDriverSpec], then hands the connected transport to the family driver.
 */
interface BuiltinPrinterDriver {
    suspend fun print(
        transport: PrinterTransport,
        config: PrinterConfig,
        spec: BuiltinDriverSpec,
        raster: RasterImage,
        onProgress: (Int) -> Unit,
    )
}

/** Resolved media mode: an explicit fixed-size label is treated as TAG media. */
fun builtinPaperMode(config: PrinterConfig, spec: BuiltinDriverSpec): BuiltinPaperMode =
    if (!config.labelSize.isRoll && spec.family.name !in setOf("CAT_TINY", "V5G", "V5X", "V5C")) {
        BuiltinPaperMode.TAG
    } else {
        spec.defaultPaperMode
    }

fun builtinDensity(config: PrinterConfig, spec: BuiltinDriverSpec, default: Int = spec.defaultDensity): Int =
    default.coerceIn(spec.densityMin, spec.densityMax)

/** Byte-level helpers shared by built-in protocol encoders. */
object BuiltinBytes {
    fun u16le(value: Int): ByteArray = byteArrayOf((value and 0xFF).toByte(), ((value shr 8) and 0xFF).toByte())

    fun u16be(value: Int): ByteArray = byteArrayOf(((value shr 8) and 0xFF).toByte(), (value and 0xFF).toByte())

    fun u32be(value: Int): ByteArray = byteArrayOf(
        ((value shr 24) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte(),
    )

    fun hex(text: String): ByteArray = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.fold(
        ByteArrayOutputStream(),
    ) { out, token ->
        val clean = token.removePrefix("0x").removePrefix("0X")
        if (clean.length % 2 == 0) {
            clean.chunked(2).forEach { pair -> out.write(pair.toInt(16)) }
        } else {
            out.write(clean.toInt(16))
        }
        out
    }.toByteArray()

    fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(parts.sumOf { it.size })
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }

    fun ByteArray.concat(other: ByteArray): ByteArray = BuiltinBytes.concat(this, other)

    fun crc8(data: ByteArray, polynomial: Int = 0x07): Int {
        var crc = 0
        for (value in data) {
            crc = crc xor (value.toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 0x80) != 0) ((crc shl 1) xor polynomial) and 0xFF else (crc shl 1) and 0xFF
            }
        }
        return crc and 0xFF
    }

    fun crc16Xmodem(data: ByteArray): Int {
        var crc = 0
        for (value in data) {
            crc = crc xor ((value.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) and 0xFFFF else (crc shl 1) and 0xFFFF
            }
        }
        return crc and 0xFFFF
    }

    fun bitReverse(value: Int): Int {
        var v = 0
        for (bit in 0 until 8) v = (v shl 1) or ((value shr bit) and 1)
        return v
    }

    fun reverseBits(data: ByteArray): ByteArray = ByteArray(data.size) { bitReverse(data[it].toInt() and 0xFF).toByte() }

    fun zlib(data: ByteArray, level: Int = 6, omitHeader: Boolean = false): ByteArray {
        val deflater = Deflater(level.coerceIn(0, 9), false)
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (!deflater.finished()) {
            val count = deflater.deflate(buffer)
            if (count <= 0) break
            out.write(buffer, 0, count)
        }
        deflater.end()
        val bytes = out.toByteArray()
        return if (omitHeader && bytes.size > 2) bytes.copyOfRange(2, bytes.size) else bytes
    }

    /** Prefix packet used by Cat/Tiny/V5G/V5X/V5C families: prefix + cmd + 00 + len16 LE + payload + crc8 + FF. */
    fun prefixedPacket(prefix: ByteArray, opcode: Int, payload: ByteArray): ByteArray =
        ByteArrayOutputStream(payload.size + 12).apply {
            write(prefix)
            write(opcode and 0xFF)
            write(0)
            write(payload.size and 0xFF)
            write((payload.size shr 8) and 0xFF)
            write(payload)
            write(crc8(payload))
            write(0xFF)
        }.toByteArray()
}

/** Raster transforms and common wire encodings. */
object BuiltinRaster {
    fun row(raster: RasterImage, y: Int): ByteArray =
        raster.data.copyOfRange(y * raster.stride, (y + 1) * raster.stride)

    fun lsbRows(raster: RasterImage): ByteArray {
        val out = ByteArray(raster.height * raster.stride)
        for (y in 0 until raster.height) {
            val src = y * raster.stride
            val dst = y * raster.stride
            for (x in 0 until raster.stride) {
                out[dst + x] = BuiltinBytes.bitReverse(raster.data[src + x].toInt() and 0xFF).toByte()
            }
        }
        return out
    }

    fun msbRows(raster: RasterImage): ByteArray = raster.data.copyOf()

    /** Cat/Meow RLE row: one byte per run, bit 7 = dot, bits 0..6 = length 1..127. */
    fun catRleRow(row: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var value = -1
        var run = 0
        fun emit(length: Int, dot: Int) {
            var left = length
            while (left > 0x7F) {
                out.write(0x7F or (dot shl 7))
                left -= 0x7F
            }
            if (left > 0) out.write((dot shl 7) or left)
        }
        for (i in 0 until row.size * 8) {
            val dot = (row[i shr 3].toInt() shr (7 - (i and 7))) and 1
            if (dot == value) {
                run++
            } else {
                if (run > 0) emit(run, value)
                value = dot
                run = 1
            }
        }
        if (run > 0) emit(run, value)
        return out.toByteArray()
    }

    /** GS v 0 bitmap; [lsbFirst] reverses the bits of each source byte. Splits heights > 65535. */
    fun gsV0(raster: RasterImage, lsbFirst: Boolean = false, maxLines: Int = 0xFFFF): ByteArray {
        val out = ByteArrayOutputStream(raster.data.size + 16)
        var top = 0
        while (top < raster.height) {
            val lines = minOf(maxLines.coerceAtLeast(1), raster.height - top)
            out.write(byteArrayOf(0x1D, 0x76, 0x30, 0x00))
            out.write(BuiltinBytes.u16le(raster.stride))
            out.write(BuiltinBytes.u16le(lines))
            for (y in top until top + lines) {
                val start = y * raster.stride
                if (lsbFirst) {
                    for (i in 0 until raster.stride) {
                        out.write(BuiltinBytes.bitReverse(raster.data[start + i].toInt() and 0xFF))
                    }
                } else {
                    out.write(raster.data, start, raster.stride)
                }
            }
            top += lines
        }
        return out.toByteArray()
    }

    fun padTop(raster: RasterImage, lines: Int): RasterImage {
        if (lines <= 0) return raster
        val out = ByteArray(raster.stride * (raster.height + lines))
        System.arraycopy(raster.data, 0, out, raster.stride * lines, raster.data.size)
        return RasterImage(raster.width, raster.height + lines, out)
    }

    fun padLeft(raster: RasterImage, pixels: Int, canvasWidth: Int = raster.width + pixels): RasterImage {
        if (pixels <= 0) return raster
        val target = ((canvasWidth + 7) / 8) * 8
        return raster.placedOn(target, pixels)
    }

    fun cropWidth(raster: RasterImage, width: Int): RasterImage {
        val target = ((width + 7) / 8) * 8
        if (target >= raster.width) return raster
        val out = ByteArray((target / 8) * raster.height)
        for (y in 0 until raster.height) {
            System.arraycopy(raster.data, y * raster.stride, out, y * (target / 8), target / 8)
        }
        return RasterImage(target, raster.height, out)
    }

    /** Clockwise 90-degree rotation, padding the new width to a whole byte. */
    fun rotate90(raster: RasterImage): RasterImage {
        val newWidth = ((raster.height + 7) / 8) * 8
        val newHeight = raster.width
        val out = ByteArray((newWidth / 8) * newHeight)
        for (y in 0 until newHeight) {
            for (x in 0 until raster.height) {
                val sx = y
                val sy = raster.height - 1 - x
                if (raster.isBlack(sx, sy)) {
                    val idx = y * (newWidth / 8) + (x shr 3)
                    out[idx] = (out[idx].toInt() or (1 shl (7 - (x and 7)))).toByte()
                }
            }
        }
        return RasterImage(newWidth, newHeight, out)
    }

    fun rotate90CounterClockwise(raster: RasterImage): RasterImage {
        val newWidth = ((raster.height + 7) / 8) * 8
        val newHeight = raster.width
        val out = ByteArray((newWidth / 8) * newHeight)
        for (y in 0 until newHeight) {
            for (x in 0 until raster.height) {
                val sx = newHeight - 1 - y
                val sy = raster.height - 1 - x
                if (raster.isBlack(sx, sy)) {
                    val idx = y * (newWidth / 8) + (x shr 3)
                    out[idx] = (out[idx].toInt() or (1 shl (7 - (x and 7)))).toByte()
                }
            }
        }
        return RasterImage(newWidth, newHeight, out)
    }
}

/** Writes a sequence of packets/streams and reports cumulative bytes. */
suspend fun writeBuiltinChunks(
    transport: PrinterTransport,
    chunks: List<ByteArray>,
    onProgress: (Int) -> Unit,
    delayMs: Long = 0,
) {
    var sent = 0
    val total = chunks.sumOf { it.size }.coerceAtLeast(1)
    for (chunk in chunks) {
        if (chunk.isEmpty()) continue
        transport.write(chunk) { local ->
            onProgress(((sent + local).coerceAtMost(total) * 1000) / total)
        }
        sent += chunk.size
        if (delayMs > 0) delay(delayMs)
    }
    onProgress(1000)
}

/** Splits a long raster into pages for protocols with a per-job line limit. */
fun builtinPages(raster: RasterImage, maxLines: Int): List<RasterImage> =
    if (maxLines <= 0 || raster.height <= maxLines) listOf(raster) else RasterImage.splitByHeight(raster, maxLines)
