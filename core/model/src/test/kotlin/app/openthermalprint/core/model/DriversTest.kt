package app.openthermalprint.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DriversTest {

    @Test
    fun `template driver id encodes and parses pack profile and width`() {
        val driver = Drivers.templateDriverId("testpack", "profile", 384)

        assertEquals("template.testpack:profile:384", driver)
        assertTrue(Drivers.isTemplateDriver(driver))
        assertFalse(Drivers.isPluginDriver(driver))
        assertEquals(384, Drivers.paperWidthDots(driver))
        assertEquals(576, Drivers.paperWidthDots("template.testpack:profile:576"))
        assertEquals(384, Drivers.paperWidthDots("template.testpack:profile:32"))
        assertEquals(384, Drivers.paperWidthDots("template.testpack:profile:wide"))
    }

    @Test
    fun `plugin driver id encodes package local driver and width`() {
        val driver = Drivers.pluginDriverId("com.example.plugin", "local_driver", 576)

        assertEquals("plugin.com.example.plugin:local_driver:576", driver)
        assertTrue(Drivers.isPluginDriver(driver))
        assertFalse(Drivers.isTemplateDriver(driver))
        assertEquals("com.example.plugin", Drivers.pluginPackage(driver))
        assertEquals("local_driver", Drivers.pluginLocalDriver(driver))
        assertEquals(576, Drivers.paperWidthDots(driver))
    }

    @Test
    fun `non plugin ids have no plugin metadata`() {
        assertNull(Drivers.pluginPackage(Drivers.ESC_POS_58))
        assertNull(Drivers.pluginLocalDriver(Drivers.ESC_POS_58))
        assertNull(Drivers.pluginPackage("template.testpack:profile:384"))
        assertNull(Drivers.pluginLocalDriver("template.testpack:profile:384"))
        assertNull(Drivers.pluginPackage("plugin.:driver:384"))
        assertNull(Drivers.pluginLocalDriver("plugin.pkg::384"))
    }

    @Test
    fun `built-in widths fall back to the driver defaults`() {
        assertEquals(384, Drivers.paperWidthDots(Drivers.ESC_POS_58))
        assertEquals(576, Drivers.paperWidthDots(Drivers.ESC_POS_80))
        assertEquals(384, Drivers.paperWidthDots(Drivers.PHOMEMO_M110))
        assertEquals(576, Drivers.paperWidthDots(Drivers.PHOMEMO_M220))
        assertEquals(576, Drivers.paperWidthDots(Drivers.PHOMEMO_M221))
        assertEquals(96, Drivers.paperWidthDots(Drivers.NIIMBOT_D11))
        assertEquals(96, Drivers.paperWidthDots(Drivers.NIIMBOT_D110))
        assertEquals(576, Drivers.paperWidthDots(Drivers.TSPL_80))
        assertEquals(576, Drivers.paperWidthDots(Drivers.CPCL_80))
        assertEquals(384, Drivers.paperWidthDots(Drivers.CAT_MEOW))
        assertEquals(384, Drivers.paperWidthDots("unknown_driver"))
    }

    @Test
    fun `manufacturer is inferred for built-in pack and apk plugin drivers`() {
        assertEquals(
            PrinterManufacturer.PHOMEMO,
            PrinterModels.manufacturerFor(Drivers.PHOMEMO_M110),
        )
        assertEquals(
            PrinterManufacturer.ESC_POS,
            PrinterModels.manufacturerFor(Drivers.ESC_POS_80),
        )
        assertEquals(
            PrinterManufacturer.PLUGIN,
            PrinterModels.manufacturerFor("template.testpack:test:384"),
        )
        assertEquals(
            PrinterManufacturer.PLUGIN,
            PrinterModels.manufacturerFor(
                Drivers.pluginDriverId("com.example.plugin", "driver", 384),
            ),
        )
        assertEquals(
            PrinterManufacturer.GENERIC,
            PrinterModels.manufacturerFor("unknown_driver"),
        )
    }

    @Test
    fun `ink pack builds template driver from profile width`() {
        val manifest = InkPluginManifest(id = "testpack", name = "Test Pack")
        val narrow = InkProfile(id = "test", name = "Test", paperWidthDots = 384)
        val wide = InkProfile(id = "wide", name = "Wide", paperWidthDots = 576)
        val pack = InkPluginPack(manifest = manifest, profiles = listOf(narrow, wide))

        assertEquals("template.testpack:test:384", pack.driverId(narrow))
        assertEquals("template.testpack:wide:576", pack.driverId(wide))
    }
}
