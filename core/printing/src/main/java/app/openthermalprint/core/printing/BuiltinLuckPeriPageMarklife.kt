package app.openthermalprint.core.printing

import app.openthermalprint.core.model.BuiltinDriverSpec
import app.openthermalprint.core.model.BuiltinPaperMode
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.PrinterProtocolFamily

/**
 * Built-in encoders for Luck/Lujiang (normal and A4), PeriPage (A6/A6+/A40/A40+) and
 * Marklife (L11/S8, X2/M60, P50/P80).
 *
 * All three families use fire-and-forget command streams without replies: the drivers only
 * write, they never block waiting for status/battery/model responses. That keeps the print
 * job independent of the transport's read support (SPP has no notification channel on some
 * firmwares, and status queries can disturb pending jobs on some models).
 */
object LuckPeriPageMarklifeDrivers {

    /** Routes a catalog family to the matching protocol driver, or `null` if not handled here. */
    fun forFamily(family: PrinterProtocolFamily): BuiltinPrinterDriver? = when (family) {
        PrinterProtocolFamily.LUCK_NORMAL,
        PrinterProtocolFamily.LUCK_A4,
        -> LuckDriver
        PrinterProtocolFamily.PERIPAGE -> PeriPageDriver
        PrinterProtocolFamily.MARKLIFE_L11,
        PrinterProtocolFamily.MARKLIFE_X2,
        PrinterProtocolFamily.MARKLIFE_P50,
        PrinterProtocolFamily.MARKLIFE_S8,
        -> MarklifeDriver
        else -> null
    }

    // ---------------------------------------------------------------------------------------
    // Luck / Lujiang / Qirui / DP-L1S
    // ---------------------------------------------------------------------------------------

    object LuckDriver : BuiltinPrinterDriver {

        private val enableMode3 = BuiltinBytes.hex("10 FF F1 03")
        private val enableMode2 = BuiltinBytes.hex("10 FF F1 02")
        private val finalizeJob = BuiltinBytes.hex("10 FF F1 45")
        private val statusQuery = BuiltinBytes.hex("10 FF 40")
        private val wakeup = ByteArray(12)
        private val adjustStart = BuiltinBytes.hex("1F 11 51")
        private val adjustEndA4 = BuiltinBytes.hex("1F 11 80")
        private val adjustEndL1s = BuiltinBytes.hex("1F 11 50")
        private val pageFirstMarker = BuiltinBytes.hex("1B BB CC")
        private val pageLastMarker = BuiltinBytes.hex("1B BB BB")
        private val positionGap = BuiltinBytes.hex("1D 0C")
        private val l1sFeed = BuiltinBytes.hex("1B 4A 50")

