package app.openthermalprint.core.data

import android.content.Context
import android.net.Uri
import app.openthermalprint.core.model.InkPluginManifest
import app.openthermalprint.core.model.InkPluginPack
import app.openthermalprint.core.model.InkProfile
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Stores declarative protocol packs (plain `*.zip` archives; legacy `.inkplugin` files are also ZIPs).
 *
 * Import validates the archive before saving it: size limits, required manifest, known raster
 * style and at most 32 profiles. A pack is data only; no code is executed.
 */
class InkPluginRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(InkPluginPack.serializer())

    private val _packs = MutableStateFlow(load())
    val packs: StateFlow<List<InkPluginPack>> = _packs.asStateFlow()

    fun installed(): List<InkPluginPack> = _packs.value

    /** Finds an enabled profile by its full driver id. */
    fun findProfile(driverId: String): InkProfile? = _packs.value
        .asSequence()
        .filter { it.enabled }
        .flatMap { pack -> pack.profiles.asSequence().filter { pack.driverId(it) == driverId } }
        .firstOrNull()

    /** Finds the pack that owns the profile with [driverId]. */
    fun findPack(driverId: String): InkPluginPack? = _packs.value.firstOrNull { pack ->
        pack.enabled && pack.profiles.any { pack.driverId(it) == driverId }
    }

    fun install(uri: Uri): Result<InkPluginPack> = runCatching {
        val bytes = appContext.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                total += n
                if (total > MAX_ARCHIVE_BYTES) error("Plugin pack is too large (max 2 MB)")
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        } ?: error("Cannot open the selected file")
        installParsed(bytes)
    }

    /**
     * Installs a pack from raw ZIP bytes (used by the plugin catalog after SHA-256 verification).
     * When [expectedManifestId] / [expectedVersion] are set the archive must match the catalog
     * entry before anything is persisted.
     */
    fun installBytes(
        bytes: ByteArray,
        expectedManifestId: String? = null,
        expectedVersion: String? = null,
    ): Result<InkPluginPack> = runCatching {
        installParsed(
            bytes = bytes,
            expectedManifestId = expectedManifestId,
            expectedVersion = expectedVersion,
        )
    }

    private fun installParsed(
        bytes: ByteArray,
        expectedManifestId: String? = null,
        expectedVersion: String? = null,
    ): InkPluginPack {
        require(bytes.size <= MAX_ARCHIVE_BYTES) { "Plugin pack is too large (max 2 MB)" }
        val pack = parse(bytes)
        if (expectedManifestId != null) {
            require(pack.manifest.id == expectedManifestId) {
                "Pack id '${pack.manifest.id}' does not match catalog id '$expectedManifestId'"
            }
        }
        if (expectedVersion != null) {
            require(pack.manifest.version == expectedVersion) {
                "Pack version '${pack.manifest.version}' does not match catalog version " +
                    "'$expectedVersion'"
            }
        }
        val next = listOf(pack) + _packs.value.filterNot { it.manifest.id == pack.manifest.id }
        persist(next)
        return pack
    }

    fun setEnabled(id: String, enabled: Boolean) {
        persist(_packs.value.map { if (it.manifest.id == id) it.copy(enabled = enabled) else it })
    }

    fun remove(id: String) {
        persist(_packs.value.filterNot { it.manifest.id == id })
    }

    private fun parse(bytes: ByteArray): InkPluginPack {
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
                    name == "manifest.json" -> manifest = json.decodeFromString(
                        InkPluginManifest.serializer(),
                        text,
                    )
                    name.startsWith("templates/") && name.endsWith(".json") -> {
                        val profile = json.decodeFromString(InkProfile.serializer(), text)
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
        require(profiles.isNotEmpty()) { "Plugin pack has no printer profiles" }
        require(profiles.map { it.id }.distinct().size == profiles.size) {
            "Profile ids must be unique"
        }
        return InkPluginPack(manifest = m, profiles = profiles)
    }

    private fun validateProfile(profile: InkProfile) {
        require(profile.schema == 1) { "Unsupported profile schema: ${profile.schema}" }
        require(profile.id.isNotBlank() && profile.name.isNotBlank()) {
            "Profile needs id and name"
        }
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

    private fun persist(packs: List<InkPluginPack>) {
        val raw = runCatching { json.encodeToString(serializer, packs) }.getOrNull() ?: return
        prefs.edit().putString(KEY_PACKS, raw).apply()
        _packs.value = packs
    }

    private fun load(): List<InkPluginPack> {
        val raw = prefs.getString(KEY_PACKS, null) ?: return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
    }

    private companion object {
        const val PREFS_NAME = "openthermalprint_inkplugins"
        const val KEY_PACKS = "packs_json"
        const val MAX_ARCHIVE_BYTES = 2 * 1024 * 1024
        const val MAX_UNCOMPRESSED_BYTES = 8 * 1024 * 1024
        const val MAX_ENTRIES = 64
        const val MAX_PROFILES = 32
        const val MAX_STEPS = 200
        val RASTER_STYLES = setOf("escpos_gsv0", "phomemo_raster", "row_stream", "graphics_column")
    }
}
