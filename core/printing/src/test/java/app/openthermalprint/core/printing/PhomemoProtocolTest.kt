package app.openthermalprint.core.printing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhomemoProtocolTest {

    private fun raster(widthDots: Int, height: Int): RasterImage =
        RasterImage(widthDots, height, ByteArray(widthDots / 8 * height))

    @Test
    fun `job has speed density media header, raster header and finish footer`() {
        val job = Phomemo.buildJob(raster(576, 10), PhomemoParams(speed = 4, density = 9))

        val expectedPrefix = byteArrayOf(
            0x1B, 0x4E, 0x0D, 0x04, // speed
            0x1B, 0x4E, 0x04, 0x09, // density
            0x1F, 0x11, 0x0A, // media: labels with gaps
            0x1D, 0x76, 0x30, 0x00, // GS v 0, mode 0
            0x48, 0x00, // 72 bytes per line (576 / 8)
            0x0A, 0x00, // 10 lines
        )
        assertTrue(job.copyOfRange(0, expectedPrefix.size).contentEquals(expectedPrefix))

        val analyzer = job.size - 8
        val expectedFooter = byteArrayOf(
            0x1F, 0xF0.toByte(), 0x05, 0x00,
            0x1F, 0xF0.toByte(), 0x03, 0x00,
        )
        assertTrue(job.copyOfRange(analyzer, job.size).contentEquals(expectedFooter))
        assertEquals(expectedPrefix.size + 72 * 10 + expectedFooter.size, job.size)
    }

    @Test
    fun `tall rasters split into evenly sized pages`() {
        val pages = RasterImage.splitByHeight(raster(384, 5000), 1200)

        assertEquals(listOf(1000, 1000, 1000, 1000, 1000), pages.map { it.height })
        assertEquals(5000, pages.sumOf { it.height })
        pages.forEach { assertEquals(384, it.width) }
    }

    @Test
    fun `drain grows with page height`() {
        assertTrue(Phomemo.drainMs(1200) > Phomemo.drainMs(300))
        assertEquals(600L, Phomemo.drainMs(0))
    }
}
