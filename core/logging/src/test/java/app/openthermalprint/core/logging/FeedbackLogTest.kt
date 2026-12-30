package app.openthermalprint.core.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackLogTest {

    @Test
    fun redactsPrinterNamesAddressesHostsUrlsAndSecrets() {
        val raw = """
            2026-12-30 14:22:33.123 I/PrintService: job failed id=7 printer="Office LabelWriter"
            2026-12-30 14:22:33.124 I/SppTransport: connect start device=AA:BB:CC:DD:EE:FF name="Kitchen Printer"
            2026-12-30 14:22:33.125 I/TcpTransport: connect start host=192.168.1.42:9100
            2026-12-30 14:22:33.126 I/Printers: paired devices=2: Foo/AA:BB:CC:DD:EE:FF, Bar/11:22:33:44:55:66
            2026-12-30 14:22:33.127 I/PrintEngine: content=TestLabel(printerName="My Printer")
            2026-12-30 14:22:33.128 W/Catalog: url=https://secret.example/feed?token=abc
            2026-12-30 14:22:33.129 I/App: password=hunter2 api_key=xyz
            2026-12-30 14:22:33.130 I/Net: peer=[2001:db8::1] and 2001:0db8:85a3:0000:0000:8a2e:0370:7334
        """.trimIndent()

        val redacted = FeedbackLog.redact(raw)

        listOf(
            "Office LabelWriter",
            "Kitchen Printer",
            "My Printer",
            "AA:BB:CC:DD:EE:FF",
            "11:22:33:44:55:66",
            "192.168.1.42",
            "secret.example",
            "hunter2",
            "xyz",
            "2001:db8::1",
            "2001:0db8:85a3:0000:0000:8a2e:0370:7334",
        ).forEach { sensitive ->
            assertFalse("log still contains $sensitive", redacted.contains(sensitive))
        }
        assertTrue(redacted.contains("printer=\"<redacted>\""))
        assertTrue(redacted.contains("name=\"<redacted>\""))
        assertTrue(redacted.contains("device=<redacted>"))
        assertTrue(redacted.contains("host=<redacted>"))
        assertTrue(redacted.contains("paired devices=2: <redacted>"))
        assertTrue(redacted.contains("url=<redacted>"))
        assertTrue(redacted.contains("password=<redacted>"))
        assertTrue(redacted.contains("api_key=<redacted>"))
        assertTrue(redacted.contains("[<ip>]"))
        assertTrue(redacted.contains("2026-12-30 14:22:33.123"))
        assertTrue(redacted.contains("job failed id=7"))
    }

    @Test
    fun stripsDisallowedControlCharactersButKeepsWhitespace() {
        val redacted = FeedbackLog.redact("bad\u0000nul\u0001ctrl\tok\r\nnext\u007f")
        assertEquals("badnulctrl\tok\r\nnext", redacted)
    }

    @Test
    fun keepsOrdinaryDiagnosticLines() {
        val raw = "2026-12-30 14:22:33.123 I/PrintEngine: print ok driver=phomemo_m220 elapsedMs=42"
        assertEquals(raw, FeedbackLog.redact(raw))
    }

    @Test
    fun truncatesToUtf8TailAtLineBoundary() {
        val lines = buildString {
            repeat(80) { append("2026-12-30 14:22:33.123 I/Print: строка $it\n") }
        }
        val tail = FeedbackLog.truncateTail(lines, maxBytes = 512)

        assertTrue(tail.startsWith("[... earlier log truncated ...]\n"))
        assertTrue(tail.toByteArray(Charsets.UTF_8).size <= 512)
        assertTrue(tail.endsWith("строка 79\n"))
        assertFalse(tail.contains('\uFFFD'))
    }

    @Test
    fun leavesShortLogUnchanged() {
        val raw = "line one\nline two\n"
        assertEquals(raw, FeedbackLog.truncateTail(raw, maxBytes = 512))
    }
}
