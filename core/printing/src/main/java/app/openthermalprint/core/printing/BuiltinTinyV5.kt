package app.openthermalprint.core.printing

import app.openthermalprint.core.model.BuiltinDriverSpec
import app.openthermalprint.core.model.BuiltinPaperMode
import app.openthermalprint.core.model.PrinterConfig
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.delay

private val CAT_PREFIX_STANDARD = byteArrayOf(0x51, 0x78)
private val CAT_PREFIX_NEW = byteArrayOf(0x12, 0x51, 0x78)
private val V5G_PREFIX = byteArrayOf(0x51, 0x78)
private val V5X_PREFIX = byteArrayOf(0x22, 0x21)
private val V5C_PREFIX = byteArrayOf(0x56, 0x88.toByte())

private val TINY_LATTICE_START = BuiltinBytes.hex("AA 55 17 38 44 5F 5F 5F 44 38 2C")
private val TINY_LATTICE_END = BuiltinBytes.hex("AA 55 17 00 00 00 00 00 00 00 17")

private const val TINY_DEFAULT_ENERGY = 0x2EE0
private const val V5G_DEFAULT_ENERGY = 0x4000

private val V5X_DOT_DENSITY_BY_LEVEL = intArrayOf(0x58, 0x5A, 0x5D, 0x5F, 0x62)

/** Maps the catalog density range onto the shared 1..5 blackening scale (default range -> 3). */
private fun densityBlackening(spec: BuiltinDriverSpec): Int {
    val range = (spec.densityMax - spec.densityMin).coerceAtLeast(1)
    val offset = (spec.defaultDensity - spec.densityMin).coerceIn(0, range)
    return (1 + (offset * 4 + range / 2) / range).coerceIn(1, 5)
}

private fun catPacket(prefix: ByteArray, opcode: Int, payload: ByteArray): ByteArray =
    BuiltinBytes.prefixedPacket(prefix, opcode, payload)

private fun appendCatRows(
    packets: MutableList<ByteArray>,
    prefix: ByteArray,
    raster: RasterImage,
    spec: BuiltinDriverSpec,
    feedEvery: Int,
    speed: Int,
) {
    val stride = (spec.widthDots + 7) / 8
    val row = ByteArray(stride)
    for (y in 0 until raster.height) {
        row.fill(0)
        System.arraycopy(raster.data, y * raster.stride, row, 0, minOf(raster.stride, stride))
        val runs = BuiltinRaster.catRleRow(row)
        if (runs.size < stride) {
            packets += catPacket(prefix, 0xBF, runs)
        } else {
            packets += catPacket(prefix, 0xA2, BuiltinBytes.reverseBits(row))
        }
        if (feedEvery > 0 && (y + 1) % feedEvery == 0) {
            packets += catPacket(prefix, 0xBD, byteArrayOf((speed and 0xFF).toByte()))
        }
    }
}

private suspend fun sendTracked(
    transport: PrinterTransport,
    data: ByteArray,
    sent: Int,
    total: Int,
    onProgress: (Int) -> Unit,
): Int {
    if (data.isEmpty()) return sent
    transport.write(data) { local ->
        val progress = sent + local
        onProgress((progress.coerceAtMost(total) * 1000) / total)
    }
    return sent + data.size
}

/**
 * Protocol drivers for the Cat/Tiny (`51 78` / `12 51 78`) and V5 (`51 78`, `22 21`, `56 88`)
 * built-in model families.
 */
object TinyV5Drivers {

    /** Cat/Tiny family: default, line_eight, esc_star/esc_star_eight and professional variants. */
    object CatTinyDriver : BuiltinPrinterDriver {
        override suspend fun print(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            val prefix = if (spec.variant == "prefixed" || spec.catNewKind) {
                CAT_PREFIX_NEW
            } else {
                CAT_PREFIX_STANDARD
            }
            val packets = when (spec.variant) {
                "line_eight" -> buildLineEight(prefix, raster, spec)
                "esc_star", "esc_star_eight" -> buildEscStar(prefix, raster, spec)
                "professional" -> buildDefault(prefix, raster, spec, professional = true)
                else -> buildDefault(prefix, raster, spec, professional = false)
            }
            writeBuiltinChunks(transport, packets, onProgress)
        }

