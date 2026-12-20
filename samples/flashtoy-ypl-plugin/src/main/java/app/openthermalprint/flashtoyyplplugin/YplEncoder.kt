package app.openthermalprint.flashtoyyplplugin

import java.io.ByteArrayOutputStream

/**
 * YPL v1 ("FlashToy" / KNAON / Y50P) encoder.
 *
 * Frame: 1A 01 <bodyLen:u16 LE> <body> <crc32:u32 LE> A1
 * Body:  <group> <cmd> <io> <payloadLen:u16 LE> <payload>
 * CRC32: reflected poly 0xEDB88320, init 0xCA896ADE, xorout 0xFFFFFFFF, over body only.
 *
 * Raster rows are streamed without frames. Each row is prefixed with 0x18 for RLE runs
 * (`colour << 7 | (run - 1)`, max 128 px per run) or 0x16 for a raw MSB-first row, whichever
 * is shorter. Width is never transmitted as a row length; the printer uses canvas width.
 */
object YplEncoder {

    private const val FRAME_START = 0x1A
    private const val FRAME_VERSION_V1 = 0x01
    private const val FRAME_END = 0xA1
    private const val CRC_INIT = 0xCA896ADE.toInt()
    private const val ROW_RLE = 0x18
    private const val ROW_RAW = 0x16

    private val CRC_TABLE = IntArray(256) { index ->
        var c = index
        repeat(8) {
            c = if ((c and 1) != 0) 0xEDB88320.toInt() xor (c ushr 1) else c ushr 1
        }
        c
    }

    fun crc32(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size): Int {
        var crc = CRC_INIT
        val end = offset + length
        for (i in offset until end) {
            crc = (crc ushr 8) xor CRC_TABLE[(crc xor bytes[i].toInt()) and 0xFF]
        }
        return crc xor 0xFFFFFFFF.toInt()
    }

    fun frame(group: Int, command: Int, io: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val bodyLen = 5 + payload.size
        require(bodyLen <= 0xFFFF) { "YPL payload too large" }
        val out = ByteArray(4 + bodyLen + 4 + 1)
        out[0] = FRAME_START.toByte()
        out[1] = FRAME_VERSION_V1.toByte()
        out[2] = (bodyLen and 0xFF).toByte()
        out[3] = ((bodyLen ushr 8) and 0xFF).toByte()
        out[4] = group.toByte()
        out[5] = command.toByte()
        out[6] = io.toByte()
        out[7] = (payload.size and 0xFF).toByte()
        out[8] = ((payload.size ushr 8) and 0xFF).toByte()
        System.arraycopy(payload, 0, out, 9, payload.size)
        val crc = crc32(out, 4, bodyLen)
        val crcOffset = 9 + payload.size
        out[crcOffset] = (crc and 0xFF).toByte()
        out[crcOffset + 1] = ((crc ushr 8) and 0xFF).toByte()
        out[crcOffset + 2] = ((crc ushr 16) and 0xFF).toByte()
        out[crcOffset + 3] = ((crc ushr 24) and 0xFF).toByte()
        out[crcOffset + 4] = FRAME_END.toByte()
        return out
    }

    private fun u16le(value: Int): ByteArray =
        byteArrayOf((value and 0xFF).toByte(), ((value ushr 8) and 0xFF).toByte())

    private fun encodeDymoRow(row: ByteArray, widthDots: Int): ByteArray {
        val out = ByteArrayOutputStream(widthDots / 2 + 4)
        var current = (row[0].toInt() ushr 7) and 1
        var run = 1
        for (x in 1 until widthDots) {
            val bit = (row[x shr 3].toInt() ushr (7 - (x and 7))) and 1
            if (bit == current && run < 128) {
                run++
            } else {
                out.write((current shl 7) or (run - 1))
                current = bit
                run = 1
            }
        }
        out.write((current shl 7) or (run - 1))
        return out.toByteArray()
    }

    fun encode(raster: ByteArray, widthDots: Int, heightDots: Int, stride: Int): ByteArray {
        require(widthDots > 0 && widthDots % 8 == 0) { "widthDots must be a positive multiple of 8" }
        require(stride == widthDots / 8) { "stride $stride does not match width $widthDots" }
        require(heightDots > 0) { "height must be positive" }
        require(raster.size >= stride * heightDots) { "raster is shorter than $stride * $heightDots" }
        val widthMm = widthDots / 8
        require(widthMm <= 0xFFFF) { "widthMm out of range" }

        val lines = ByteArrayOutputStream(heightDots * (stride + 1))
        var encodedDataLength = 0L
        for (y in 0 until heightDots) {
            val rowOffset = y * stride
            val row = raster.copyOfRange(rowOffset, rowOffset + stride)
            val dymo = encodeDymoRow(row, widthDots)
            if (dymo.size < stride) {
                lines.write(ROW_RLE)
                lines.write(dymo)
                encodedDataLength += dymo.size
            } else {
                lines.write(ROW_RAW)
                lines.write(row)
                encodedDataLength += stride
            }
        }
        val rasterLines = lines.toByteArray()
        val rawByteLength = stride.toLong() * heightDots
        val compressionRate = if (rawByteLength == 0L) {
            0
        } else {
            ((encodedDataLength * 100L) / rawByteLength).coerceIn(0L, 255L).toInt()
        }

        val out = ByteArrayOutputStream(rasterLines.size + 1024)
        val widthBytes = u16le(widthMm)

        // Info queries and session setup recovered from the YPL v1 captures.
        out.write(frame(0x01, 0x04, 0x01))
        out.write(frame(0x01, 0x04, 0x01))
        out.write(frame(0x01, 0xB7, 0x01))
        out.write(frame(0x01, 0x07, 0x01))
        out.write(frame(0x01, 0x02, 0x01))
        repeat(6) { out.write(frame(0x05, 0x0B, 0x01)) }
        // Label media (0x00), density 8, start print, first-task paper withdrawal.
        out.write(frame(0x05, 0x20, 0x01, byteArrayOf(0x00)))
        out.write(frame(0x05, 0x11, 0x01, byteArrayOf(0x08)))
        out.write(frame(0x05, 0x19, 0x01))
        out.write(frame(0x05, 0x36, 0x01))
        out.write(frame(0x05, 0x0B, 0x01))
        out.write(frame(0x05, 0x41, 0x04, widthBytes)) // canvas width mm
        out.write(frame(0x05, 0x38, 0x04, widthBytes)) // print width mm
        out.write(frame(0x05, 0x40, 0x04, u16le(0))) // X reference
        out.write(frame(0x05, 0x39, 0x04, byteArrayOf(compressionRate.toByte())))
        out.write(rasterLines)
        // Full trailer: close raster, feed to tear bar, end print, drain status polls.
        out.write(frame(0x05, 0x21, 0x01))
        out.write(frame(0x05, 0x37, 0x01))
        out.write(frame(0x05, 0x1A, 0x01))
        repeat(10) { out.write(frame(0x05, 0x0B, 0x01)) }
        return out.toByteArray()
    }
}
