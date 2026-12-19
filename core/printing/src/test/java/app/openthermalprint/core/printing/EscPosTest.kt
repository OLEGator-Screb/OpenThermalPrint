package app.openthermalprint.core.printing

import org.junit.Assert.assertEquals
import org.junit.Test

class EscPosTest {

    @Test
    fun `tall rasters are emitted as consecutive GS v 0 blocks`() {
        val raster = RasterImage.blank(8, 0x10000)
        val bytes = EscPos.raster(raster)

        assertEquals(0x1D, bytes[0].toInt() and 0xFF)
        assertEquals(0x76, bytes[1].toInt() and 0xFF)
        assertEquals(0x30, bytes[2].toInt() and 0xFF)
        assertEquals(1, bytes[4].toInt() and 0xFF)
        assertEquals(0xFF, bytes[6].toInt() and 0xFF)
        assertEquals(0xFF, bytes[7].toInt() and 0xFF)

        val second = 8 + 0xFFFF
        assertEquals(0x1D, bytes[second].toInt() and 0xFF)
        assertEquals(0x76, bytes[second + 1].toInt() and 0xFF)
        assertEquals(0x30, bytes[second + 2].toInt() and 0xFF)
        assertEquals(1, bytes[second + 4].toInt() and 0xFF)
        assertEquals(1, bytes[second + 6].toInt() and 0xFF)
        assertEquals(0, bytes[second + 7].toInt() and 0xFF)
        assertEquals(8 + 0xFFFF + 8 + 1, bytes.size)
    }
}
