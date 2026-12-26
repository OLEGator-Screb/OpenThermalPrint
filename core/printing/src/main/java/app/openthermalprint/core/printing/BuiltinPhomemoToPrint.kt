package app.openthermalprint.core.printing

import app.openthermalprint.core.model.BuiltinDriverSpec
import app.openthermalprint.core.model.BuiltinPaperMode
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.PrinterProtocolFamily
import java.io.ByteArrayOutputStream

/**
 * Built-in protocol drivers for the Phomemo/PrintMaster and ToPrint/Eleph families.
 *
 * Each driver encodes a complete print job and streams it through [writeBuiltinChunks].
 * Flow control (BLE credits, chunk pacing and drain) stays in the transport/engine layer.
 *
 * Known limitations:
 * - ToPrint/Eleph TSPL jobs use uncompressed `BITMAP ... 0` (raw mode) with inverted bits
 *   (`^ 0xFF`). The compressed zlib mode 3 variants from the reference protocols are not emitted.
 * - Phomemo reply decoding and credit-based flow control are not implemented here.
 */
object PhomemoToPrintDrivers {

    /** Phomemo compact / PrintMaster / P12 / D30 / M04 protocol families. */
    object PhomemoDriver : BuiltinPrinterDriver {
        override suspend fun print(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            val chunks = when (spec.family) {
                PrinterProtocolFamily.PHOMEMO -> compactChunks(config, spec, raster)
                PrinterProtocolFamily.PRINTMASTER -> printMasterChunks(config, spec, raster)
                PrinterProtocolFamily.PHOMEMO_P12 -> p12Chunks(spec, raster)
                PrinterProtocolFamily.PHOMEMO_D -> d30Chunks(spec, raster)
                PrinterProtocolFamily.PHOMEMO_M04 -> m04Chunks(config, spec, raster)
                else -> error("Unsupported Phomemo family: ${spec.family}")
            }
            writeBuiltinChunks(transport, chunks, onProgress)
        }

        /**
         * Compact Phomemo recipe (M02, M02S, M02X, T02, M02 Pro).
         *
         * Density level 1..4 maps to (density, coefficient):
         * 1 -> (1, 100), 2 -> (2, 100), 3 -> (4, 100), 4 -> (4, 150).
         * Catalog specs leave `defaultDensity` at the generic 8, so treat 8 as "unset"
         * and fall back to level 2.
         */
        private fun compactChunks(
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
        ): List<ByteArray> {
            val paper = builtinPaperMode(config, spec)
            val level = spec.defaultDensity.takeIf { it in 1..4 } ?: 2
            val density: Int
            val coefficient: Int
            when (level) {
                1 -> {
                    density = 1
                    coefficient = 100
                }
                2 -> {
                    density = 2
                    coefficient = 100
                }
                3 -> {
                    density = 4
                    coefficient = 100
                }
                else -> {
                    density = 4
                    coefficient = 150
                }
            }
            val media = if (paper == BuiltinPaperMode.BLACK_TAG) 0x26 else 0x0B

            // First page gets a 4-line top margin.
            var body = BuiltinRaster.padTop(raster, 4)

            // TAG media on some models expects a 576-ish canvas plus a small left offset.
            if (paper == BuiltinPaperMode.TAG) {
                val (contentWidth, extraWidth) = when (spec.variant.lowercase()) {
                    "m02s" -> 576 to 12
                    "m02_pro", "m02pro" -> 576 to 7
                    "m02", "m02x", "t02" -> 384 to 0
                    else -> spec.widthDots to 0
                }
                val targetWidth = contentWidth + extraWidth
                if (body.width < targetWidth) {
                    body = BuiltinRaster.padLeft(body, targetWidth - body.width, targetWidth)
                }
            }

            val chunks = ArrayList<ByteArray>(8)
            chunks += cmd(0x1B, 0x40)
            chunks += cmd(0x1F, 0x11, 0x02, density)
            chunks += cmd(0x1F, 0x11, 0x37, coefficient)
            chunks += cmd(0x1F, 0x11, media)
            chunks += cmd(0x1F, 0x11, 0x35, 0x00)
            chunks += BuiltinRaster.gsV0(body)
            chunks += cmd(0x1B, 0x64, 0x02)
            chunks += cmd(0x1B, 0x64, 0x02)
            return chunks
        }

