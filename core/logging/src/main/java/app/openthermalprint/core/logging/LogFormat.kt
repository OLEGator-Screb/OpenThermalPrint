package app.openthermalprint.core.logging

/** Compact uppercase hex preview for wire-level diagnostics. */
fun hexPreview(bytes: ByteArray?, maxBytes: Int = 48): String {
    if (bytes == null || bytes.isEmpty()) return "<empty>"
    val shown = bytes.size.coerceAtMost(maxBytes)
    val hex = buildString(shown * 3) {
        for (i in 0 until shown) {
            if (i > 0) append(' ')
            val value = bytes[i].toInt() and 0xFF
            append(HEX[value ushr 4])
            append(HEX[value and 0x0F])
        }
    }
    return if (bytes.size > shown) "$hex …(+${bytes.size - shown} B)" else hex
}

private const val HEX = "0123456789ABCDEF"
