package app.openthermalprint.core.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.serialization.Serializable

@JvmInline
value class PrinterId(val value: String)

/** Physical link used to talk to a printer. */
@Serializable
enum class TransportType {
    SPP,
    BLE,
    TCP,
}

/** Where a driver profile comes from. */
enum class DriverSource {
    /** Shipped inside the app (ESC/POS, Phomemo). */
    BUILTIN,

    /** Declarative JSON profile, distributed in a plain ZIP protocol pack. */
    TEMPLATE,

    /** Encoder provided by a separate APK plugin. */
    PLUGIN,
}

/** Built-in driver profile identifiers. */
object Drivers {
    const val ESC_POS_58 = "escpos_58" // 58 mm paper, 384 dots
    const val ESC_POS_80 = "escpos_80" // 80 mm paper, 576 dots
    const val PHOMEMO_M110 = "phomemo_m110" // M110 / M120 / M200 family, 48 mm, 384 dots
    const val PHOMEMO_M220 = "phomemo_m220" // 72 mm, 576 dots
    const val PHOMEMO_M221 = "phomemo_m221" // 72 mm, 576 dots
    const val NIIMBOT_B1 = "niimbot_b1" // B1 / B21 / B2, 48 mm, 384 dots, V4 task
    const val NIIMBOT_B21S = "niimbot_b21s" // B21S, 48 mm, 384 dots, B1/V4 task
    const val NIIMBOT_D11 = "niimbot_d11" // D11 / D11S, 12 mm, 96 dots
    const val NIIMBOT_D110 = "niimbot_d110" // D110, 12 mm, 96 dots
    const val CAT_MEOW = "cat_meow" // Cat / Meow GB01, GB02, MX06…, 48 mm, 384 dots
    const val TSPL_58 = "tspl_58" // TSPL label printers, 58 mm, 384 dots
    const val TSPL_80 = "tspl_80" // TSPL label printers, 80 mm, 576 dots
    const val CPCL_58 = "cpcl_58" // CPCL label printers, 58 mm, 384 dots
    const val CPCL_80 = "cpcl_80" // CPCL label printers, 80 mm, 576 dots

    private const val TEMPLATE_PREFIX = "template."
    private const val PLUGIN_PREFIX = "plugin."
    const val BUILTIN_PREFIX = "builtin."

    fun templateDriverId(packId: String, profileId: String, widthDots: Int): String =
        "$TEMPLATE_PREFIX$packId:$profileId:$widthDots"

    fun pluginDriverId(packageName: String, driverId: String, widthDots: Int): String =
        "$PLUGIN_PREFIX$packageName:$driverId:$widthDots"

    fun isTemplateDriver(driverId: String): Boolean = driverId.startsWith(TEMPLATE_PREFIX)

    fun isPluginDriver(driverId: String): Boolean = driverId.startsWith(PLUGIN_PREFIX)

    /** Driver entry from the expanded built-in model catalog (TiMini/CatLabel/etc.). */
    fun isBuiltinDriver(driverId: String): Boolean = driverId.startsWith(BUILTIN_PREFIX)

    /** True when the model has been verified on real hardware (M220 and B21S only). */
    fun isModelTested(driverId: String): Boolean =
        driverId == PHOMEMO_M220 || driverId == NIIMBOT_B21S || BuiltinCatalog.spec(driverId)?.tested == true

    fun builtinSpec(driverId: String): BuiltinDriverSpec? = BuiltinCatalog.spec(driverId)

    fun protocolFamily(driverId: String): PrinterProtocolFamily? = BuiltinCatalog.spec(driverId)?.family

    /** Package of an APK plugin encoded in a `plugin.<package>:<driver>:<width>` driver id. */
    fun pluginPackage(driverId: String): String? = driverId
        .takeIf(::isPluginDriver)
        ?.removePrefix(PLUGIN_PREFIX)
        ?.substringBefore(':')
        ?.takeIf { it.isNotBlank() }

    /** Local driver id of an APK plugin encoded in `plugin.<package>:<driver>:<width>`. */
    fun pluginLocalDriver(driverId: String): String? = driverId
        .takeIf(::isPluginDriver)
        ?.removePrefix(PLUGIN_PREFIX)
        ?.substringAfter(':', "")
        ?.substringBefore(':')
        ?.takeIf { it.isNotBlank() }

