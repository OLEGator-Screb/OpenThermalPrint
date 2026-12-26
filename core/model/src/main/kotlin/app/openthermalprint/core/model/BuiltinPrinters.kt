package app.openthermalprint.core.model

/** Protocol families supported by the built-in model catalog. */
enum class PrinterProtocolFamily {
    ESC_POS,
    TSPL,
    CPCL,
    CAT_TINY,
    V5G,
    V5X,
    V5C,
    NIIMBOT,
    PHOMEMO,
    PRINTMASTER,
    PHOMEMO_P12,
    PHOMEMO_D,
    PHOMEMO_M04,
    LUCK_NORMAL,
    LUCK_A4,
    PERIPAGE,
    MARKLIFE_L11,
    MARKLIFE_X2,
    MARKLIFE_P50,
    MARKLIFE_S8,
    TOPRINT_HPRT_ESC,
    TOPRINT_TSPL,
    ELEPH_ESC,
    ELEPH_TSPL,
    FUNNY_LX,
    INSTAPRINT,
    YK_ASTRA,
}

/** Media handling understood by built-in protocol drivers. */
enum class BuiltinPaperMode { PLAIN, TAG, BLACK_TAG, FOLDER, TATTOO, CIRCLE_TAG }

/** Flow-control strategy used on BLE links. */
enum class BleFlowMode { NONE, PAUSE_RESUME, CREDITS }

/** GATT/chunking/flow profile for a built-in driver. */
data class BleProfileSpec(
    val serviceUuid: String? = null,
    val writeUuid: String? = null,
    val notifyUuid: String? = null,
    val controlNotifyUuid: String? = null,
    val bulkWriteUuid: String? = null,
    val chunkCap: Int = 20,
    val writeDelayMs: Long = 50,
    val bulkChunkCap: Int = chunkCap,
    val bulkWriteDelayMs: Long = writeDelayMs,
    val requestMtu: Int = 247,
    val writeWithoutResponseReserve: Int = 0,
    val connectDelayMs: Long = 150,
    val flowMode: BleFlowMode = BleFlowMode.NONE,
    val flowVariant: String = "",
    val notifyAllServices: Boolean = true,
    val preferGenericNotify: Boolean = true,
)

/** Everything the encoder/transport needs to know about a built-in printer model. */
data class BuiltinDriverSpec(
    val driverId: String,
    val modelKey: String,
    val displayName: String,
    val manufacturer: PrinterManufacturer,
    val family: PrinterProtocolFamily,
    val variant: String = "",
    val widthDots: Int = 384,
    val dpi: Int = 203,
    val aliases: List<String> = emptyList(),
    val defaultPaperMode: BuiltinPaperMode = BuiltinPaperMode.PLAIN,
    val rotate: Boolean = false,
    val flipVertical: Boolean = false,
    val catNewKind: Boolean = false,
    val catProblemFeeding: Boolean = false,
    val pageHeightDots: Int = 0,
    val preferredTransport: TransportType = TransportType.BLE,
    val ble: BleProfileSpec = defaultBleProfile(family, variant),
    val densityMin: Int = 1,
    val densityMax: Int = 15,
    val defaultDensity: Int = 8,
    val defaultSpeed: Int = 32,
    /** True only when the model has been verified against real hardware. */
    val tested: Boolean = false,
)

