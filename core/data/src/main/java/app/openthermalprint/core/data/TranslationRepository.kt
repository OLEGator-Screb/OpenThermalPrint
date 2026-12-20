package app.openthermalprint.core.data

import android.content.Context
import android.net.Uri
import app.openthermalprint.core.model.TranslationInfo
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** On-disk translation pack. Keys are Android string resource names. */
@Serializable
data class TranslationPack(
    val schema: Int = 1,
    val name: String,
    val languageTag: String = "xx",
    val base: String = "en",
    val strings: Map<String, String> = emptyMap(),
)

/**
 * Installs, lists and loads translation packs.
 *
 * Pack format (JSON, any file name; `.inklang` and `.json` both work):
 * ```
 * { "schema": 1, "name": "Українська", "languageTag": "uk", "base": "en",
 *   "strings": { "tab_printers": "Принтери" } }
 * ```
 * Missing keys fall back to [base] — the compiled English resources.
 *
 * Three packs (Russian, Spanish, German) ship inside `assets/translations` and are copied to
 * app storage on first launch, so they can be selected, replaced or deleted like any other pack.
 */
class TranslationRepository(context: Context) {

    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "translations").apply { mkdirs() }
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = true
    }
    private val overrideCache = mutableMapOf<String, Map<String, String>>()

    private val _installed = MutableStateFlow(loadInstalled())
    val installed: StateFlow<List<TranslationInfo>> = _installed.asStateFlow()

    fun find(id: String): TranslationInfo? {
        val file = File(dir, id)
        return if (file.isFile) readInfo(file) else null
    }

    /**
     * Returns the override map for the given stored language value:
     * `system` and `en` have no overrides, `custom:<file>` loads the pack.
     */
    fun loadOverrides(language: String): Map<String, String> {
        if (!language.startsWith(LANGUAGE_CUSTOM_PREFIX)) return emptyMap()
        val id = language.removePrefix(LANGUAGE_CUSTOM_PREFIX)
        overrideCache[id]?.let { return it }
        val file = File(dir, id)
        if (!file.isFile) return emptyMap()
        val strings = runCatching {
            json.decodeFromString(TranslationPack.serializer(), file.readText()).strings
        }.getOrDefault(emptyMap())
        overrideCache[id] = strings
        return strings
    }

    fun import(uri: Uri): Result<TranslationInfo> = runCatching {
        val text = appContext.contentResolver.openInputStream(uri)
            ?.use { input -> input.bufferedReader().readText() }
            ?: throw IOException("Cannot open the selected file")
        if (text.length > MAX_PACK_BYTES) throw IOException("Translation pack is too large")
        val pack = try {
            json.decodeFromString(TranslationPack.serializer(), text)
        } catch (e: Exception) {
            throw IOException("Invalid translation file: ${e.message}", e)
        }
        validate(pack)
        val tag = pack.languageTag.filter { it.isLetterOrDigit() || it == '-' }.ifBlank { "xx" }
        val fileName = "$tag-${System.currentTimeMillis()}.json"
        File(dir, fileName).writeText(json.encodeToString(TranslationPack.serializer(), pack))
        overrideCache.remove(fileName)
        refresh()
        TranslationInfo(
            id = fileName,
            name = pack.name,
            languageTag = pack.languageTag,
            keyCount = pack.strings.size,
        )
    }

    fun delete(id: String): Boolean {
        if (id.contains('/') || id.contains("..")) return false
        overrideCache.remove(id)
        val file = File(dir, id)
        val removed = file.isFile && file.delete()
        if (removed) refresh()
        return removed
    }

    /** Writes an empty template with every known key so translators can fill in values. */
    fun exportTemplate(uri: Uri): Result<Unit> = runCatching {
        val template = loadAsset(PACK_TEMPLATE_ASSET)
            ?: throw IOException("Translation template is missing from the app")
        val text = json.encodeToString(TranslationPack.serializer(), template)
        appContext.contentResolver.openOutputStream(uri)?.use { output ->
            output.write(text.toByteArray())
        } ?: throw IOException("Cannot open the destination file")
    }

    /**
     * Copies the packs bundled in assets. Re-runs after an update that changes
     * [BUNDLED_REVISION], so new strings reach already-installed bundles; between revisions
     * the user's copy (including a deletion) is left alone.
     */
    fun installBundledPacks() {
        if (prefs.getString(KEY_BUNDLED_REVISION, null) == BUNDLED_REVISION) return
        var changed = false
        BUNDLED_PACKS.forEach { fileName ->
            val pack = loadAsset("translations/$fileName") ?: return@forEach
            val target = File(dir, "builtin-$fileName")
            runCatching {
                target.writeText(json.encodeToString(TranslationPack.serializer(), pack))
            }.onSuccess {
                overrideCache.remove(target.name)
                changed = true
            }
        }
        prefs.edit().putString(KEY_BUNDLED_REVISION, BUNDLED_REVISION).apply()
        if (changed) refresh()
    }

    private fun refresh() {
        _installed.value = loadInstalled()
    }

    private fun loadInstalled(): List<TranslationInfo> =
        dir.listFiles { file -> file.isFile && file.extension == "json" }
            ?.mapNotNull { file -> readInfo(file) }
            ?.sortedWith(compareByDescending<TranslationInfo> { it.builtin }.thenBy { it.name })
            .orEmpty()

    private fun loadAsset(path: String): TranslationPack? = runCatching {
        val text = appContext.assets.open(path).bufferedReader().use { it.readText() }
        json.decodeFromString(TranslationPack.serializer(), text)
    }.getOrNull()

    private fun readInfo(file: File): TranslationInfo? = runCatching {
        val pack = json.decodeFromString(TranslationPack.serializer(), file.readText())
        TranslationInfo(
            id = file.name,
            name = pack.name,
            languageTag = pack.languageTag,
            keyCount = pack.strings.size,
            builtin = file.name.startsWith(BUILTIN_PREFIX),
        )
    }.getOrNull()

    private fun validate(pack: TranslationPack) {
        if (pack.schema != 1) throw IOException("Unsupported translation schema ${pack.schema}")
        if (pack.name.isBlank()) throw IOException("Translation name is empty")
        if (pack.strings.isEmpty()) throw IOException("Translation contains no strings")
        if (pack.strings.size > MAX_STRINGS) throw IOException("Too many strings in translation")
        pack.strings.forEach { (key, value) ->
            if (!KEY_REGEX.matches(key)) throw IOException("Invalid key: $key")
            if (value.length > MAX_VALUE_LENGTH) throw IOException("Value for $key is too long")
        }
    }

    companion object {
        const val BUILTIN_PREFIX = "builtin-"
        private const val PREFS_NAME = "openthermalprint_translations"
        private const val KEY_BUNDLED_REVISION = "bundled_revision"
        private const val PACK_TEMPLATE_ASSET = "translations/en.json"
        private val BUNDLED_PACKS = listOf("ru.json", "es.json", "de.json")

        /** Bump when the bundled JSON packs or the extracted string set change. */
        private const val BUNDLED_REVISION = "26"
        private val KEY_REGEX = Regex("^[a-z][a-z0-9_]*$")
        private const val MAX_PACK_BYTES = 2 * 1024 * 1024
        private const val MAX_STRINGS = 1000
        private const val MAX_VALUE_LENGTH = 5000
    }
}