    private fun encodedWidth(driverId: String): Int? {
        if (!isTemplateDriver(driverId) && !isPluginDriver(driverId)) return null
        return driverId.substringAfterLast(':').toIntOrNull()?.takeIf { it in 64..576 }
    }

    fun paperWidthDots(driverId: String): Int {
        encodedWidth(driverId)?.let { return it }
        BuiltinCatalog.spec(driverId)?.let { return it.widthDots }
        return when (driverId) {
            ESC_POS_80, PHOMEMO_M220, PHOMEMO_M221, TSPL_80, CPCL_80 -> 576
            NIIMBOT_D11, NIIMBOT_D110 -> 96
            else -> 384
        }
    }

    fun usesTsplProtocol(driverId: String): Boolean =
        driverId.startsWith("tspl_") ||
            BuiltinCatalog.spec(driverId)?.family in setOf(
                PrinterProtocolFamily.TSPL,
                PrinterProtocolFamily.TOPRINT_TSPL,
                PrinterProtocolFamily.ELEPH_TSPL,
            )

    fun usesCpclProtocol(driverId: String): Boolean =
        driverId.startsWith("cpcl_") || BuiltinCatalog.spec(driverId)?.family == PrinterProtocolFamily.CPCL

    /**
     * Phomemo firmware only buffers a limited number of lines per job; taller rasters are
     * split into pages. ESC/POS printers accept a single tall block.
     */
    fun maxPageHeightDots(driverId: String): Int {
        BuiltinCatalog.spec(driverId)?.let { spec ->
            if (spec.pageHeightDots > 0) return spec.pageHeightDots
        }
        return when (driverId) {
            PHOMEMO_M110 -> 2400
            PHOMEMO_M220, PHOMEMO_M221 -> 1200
            else -> Int.MAX_VALUE
        }
    }

    /** Phomemo's ESC/POS-like format with its own header/footer, see [app.openthermalprint.core.printing.Phomemo]. */
    fun usesPhomemoProtocol(driverId: String): Boolean =
        driverId.startsWith("phomemo_") ||
            BuiltinCatalog.spec(driverId)?.family in setOf(
                PrinterProtocolFamily.PHOMEMO,
                PrinterProtocolFamily.PRINTMASTER,
                PrinterProtocolFamily.PHOMEMO_P12,
                PrinterProtocolFamily.PHOMEMO_D,
                PrinterProtocolFamily.PHOMEMO_M04,
            )

    /** Niimbot BLE protocol (packets 55 55 … AA AA, custom print sequence). */
    fun usesNiimbotProtocol(driverId: String): Boolean =
        driverId.startsWith("niimbot_") || BuiltinCatalog.spec(driverId)?.family == PrinterProtocolFamily.NIIMBOT

    /** Cat / Meow BLE protocol (packets 51 78 … FF, RLE rows). */
    fun usesCatProtocol(driverId: String): Boolean =
        driverId == CAT_MEOW || BuiltinCatalog.spec(driverId)?.family == PrinterProtocolFamily.CAT_TINY

    /** Best-effort driver guess from a Bluetooth device name. */
    fun detectFromName(name: String?): String =
        PrinterModels.detect(name)?.driverId ?: ESC_POS_58
}

/** Thermal printers are 203 dpi ≈ 8 dots per millimetre. */
const val DOTS_PER_MM = 8

/**
 * Physical label on the roll.
 *
 * [widthMm] `0` means "use the printer's full printable width"; [heightMm] `0` means a
 * continuous roll where the label is as tall as the printed content. Height `> 0` turns the
 * job into a fixed-size label, so the raster matches the die-cut stock exactly.
 */
