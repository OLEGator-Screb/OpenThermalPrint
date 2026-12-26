package app.openthermalprint.core.printing

import app.openthermalprint.core.model.BuiltinDriverSpec
import app.openthermalprint.core.model.BuiltinPaperMode
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.PrinterProtocolFamily
import java.io.ByteArrayOutputStream
import java.util.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Funny LX BLE dialect (LX-D01..LX-D08).
 *
 * Handshake is best-effort: if the printer does not answer notifications (for example on an
 * SPP link or a firmware without the handshake), the job still falls back to sending the raw
 * image commands.
 */
object FunnyLxDriver : BuiltinPrinterDriver {
    private const val PRINT_WIDTH = 384
    private const val PACKET_DATA_BYTES = 96
    private const val PACKET_DELAY_MS = 100L
    private const val DEFAULT_DARKNESS_CODE = 3

    override suspend fun print(
        transport: PrinterTransport,
        config: PrinterConfig,
        spec: BuiltinDriverSpec,
        raster: RasterImage,
        onProgress: (Int) -> Unit,
    ) {
        val status = safeQuery(transport, byteArrayOf(0x5A, 0x01, 0x00), 800)
        val darknessSupported = status.size >= 4 && status[2] == 0x00.toByte() && status[3] == 0x03.toByte()
        val mac = macFromStatus(status) ?: parseMac(config.address)

        if (mac != null) {
            performChallenge(transport, mac)
            if (darknessSupported) {
                safeWrite(transport, byteArrayOf(0x5A, 0x0C, DEFAULT_DARKNESS_CODE.toByte()))
            }
        }

        val printable = fitWidth(raster, PRINT_WIDTH)
        val content = BuiltinRaster.msbRows(printable)
        val totalPackets = maxOf(1, (content.size + PACKET_DATA_BYTES - 1) / PACKET_DATA_BYTES)
        val packets = ArrayList<ByteArray>(totalPackets)
        for (index in 0 until totalPackets) {
            val offset = index * PACKET_DATA_BYTES
            val block = ByteArray(PACKET_DATA_BYTES)
            val length = minOf(PACKET_DATA_BYTES, content.size - offset)
            if (length > 0) System.arraycopy(content, offset, block, 0, length)
            packets += BuiltinBytes.concat(
                byteArrayOf(0x55, ((index shr 8) and 0xFF).toByte(), (index and 0xFF).toByte()),
                block,
                byteArrayOf(0x00),
            )
        }

        if (darknessSupported) {
            val code = darknessCode(spec.defaultDensity)
            if (code != DEFAULT_DARKNESS_CODE) {
                safeWrite(transport, byteArrayOf(0x5A, 0x0C, code.toByte()))
            }
        }

        val totalBe = BuiltinBytes.u16be(totalPackets)
        val header = BuiltinBytes.concat(byteArrayOf(0x5A, 0x04), totalBe, byteArrayOf(0x00, 0x00))
        val footer = BuiltinBytes.concat(byteArrayOf(0x5A, 0x04), totalBe, byteArrayOf(0x01))

        val totalSteps = totalPackets + 2
        var completedSteps = 0
        fun reportStep() {
            completedSteps++
            onProgress(((completedSteps * 1000) / totalSteps).coerceIn(0, 1000))
        }

        transport.write(header)
        reportStep()
        for ((index, packet) in packets.withIndex()) {
            transport.write(packet)
            reportStep()
            if (index < packets.lastIndex) delay(PACKET_DELAY_MS)
        }

        // Wait for image-transfer readiness; the printer may instead request a packet retry.
        var retryCount = 0
        var attempts = 0
        while (attempts < 8) {
            attempts++
            val reply = safeRead(transport, 1000)
            if (reply.isEmpty()) break
            if (isRetryRequest(reply)) {
                if (retryCount >= 5) break
                retryCount++
                val requestedIndex = ((reply[2].toInt() and 0xFF) shl 8) or (reply[3].toInt() and 0xFF)
                val resumeIndex = maxOf(0, requestedIndex - 1).coerceAtMost(packets.lastIndex)
                sendPackets(transport, packets, resumeIndex)
                continue
            }
            if (containsPair(reply, 0x5A, 0x06)) break
            // 5A 07 (delay hint), 5A 08 (pause), 5A 02 (passive status): keep waiting.
        }

        transport.write(footer)
        reportStep()
        for (attempt in 0 until 5) {
            val reply = safeRead(transport, 1000)
            if (matchesFooter(reply, totalBe)) break
        }
        onProgress(1000)
    }

