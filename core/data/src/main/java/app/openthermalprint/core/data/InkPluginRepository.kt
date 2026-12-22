package app.openthermalprint.core.data

import android.content.Context
import android.net.Uri
import app.openthermalprint.core.model.InkPluginPack
import app.openthermalprint.core.model.InkProfile
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Stores declarative protocol packs (plain `*.zip` archives; legacy `.inkplugin` files are also ZIPs).
 *
 * Import validates the archive before saving it: size limits, required manifest, known raster
 * style and at most 32 profiles. A pack is data only; no code is executed.
 */
class InkPluginRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = InkPackArchive.JSON
    private val serializer = InkPackArchive.PACKS_SERIALIZER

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
                if (total > InkPackArchive.MAX_ARCHIVE_BYTES) {
                    error("Plugin pack is too large (max 2 MB)")
                }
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
        val parsed = InkPackArchive.parse(bytes)
        if (expectedManifestId != null) {
            require(parsed.manifest.id == expectedManifestId) {
                "Pack id '${parsed.manifest.id}' does not match catalog id '$expectedManifestId'"
            }
        }
        if (expectedVersion != null) {
            require(parsed.manifest.version == expectedVersion) {
                "Pack version '${parsed.manifest.version}' does not match catalog version " +
                    "'$expectedVersion'"
            }
        }
        val (next, installed) = InkPackArchive.mergeInstalled(_packs.value, parsed)
        persist(next)
        return installed
    }

    fun setEnabled(id: String, enabled: Boolean) {
        persist(_packs.value.map { if (it.manifest.id == id) it.copy(enabled = enabled) else it })
    }

    fun remove(id: String) {
        persist(_packs.value.filterNot { it.manifest.id == id })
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
    }
}
