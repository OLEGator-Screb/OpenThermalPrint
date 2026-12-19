package app.openthermalprint.core.printing

/**
 * Encoder for "Cat printer" / "Meow" BLE thermal printers (GB01, GB02, GB03, GT01, MX05, MX06,
 * MX10). Ported from the open-source MeowPrinterEncoder (MIT, Niels Leenheer), which follows
 * NaitLee's Cat-Printer `commander.py` and rbaron's `catprinter`.
 *
 * Packet: `51 78 cmd 00 lenL lenH payload… crc8 FF`. CRC8 uses polynomial 0x07, init 0, over the
 * payload only. Print width is 384 dots; rows wider than the head are clipped. Rows are sent as
 * RLE runs (BF) when shorter, otherwise as raw bitmap rows (A2) with every byte bit-reversed
 * (printer expects LSB-first dots).
 */
object CatPrinter {

    const val SERVICE_UUID = "0000ae30-0000-1000-8000-00805f9b34fb"
    const val WRITE_UUID = "0000ae01-0000-1000-8000-00805f9b34fb"
    const val NOTIFY_UUID = "0000ae02-0000-1000-8000-00805f9b34fb"
    const val WIDTH_DOTS = 384

    private const val CMD_GET_STATE = 0xA3
    private const val CMD_UPDATE_DEVICE = 0xA9
    private const val CMD_SET_DPI = 0xA4
    private const val CMD_SET_SPEED = 0xBD
    private const val CMD_SET_ENERGY = 0xAF
    private const val CMD_APPLY_ENERGY = 0xBE
    private const val CMD_LATTICE = 0xA6
    private const val CMD_DRAW_BITMAP = 0xA2
    private const val CMD_DRAW_COMPRESSED = 0xBF
    private const val CMD_FEED_PAPER = 0xA1

    private val LATTICE_START = intArrayOf(
        0xAA, 0x55, 0x17, 0x38, 0x44, 0x5F, 0x5F, 0x5F, 0x44, 0x38, 0x2C,
    )
    private val LATTICE_END = intArrayOf(
        0xAA, 0x55, 0x17, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x17,
    )

    private val reversed = IntArray(256) { value ->
        var v = 0
        for (bit in 0 until 8) {
            v = (v shl 1) or ((value shr bit) and 1)
        }
        v
    }

    private val crcTable = IntArray(256) { i ->
        var crc = i
        for (bit in 0 until 8) {
            crc = if ((crc and 0x80) != 0) ((crc shl 1) xor 0x07) and 0xFF else (crc shl 1) and 0xFF
        }
        crc
    }

    /** Builds one packet per command, in the order the reference implementation sends them. */
    fun buildPackets(
        raster: RasterImage,
        speed: Int = 0x20,
        energy: Int = 0x2EE0,
        feed: Int = 96,
    ): List<ByteArray> {
        val stride = WIDTH_DOTS / 8
        val packets = ArrayList<ByteArray>(raster.height + 12)

        packets += packet(CMD_GET_STATE, intArrayOf(0x00))
        packets += packet(CMD_SET_DPI, intArrayOf(0x32))
        packets += packet(CMD_SET_SPEED, intArrayOf(speed and 0xFF))
        packets += packet(CMD_SET_ENERGY, intArrayOf(energy and 0xFF, (energy shr 8) and 0xFF))
        packets += packet(CMD_APPLY_ENERGY, intArrayOf(0x01))
        packets += packet(CMD_UPDATE_DEVICE, intArrayOf(0x00))
        packets += packet(CMD_LATTICE, LATTICE_START)

        val row = ByteArray(stride)
        val sourceStride = raster.stride
        for (y in 0 until raster.height) {
            row.fill(0)
            System.arraycopy(
                raster.data,
                y * sourceStride,
                row,
                0,
                minOf(sourceStride, stride),
            )
            val runs = runLengthEncode(row)
            if (runs.size <= stride) {
                packets += packet(CMD_DRAW_COMPRESSED, runs)
            } else {
                val raw = IntArray(stride) { reversed[row[it].toInt() and 0xFF] }
                packets += packet(CMD_DRAW_BITMAP, raw)
            }
        }

        packets += packet(CMD_LATTICE, LATTICE_END)
        packets += packet(CMD_FEED_PAPER, intArrayOf(feed and 0xFF, (feed shr 8) and 0xFF))
        return packets
    }

    fun packet(command: Int, payload: IntArray): ByteArray {
        val out = ByteArray(payload.size + 8)
        out[0] = 0x51
        out[1] = 0x78
        out[2] = command.toByte()
        out[3] = 0x00
        out[4] = (payload.size and 0xFF).toByte()
        out[5] = ((payload.size shr 8) and 0xFF).toByte()
        for (i in payload.indices) out[6 + i] = payload[i].toByte()
        out[6 + payload.size] = crc8(payload).toByte()
        out[7 + payload.size] = 0xFF.toByte()
        return out
    }

    fun crc8(bytes: IntArray): Int {
        var crc = 0
        for (b in bytes) crc = crcTable[(crc xor b) and 0xFF]
        return crc
    }

    /** One byte per run: bit 7 = dot value (1 black), bits 0..6 = run length 1..127. */
    fun runLengthEncode(row: ByteArray): IntArray {
        val out = ArrayList<Int>(row.size)
        var value = -1
        var run = 0
        fun append(runLength: Int, dotValue: Int) {
            var left = runLength
            while (left > 0x7F) {
                out += 0x7F or (dotValue shl 7)
                left -= 0x7F
            }
            if (left > 0) out += (dotValue shl 7) or left
        }
        for (i in 0 until row.size * 8) {
            val dot = (row[i shr 3].toInt() shr (7 - (i and 7))) and 1
            if (dot == value) {
                run++
            } else {
                if (run > 0) append(run, value)
                value = dot
                run = 1
            }
        }
        if (run > 0) append(run, value)
        return out.toIntArray()
    }
}
