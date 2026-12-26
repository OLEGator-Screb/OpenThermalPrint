package app.openthermalprint.core.data

import android.content.Context
import app.openthermalprint.core.logging.AppLog
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Ordered repository base URLs for the plugin and label catalogs. */
data class CatalogUrls(
    val pluginsBaseUrls: List<String> = emptyList(),
    val labelsBaseUrls: List<String> = emptyList(),
) {
    val pluginsBaseUrl: String get() = pluginsBaseUrls.firstOrNull().orEmpty()
    val labelsBaseUrl: String get() = labelsBaseUrls.firstOrNull().orEmpty()
}

/** A catalog response. [error] is set when the network failed and [data] came from cache. */
data class CatalogLoad<T>(
    val data: T,
    val fromCache: Boolean,
    val error: String? = null,
)

/** Version and local template id of a label installed from the label catalog. */
@Serializable
data class InstalledCatalogLabel(
    val version: String,
    val templateId: String,
)

/**
 * Downloads and caches the static catalog indexes and verifies downloaded artifacts.
 *
 * Every catalog can aggregate several repository base URLs. Each source is fetched and
 * validated separately; entries keep the base URL they came from so later artifact and
 * preview downloads always use the same repository. Duplicate entry ids are resolved in
 * favor of the first source in the configured list.
 *
 * Nothing is fetched in the background: every call is triggered by an explicit user action.
 * Indexes are cached per source in `filesDir/catalog/` so the catalog stays browsable offline.
 * Artifact bytes are only returned after their size and SHA-256 match the index.
 */
class CatalogRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val catalogDir = File(appContext.filesDir, CATALOG_DIR).apply { mkdirs() }
    private val labelSerializer = MapSerializer(String.serializer(), InstalledCatalogLabel.serializer())
    private val stringListSerializer = ListSerializer(String.serializer())
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _urls = MutableStateFlow(loadCatalogUrls())
    val urls: StateFlow<CatalogUrls> = _urls.asStateFlow()

    private val _installedLabels = MutableStateFlow(loadInstalledLabels())
    val installedLabels: StateFlow<Map<String, InstalledCatalogLabel>> =
        _installedLabels.asStateFlow()

    fun appVersionName(): String = runCatching {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: ""
    }.getOrDefault("")

    /** Stores both source lists. Returns failure when any URL is not http(s). */
    fun setSources(pluginBaseUrls: List<String>, labelBaseUrls: List<String>): Result<Unit> =
        runCatching {
            val normalized = CatalogUrls(
                pluginsBaseUrls = CatalogFormat.normalizeCatalogSources(pluginBaseUrls),
                labelsBaseUrls = CatalogFormat.normalizeCatalogSources(labelBaseUrls),
            )
            prefs.edit()
                .putString(KEY_PLUGINS_SOURCES, json.encodeToString(stringListSerializer, normalized.pluginsBaseUrls))
                .putString(KEY_LABELS_SOURCES, json.encodeToString(stringListSerializer, normalized.labelsBaseUrls))
                .remove(KEY_PLUGINS_URL)
                .remove(KEY_LABELS_URL)
                .apply()
            _urls.value = normalized
            AppLog.i(
                "Catalog",
                "Catalog sources updated: plugins=${normalized.pluginsBaseUrls} labels=${normalized.labelsBaseUrls}",
            )
        }

    /** Updates only the plugins source list, keeping the label sources unchanged. */
    fun setPluginsSources(pluginBaseUrls: List<String>): Result<Unit> =
        setSources(pluginBaseUrls, _urls.value.labelsBaseUrls)

    /** Updates only the labels source list, keeping the plugins sources unchanged. */
    fun setLabelsSources(labelBaseUrls: List<String>): Result<Unit> =
        setSources(_urls.value.pluginsBaseUrls, labelBaseUrls)

    suspend fun fetchPluginIndex(tier: CatalogTier): Result<CatalogLoad<PluginCatalogIndex>> =
        runCatching {
            withContext(Dispatchers.IO) {
                val sources = _urls.value.pluginsBaseUrls
                if (sources.isEmpty()) {
                    return@withContext CatalogLoad(PluginCatalogIndex(tier = tier.id), fromCache = false)
                }
                val items = ArrayList<PluginCatalogEntry>()
                val seenIds = HashSet<String>()
                val errors = ArrayList<String>()
                var anyFromCache = false
                var loadedAny = false
                var generatedAt = ""
                sources.forEach { baseUrl ->
                    runCatching { loadPluginIndexFromSource(baseUrl, tier) }.fold(
                        onSuccess = { load ->
                            loadedAny = true
                            if (load.fromCache) anyFromCache = true
                            load.error?.let { errors += "${sourceLabel(baseUrl)}: $it" }
                            if (generatedAt.isBlank()) generatedAt = load.data.generatedAt
                            load.data.items.forEach { entry ->
                                if (seenIds.add(entry.id)) {
                                    items += entry.copy(sourceBaseUrl = baseUrl)
                                } else {
                                    AppLog.w(
                                        "Catalog",
                                        "Ignoring duplicate plugin id '${entry.id}' from $baseUrl",
                                    )
                                }
                            }
                        },
                        onFailure = { error ->
                            if (error is CancellationException) throw error
                            errors += "${sourceLabel(baseUrl)}: " +
                                (error.message ?: error.javaClass.simpleName)
                        },
                    )
                }
                if (!loadedAny) {
                    error(errors.joinToString("; ").ifBlank { "No plugin catalog sources available" })
                }
                CatalogLoad(
                    data = PluginCatalogIndex(
                        schema = CatalogFormat.INDEX_SCHEMA,
                        tier = tier.id,
                        generatedAt = generatedAt,
                        items = items,
                    ),
                    fromCache = anyFromCache,
                    error = errors.takeIf { it.isNotEmpty() }?.joinToString("; "),
                )
            }
        }.rethrowCancellation()

    suspend fun fetchLabelIndex(): Result<CatalogLoad<LabelCatalogIndex>> = runCatching {
        withContext(Dispatchers.IO) {
            val sources = _urls.value.labelsBaseUrls
            if (sources.isEmpty()) {
                return@withContext CatalogLoad(LabelCatalogIndex(), fromCache = false)
            }
            val items = ArrayList<LabelCatalogEntry>()
            val seenIds = HashSet<String>()
            val kinds = LinkedHashSet<String>()
            val categories = LinkedHashSet<String>()
            val shapes = LinkedHashSet<String>()
            val tags = LinkedHashSet<String>()
            val sizes = LinkedHashMap<String, LabelCatalogSize>()
            val errors = ArrayList<String>()
            var anyFromCache = false
            var loadedAny = false
            var generatedAt = ""
            sources.forEach { baseUrl ->
                runCatching { loadLabelIndexFromSource(baseUrl) }.fold(
                    onSuccess = { load ->
                        loadedAny = true
                        if (load.fromCache) anyFromCache = true
                        load.error?.let { errors += "${sourceLabel(baseUrl)}: $it" }
                        if (generatedAt.isBlank()) generatedAt = load.data.generatedAt
                        kinds += load.data.kinds
                        categories += load.data.categories
                        shapes += load.data.shapes
                        tags += load.data.tags
                        load.data.sizes.forEach { size ->
                            sizes.putIfAbsent("${size.widthDots}:${size.heightDots}", size)
                        }
                        load.data.items.forEach { entry ->
                            if (seenIds.add(entry.id)) {
                                items += entry.copy(sourceBaseUrl = baseUrl)
                            } else {
                                AppLog.w(
                                    "Catalog",
                                    "Ignoring duplicate label id '${entry.id}' from $baseUrl",
                                )
                            }
                        }
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        errors += "${sourceLabel(baseUrl)}: " +
                            (error.message ?: error.javaClass.simpleName)
                    },
                )
            }
            if (!loadedAny) {
                error(errors.joinToString("; ").ifBlank { "No label catalog sources available" })
            }
            CatalogLoad(
                data = LabelCatalogIndex(
                    schema = CatalogFormat.INDEX_SCHEMA,
                    generatedAt = generatedAt,
                    kinds = kinds.toList(),
                    categories = categories.toList(),
                    sizes = sizes.values.toList(),
                    shapes = shapes.toList(),
                    tags = tags.toList(),
                    items = items,
                ),
                fromCache = anyFromCache,
                error = errors.takeIf { it.isNotEmpty() }?.joinToString("; "),
            )
        }
    }.rethrowCancellation()

    private fun loadPluginIndexFromSource(
        baseUrl: String,
        tier: CatalogTier,
    ): CatalogLoad<PluginCatalogIndex> {
        val url = CatalogFormat.resolveCatalogUrl(baseUrl, "index-${tier.id}.json")
        val cacheFile = File(catalogDir, "plugins-${tier.id}-${sourceCacheTag(baseUrl)}.json")
        return try {
            val text = httpGetText(url, MAX_INDEX_BYTES)
            val index = CatalogFormat.validatePluginIndex(
                CatalogFormat.parsePluginIndex(text),
                expectedTier = tier.id,
            )
            cacheFile.writeText(text)
            AppLog.i(
                "Catalog",
                "Plugin index loaded: tier=${tier.id} source=$baseUrl items=${index.items.size}",
            )
            CatalogLoad(index, fromCache = false)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            AppLog.w(
                "Catalog",
                "Plugin index download failed: tier=${tier.id} url=$url: ${error.message}",
            )
            val cached = readCachedPluginIndex(cacheFile, tier) ?: throw error
            CatalogLoad(cached, fromCache = true, error = error.message ?: "Network error")
        }
    }

    private fun loadLabelIndexFromSource(baseUrl: String): CatalogLoad<LabelCatalogIndex> {
        val url = CatalogFormat.resolveCatalogUrl(baseUrl, "index.json")
        val cacheFile = File(catalogDir, "labels-${sourceCacheTag(baseUrl)}.json")
        return try {
            val text = httpGetText(url, MAX_INDEX_BYTES)
            val index = CatalogFormat.validateLabelIndex(CatalogFormat.parseLabelIndex(text))
            cacheFile.writeText(text)
            AppLog.i("Catalog", "Label index loaded: source=$baseUrl items=${index.items.size}")
            CatalogLoad(index, fromCache = false)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            AppLog.w("Catalog", "Label index download failed: url=$url: ${error.message}")
            val cached = readCachedLabelIndex(cacheFile) ?: throw error
            CatalogLoad(cached, fromCache = true, error = error.message ?: "Network error")
        }
    }

    /** Downloads a plugin artifact and checks its size (when listed) and SHA-256. */
    suspend fun downloadPluginEntry(
        entry: PluginCatalogEntry,
        tier: CatalogTier,
    ): Result<ByteArray> = runCatching {
        withContext(Dispatchers.IO) {
            CatalogFormat.validatePluginIndex(
                PluginCatalogIndex(tier = tier.id, items = listOf(entry)),
                expectedTier = tier.id,
            )
            val baseUrl = entry.sourceBaseUrl.ifBlank { _urls.value.pluginsBaseUrl }
            require(baseUrl.isNotBlank()) { "No plugin catalog source configured" }
            val url = CatalogFormat.resolveCatalogUrl(baseUrl, entry.url)
            val limit = if (entry.isApk) MAX_APK_BYTES else MAX_PACK_BYTES
            AppLog.i(
                "Catalog",
                "Downloading ${entry.kind} ${entry.id} v${entry.version} from $url",
            )
            val bytes = httpGetBytes(url, limit)
            if (bytes.isEmpty()) error("Downloaded file is empty")
            if (entry.size > 0 && bytes.size.toLong() != entry.size) {
                error("Size mismatch: expected ${entry.size} bytes, got ${bytes.size}")
            }
            if (!CatalogFormat.verifySha256(bytes, entry.sha256)) {
                error("SHA-256 mismatch for ${entry.id} v${entry.version}")
            }
            AppLog.i("Catalog", "Downloaded ${entry.id}: ${bytes.size} bytes, sha256 ok")
            bytes
        }
    }.rethrowCancellation()

    /** Downloads a label template JSON and checks its size (when listed) and SHA-256. */
    suspend fun downloadLabelText(entry: LabelCatalogEntry): Result<String> = runCatching {
        withContext(Dispatchers.IO) {
            CatalogFormat.validateLabelIndex(LabelCatalogIndex(items = listOf(entry)))
            val baseUrl = entry.sourceBaseUrl.ifBlank { _urls.value.labelsBaseUrl }
            require(baseUrl.isNotBlank()) { "No label catalog source configured" }
            val url = CatalogFormat.resolveCatalogUrl(baseUrl, entry.url)
            AppLog.i("Catalog", "Downloading label ${entry.id} v${entry.version} from $url")
            val bytes = httpGetBytes(url, MAX_LABEL_BYTES)
            if (bytes.isEmpty()) error("Downloaded file is empty")
            if (entry.size > 0 && bytes.size.toLong() != entry.size) {
                error("Size mismatch: expected ${entry.size} bytes, got ${bytes.size}")
            }
            if (!CatalogFormat.verifySha256(bytes, entry.sha256)) {
                error("SHA-256 mismatch for ${entry.id} v${entry.version}")
            }
            AppLog.i("Catalog", "Downloaded label ${entry.id}: ${bytes.size} bytes, sha256 ok")
            bytes.decodeToString()
        }
    }.rethrowCancellation()

    /** Coroutine cancellation must propagate out of [runCatching] instead of becoming a failure. */
    private fun <T> Result<T>.rethrowCancellation(): Result<T> {
        val error = exceptionOrNull()
        if (error is CancellationException) throw error
        return this
    }

    fun recordLabelInstalled(entry: LabelCatalogEntry, version: String, templateId: String) {
        val next = _installedLabels.value.toMutableMap()
        next.remove(entry.id)
        next[entry.installedKey()] = InstalledCatalogLabel(version, templateId)
        _installedLabels.value = next
        persistInstalledLabels(next)
    }

    /** Clears the installed marker when the local template that came from the catalog is deleted. */
    fun forgetLabelByTemplateId(templateId: String) {
        val current = _installedLabels.value
        val next = current.filterNot { it.value.templateId == templateId }
        if (next.size == current.size) return
        _installedLabels.value = next
        persistInstalledLabels(next)
    }

    /** Clears the installed marker for a catalog entry key. */
    fun forgetLabel(entryKey: String) {
        val current = _installedLabels.value
        if (entryKey !in current) return
        val next = current - entryKey
        _installedLabels.value = next
        persistInstalledLabels(next)
    }

    /**
     * Downloads and caches an optional preview image referenced by an index entry. The path
     * is relative to [baseUrl] and is validated like artifact URLs.
     */
    suspend fun downloadPreview(baseUrl: String, previewPath: String): Result<ByteArray> =
        runCatching {
            withContext(Dispatchers.IO) {
                require(CatalogFormat.isValidBaseUrl(baseUrl)) { "Invalid catalog base URL" }
                require(CatalogFormat.isSafeRelativeUrl(previewPath)) {
                    "Unsafe preview path: $previewPath"
                }
                val url = CatalogFormat.resolveCatalogUrl(baseUrl, previewPath)
                val cacheDir = File(catalogDir, "previews").apply { mkdirs() }
                val cacheKey = CatalogFormat.sha256Hex("$baseUrl|$previewPath".toByteArray())
                val cacheFile = File(cacheDir, "$cacheKey.img")
                if (cacheFile.isFile && cacheFile.length() in 1L..MAX_PREVIEW_BYTES) {
                    return@withContext cacheFile.readBytes()
                }
                val bytes = httpGetBytes(url, MAX_PREVIEW_BYTES)
                if (bytes.isEmpty()) error("Preview image is empty")
                runCatching { cacheFile.writeBytes(bytes) }
                AppLog.i("Catalog", "Preview loaded: $previewPath (${bytes.size} B)")
                bytes
            }
        }.rethrowCancellation()

    private fun loadCatalogUrls(): CatalogUrls = CatalogUrls(
        pluginsBaseUrls = loadSources(
            key = KEY_PLUGINS_SOURCES,
            legacyKey = KEY_PLUGINS_URL,
            defaultUrl = CatalogLinks.DEFAULT_PLUGINS_REPOSITORY_URL,
        ),
        labelsBaseUrls = loadSources(
            key = KEY_LABELS_SOURCES,
            legacyKey = KEY_LABELS_URL,
            defaultUrl = CatalogLinks.DEFAULT_LABELS_REPOSITORY_URL,
        ),
    )

    private fun loadSources(key: String, legacyKey: String, defaultUrl: String): List<String> {
        prefs.getString(key, null)?.let { raw ->
            val decoded = runCatching {
                json.decodeFromString(stringListSerializer, raw)
            }.getOrNull()
            if (decoded != null) {
                val normalized = runCatching { CatalogFormat.normalizeCatalogSources(decoded) }.getOrNull()
                if (normalized != null) return normalized
                // Salvage valid entries if one saved source became invalid (for example after
                // stricter URL validation), instead of silently hiding all catalog sources.
                val salvaged = decoded.mapNotNull { candidate ->
                    candidate.trim()
                        .takeIf { CatalogFormat.isValidBaseUrl(it) }
                        ?.let { CatalogFormat.normalizeBaseUrl(it) }
                }.distinctBy { it.trimEnd('/').lowercase() }
                    .take(CatalogFormat.MAX_CATALOG_SOURCES)
                if (salvaged.isNotEmpty()) return salvaged
            }
        }
        val legacy = prefs.getString(legacyKey, null)
        if (legacy != null && CatalogFormat.isValidBaseUrl(legacy)) {
            return listOf(CatalogFormat.normalizeBaseUrl(legacy))
        }
        return listOf(defaultUrl)
    }

    private fun sourceLabel(baseUrl: String): String = baseUrl.trimEnd('/')

    private fun sourceCacheTag(baseUrl: String): String =
        CatalogFormat.sha256Hex(baseUrl.toByteArray()).take(16)

    private fun loadInstalledLabels(): Map<String, InstalledCatalogLabel> {
        val raw = prefs.getString(KEY_INSTALLED_LABELS, null) ?: return emptyMap()
        return runCatching {
            json.decodeFromString(labelSerializer, raw)
        }.getOrDefault(emptyMap())
    }

    private fun persistInstalledLabels(labels: Map<String, InstalledCatalogLabel>) {
        val raw = runCatching { json.encodeToString(labelSerializer, labels) }.getOrNull() ?: return
        prefs.edit().putString(KEY_INSTALLED_LABELS, raw).apply()
    }

    private fun readCachedPluginIndex(file: File, tier: CatalogTier): PluginCatalogIndex? {
        if (!file.isFile) return null
        return runCatching {
            CatalogFormat.validatePluginIndex(
                CatalogFormat.parsePluginIndex(file.readText()),
                expectedTier = tier.id,
            )
        }.onFailure { AppLog.w("Catalog", "Cached plugin index is unusable: ${it.message}") }
            .getOrNull()
    }

    private fun readCachedLabelIndex(file: File): LabelCatalogIndex? {
        if (!file.isFile) return null
        return runCatching {
            CatalogFormat.validateLabelIndex(CatalogFormat.parseLabelIndex(file.readText()))
        }.onFailure { AppLog.w("Catalog", "Cached label index is unusable: ${it.message}") }
            .getOrNull()
    }

    private fun httpGetText(url: String, maxBytes: Int): String =
        httpGetBytes(url, maxBytes).decodeToString()

    private fun httpGetBytes(url: String, maxBytes: Int): ByteArray {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("User-Agent", "OpenThermalPrint")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = connection.errorStream?.use { it.readBytes().decodeToString() }
                    ?.take(300)?.replace('\n', ' ')
                throw IOException("HTTP $code" + if (detail.isNullOrBlank()) "" else ": $detail")
            }
            if (connection.contentLengthLong > maxBytes) {
                throw IOException("File is too large (${connection.contentLengthLong} bytes)")
            }
            val out = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw IOException("Download exceeds $maxBytes bytes")
                    out.write(buffer, 0, n)
                }
            }
            return out.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val PREFS_NAME = "openthermalprint_catalog"
        const val KEY_PLUGINS_URL = "plugins_base_url"
        const val KEY_LABELS_URL = "labels_base_url"
        const val KEY_PLUGINS_SOURCES = "plugins_sources_json"
        const val KEY_LABELS_SOURCES = "labels_sources_json"
        const val KEY_INSTALLED_LABELS = "installed_labels_json"
        const val CATALOG_DIR = "catalog"

        const val MAX_INDEX_BYTES = 512 * 1024
        const val MAX_PACK_BYTES = 2 * 1024 * 1024
        const val MAX_LABEL_BYTES = 2 * 1024 * 1024
        const val MAX_APK_BYTES = 16 * 1024 * 1024
        const val MAX_PREVIEW_BYTES = 512 * 1024
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 20_000
    }
}
