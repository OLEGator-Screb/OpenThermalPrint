package app.openthermalprint.feature.plugins

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.openthermalprint.core.data.CatalogFormat
import app.openthermalprint.core.data.CatalogRepository
import app.openthermalprint.core.data.EditorInsertBridge
import app.openthermalprint.core.data.LabelCatalogEntry
import app.openthermalprint.core.data.LabelCatalogFacets
import app.openthermalprint.core.data.TemplateRepository
import app.openthermalprint.core.data.collectLabelFacets
import app.openthermalprint.core.data.installedFor
import app.openthermalprint.core.data.installedKey
import app.openthermalprint.core.data.previewKey
import app.openthermalprint.core.i18n.UiText
import app.openthermalprint.core.logging.AppLog
import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.TextElement
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** State of the label template catalog. */
data class LabelCatalogUiState(
    val items: List<LabelCatalogEntry> = emptyList(),
    val facets: LabelCatalogFacets = LabelCatalogFacets(),
    val loading: Boolean = false,
    val fromCache: Boolean = false,
    val error: String? = null,
    /** Entry currently being downloaded/installed into the template library. */
    val busyId: String? = null,
    /** Entry currently being downloaded to append its blocks to the editor. */
    val addingId: String? = null,
)

/** Blocks of one catalog label shown in the "Add a part" dialog. */
data class LabelPartPickerState(
    val entry: LabelCatalogEntry,
    val loading: Boolean = false,
    val error: String? = null,
    val elements: List<TextElement> = emptyList(),
)

/**
 * Label catalog: downloads the verified label index, scales previews to the label size and
 * installs templates or appends a whole label / single block to the label being edited.
 */