@Serializable
data class LabelSize(
    val widthMm: Int = 0,
    val heightMm: Int = 0,
) {
    val isRoll: Boolean get() = heightMm <= 0

    /**
     * Width in dots, rounded down to whole bytes. `widthMm <= 0` means the print head width;
     * otherwise the explicit width is used even when it is wider than the print head.
     */
    fun widthDots(paperWidthDots: Int): Int = widthDotsFor(widthMm, paperWidthDots)

    fun heightDots(): Int? = heightDotsFor(heightMm)

    /** Whether the label fits the bitmap memory budget. */
    fun fitsBitmapBudget(paperWidthDots: Int): Boolean =
        fitsBitmapBudget(widthMm, heightMm, paperWidthDots)

    companion object {
        val ROLL = LabelSize()

        const val MIN_WIDTH_MM = 10
        const val MIN_HEIGHT_MM = 5
        const val MAX_HEIGHT_MM = 300
        const val MIN_ROLL_HEIGHT_DOTS = 160

        /** Upper bound for the ARGB label bitmap + raster pipeline (about 8 megapixels). */
        const val MAX_BITMAP_PIXELS = 8_000_000L

        fun widthDotsFor(widthMm: Int, paperWidthDots: Int): Int {
            if (widthMm <= 0) return paperWidthDots
            val raw = (widthMm.toLong() * DOTS_PER_MM)
                .coerceIn(64L, Int.MAX_VALUE.toLong())
                .toInt()
            return raw / 8 * 8
        }

        fun heightDotsFor(heightMm: Int): Int? =
            if (heightMm <= 0) {
                null
            } else {
                (heightMm.toLong() * DOTS_PER_MM)
                    .coerceIn(32L, Int.MAX_VALUE.toLong())
                    .toInt()
            }

        /** Maximum height in dots for a continuous roll at the given width. */
        fun maxHeightDotsForWidthDots(widthDots: Int): Int =
            (MAX_BITMAP_PIXELS / widthDots.coerceAtLeast(64))
                .coerceIn(MIN_ROLL_HEIGHT_DOTS.toLong(), Int.MAX_VALUE.toLong())
                .toInt()

        /** Maximum height in millimetres at the given label width before hitting the memory cap. */
        fun maxHeightMmFor(widthMm: Int, paperWidthDots: Int): Int {
            val widthDots = widthDotsFor(widthMm, paperWidthDots).coerceAtLeast(64)
            val maxDots = (MAX_BITMAP_PIXELS / widthDots).coerceAtLeast(32L)
            return (maxDots / DOTS_PER_MM).toInt().coerceAtLeast(MIN_HEIGHT_MM)
        }

        /** Maximum width in millimetres that still fits the default roll canvas. */
        fun maxRollWidthMm(): Int =
            ((MAX_BITMAP_PIXELS / MIN_ROLL_HEIGHT_DOTS) / DOTS_PER_MM)
                .toInt()
                .coerceAtLeast(MIN_WIDTH_MM)

        /**
         * Checks that the label bitmap stays inside [MAX_BITMAP_PIXELS]. `heightMm <= 0` means a
         * continuous roll and validates the minimum roll canvas instead.
         */
        fun fitsBitmapBudget(widthMm: Int, heightMm: Int, paperWidthDots: Int): Boolean {
            val widthDots = widthDotsFor(widthMm, paperWidthDots).coerceAtLeast(64)
            val heightDots = if (heightMm <= 0) {
                MIN_ROLL_HEIGHT_DOTS.toLong()
            } else {
                heightMm.toLong() * DOTS_PER_MM
            }
            return widthDots.toLong() * heightDots <= MAX_BITMAP_PIXELS
        }

        /** Clamps user input to the user-configured range. */
        fun custom(
            widthMm: Int,
            heightMm: Int,
            maxWidthMm: Int,
            maxHeightMm: Int = MAX_HEIGHT_MM,
        ): LabelSize = LabelSize(
            widthMm = widthMm.coerceIn(MIN_WIDTH_MM, maxWidthMm.coerceAtLeast(MIN_WIDTH_MM)),
            heightMm = if (heightMm <= 0) {
                0
            } else {
                heightMm.coerceIn(
                    MIN_HEIGHT_MM,
                    maxHeightMm.coerceAtLeast(MIN_HEIGHT_MM),
                )
            },
        )
    }
}

/** Common die-cut sizes, filtered per print-head width in the UI. */
object LabelPresets {
    val ALL: List<LabelSize> = listOf(
        LabelSize(40, 30),
        LabelSize(40, 60),
        LabelSize(48, 30),
        LabelSize(50, 30),
        LabelSize(50, 50),
        LabelSize(60, 40),
        LabelSize(70, 50),
        LabelSize(72, 50),
    )

    fun forPaperWidth(paperWidthDots: Int): List<LabelSize> =
        ALL.filter { it.widthMm * DOTS_PER_MM <= paperWidthDots }
}

/** A printer recognised from its advertised/Bluetooth name. */
data class PrinterModel(
    val name: String,
    val driverId: String,
    val manufacturer: PrinterManufacturer = PrinterManufacturer.GENERIC,
)

