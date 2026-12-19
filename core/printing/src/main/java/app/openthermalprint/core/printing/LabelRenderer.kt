package app.openthermalprint.core.printing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import app.openthermalprint.core.model.Align
import app.openthermalprint.core.model.BarcodeType
import app.openthermalprint.core.model.ElementKind
import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.LabelFont
import app.openthermalprint.core.model.LabelSize
import app.openthermalprint.core.model.TextElement
import app.openthermalprint.core.model.normalizeRotation
import app.openthermalprint.core.model.rotatedBoxSize
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Renders label content to monochrome-friendly bitmaps at the printer's dot width.
 *
 * [heightDots] fixes the bitmap to a die-cut label: content that does not fit is clipped.
 * `null` keeps the continuous-roll behaviour and grows the bitmap with the content.
 */
class LabelRenderer(private val context: Context) {

    fun text(text: String, widthDots: Int, heightDots: Int? = null): Bitmap {
        val width = widthDots.coerceAtLeast(64)
        ensureBitmapBudget(width, heightDots ?: LabelSize.MIN_ROLL_HEIGHT_DOTS)
        val padding = paddingFor(width)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = width / 12.8f
            typeface = Typeface.DEFAULT
        }
        val layout = StaticLayout.Builder.obtain(
            text,
            0,
            text.length,
            paint,
            (width - padding * 2).coerceAtLeast(32),
        )
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(4f, 1f)
            .setIncludePad(true)
            .build()
        val contentHeight = (layout.height + padding * 2).coerceAtLeast(64)
        val height = heightDots?.coerceAtLeast(32) ?: contentHeight

