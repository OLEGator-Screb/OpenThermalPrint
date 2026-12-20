package app.openthermalprint.flashtoyyplplugin

import org.junit.Assert.assertEquals
import org.junit.Test

class YplEncoderTest {

    private fun hex(value: String): ByteArray {
        val clean = value.replace(" ", "")
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    @Test
    fun crcMatchesYplVectors() {
        assertEquals(0x5c73542d, YplEncoder.crc32(hex("050b010000")))
        assertEquals(0xf190e2bb.toInt(), YplEncoder.crc32(hex("0104010000")))
        assertEquals(0xfec2f091.toInt(), YplEncoder.crc32(hex("053904010013")))
    }

    @Test
    fun frameMatchesCapturedCommand() {
        assertEquals("1a010500050b0100002d54735ca1", toHex(YplEncoder.frame(0x05, 0x0B, 0x01)))
    }

    @Test
    fun blankRowUsesRleAndComputesCompressionRate() {
        val stream = YplEncoder.encode(ByteArray(50), 400, 1, 50)
        val marker = indexOf(stream, hex("1a0105000521010000"))
        assertEquals(true, marker > 0)
        assertEquals("187f7f7f0f", toHex(stream.copyOfRange(marker - 5, marker)))

        // 4 encoded data bytes / 50 raw bytes = 8 %
        assertEquals(true, indexOf(stream, frameHex(0x05, 0x39, 0x04, "08")) >= 0)
        // Canvas width and print width both carry 50 mm (0x0032 LE).
        assertEquals(true, indexOf(stream, frameHex(0x05, 0x41, 0x04, "3200")) >= 0)
        assertEquals(true, indexOf(stream, frameHex(0x05, 0x38, 0x04, "3200")) >= 0)
        // Beginning of stream is the recovered 01 04 info query.
        assertEquals("1a0105000104010000", toHex(stream.copyOfRange(0, 9)))
    }

    @Test
    fun verticalLineRowUsesRle() {
        val row = ByteArray(50)
        for (x in 198 until 202) {
            row[x / 8] = (row[x / 8].toInt() or (1 shl (7 - (x % 8)))).toByte()
        }
        val stream = YplEncoder.encode(row, 400, 1, 50)
        val trailer = indexOf(stream, hex("1a0105000521010000"))
        assertEquals("187f45837f45", toHex(stream.copyOfRange(trailer - 6, trailer)))
    }

    @Test
    fun incompressibleRowFallsBackToRawMarker() {
        val stream = YplEncoder.encode(byteArrayOf(0x55), 8, 1, 1)
        val trailer = indexOf(stream, hex("1a0105000521010000"))
        assertEquals("1655", toHex(stream.copyOfRange(trailer - 2, trailer)))
    }

    private fun frameHex(group: Int, command: Int, io: Int, payloadHex: String): ByteArray {
        val frame = YplEncoder.frame(group, command, io, hex(payloadHex))
        return byteArrayOf(0x1A, 0x01) + frame.copyOfRange(2, frame.size)
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun toHex(bytes: ByteArray): String =
        bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
}
