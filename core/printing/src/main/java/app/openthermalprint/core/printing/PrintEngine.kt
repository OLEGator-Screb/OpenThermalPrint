package app.openthermalprint.core.printing

import android.content.Context
import android.graphics.Bitmap
import app.openthermalprint.core.data.InkPluginRepository
import app.openthermalprint.core.model.Align
import app.openthermalprint.core.model.DOTS_PER_MM
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.LabelSize
import app.openthermalprint.core.model.PrinterConfig
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

sealed interface PrintContent {
    data class Text(val text: String) : PrintContent
    data class Label(val design: LabelDesign) : PrintContent
    data class TestLabel(val printerName: String) : PrintContent
}

sealed interface PrintProgress {
    data object Preparing : PrintProgress
    data object Connecting : PrintProgress
    data class Sending(val sentBytes: Int, val totalBytes: Int) : PrintProgress
    data object Done : PrintProgress
}

/** Renders content to a 1-bit raster, encodes a driver-specific job and streams it to the printer. */
class PrintEngine(
    private val context: Context,
    private val inkPlugins: InkPluginRepository,
    private val apkPlugins: ApkPluginHost,
) {

    private val renderer = LabelRenderer(context)

    /**
     * Raster exactly as it will be sent: rendered at the label width and aligned on the print
     * head when the label is narrower than the paper. Shared by printing and the live preview.
     *
     * A label wider than the print head is kept at its own width (drivers encode the raster
     * width themselves), so horizontal alignment is skipped for it.
     */
    fun render(printer: PrinterConfig, content: PrintContent): RasterImage {
        val raster = renderLabel(printer, content)
        if (raster.width > printer.paperWidthDots) {
            return raster.withTopOffset(printer.offsetYMm * DOTS_PER_MM)
        }
        val base = when (printer.labelAlign) {
            Align.START -> 0
            Align.CENTER -> (printer.paperWidthDots - raster.width) / 2
            Align.END -> printer.paperWidthDots - raster.width
        }
        val left = (base + printer.offsetXMm * DOTS_PER_MM)
            .coerceIn(0, printer.paperWidthDots - raster.width)
        return raster
            .placedOn(printer.paperWidthDots, left)
            .withTopOffset(printer.offsetYMm * DOTS_PER_MM)
    }

    /** Raster of the label itself, without the paper margins around it. */
    private fun renderLabel(printer: PrinterConfig, content: PrintContent): RasterImage {
        val labelWidthDots = printer.labelWidthDots
        val labelHeightDots = printer.labelHeightDots
        val canvasHeight = (labelHeightDots ?: LabelSize.MIN_ROLL_HEIGHT_DOTS).toLong()
        if (labelWidthDots.toLong() * canvasHeight > LabelSize.MAX_BITMAP_PIXELS) {
            throw IllegalStateException(
                "Label is too large to render safely ($labelWidthDots×$canvasHeight dots). " +
                    "Reduce the label width or height.",
            )
        }
        val bitmap = when (content) {
            is PrintContent.Text -> renderer.text(content.text, labelWidthDots, labelHeightDots)
            is PrintContent.Label -> renderer.design(content.design, labelWidthDots, labelHeightDots)
            is PrintContent.TestLabel -> renderer.testLabel(
                printerName = content.printerName,
                driverLabel = driverLabel(printer.driverId),
                widthDots = labelWidthDots,
                heightDots = labelHeightDots,
            )
        }
        return try {
            Rasterizer.prepare(bitmap, labelWidthDots)
        } finally {
            bitmap.recycle()
        }
    }

    /** Downscaled ARGB preview of the exact 1-bit label, safe to show in Compose. */
    fun preview(
        printer: PrinterConfig,
        content: PrintContent,
        maxHeightPx: Int = 720,
    ): Bitmap {
        val bitmap = renderLabel(printer, content).toBitmap()
        if (bitmap.height <= maxHeightPx) return bitmap
        val scale = maxHeightPx.toFloat() / bitmap.height
        val targetWidth = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, maxHeightPx, true)
        bitmap.recycle()
        return scaled
    }

    suspend fun print(
        printer: PrinterConfig,
        content: PrintContent,
        onProgress: (PrintProgress) -> Unit = {},
    ) {
        onProgress(PrintProgress.Preparing)
        val raster = withContext(Dispatchers.Default) { render(printer, content) }

        // Niimbot talks its own request/response BLE protocol with notifications.
        if (Drivers.usesNiimbotProtocol(printer.driverId)) {
            onProgress(PrintProgress.Connecting)
            val client = NiimbotPrinter(context, printer)
            client.print(raster) { fraction ->
                val done = (fraction * 1000f).roundToInt()
                onProgress(PrintProgress.Sending(done, 1000))
            }
            onProgress(PrintProgress.Done)
            return
        }

        val pages = withContext(Dispatchers.Default) { encodePages(printer, raster) }
        val totalBytes = pages.sumOf { it.bytes.size }
        val transport = TransportFactory.create(context, printer)
        try {
            onProgress(PrintProgress.Connecting)
            transport.connect()
            onProgress(PrintProgress.Sending(0, totalBytes))
            var sentBefore = 0
            pages.forEach { page ->
                val onPageProgress: (Int) -> Unit = { sent ->
                    onProgress(PrintProgress.Sending(sentBefore + sent, totalBytes))
                }
                val packets = page.packets
                if (packets != null) {
                    transport.writePackets(packets, onPageProgress)
                } else {
                    transport.write(page.bytes, onPageProgress)
                }
                sentBefore += page.bytes.size
                // Phomemo/Cat printers keep feeding paper after the last byte.
                if (page.drainMs > 0) delay(page.drainMs)
            }
            onProgress(PrintProgress.Done)
        } finally {
            runCatching { transport.close() }
        }
    }

    private suspend fun encodePages(printer: PrinterConfig, raster: RasterImage): List<EncodedPage> =
        when {
            Drivers.isTemplateDriver(printer.driverId) -> {
                val profile = inkPlugins.findProfile(printer.driverId)
                    ?: throw IllegalStateException("Protocol plugin is missing or disabled")
                listOf(EncodedPage(InkTemplateEngine.buildJob(profile, raster), profile.drainMs))
            }
            Drivers.isPluginDriver(printer.driverId) -> {
                val jobJson = "{\"width\":${raster.width},\"height\":${raster.height},\"stride\":${raster.stride}}"
                val bytes = withContext(Dispatchers.IO) {
                    apkPlugins.encode(printer.driverId, raster, jobJson)
                }
                listOf(EncodedPage(bytes, 0L))
            }
            printer.usesPhomemoProtocol ->
                RasterImage.splitByHeight(raster, Drivers.maxPageHeightDots(printer.driverId))
                    .map { page ->
                        EncodedPage(Phomemo.buildJob(page), Phomemo.drainMs(page.height))
                    }
            Drivers.usesCatProtocol(printer.driverId) -> {
                val packets = CatPrinter.buildPackets(raster)
                val bytes = ByteArray(packets.sumOf { it.size })
                var offset = 0
                for (p in packets) {
                    System.arraycopy(p, 0, bytes, offset, p.size)
                    offset += p.size
                }
                listOf(EncodedPage(bytes, 900L, packets))
            }
            Drivers.usesTsplProtocol(printer.driverId) ->
                listOf(EncodedPage(Tspl.buildJob(printer, raster), 400L))
            Drivers.usesCpclProtocol(printer.driverId) ->
                listOf(EncodedPage(Cpcl.buildJob(printer, raster), 400L))
            else -> listOf(EncodedPage(EscPos.buildJob(raster), 0L))
        }

    private data class EncodedPage(
        val bytes: ByteArray,
        val drainMs: Long,
        val packets: List<ByteArray>? = null,
    )

    private fun driverLabel(driverId: String): String = when (driverId) {
        Drivers.ESC_POS_58 -> "ESC/POS · 58 mm"
        Drivers.ESC_POS_80 -> "ESC/POS · 80 mm"
        Drivers.PHOMEMO_M110 -> "Phomemo M110 · 48 mm"
        Drivers.PHOMEMO_M220 -> "Phomemo M220 · 72 mm"
        Drivers.PHOMEMO_M221 -> "Phomemo M221 · 72 mm"
        Drivers.NIIMBOT_B1 -> "Niimbot B1 / B21 · 48 mm"
        Drivers.NIIMBOT_B21S -> "Niimbot B21S · 48 mm"
        Drivers.NIIMBOT_D11 -> "Niimbot D11 / D11S · 12 mm"
        Drivers.NIIMBOT_D110 -> "Niimbot D110 · 12 mm"
        Drivers.CAT_MEOW -> "Cat / Meow · 48 mm"
        Drivers.TSPL_58 -> "TSPL · 58 mm"
        Drivers.TSPL_80 -> "TSPL · 80 mm"
        Drivers.CPCL_58 -> "CPCL · 58 mm"
        Drivers.CPCL_80 -> "CPCL · 80 mm"
        else -> inkPlugins.findProfile(driverId)?.name ?: driverId
    }
}