    private suspend fun performChallenge(transport: PrinterTransport, mac: ByteArray) {
        val random = Random()
        val randomBytes = ByteArray(10) { (random.nextInt(254) + 1).toByte() }
        val low = ByteArray(10)
        val high = ByteArray(10)
        for (i in 0 until 10) {
            val crc = BuiltinBytes.crc16Xmodem(BuiltinBytes.concat(byteArrayOf(randomBytes[i]), mac))
            low[i] = (crc and 0xFF).toByte()
            high[i] = ((crc shr 8) and 0xFF).toByte()
        }
        // Upstream sends the random challenge in 5A 0A and expects the low CRC in the reply.
        safeQuery(transport, BuiltinBytes.concat(byteArrayOf(0x5A, 0x0A), randomBytes), 600)
        safeQuery(transport, BuiltinBytes.concat(byteArrayOf(0x5A, 0x0B), high), 600)
    }

    private suspend fun sendPackets(
        transport: PrinterTransport,
        packets: List<ByteArray>,
        fromIndex: Int,
    ) {
        for (index in fromIndex until packets.size) {
            transport.write(packets[index])
            if (index < packets.lastIndex) delay(PACKET_DELAY_MS)
        }
    }

    private fun darknessCode(level: Int): Int {
        val clamped = level.coerceIn(1, 5)
        return ((clamped - 1) * 6 + 2) / 4
    }

    private fun fitWidth(raster: RasterImage, width: Int): RasterImage {
        val cropped = if (raster.width > width) BuiltinRaster.cropWidth(raster, width) else raster
        return if (cropped.width < width) cropped.placedOn(width, 0) else cropped
    }

    private fun macFromStatus(status: ByteArray): ByteArray? {
        if (status.size < 10) return null
        if (status[0] != 0x5A.toByte() || status[1] != 0x01.toByte()) return null
        return status.copyOfRange(4, 10)
    }

    private fun parseMac(address: String): ByteArray? {
        val parts = address.trim().split(':', '-')
        if (parts.size != 6) return null
        val mac = ByteArray(6)
        for (index in parts.indices) {
            val value = parts[index].toIntOrNull(16) ?: return null
            if (value !in 0..255) return null
            mac[index] = value.toByte()
        }
        return mac
    }

    private fun isRetryRequest(reply: ByteArray): Boolean =
        reply.size >= 4 &&
            reply[0] == 0x5A.toByte() &&
            reply[1] == 0x05.toByte()

    private fun matchesFooter(reply: ByteArray, totalBe: ByteArray): Boolean {
        if (reply.size < 5) return false
        for (start in 0..reply.size - 5) {
            if (reply[start] == 0x5A.toByte() &&
                reply[start + 1] == 0x04.toByte() &&
                reply[start + 2] == totalBe[0] &&
                reply[start + 3] == totalBe[1] &&
                reply[start + 4] == 0x01.toByte()
            ) {
                return true
            }
        }
        return false
    }

    private fun containsPair(reply: ByteArray, first: Int, second: Int): Boolean {
        for (index in 0 until reply.size - 1) {
            if (reply[index] == first.toByte() && reply[index + 1] == second.toByte()) return true
        }
        return false
    }

    private suspend fun safeWrite(transport: PrinterTransport, bytes: ByteArray) {
        try {
            transport.write(bytes)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Optional handshake/darkness command; printing may still work without it.
        }
    }

    private suspend fun safeQuery(
        transport: PrinterTransport,
        command: ByteArray,
        timeoutMs: Long,
    ): ByteArray = try {
        transport.write(command)
        transport.read(timeoutMs)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        ByteArray(0)
    }

    private suspend fun safeRead(transport: PrinterTransport, timeoutMs: Long): ByteArray =
        try {
            transport.read(timeoutMs)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            ByteArray(0)
        }
}

/**
 * InstaPrint / CorePrint CTP-500: ESC/POS-like init, density and GS v 0 bitmap followed by
 * four line feeds, then a passive drain estimate (no status queries).
 */
