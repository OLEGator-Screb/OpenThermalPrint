package app.openthermalprint.core.printing

import java.io.ByteArrayOutputStream

/** Minimal ESC/POS command builder: init, GS v 0 raster page, feed. */
object EscPos {

    private const val ESC = 0x1B
    private const val GS = 0x1D

    fun initialize(): ByteArray = byteArrayOf(ESC.toByte(), '@'.code.toByte())

    fun alignCenter(): ByteArray = byteArrayOf(ESC.toByte(), 'a'.code.toByte(), 1)

    fun feed(lines: Int): ByteArray =
        byteArrayOf(ESC.toByte(), 'd'.code.toByte(), lines.coerceIn(0, 255).toByte())

    /** GS v 0 height field is 16-bit; taller rasters are emitted as consecutive blocks. */
    const val MAX_PAGE_HEIGHT = 0xFFFF

    /**
     * GS v 0 — print raster bit image. Width is in bytes per row (raster.stride).
     * Rasters taller than [MAX_PAGE_HEIGHT] lines are split into consecutive blocks without
     * adding any feed between them, so the label still prints continuously.
     */
    fun raster(raster: RasterImage): ByteArray {
        val bytesPerRow = raster.stride
        require(bytesPerRow <= 0xFFFF) { "raster is too wide: ${raster.width}" }
        if (raster.height <= MAX_PAGE_HEIGHT) return block(raster, 0, raster.height)
        val out = ByteArrayOutputStream(
            raster.data.size + (raster.height / MAX_PAGE_HEIGHT + 1) * 8,
        )
        var top = 0
        while (top < raster.height) {
            val lines = minOf(MAX_PAGE_HEIGHT, raster.height - top)
            out.write(block(raster, top, lines))
            top += lines
        }
        return out.toByteArray()
    }

    private fun block(raster: RasterImage, top: Int, lines: Int): ByteArray {
        val bytesPerRow = raster.stride
        val header = byteArrayOf(
            GS.toByte(), 'v'.code.toByte(), '0'.code.toByte(), 0,
            (bytesPerRow and 0xFF).toByte(),
            ((bytesPerRow shr 8) and 0xFF).toByte(),
            (lines and 0xFF).toByte(),
            ((lines shr 8) and 0xFF).toByte(),
        )
        val start = top * bytesPerRow
        val end = start + lines * bytesPerRow
        val out = ByteArray(header.size + end - start)
        System.arraycopy(header, 0, out, 0, header.size)
        System.arraycopy(raster.data, start, out, header.size, end - start)
        return out
    }

    fun buildJob(raster: RasterImage, feedLines: Int = 4): ByteArray =
        initialize() + raster(raster) + feed(feedLines)
}
