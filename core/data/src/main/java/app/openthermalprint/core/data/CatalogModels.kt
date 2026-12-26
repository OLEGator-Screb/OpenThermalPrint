package app.openthermalprint.core.data

import java.net.URI
import java.security.MessageDigest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json

/** Trust tier of a plugin catalog. Labels have a single flat catalog. */
enum class CatalogTier(val id: String) {
    OFFICIAL("official"),
    COMMUNITY("community"),
    ;

    companion object {
        fun fromId(id: String): CatalogTier? = values().firstOrNull { it.id == id }
    }
}

const val CATALOG_KIND_PROTOCOL_PACK = "protocol_pack"
const val CATALOG_KIND_APK_PLUGIN = "apk_plugin"

/** Static index published by the plugins repository (`index-official.json` / `index-community.json`). */
@Serializable
data class PluginCatalogIndex(
    val schema: Int = 1,
    val tier: String = "",
    val generatedAt: String = "",
    val items: List<PluginCatalogEntry> = emptyList(),
)

/** One downloadable plugin: a declarative ZIP protocol pack or an APK plugin. */
@Serializable
data class PluginCatalogEntry(
    val id: String,
    val kind: String,
    val name: String,
    val version: String,
    val author: String = "",
    val description: String = "",
    @SerialName("package") val packageName: String = "",
    val sdkVersion: Int = 1,
    val minAppVersion: String = "",
    val size: Long = 0L,
    val sha256: String,
    val url: String,
    val signerSha256: String = "",
    /** Optional relative path to a preview image shown in the catalog. */
    val preview: String = "",
    /** Repository base URL this entry was loaded from (not part of the JSON). */
    @Transient val sourceBaseUrl: String = "",
) {
    val isApk: Boolean get() = kind == CATALOG_KIND_APK_PLUGIN
    val isProtocolPack: Boolean get() = kind == CATALOG_KIND_PROTOCOL_PACK
}

/** One declared label size in the labels catalog filters. */
@Serializable
data class LabelCatalogSize(
    val widthDots: Int = 0,
    val heightDots: Int = 0,
    /** Optional display label such as `48 × 28 mm`. */
    val label: String = "",
)

/** Static index published by the labels repository (`index.json`). */
@Serializable
data class LabelCatalogIndex(
    val schema: Int = 1,
    val generatedAt: String = "",
    /** Filter values published by the repository so the app updates them on refresh. */
    val kinds: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val sizes: List<LabelCatalogSize> = emptyList(),
    val shapes: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val items: List<LabelCatalogEntry> = emptyList(),
)

/** Effective filter values: repository-declared values first, then values used by entries. */
data class LabelCatalogFacets(
    val kinds: List<String> = emptyList(),
    val categories: List<String> = emptyList(),
    val sizes: List<LabelCatalogSize> = emptyList(),
    val shapes: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
)

/** One downloadable `*.otptemplate.json` template. */
@Serializable
data class LabelCatalogEntry(
    val id: String,
    val name: String,
    val version: String,
    val author: String = "",
    val description: String = "",
    val minAppVersion: String = "",
    val size: Long = 0L,
    val sha256: String,
    val url: String,
    /** Optional relative path to a preview image shown in the catalog. */
    val preview: String = "",
    /** Top-level catalog group, for example Labels, Borders, Shapes or Icons. */
    val kind: String = "",
    /** Optional category used by the store filters. */
    val category: String = "",
    /** Optional search keywords. */
    val tags: List<String> = emptyList(),
    /** Optional label shape/form factor (for example Landscape or Square). */
    val shape: String = "",
    /** Label size in printer dots; 0 when the template does not pin a dimension. */
    val widthDots: Int = 0,
    val heightDots: Int = 0,
    /** Repository base URL this entry was loaded from (not part of the JSON). */
    @Transient val sourceBaseUrl: String = "",
)

/** Stable key used to track an installed catalog label per source repository. */
fun LabelCatalogEntry.installedKey(): String =
    if (sourceBaseUrl.isBlank()) id else "${sourceBaseUrl.trimEnd('/')}#$id"

/** Looks up an installed record for [entry], accepting legacy id-only records too. */
fun Map<String, InstalledCatalogLabel>.installedFor(entry: LabelCatalogEntry): InstalledCatalogLabel? =
    this[entry.installedKey()] ?: this[entry.id]