        private fun buildDefault(
            prefix: ByteArray,
            raster: RasterImage,
            spec: BuiltinDriverSpec,
            professional: Boolean,
        ): List<ByteArray> {
            val packets = ArrayList<ByteArray>(raster.height + 16)
            val speed = spec.defaultSpeed and 0xFF
            if (professional) {
                // Stop-print command used by the Professional Printer flow.
                packets += catPacket(prefix, 0xA6, byteArrayOf(0x05))
            }
            packets += catPacket(prefix, 0xA3, byteArrayOf(0x00))
            packets += catPacket(prefix, 0xA4, byteArrayOf(0x32))
            packets += catPacket(prefix, 0xBD, byteArrayOf(speed.toByte()))
            packets += catPacket(prefix, 0xAF, BuiltinBytes.u16le(TINY_DEFAULT_ENERGY))
            packets += catPacket(prefix, 0xBE, byteArrayOf(0x01))
            packets += catPacket(prefix, 0xA9, byteArrayOf(0x00))
            packets += catPacket(prefix, 0xA6, TINY_LATTICE_START)
            appendCatRows(packets, prefix, raster, spec, feedEvery = 0, speed = speed)
            packets += catPacket(prefix, 0xA6, TINY_LATTICE_END)
            packets += catPacket(prefix, 0xBD, byteArrayOf(0x08))
            if (spec.catProblemFeeding) {
                // MX05/MX06/MX08/MX09/MX10 fail on a normal feed command; emit 128 blank rows.
                val emptyRow = ByteArray((spec.widthDots + 7) / 8)
                repeat(128) { packets += catPacket(prefix, 0xA2, emptyRow) }
            } else {
                packets += catPacket(prefix, 0xA1, BuiltinBytes.u16le(128))
            }
            packets += catPacket(prefix, 0xA3, byteArrayOf(0x00))
            return packets
        }

        private fun buildLineEight(
            prefix: ByteArray,
            raster: RasterImage,
            spec: BuiltinDriverSpec,
        ): List<ByteArray> {
            val packets = ArrayList<ByteArray>(raster.height + raster.height / 200 + 12)
            val speed = spec.defaultSpeed and 0xFF
            val level = densityBlackening(spec)
            packets += catPacket(prefix, 0xA4, byteArrayOf((0x30 + level).toByte()))
            packets += catPacket(prefix, 0xAF, BuiltinBytes.u16le(TINY_DEFAULT_ENERGY))
            packets += catPacket(prefix, 0xBE, byteArrayOf(0x01))
            packets += catPacket(prefix, 0xBD, byteArrayOf(speed.toByte()))
            appendCatRows(packets, prefix, raster, spec, feedEvery = 200, speed = speed)
            val tailFeed = if (spec.dpi == 300) 72 else 48
            packets += catPacket(
                prefix,
                0xA1,
                BuiltinBytes.concat(BuiltinBytes.u16le(tailFeed), byteArrayOf(0x11)),
            )
            packets += catPacket(prefix, 0xA3, byteArrayOf(0x00))
            return packets
        }

        private fun buildEscStar(
            prefix: ByteArray,
            raster: RasterImage,
            spec: BuiltinDriverSpec,
        ): List<ByteArray> {
            val packets = ArrayList<ByteArray>(4)
            val energyByte = ((TINY_DEFAULT_ENERGY ushr 8) and 0xFF).toByte()
            packets += BuiltinBytes.concat(
                byteArrayOf(0x1B, 0x40, 0x12, 0x23),
                byteArrayOf(energyByte),
            )
            packets += catPacket(prefix, 0xBE, byteArrayOf(0x01))

            val width = raster.width
            val bands = ByteArrayOutputStream()
            var bandStart = 0
            while (bandStart < raster.height) {
                bands.write(0x1B)
                bands.write(0x2A)
                bands.write(0x21)
                bands.write(width and 0xFF)
                bands.write((width shr 8) and 0xFF)
                for (x in 0 until width) {
                    for (stripe in 0 until 3) {
                        var value = 0
                        for (bit in 0 until 8) {
                            val y = bandStart + stripe * 8 + bit
                            if (y < raster.height && raster.isBlack(x, y)) {
                                value = value or (1 shl (7 - bit))
                            }
                        }
                        bands.write(value)
                    }
                }
                bands.write(byteArrayOf(0x1B, 0x33, 0x00, 0x0A))
                bandStart += 24
            }
            packets += bands.toByteArray()

            val feed = if (spec.dpi == 300) 4 else 3
            packets += byteArrayOf(0x1B, 0x64, feed.toByte())
            packets += catPacket(prefix, 0xA3, byteArrayOf(0x00))
            return packets
        }
    }

