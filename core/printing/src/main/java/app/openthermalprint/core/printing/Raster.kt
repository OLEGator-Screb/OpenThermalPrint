package app.openthermalprint.core.printing

import android.graphics.Bitmap
import app.openthermalprint.core.model.Align
import kotlin.math.floor
import kotlin.math.roundToInt

/** 1-bit raster image: bit 1 = black dot, packed MSB-first, rows padded to whole bytes. */
class RasterImage(
    val width: Int,
    val height: Int,
    val data: ByteArray,
) {
    val stride: Int = width / 8

    init {
        require(width > 0) { "width must be positive" }
        require(width % 8 == 0) { "width must be a multiple of 8, was $width" }
        require(height > 0) { "height must be positive" }
        require(data.size == stride * height) { "data size ${data.size} != stride $stride * height $height" }
    }

    fun isBlack(x: Int, y: Int): Boolean {
        val v = data[y * stride + (x shr 3)].toInt()
        return (v shr (7 - (x and 7))) and 1 == 1
    }

    /** Copies [lines] rows starting at [top]. Used to split tall jobs into printable pages. */
    fun sliceVertical(top: Int, lines: Int): RasterImage {
        require(top >= 0 && lines > 0 && top + lines <= height) {
            "Invalid slice top=$top lines=$lines height=$height"
        }
        val from = top * stride
        return RasterImage(width, lines, data.copyOfRange(from, from + lines * stride))
    }

    /** Places this raster in the middle of a wider canvas (width must be a multiple of 8). */
    fun centeredOn(canvasWidth: Int): RasterImage = alignedOn(canvasWidth, Align.CENTER)

    /** Places this raster on the left, in the middle or on the right of a wider canvas. */
    fun alignedOn(canvasWidth: Int, align: Align): RasterImage {
        require(canvasWidth >= width && canvasWidth % 8 == 0)
        if (canvasWidth == width) return this
        val outStride = canvasWidth / 8
        val free = outStride - stride
        val offset = when (align) {
            Align.START -> 0
            Align.CENTER -> free / 2
            Align.END -> free
        }
        val out = ByteArray(outStride * height)
        for (y in 0 until height) {
            System.arraycopy(data, y * stride, out, y * outStride + offset, stride)
        }
        return RasterImage(canvasWidth, height, out)
    }

    /** Places this raster on a [canvasWidth] canvas starting at [offsetDots] from the left. */
    fun placedOn(canvasWidth: Int, offsetDots: Int): RasterImage {
        require(canvasWidth >= width && canvasWidth % 8 == 0)
        val offset = offsetDots.coerceIn(0, canvasWidth - width)
        if (canvasWidth == width && offset == 0) return this
        val outStride = canvasWidth / 8
        val out = ByteArray(outStride * height)
        val byteOffset = offset / 8
        val bitShift = offset % 8
        for (y in 0 until height) {
            val srcRow = y * stride
            val dstRow = y * outStride + byteOffset
            if (bitShift == 0) {
                System.arraycopy(data, srcRow, out, dstRow, stride)
            } else {
                var carry = 0
                for (i in 0 until stride) {
                    val value = data[srcRow + i].toInt() and 0xFF
                    out[dstRow + i] = (carry or (value ushr bitShift)).toByte()
                    carry = (value shl (8 - bitShift)) and 0xFF
                }
                if (byteOffset + stride < outStride) {
                    out[dstRow + stride] = carry.toByte()
                }
            }
        }
        return RasterImage(canvasWidth, height, out)
    }

    /** Adds blank lines above (positive) or trims them (negative), keeping at least one line. */
    fun withTopOffset(dots: Int): RasterImage {
        if (dots == 0) return this
        if (dots > 0) {
            val out = ByteArray(stride * (height + dots))
            System.arraycopy(data, 0, out, stride * dots, data.size)
            return RasterImage(width, height + dots, out)
        }
        val cut = (-dots).coerceAtMost(height - 1)
        return sliceVertical(cut, height - cut)
    }

    companion object {
        fun blank(width: Int, height: Int): RasterImage =
            RasterImage(width, height, ByteArray(width / 8 * height))

        /** Splits a tall raster into evenly sized pages, never exceeding [maxLines] per page. */
        fun splitByHeight(raster: RasterImage, maxLines: Int): List<RasterImage> {
            if (raster.height <= maxLines) return listOf(raster)
            val count = (raster.height + maxLines - 1) / maxLines
            val base = raster.height / count
            val extra = raster.height % count
            val pages = ArrayList<RasterImage>(count)
            var top = 0
            for (i in 0 until count) {
                val lines = base + if (i < extra) 1 else 0
                pages += raster.sliceVertical(top, lines)
                top += lines
            }
            return pages
        }
    }
}

/** Converts the 1-bit raster to an ARGB bitmap for on-screen previews. */
fun RasterImage.toBitmap(): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val rowPixels = IntArray(width)
    val black = android.graphics.Color.BLACK
    val white = android.graphics.Color.WHITE
    for (y in 0 until height) {
        val row = y * stride
        for (x in 0 until width) {
            val bit = (data[row + (x shr 3)].toInt() shr (7 - (x and 7))) and 1
            rowPixels[x] = if (bit == 1) black else white
        }
        bitmap.setPixels(rowPixels, 0, width, 0, y, width, 1)
    }
    return bitmap
}

