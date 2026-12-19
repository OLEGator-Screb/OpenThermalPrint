package app.openthermalprint.core.printing

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import app.openthermalprint.core.model.Drivers
import org.junit.Test

class CatAndNiimbotProtocolTest {

    private fun raster(widthDots: Int, height: Int, row: ByteArray): RasterImage {
        val out = ByteArray(widthDots / 8 * height)
        for (y in 0 until height) {
            System.arraycopy(row, 0, out, y * (widthDots / 8), row.size)
        }
        return RasterImage(widthDots, height, out)
    }

    @Test
    fun `niimbot packet has frame head, length, xor checksum and tail`() {
        assertArrayEquals(
            byteArrayOf(
                0x55, 0x55, 0x21, 0x01, 0x03, 0x23, 0xAA.toByte(), 0xAA.toByte(),
            ),
            NiimbotPrinter.packet(0x21, byteArrayOf(0x03)),
        )
    }

    @Test
    fun `B21S uses the V4 task and 384 dot page geometry`() {
        assertEquals(NiimbotPrinter.PrintTask.V4, NiimbotPrinter.taskFor(Drivers.NIIMBOT_B21S))
        assertEquals(NiimbotPrinter.PrintTask.V4, NiimbotPrinter.taskFor(Drivers.NIIMBOT_B1))
        assertEquals(NiimbotPrinter.PrintTask.D110, NiimbotPrinter.taskFor(Drivers.NIIMBOT_D110))
        assertEquals(
            NiimbotPrinter.PrintTask.OLD_D11,
            NiimbotPrinter.taskFor(Drivers.NIIMBOT_D11),
        )
    }

    @Test
    fun `B21S V4 start and page size payloads match niimbluelib`() {
        assertArrayEquals(
            byteArrayOf(0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00),
            NiimbotPrinter.printStartV4Data(1),
        )
        assertArrayEquals(
            byteArrayOf(
                0x00, 0xF0.toByte(), // 240 rows
                0x01, 0x80.toByte(), // 384 dots
                0x00, 0x01, // 1 copy
            ),
            NiimbotPrinter.pageSizeV4Data(240, 384, 1),
        )
        assertEquals(14, NiimbotPrinter.packet(0x01, NiimbotPrinter.printStartV4Data(1)).size)
        assertEquals(
            13,
            NiimbotPrinter.packet(0x13, NiimbotPrinter.pageSizeV4Data(240, 384, 1)).size,
        )
    }

    @Test
    fun `cat packet carries crc8 over payload and ff terminator`() {
        assertArrayEquals(
            byteArrayOf(
                0x51, 0x78, 0xBD.toByte(), 0x00, 0x01, 0x00, 0x20, 0xE0.toByte(), 0xFF.toByte(),
            ),
            CatPrinter.packet(0xBD, intArrayOf(0x20)),
        )
    }

    @Test
    fun `cat rle splits runs longer than 127 dots`() {
        assertArrayEquals(intArrayOf(0x7F, 0x7F, 0x7F, 0x03), CatPrinter.runLengthEncode(ByteArray(48)))
        assertArrayEquals(
            intArrayOf(0xFF, 0xFF, 0xFF, 0x83),
            CatPrinter.runLengthEncode(ByteArray(48) { 0xFF.toByte() }),
        )
    }

    @Test
    fun `cat uses raw bitmap with bit reversal when rle is longer`() {
        val row = ByteArray(48) { 0xAA.toByte() }
        val packets = CatPrinter.buildPackets(raster(384, 1, row))
        val draw = packets[packets.size - 3]
        assertEquals(0xA2, draw[2].toInt() and 0xFF)
        assertEquals(48, ((draw[4].toInt() and 0xFF) or ((draw[5].toInt() and 0xFF) shl 8)))
        for (i in 0 until 48) {
            assertEquals(0x55, draw[6 + i].toInt() and 0xFF)
        }
    }

    @Test
    fun `cat job starts with state query and ends with feed`() {
        val packets = CatPrinter.buildPackets(raster(384, 2, ByteArray(48)))
        assertEquals(0xA3, packets.first()[2].toInt() and 0xFF)
        assertEquals(0xA4, packets[1][2].toInt() and 0xFF)
        assertEquals(0xA1, packets.last()[2].toInt() and 0xFF)
    }

    @Test
    fun `cat clips a raster wider than the head instead of crashing`() {
        val row = ByteArray(64) { 0xAA.toByte() }
        val packets = CatPrinter.buildPackets(raster(512, 1, row))
        val draw = packets[packets.size - 3]
        assertEquals(0xA2, draw[2].toInt() and 0xFF)
        assertEquals(48, ((draw[4].toInt() and 0xFF) or ((draw[5].toInt() and 0xFF) shl 8)))
        for (i in 0 until 48) {
            assertEquals(0x55, draw[6 + i].toInt() and 0xFF)
        }
    }
}
