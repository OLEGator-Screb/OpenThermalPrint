package app.openthermalprint.core.model

import kotlinx.serialization.Serializable

/**
 * Declarative printer protocol pack (a plain `*.zip` archive).
 *
 * A pack only describes bytes: init commands, a raster style, feed/cut commands. It never
 * contains executable code and cannot access the network.
 */
@Serializable
data class InkPluginManifest(
    val schema: Int = 1,
    val id: String,
    val name: String,
    val version: String = "1.0.0",
    val author: String = "",
    val description: String = "",
)

/** One declarative printer profile inside a ZIP protocol pack. */
@Serializable
data class InkProfile(
    val schema: Int = 1,
    val id: String,
    val name: String,
    val paperWidthDots: Int = 384,
    /** `escpos_gsv0`, `phomemo_raster`, `row_stream` or `graphics_column`. */
    val rasterStyle: String = "escpos_gsv0",
    val init: List<String> = emptyList(),
    val raster: List<String> = emptyList(),
    val feed: List<String> = listOf("op feed lines=3"),
    val cut: List<String> = emptyList(),
    val chunkSize: Int = 512,
    val chunkDelayMs: Long = 20L,
    val drainMs: Long = 0L,
)

/** An installed ZIP protocol pack with its profiles and enabled state. */
@Serializable
data class InkPluginPack(
    val manifest: InkPluginManifest,
    val profiles: List<InkProfile>,
    val enabled: Boolean = false,
) {
    fun driverId(profile: InkProfile): String =
        Drivers.templateDriverId(manifest.id, profile.id, profile.paperWidthDots)
}

/** Driver advertised by an APK plugin. */
@Serializable
data class ApkPluginDriver(
    val id: String,
    val name: String,
    val paperWidthDots: Int = 384,
)

/** Descriptor returned by an APK plugin service. */
@Serializable
data class ApkPluginDescriptor(
    val id: String,
    val name: String,
    val version: String = "1.0.0",
    val author: String = "",
    val description: String = "",
    val drivers: List<ApkPluginDriver> = emptyList(),
)

/** One discovered APK plugin, with the package that hosts its service. */
data class ApkPluginInfo(
    val packageName: String,
    val descriptor: ApkPluginDescriptor,
    val enabled: Boolean,
)
