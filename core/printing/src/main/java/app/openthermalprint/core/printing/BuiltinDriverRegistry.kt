package app.openthermalprint.core.printing

import app.openthermalprint.core.model.BuiltinDriverSpec
import app.openthermalprint.core.model.PrinterProtocolFamily

/** Maps the expanded built-in catalog families to their encoder/session implementations. */
object BuiltinDriverRegistry {
    fun driverFor(spec: BuiltinDriverSpec): BuiltinPrinterDriver? = when (spec.family) {
        PrinterProtocolFamily.CAT_TINY -> TinyV5Drivers.CatTinyDriver
        PrinterProtocolFamily.V5G -> TinyV5Drivers.V5GDriver
        PrinterProtocolFamily.V5X -> TinyV5Drivers.V5XDriver
        PrinterProtocolFamily.V5C -> TinyV5Drivers.V5CDriver
        PrinterProtocolFamily.LUCK_NORMAL,
        PrinterProtocolFamily.LUCK_A4,
        -> LuckPeriPageMarklifeDrivers.LuckDriver
        PrinterProtocolFamily.PERIPAGE -> LuckPeriPageMarklifeDrivers.PeriPageDriver
        PrinterProtocolFamily.MARKLIFE_L11,
        PrinterProtocolFamily.MARKLIFE_X2,
        PrinterProtocolFamily.MARKLIFE_P50,
        PrinterProtocolFamily.MARKLIFE_S8,
        -> LuckPeriPageMarklifeDrivers.MarklifeDriver
        PrinterProtocolFamily.PHOMEMO,
        PrinterProtocolFamily.PRINTMASTER,
        PrinterProtocolFamily.PHOMEMO_P12,
        PrinterProtocolFamily.PHOMEMO_D,
        PrinterProtocolFamily.PHOMEMO_M04,
        -> PhomemoToPrintDrivers.PhomemoDriver
        PrinterProtocolFamily.TOPRINT_HPRT_ESC,
        PrinterProtocolFamily.TOPRINT_TSPL,
        PrinterProtocolFamily.ELEPH_ESC,
        PrinterProtocolFamily.ELEPH_TSPL,
        -> PhomemoToPrintDrivers.ToPrintElephDriver
        PrinterProtocolFamily.FUNNY_LX -> FunnyLxDriver
        PrinterProtocolFamily.INSTAPRINT -> InstaPrintDriver
        PrinterProtocolFamily.YK_ASTRA -> YkAstraDriver
        PrinterProtocolFamily.NIIMBOT -> null // handled by the dedicated NiimbotPrinter GATT session
        PrinterProtocolFamily.ESC_POS,
        PrinterProtocolFamily.TSPL,
        PrinterProtocolFamily.CPCL,
        -> null
    }
}