object InstaPrintDriver : BuiltinPrinterDriver {
    override suspend fun print(
        transport: PrinterTransport,
        config: PrinterConfig,
        spec: BuiltinDriverSpec,
        raster: RasterImage,
        onProgress: (Int) -> Unit,
    ) {
        val density = spec.defaultDensity.coerceIn(0, 255)
        val payload = ByteArrayOutputStream().apply {
            write(byteArrayOf(0x1B, 0x40))
            write(byteArrayOf(0x1D, 0x49, 0xF0.toByte(), density.toByte()))
            write(BuiltinRaster.gsV0(raster, lsbFirst = false))
            write(byteArrayOf(0x0A, 0x0A, 0x0A, 0x0A))
        }.toByteArray()

        val totalBytes = payload.size.coerceAtLeast(1)
        transport.write(payload) { written ->
            onProgress((written.coerceIn(0, totalBytes) * 900) / totalBytes)
        }
        val drainMs = minOf(
            8000L,
            1000L + (minOf(totalBytes, 12 * 1024).toLong() * 1000L / 2048L),
        )
        delay(drainMs)
        onProgress(1000)
    }
}

/**
 * YK Astra P1 / Orgstra S001 / XEasyLabel HP6-C frame dialect.
 *
 * Frames are packed as `64 cmd seq lenLE16 payload integrityLE32 9B`; sequence starts at 0
 * for S001 and at 1 for XEasyLabel HP6-C.
 */
object YkAstraDriver : BuiltinPrinterDriver {
    private const val HEAD_WIDTH = 96
    private const val CMD_RASTER = 0x00
    private const val CMD_FEED_FORWARD = 0x02
    private const val CMD_FEED_SPECIAL = 0x03
    private const val CMD_FEED_BACKWARD = 0x04
    private const val CMD_DENSITY = 0x09
    private const val CMD_SPEED = 0x0A
    private const val CMD_PAPER_TYPE = 0x28

    override suspend fun print(
        transport: PrinterTransport,
        config: PrinterConfig,
        spec: BuiltinDriverSpec,
        raster: RasterImage,
        onProgress: (Int) -> Unit,
    ) {
        val hp6 = isHp6(spec)
        val paperMode = builtinPaperMode(config, spec)
        val prepared = prepareRaster(raster, spec.rotate)
        val rowBytes = HEAD_WIDTH / 8
        var data = BuiltinRaster.msbRows(prepared)
        val density = spec.defaultDensity.coerceIn(0, 255)
        val speed = spec.defaultSpeed.coerceIn(0, 255)
        var sequence = if (hp6) 1 else 0
        val frames = ArrayList<ByteArray>()

        fun emit(command: Int, payload: ByteArray) {
            frames += packYkFrame(command, payload, sequence)
            sequence = (sequence + 1) % 64
        }

        fun emitRasterSlices(sliceBytes: Int) {
            var offset = 0
            while (offset < data.size) {
                val end = minOf(offset + sliceBytes, data.size)
                emit(CMD_RASTER, data.copyOfRange(offset, end))
                offset = end
            }
        }

        if (!hp6) {
            val paperType = when (paperMode) {
                BuiltinPaperMode.PLAIN -> 0
                BuiltinPaperMode.BLACK_TAG -> 2
                else -> 1
            }
            emit(CMD_PAPER_TYPE, byteArrayOf(0x01, paperType.toByte()))
            emit(CMD_SPEED, byteArrayOf(speed.toByte()))
            emit(CMD_DENSITY, byteArrayOf(density.toByte()))
            if (paperMode == BuiltinPaperMode.PLAIN) {
                emit(CMD_FEED_BACKWARD, BuiltinBytes.u16le(12))
                emitRasterSlices(rowBytes * 4)
                emit(CMD_FEED_FORWARD, BuiltinBytes.u16le(52))
                emit(CMD_FEED_FORWARD, BuiltinBytes.u16le(12))
            } else {
                emit(CMD_FEED_SPECIAL, feedSpecialPayload(mode = 2, distance = 800))
                emit(CMD_FEED_FORWARD, BuiltinBytes.u16le(2))
                emitRasterSlices(rowBytes * 4)
                // Single-page job: the page feed uses last_page_mode for TAG/BLACK_TAG.
                emit(CMD_FEED_SPECIAL, feedSpecialPayload(mode = 1, distance = 800))
            }
        } else {
            emit(CMD_SPEED, byteArrayOf(speed.toByte()))
            emit(CMD_DENSITY, byteArrayOf(density.toByte()))
            if (paperMode == BuiltinPaperMode.PLAIN) {
                emit(CMD_FEED_SPECIAL, feedSpecialPayload(mode = 0x12, distance = 32))
                emitRasterSlices(rowBytes * 24)
                emit(CMD_FEED_SPECIAL, feedSpecialPayload(mode = 0x11, distance = 32))
                emit(CMD_FEED_FORWARD, BuiltinBytes.u16le(8))
            } else {
                emit(CMD_FEED_SPECIAL, feedSpecialPayload(mode = 2, distance = 800))
                // image_start = offset -4, height_ratio 1.030.
                val height = prepared.height
                val correction = ((1.0f - 1.030f) * height / 2f).toInt() - 4
                if (correction > 0) {
                    emit(CMD_FEED_FORWARD, BuiltinBytes.u16le(correction))
                } else if (correction < 0) {
                    val skipRows = minOf(-correction, height - 1).coerceAtLeast(0)
                    if (skipRows > 0) data = data.copyOfRange(skipRows * rowBytes, data.size)
                }
                emitRasterSlices(rowBytes * 24)
                emit(CMD_FEED_SPECIAL, feedSpecialPayload(mode = 1, distance = 800))
            }
        }

        val totalFrames = frames.size.coerceAtLeast(1)
        for ((index, frame) in frames.withIndex()) {
            transport.write(frame)
            onProgress(((index + 1) * 1000) / totalFrames)
            if (index < frames.lastIndex) delay(10)
        }
        onProgress(1000)
    }

