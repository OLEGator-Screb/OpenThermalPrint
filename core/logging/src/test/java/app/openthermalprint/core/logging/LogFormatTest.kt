package app.openthermalprint.core.logging

import org.junit.Assert.assertEquals
import org.junit.Test

class LogFormatTest {

    @Test
    fun formatsShortByteArray() {
        assertEquals("00 1A FF", hexPreview(byteArrayOf(0x00, 0x1A, 0xFF.toByte())))
    }

    @Test
    fun truncatesLongByteArray() {
        assertEquals("00 01 …(+2 B)", hexPreview(byteArrayOf(0, 1, 2, 3), maxBytes = 2))
    }

    @Test
    fun handlesEmptyInput() {
        assertEquals("<empty>", hexPreview(ByteArray(0)))
        assertEquals("<empty>", hexPreview(null))
    }
}