/** Vendor/family groups shown by the "choose model" flow. */
enum class PrinterManufacturer {
    PHOMEMO,
    NIIMBOT,
    CAT_MEOW,
    V5,
    LUCK,
    MARKLIFE,
    PERIPAGE,
    TOPRINT,
    ELEPH,
    FUNNY_LX,
    INSTAPRINT,
    YK_ASTRA,
    ESC_POS,
    TSPL,
    CPCL,
    PLUGIN,
    GENERIC,
}

/** Model detection for the printers OpenThermalPrint ships drivers for. */
object PrinterModels {

    private val LEGACY: List<PrinterModel> = listOf(
        PrinterModel("Phomemo M110/M120", Drivers.PHOMEMO_M110, PrinterManufacturer.PHOMEMO),
        PrinterModel("Phomemo M220", Drivers.PHOMEMO_M220, PrinterManufacturer.PHOMEMO),
        PrinterModel("Phomemo M221", Drivers.PHOMEMO_M221, PrinterManufacturer.PHOMEMO),
        PrinterModel("ESC/POS 58 mm", Drivers.ESC_POS_58, PrinterManufacturer.ESC_POS),
        PrinterModel("ESC/POS 80 mm", Drivers.ESC_POS_80, PrinterManufacturer.ESC_POS),
        PrinterModel("TSPL 58 mm", Drivers.TSPL_58, PrinterManufacturer.TSPL),
        PrinterModel("TSPL 80 mm", Drivers.TSPL_80, PrinterManufacturer.TSPL),
        PrinterModel("CPCL 58 mm", Drivers.CPCL_58, PrinterManufacturer.CPCL),
        PrinterModel("CPCL 80 mm", Drivers.CPCL_80, PrinterManufacturer.CPCL),
        PrinterModel("Niimbot B1 / B21 / B2", Drivers.NIIMBOT_B1, PrinterManufacturer.NIIMBOT),
        PrinterModel("Niimbot B21S", Drivers.NIIMBOT_B21S, PrinterManufacturer.NIIMBOT),
        PrinterModel("Niimbot D11 / D11S", Drivers.NIIMBOT_D11, PrinterManufacturer.NIIMBOT),
        PrinterModel("Niimbot D110", Drivers.NIIMBOT_D110, PrinterManufacturer.NIIMBOT),
        PrinterModel("Cat / Meow (GB01, GB02, MX06…)", Drivers.CAT_MEOW, PrinterManufacturer.CAT_MEOW),
    )

    val ALL: List<PrinterModel> = LEGACY + BuiltinCatalog.models()

    fun models(manufacturer: PrinterManufacturer): List<PrinterModel> =
        ALL.filter { it.manufacturer == manufacturer }

    fun fromDriver(driverId: String): PrinterModel? =
        ALL.firstOrNull { it.driverId == driverId }
            ?: BuiltinCatalog.spec(driverId)?.let {
                PrinterModel(it.displayName, it.driverId, it.manufacturer)
            }

    /**
     * Manufacturer shown in printer setup/settings for a saved driver id. ZIP protocol packs
     * and APK plugins use `template.*` / `plugin.*` ids and belong to the Plugins group.
     */
    fun manufacturerFor(driverId: String): PrinterManufacturer =
        fromDriver(driverId)?.manufacturer
            ?: if (Drivers.isTemplateDriver(driverId) || Drivers.isPluginDriver(driverId)) {
                PrinterManufacturer.PLUGIN
            } else {
                PrinterManufacturer.GENERIC
            }

    /**
     * Older builds routed B21S to the 96-dot D110 profile. Move saved printers whose name
     * still identifies a B21S to its own 384-dot V4 profile.
     */
    fun migrateLegacyDriver(driverId: String, name: String?): String =
        if (driverId == Drivers.NIIMBOT_D110 && name?.contains("B21S", ignoreCase = true) == true) {
            Drivers.NIIMBOT_B21S
        } else {
            driverId
        }

