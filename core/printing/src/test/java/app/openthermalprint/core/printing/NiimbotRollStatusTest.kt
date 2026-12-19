package app.openthermalprint.core.printing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NiimbotRollStatusTest {

    @Test
    fun `rfid payload is parsed including barcode, counters and label type`() {
        val barcode = "6972842743589".toByteArray()
        val serial = "EMULATEDROLL".toByteArray()
        val payload = byteArrayOf(
            0xE0.toByte(), 0x04, 0x01, 0x50, 0x12, 0x34, 0x56, 0x78,
            barcode.size.toByte(),
        ) + barcode + byteArrayOf(serial.size.toByte()) + serial +
            byteArrayOf(0x00, 155.toByte(), 0x00, 10, 1)

        val info = parseNiimbotRfidInfo(payload)
        assertNotNull(info)

        assertEquals("6972842743589", info!!.barcode)
        assertEquals("EMULATEDROLL", info.serialNumber)
        assertEquals(155, info.totalLabels)
        assertEquals(10, info.usedLabels)
        assertEquals(1, info.labelType)
        assertNull(info.capacity)
    }

    @Test
    fun `one byte rfid answer means no tag`() {
        assertNull(parseNiimbotRfidInfo(byteArrayOf(0)))
        assertNull(parseNiimbotRfidInfo(byteArrayOf(1)))
        assertNull(parseNiimbotRfidInfo(byteArrayOf(0, 1, 2)))
    }

    @Test
    fun `paper info payload reports width, label length and gap in millimetres`() {
        val payload = u16(32) + // gap pixels
            u16(320) + // total height pixels
            byteArrayOf(1) + // paper type: labels with gaps
            u16(40) + // gap 4.0 mm
            u16(400) + // total height 40.0 mm
            u16(96) + // width pixels
            u16(120) + // width 12.0 mm
            byteArrayOf(0) + // direction
            u16(0) +
            u16(0)

        assertEquals(18, payload.size)
        val info = parseNiimbotPaperInfo(payload)
        assertNotNull(info)

        assertEquals(1, info!!.labelType)
        assertEquals(4f, info.gapHeightMm, 0.001f)
        assertEquals(12f, info.widthMm, 0.001f)
        assertEquals(40f, info.labelHeightMm, 0.001f)
        assertTrue(info.hasSize)

        val withGapIncluded = parseNiimbotPaperInfo(payload, totalHeightIncludesGap = true)
        assertNotNull(withGapIncluded)
        assertEquals(36f, withGapIncluded!!.labelHeightMm, 0.001f)
    }

    @Test
    fun `short paper info answer is ignored`() {
        assertNull(parseNiimbotPaperInfo(byteArrayOf(0, 0, 0, 0)))
        assertNull(parseNiimbotPaperInfo(ByteArray(17)))
    }

    @Test
    fun `advanced2 heartbeat reports battery, lid, paper and tag sensor`() {
        val closed = parseNiimbotHeartbeat(
            0xD9,
            byteArrayOf(0x0F, 0xD1.toByte(), 0x04, 0x4D, 0x00, 0x00, 0x01, 0, 0, 0, 0),
        )
        assertEquals(100, closed?.batteryPercent)
        assertEquals(true, closed?.lidClosed)
        assertEquals(true, closed?.paperInserted)
        assertEquals(true, closed?.paperRfidSuccess)

        val openNoTag = parseNiimbotHeartbeat(
            0xD9,
            byteArrayOf(0x0F, 0xD1.toByte(), 0x01, 0x4D, 0x01, 0x01, 0x00, 0, 0, 0, 0),
        )
        assertEquals(25, openNoTag?.batteryPercent)
        assertEquals(false, openNoTag?.lidClosed)
        assertEquals(false, openNoTag?.paperInserted)
        assertEquals(false, openNoTag?.paperRfidSuccess)
        assertNull(parseNiimbotHeartbeat(0xD9, ByteArray(8)))
    }

    @Test
    fun `advanced1 heartbeat lengths are parsed safely`() {
        val data13 = byteArrayOf(
            0, 0, 0, 0, 0, 0, 0, 0, 0,
            0, // lid closed
            0x04, // 100%
            0, // paper inserted
            1, // tag read
        )
        val info = parseNiimbotHeartbeat(0xDD, data13)
        assertEquals(100, info?.batteryPercent)
        assertEquals(true, info?.lidClosed)
        assertEquals(true, info?.paperInserted)
        assertEquals(true, info?.paperRfidSuccess)
        assertNull(parseNiimbotHeartbeat(0xDD, ByteArray(11)))
    }

    @Test
    fun `firmware and model id responses are parsed`() {
        val info = byteArrayOf(0x04, 0x01, 0x04, 0x17, 0x00, 0x60, 0x02, 0x02, 0x01, 0x00)
        assertEquals("4.23", parseNiimbotFirmware(info))
        assertEquals(785, parseNiimbotModelId(byteArrayOf(0x03, 0x11)))
        assertEquals(0x03 shl 8, parseNiimbotModelId(byteArrayOf(0x03)))
        assertNull(parseNiimbotModelId(ByteArray(0)))
        assertNull(parseNiimbotFirmware(byteArrayOf(1, 2)))
    }

    private fun u16(value: Int): ByteArray =
        byteArrayOf(((value shr 8) and 0xFF).toByte(), (value and 0xFF).toByte())
}
