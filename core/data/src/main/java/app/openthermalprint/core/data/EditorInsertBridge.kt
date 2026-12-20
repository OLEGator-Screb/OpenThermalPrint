package app.openthermalprint.core.data

import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.TextElement
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A request from the label store to add template blocks to the label being edited. */
data class EditorInsertRequest(
    val id: Long,
    val sourceName: String,
    val elements: List<TextElement>,
    /** True when the whole label was requested, false for a single block. */
    val wholeLabel: Boolean,
)

/**
 * Small in-process queue between the label store and the print editor. It is a [StateFlow],
 * so a request survives until the editor ViewModel consumes it.
 */
class EditorInsertBridge {

    private var nextId = 0L
    private val _requests = MutableStateFlow<List<EditorInsertRequest>>(emptyList())
    val requests: StateFlow<List<EditorInsertRequest>> = _requests.asStateFlow()

    fun insertLabel(sourceName: String, design: LabelDesign) {
        if (design.elements.isEmpty()) return
        enqueue(EditorInsertRequest(++nextId, sourceName, design.elements, wholeLabel = true))
    }

    fun insertElement(sourceName: String, element: TextElement) {
        enqueue(EditorInsertRequest(++nextId, sourceName, listOf(element), wholeLabel = false))
    }

    fun consume(ids: Set<Long>) {
        if (ids.isEmpty()) return
        _requests.value = _requests.value.filterNot { it.id in ids }
    }

    private fun enqueue(request: EditorInsertRequest) {
        _requests.value = _requests.value + request
    }
}
