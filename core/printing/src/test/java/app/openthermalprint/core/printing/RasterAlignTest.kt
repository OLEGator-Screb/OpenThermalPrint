package app.openthermalprint.core.printing

import app.openthermalprint.core.model.Align
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RasterAlignTest {

    private fun raster(widthDots: Int, height: Int): RasterImage =
        RasterImage(widthDots, height, ByteArray(widthDots / 8 * height) { 0xFF.toByte() })

    @Test
    fun `center places the raster in the middle`() {
        val aligned = raster(64, 2).alignedOn(128, Align.CENTER)

        assertEquals(128, aligned.width)
        assertEquals(2, aligned.height)
        for (y in 0 until 2) {
            val row = y * 16
            assertEquals(0, aligned.data[row].toInt())
            assertEquals(0xFF, aligned.data[row + 4].toInt() and 0xFF)
            assertEquals(0, aligned.data[row + 12].toInt())
        }
    }

    @Test
    fun `start hugs the left edge`() {
        val aligned = raster(64, 1).alignedOn(128, Align.START)

        assertEquals(0xFF, aligned.data[0].toInt() and 0xFF)
        assertEquals(0, aligned.data[15].toInt())
    }

    @Test
    fun `end hugs the right edge`() {
        val aligned = raster(64, 1).alignedOn(128, Align.END)

        assertEquals(0, aligned.data[0].toInt())
        assertEquals(0xFF, aligned.data[15].toInt() and 0xFF)
    }

    @Test
    fun `same width returns the raster unchanged`() {
        val original = raster(64, 1)

        assertEquals(original, original.alignedOn(64, Align.END))
    }

    @Test
    fun `placedOn shifts by whole bytes`() {
        val original = RasterImage(16, 1, byteArrayOf(0xA0.toByte(), 0x50.toByte()))
        val placed = original.placedOn(32, 8)

        assertEquals(32, placed.width)
        assertEquals(
            listOf(0x00, 0xA0, 0x50, 0x00),
            placed.data.map { it.toInt() and 0xFF },
        )
    }

    @Test
    fun `placedOn shifts by partial bits`() {
        val original = RasterImage(16, 1, byteArrayOf(0xA0.toByte(), 0x50.toByte()))
        val placed = original.placedOn(32, 4)

        assertEquals(
            listOf(0x0A, 0x05, 0x00, 0x00),
            placed.data.map { it.toInt() and 0xFF },
        )
    }

    @Test
    fun `default render path is byte-identical to centering`() {
        val label = raster(320, 40)
        val oldWay = label.alignedOn(576, Align.CENTER)
        val newWay = label
            .placedOn(576, (576 - label.width) / 2)
            .withTopOffset(0)

        assertEquals(oldWay.width, newWay.width)
        assertEquals(oldWay.height, newWay.height)
        assertTrue(oldWay.data.contentEquals(newWay.data))
    }

    @Test
    fun `top offset adds and trims blank lines`() {
        val original = RasterImage(8, 2, byteArrayOf(0x01, 0x02))

        val padded = original.withTopOffset(2)
        assertEquals(4, padded.height)
        assertEquals(listOf(0x00, 0x00, 0x01, 0x02), padded.data.map { it.toInt() })

        val trimmed = original.withTopOffset(-1)
        assertEquals(1, trimmed.height)
        assertEquals(listOf(0x02), trimmed.data.map { it.toInt() })
    }
}