        override suspend fun print(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            val mode = builtinPaperMode(config, spec)
            val density = builtinDensity(config, spec)
            val variant = spec.variant.lowercase()
            val isA4 = spec.family == PrinterProtocolFamily.LUCK_A4
            val chunks = ArrayList<ByteArray>()

            // DP-L1S / C&Co 3128: minimal LuckPrinter SDK sequence from thermal-pocket-printer-basic.
            if (variant == "dp_l1s") {
                chunks += enableMode3
                chunks += wakeup
                if (mode == BuiltinPaperMode.TATTOO) {
                    chunks += luckPaperModeCommand(mode)
                }
                val labelMode = mode == BuiltinPaperMode.TAG
                if (labelMode) chunks += adjustStart
                chunks += BuiltinRaster.gsV0(raster)
                if (labelMode) {
                    chunks += positionGap
                    chunks += adjustEndL1s
                } else {
                    chunks += l1sFeed
                }
                chunks += finalizeJob
                writeBuiltinChunks(transport, chunks, onProgress, delayMs = 15)
                return
            }

            // TiMini LuckNormalFamilyRecipe order: density, speed, status, paper type,
            // enable, wakeup, adjust/markers, bitmap, media finish, finalize.
            chunks += byteCommand("10 FF 10 00", density)
            if (variant == "luckp_a41") {
                // Speed is only documented for LuckP A41 firmware >= 1.26 (0..8, default 4).
                // Unknown/older firmware disables speed; the value is clamped to the safe range.
                val speed = spec.defaultSpeed.takeIf { it in 0..8 } ?: 4
                chunks += byteCommand("10 FF C0", speed)
            }
            chunks += statusQuery
            chunks += luckPaperModeCommand(mode)
            chunks += if (variant.startsWith("qirui")) enableMode2 else enableMode3
            chunks += wakeup

            val isLujiang = variant.startsWith("lujiang")
            val labelPositionMode = mode == BuiltinPaperMode.TAG ||
                mode == BuiltinPaperMode.BLACK_TAG ||
                mode == BuiltinPaperMode.FOLDER
            val a4Adjust = isA4 && labelPositionMode
            if (a4Adjust) chunks += adjustStart

            val pageMarkers = isLujiang &&
                (mode == BuiltinPaperMode.PLAIN ||
                    mode == BuiltinPaperMode.TAG ||
                    mode == BuiltinPaperMode.BLACK_TAG)
            if (pageMarkers) chunks += pageFirstMarker

            chunks += BuiltinRaster.gsV0(raster)

            if (labelPositionMode) {
                chunks += positionGap
            } else {
                chunks += feedDotsCommand(luckEndLineDots(spec, variant))
            }
            if (pageMarkers) chunks += pageLastMarker
            if (a4Adjust) chunks += adjustEndA4
            chunks += finalizeJob

            writeBuiltinChunks(transport, chunks, onProgress, delayMs = 15)
        }

        private fun luckPaperModeCommand(mode: BuiltinPaperMode): ByteArray {
            val value = when (mode) {
                BuiltinPaperMode.PLAIN -> 16
                BuiltinPaperMode.TAG -> 32
                BuiltinPaperMode.BLACK_TAG -> 80
                BuiltinPaperMode.FOLDER -> 48
                BuiltinPaperMode.TATTOO -> 64
                BuiltinPaperMode.CIRCLE_TAG -> 33
            }
            return byteCommand("1F 80 01", value)
        }