    private fun prepareRaster(raster: RasterImage, rotate: Boolean): RasterImage {
        val rotated = if (rotate) BuiltinRaster.rotate90(raster) else raster
        val cropped = if (rotated.width > HEAD_WIDTH) {
            BuiltinRaster.cropWidth(rotated, HEAD_WIDTH)
        } else {
            rotated
        }
        return if (cropped.width < HEAD_WIDTH) cropped.placedOn(HEAD_WIDTH, 0) else cropped
    }

    private fun isHp6(spec: BuiltinDriverSpec): Boolean {
        val variant = spec.variant.lowercase()
        return variant == "xeasylabel_hp6_c" ||
            variant.contains("hp6") ||
            spec.modelKey.lowercase().contains("hp6")
    }

    private fun feedSpecialPayload(mode: Int, distance: Int): ByteArray =
        BuiltinBytes.concat(byteArrayOf(mode.toByte()), BuiltinBytes.u16le(distance))

    private fun packYkFrame(command: Int, payload: ByteArray, sequence: Int): ByteArray {
        val prefix = ByteArrayOutputStream(payload.size + 5).apply {
            write(0x64)
            write(command and 0xFF)
            write(sequence % 64)
            write(payload.size and 0xFF)
            write((payload.size shr 8) and 0xFF)
            write(payload)
        }.toByteArray()
        var sum = 0x12345678L + 0x9BL
        for (byte in prefix) sum += (byte.toInt() and 0xFF)
        val integrity = sum and 0xFFFFFFFFL
        val out = ByteArrayOutputStream(prefix.size + 5).apply {
            write(prefix)
            write((integrity and 0xFF).toInt())
            write(((integrity shr 8) and 0xFF).toInt())
            write(((integrity shr 16) and 0xFF).toInt())
            write(((integrity shr 24) and 0xFF).toInt())
            write(0x9B)
        }
        return out.toByteArray()
    }
}

/** Family dispatch for the Funny LX, InstaPrint/CorePrint and YK Astra P1 drivers. */
object FunnyInstaYkDrivers {
    val FUNNY_LX: BuiltinPrinterDriver = FunnyLxDriver
    val INSTAPRINT: BuiltinPrinterDriver = InstaPrintDriver
    val YK_ASTRA: BuiltinPrinterDriver = YkAstraDriver

    fun driverFor(spec: BuiltinDriverSpec): BuiltinPrinterDriver? = when (spec.family) {
        PrinterProtocolFamily.FUNNY_LX -> FunnyLxDriver
        PrinterProtocolFamily.INSTAPRINT -> InstaPrintDriver
        PrinterProtocolFamily.YK_ASTRA -> YkAstraDriver
        else -> null
    }
}
