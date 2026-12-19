package app.openthermalprint.core.printing

import java.io.ByteArrayOutputStream

/** Paper/media setting understood by the Phomemo M110/M120/M220/M221 family. */
enum class PhomemoMedia(val value: Int) {
    /** Die-cut labels with gaps (the default for M220 label rolls). */
    LABEL_GAPS(0x0A),

    /** Continuous thermal tape. */
    CONTINUOUS(0x0B),

    /** Labels with black marks on the back. */
    LABEL_MARKS(0x26),
}

data class PhomemoParams(
    val speed: Int = 5,
    val density: Int = 10,
    val media: PhomemoMedia = PhomemoMedia.LABEL_GAPS,
)

/**
 * Phomemo M110/M120/M220/M221 raster protocol.
 *
 * One job = header (speed, density, media) + one `GS v 0` raster block + footer
 * (`1F F0 05 00`, `1F F0 03 00`). The printer buffers the whole block and keeps
 * feeding paper after the last byte, so the connection must stay open for [drainMs].
 */
object Phomemo {

    const val CHUNK_SIZE = 512
    const val CHUNK_DELAY_MS = 16L
    private const val DRAIN_BASE_MS = 600L
    private const val LINES_PER_SECOND = 120L

    fun buildJob(raster: RasterImage, params: PhomemoParams = PhomemoParams()): ByteArray {
        require(raster.height in 1..0xFFFF) { "Invalid raster height ${raster.height}" }
        require(raster.stride in 1..0xFFFF) { "Invalid raster width ${raster.width}" }
        val out = ByteArrayOutputStream(raster.data.size + 32)
        // Speed, density, media type.
        out.write(byteArrayOf(0x1B, 0x4E, 0x0D, params.speed.coerceIn(1, 5).toByte()))
        out.write(byteArrayOf(0x1B, 0x4E, 0x04, params.density.coerceIn(1, 15).toByte()))
        out.write(byteArrayOf(0x1F, 0x11, params.media.value.toByte()))
        // GS v 0, mode 0, bytes per line, lines.
        out.write(0x1D)
        out.write(0x76)
        out.write(0x30)
        out.write(0x00)
        out.write(raster.stride and 0xFF)
        out.write((raster.stride shr 8) and 0xFF)
        out.write(raster.height and 0xFF)
        out.write((raster.height shr 8) and 0xFF)
        out.write(raster.data)
        // Finish and feed.
        out.write(byteArrayOf(0x1F, 0xF0.toByte(), 0x05, 0x00))
        out.write(byteArrayOf(0x1F, 0xF0.toByte(), 0x03, 0x00))
        return out.toByteArray()
    }

    /** Time the head needs to print [lines] after the last byte was sent. */
    fun drainMs(lines: Int): Long =
        DRAIN_BASE_MS + (lines.coerceAtLeast(0) * 1000L / LINES_PER_SECOND)
}