        private fun luckEndLineDots(spec: BuiltinDriverSpec, variant: String): Int {
            // Lujiang A4, A49H and the 96-dot tattoo variants override the DPI default.
            if (variant == "lujiang_a4" ||
                variant == "a49h" ||
                variant == "a4_tattoo_64" ||
                variant == "a4_tattoo_64_endline96"
            ) {
                return 96
            }
            val isA4 = spec.family == PrinterProtocolFamily.LUCK_A4
            return when {
                isA4 && spec.dpi >= 300 -> 216
                isA4 -> 144
                spec.dpi >= 300 -> 120
                else -> 80
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // PeriPage A6 / A6+ / A40 / A40+ (Bluetooth SPP)
    // ---------------------------------------------------------------------------------------

    object PeriPageDriver : BuiltinPrinterDriver {

        private val resetHeader = BuiltinBytes.hex("10 FF FE 01")
        private val rasterHeader = BuiltinBytes.hex("1D 76 30 00")
        private const val MAX_CHUNK_LINES = 0xFF
        private const val FEED_DOTS = 80

        /** `10 FF FE 01` + 12 zero bytes; mandatory after connect and before raster chunks. */
        private fun resetCommand(): ByteArray = BuiltinBytes.concat(resetHeader, ByteArray(12))

        override suspend fun print(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            val density = builtinDensity(config, spec)
            val concentration = peripageConcentration(density, spec)
            val concentrationCommand = byteCommand("10 FF 10 00", concentration)
            val chunks = ArrayList<ByteArray>()

            var top = 0
            while (top < raster.height) {
                val lines = minOf(MAX_CHUNK_LINES, raster.height - top)
                // The reference implementation resets before every raster chunk.
                chunks += resetCommand()
                chunks += concentrationCommand
                chunks += peripageRasterChunk(raster, top, lines)
                top += lines
            }
            chunks += feedDotsCommand(FEED_DOTS)

            writeBuiltinChunks(transport, chunks, onProgress, delayMs = 15)
        }

        /** Concentration/temperature is 0 (light), 1 (normal), 2 (dark). */
        private fun peripageConcentration(density: Int, spec: BuiltinDriverSpec): Int {
            val span = (spec.densityMax - spec.densityMin).coerceAtLeast(1)
            val ratio = (density - spec.densityMin).toFloat() / span
            return when {
                ratio < 1f / 3f -> 0
                ratio < 2f / 3f -> 1
                else -> 2
            }
        }

        /**
         * PeriPage raster header uses big-endian 16-bit width_bytes and height (unlike
         * ESC/POS `GS v 0`, which uses little-endian lengths). Rows are MSB-first.
         */
        private fun peripageRasterChunk(raster: RasterImage, top: Int, lines: Int): ByteArray {
            val stride = raster.stride
            val rows = raster.data.copyOfRange(top * stride, (top + lines) * stride)
            return BuiltinBytes.concat(
                rasterHeader,
                BuiltinBytes.u16be(stride),
                BuiltinBytes.u16be(lines),
                rows,
            )
        }
    }

    // ---------------------------------------------------------------------------------------
    // Marklife L11/S8, X2/M60, P50/P80
    // ---------------------------------------------------------------------------------------

    object MarklifeDriver : BuiltinPrinterDriver {

        override suspend fun print(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            when (spec.family) {
                PrinterProtocolFamily.MARKLIFE_X2 -> printX2(transport, config, spec, raster, onProgress)
                PrinterProtocolFamily.MARKLIFE_P50 -> printP50(transport, config, spec, raster, onProgress)
                PrinterProtocolFamily.MARKLIFE_L11,
                PrinterProtocolFamily.MARKLIFE_S8,
                -> printL11(transport, config, spec, raster, onProgress)
                else -> printL11(transport, config, spec, raster, onProgress)
            }
        }

        // L11 binary (P11/P12/P15/P7/LP90/S12/S15/P1s/M1/LPC74) and S8/D210 SPP.
        private suspend fun printL11(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            val mode = builtinPaperMode(config, spec)
            val density = builtinDensity(config, spec)
            val variant = spec.variant.lowercase()
            val chunks = ArrayList<ByteArray>()

            if (spec.family == PrinterProtocolFamily.MARKLIFE_S8) {
                chunks += byteCommand("1F 70 02", marklifeS8Density(variant, density))
            } else if (isP15Variant(variant)) {
                // P15 profile uses thickness/density via 10 FF 10 00.
                chunks += byteCommand("10 FF 10 00", density)
            } else {
                chunks += byteCommand("1F 70 02", density)
            }
            chunks += ByteArray(15) // wakeup
            chunks += BuiltinBytes.hex("10 FF F1 02") // enable
            chunks += BuiltinRaster.gsV0(raster)
            if (mode == BuiltinPaperMode.TAG) {
                chunks += BuiltinBytes.hex("1D 0C")
            } else {
                chunks += feedDotsCommand(100) // 1B 4A 64
            }
            chunks += BuiltinBytes.hex("10 FF F1 45")

            writeBuiltinChunks(transport, chunks, onProgress, delayMs = 15)
        }

        private fun isP15Variant(variant: String): Boolean =
            variant.contains("p15") || variant in setOf(
                "l11_p7",
                "l11_m1",
                "l11_s15",
                "l11_s12",
                "l11_p1s",
                "l11_lpc74",
                "l11_lp15",
            )

        /**
         * S8 SPP density scale: level 1/2/3 -> 1/4/8. D210 uses 11/13/15 instead.
         * The catalog stores D210's default as 13 (already a mapped value), while S8 stores
         * the level 1..3 (default 2); accept both forms.
         */
        private fun marklifeS8Density(variant: String, density: Int): Int {
            val mapped = if (variant.startsWith("d210")) intArrayOf(11, 13, 15) else intArrayOf(1, 4, 8)
            if (density in mapped) return density
            val level = when {
                density <= 1 -> 1
                density <= 3 -> density
                else -> 3
            }
            return mapped[level.coerceIn(1, 3) - 1]
        }

        // X2 / M60: compressed `1F 10` frames and job start/stop via `1F C0`.
        private suspend fun printX2(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            val mode = builtinPaperMode(config, spec)
            val isTag = mode == BuiltinPaperMode.TAG
            val density = marklifeX2Density(builtinDensity(config, spec))
            val chunks = ArrayList<ByteArray>()

            chunks += ByteArray(6) // wakeup
            chunks += BuiltinBytes.hex("1F C0 01 00")
            if (isTag) chunks += BuiltinBytes.hex("1F 80 02 20")
            chunks += byteCommand("1F 70 02", density)
            if (isTag) chunks += BuiltinBytes.hex("1F 11 51")
            chunks += compressedMarklifeBitmap(raster)
            chunks += if (isTag) {
                BuiltinBytes.hex("1F 12 20 00")
            } else {
                BuiltinBytes.hex("1F 12 00 00")
            }
            chunks += BuiltinBytes.hex("1F C0 01 01")
            chunks += if (isTag) {
                BuiltinBytes.hex("1F 11 50")
            } else {
                BuiltinBytes.hex("1F 11 00")
            }

            writeBuiltinChunks(transport, chunks, onProgress, delayMs = 15)
        }

        /** X2 density mapping: level 1/2/3 -> 3/8/14 (default 8). */
        private fun marklifeX2Density(density: Int): Int = when {
            density == 3 || density == 8 || density == 14 -> density
            density <= 1 -> 3
            density <= 10 -> 8
            else -> 14
        }

        // P50/P80/T3 CommandPort compressed job.
        private suspend fun printP50(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            val mode = builtinPaperMode(config, spec)
            val isTag = mode == BuiltinPaperMode.TAG
            val density = builtinDensity(config, spec)
            val chunks = ArrayList<ByteArray>()

            chunks += byteCommand("1F 70 02", density)
            chunks += BuiltinBytes.hex("1F C0 01 00")
            if (isTag) chunks += BuiltinBytes.hex("1F 11 51")
            chunks += compressedMarklifeBitmap(raster)
            chunks += BuiltinBytes.hex("1F 12 20 00")
            chunks += BuiltinBytes.hex("1F C0 01 01")
            chunks += BuiltinBytes.hex("1F 11 50")

            writeBuiltinChunks(transport, chunks, onProgress, delayMs = 15)
        }

        /**
         * `1F 10` compressed raster frame:
         * `1F 10 <width_bytes BE16> <height BE16> <len BE32> <zlib payload>`.
         *
         * Limitation: the stock Marklife app may use proprietary DFunction compression for
         * P50/P80; standard zlib level 6 is the best available encoder (and matches the X2
         * TypeScript implementation and the `YxqZLib` path in thermoprint).
         */
        private fun compressedMarklifeBitmap(raster: RasterImage): ByteArray {
            val payload = BuiltinBytes.zlib(raster.data, level = 6)
            return BuiltinBytes.concat(
                BuiltinBytes.hex("1F 10"),
                BuiltinBytes.u16be(raster.stride),
                BuiltinBytes.u16be(raster.height),
                BuiltinBytes.u32be(payload.size),
                payload,
            )
        }
    }
}

/** `<prefix> <0..255>` single-byte command helper. */
private fun byteCommand(prefixHex: String, value: Int): ByteArray =
    BuiltinBytes.concat(
        BuiltinBytes.hex(prefixHex),
        byteArrayOf(value.coerceIn(0, 255).toByte()),
    )

/** `1B 4A <dots>` feed dots command (one byte, clamped to 0..255). */
private fun feedDotsCommand(dots: Int): ByteArray =
    BuiltinBytes.concat(
        BuiltinBytes.hex("1B 4A"),
        byteArrayOf(dots.coerceIn(0, 255).toByte()),
    )