/** Preview cache key kept unique across catalog sources. */
fun LabelCatalogEntry.previewKey(): String =
    if (sourceBaseUrl.isBlank()) id else "${sourceBaseUrl.trimEnd('/')}#$id"

fun PluginCatalogEntry.previewKey(tier: CatalogTier): String =
    "${tier.id}:${if (sourceBaseUrl.isBlank()) id else "${sourceBaseUrl.trimEnd('/')}#$id"}"

/** Shape shown in filters: explicit `shape` metadata or derived from dot dimensions. */
fun LabelCatalogEntry.resolvedShape(): String {
    val declared = shape.trim()
    if (declared.isNotEmpty()) return declared
    if (widthDots <= 0 || heightDots <= 0) return ""
    return when {
        widthDots > heightDots -> "Landscape"
        widthDots < heightDots -> "Portrait"
        else -> "Square"
    }
}

/**
 * Merges filters declared in the labels index with values used by its entries.
 * Declared order is preserved; derived values are appended in sorted order.
 */
fun collectLabelFacets(index: LabelCatalogIndex): LabelCatalogFacets {
    fun mergeValues(declared: List<String>, derived: List<String>): List<String> {
        val seen = HashSet<String>()
        val result = ArrayList<String>()
        val ordered = declared + derived
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sortedBy { it.lowercase() }
        ordered.forEach { raw ->
            val value = raw.trim()
            if (value.isNotEmpty() && seen.add(value.lowercase())) result += value
        }
        return result
    }

    val kinds = mergeValues(index.kinds, index.items.map { it.kind })
    val categories = mergeValues(index.categories, index.items.map { it.category })
    val shapes = mergeValues(index.shapes, index.items.map { it.resolvedShape() })
    val tags = mergeValues(index.tags, index.items.flatMap { it.tags })
    val sizes = LinkedHashMap<String, LabelCatalogSize>()
    fun addSize(size: LabelCatalogSize) {
        val key = "${size.widthDots}:${size.heightDots}"
        sizes.putIfAbsent(key, size.copy(label = size.label.trim()))
    }
    index.sizes.forEach(::addSize)
    index.items
        .map { LabelCatalogSize(it.widthDots, it.heightDots) }
        .distinctBy { "${it.widthDots}:${it.heightDots}" }
        .sortedWith(
            compareBy(
                { it.widthDots <= 0 || it.heightDots <= 0 },
                { it.widthDots },
                { it.heightDots },
            ),
        )
        .forEach(::addSize)
    return LabelCatalogFacets(
        kinds = kinds,
        categories = categories,
        sizes = sizes.values.toList(),
        shapes = shapes,
        tags = tags,
    )
}

/**
 * Parsing, validation and version helpers shared by the catalog client and unit tests.
 *
 * Catalog files are untrusted input: every field is validated before an entry is shown or
 * downloaded. Artifact URLs must be relative so an index can never point the app at another
 * host or escape the configured repository base URL.
 */
object CatalogFormat {

    const val INDEX_SCHEMA = 1
    private val HEX64 = Regex("^[0-9a-f]{64}$")
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parsePluginIndex(text: String): PluginCatalogIndex =
        json.decodeFromString(PluginCatalogIndex.serializer(), text)

    fun parseLabelIndex(text: String): LabelCatalogIndex =
        json.decodeFromString(LabelCatalogIndex.serializer(), text)

    /** Validates a plugin index for [expectedTier] and returns it for chaining. */
    fun validatePluginIndex(
        index: PluginCatalogIndex,
        expectedTier: String? = null,
    ): PluginCatalogIndex {
        require(index.schema == INDEX_SCHEMA) { "Unsupported catalog schema: ${index.schema}" }
        if (expectedTier != null && index.tier.isNotBlank()) {
            require(index.tier == expectedTier) {
                "Catalog tier '${index.tier}' does not match '$expectedTier'"
            }
        }
        val ids = HashSet<String>()
        index.items.forEach { entry ->
            require(entry.id.isNotBlank()) { "Catalog entry has no id" }
            require(ids.add(entry.id)) { "Duplicate catalog id: ${entry.id}" }
            require(entry.name.isNotBlank()) { "Catalog entry ${entry.id} has no name" }
            require(entry.version.isNotBlank()) { "Catalog entry ${entry.id} has no version" }
            require(entry.isApk || entry.isProtocolPack) {
                "Unsupported catalog entry kind '${entry.kind}' for ${entry.id}"
            }
            require(HEX64.matches(entry.sha256)) {
                "Catalog entry ${entry.id} has an invalid sha256"
            }
            require(entry.size >= 0) { "Catalog entry ${entry.id} has a negative size" }
            require(isSafeRelativeUrl(entry.url)) {
                "Catalog entry ${entry.id} has an unsafe url"
            }
            if (entry.preview.isNotBlank()) {
                require(isSafeRelativeUrl(entry.preview)) {
                    "Catalog entry ${entry.id} has an unsafe preview url"
                }
            }
            if (entry.isApk) {
                require(entry.packageName.isNotBlank()) {
                    "APK catalog entry ${entry.id} has no package name"
                }
                require(HEX64.matches(entry.signerSha256)) {
                    "APK catalog entry ${entry.id} must pin a signing certificate sha256"
                }
            }
        }
        return index
    }

