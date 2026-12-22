package app.openthermalprint.core.printing

import app.openthermalprint.core.model.InkProfile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class InkTemplateEngineTest {

    private fun raster(): RasterImage =
        RasterImage(8, 2, byteArrayOf(0x80.toByte(), 0x40.toByte()))

    @Test
    fun `commands run in init raster feed cut order`() {
        val profile = InkProfile(
            id = "test",
            name = "Test",
            init = listOf("hex 1B 40"),
            raster = listOf("ascii X"),
            feed = listOf("op feed lines=2"),
            cut = listOf("hex 1D 56 00"),
            drainMs = 0,
        )

        val expected = byteArrayOf(
            0x1B, 0x40,
            'X'.code.toByte(),
            0x1B, 0x64, 0x02,
            0x1D, 0x56, 0x00,
        )
        assertArrayEquals(expected, InkTemplateEngine.buildJob(profile, raster()))
    }

    @Test
    fun `hex repeat feed and op commands expand`() {
        val profile = InkProfile(
            id = "test",
            name = "Test",
            init = listOf("op init", "hex 1B40"),
            raster = listOf("repeat 2 ascii A", "feed 5", "unknown"),
            feed = emptyList(),
            cut = emptyList(),
            drainMs = 0,
        )

        val expected = byteArrayOf(
            0x1B, 0x40,
            0x1B, 0x40,
            'A'.code.toByte(), 'A'.code.toByte(),
            0x1B, 0x64, 0x05,
        )
        assertArrayEquals(expected, InkTemplateEngine.buildJob(profile, raster()))
    }

    @Test
    fun `escpos gsv0 style embeds the raster when raster commands are empty`() {
        val profile = InkProfile(
            id = "test",
            name = "Test",
            rasterStyle = "escpos_gsv0",
            feed = emptyList(),
            cut = emptyList(),
        )

        assertArrayEquals(EscPos.raster(raster()), InkTemplateEngine.buildJob(profile, raster()))
    }

    @Test
    fun `row stream style emits raw raster rows`() {
        val profile = InkProfile(
            id = "test",
            name = "Test",
            rasterStyle = "row_stream",
            feed = emptyList(),
            cut = emptyList(),
        )

        assertArrayEquals(raster().data, InkTemplateEngine.buildJob(profile, raster()))
    }

    @Test
    fun `phomemo raster style delegates to the phomemo encoder`() {
        val profile = InkProfile(
            id = "test",
            name = "Test",
            rasterStyle = "phomemo_raster",
            feed = emptyList(),
            cut = emptyList(),
        )

        assertArrayEquals(Phomemo.buildJob(raster()), InkTemplateEngine.buildJob(profile, raster()))
    }

    @Test
    fun `graphics column style emits vertical byte columns per 8-row band`() {
        val data = ByteArray(2 * 10)
        // x=0, y=0 -> first byte of row 0, bit 7.
        data[0] = 0x80.toByte()
        // x=8, y=9 -> second byte of row 9, bit 7 in the raster byte; becomes bit 6 in band 1.
        data[9 * 2 + 1] = 0x80.toByte()
        val tallRaster = RasterImage(16, 10, data)
        val profile = InkProfile(
            id = "test",
            name = "Test",
            rasterStyle = "graphics_column",
            feed = emptyList(),
            cut = emptyList(),
        )

        val expected = ByteArray(tallRaster.width * 2)
        expected[0] = 0x80.toByte()
        expected[tallRaster.width + 8] = 0x40.toByte()
        val actual = InkTemplateEngine.buildJob(profile, tallRaster)

        assertEquals(expected.size, actual.size)
        assertArrayEquals(expected, actual)
    }
}