fun defaultBleProfile(
    family: PrinterProtocolFamily,
    variant: String = "",
): BleProfileSpec = when (family) {
    PrinterProtocolFamily.CAT_TINY -> BleProfileSpec(
        serviceUuid = "0000ae30-0000-1000-8000-00805f9b34fb",
        writeUuid = "0000ae01-0000-1000-8000-00805f9b34fb",
        notifyUuid = "0000ae02-0000-1000-8000-00805f9b34fb",
        chunkCap = 200,
        writeDelayMs = 20,
        flowMode = BleFlowMode.PAUSE_RESUME,
        flowVariant = "tiny",
    )
    PrinterProtocolFamily.V5G -> BleProfileSpec(
        chunkCap = 448,
        writeDelayMs = 30,
        writeWithoutResponseReserve = 5,
        flowMode = BleFlowMode.PAUSE_RESUME,
        flowVariant = "v5g",
    )
    PrinterProtocolFamily.V5X -> BleProfileSpec(
        serviceUuid = "0000ae30-0000-1000-8000-00805f9b34fb",
        writeUuid = "0000ae01-0000-1000-8000-00805f9b34fb",
        notifyUuid = "0000ae02-0000-1000-8000-00805f9b34fb",
        bulkWriteUuid = "0000ae03-0000-1000-8000-00805f9b34fb",
        chunkCap = 180,
        writeDelayMs = 20,
        bulkChunkCap = 384,
        bulkWriteDelayMs = 30,
        writeWithoutResponseReserve = 5,
        flowMode = BleFlowMode.PAUSE_RESUME,
        flowVariant = "v5x",
    )
    PrinterProtocolFamily.V5C -> BleProfileSpec(
        chunkCap = 180,
        writeDelayMs = 20,
        flowMode = BleFlowMode.PAUSE_RESUME,
        flowVariant = "v5c",
    )
    PrinterProtocolFamily.NIIMBOT -> BleProfileSpec(
        serviceUuid = "e7810a71-73ae-499d-8c15-faa9aef0c3f2",
        chunkCap = 20,
        writeDelayMs = 10,
    )
    PrinterProtocolFamily.PHOMEMO,
    PrinterProtocolFamily.PHOMEMO_P12,
    PrinterProtocolFamily.PHOMEMO_D,
    PrinterProtocolFamily.PHOMEMO_M04,
    -> BleProfileSpec(
        serviceUuid = "0000ff00-0000-1000-8000-00805f9b34fb",
        writeUuid = "0000ff02-0000-1000-8000-00805f9b34fb",
        chunkCap = 128,
        writeDelayMs = 20,
        flowMode = BleFlowMode.CREDITS,
        flowVariant = "phomemo",
    )
    PrinterProtocolFamily.PRINTMASTER -> BleProfileSpec(
        serviceUuid = "0000ff00-0000-1000-8000-00805f9b34fb",
        writeUuid = "0000ff02-0000-1000-8000-00805f9b34fb",
        chunkCap = 128,
        writeDelayMs = 20,
    )
    PrinterProtocolFamily.LUCK_NORMAL,
    PrinterProtocolFamily.LUCK_A4,
    -> BleProfileSpec(
        chunkCap = if (variant == "dp_l1s") 512 else 20,
        writeDelayMs = if (variant == "dp_l1s") 10 else 50,
    )
    PrinterProtocolFamily.MARKLIFE_L11,
    PrinterProtocolFamily.MARKLIFE_X2,
    PrinterProtocolFamily.MARKLIFE_P50,
    -> {
        val lower = variant.lowercase()
        val chunk = when {
            "p12" in lower || "p11" in lower || "lp90" in lower -> 90
            "p15" in lower || "p7" in lower || "lp15" in lower || "s15" in lower ||
                "s12" in lower || "p1s" in lower || "lpc74" in lower || "s2" in lower -> 95
            else -> 180
        }
        BleProfileSpec(
            serviceUuid = "0000ff00-0000-1000-8000-00805f9b34fb",
            writeUuid = "0000ff02-0000-1000-8000-00805f9b34fb",
            notifyUuid = "0000ff01-0000-1000-8000-00805f9b34fb",
            controlNotifyUuid = "0000ff03-0000-1000-8000-00805f9b34fb",
            chunkCap = chunk,
            writeDelayMs = if (lower == "x2") 10 else 30,
            flowMode = BleFlowMode.CREDITS,
            flowVariant = "marklife",
        )
    }
    PrinterProtocolFamily.TOPRINT_HPRT_ESC,
    PrinterProtocolFamily.TOPRINT_TSPL,
    -> BleProfileSpec(chunkCap = 180, writeDelayMs = 10)
    PrinterProtocolFamily.ELEPH_ESC,
    PrinterProtocolFamily.ELEPH_TSPL,
    -> BleProfileSpec(
        serviceUuid = "000018f0-0000-1000-8000-00805f9b34fb",
        writeUuid = "00002af1-0000-1000-8000-00805f9b34fb",
        notifyUuid = "00002af0-0000-1000-8000-00805f9b34fb",
        chunkCap = 20,
        writeDelayMs = 30,
    )
    PrinterProtocolFamily.FUNNY_LX -> BleProfileSpec(
        serviceUuid = "0000ffe6-0000-1000-8000-00805f9b34fb",
        writeUuid = "0000ffe1-0000-1000-8000-00805f9b34fb",
        notifyUuid = "0000ffe2-0000-1000-8000-00805f9b34fb",
        chunkCap = 100,
        writeDelayMs = 0,
    )
    PrinterProtocolFamily.INSTAPRINT -> BleProfileSpec(
        chunkCap = 180,
        writeDelayMs = if (variant == "ctp500") 70 else 10,
    )
    PrinterProtocolFamily.YK_ASTRA -> BleProfileSpec(chunkCap = 180, writeDelayMs = 20)
    PrinterProtocolFamily.ESC_POS,
    PrinterProtocolFamily.TSPL,
    PrinterProtocolFamily.CPCL,
    PrinterProtocolFamily.PERIPAGE,
    PrinterProtocolFamily.MARKLIFE_S8,
    -> BleProfileSpec(chunkCap = 180, writeDelayMs = 20)
}

object BuiltinCatalog {
    val specs: List<BuiltinDriverSpec> get() = BUILTIN_DRIVER_SPECS
    private val byId: Map<String, BuiltinDriverSpec> by lazy {
        BUILTIN_DRIVER_SPECS.associateBy { it.driverId }
    }
    private val aliasIndex: List<Pair<String, BuiltinDriverSpec>> by lazy {
        specs.flatMap { spec ->
            val names = LinkedHashSet<String>()
            names += spec.displayName
            names += spec.modelKey
            names += spec.aliases
            names.map { normalizeForMatch(it) to spec }
        }.filter { it.first.length >= 2 }
            .sortedByDescending { it.first.length }
    }

    fun spec(driverId: String): BuiltinDriverSpec? = byId[driverId]

    fun models(): List<PrinterModel> = specs.map {
        PrinterModel(it.displayName, it.driverId, it.manufacturer)
    }

    fun detect(name: String?): PrinterModel? {
        val normalized = normalizeForMatch(name ?: return null)
        if (normalized.isBlank()) return null
        val match = aliasIndex.firstOrNull { (alias, _) ->
            normalized == alias || normalized.startsWith(alias) || normalized.contains(alias)
        }?.second ?: return null
        return PrinterModel(match.displayName, match.driverId, match.manufacturer)
    }

    private fun normalizeForMatch(value: String): String =
        value.uppercase().filter { it.isLetterOrDigit() || it == '+' }
}
