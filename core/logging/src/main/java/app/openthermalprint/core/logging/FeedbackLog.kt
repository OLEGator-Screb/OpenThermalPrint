package app.openthermalprint.core.logging

/**
 * Builds the sanitized diagnostic log tail attached to a failed-print feedback report.
 *
 * Printer names, Bluetooth addresses, hosts/IP addresses, URLs and secret-like values are
 * redacted before the text leaves the device. The payload is limited to the most recent
 * [MAX_UPLOAD_BYTES] bytes of valid UTF-8 so it always fits the feedback endpoint.
 */
object FeedbackLog {

    const val MAX_UPLOAD_BYTES = 96 * 1024

    private val quotedName = Regex("""(?i)\b(printer|printerName|name)="[^"\r\n]*"""")
    private val deviceValue = Regex("""(?i)\bdevice=[^\s,;]+""")
    private val addressValue = Regex("""(?i)\b(address|host)=[^\s,;]+""")
    private val pairedDevicesLine = Regex("""(?i)\b(paired devices=\d+: )\S.*""")
    private val urlValue = Regex("""(?i)\burl=\S+""")
    private val secretValue = Regex("""(?i)\b(password|passwd|token|secret|api[_-]?key)=[^\s,;]+""")
    private val macAddress = Regex("""(?i)(?<![0-9a-f])(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}(?![0-9a-f])""")
    private val ipv4Address = Regex(
        """(?<![\d.])(?:25[0-5]|2[0-4]\d|1?\d?\d)(?:\.(?:25[0-5]|2[0-4]\d|1?\d?\d)){3}(?![\d.])""",
    )
    private val ipv6Full = Regex("""(?i)(?<![0-9a-f:])(?:[0-9a-f]{1,4}:){7}[0-9a-f]{1,4}(?![0-9a-f:])""")
    private val ipv6Compressed = Regex(
        """(?i)(?<![0-9a-f:])(?:[0-9a-f]{1,4}:){1,7}:(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4}){0,6})?(?![0-9a-f:])""",
    )
    private val bracketedIpv6 = Regex("""(?i)\[[0-9a-f:]*:[0-9a-f:]*]""")

    /** Returns the recent diagnostic log with sensitive values redacted. */
    fun build(): String {
        val raw = AppLog.readAll()
        if (raw.isBlank()) return ""
        return truncateTail(redact(raw), MAX_UPLOAD_BYTES).trim()
    }

    /** Redacts printer names, addresses, hosts, URLs and secret-like fields from [text]. */
    fun redact(text: String): String {
        var result = text
        result = pairedDevicesLine.replace(result) { "${it.groupValues[1]}<redacted>" }
        result = quotedName.replace(result) { "${it.groupValues[1]}=\"<redacted>\"" }
        result = deviceValue.replace(result, "device=<redacted>")
        result = addressValue.replace(result) { "${it.groupValues[1]}=<redacted>" }
        result = urlValue.replace(result, "url=<redacted>")
        result = secretValue.replace(result) { "${it.groupValues[1]}=<redacted>" }
        result = bracketedIpv6.replace(result, "[<ip>]")
        result = ipv6Full.replace(result, "<ip>")
        result = ipv6Compressed.replace(result, "<ip>")
        result = ipv4Address.replace(result, "<ip>")
        result = macAddress.replace(result, "<mac>")
        if (result.any { it.isISOControl() && it != '\n' && it != '\r' && it != '\t' }) {
            result = buildString(result.length) {
                result.forEach { ch ->
                    if (ch == '\n' || ch == '\r' || ch == '\t' || !ch.isISOControl()) append(ch)
                }
            }
        }
        return result
    }

    /** Keeps at most [maxBytes] bytes of the end of [text], on a UTF-8 boundary. */
    fun truncateTail(text: String, maxBytes: Int): String {
        require(maxBytes > 0) { "maxBytes must be positive" }
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= maxBytes) return text

        val marker = "[... earlier log truncated ...]\n"
        val markerBytes = marker.toByteArray(Charsets.UTF_8).size
        val budget = (maxBytes - markerBytes).coerceAtLeast(0)
        var start = bytes.size - budget
        while (start < bytes.size && (bytes[start].toInt() and 0xC0) == 0x80) {
            start++
        }
        var tail = String(bytes, start, bytes.size - start, Charsets.UTF_8)
        val firstNewline = tail.indexOf('\n')
        if (firstNewline in 0 until tail.length - 1) {
            tail = tail.substring(firstNewline + 1)
        }
        return marker + tail
    }
}
