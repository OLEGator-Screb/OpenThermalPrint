package app.openthermalprint.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelSizeTest {

    @Test
    fun `roll uses the full head and grows with content`() {
        val roll = LabelSize.ROLL

        assertTrue(roll.isRoll)
        assertEquals(384, roll.widthDots(384))
        assertEquals(576, roll.widthDots(576))
        assertNull(roll.heightDots())
    }

    @Test
    fun `width snaps to whole bytes and may exceed the head`() {
        assertEquals(320, LabelSize(40, 30).widthDots(576))
        assertEquals(400, LabelSize(50, 30).widthDots(384))
        assertEquals(640, LabelSize(80, 50).widthDots(576))
        assertEquals(800, LabelSize(100, 50).widthDots(384))
    }

    @Test
    fun `fixed height converts millimetres to dots`() {
        assertEquals(240, LabelSize(40, 30).heightDots())
        assertEquals(400, LabelSize(50, 50).heightDots())
        assertEquals(8000, LabelSize(40, 1000).heightDots())
    }

    @Test
    fun `custom input is clamped to manual bounds`() {
        assertEquals(10, LabelSize.custom(2, 30, 72).widthMm)
        assertEquals(72, LabelSize.custom(120, 30, 72).widthMm)
        assertEquals(5, LabelSize.custom(40, 1, 72).heightMm)
        assertEquals(300, LabelSize.custom(40, 900, 72).heightMm)
        assertEquals(0, LabelSize.custom(40, 0, 72).heightMm)
        assertEquals(200, LabelSize.custom(200, 1500, 250, 2000).widthMm)
        assertEquals(1500, LabelSize.custom(200, 1500, 250, 2000).heightMm)
    }

    @Test
    fun `printer limits are not capped by the print head`() {
        val printer = PrinterConfig(
            id = "p",
            name = "P",
            driverId = Drivers.ESC_POS_58,
            labelMaxWidthMm = 120,
            labelMaxHeightMm = 2000,
        )

        assertEquals(120, printer.maxLabelWidthMm)
        assertEquals(2000, printer.maxLabelHeightMm)
        assertEquals(384, printer.labelWidthDots)
        assertEquals(800, printer.copy(labelSize = LabelSize(100, 500)).labelWidthDots)
    }

    @Test
    fun `bitmap budget rejects oversized label dimensions`() {
        assertTrue(LabelSize(100, 200).fitsBitmapBudget(384))
        assertFalse(LabelSize(2500, 1000).fitsBitmapBudget(384))
        assertTrue(LabelSize(6000, 0).fitsBitmapBudget(384))
        assertFalse(LabelSize(7000, 0).fitsBitmapBudget(384))

        assertEquals(1250, LabelSize.maxHeightMmFor(100, 384))
        assertTrue(LabelSize.maxHeightDotsForWidthDots(384) >= 20_000)
    }

    @Test
    fun `presets fit the head width`() {
        assertTrue(LabelPresets.forPaperWidth(384).all { it.widthMm * DOTS_PER_MM <= 384 })
        assertTrue(LabelPresets.forPaperWidth(576).any { it.widthMm == 72 })
    }

    @Test
    fun `B21S has a 384 dot head while D110 stays 96 dots`() {
        assertEquals(384, Drivers.paperWidthDots(Drivers.NIIMBOT_B21S))
        assertEquals(96, Drivers.paperWidthDots(Drivers.NIIMBOT_D110))
        assertEquals(384, LabelSize.ROLL.widthDots(Drivers.paperWidthDots(Drivers.NIIMBOT_B21S)))
        assertEquals(96, LabelSize.ROLL.widthDots(Drivers.paperWidthDots(Drivers.NIIMBOT_D110)))
    }
}

class PrinterModelTest {

    @Test
    fun `detects known Phomemo names`() {
        assertEquals(Drivers.PHOMEMO_M220, PrinterModels.detect("Phomemo M220")?.driverId)
        assertEquals(Drivers.PHOMEMO_M221, PrinterModels.detect("M221-1234")?.driverId)
        assertEquals(Drivers.PHOMEMO_M110, PrinterModels.detect("m120")?.driverId)
        assertNull(PrinterModels.detect("Thermal Printer"))
        assertNull(PrinterModels.detect(null))
    }

    @Test
    fun `unknown devices fall back to ESC POS 58`() {
        assertEquals(Drivers.ESC_POS_58, Drivers.detectFromName("Random BT Printer"))
        assertEquals(Drivers.PHOMEMO_M220, Drivers.detectFromName("Phomemo M220"))
    }

    @Test
    fun `detects B21S and D110 as separate drivers`() {
        assertEquals(Drivers.NIIMBOT_B21S, PrinterModels.detect("B21S-123456")?.driverId)
        assertEquals(Drivers.NIIMBOT_B21S, PrinterModels.detect("b21s_c2b")?.driverId)
        assertEquals(Drivers.NIIMBOT_D110, PrinterModels.detect("D110-123456")?.driverId)
        assertEquals(Drivers.NIIMBOT_B1, PrinterModels.detect("B21-123456")?.driverId)
    }

    @Test
    fun `migrates saved B21S printers away from the D110 driver`() {
        assertEquals(
            Drivers.NIIMBOT_B21S,
            PrinterModels.migrateLegacyDriver(Drivers.NIIMBOT_D110, "B21S-ABC"),
        )
        assertEquals(
            Drivers.NIIMBOT_D110,
            PrinterModels.migrateLegacyDriver(Drivers.NIIMBOT_D110, "D110-ABC"),
        )
        assertEquals(
            Drivers.NIIMBOT_B1,
            PrinterModels.migrateLegacyDriver(Drivers.NIIMBOT_B1, "B21S-ABC"),
        )
    }
}
