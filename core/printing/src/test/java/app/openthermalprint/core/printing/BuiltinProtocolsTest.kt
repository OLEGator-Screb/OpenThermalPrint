package app.openthermalprint.core.printing

import app.openthermalprint.core.model.BuiltinCatalog
import app.openthermalprint.core.model.BuiltinPaperMode
import app.openthermalprint.core.model.LabelSize
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.TransportType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinProtocolsTest {

    private class RecordingTransport : PrinterTransport {
        val writes = mutableListOf<ByteArray>()

        override suspend fun connect() = Unit

        override suspend fun write(bytes: ByteArray, onProgress: (Int) -> Unit) {
            writes += bytes
            onProgress(bytes.size)
        }

        override suspend fun read(timeoutMs: Long): ByteArray = ByteArray(0)

        override suspend fun close() = Unit

        fun all(): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            writes.forEach { out.write(it) }
            return out.toByteArray()
        }
    }

    private fun raster(width: Int = 384, height: Int = 2): RasterImage {
        val row = ByteArray(width / 8) { 0xAA.toByte() }
        val data = ByteArray(width / 8 * height)
        for (y in 0 until height) System.arraycopy(row, 0, data, y * (width / 8), row.size)
        return RasterImage(width, height, data)
    }

    private fun config(driverId: String, label: LabelSize = LabelSize.ROLL): PrinterConfig =
        PrinterConfig(
            id = "test",
            name = "Test",
            driverId = driverId,
            transport = TransportType.BLE,
            address = "00:11:22:33:44:55",
            labelSize = label,
        )

    private suspend fun runDriver(driver: BuiltinPrinterDriver, driverId: String, r: RasterImage = raster()): ByteArray {
        val spec = requireNotNull(BuiltinCatalog.spec(driverId)) { "missing spec $driverId" }
        val transport = RecordingTransport()
        driver.print(transport, config(driverId), spec, r) {}
        return transport.all()
    }

    private fun ByteArray.hex(): String = joinToString("") { "%02X".format(it) }

    @Test
    fun `cat tiny driver emits cat prefix and lattice packets`() = runBlocking {
        val bytes = runDriver(TinyV5Drivers.CatTinyDriver, "builtin.gb01")
        assertTrue(bytes.hex().startsWith("5178A300"))
        assertTrue(bytes.hex().contains("5178A6000B00AA55173844"))
    }

    @Test
    fun `v5g emits prefixed rows and finish lattice`() = runBlocking {
        val bytes = runDriver(TinyV5Drivers.V5GDriver, "builtin.mx05")
        val hex = bytes.hex()
        assertTrue(hex.startsWith("5178F200020001"))
        assertTrue(hex.contains("5178A6000B00AA55173844"))
        assertTrue(hex.contains("5178A6000B00AA551700"))
    }

    @Test
    fun `v5x emits connect init start and finalizer`() = runBlocking {
        val bytes = runDriver(TinyV5Drivers.V5XDriver, "builtin.v5x")
        val hex = bytes.hex()
        assertTrue(hex.startsWith("2221B10001000000FF"))
        assertTrue(hex.contains("2221A9000400"))
        assertTrue(hex.endsWith("2221AD000100000000"))
    }

    @Test
    fun `v5c emits connect settings rows and status query`() = runBlocking {
        val bytes = runDriver(TinyV5Drivers.V5CDriver, "builtin.ytb01")
        val hex = bytes.hex()
        assertTrue(hex.startsWith("5688AA0001000000FF"))
        assertTrue(hex.contains("5688A30001000101FF"))
        assertTrue(hex.contains("5688A60002003000"))
        assertTrue(hex.contains("5688A10001000000FF"))
    }

    @Test
    fun `luck normal emits enable raster and finalize`() = runBlocking {
        val bytes = runDriver(LuckPeriPageMarklifeDrivers.LuckDriver, "builtin.luck_a2")
        val hex = bytes.hex()
        assertTrue(hex.startsWith("10FF10000"))
        assertTrue(hex.contains("10FFF103"))
        assertTrue(hex.contains("1D7630"))
        assertTrue(hex.endsWith("10FFF145"))
    }

    @Test
    fun `peripage reset and big endian raster header`() = runBlocking {
        val bytes = runDriver(LuckPeriPageMarklifeDrivers.PeriPageDriver, "builtin.peripage_a6p", raster(576, 1))
        val hex = bytes.hex()
        assertTrue(hex.startsWith("10FFFE01000000000000000000000000"))
        assertTrue(hex.contains("1D76300000480001"))
    }

    @Test
    fun `marklife l11 and x2 use distinct command dialects`() = runBlocking {
        val l11 = runDriver(LuckPeriPageMarklifeDrivers.MarklifeDriver, "builtin.marklife_p15").hex()
        assertTrue(l11.contains("10FFF102"))
        assertTrue(l11.contains("1D7630"))
        assertTrue(l11.endsWith("10FFF145"))

        val x2 = runDriver(LuckPeriPageMarklifeDrivers.MarklifeDriver, "builtin.marklife_m60").hex()
        assertTrue(x2.contains("1FC00100"))
        assertTrue(x2.contains("1F10"))
        assertTrue(x2.contains("1FC00101"))
        assertTrue(x2.endsWith("1F1100"))
    }

    @Test
    fun `phomemo compact and printmaster use expected headers`() = runBlocking {
        val compact = runDriver(PhomemoToPrintDrivers.PhomemoDriver, "builtin.phomemo_m02").hex()
        assertTrue(compact.startsWith("1B40"))
        assertTrue(compact.contains("1F110202"))
        assertTrue(compact.contains("1F113500"))
        assertTrue(compact.contains("1D7630"))

        val master = runDriver(PhomemoToPrintDrivers.PhomemoDriver, "builtin.printmaster_m110").hex()
        assertTrue(master.contains("1B40"))
        assertTrue(master.contains("1FF00500"))
        assertTrue(master.contains("1FF00300"))
    }

    @Test
    fun `toprint and eleph tspl contain printable framebuffer`() = runBlocking {
        val toprint = runDriver(PhomemoToPrintDrivers.ToPrintElephDriver, "builtin.toprint_tspl_p1").hex()
        assertTrue(toprint.contains("10FF100302"))
        assertTrue(toprint.hexToAscii().contains("PRINT 1,1"))

        val eleph = runDriver(PhomemoToPrintDrivers.ToPrintElephDriver, "builtin.eleph_tspl_p1").hex()
        assertTrue(eleph.hexToAscii().contains("PRINT 1,1"))
        assertTrue(eleph.hexToAscii().contains("BITMAP 0,0,"))
    }

    @Test
    fun `funny lx yk astra and instaprint emit family headers`() = runBlocking {
        val funny = runDriver(FunnyLxDriver, "builtin.funny_lx_d01").hex()
        assertTrue(funny.contains("5A0100"))
        assertTrue(funny.contains("5A0400"))

        val yk = runDriver(YkAstraDriver, "builtin.orgstra_s001").hex()
        assertTrue(yk.startsWith("64"))
        assertTrue(yk.endsWith("9B"))

        val insta = runDriver(InstaPrintDriver, "builtin.instaprint_ctp500_coreprint").hex()
        assertTrue(insta.startsWith("1B401D49F00F"))
        assertTrue(insta.contains("1D7630"))
    }

    private fun String.hexToAscii(): String {
        val bytes = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return String(bytes, Charsets.ISO_8859_1)
    }
}
