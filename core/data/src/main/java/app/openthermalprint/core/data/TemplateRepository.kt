package app.openthermalprint.core.data

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import app.openthermalprint.core.model.CustomTemplate
import app.openthermalprint.core.model.ElementKind
import app.openthermalprint.core.model.InstalledFont
import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.TemplateAsset
import app.openthermalprint.core.model.TemplatePack
import java.io.File
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Stores user label templates and reads/writes the portable `*.otptemplate.json` format.
 *
 * Images and custom font files used by a label are embedded into the JSON as base64 assets.
 * On import they are extracted back into app storage, so templates travel between devices
 * without depending on the original file paths.
 */
class TemplateRepository(
    context: Context,
    private val fontRepository: FontRepository,
) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val imageDir = File(appContext.filesDir, IMAGE_DIR)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val listSerializer = ListSerializer(CustomTemplate.serializer())

    private val _templates = MutableStateFlow(load())
    val templates: StateFlow<List<CustomTemplate>> = _templates.asStateFlow()

    /** Saves the current design as a new user template. */
    fun save(name: String, design: LabelDesign, folderId: String = ""): CustomTemplate {
        val template = CustomTemplate(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { DEFAULT_NAME },
            design = design,
            updatedAt = System.currentTimeMillis(),
            folderId = folderId,
        )
        persist(listOf(template) + _templates.value)
        return template
    }

    /** Moves templates of a deleted folder back to the library root. */
    fun clearFolder(folderId: String) {
        val templates = _templates.value
        if (templates.none { it.folderId == folderId }) return
        persist(templates.map { if (it.folderId == folderId) it.copy(folderId = "") else it })
    }

    fun remove(id: String) {
        persist(_templates.value.filterNot { it.id == id })
    }

    /** Reads a `*.otptemplate.json` file and adds it to the user templates. */
    fun importTemplate(uri: Uri, folderId: String = ""): Result<CustomTemplate> = runCatching {
        val text = appContext.contentResolver.openInputStream(uri)
            ?.use { it.readBytes().decodeToString() }
            ?: error("Cannot open the selected file")
        importTemplateText(text, fallbackName = fileName(uri), folderId = folderId)
    }

    /**
     * Imports template JSON (used by the label catalog after SHA-256 verification) through the
     * same validation and asset extraction as a picked file.
     */
    fun importTemplateJson(text: String, folderId: String = ""): Result<CustomTemplate> = runCatching {
        importTemplateText(text, fallbackName = null, folderId = folderId)
    }

    /**
     * Parses template JSON into its design without saving a template. Embedded image/font
     * assets are extracted the same way as for [importTemplateJson], so the returned blocks
     * can be added directly to the editor.
     */
    fun parseTemplateDesign(text: String): Result<LabelDesign> = runCatching {
        val pack = json.decodeFromString(TemplatePack.serializer(), text)
        val design = resolvePack(pack)
        require(design.elements.isNotEmpty()) { "Template has no supported blocks" }
        design
    }

    private fun importTemplateText(
        text: String,
        fallbackName: String?,
        folderId: String,
    ): CustomTemplate {
        val pack = json.decodeFromString(TemplatePack.serializer(), text)
        val design = resolvePack(pack)
        val name = pack.name.trim().ifBlank { fallbackName ?: DEFAULT_NAME }
        return save(name, design, folderId)
    }

    private fun resolvePack(pack: TemplatePack): LabelDesign {
        val assets = pack.assets.associateBy { it.id }
        val resolvedImages = mutableMapOf<String, File?>()
        val resolvedFonts = mutableMapOf<String, InstalledFont?>()
        val createdFiles = mutableListOf<File>()
        val createdFontIds = mutableListOf<String>()
        try {
            val elements = pack.design.elements.mapNotNull { element ->
                if (element.kind == ElementKind.IMAGE) {
                    val assetId = element.imagePath
                        .takeIf { it.startsWith(IMAGE_REF_PREFIX) }
                        ?.removePrefix(IMAGE_REF_PREFIX)
                    val asset = assetId?.let(assets::get) ?: return@mapNotNull null
                    if (!resolvedImages.containsKey(assetId)) {
                        val file = decodeImageAsset(asset)
                        resolvedImages[assetId] = file
                        if (file != null) createdFiles += file
                    }
                    val file = resolvedImages[assetId] ?: return@mapNotNull null
                    element.copy(imagePath = file.absolutePath)
                } else {
                    val fontAssetId = element.fontPath
                        .takeIf { it.startsWith(FONT_REF_PREFIX) }
                        ?.removePrefix(FONT_REF_PREFIX)
                    if (fontAssetId == null) {
                        element.copy(fontPath = "")
                    } else if (!assets.containsKey(fontAssetId)) {
                        element.copy(fontPath = "")
                    } else {
                        if (!resolvedFonts.containsKey(fontAssetId)) {
                            val installed = decodeFontAsset(assets.getValue(fontAssetId))
                            resolvedFonts[fontAssetId] = installed
                            if (installed != null) createdFontIds += installed.id
                        }
                        val installed = resolvedFonts[fontAssetId]
                        element.copy(fontPath = installed?.path.orEmpty())
                    }
                }
            }
            val design = LabelDesign(elements)
            require(design.elements.isNotEmpty()) { "Template has no supported blocks" }
            return design
        } catch (error: Throwable) {
            createdFiles.forEach { file -> runCatching { file.delete() } }
            createdFontIds.forEach { id -> runCatching { fontRepository.removeFont(id) } }
            throw error
        }
    }

    /** Serializes a design as a shareable `*.otptemplate.json` file with embedded images/fonts. */
    fun exportJson(name: String, design: LabelDesign): String {
        val assets = mutableListOf<TemplateAsset>()
        val imageRefs = mutableMapOf<String, String?>()
        val fontRefs = mutableMapOf<String, String>()

        val elements = design.elements.mapNotNull { element ->
            when (element.kind) {
                ElementKind.IMAGE -> {
                    val path = element.imagePath
                    if (path.isBlank()) return@mapNotNull null
                    val encoded = if (imageRefs.containsKey(path)) {
                        imageRefs[path]
                    } else {
                        val asset = encodeAsset(File(path), isImage = true)
                        val ref = asset?.let {
                            assets += it
                            IMAGE_REF_PREFIX + it.id
                        }
                        imageRefs[path] = ref
                        ref
                    } ?: return@mapNotNull null
                    element.copy(imagePath = encoded)
                }
                else -> {
                    val path = element.fontPath
                    if (path.isBlank()) {
                        element
                    } else {
                        val encoded = if (fontRefs.containsKey(path)) {
                            fontRefs.getValue(path)
                        } else {
                            val asset = encodeAsset(File(path), isImage = false)
                            val ref = if (asset == null) {
                                ""
                            } else {
                                assets += asset
                                FONT_REF_PREFIX + asset.id
                            }
                            fontRefs[path] = ref
                            ref
                        }
                        element.copy(fontPath = encoded)
                    }
                }
            }
        }
        require(elements.isNotEmpty()) { "Template has no exportable blocks" }
        return json.encodeToString(
            TemplatePack.serializer(),
            TemplatePack(
                schema = TemplatePack.SCHEMA,
                name = name.trim().ifBlank { DEFAULT_NAME },
                design = LabelDesign(elements),
                assets = assets,
            ),
        )
    }

    private fun encodeAsset(file: File, isImage: Boolean): TemplateAsset? {
        if (!file.isFile || file.length() <= 0L || file.length() > MAX_ASSET_BYTES) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        if (bytes.isEmpty() || bytes.size > MAX_ASSET_BYTES) return null
        if (isImage && !isDecodableImage(bytes)) return null
        return TemplateAsset(
            id = UUID.randomUUID().toString(),
            fileName = file.name,
            mimeType = if (isImage) imageMimeType(bytes) else "application/octet-stream",
            base64 = Base64.getEncoder().encodeToString(bytes),
        )
    }

    private fun decodeImageAsset(asset: TemplateAsset): File? {
        val bytes = decodeAssetBytes(asset) ?: return null
        if (!isDecodableImage(bytes)) return null
        return runCatching {
            imageDir.mkdirs()
            val file = File(imageDir, "${UUID.randomUUID()}.${imageExtension(asset, bytes)}")
            file.writeBytes(bytes)
            file
        }.getOrNull()
    }

    private fun decodeFontAsset(asset: TemplateAsset): InstalledFont? {
        val bytes = decodeAssetBytes(asset) ?: return null
        return fontRepository.importEmbeddedFont(bytes, asset.fileName).getOrNull()
    }

    private fun decodeAssetBytes(asset: TemplateAsset): ByteArray? = runCatching {
        Base64.getMimeDecoder().decode(asset.base64)
    }.getOrNull()?.takeIf { it.isNotEmpty() && it.size <= MAX_ASSET_BYTES }

    private fun isDecodableImage(bytes: ByteArray): Boolean {
        if (bytes.size < 8 || bytes.size > MAX_ASSET_BYTES) return false
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return options.outWidth > 0 && options.outHeight > 0
    }

    private fun imageMimeType(bytes: ByteArray): String = when (imageExtension(bytes)) {
        "png" -> "image/png"
        "jpg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        else -> "application/octet-stream"
    }

    private fun imageExtension(asset: TemplateAsset, bytes: ByteArray): String {
        val fromMime = when (asset.mimeType.lowercase()) {
            "image/png" -> "png"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "image/bmp" -> "bmp"
            else -> null
        }
        return fromMime ?: imageExtension(bytes)
    }

    private fun imageExtension(bytes: ByteArray): String = when {
        bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "png"
        bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> "jpg"
        bytes.size >= 12 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP" -> "webp"
        bytes.size >= 6 && String(bytes, 0, 4, Charsets.US_ASCII) == "GIF8" -> "gif"
        bytes.size >= 2 && String(bytes, 0, 2, Charsets.US_ASCII) == "BM" -> "bmp"
        else -> "img"
    }

    private fun fileName(uri: Uri): String? = runCatching {
        appContext.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index < 0) return@use null
                cursor.getString(index)
                    ?.let { raw ->
                        if (raw.endsWith(".otptemplate.json", ignoreCase = true)) {
                            raw.dropLast(".otptemplate.json".length)
                        } else {
                            raw.substringBeforeLast('.')
                        }
                    }
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            }
    }.getOrNull()

    private fun persist(templates: List<CustomTemplate>) {
        val raw = runCatching { json.encodeToString(listSerializer, templates) }.getOrNull() ?: return
        prefs.edit().putString(KEY_TEMPLATES, raw).apply()
        _templates.value = templates
    }

    private fun load(): List<CustomTemplate> {
        val raw = prefs.getString(KEY_TEMPLATES, null) ?: return emptyList()
        return runCatching { json.decodeFromString(listSerializer, raw) }
            .getOrDefault(emptyList())
    }

    private companion object {
        const val PREFS_NAME = "openthermalprint_templates"
        const val KEY_TEMPLATES = "templates_json"
        const val DEFAULT_NAME = "Template"
        const val IMAGE_DIR = "label_images"
        const val IMAGE_REF_PREFIX = "asset:"
        const val FONT_REF_PREFIX = "font:"
        const val MAX_ASSET_BYTES = 32L * 1024 * 1024
    }
}
