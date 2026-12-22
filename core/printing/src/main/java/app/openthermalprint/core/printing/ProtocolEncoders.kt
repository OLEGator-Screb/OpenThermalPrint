package app.openthermalprint.core.printing

import app.openthermalprint.core.model.InkProfile
import app.openthermalprint.core.model.PrinterConfig
import kotlin.math.ceil

/** TSPL/TSPL2 raster label encoder. */
object Tspl {
    fun buildJob(printer: PrinterConfig, raster: RasterImage): ByteArray {
        val widthMm = ceil(raster.width / 8.0).toInt().coerceAtLeast(10)
        val heightMm = ceil(raster.height / 8.0).toInt().coerceAtLeast(5)
        val header = "SIZE $widthMm mm,$heightMm mm\r\n" +
            "GAP 0,0\r\n" +
            "CLS\r\n" +
            "BITMAP 0,0,${raster.stride},${raster.height},"
        val footer = "\r\nPRINT 1,1\r\n"
        return header.toByteArray(Charsets.US_ASCII) + raster.data + footer.toByteArray(Charsets.US_ASCII)
    }
}

/** CPCL raster label encoder. */
object Cpcl {
    fun buildJob(printer: PrinterConfig, raster: RasterImage): ByteArray {
        val header = "! 0 200 200 ${raster.height} 1\r\n" +
            "PAGE-WIDTH ${raster.width}\r\n" +
            "EG ${raster.stride} ${raster.height} 0 0 "
        val footer = "\r\nFORM\r\nPRINT\r\n"
        return header.toByteArray(Charsets.US_ASCII) + raster.data + footer.toByteArray(Charsets.US_ASCII)
    }
}

/**
 * Interpreter for declarative ZIP protocol-pack profiles.
 *
 * Supported commands: `hex 1B 40`, `ascii text`, `feed 3`, `repeat N <command>` and
 * `op feed lines=3`. Profiles contain data only, so this cannot run code or touch the network.
 */
object InkTemplateEngine {

    fun buildJob(profile: InkProfile, raster: RasterImage): ByteArray {
        val out = ArrayList<Byte>()
        out.addAll(runCommands(profile.init, raster).toList())
        out.addAll(runCommands(profile.raster, raster).toList())
        if (profile.raster.isEmpty()) out.addAll(buildRaster(profile.rasterStyle, raster).toList())
        out.addAll(runCommands(profile.feed, raster).toList())
        out.addAll(runCommands(profile.cut, raster).toList())
        return out.toByteArray()
    }

    private fun buildRaster(style: String, raster: RasterImage): ByteArray = when (style) {
        "phomemo_raster" -> Phomemo.buildJob(raster)
        "row_stream" -> raster.data.copyOf()
        "graphics_column" -> columnMajor(raster)
        else -> EscPos.raster(raster)
    }

    private fun columnMajor(raster: RasterImage): ByteArray {
        val bands = (raster.height + 7) / 8
        val out = ByteArray(raster.width * bands)
        for (band in 0 until bands) {
            val top = band * 8
            val bandOffset = band * raster.width
            for (x in 0 until raster.width) {
                var column = 0
                for (bit in 0..7) {
                    val y = top + bit
                    if (y < raster.height && raster.isBlack(x, y)) {
                        column = column or (1 shl (7 - bit))
                    }
                }
                out[bandOffset + x] = column.toByte()
            }
        }
        return out
    }

    private fun runCommands(commands: List<String>, raster: RasterImage): ByteArray {
        val out = ArrayList<Byte>()
        commands.forEach { command -> out.addAll(runCommand(command, raster).toList()) }
        return out.toByteArray()
    }

    private fun runCommand(line: String, raster: RasterImage): ByteArray {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return ByteArray(0)
        val lower = trimmed.lowercase()
        if (lower.startsWith("repeat ")) {
            val rest = trimmed.substringAfter(' ').trim()
            val count = rest.substringBefore(' ').toIntOrNull()?.coerceIn(0, 256) ?: return ByteArray(0)
            val nested = rest.substringAfter(' ', "").trim()
            if (nested.isEmpty()) return ByteArray(0)
            val out = ArrayList<Byte>()
            repeat(count) { out.addAll(runCommand(nested, raster).toList()) }
            return out.toByteArray()
        }
        return when {
            lower.startsWith("hex ") -> parseHex(trimmed.substringAfter(' '))
            lower.startsWith("ascii ") -> trimmed.substringAfter(' ').toByteArray(Charsets.UTF_8)
            lower.startsWith("feed") -> {
                val n = lower.removePrefix("feed").trim().toIntOrNull()?.coerceIn(0, 255) ?: 3
                EscPos.feed(n)
            }
            lower.startsWith("op ") -> runOp(trimmed.substringAfter(' ').trim())
            else -> ByteArray(0)
        }
    }

    private fun runOp(spec: String): ByteArray {
        val parts = spec.trim().split(Regex("\\s+"))
        return when (parts.firstOrNull()?.lowercase()) {
            "feed" -> {
                val arg = parts.drop(1).firstOrNull { it.startsWith("lines=") }
                    ?.substringAfter('=')?.toIntOrNull()?.coerceIn(0, 255) ?: 3
                EscPos.feed(arg)
            }
            "init" -> EscPos.initialize()
            else -> ByteArray(0)
        }
    }

    private fun parseHex(text: String): ByteArray {
        val tokens = text.trim().split(Regex("\\s+")).flatMap { token ->
            // Accept both "1B 40" and "1B40".
            if (token.length > 2 && token.length % 2 == 0) {
                token.chunked(2)
            } else {
                listOf(token)
            }
        }
        val out = ArrayList<Byte>()
        tokens.forEach { token ->
            if (token.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' } && token.isNotEmpty()) {
                token.toIntOrNull(16)?.let { out += it.toByte() }
            }
        }
        return out.toByteArray()
    }
}
