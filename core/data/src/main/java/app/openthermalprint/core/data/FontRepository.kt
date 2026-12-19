package app.openthermalprint.core.data

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import app.openthermalprint.core.model.FontSource
import app.openthermalprint.core.model.InstalledFont
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Stores user font files (TTF/OTF/TTC) in app storage and can download fonts from Google Fonts.
 * Fonts are copied, so the picked document does not need to stay on the device.
 */
class FontRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val fontDir = File(appContext.filesDir, FONT_DIR)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(InstalledFont.serializer())

    private val _fonts = MutableStateFlow(load())
    val fonts: StateFlow<List<InstalledFont>> = _fonts.asStateFlow()

    /** Copies a font picked through the system file picker into app storage. */
    fun importFont(uri: Uri): Result<InstalledFont> = runCatching {
        val displayName = queryDisplayName(uri)?.let(::cleanName)?.ifBlank { null } ?: "Font"
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("Cannot open the selected file")
        input.use { stream ->
            installStream(stream, displayName, FontSource.FILE)
        }
    }

    /** Installs a font embedded in an imported template pack. */
    fun importEmbeddedFont(bytes: ByteArray, fileName: String): Result<InstalledFont> = runCatching {
        if (bytes.isEmpty()) throw IOException("Empty font file")
        val displayName = cleanName(fileName).ifBlank { "Font" }
        installStream(bytes.inputStream(), displayName, FontSource.FILE)
    }

    /**
     * Downloads a font family from Google Fonts. The public CSS endpoint is asked with a legacy
     * user agent so it returns a plain TTF link instead of a web-font subset.
     */
    suspend fun downloadGoogleFont(family: String): Result<InstalledFont> = withContext(Dispatchers.IO) {
        runCatching {
            _fonts.value.firstOrNull {
                it.source == FontSource.GOOGLE && it.name.substringBefore(" (").trim()
                    .equals(family, ignoreCase = true) && File(it.path).exists()
            }?.let { return@runCatching it }

            val cssUrl = "https://fonts.googleapis.com/css2?family=" +
                URLEncoder.encode(family, "UTF-8").replace("+", "%20")
            val css = fetchText(cssUrl)
            val fontUrl = TTF_URL.find(css)?.groupValues?.getOrNull(1)
                ?: throw IOException("Google Fonts returned no TTF link")
            val connection = (URL(fontUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", BROWSER_UA)
            }
            try {
                if (connection.responseCode !in 200..299) {
                    throw IOException("HTTP ${connection.responseCode}")
                }
                connection.inputStream.use { stream ->
                    installStream(stream, family, FontSource.GOOGLE)
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    fun removeFont(id: String) {
        val font = _fonts.value.firstOrNull { it.id == id } ?: return
        runCatching { File(font.path).delete() }
        persist(_fonts.value.filterNot { it.id == id })
    }

    private fun installStream(stream: java.io.InputStream, rawName: String, source: FontSource): InstalledFont {
        fontDir.mkdirs()
        val temp = File(fontDir, "font_${UUID.randomUUID()}.tmp")
        try {
            temp.outputStream().use { output -> stream.copyTo(output, 64 * 1024) }
            val extension = fontExtension(temp)
                ?: throw IOException("Not a TTF, OTF or TTC font")
            runCatching { Typeface.createFromFile(temp) }
                .getOrElse { throw IOException("The font file is damaged") }
            val finalFile = File(fontDir, "font_${UUID.randomUUID()}.$extension")
            if (!temp.renameTo(finalFile)) {
                temp.copyTo(finalFile, overwrite = true)
                temp.delete()
            }
            val font = InstalledFont(
                id = UUID.randomUUID().toString(),
                name = uniqueName(rawName),
                path = finalFile.absolutePath,
                source = source,
            )
            persist(_fonts.value + font)
            return font
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    private fun fontExtension(file: File): String? {
        val header = ByteArray(4)
        val read = file.inputStream().use { it.read(header) }
        if (read < 4) return null
        val tag = String(header, Charsets.ISO_8859_1)
        return when {
            header[0].toInt() == 0 && header[1].toInt() == 1 && header[2].toInt() == 0 &&
                header[3].toInt() == 0 -> "ttf"
            tag == "OTTO" -> "otf"
            tag == "ttcf" -> "ttc"
            tag == "true" || tag == "typ1" -> "ttf"
            else -> null
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
    }.getOrNull()

    private fun cleanName(raw: String): String =
        raw.substringBeforeLast('.').replace('_', ' ').trim().take(MAX_NAME_LENGTH)

    private fun uniqueName(base: String): String {
        val names = _fonts.value.map { it.name.lowercase() }.toSet()
        if (base.lowercase() !in names) return base
        var index = 2
        while (true) {
            val candidate = "$base ($index)"
            if (candidate.lowercase() !in names) return candidate
            index++
        }
    }

    private fun fetchText(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", BROWSER_UA)
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun persist(fonts: List<InstalledFont>) {
        val raw = runCatching { json.encodeToString(serializer, fonts) }.getOrNull() ?: return
        prefs.edit().putString(KEY_FONTS, raw).apply()
        _fonts.value = fonts
    }

    private fun load(): List<InstalledFont> {
        val raw = prefs.getString(KEY_FONTS, null) ?: return emptyList()
        val stored = runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
        val existing = stored.filter { File(it.path).exists() }
        if (existing.size != stored.size) {
            val cleaned = runCatching { json.encodeToString(serializer, existing) }.getOrNull()
            if (cleaned != null) prefs.edit().putString(KEY_FONTS, cleaned).apply()
        }
        return existing
    }

    companion object {
        private const val PREFS_NAME = "openthermalprint_fonts"
        private const val KEY_FONTS = "fonts_json"
        const val FONT_DIR = "fonts"
        private const val MAX_NAME_LENGTH = 48
        // A short legacy UA makes the Google Fonts CSS API return a full TTF link, not woff2.
        private const val BROWSER_UA = "Mozilla/4.0"
        private val TTF_URL = Regex("""url\(([^)]+\.(?:ttf|otf))\)""", RegexOption.IGNORE_CASE)
    }
}

/** Fonts offered for one-tap download from Google Fonts. */
data class GoogleFontSpec(
    val family: String,
)

object GoogleFontsCatalog {
    val ALL: List<GoogleFontSpec> = listOf(
        GoogleFontSpec("Roboto"),
        GoogleFontSpec("Roboto Slab"),
        GoogleFontSpec("Roboto Mono"),
        GoogleFontSpec("Open Sans"),
        GoogleFontSpec("Montserrat"),
        GoogleFontSpec("Oswald"),
        GoogleFontSpec("Merriweather"),
        GoogleFontSpec("Lora"),
        GoogleFontSpec("Playfair Display"),
        GoogleFontSpec("PT Sans"),
        GoogleFontSpec("PT Serif"),
        GoogleFontSpec("JetBrains Mono"),
        GoogleFontSpec("Caveat"),
        GoogleFontSpec("Pacifico"),
        GoogleFontSpec("Press Start 2P"),
        GoogleFontSpec("Bebas Neue"),
        GoogleFontSpec("Rubik"),
        GoogleFontSpec("Inter"),
        GoogleFontSpec("Comfortaa"),
        GoogleFontSpec("Bad Script"),
    )
}