        /**
         * PrintMaster M110/M120 recipe.
         * Prints a single [BuiltinRaster.gsV0] block cropped/padded to `spec.widthDots`
         * (384 dots on both catalog models) and finishes with the M110 footer.
         */
        private fun printMasterChunks(
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
        ): List<ByteArray> {
            val chunks = ArrayList<ByteArray>(8)
            if (spec.defaultDensity > 0) {
                val density = builtinDensity(config, spec, spec.defaultDensity).coerceIn(0, 255)
                if (density > 0) chunks += cmd(0x1F, 0x11, 0x02, density)
            }
            if (spec.defaultSpeed > 0) {
                chunks += cmd(0x1F, 0x11, 0x23, spec.defaultSpeed.coerceIn(0, 255))
            }
            chunks += cmd(0x1B, 0x40)
            if (isPrintMasterM120(spec)) {
                chunks += cmd(0x1F, 0x11, 0x21, 0x01)
            }

            val targetWidth = ((spec.widthDots.coerceAtLeast(8) + 7) / 8) * 8
            val fitted = when {
                raster.width > targetWidth ->
                    BuiltinRaster.cropWidth(raster, targetWidth)
                raster.width < targetWidth ->
                    BuiltinRaster.padLeft(raster, targetWidth - raster.width, targetWidth)
                else -> raster
            }
            chunks += BuiltinRaster.gsV0(fitted)
            chunks += cmd(0x1F, 0xF0, 0x05, 0x00)
            chunks += cmd(0x1F, 0xF0, 0x03, 0x00)
            return chunks
        }

        private fun isPrintMasterM120(spec: BuiltinDriverSpec): Boolean {
            // The catalog currently stores the M120 variant as "m110", so also inspect ids.
            val identity = "${spec.driverId} ${spec.modelKey} ${spec.variant} ${spec.displayName}".lowercase()
            return identity.contains("m120")
        }

        /** Phomemo P12/A30: model-specific init sequence, 90-degree rotation, header and 13-line feed. */
        private fun p12Chunks(spec: BuiltinDriverSpec, raster: RasterImage): List<ByteArray> {
            val body = if (spec.rotate) BuiltinRaster.rotate90(raster) else raster
            return listOf(
                BuiltinBytes.hex("1F 11 38"),
                BuiltinBytes.hex("1F 11 11 1F 11 12 1F 11 09 1F 11 13"),
                BuiltinBytes.hex("1F 11 09"),
                BuiltinBytes.hex("1F 11 19 1F 11 11"),
                BuiltinBytes.hex("1F 11 19"),
                BuiltinBytes.hex("1F 11 07"),
                BuiltinBytes.hex("1B 40"),
                BuiltinRaster.gsV0(body),
                BuiltinBytes.hex("1B 64 0D"),
            )
        }

        /** Phomemo D30/D35/D50/Q30: optional rotation, init, raster, zero feed. */
        private fun d30Chunks(spec: BuiltinDriverSpec, raster: RasterImage): List<ByteArray> {
            val body = if (spec.rotate) BuiltinRaster.rotate90(raster) else raster
            return listOf(
                BuiltinBytes.hex("1B 40"),
                BuiltinRaster.gsV0(body),
                BuiltinBytes.hex("1B 64 00"),
            )
        }