    /** Validates a label index and returns it for chaining. */
    fun validateLabelIndex(index: LabelCatalogIndex): LabelCatalogIndex {
        require(index.schema == INDEX_SCHEMA) { "Unsupported catalog schema: ${index.schema}" }
        validateFilterValues("kinds", index.kinds)
        validateFilterValues("categories", index.categories)
        validateFilterValues("shapes", index.shapes)
        validateFilterValues("tags", index.tags)
        require(index.sizes.size <= MAX_FILTER_VALUES) {
            "Label index has too many declared sizes"
        }
        val sizeKeys = HashSet<String>()
        index.sizes.forEach { size ->
            require(size.widthDots > 0 && size.heightDots > 0) {
                "Label index declares a size with non-positive dimensions"
            }
            require(sizeKeys.add("${size.widthDots}:${size.heightDots}")) {
                "Label index declares a duplicate size ${size.widthDots}×${size.heightDots}"
            }
            require(size.label.length <= MAX_FILTER_VALUE_LENGTH) {
                "Label index size label is too long"
            }
        }
        val ids = HashSet<String>()
        index.items.forEach { entry ->
            require(entry.id.isNotBlank()) { "Catalog entry has no id" }
            require(ids.add(entry.id)) { "Duplicate catalog id: ${entry.id}" }
            require(entry.name.isNotBlank()) { "Catalog entry ${entry.id} has no name" }
            require(entry.version.isNotBlank()) { "Catalog entry ${entry.id} has no version" }
            require(HEX64.matches(entry.sha256)) {
                "Catalog entry ${entry.id} has an invalid sha256"
            }
            require(entry.size >= 0) { "Catalog entry ${entry.id} has a negative size" }
            require(isSafeRelativeUrl(entry.url)) {
                "Catalog entry ${entry.id} has an unsafe url"
            }
            if (entry.preview.isNotBlank()) {
                require(isSafeRelativeUrl(entry.preview)) {
                    "Catalog entry ${entry.id} has an unsafe preview url"
                }
            }
            require(entry.kind.length <= MAX_FILTER_VALUE_LENGTH) {
                "Catalog entry ${entry.id} has a kind that is too long"
            }
            require(entry.shape.length <= MAX_FILTER_VALUE_LENGTH) {
                "Catalog entry ${entry.id} has a shape that is too long"
            }
            require(entry.widthDots >= 0) { "Catalog entry ${entry.id} has a negative width" }
            require(entry.heightDots >= 0) { "Catalog entry ${entry.id} has a negative height" }
        }
        return index
    }

    private const val MAX_FILTER_VALUES = 100
    private const val MAX_FILTER_VALUE_LENGTH = 80

    private fun validateFilterValues(name: String, values: List<String>) {
        require(values.size <= MAX_FILTER_VALUES) { "Label index has too many $name" }
        val seen = HashSet<String>()
        values.forEach { raw ->
            val value = raw.trim()
            require(value.isNotEmpty()) { "Label index $name contains a blank value" }
            require(value.length <= MAX_FILTER_VALUE_LENGTH) {
                "Label index $name value is too long"
            }
            require(seen.add(value.lowercase())) {
                "Label index $name contains duplicate value '$value'"
            }
        }
    }