/** 8-bit grayscale image, 0 = black, 255 = white (stored as unsigned bytes). */
class GrayImage(
    val width: Int,
    val height: Int,
    val lum: ByteArray,
) {
    init {
        require(width > 0 && height > 0) { "invalid image size ${width}x$height" }
        require(lum.size == width * height) { "lum size ${lum.size} != $width * $height" }
    }

    fun value(x: Int, y: Int): Int = lum[y * width + x].toInt() and 0xFF

    /** Scales the image to the requested width, keeping the aspect ratio (bilinear). */
    fun scaledToWidth(newWidth: Int): GrayImage {
        if (newWidth == width) return this
        val newHeight = (height * (newWidth.toFloat() / width)).roundToInt().coerceAtLeast(1)
        val out = ByteArray(newWidth * newHeight)
        val sxRatio = width.toFloat() / newWidth
        val syRatio = height.toFloat() / newHeight
        for (y in 0 until newHeight) {
            var sy = (y + 0.5f) * syRatio - 0.5f
            if (sy < 0f) sy = 0f
            if (sy > height - 1) sy = (height - 1).toFloat()
            val y0 = floor(sy).toInt()
            val y1 = (y0 + 1).coerceAtMost(height - 1)
            val fy = sy - y0
            val row0 = y0 * width
            val row1 = y1 * width
            for (x in 0 until newWidth) {
                var sx = (x + 0.5f) * sxRatio - 0.5f
                if (sx < 0f) sx = 0f
                if (sx > width - 1) sx = (width - 1).toFloat()
                val x0 = floor(sx).toInt()
                val x1 = (x0 + 1).coerceAtMost(width - 1)
                val fx = sx - x0
                val a = (lum[row0 + x0].toInt() and 0xFF) * (1 - fx) + (lum[row0 + x1].toInt() and 0xFF) * fx
                val b = (lum[row1 + x0].toInt() and 0xFF) * (1 - fx) + (lum[row1 + x1].toInt() and 0xFF) * fx
                out[y * newWidth + x] = (a * (1 - fy) + b * fy).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return GrayImage(newWidth, newHeight, out)
    }

    /**
     * Converts to 1-bit using Floyd–Steinberg dithering; width is padded up to a multiple of 8.
     * Error diffusion only needs the current and the next row, so memory stays O(width).
     */
    fun toRaster(): RasterImage {
        val stride = (width + 7) / 8
        val out = ByteArray(stride * height)
        val current = FloatArray(width) { x -> (lum[x].toInt() and 0xFF).toFloat() }
        val next = FloatArray(width)
        for (y in 0 until height) {
            val leftToRight = (y and 1) == 0
            var x = if (leftToRight) 0 else width - 1
            val step = if (leftToRight) 1 else -1
            while (x in 0 until width) {
                val old = current[x]
                val dark = old < 128f
                if (dark) {
                    out[y * stride + (x shr 3)] =
                        (out[y * stride + (x shr 3)].toInt() or (1 shl (7 - (x and 7)))).toByte()
                }
                val err = old - if (dark) 0f else 255f
                val dir = step
                if (x + dir in 0 until width) current[x + dir] += err * 7f / 16f
                if (y + 1 < height) {
                    if (x - dir in 0 until width) next[x - dir] += err * 3f / 16f
                    next[x] += err * 5f / 16f
                    if (x + dir in 0 until width) next[x + dir] += err * 1f / 16f
                }
                x += step
            }
            if (y + 1 < height) {
                val base = (y + 1) * width
                for (i in 0 until width) {
                    current[i] = next[i] + (lum[base + i].toInt() and 0xFF)
                    next[i] = 0f
                }
            }
        }
        return RasterImage(stride * 8, height, out)
    }

    companion object {
        fun fromBitmap(bitmap: Bitmap): GrayImage {
            val w = bitmap.width
            val h = bitmap.height
            val row = IntArray(w)
            val out = ByteArray(w * h)
            for (y in 0 until h) {
                bitmap.getPixels(row, 0, w, 0, y, w, 1)
                val base = y * w
                for (x in 0 until w) {
                    val c = row[x]
                    val a = (c ushr 24) and 0xFF
                    val r = (c ushr 16) and 0xFF
                    val g = (c ushr 8) and 0xFF
                    val b = c and 0xFF
                    val luminance = 0.299f * r + 0.587f * g + 0.114f * b
                    // Composite over white paper.
                    val value = luminance * (a / 255f) + 255f * (1f - a / 255f)
                    out[base + x] = value.roundToInt().coerceIn(0, 255).toByte()
                }
            }
            return GrayImage(w, h, out)
        }
    }
}

/** Converts a rendered label bitmap into a printer-ready raster of the given width in dots. */
object Rasterizer {
    fun prepare(bitmap: Bitmap, targetWidthDots: Int): RasterImage =
        GrayImage.fromBitmap(bitmap).scaledToWidth(targetWidthDots).toRaster()
}