        /** Phomemo M04/M04S/M04AS: init, density, heat coefficient, uncompressed raster, feed. */
        private fun m04Chunks(
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
        ): List<ByteArray> {
            val density = builtinDensity(config, spec).coerceIn(0, 255)
            val heat = (density * 20).coerceIn(0, 255)
            return listOf(
                BuiltinBytes.hex("1F 11 0B"),
                cmd(0x1F, 0x11, 0x02, density),
                cmd(0x1F, 0x11, 0x37, heat),
                BuiltinBytes.hex("1F 11 35 00"),
                BuiltinRaster.gsV0(raster),
                BuiltinBytes.hex("1B 64 02"),
            )
        }
    }

    /** ToPrint (HPRT ESC / TSPL) and Eleph-label (ESC / TSPL) protocol families. */
    object ToPrintElephDriver : BuiltinPrinterDriver {
        override suspend fun print(
            transport: PrinterTransport,
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
            onProgress: (Int) -> Unit,
        ) {
            val chunks = when (spec.family) {
                PrinterProtocolFamily.TOPRINT_HPRT_ESC -> toPrintHprtEscChunks(config, spec, raster)
                PrinterProtocolFamily.TOPRINT_TSPL -> toPrintTsplChunks(config, spec, raster)
                PrinterProtocolFamily.ELEPH_ESC -> elephEscChunks(raster)
                PrinterProtocolFamily.ELEPH_TSPL -> elephTsplChunks(spec, raster)
                else -> error("Unsupported ToPrint/Eleph family: ${spec.family}")
            }
            writeBuiltinChunks(transport, chunks, onProgress)
        }

        /**
         * ToPrint HPRT ESC (P2/P5/P11/YHK):
         * control prefix, `10 FF FE 01` job header (12 zero bytes), centered raster,
         * optional `1D 0C` tag end, `10 FF FE 45` finish and thickness.
         */
        private fun toPrintHprtEscChunks(
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
        ): List<ByteArray> {
            val paper = builtinPaperMode(config, spec)
            val chunks = ArrayList<ByteArray>(8)
            chunks += toPrintControl(paper)
            chunks += BuiltinBytes.concat(BuiltinBytes.hex("10 FF FE 01"), ByteArray(12))
            chunks += BuiltinBytes.hex("1B 61 01")
            chunks += BuiltinRaster.gsV0(raster)
            if (paper != BuiltinPaperMode.PLAIN) chunks += BuiltinBytes.hex("1D 0C")
            chunks += BuiltinBytes.hex("10 FF FE 45")
            // Thickness is the job density in 0..255; the family default is 1.
            val thickness = builtinDensity(config, spec, 1).coerceIn(0, 255)
            chunks += cmd(0x10, 0xFF, 0x10, 0x00, thickness)
            return chunks
        }

        /**
         * ToPrint TSPL (P1 and PM-241-BT variant `tspl`).
         *
         * Raw mode-0 BITMAP with inverted bits; zlib mode 3 is intentionally not emitted.
         */
        private fun toPrintTsplChunks(
            config: PrinterConfig,
            spec: BuiltinDriverSpec,
            raster: RasterImage,
        ): List<ByteArray> {
            val paper = builtinPaperMode(config, spec)
            val dotsPerMm = if (spec.dpi >= 300) 12 else 8
            val widthMm = (raster.width + dotsPerMm - 1) / dotsPerMm
            val heightMm = (raster.height + dotsPerMm - 1) / dotsPerMm +
                if (paper == BuiltinPaperMode.PLAIN) 5 else 0
            val sensor = if (paper == BuiltinPaperMode.BLACK_TAG) "BLINE" else "GAP"
            val gap = if (paper == BuiltinPaperMode.PLAIN) 0 else 3
            val density = spec.defaultDensity.coerceIn(0, 15)

            val header = buildString {
                append("SIZE $widthMm mm,$heightMm mm\r\n")
                append("DIRECTION 0,0\r\n")
                append("$sensor $gap mm,0 mm\r\n")
                append("SET RIBBON OFF\r\n")
                append("DENSITY $density\r\n")
                append("REFERENCE 0,0\r\n")
                append("CLS\r\n")
                append("BITMAP 0,0,${raster.stride},${raster.height},0,")
            }

            val job = ByteArrayOutputStream(raster.data.size + header.length + 32)
            job.write(ascii(header))
            job.write(invertBytes(raster.data))
            job.write(ascii("\r\n\r\nPRINT 1,1\r\n"))
            return listOf(toPrintControl(paper), job.toByteArray())
        }

