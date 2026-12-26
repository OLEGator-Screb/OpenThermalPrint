package app.openthermalprint.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinCatalogTest {

    @Test
    fun catalogCoversAllFamiliesAndHasValidGeometry() {
        assertTrue(BuiltinCatalog.specs.size > 150)
        val ids = BuiltinCatalog.specs.map { it.driverId }
        assertEquals(ids.size, ids.toSet().size)
        BuiltinCatalog.specs.forEach { spec ->
            assertTrue("${spec.driverId} width", spec.widthDots > 0 && spec.widthDots % 8 == 0)
            assertTrue("${spec.driverId} dpi", spec.dpi in 150..1200)
            assertTrue("${spec.driverId} aliases", spec.aliases.size <= 64)
        }
        val families = BuiltinCatalog.specs.map { it.family }.toSet()
        listOf(
            PrinterProtocolFamily.CAT_TINY,
            PrinterProtocolFamily.V5G,
            PrinterProtocolFamily.V5X,
            PrinterProtocolFamily.V5C,
            PrinterProtocolFamily.NIIMBOT,
            PrinterProtocolFamily.PHOMEMO,
            PrinterProtocolFamily.PRINTMASTER,
            PrinterProtocolFamily.LUCK_NORMAL,
            PrinterProtocolFamily.LUCK_A4,
            PrinterProtocolFamily.PERIPAGE,
            PrinterProtocolFamily.MARKLIFE_L11,
            PrinterProtocolFamily.MARKLIFE_X2,
            PrinterProtocolFamily.MARKLIFE_P50,
            PrinterProtocolFamily.TOPRINT_HPRT_ESC,
            PrinterProtocolFamily.TOPRINT_TSPL,
            PrinterProtocolFamily.ELEPH_TSPL,
            PrinterProtocolFamily.FUNNY_LX,
            PrinterProtocolFamily.INSTAPRINT,
            PrinterProtocolFamily.YK_ASTRA,
        ).forEach { assertTrue("missing family $it", it in families) }
    }

    @Test
    fun catalogDetectionAndDriverHelpersWork() {
        assertNotNull(PrinterModels.detect("GB03"))
        assertNotNull(PrinterModels.detect("MXW01"))
        assertNotNull(PrinterModels.detect("PeriPage A6+"))
        assertNotNull(PrinterModels.detect("Marklife P15"))
        assertNotNull(PrinterModels.detect("CorePrint"))
        assertNotNull(PrinterModels.detect("TPA46"))

        val spec = BuiltinCatalog.spec("builtin.gb01")
        assertNotNull(spec)
        assertEquals(PrinterProtocolFamily.CAT_TINY, spec!!.family)
        assertTrue(Drivers.usesCatProtocol(spec.driverId))
        assertEquals(spec.widthDots, Drivers.paperWidthDots(spec.driverId))
        assertEquals(spec.manufacturer, PrinterModels.manufacturerFor(spec.driverId))
        assertEquals(spec.displayName, PrinterModels.fromDriver(spec.driverId)?.name)

        val marklife = BuiltinCatalog.spec("builtin.marklife_p15")
        assertNotNull(marklife)
        assertEquals(PrinterProtocolFamily.MARKLIFE_L11, marklife!!.family)
        assertEquals(TransportType.BLE, marklife.preferredTransport)

        val peripage = BuiltinCatalog.spec("builtin.peripage_a6p")
        assertNotNull(peripage)
        assertEquals(TransportType.SPP, peripage!!.preferredTransport)
        assertEquals(576, peripage.widthDots)
    }

    @Test
    fun legacyDriversRemainUnchanged() {
        assertEquals(Drivers.PHOMEMO_M220, PrinterModels.detect("Phomemo M220")?.driverId)
        assertEquals(Drivers.NIIMBOT_B21S, PrinterModels.detect("B21S-123456")?.driverId)
        assertEquals(Drivers.CAT_MEOW, PrinterModels.detect("MX06")?.driverId)
        assertFalse(Drivers.usesPhomemoProtocol(Drivers.ESC_POS_58))
    }
}