    fun detect(deviceName: String?): PrinterModel? {
        val upper = deviceName?.uppercase().orEmpty()
        if (upper.isBlank()) return null
        return when {
            "M221" in upper -> ALL.first { it.driverId == Drivers.PHOMEMO_M221 }
            "M220" in upper -> ALL.first { it.driverId == Drivers.PHOMEMO_M220 }
            "M110" in upper || "M120" in upper ->
                ALL.first { it.driverId == Drivers.PHOMEMO_M110 }
            "B21S" in upper -> ALL.first { it.driverId == Drivers.NIIMBOT_B21S }
            "D110" in upper -> ALL.first { it.driverId == Drivers.NIIMBOT_D110 }
            "D11" in upper -> ALL.first { it.driverId == Drivers.NIIMBOT_D11 }
            "NIIMBOT" in upper || "B21" in upper || "B1" in upper ->
                ALL.first { it.driverId == Drivers.NIIMBOT_B1 }
            "CAT" in upper || "MEOW" in upper || "GB01" in upper || "GB02" in upper ||
                "GB03" in upper || "MX05" in upper || "MX06" in upper || "MX10" in upper ->
                ALL.first { it.driverId == Drivers.CAT_MEOW }
            else -> BuiltinCatalog.detect(deviceName)
        }
    }
}

/** A printer saved by the user. Serialized as JSON in [app.openthermalprint.core.data.PrinterRepository]. */
@Serializable
data class PrinterConfig(
    val id: String,
    val name: String,
    val driverId: String = Drivers.ESC_POS_58,
    val transport: TransportType = TransportType.SPP,
    /** MAC address for SPP/BLE, host name for TCP. */
    val address: String = "",
    val port: Int = 9100,
    /** Optional BLE characteristic override (advanced / experiments). */
    val serviceUuid: String? = null,
    val writeUuid: String? = null,
    val labelSize: LabelSize = LabelSize.ROLL,
    /** Where the label sits on the paper when it is narrower than the print head. */
    val labelAlign: Align = Align.CENTER,
    /** Fine calibration in millimetres: shifts the label from the chosen edge. */
    val offsetXMm: Int = 0,
    val offsetYMm: Int = 0,
    /** User limit for label width in mm; `0` uses the print-head width. */
    val labelMaxWidthMm: Int = 0,
    /** User limit for label height in mm. */
    val labelMaxHeightMm: Int = LabelSize.MAX_HEIGHT_MM,
    /** Last battery charge read from the printer (percent), if known. */
    val batteryPercent: Int? = null,
    val createdAt: Long = 0L,
) {
    val paperWidthDots: Int get() = Drivers.paperWidthDots(driverId)
    val usesPhomemoProtocol: Boolean get() = Drivers.usesPhomemoProtocol(driverId)
    val labelWidthDots: Int get() = labelSize.widthDots(paperWidthDots)
    val labelHeightDots: Int? get() = labelSize.heightDots()
    val detectedModel: PrinterModel? get() = PrinterModels.detect(name)

    /** Effective maximum label width: the user limit, or the print head when unset. */
    val maxLabelWidthMm: Int
        get() {
            val headMm = (paperWidthDots / DOTS_PER_MM).coerceAtLeast(LabelSize.MIN_WIDTH_MM)
            return if (labelMaxWidthMm > 0) {
                labelMaxWidthMm.coerceAtLeast(LabelSize.MIN_WIDTH_MM)
            } else {
                headMm
            }
        }

    /** Effective maximum label height chosen by the user. */
    val maxLabelHeightMm: Int
        get() = labelMaxHeightMm.coerceAtLeast(LabelSize.MIN_HEIGHT_MM)
}

/** Metadata of a custom translation pack installed by the user. */
data class TranslationInfo(
    val id: String,
    val name: String,
    val languageTag: String,
    val keyCount: Int,
    val builtin: Boolean = false,
)

@Serializable
enum class Align { START, CENTER, END }

/** How the printer battery charge is shown in the app. */
enum class BatteryDisplay { TEXT, BAR }

/** What a label block shows. */
@Serializable
enum class ElementKind { TEXT, QR, BARCODE, IMAGE }

/** Linear barcode symbologies supported by the label renderer. */
@Serializable
enum class BarcodeType { CODE128, EAN13, CODE39 }

/** Built-in typeface choices for text blocks. */
@Serializable
enum class LabelFont { SANS, CONDENSED, SERIF, MONO }

/** Where an installed font file came from. */
@Serializable
enum class FontSource { FILE, GOOGLE }

/** A font file installed by the user and stored in app storage. */
@Serializable
data class InstalledFont(
    val id: String,
    val name: String,
    val path: String,
    val source: FontSource = FontSource.FILE,
)

/**
 * One editable block on a label. Coordinates and size are in printer dots.
 *
 * [kind] selects text, a QR code or an image. For a QR code [text] is its payload and for an
 * image [imagePath] points to a local copy of the picture. [widthDots] and [heightDots] equal
 * `0` when the box fits the content automatically; a positive value is a manual size.
 */