        val bitmap = createLabelBitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.save()
        canvas.translate(padding.toFloat(), padding.toFloat())
        layout.draw(canvas)
        canvas.restore()
        return bitmap
    }

    /**
     * Bounding box of one rendered block, in label dots.
     *
     * `left/top/width/height` describe the rotated axis-aligned box. `localLeft/localTop` and
     * `boxWidth/boxHeight` describe the unrotated box that is drawn around `centerX/centerY`.
     */
    data class ElementBounds(
        val id: String,
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int,
        val localLeft: Int = left,
        val localTop: Int = top,
        val boxWidth: Int = width,
        val boxHeight: Int = height,
        val centerX: Float = left + width / 2f,
        val centerY: Float = top + height / 2f,
        val rotation: Float = 0f,
    )

    /** Full label geometry for a design: for roll labels the height grows with the content. */
    data class DesignLayout(
        val widthDots: Int,
        val heightDots: Int,
        val elements: List<ElementBounds>,
    )

    /** Renders an editable label design to a monochrome-friendly bitmap. */
    fun design(design: LabelDesign, widthDots: Int, heightDots: Int? = null): Bitmap {
        val layout = layoutDesign(design, widthDots, heightDots)
        val bitmap = createLabelBitmap(layout.widthDots, layout.heightDots)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        drawDesign(canvas, design, layout)
        return bitmap
    }

    /** Measures the design without drawing it. Shared by the editor and the print pipeline. */
    fun layoutDesign(
        design: LabelDesign,
        widthDots: Int,
        heightDots: Int? = null,
    ): DesignLayout {
        val width = widthDots.coerceAtLeast(64)
        val bounds = design.elements.mapIndexed { index, element ->
            val localLeft = element.xDots.coerceAtLeast(0)
            val boxWidth: Int
            if (element.widthDots > 0) {
                boxWidth = element.widthDots.coerceIn(TextElement.MIN_BOX_DOTS, width)
            } else {
                val available = (width - localLeft).coerceAtLeast(TextElement.MIN_BOX_DOTS)
                val natural = when (element.kind) {
                    ElementKind.QR -> naturalQrSize(element)
                    ElementKind.BARCODE -> naturalBarcodeWidth(element)
                    ElementKind.IMAGE -> IMAGE_AUTO_WIDTH_DOTS
                    ElementKind.TEXT -> naturalTextWidth(element)
                }
                boxWidth = natural.coerceIn(TextElement.MIN_BOX_DOTS, available)
            }
            val boxHeight = when {
                element.heightDots > 0 ->
                    element.heightDots.coerceAtLeast(TextElement.MIN_BOX_DOTS)
                element.kind == ElementKind.QR -> boxWidth
                element.kind == ElementKind.BARCODE -> naturalBarcodeHeight(element)
                element.kind == ElementKind.IMAGE -> imageHeightFor(element, boxWidth)
                else -> textLayout(element, boxWidth, index).height
                    .coerceAtLeast(element.fontSizeDots.coerceAtLeast(8))
            }
            val localTop = element.yDots.coerceAtLeast(0)
            val rotation = normalizeRotation(element.rotation)
            val centerX = localLeft + boxWidth / 2f
            val centerY = localTop + boxHeight / 2f
            val (aabbWidth, aabbHeight) = rotatedBoxSize(
                boxWidth.toFloat(),
                boxHeight.toFloat(),
                rotation,
            )
            ElementBounds(
                id = element.id,
                left = (centerX - aabbWidth / 2f).roundToInt(),
                top = (centerY - aabbHeight / 2f).roundToInt(),
                width = aabbWidth.roundToInt().coerceAtLeast(1),
                height = aabbHeight.roundToInt().coerceAtLeast(1),
                localLeft = localLeft,
                localTop = localTop,
                boxWidth = boxWidth,
                boxHeight = boxHeight,
                centerX = centerX,
                centerY = centerY,
                rotation = rotation,
            )
        }
        val contentBottom = bounds.maxOfOrNull { it.top + it.height } ?: 0
        val computedHeight = if (heightDots != null) {
            heightDots.coerceAtLeast(32)
        } else {
            maxOf(LabelSize.MIN_ROLL_HEIGHT_DOTS, contentBottom + paddingFor(width))
        }
        return DesignLayout(width, computedHeight, bounds)
    }

    /** Draws the design onto an existing canvas (used directly by the editor surface). */
    fun drawDesign(canvas: Canvas, design: LabelDesign, layout: DesignLayout) {
        canvas.save()
        canvas.clipRect(0, 0, layout.widthDots, layout.heightDots)
        design.elements.forEachIndexed { index, element ->
            val bounds = layout.elements.getOrNull(index) ?: return@forEachIndexed
            canvas.save()
            canvas.translate(bounds.centerX, bounds.centerY)
            if (bounds.rotation != 0f) canvas.rotate(bounds.rotation)
            val mirror = (element.kind == ElementKind.TEXT || element.kind == ElementKind.IMAGE) &&
                (element.flipX || element.flipY)
            if (mirror) {
                canvas.scale(
                    if (element.flipX) -1f else 1f,
                    if (element.flipY) -1f else 1f,
                )
            }
            val halfWidth = bounds.boxWidth / 2f
            val halfHeight = bounds.boxHeight / 2f
            canvas.clipRect(-halfWidth, -halfHeight, halfWidth, halfHeight)
            when (element.kind) {
                ElementKind.TEXT -> drawTextBlock(canvas, element, bounds, index)
                ElementKind.QR -> drawQrBlock(canvas, element, bounds)
                ElementKind.BARCODE -> drawBarcodeBlock(canvas, element, bounds)
                ElementKind.IMAGE -> drawImageBlock(canvas, element, bounds)
            }
            canvas.restore()
        }
        canvas.restore()
    }

    private fun drawTextBlock(
        canvas: Canvas,
        element: TextElement,
        bounds: ElementBounds,
        index: Int,
    ) {
        if (element.text.isBlank()) return
        val block = textLayout(element, bounds.boxWidth, index)
        canvas.translate(-bounds.boxWidth / 2f, -bounds.boxHeight / 2f)
        block.draw(canvas)
    }

    private fun drawQrBlock(canvas: Canvas, element: TextElement, bounds: ElementBounds) {
        if (element.text.isBlank()) return
        val side = minOf(bounds.boxWidth, bounds.boxHeight)
        if (side < 8) return
        val qr = qrBitmap(element.text, side) ?: return
        canvas.drawBitmap(qr, -side / 2f, -side / 2f, qrPaint)
    }

    private fun drawBarcodeBlock(canvas: Canvas, element: TextElement, bounds: ElementBounds) {
        if (element.text.isBlank()) return
        val bitmap = barcodeBitmap(
            element.text,
            element.barcodeType,
            bounds.boxWidth.coerceAtLeast(1),
            bounds.boxHeight.coerceAtLeast(1),
        ) ?: return
        val halfWidth = bounds.boxWidth / 2f
        val halfHeight = bounds.boxHeight / 2f
        canvas.drawBitmap(
            bitmap,
            null,
            RectF(-halfWidth, -halfHeight, halfWidth, halfHeight),
            qrPaint,
        )
    }

    private fun drawImageBlock(canvas: Canvas, element: TextElement, bounds: ElementBounds) {
        if (element.imagePath.isBlank() || bounds.boxWidth <= 0 || bounds.boxHeight <= 0) return
        val bitmap = imageBitmap(element.imagePath) ?: return
        val crop = normalizedCrop(element)
        val src = Rect(
            (crop.left * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1),
            (crop.top * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1),
            (crop.right * bitmap.width).roundToInt().coerceIn(1, bitmap.width),
            (crop.bottom * bitmap.height).roundToInt().coerceIn(1, bitmap.height),
        )
        if (src.right <= src.left) src.right = (src.left + 1).coerceAtMost(bitmap.width)
        if (src.bottom <= src.top) src.bottom = (src.top + 1).coerceAtMost(bitmap.height)
        val srcWidth = (src.right - src.left).coerceAtLeast(1)
        val srcHeight = (src.bottom - src.top).coerceAtLeast(1)
        // Scale the cropped photo to fill the local box, cropping the overflow even further.
        val boxWidth = bounds.boxWidth.toFloat()
        val boxHeight = bounds.boxHeight.toFloat()
        val imageAspect = srcWidth.toFloat() / srcHeight
        val boxAspect = boxWidth / boxHeight
        val dstWidth: Float
        val dstHeight: Float
        if (imageAspect > boxAspect) {
            dstHeight = boxHeight
            dstWidth = dstHeight * imageAspect
        } else {
            dstWidth = boxWidth
            dstHeight = dstWidth / imageAspect
        }
        canvas.drawBitmap(
            bitmap,
            src,
            RectF(-dstWidth / 2f, -dstHeight / 2f, dstWidth / 2f, dstHeight / 2f),
            imagePaint,
        )
    }

    private fun normalizedCrop(element: TextElement): RectF {
        val left = element.cropLeft.coerceIn(0f, 1f)
        val top = element.cropTop.coerceIn(0f, 1f)
        val right = element.cropRight.coerceIn(0f, 1f)
        val bottom = element.cropBottom.coerceIn(0f, 1f)
        return RectF(
            left,
            top,
            right.coerceAtLeast(left + 0.01f).coerceAtMost(1f),
            bottom.coerceAtLeast(top + 0.01f).coerceAtMost(1f),
        )
    }

    private fun naturalTextWidth(element: TextElement): Int {
        if (element.text.isEmpty()) {
            return (element.fontSizeDots * 3).coerceAtLeast(48)
        }
        val paint = textPaint(element)
        val widest = element.text.split('\n').maxOfOrNull { paint.measureText(it) } ?: 0f
        return ceil(widest).toInt().coerceAtLeast(1)
    }

    private fun naturalQrSize(element: TextElement): Int =
        (element.fontSizeDots * 4).coerceIn(64, 400)

    private fun naturalBarcodeWidth(element: TextElement): Int =
        (element.fontSizeDots * 6).coerceIn(96, 600)

    private fun naturalBarcodeHeight(element: TextElement): Int =
        (element.fontSizeDots * 2).coerceIn(32, 240)

    private fun imageHeightFor(element: TextElement, boxWidth: Int): Int {
        val bitmap = imageBitmap(element.imagePath) ?: return boxWidth
        val crop = normalizedCrop(element)
        val cropWidth = ((crop.right - crop.left) * bitmap.width).roundToInt().coerceAtLeast(1)
        val cropHeight = ((crop.bottom - crop.top) * bitmap.height).roundToInt().coerceAtLeast(1)
        return (boxWidth.toLong() * cropHeight / cropWidth.coerceAtLeast(1))
            .toInt()
            .coerceAtLeast(TextElement.MIN_BOX_DOTS)
    }

    private fun typefaceFor(element: TextElement): Typeface {
        val style = when {
            element.bold && element.italic -> Typeface.BOLD_ITALIC
            element.bold -> Typeface.BOLD
            element.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val custom = element.fontPath.takeIf { it.isNotBlank() }?.let(::customTypeface)
        if (custom != null) return Typeface.create(custom, style)
        val family = when (element.font) {
            LabelFont.SANS -> "sans-serif"
            LabelFont.CONDENSED -> "sans-serif-condensed"
            LabelFont.SERIF -> "serif"
            LabelFont.MONO -> "monospace"
        }
        return Typeface.create(family, style)
    }

    /** Loads and caches a user font file; a missing or broken file falls back to the built-in font. */
    private fun customTypeface(path: String): Typeface? {
        synchronized(typefaceCache) {
            typefaceCache[path]?.let { return it }
        }
        if (!File(path).isFile) return null
        val typeface = runCatching { Typeface.createFromFile(path) }.getOrNull() ?: return null
        synchronized(typefaceCache) {
            typefaceCache[path] = typeface
        }
        return typeface
    }

    private fun textPaint(element: TextElement): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = element.fontSizeDots
                .coerceAtLeast(TextElement.MIN_FONT_DOTS)
                .toFloat()
            typeface = typefaceFor(element)
        }

    /**
     * Layout creation is expensive and the editor draws every frame while dragging, so layouts
     * are cached by their visible properties. The map is LRU-bounded to keep memory small.
     */
    private fun textLayout(element: TextElement, width: Int, index: Int): StaticLayout {
        val key = LayoutKey(
            text = element.text,
            width = width.coerceAtLeast(8),
            fontSizeDots = element.fontSizeDots.coerceAtLeast(TextElement.MIN_FONT_DOTS),
            bold = element.bold,
            italic = element.italic,
            align = element.align,
            font = element.font,
            fontPath = element.fontPath,
        )
        synchronized(layoutCache) {
            layoutCache[key]?.let { return it }
        }
        val paint = textPaint(element)
        val text = element.text.ifEmpty { " " }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, key.width)
            .setAlignment(
                when (element.align) {
                    Align.START -> Layout.Alignment.ALIGN_NORMAL
                    Align.CENTER -> Layout.Alignment.ALIGN_CENTER
                    Align.END -> Layout.Alignment.ALIGN_OPPOSITE
                },
            )
            .setLineSpacing(2f, 1f)
            .setIncludePad(false)
            .build()
        synchronized(layoutCache) {
            layoutCache[key] = layout
        }
        return layout
    }

    private fun qrBitmap(content: String, size: Int): Bitmap? {
        val key = content to size
        synchronized(qrCache) {
            qrCache[key]?.let { return it }
        }
        val matrix = runCatching {
            QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        }.getOrNull() ?: return null
        val bitmap = matrixToBitmap(matrix)
        synchronized(qrCache) {
            qrCache[key] = bitmap
        }
        return bitmap
    }

    private fun barcodeBitmap(
        content: String,
        type: BarcodeType,
        width: Int,
        height: Int,
    ): Bitmap? {
        val key = BarcodeKey(content, type, width, height)
        synchronized(barcodeCache) {
            barcodeCache[key]?.let { return it }
        }
        val format = when (type) {
            BarcodeType.CODE128 -> BarcodeFormat.CODE_128
            BarcodeType.EAN13 -> BarcodeFormat.EAN_13
            BarcodeType.CODE39 -> BarcodeFormat.CODE_39
        }
        val matrix = runCatching {
            MultiFormatWriter().encode(content, format, width, height)
        }.getOrNull() ?: return null
        val bitmap = matrixToBitmap(matrix)
        synchronized(barcodeCache) {
            barcodeCache[key] = bitmap
        }
        return bitmap
    }

    private fun matrixToBitmap(matrix: com.google.zxing.common.BitMatrix): Bitmap {
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                pixels[row + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun imageBitmap(path: String): Bitmap? {
        if (path.isBlank()) return null
        synchronized(imageCache) {
            imageCache[path]?.let { return it }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_IMAGE_SIDE_PX) {
            sample *= 2
        }
        val decoded = runCatching {
            BitmapFactory.decodeFile(
                path,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            )
        }.getOrNull() ?: return null
        val mono = toMonochrome(decoded)
        synchronized(imageCache) {
            imageCache[path] = mono
        }
        return mono
    }

    /**
     * Converts a photo to pure black-and-white dots with Floyd–Steinberg dithering.
     * Row-streamed so large photos do not need several full-size pixel buffers at once.
     */
    private fun toMonochrome(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val row = IntArray(w)
        val outputRow = IntArray(w)
        val current = FloatArray(w)
        val next = FloatArray(w)
        val mono = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) {
                val c = row[x]
                val a = ((c ushr 24) and 0xFF) / 255f
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                val luminance = 0.299f * r + 0.587f * g + 0.114f * b
                current[x] = luminance * a + 255f * (1f - a) + next[x]
                next[x] = 0f
            }
            val leftToRight = (y and 1) == 0
            var x = if (leftToRight) 0 else w - 1
            val step = if (leftToRight) 1 else -1
            while (x in 0 until w) {
                val old = current[x]
                val dark = old < 128f
                outputRow[x] = if (dark) Color.BLACK else Color.WHITE
                val err = old - if (dark) 0f else 255f
                if (x + step in 0 until w) current[x + step] += err * 7f / 16f
                if (y + 1 < h) {
                    if (x - step in 0 until w) next[x - step] += err * 3f / 16f
                    next[x] += err * 5f / 16f
                    if (x + step in 0 until w) next[x + step] += err * 1f / 16f
                }
                x += step
            }
            mono.setPixels(outputRow, 0, w, 0, y, w, 1)
        }
        bitmap.recycle()
        return mono
    }

    private data class LayoutKey(
        val text: String,
        val width: Int,
        val fontSizeDots: Int,
        val bold: Boolean,
        val italic: Boolean,
        val align: Align,
        val font: LabelFont,
        val fontPath: String,
    )

    private val typefaceCache = object : LinkedHashMap<String, Typeface>(8, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, Typeface>?,
        ): Boolean = size > MAX_TYPEFACE_CACHE
    }

    private val layoutCache = object : LinkedHashMap<LayoutKey, StaticLayout>(32, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<LayoutKey, StaticLayout>?,
        ): Boolean = size > MAX_LAYOUT_CACHE
    }

    private val qrCache = object : LinkedHashMap<Pair<String, Int>, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Pair<String, Int>, Bitmap>?,
        ): Boolean = size > MAX_QR_CACHE
    }

    private data class BarcodeKey(
        val content: String,
        val type: BarcodeType,
        val width: Int,
        val height: Int,
    )

    private val barcodeCache = object : LinkedHashMap<BarcodeKey, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<BarcodeKey, Bitmap>?,
        ): Boolean = size > MAX_QR_CACHE
    }

    private val imageCache = object : LinkedHashMap<String, Bitmap>(4, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, Bitmap>?,
        ): Boolean = size > MAX_IMAGE_CACHE
    }

    private val qrPaint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
    }

    private val imagePaint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
    }

    fun testLabel(
        printerName: String,
        driverLabel: String,
        widthDots: Int,
        heightDots: Int? = null,
    ): Bitmap {
        val width = widthDots.coerceAtLeast(64)
        ensureBitmapBudget(width, heightDots ?: LabelSize.MIN_ROLL_HEIGHT_DOTS)
        val padding = paddingFor(width)
        val textWidth = (width - padding * 2).coerceAtLeast(32)
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = width / 11.3f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = width / 14.5f
            typeface = Typeface.DEFAULT
        }
        val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = width / 17.5f
            typeface = Typeface.DEFAULT
        }

        val title = "OpenThermalPrint test print"
        val titleLayout = centeredLayout(title, titlePaint, textWidth)
        val nameLayout = centeredLayout(printerName, bodyPaint, textWidth)
        val driverLayout = centeredLayout(driverLabel, smallPaint, textWidth)
        val dateLayout = centeredLayout(date, smallPaint, textWidth)

        val basicHeight = padding + titleLayout.height + GAP_TITLE + nameLayout.height + padding
        val fullTextHeight = basicHeight + GAP_SECTION + driverLayout.height + GAP_SECTION +
            dateLayout.height

        // On a short label drop decoration first, then the QR, instead of clipping mid-glyph.
        var showDetails = true
        var qrSize = desiredQrSize(width)
        if (heightDots != null) {
            showDetails = heightDots >= fullTextHeight + GAP_QR
            if (showDetails) {
                val available = heightDots - fullTextHeight - GAP_QR - padding
                qrSize = minOf(qrSize, available)
            } else {
                qrSize = 0
            }
        }
        val qr = qrSize.takeIf { it >= MIN_QR_DOTS }?.let { size ->
            runCatching {
                QRCodeWriter().encode("https://openthermalprint.app", BarcodeFormat.QR_CODE, size, size)
            }.getOrNull()
        }

        val contentHeight = (if (showDetails) fullTextHeight else basicHeight) +
            (qr?.let { GAP_QR + it.height } ?: 0) + padding
        val height = (heightDots ?: contentHeight).coerceAtLeast(32)

        val bitmap = createLabelBitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = (width / 128f).coerceAtLeast(2f)
        }
        canvas.drawRoundRect(
            RectF(6f, 6f, width - 6f, height - 6f),
            width / 40f,
            width / 40f,
            border,
        )

        var y = padding.toFloat()
        y = draw(canvas, titleLayout, y)
        y += GAP_TITLE
        y = draw(canvas, nameLayout, y)
        if (showDetails) {
            y += GAP_SECTION
            y = draw(canvas, driverLayout, y)
            y += GAP_SECTION
            y = draw(canvas, dateLayout, y)
        }
        if (qr != null) {
            y += GAP_QR
            drawQr(canvas, qr, y, width)
        }
        return bitmap
    }

    private fun draw(canvas: Canvas, layout: StaticLayout, top: Float): Float {
        canvas.save()
        canvas.translate(0f, top)
        layout.draw(canvas)
        canvas.restore()
        return top + layout.height
    }

    private fun drawQr(canvas: Canvas, qr: com.google.zxing.common.BitMatrix, top: Float, width: Int) {
        val left = (width - qr.width) / 2
        val paint = Paint().apply { color = Color.BLACK }
        canvas.save()
        canvas.translate(left.toFloat(), top)
        for (x in 0 until qr.width) {
            for (y in 0 until qr.height) {
                if (qr.get(x, y)) {
                    canvas.drawRect(
                        x.toFloat(),
                        y.toFloat(),
                        (x + 1).toFloat(),
                        (y + 1).toFloat(),
                        paint,
                    )
                }
            }
        }
        canvas.restore()
    }

    private fun centeredLayout(text: String, paint: Paint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, TextPaint(paint), width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(true)
            .build()

    private fun paddingFor(widthDots: Int): Int = (widthDots / 24).coerceAtLeast(8)

    private fun ensureBitmapBudget(width: Int, height: Int) {
        val pixels = width.toLong() * height.coerceAtLeast(1).toLong()
        if (pixels > LabelSize.MAX_BITMAP_PIXELS) {
            throw IllegalStateException(
                "Label is too large to render safely (${width}×${height} dots). " +
                    "Reduce the label width or height.",
            )
        }
    }

    private fun createLabelBitmap(width: Int, height: Int): Bitmap {
        ensureBitmapBudget(width, height)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    }

    private fun desiredQrSize(widthDots: Int): Int =
        (widthDots * 0.45f).roundToInt().coerceIn(MIN_QR_DOTS, MAX_QR_DOTS)

    private companion object {
        const val GAP_TITLE = 10
        const val GAP_SECTION = 8
        const val GAP_QR = 14
        const val MIN_QR_DOTS = 72
        const val MAX_QR_DOTS = 220
        const val MAX_LAYOUT_CACHE = 64
        const val MAX_TYPEFACE_CACHE = 16
        const val MAX_QR_CACHE = 8
        const val MAX_IMAGE_CACHE = 8
        const val MAX_IMAGE_SIDE_PX = 1024
        const val IMAGE_AUTO_WIDTH_DOTS = 160
    }
}
