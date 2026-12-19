package app.openthermalprint.core.data

import android.content.Context
import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.LabelFolder
import app.openthermalprint.core.model.SavedLabel
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Persists saved label designs and folders as JSON lists in SharedPreferences. */
class LabelRepository(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val serializer = ListSerializer(SavedLabel.serializer())
    private val folderSerializer = ListSerializer(LabelFolder.serializer())

    private val _labels = MutableStateFlow(load())
    val labels: StateFlow<List<SavedLabel>> = _labels.asStateFlow()

    private val _folders = MutableStateFlow(loadFolders())
    val folders: StateFlow<List<LabelFolder>> = _folders.asStateFlow()

    /** Creates a new saved label, or updates the one with [id] if it is still present. */
    fun save(
        id: String?,
        name: String,
        design: LabelDesign,
        folderId: String? = null,
    ): SavedLabel {
        val current = _labels.value
        val existing = id?.let { currentId -> current.firstOrNull { it.id == currentId } }
        val saved = SavedLabel(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = name.trim().ifBlank { DEFAULT_NAME },
            design = design,
            updatedAt = System.currentTimeMillis(),
            folderId = folderId ?: existing?.folderId ?: "",
        )
        val next = if (existing != null) {
            current.map { if (it.id == saved.id) saved else it }
        } else {
            listOf(saved) + current
        }
        persist(next)
        return saved
    }

    fun remove(id: String) {
        persist(_labels.value.filterNot { it.id == id })
    }

    /** Creates a folder; returns null when the name is blank or already exists. */
    fun createFolder(name: String): LabelFolder? {
        val clean = name.trim()
        if (clean.isBlank()) return null
        if (_folders.value.any { it.name.equals(clean, ignoreCase = true) }) return null
        val folder = LabelFolder(
            id = UUID.randomUUID().toString(),
            name = clean,
            createdAt = System.currentTimeMillis(),
        )
        persistFolders(listOf(folder) + _folders.value)
        return folder
    }

    /** Deletes a folder and moves its labels back to the library root. */
    fun removeFolder(id: String) {
        persistFolders(_folders.value.filterNot { it.id == id })
        val labels = _labels.value
        if (labels.any { it.folderId == id }) {
            persist(labels.map { if (it.folderId == id) it.copy(folderId = "") else it })
        }
    }

    private fun persist(labels: List<SavedLabel>) {
        val raw = runCatching { json.encodeToString(serializer, labels) }.getOrNull() ?: return
        prefs.edit().putString(KEY_LABELS, raw).apply()
        _labels.value = labels
    }

    private fun persistFolders(folders: List<LabelFolder>) {
        val raw = runCatching { json.encodeToString(folderSerializer, folders) }.getOrNull() ?: return
        prefs.edit().putString(KEY_FOLDERS, raw).apply()
        _folders.value = folders
    }

    private fun load(): List<SavedLabel> {
        val raw = prefs.getString(KEY_LABELS, null) ?: return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
    }

    private fun loadFolders(): List<LabelFolder> {
        val raw = prefs.getString(KEY_FOLDERS, null) ?: return emptyList()
        return runCatching { json.decodeFromString(folderSerializer, raw) }
            .getOrDefault(emptyList())
    }

    private companion object {
        const val PREFS_NAME = "openthermalprint_labels"
        const val KEY_LABELS = "labels_json"
        const val KEY_FOLDERS = "folders_json"
        const val DEFAULT_NAME = "Label"
    }
}
