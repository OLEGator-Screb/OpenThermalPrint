package app.openthermalprint.core.data

import app.openthermalprint.core.model.InkPluginManifest
import app.openthermalprint.core.model.InkPluginPack
import app.openthermalprint.core.model.InkProfile
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Pure parser and install-state helper for declarative ZIP protocol packs.
 * Kept independent of Android so archive validation and persistence rules can be unit tested.
 */
internal object InkPackArchive {

    val JSON = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    val PACKS_SERIALIZER = ListSerializer(InkPluginPack.serializer())

    const val MAX_ARCHIVE_BYTES = 2 * 1024 * 1024
    const val MAX_UNCOMPRESSED_BYTES = 8 * 1024 * 1024
    const val MAX_ENTRIES = 64
    const val MAX_PROFILES = 32
    const val MAX_STEPS = 200
    val RASTER_STYLES = setOf("escpos_gsv0", "phomemo_raster", "row_stream", "graphics_column")

    fun parse(bytes: ByteArray): InkPluginPack {
        require(bytes.size <= MAX_ARCHIVE_BYTES) { "Plugin pack is too large (max 2 MB)" }
        var manifest: InkPluginManifest? = null
        val profiles = mutableListOf<InkProfile>()
        var totalUncompressed = 0
        var entries = 0
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                entries++
                if (entries > MAX_ENTRIES) error("Plugin pack has too many files")
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = zip.read(buffer)
                    if (n < 0) break
                    totalUncompressed += n
                    if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                        error("Plugin pack is too large when unpacked")
                    }
                    out.write(buffer, 0, n)
                }
                val text = out.toByteArray().decodeToString()
                val name = entry.name.replace('\\', '/')
                when {
                    name == "manifest.json" -> manifest = JSON.decodeFromString(
                        InkPluginManifest.serializer(),
                        text,
                    )
                    name.startsWith("templates/") && name.endsWith(".json") -> {
                        val profile = JSON.decodeFromString(InkProfile.serializer(), text)
                        validateProfile(profile)
                        profiles += profile
                    }
                }
                if (manifest != null && profiles.size > MAX_PROFILES) {
                    error("Plugin pack has too many profiles")
                }
            }
        }
        val m = manifest ?: error("Plugin pack has no manifest.json")
        require(m.schema == 1) { "Unsupported plugin schema: ${m.schema}" }
        require(m.id.isNotBlank() && m.name.isNotBlank()) { "Plugin manifest needs id and name" }
        require(':' !in m.id) { "Plugin manifest id cannot contain ':'" }
        require(profiles.isNotEmpty()) { "Plugin pack has no printer profiles" }
        require(profiles.map { it.id }.distinct().size == profiles.size) {
            "Profile ids must be unique"
        }
        // New packs stay disabled until the user explicitly enables them.
        return InkPluginPack(manifest = m, profiles = profiles, enabled = false)
    }

    private fun validateProfile(profile: InkProfile) {
        require(profile.schema == 1) { "Unsupported profile schema: ${profile.schema}" }
        require(profile.id.isNotBlank() && profile.name.isNotBlank()) {
            "Profile needs id and name"
        }
        require(':' !in profile.id) { "Profile id cannot contain ':'" }
        require(profile.paperWidthDots in 64..576) {
            "Paper width must be 64..576 dots"
        }
        require(profile.rasterStyle in RASTER_STYLES) {
            "Unknown raster style: ${profile.rasterStyle}"
        }
        require(profile.init.size + profile.raster.size + profile.feed.size + profile.cut.size <= MAX_STEPS) {
            "Too many commands in profile ${profile.id}"
        }
        require(profile.chunkSize in 16..16384) { "chunkSize must be 16..16384" }
        require(profile.chunkDelayMs in 0..5000) { "chunkDelayMs must be 0..5000" }
        require(profile.drainMs in 0..60000) { "drainMs must be 0..60000" }
    }

    /**
     * Merges a freshly parsed pack into the installed list. New packs start disabled;
     * reinstalling an existing pack id keeps the user's enabled/disabled choice.
     */
    fun mergeInstalled(
        installed: List<InkPluginPack>,
        incoming: InkPluginPack,
    ): Pair<List<InkPluginPack>, InkPluginPack> {
        val previous = installed.firstOrNull { it.manifest.id == incoming.manifest.id }
        val pack = incoming.copy(enabled = previous?.enabled ?: false)
        val next = listOf(pack) + installed.filterNot { it.manifest.id == incoming.manifest.id }
        return next to pack
    }
}