@Serializable
data class TextElement(
    val id: String,
    val kind: ElementKind = ElementKind.TEXT,
    val text: String = "",
    val imagePath: String = "",
    val xDots: Int = 0,
    val yDots: Int = 0,
    val widthDots: Int = 0,
    val heightDots: Int = 0,
    val fontSizeDots: Int = 32,
    val bold: Boolean = false,
    val italic: Boolean = false,
    /** Mirror the block horizontally (text and photos). */
    val flipX: Boolean = false,
    /** Mirror the block vertically (text and photos). */
    val flipY: Boolean = false,
    val align: Align = Align.START,
    val font: LabelFont = LabelFont.SANS,
    /** Absolute path to an installed font file; empty means use the built-in [font]. */
    val fontPath: String = "",
    /** Barcode symbology for [ElementKind.BARCODE] blocks. */
    val barcodeType: BarcodeType = BarcodeType.CODE128,
    /** Clockwise rotation in degrees, any value (wrapped to 0..360). */
    val rotation: Float = 0f,
    /** Normalized crop of the source image (0..1) for image blocks. */
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 1f,
    val cropBottom: Float = 1f,
) {
    val fitsText: Boolean get() = widthDots <= 0 && heightDots <= 0

    val hasContent: Boolean
        get() = when (kind) {
            ElementKind.TEXT -> text.isNotBlank()
            ElementKind.QR -> text.isNotBlank()
            ElementKind.BARCODE -> text.isNotBlank()
            ElementKind.IMAGE -> imagePath.isNotBlank()
        }

    companion object {
        const val MIN_FONT_DOTS = 12
        const val MAX_FONT_DOTS = 120
        const val MIN_BOX_DOTS = 16
    }
}

/** Size of the axis-aligned bounding box after rotating a [widthDots] × [heightDots] box. */
fun rotatedBoxSize(widthDots: Float, heightDots: Float, rotationDegrees: Float): Pair<Float, Float> {
    val radians = Math.toRadians(normalizeRotation(rotationDegrees).toDouble())
    val c = abs(cos(radians)).toFloat()
    val s = abs(sin(radians)).toFloat()
    return widthDots * c + heightDots * s to widthDots * s + heightDots * c
}

fun normalizeRotation(degrees: Float): Float {
    val wrapped = ((degrees % 360f) + 360f) % 360f
    return if (wrapped == 360f) 0f else wrapped
}

/** A label laid out as a stack of freely positioned blocks. */
@Serializable
data class LabelDesign(
    val elements: List<TextElement> = emptyList(),
) {
    val hasPrintableContent: Boolean get() = elements.any { it.hasContent }
}

/** A user-created folder in the labels and templates library. */
@Serializable
data class LabelFolder(
    val id: String,
    val name: String,
    val createdAt: Long = 0L,
)

/** A named label design saved by the user. */
@Serializable
data class SavedLabel(
    val id: String,
    val name: String,
    val design: LabelDesign,
    val updatedAt: Long = 0L,
    val folderId: String = "",
)

/** A label template saved or imported by the user (shown next to the built-in templates). */
@Serializable
data class CustomTemplate(
    val id: String,
    val name: String,
    val design: LabelDesign,
    val updatedAt: Long = 0L,
    val folderId: String = "",
)

/** Enable/disable state of one plugin. */
@Serializable
data class PluginState(
    val id: String,
    val enabled: Boolean,
)

/** One embedded image or font file inside a portable template pack. */
@Serializable
data class TemplateAsset(
    val id: String,
    val fileName: String = "",
    val mimeType: String = "",
    /** Base64-encoded bytes of the original file. */
    val base64: String,
)

/** Portable JSON file format for sharing a label template (`*.otptemplate.json`). */
@Serializable
data class TemplatePack(
    val schema: Int = TemplatePack.SCHEMA,
    val name: String,
    val design: LabelDesign,
    val assets: List<TemplateAsset> = emptyList(),
) {
    companion object {
        const val SCHEMA = 2
    }
}

/** Lifecycle of a single print job in the queue. */
@kotlinx.serialization.Serializable
enum class PrintJobStatus {
    QUEUED,
    RENDERING,
    SENDING,
    DONE,
    FAILED,
    CANCELLED,
}
