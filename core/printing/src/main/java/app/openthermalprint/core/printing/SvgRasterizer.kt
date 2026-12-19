package app.openthermalprint.core.printing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.caverock.androidsvg.SVG
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Converts imported SVG files to white-background PNG bitmaps for label image blocks. */
object SvgRasterizer {

    /** Detects SVG by MIME type, name or the XML content itself. */
    fun isSvg(file: File, displayName: String?, mimeType: String?): Boolean {
        if (mimeType?.contains("svg", ignoreCase = true) == true) return true
        if (displayName?.endsWith(".svg", ignoreCase = true) == true) return true
        if (file.length() > MAX_SVG_BYTES) return false
        val prefix = runCatching {
            file.inputStream().use { input ->
                val buffer = ByteArray(512)
                val read = input.read(buffer)
                if (read <= 0) "" else String(buffer, 0, read, Charsets.UTF_8)
            }
        }.getOrDefault("")
        return prefix.contains("<svg", ignoreCase = true)
    }

    /**
     * Rasterizes [source] into [target] as PNG and returns its pixel size. Returns `null` when
     * the document has no usable size or cannot be parsed.
     */
    fun rasterize(source: File, target: File, maxSide: Int = 1200): Pair<Int, Int>? {
        if (source.length() > MAX_SVG_BYTES) return null
        val svg = runCatching {
            source.inputStream().use { SVG.getFromInputStream(it) }
        }.getOrNull() ?: return null
        val documentWidth = svg.documentWidth
        val documentHeight = svg.documentHeight
        if (!documentWidth.isFinite() || !documentHeight.isFinite() ||
            documentWidth <= 0f || documentHeight <= 0f
        ) {
            return null
        }
        val documentMax = max(documentWidth, documentHeight)
        // Small icons are rendered bigger so they stay sharp on the 203 dpi print head.
        val targetMax = min(maxSide.toFloat(), max(documentMax, 512f))
        val scale = targetMax / documentMax
        val width = ceil(documentWidth * scale).toInt().coerceIn(1, maxSide)
        val height = ceil(documentHeight * scale).toInt().coerceIn(1, maxSide)
        return runCatching {
            val picture = svg.renderToPicture(width, height)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            canvas.drawPicture(picture)
            FileOutputStream(target).use { output ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    error("Cannot write PNG")
                }
            }
            bitmap.recycle()
            width to height
        }.getOrNull()
    }

    private const val MAX_SVG_BYTES = 8L * 1024 * 1024
}