    fun isValidBaseUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return runCatching {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase()
            (scheme == "http" || scheme == "https") &&
                !uri.isOpaque &&
                !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null &&
                // Query and fragment would break relative artifact resolution against this base.
                uri.rawQuery == null &&
                uri.rawFragment == null &&
                (uri.port == -1 || uri.port in 1..65535)
        }.getOrDefault(false)
    }

    fun normalizeBaseUrl(url: String): String = url.trim().let {
        if (it.endsWith("/")) it else "$it/"
    }

    const val MAX_CATALOG_SOURCES = 32

    /**
     * Validates and normalizes an ordered list of catalog repository base URLs.
     * Invalid URLs and too many sources fail; duplicates keep their first occurrence.
     */
    fun normalizeCatalogSources(urls: List<String>): List<String> {
        require(urls.size <= MAX_CATALOG_SOURCES) { "Too many catalog sources" }
        val seen = HashSet<String>()
        val result = ArrayList<String>(urls.size)
        urls.forEach { raw ->
            val trimmed = raw.trim()
            require(isValidBaseUrl(trimmed)) { "Invalid catalog repository URL" }
            val normalized = normalizeBaseUrl(trimmed)
            if (seen.add(normalized.trimEnd('/').lowercase())) result += normalized
        }
        return result
    }

    /** Relative artifact paths only: no scheme, no host, no leading slash, no `..` segments. */
    fun isSafeRelativeUrl(relative: String): Boolean {
        if (relative.isBlank()) return false
        if (relative.startsWith("/") || relative.contains('\\') || relative.contains("://")) {
            return false
        }
        if (relative.contains('?') || relative.contains('#') || relative.any { it.isISOControl() }) {
            return false
        }
        return relative.split('/').none { it.isEmpty() || it == "." || it == ".." }
    }

    fun resolveCatalogUrl(baseUrl: String, relative: String): String {
        require(isValidBaseUrl(baseUrl)) { "Invalid catalog base URL" }
        require(isSafeRelativeUrl(relative)) { "Unsafe catalog URL: $relative" }
        return normalizeBaseUrl(baseUrl) + relative
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }

    fun verifySha256(bytes: ByteArray, expected: String): Boolean =
        sha256Hex(bytes) == expected.trim().lowercase()

    /**
     * Compares dotted versions (`1.10.0` > `1.9.0`). A pre-release suffix (`-test`) sorts
     * before the matching release, as in semver. Build metadata (`+123`) is ignored.
     */
    fun compareVersions(left: String, right: String): Int {
        val (leftMain, leftPre) = splitVersion(left)
        val (rightMain, rightPre) = splitVersion(right)
        val mainSize = maxOf(leftMain.size, rightMain.size)
        for (i in 0 until mainSize) {
            val cmp = compareMainPart(leftMain.getOrNull(i), rightMain.getOrNull(i))
            if (cmp != 0) return cmp
        }
        if (leftPre.isEmpty() && rightPre.isEmpty()) return 0
        if (leftPre.isEmpty()) return 1
        if (rightPre.isEmpty()) return -1
        return comparePrerelease(leftPre, rightPre)
    }

    /** True when [appVersion] (ignoring `-debug` / `-profile` suffixes) satisfies [minAppVersion]. */
    fun isAppVersionSupported(appVersion: String, minAppVersion: String): Boolean {
        if (minAppVersion.isBlank()) return true
        val normalized = appVersion.trim()
            .removeSuffix("-debug")
            .removeSuffix("-profile")
        return compareVersions(normalized, minAppVersion) >= 0
    }

    private fun splitVersion(text: String): Pair<List<String>, List<String>> {
        val noBuild = text.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val dash = noBuild.indexOf('-')
        val main = if (dash >= 0) noBuild.substring(0, dash) else noBuild
        val pre = if (dash >= 0) noBuild.substring(dash + 1) else ""
        return main.split('.').filter { it.isNotEmpty() } to
            pre.split('.').filter { it.isNotEmpty() }
    }

    private fun compareMainPart(left: String?, right: String?): Int {
        val l = (left ?: "0").toLongOrNull()
        val r = (right ?: "0").toLongOrNull()
        return if (l != null && r != null) {
            l.compareTo(r)
        } else {
            (left ?: "0").compareTo(right ?: "0", ignoreCase = true)
        }
    }

    private fun comparePrerelease(left: List<String>, right: List<String>): Int {
        val size = minOf(left.size, right.size)
        for (i in 0 until size) {
            val l = left[i]
            val r = right[i]
            val ln = l.toLongOrNull()
            val rn = r.toLongOrNull()
            val cmp = when {
                ln != null && rn != null -> ln.compareTo(rn)
                ln != null -> -1
                rn != null -> 1
                else -> l.compareTo(r, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return left.size.compareTo(right.size)
    }
}