@HiltViewModel
class LabelsViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val templateRepository: TemplateRepository,
    private val editorInsertBridge: EditorInsertBridge,
) : ViewModel() {

    val urls = catalogRepository.urls
    val installedLabels = catalogRepository.installedLabels

    private val _labelCatalog = MutableStateFlow(LabelCatalogUiState())
    val labelCatalog: StateFlow<LabelCatalogUiState> = _labelCatalog.asStateFlow()

    /** Preview bitmaps keyed by catalog entry id. */
    private val _previews = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val previews: StateFlow<Map<String, Bitmap>> = _previews.asStateFlow()

    private val _partPicker = MutableStateFlow<LabelPartPickerState?>(null)
    val partPicker: StateFlow<LabelPartPickerState?> = _partPicker.asStateFlow()

    private val _message = MutableStateFlow<UiText?>(null)
    val message: StateFlow<UiText?> = _message.asStateFlow()

    /** Designs downloaded during this session, keyed by entry id. */
    private val loadedDesigns = mutableMapOf<String, LabelDesign>()

    private var labelsRequested = false

    /** Loads the label catalog once when the Labels tab is first opened. */
    fun ensureLabelsLoaded() {
        if (labelsRequested) return
        labelsRequested = true
        refreshLabels()
    }

    fun refreshLabels() {
        if (_labelCatalog.value.loading) return
        viewModelScope.launch {
            _labelCatalog.update { it.copy(loading = true, error = null) }
            catalogRepository.fetchLabelIndex().fold(
                onSuccess = { load ->
                    loadedDesigns.clear()
                    _labelCatalog.update {
                        it.copy(
                            loading = false,
                            items = load.data.items,
                            facets = collectLabelFacets(load.data),
                            fromCache = load.fromCache,
                            error = load.error,
                        )
                    }
                    _previews.value = emptyMap()
                    loadLabelPreviews(load.data.items)
                },
                onFailure = { error ->
                    AppLog.w("Labels", "Label catalog refresh failed: ${error.message}")
                    _labelCatalog.update {
                        it.copy(
                            loading = false,
                            error = error.message ?: error.javaClass.simpleName,
                        )
                    }
                },
            )
        }
    }

    private fun loadLabelPreviews(items: List<LabelCatalogEntry>) {
        items.filter { it.preview.isNotBlank() }.forEach { entry ->
            val baseUrl = entry.sourceBaseUrl
            if (baseUrl.isBlank()) return@forEach
            val key = entry.previewKey()
            if (_previews.value.containsKey(key)) return@forEach
            viewModelScope.launch {
                catalogRepository.downloadPreview(baseUrl, entry.preview).onSuccess { bytes ->
                    val bitmap = withContext(Dispatchers.Default) {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }
                    if (bitmap != null) _previews.update { it + (key to bitmap) }
                }
            }
        }
    }

    /** Downloads a catalog label template and adds it to the user template library. */
    fun installLabel(entry: LabelCatalogEntry) {
        val state = _labelCatalog.value
        if (state.busyId != null || state.addingId != null) return
        viewModelScope.launch {
            _labelCatalog.update { it.copy(busyId = entry.id) }
            val result = runCatching {
                if (!CatalogFormat.isAppVersionSupported(
                        catalogRepository.appVersionName(),
                        entry.minAppVersion,
                    )
                ) {
                    error("Requires app ${entry.minAppVersion}")
                }
                withContext(Dispatchers.IO) {
                    val text = catalogRepository.downloadLabelText(entry).getOrThrow()
                    val imported = templateRepository.importTemplateJson(text).getOrThrow()
                    val previous = catalogRepository.installedLabels.value.installedFor(entry)
                    if (previous != null && previous.templateId != imported.id) {
                        templateRepository.remove(previous.templateId)
                    }
                    catalogRepository.recordLabelInstalled(entry, entry.version, imported.id)
                    imported
                }
            }
            result.fold(
                onSuccess = { template ->
                    loadedDesigns[entry.id] = template.design
                    _labelCatalog.update { it.copy(busyId = null) }
                    _message.value = UiText.res(R.string.store_labels_installed_ok, template.name)
                },
                onFailure = { error ->
                    AppLog.e("Labels", "Label catalog install failed: ${entry.id}", error)
                    _labelCatalog.update { it.copy(busyId = null) }
                    _message.value = UiText.res(
                        R.string.store_labels_install_failed,
                        error.message.orEmpty(),
                    )
                },
            )
        }
    }

    /** Appends all blocks of a catalog label to the label currently open in the editor. */
    fun addLabelToEditor(entry: LabelCatalogEntry) {
        val state = _labelCatalog.value
        if (state.busyId != null || state.addingId != null) return
        viewModelScope.launch {
            _labelCatalog.update { it.copy(addingId = entry.id) }
            resolveDesign(entry).fold(
                onSuccess = { design ->
                    editorInsertBridge.insertLabel(entry.name, design)
                    _labelCatalog.update { it.copy(addingId = null) }
                    _message.value = UiText.res(R.string.store_labels_added_label, entry.name)
                },
                onFailure = { error ->
                    AppLog.e("Labels", "Could not load label ${entry.id} for editor", error)
                    _labelCatalog.update { it.copy(addingId = null) }
                    _message.value = UiText.res(
                        R.string.store_labels_add_failed,
                        error.message.orEmpty(),
                    )
                },
            )
        }
    }

    /** Opens the dialog listing individual blocks of a catalog label. */
    fun openPartPicker(entry: LabelCatalogEntry) {
        val cached = loadedDesigns[entry.id]
        if (cached != null) {
            _partPicker.value = LabelPartPickerState(entry, elements = cached.elements)
            return
        }
        _partPicker.value = LabelPartPickerState(entry, loading = true)
        viewModelScope.launch {
            resolveDesign(entry).fold(
                onSuccess = { design ->
                    _partPicker.update { current ->
                        if (current?.entry?.id != entry.id) {
                            current
                        } else {
                            current.copy(loading = false, error = null, elements = design.elements)
                        }
                    }
                },
                onFailure = { error ->
                    AppLog.e("Labels", "Could not load label ${entry.id} parts", error)
                    _partPicker.update { current ->
                        if (current?.entry?.id != entry.id) {
                            current
                        } else {
                            current.copy(
                                loading = false,
                                error = error.message ?: error.javaClass.simpleName,
                            )
                        }
                    }
                },
            )
        }
    }

    /** Appends one block from the open part picker to the editor design. */
    fun addPartToEditor(element: TextElement) {
        val picker = _partPicker.value ?: return
        editorInsertBridge.insertElement(picker.entry.name, element)
        _message.value = UiText.res(R.string.store_labels_added_part)
    }

    fun dismissPartPicker() {
        _partPicker.value = null
    }

    private suspend fun resolveDesign(entry: LabelCatalogEntry): Result<LabelDesign> {
        loadedDesigns[entry.id]?.let { return Result.success(it) }
        val installedId = catalogRepository.installedLabels.value.installedFor(entry)?.templateId
        val local = installedId?.let { id ->
            templateRepository.templates.value.firstOrNull { it.id == id }?.design
        }
        if (local != null) {
            loadedDesigns[entry.id] = local
            return Result.success(local)
        }
        return withContext(Dispatchers.IO) {
            catalogRepository.downloadLabelText(entry).mapCatching { text ->
                templateRepository.parseTemplateDesign(text).getOrThrow()
            }
        }.onSuccess { loadedDesigns[entry.id] = it }
    }

    /** Stores the labels repository source list and lets the screen reload the catalog. */
    fun saveLabelsSources(labelsUrls: List<String>): Boolean =
        catalogRepository.setLabelsSources(labelsUrls).fold(
            onSuccess = {
                _previews.value = emptyMap()
                loadedDesigns.clear()
                true
            },
            onFailure = {
                _message.value = UiText.res(R.string.store_labels_url_invalid)
                false
            },
        )

    fun appVersionName(): String = catalogRepository.appVersionName()

    fun clearMessage() {
        _message.value = null
    }
}
