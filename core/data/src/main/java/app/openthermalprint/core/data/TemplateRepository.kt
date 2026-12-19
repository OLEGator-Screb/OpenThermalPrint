package app.openthermalprint.core.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.openthermalprint.core.model.CustomTemplate
import app.openthermalprint.core.model.ElementKind
import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.TemplatePack
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Stores user label templates and reads/writes the portable `*.otptemplate.json` format.
 *
 * A template is data only: text, QR codes and layout. Photos cannot travel inside a JSON file, so
 * image blocks and absolute font paths are dropped when a template is exported or imported.
 */
class TemplateRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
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
        val pack = json.decodeFromString(TemplatePack.serializer(), text)
        val design = sanitize(pack.design)
        require(design.elements.isNotEmpty()) { "Template has no supported blocks" }
        val name = pack.name.trim().ifBlank { fileName(uri) ?: DEFAULT_NAME }
        save(name, design, folderId)
    }

    /** Serializes a design as a shareable `*.otptemplate.json` file. */
    fun exportJson(name: String, design: LabelDesign): String =
        json.encodeToString(
            TemplatePack.serializer(),
            TemplatePack(name = name.trim().ifBlank { DEFAULT_NAME }, design = sanitize(design)),
        )

    /** Drops blocks that cannot be moved between devices: photos and absolute font paths. */
    private fun sanitize(design: LabelDesign): LabelDesign = design.copy(
        elements = design.elements
            .filterNot { it.kind == ElementKind.IMAGE }
            .map { element ->
                if (element.fontPath.isBlank()) element else element.copy(fontPath = "")
            },
    )

    private fun fileName(uri: Uri): String? = runCatching {
        appContext.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index < 0) return@use null
                cursor.getString(index)
                    ?.substringBeforeLast('.')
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
    }
}