        /** Eleph ESC: init + center align, custom GS v 0 (`mode = '0'`), end media page. */
        private fun elephEscChunks(raster: RasterImage): List<ByteArray> = listOf(
            BuiltinBytes.hex("1B 40 1B 61 01"),
            elephGsV0(raster),
            BuiltinBytes.hex("1D 0C"),
        )

        /**
         * Eleph TSPL: LF line endings, integer millimetres (floored), hex speed and raw
         * mode-0 BITMAP with inverted bits; zlib mode 3 is intentionally not emitted.
         */
        private fun elephTsplChunks(spec: BuiltinDriverSpec, raster: RasterImage): List<ByteArray> {
            val dotsPerMm = when {
                spec.dpi >= 600 -> 24
                spec.dpi >= 300 -> 12
                else -> 8
            }
            val widthMm = raster.width / dotsPerMm
            val heightMm = raster.height / dotsPerMm
            val density = spec.defaultDensity.coerceIn(0, 15)
            val speed = spec.defaultSpeed

            val header = buildString {
                append("SIZE $widthMm mm,$heightMm mm\n")
                if (speed > 0) {
                    append("SPEED ${speed.coerceIn(0, 255).toString(16).padStart(2, '0')}\n")
                }
                if (density > 0) append("DENSITY $density\n")
                append("CLS\n")
                append("DIRECTION 0\n")
                append("BITMAP 0,0,${raster.stride},${raster.height},0,")
            }

            val job = ByteArrayOutputStream(raster.data.size + header.length + 16)
            job.write(ascii(header))
            job.write(invertBytes(raster.data))
            job.write(ascii("\nPRINT 1,1\n"))
            return listOf(job.toByteArray())
        }
    }
}

/** ToPrint paper type byte: PLAIN=1, TAG=2, BLACK_TAG=3. */
private fun toPrintControl(paper: BuiltinPaperMode): ByteArray {
    val paperType = when (paper) {
        BuiltinPaperMode.PLAIN -> 1
        BuiltinPaperMode.TAG -> 2
        BuiltinPaperMode.BLACK_TAG -> 3
        else -> 2
    }
    return cmd(0x10, 0xFF, 0x10, 0x03, paperType)
}

/**
 * Eleph ESC `GS v 0` with mode byte ASCII `'0'` (0x30) instead of 0x00:
 * `1D 76 30 30 <width LE16> <height LE16> <MSB-first data>`. Tall rasters are split
 * into blocks of at most 0xFFFF lines.
 */
private fun elephGsV0(raster: RasterImage): ByteArray {
    val out = ByteArrayOutputStream(raster.data.size + 16)
    var top = 0
    while (top < raster.height) {
        val lines = minOf(0xFFFF, raster.height - top)
        out.write(0x1D)
        out.write(0x76)
        out.write(0x30)
        out.write(0x30)
        out.write(BuiltinBytes.u16le(raster.stride))
        out.write(BuiltinBytes.u16le(lines))
        out.write(raster.data, top * raster.stride, lines * raster.stride)
        top += lines
    }
    return out.toByteArray()
}

private fun cmd(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

private fun ascii(text: String): ByteArray = text.toByteArray(Charsets.US_ASCII)

private fun invertBytes(data: ByteArray): ByteArray =
    ByteArray(data.size) { (data[it].toInt() xor 0xFF).toByte() }