    /** V5G family (`51 78`) using the standard density/blackening dumped command flow. */
    object V5GDriver : BuiltinPrinterDriver {
        override suspend fun print(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            val prefix = V5G_PREFIX
            val packets = ArrayList<ByteArray>(raster.height + 14)
            val level = densityBlackening(spec)
            val density = spec.defaultDensity.coerceIn(1, 200)

            packets += BuiltinBytes.prefixedPacket(
                prefix,
                0xF2,
                byteArrayOf(0x01, density.toByte()),
            )
            packets += BuiltinBytes.prefixedPacket(prefix, 0xA3, byteArrayOf(0x00))
            packets += BuiltinBytes.prefixedPacket(prefix, 0xA4, byteArrayOf((0x30 + level).toByte()))
            packets += BuiltinBytes.prefixedPacket(prefix, 0xA6, TINY_LATTICE_START)
            packets += BuiltinBytes.prefixedPacket(prefix, 0xAF, BuiltinBytes.u16le(V5G_DEFAULT_ENERGY))
            packets += BuiltinBytes.prefixedPacket(prefix, 0xBE, byteArrayOf(0x00))
            packets += BuiltinBytes.prefixedPacket(prefix, 0xBD, byteArrayOf(0x0A))

            val lsbRows = BuiltinRaster.lsbRows(raster)
            for (y in 0 until raster.height) {
                val row = lsbRows.copyOfRange(y * raster.stride, (y + 1) * raster.stride)
                packets += BuiltinBytes.prefixedPacket(prefix, 0xA2, row)
            }

            packets += BuiltinBytes.prefixedPacket(prefix, 0xBD, byteArrayOf(0x19))
            val paperPayload = if (spec.dpi == 300) {
                byteArrayOf(0x48, 0x00)
            } else {
                byteArrayOf(0x30, 0x00)
            }
            packets += BuiltinBytes.prefixedPacket(prefix, 0xA1, paperPayload)
            packets += BuiltinBytes.prefixedPacket(prefix, 0xA6, TINY_LATTICE_END)
            packets += BuiltinBytes.prefixedPacket(prefix, 0xA3, byteArrayOf(0x00))
            packets += BuiltinBytes.prefixedPacket(prefix, 0xA3, byteArrayOf(0x00))

            writeBuiltinChunks(transport, packets, onProgress)
        }
    }

    /**
     * V5X family (`22 21`).
     *
     * Sends the connect-init packet followed by the print stream and finalize packet.
     * Limitation: there is no `B1`/`A7` reply handling, no `A9` busy retry (status `01`),
     * no `B3` MXW01 signing response, and no passive `A1` completion wait; the engine closes
     * the transport after this write path completes.
     */
    object V5XDriver : BuiltinPrinterDriver {
        override suspend fun print(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            val connectInit = BuiltinBytes.hex("22 21 B1 00 01 00 00 00 FF")
            val level = densityBlackening(spec)
            val densityPayload = byteArrayOf(V5X_DOT_DENSITY_BY_LEVEL[level - 1].toByte())
            val densityPacket = BuiltinBytes.prefixedPacket(V5X_PREFIX, 0xA2, densityPayload)

            val paperMode = builtinPaperMode(config, spec)
            val mode = if (paperMode == BuiltinPaperMode.TAG) 0x01 else 0x00
            val startPacket = BuiltinBytes.concat(
                BuiltinBytes.hex("22 21 A9 00 04 00"),
                BuiltinBytes.u16le(raster.height),
                byteArrayOf(0x30, mode.toByte(), 0x00, 0x00),
            )
            val bulkRaster = BuiltinRaster.lsbRows(raster)
            val finalizePacket = BuiltinBytes.hex("22 21 AD 00 01 00 00 00 00")

            val total = connectInit.size + densityPacket.size + startPacket.size +
                bulkRaster.size + finalizePacket.size
            val safeTotal = total.coerceAtLeast(1)
            var sent = 0
            sent = sendTracked(transport, connectInit, sent, safeTotal, onProgress)
            sent = sendTracked(transport, densityPacket, sent, safeTotal, onProgress)
            sent = sendTracked(transport, startPacket, sent, safeTotal, onProgress)
            sent = sendTracked(transport, bulkRaster, sent, safeTotal, onProgress)
            sent = sendTracked(transport, finalizePacket, sent, safeTotal, onProgress)
            onProgress(1000)
        }
    }

    /** V5C family (`56 88`): mono A4 printing with connect probe, settings, rows, finish and status. */
    object V5CDriver : BuiltinPrinterDriver {
        override suspend fun print(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            val connectInit = BuiltinBytes.hex("56 88 AA 00 01 00 00 00 FF")
            transport.write(connectInit) { onProgress(0) }
            delay(200)

            val level = densityBlackening(spec)
            val density = when {
                level <= 2 -> 0x01
                level == 3 -> 0x02
                else -> 0x03
            }
            val packets = ArrayList<ByteArray>(raster.height + 6)
            packets += BuiltinBytes.prefixedPacket(
                V5C_PREFIX,
                0xA2,
                byteArrayOf(density.toByte(), 0x01),
            )
            packets += BuiltinBytes.hex("56 88 A3 00 01 00 01 01 FF")

            val lsbRows = BuiltinRaster.lsbRows(raster)
            for (y in 0 until raster.height) {
                val row = lsbRows.copyOfRange(y * raster.stride, (y + 1) * raster.stride)
                packets += BuiltinBytes.prefixedPacket(V5C_PREFIX, 0xA4, row)
            }

            packets += BuiltinBytes.prefixedPacket(V5C_PREFIX, 0xA6, byteArrayOf(0x30, 0x00))
            packets += BuiltinBytes.hex("56 88 A1 00 01 00 00 00 FF")

            writeBuiltinChunks(transport, packets, onProgress)
        }
    }
}
