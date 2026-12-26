package app.openthermalprint.feature.print

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.openthermalprint.core.data.CatalogFormat
import app.openthermalprint.core.data.CatalogRepository
import app.openthermalprint.core.data.EditorInsertBridge
import app.openthermalprint.core.data.EditorInsertRequest
import app.openthermalprint.core.data.FontRepository
import app.openthermalprint.core.data.GoogleFontSpec
import app.openthermalprint.core.data.LabelRepository
import app.openthermalprint.core.data.PluginRepository
import app.openthermalprint.core.data.PrintJobRepository
import app.openthermalprint.core.data.PrinterRepository
import app.openthermalprint.core.data.TemplateRepository
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.Haptics
import app.openthermalprint.core.logging.AppLog
import app.openthermalprint.core.i18n.UiText
import app.openthermalprint.core.model.Align
import app.openthermalprint.core.model.BarcodeType
import app.openthermalprint.core.model.CustomTemplate
import app.openthermalprint.core.model.ElementKind
import app.openthermalprint.core.model.InstalledFont
import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.LabelFolder
import app.openthermalprint.core.model.LabelFont
import app.openthermalprint.core.model.LabelSize
import app.openthermalprint.core.model.PrintJob
import app.openthermalprint.core.model.PrintJobContent
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.SavedLabel
import app.openthermalprint.core.model.TextElement
import app.openthermalprint.core.model.normalizeRotation
import app.openthermalprint.core.printing.LabelRenderer
import app.openthermalprint.core.printing.PrintContent
import app.openthermalprint.core.printing.PrintDispatcher
import app.openthermalprint.core.printing.SvgRasterizer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a text block jumps to when the user taps a positioning button. */
enum class MoveTarget {
    LEFT, RIGHT, UP, DOWN, CENTER,
    TOP_CENTER, BOTTOM_CENTER, LEFT_CENTER, RIGHT_CENTER,
}

data class PrintUiState(
    val selectedPrinterId: String? = null,
    val design: LabelDesign = LabelDesign(),
    val selectedElementId: String? = null,
    /** Id of the saved label this design is bound to, if any. */
    val currentLabelId: String? = null,
    val currentLabelName: String? = null,
    /** Folder of the saved label being edited, or empty for the root. */
    val currentLabelFolderId: String = "",
    /** Last job submitted from this screen, for inline status. */
    val activeJob: PrintJob? = null,
    /** Google Fonts family currently being downloaded, if any. */
    val fontBusy: String? = null,
)

@HiltViewModel
class PrintViewModel @Inject constructor(
    private val printerRepository: PrinterRepository,
    private val labelRepository: LabelRepository,
    private val fontRepository: FontRepository,
    private val templateRepository: TemplateRepository,
    private val pluginRepository: PluginRepository,
    private val catalogRepository: CatalogRepository,
    private val editorInsertBridge: EditorInsertBridge,
    private val dispatcher: PrintDispatcher,
    private val jobs: PrintJobRepository,
    private val haptics: Haptics,
    private val renderer: LabelRenderer,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    val printers: StateFlow<List<PrinterConfig>> = printerRepository.printers
    val savedLabels: StateFlow<List<SavedLabel>> = labelRepository.labels
    val folders: StateFlow<List<LabelFolder>> = labelRepository.folders
    val fonts: StateFlow<List<InstalledFont>> = fontRepository.fonts
    val customTemplates: StateFlow<List<CustomTemplate>> = templateRepository.templates
    /** Ids of enabled built-in plugins. */
    val enabledPlugins: StateFlow<Set<String>> = pluginRepository.enabled
    /** Values of settings contributed by plugins (shown in the print settings sheet). */
    val pluginSettings: StateFlow<Map<String, String>> = pluginRepository.settings

    private val _ui = MutableStateFlow(PrintUiState())
    val ui: StateFlow<PrintUiState> = _ui.asStateFlow()

    private val _messages = Channel<UiText>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            jobs.jobs.collect { list ->
                val activeId = _ui.value.activeJob?.id ?: return@collect
                _ui.update { it.copy(activeJob = list.firstOrNull { job -> job.id == activeId }) }
            }
        }
        viewModelScope.launch {
            editorInsertBridge.requests.collect { requests ->
                if (requests.isNotEmpty()) applyEditorInserts(requests)
            }
        }
    }

    /** Appends blocks from the label store to the label currently open in the editor. */
    private fun applyEditorInserts(requests: List<EditorInsertRequest>) {
        val width = activeLabelWidthDots()
        val labelHeight = activePrinter()?.labelHeightDots
        val usedIds = _ui.value.design.elements.mapTo(HashSet()) { it.id }
        val added = mutableListOf<TextElement>()
        requests.forEach { request ->
            request.elements.forEach { source ->
                var id = UUID.randomUUID().toString()
                while (!usedIds.add(id)) id = UUID.randomUUID().toString()
                val copy = clampElement(source.copy(id = id), width, labelHeight)
                added += copy
            }
        }
        if (added.isNotEmpty()) {
            _ui.update { state ->
                state.copy(
                    design = state.design.copy(elements = state.design.elements + added),
                    selectedElementId = added.last().id,
                )
            }
            haptics.perform(HapticEvent.Confirm)
        }
        editorInsertBridge.consume(requests.mapTo(HashSet()) { it.id })
    }

    fun selectPrinter(id: String) {
        _ui.update { it.copy(selectedPrinterId = id) }
    }

    fun setLabelSize(size: LabelSize) {
        val printer = activePrinter() ?: return
        printerRepository.update(printer.copy(labelSize = size))
    }

    // ---- Label editor ----

    fun selectElement(id: String?) {
        _ui.update { it.copy(selectedElementId = id) }
    }

    fun addTextElement() {
        val width = activeLabelWidthDots()
        val element = newElement(
            kind = ElementKind.TEXT,
            fontSizeDots = (width / 14f).roundToInt().coerceIn(16, 64),
        )
        appendElement(element)
    }

    /** Adds an empty QR block; the user types the payload into its text field. */
    fun addQrElement() {
        val width = activeLabelWidthDots()
        val element = newElement(
            kind = ElementKind.QR,
            fontSizeDots = (width / 9f).roundToInt().coerceIn(24, 64),
        )
        appendElement(element)
    }

    /** Adds an empty linear barcode block of the given type (CODE128 by default). */
    fun addBarcodeElement(type: BarcodeType = BarcodeType.CODE128) {
        val width = activeLabelWidthDots()
        val element = newElement(
            kind = ElementKind.BARCODE,
            fontSizeDots = (width / 9f).roundToInt().coerceIn(24, 64),
        ).copy(barcodeType = type)
        appendElement(element)
    }

    /**
     * Copies the picked photo, image or SVG into app storage and adds it as an image block.
     * SVG files are rasterized to a white-background PNG first.
     */
    fun addImageElement(uri: Uri) {
        val width = activeLabelWidthDots()
        val labelHeight = activePrinter()?.labelHeightDots
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(context.filesDir, IMAGE_DIR).apply { mkdirs() }
                    val temp = File(context.cacheDir, "import_${UUID.randomUUID()}.tmp")
                    try {
                        val stream = context.contentResolver.openInputStream(uri)
                            ?: error("Cannot open the selected file")
                        stream.use { input ->
                            temp.outputStream().use { output -> input.copyTo(output) }
                        }
                        val displayName = queryDisplayName(uri)
                        val mimeType = context.contentResolver.getType(uri)
                        val svg = SvgRasterizer.isSvg(temp, displayName, mimeType)
                        val file = if (svg) {
                            File(dir, "${UUID.randomUUID()}.png")
                        } else {
                            File(dir, UUID.randomUUID().toString())
                        }
                        val size: Pair<Int, Int>? = if (svg) {
                            SvgRasterizer.rasterize(temp, file)
                        } else {
                            temp.copyTo(file, overwrite = true)
                            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeFile(file.absolutePath, options)
                            if (options.outWidth > 0 && options.outHeight > 0) {
                                options.outWidth to options.outHeight
                            } else {
                                null
                            }
                        }
                        if (size == null) {
                            file.delete()
                            error("Unsupported image")
                        }
                        file to size
                    } finally {
                        temp.delete()
                    }
                }
            }
            loaded.onSuccess { (file, size) ->
                val maxWidth = (width * 0.6f).roundToInt()
                    .coerceIn(TextElement.MIN_BOX_DOTS, width)
                val maxHeight = labelHeight ?: maxRollCanvasDots(width)
                var boxWidth = maxWidth
                var boxHeight = (boxWidth.toLong() * size.second /
                    size.first.coerceAtLeast(1)).toInt().coerceAtLeast(TextElement.MIN_BOX_DOTS)
                if (boxHeight > maxHeight) {
                    boxHeight = maxHeight
                    boxWidth = (boxHeight.toLong() * size.first /
                        size.second.coerceAtLeast(1)).toInt()
                        .coerceIn(TextElement.MIN_BOX_DOTS, width)
                }
                val element = TextElement(
                    id = UUID.randomUUID().toString(),
                    kind = ElementKind.IMAGE,
                    imagePath = file.absolutePath,
                    xDots = 0,
                    yDots = 0,
                    widthDots = boxWidth,
                    heightDots = boxHeight,
                )
                appendElement(element)
            }.onFailure {
                _messages.trySend(UiText.res(R.string.print_image_failed))
            }
        }
    }

    private fun newElement(kind: ElementKind, fontSizeDots: Int): TextElement =
        TextElement(
            id = UUID.randomUUID().toString(),
            kind = kind,
            text = "",
            xDots = 0,
            yDots = 0,
            fontSizeDots = fontSizeDots,
        )

    private fun appendElement(element: TextElement) {
        val width = activeLabelWidthDots()
        val labelHeight = activePrinter()?.labelHeightDots
        val state = _ui.value
        val layout = renderer.layoutDesign(
            state.design.copy(elements = state.design.elements + element),
            width,
            labelHeight,
        )
        val bounds = layout.elements.firstOrNull { it.id == element.id }
        // New blocks appear horizontally centered; on fixed labels they are also centered
        // vertically, while roll labels keep them at the top because the roll height grows.
        val placed = if (bounds != null) {
            element.copy(
                xDots = ((layout.widthDots - bounds.width) / 2).coerceAtLeast(0),
                yDots = if (labelHeight != null) {
                    ((layout.heightDots - bounds.height) / 2).coerceAtLeast(0)
                } else {
                    0
                },
            )
        } else {
            element
        }
        _ui.update {
            it.copy(
                design = it.design.copy(elements = it.design.elements + placed),
                selectedElementId = placed.id,
            )
        }
        haptics.perform(HapticEvent.Pick)
    }

    fun updateElementText(id: String, text: String) {
        updateElement(id) { it.copy(text = text) }
    }

    fun moveElement(id: String, deltaXDots: Int, deltaYDots: Int) {
        val width = activeLabelWidthDots()
        val labelHeight = activePrinter()?.labelHeightDots
        updateElement(id) { element ->
            clampElement(
                element.copy(
                    xDots = element.xDots + deltaXDots,
                    yDots = element.yDots + deltaYDots,
                ),
                width,
                labelHeight,
            )
        }
    }

    /**
     * Applies a local (unrotated) position and optional manual box size from a canvas gesture.
     * A null width or height keeps the block's existing auto/manual sizing mode.
     */
    fun transformElement(
        id: String,
        xDots: Int,
        yDots: Int,
        widthDots: Int? = null,
        heightDots: Int? = null,
    ) {
        val labelWidth = activeLabelWidthDots()
        val labelHeight = activePrinter()?.labelHeightDots
        val maxBottom = maxBottomDots(labelWidth, labelHeight)
        val state = _ui.value
        val element = state.design.elements.firstOrNull { it.id == id } ?: return
        val proposed = element.copy(
            xDots = xDots,
            yDots = yDots,
            widthDots = widthDots
                ?.coerceIn(TextElement.MIN_BOX_DOTS, labelWidth)
                ?: element.widthDots,
            heightDots = heightDots
                ?.coerceIn(TextElement.MIN_BOX_DOTS, maxBottom)
                ?: element.heightDots,
        )
        val clamped = clampElement(proposed, labelWidth, labelHeight)
        if (clamped == element) return
        updateElement(id) { clamped }
    }

    /** Jumps the selected block to an edge or to the center of the label. */
    fun moveElementTo(id: String, target: MoveTarget) {
        val width = activeLabelWidthDots()
        val labelHeight = activePrinter()?.labelHeightDots
        val state = _ui.value
        val layout = renderer.layoutDesign(state.design, width, labelHeight)
        val bounds = layout.elements.firstOrNull { it.id == id } ?: return
        val maxX = (width - bounds.width).coerceAtLeast(0)
        val canvasHeight = if (labelHeight == null) {
            val others = state.design.elements.filterNot { it.id == id }
            renderer.layoutDesign(state.design.copy(elements = others), width, null).heightDots
        } else {
            layout.heightDots
        }
        val maxY = (canvasHeight - bounds.height).coerceAtLeast(0)
        val (targetX, targetY) = when (target) {
            MoveTarget.LEFT -> 0 to bounds.top
            MoveTarget.RIGHT -> maxX to bounds.top
            MoveTarget.UP -> bounds.left to 0
            MoveTarget.DOWN -> bounds.left to maxY
            MoveTarget.CENTER -> maxX / 2 to maxY / 2
            MoveTarget.TOP_CENTER -> maxX / 2 to 0
            MoveTarget.BOTTOM_CENTER -> maxX / 2 to maxY
            MoveTarget.LEFT_CENTER -> 0 to maxY / 2
            MoveTarget.RIGHT_CENTER -> maxX to maxY / 2
        }
        updateElement(id) { element ->
            clampElement(
                element.copy(
                    xDots = element.xDots + (targetX - bounds.left),
                    yDots = element.yDots + (targetY - bounds.top),
                ),
                width,
                labelHeight,
            )
        }
    }

    /** Sets a manual box size after the user drags the resize handle. */
    fun resizeElement(id: String, widthDots: Int, heightDots: Int) {
        val labelWidth = activeLabelWidthDots()
        val labelHeight = activePrinter()?.labelHeightDots
        val maxBottom = maxBottomDots(labelWidth, labelHeight)
        updateElement(id) { element ->
            clampElement(
                element.copy(
                    widthDots = widthDots.coerceIn(TextElement.MIN_BOX_DOTS, labelWidth),
                    heightDots = heightDots.coerceIn(TextElement.MIN_BOX_DOTS, maxBottom),
                ),
                labelWidth,
                labelHeight,
            )
        }
    }

    /** Makes the box fit the text again after a manual resize. */
    fun fitElementToText(id: String) {
        val width = activeLabelWidthDots()
        val labelHeight = activePrinter()?.labelHeightDots
        updateElement(id) { element ->
            clampElement(element.copy(widthDots = 0, heightDots = 0), width, labelHeight)
        }
    }

    fun changeFontSize(id: String, deltaDots: Int) {
        updateElement(id) { element ->
            val size = (element.fontSizeDots + deltaDots)
                .coerceIn(TextElement.MIN_FONT_DOTS, TextElement.MAX_FONT_DOTS)
            if (element.kind == ElementKind.QR || element.kind == ElementKind.BARCODE) {
                // QR and barcode blocks are auto-sized from their font size.
                element.copy(fontSizeDots = size, widthDots = 0, heightDots = 0)
            } else {
                element.copy(fontSizeDots = size)
            }
        }
    }

    fun setBold(id: String, bold: Boolean) {
        updateElement(id) { it.copy(bold = bold) }
    }

    fun setItalic(id: String, italic: Boolean) {
        updateElement(id) { it.copy(italic = italic) }
    }

    fun setFlipX(id: String, flip: Boolean) {
        updateElement(id) { it.copy(flipX = flip) }
    }

    fun setFlipY(id: String, flip: Boolean) {
        updateElement(id) { it.copy(flipY = flip) }
    }

    /** Applies a crop rectangle to an image block and sizes the block to the cropped aspect. */
    fun applyImageCrop(id: String, left: Float, top: Float, right: Float, bottom: Float) {
        val cleanLeft = left.coerceIn(0f, 0.95f)
        val cleanTop = top.coerceIn(0f, 0.95f)
        val cleanRight = right.coerceIn(cleanLeft + 0.05f, 1f)
        val cleanBottom = bottom.coerceIn(cleanTop + 0.05f, 1f)
        val labelWidth = activeLabelWidthDots()
        val labelHeight = activePrinter()?.labelHeightDots
        val state = _ui.value
        val element = state.design.elements.firstOrNull { it.id == id } ?: return
        if (element.kind != ElementKind.IMAGE) return
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(element.imagePath, bounds)
        val imageWidth = bounds.outWidth.coerceAtLeast(1)
        val imageHeight = bounds.outHeight.coerceAtLeast(1)
        val cropWidth = ((cleanRight - cleanLeft) * imageWidth).coerceAtLeast(1f)
        val cropHeight = ((cleanBottom - cleanTop) * imageHeight).coerceAtLeast(1f)
        val aspect = cropWidth / cropHeight.coerceAtLeast(1f)
        val layout = renderer.layoutDesign(state.design, labelWidth, labelHeight)
        val currentBounds = layout.elements.firstOrNull { it.id == id }
        val currentWidth = (currentBounds?.boxWidth ?: element.widthDots.coerceAtLeast(TextElement.MIN_BOX_DOTS))
            .coerceAtLeast(TextElement.MIN_BOX_DOTS)
        var newWidth = currentWidth.coerceIn(TextElement.MIN_BOX_DOTS, labelWidth)
        var newHeight = (newWidth / aspect).roundToInt()
            .coerceAtLeast(TextElement.MIN_BOX_DOTS)
        val maxHeight = maxBottomDots(labelWidth, labelHeight)
        if (newHeight > maxHeight) {
            newHeight = maxHeight
            newWidth = (newHeight * aspect).roundToInt()
                .coerceIn(TextElement.MIN_BOX_DOTS, labelWidth)
        }
        updateElement(id) {
            clampElement(
                it.copy(
                    cropLeft = cleanLeft,
                    cropTop = cleanTop,
                    cropRight = cleanRight,
                    cropBottom = cleanBottom,
                    widthDots = newWidth,
                    heightDots = newHeight,
                ),
                labelWidth,
                labelHeight,
            )
        }
    }

    /** Saves a plugin-contributed print setting. */
    fun setPluginSetting(id: String, value: String) {
        pluginRepository.setSetting(id, value)
    }

    /** Reads the current setting value, falling back to its default. */
    fun pluginSetting(id: String): String = pluginRepository.setting(id)

    fun setBarcodeType(id: String, type: BarcodeType) {
        updateElement(id) {
            if (it.kind == ElementKind.BARCODE) it.copy(barcodeType = type) else it
        }
    }

    fun setAlign(id: String, align: Align) {
        updateElement(id) { it.copy(align = align) }
    }

    fun setFont(id: String, font: LabelFont, fontPath: String = "") {
        updateElement(id) {
            if (it.kind == ElementKind.TEXT) {
                it.copy(font = font, fontPath = fontPath)
            } else {
                it
            }
        }
    }

    // ---- Custom fonts ----

    /** Imports a TTF/OTF/TTC file and applies it to the selected text block. */
    fun importFont(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { fontRepository.importFont(uri) }
            result.onSuccess { font ->
                applyFontToSelected(font)
                _messages.trySend(UiText.res(R.string.print_fonts_imported, font.name))
            }.onFailure { error ->
                _messages.trySend(UiText.res(R.string.print_fonts_import_failed, error.message ?: ""))
            }
        }
    }

    /** Downloads a Google Fonts family and applies it to the selected text block. */
    fun downloadGoogleFont(spec: GoogleFontSpec) {
        if (_ui.value.fontBusy != null) return
        _ui.update { it.copy(fontBusy = spec.family) }
        viewModelScope.launch {
            val result = fontRepository.downloadGoogleFont(spec.family)
            _ui.update { it.copy(fontBusy = null) }
            result.onSuccess { font ->
                applyFontToSelected(font)
                _messages.trySend(UiText.res(R.string.print_fonts_downloaded_msg, font.name))
            }.onFailure { error ->
                _messages.trySend(UiText.res(R.string.print_fonts_download_failed, error.message ?: ""))
            }
        }
    }

    /** Removes an installed font; blocks that used it fall back to the built-in Sans font. */
    fun removeFont(font: InstalledFont) {
        fontRepository.removeFont(font.id)
        _ui.update { state ->
            state.copy(
                design = state.design.copy(
                    elements = state.design.elements.map { element ->
                        if (element.fontPath == font.path) {
                            element.copy(font = LabelFont.SANS, fontPath = "")
                        } else {
                            element
                        }
                    },
                ),
            )
        }
        haptics.perform(HapticEvent.Pick)
        _messages.trySend(UiText.res(R.string.print_fonts_deleted))
    }

    private fun applyFontToSelected(font: InstalledFont) {
        val id = _ui.value.selectedElementId ?: return
        updateElement(id) { element ->
            if (element.kind == ElementKind.TEXT) {
                element.copy(font = LabelFont.SANS, fontPath = font.path)
            } else {
                element
            }
        }
    }

    /** Replaces the current design with a built-in template, ready for editing. */
    fun applyTemplate(design: LabelDesign) {
        val previousImages = imagePaths(_ui.value.design)
        _ui.update { state ->
            state.copy(
                design = design,
                selectedElementId = design.elements.firstOrNull { it.kind == ElementKind.TEXT }?.id,
                currentLabelId = null,
                currentLabelName = null,
                currentLabelFolderId = "",
            )
        }
        cleanupImages(previousImages)
        haptics.perform(HapticEvent.Pick)
        _messages.trySend(UiText.res(R.string.print_template_applied))
    }

    // ---- Custom label templates ----

    /** Saves the current design as a reusable user template. */
    fun saveCurrentAsTemplate(name: String, folderId: String = "") {
        val design = _ui.value.design
        if (design.elements.isEmpty()) return
        val template = templateRepository.save(name, design, folderId)
        haptics.perform(HapticEvent.Confirm)
        _messages.trySend(UiText.res(R.string.print_template_saved, template.name))
    }

    /** Creates a user folder in the labels and templates library. */
    fun createFolder(name: String) {
        val folder = labelRepository.createFolder(name)
        if (folder == null) {
            _messages.trySend(UiText.res(R.string.print_folder_exists))
        } else {
            haptics.perform(HapticEvent.Confirm)
            _messages.trySend(UiText.res(R.string.print_folder_created, folder.name))
        }
    }

    /** Deletes a folder; its labels and templates return to the root. */
    fun deleteFolder(id: String) {
        labelRepository.removeFolder(id)
        templateRepository.clearFolder(id)
        haptics.perform(HapticEvent.Pick)
        _messages.trySend(UiText.res(R.string.print_folder_deleted))
    }

    /** Imports a `*.otptemplate.json` file and adds it to the template sheet. */
    fun importTemplate(uri: Uri, folderId: String = "") {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                templateRepository.importTemplate(uri, folderId)
            }
            result.onSuccess { template ->
                haptics.perform(HapticEvent.Confirm)
                _messages.trySend(UiText.res(R.string.print_template_imported, template.name))
            }.onFailure { error ->
                _messages.trySend(
                    UiText.res(R.string.print_template_import_failed, error.message ?: ""),
                )
            }
        }
    }

    // ---- Label catalog ----

    /** Fetches the labels repository index. Keeps the cached list when the network fails. */
    fun deleteTemplate(id: String) {
        val removed = customTemplates.value.firstOrNull { it.id == id }
        templateRepository.remove(id)
        catalogRepository.forgetLabelByTemplateId(id)
        removed?.design?.let { cleanupImages(imagePaths(it)) }
        haptics.perform(HapticEvent.Pick)
        _messages.trySend(UiText.res(R.string.print_template_deleted))
    }

    /** Writes a template as `*.otptemplate.json` into the file chosen by the user. */
    fun exportTemplate(uri: Uri, name: String, design: LabelDesign) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val text = templateRepository.exportJson(name, design)
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        output.write(text.encodeToByteArray())
                    } ?: error("Cannot open the target file")
                }
            }
            result.onSuccess {
                _messages.trySend(UiText.res(R.string.print_template_exported))
            }.onFailure { error ->
                _messages.trySend(
                    UiText.res(R.string.print_template_export_failed, error.message ?: ""),
                )
            }
        }
    }

    /** Rotates a block clockwise by 90 degrees. */
    fun rotateElement(id: String) {
        val current = _ui.value.design.elements.firstOrNull { it.id == id } ?: return
        setRotation(id, current.rotation + 90f)
    }

    /** Sets any clockwise rotation angle in degrees. */
    fun setRotation(id: String, degrees: Float) {
        val labelWidth = activeLabelWidthDots()
        val labelHeight = activePrinter()?.labelHeightDots
        updateElement(id) { element ->
            when (element.kind) {
                ElementKind.IMAGE, ElementKind.TEXT, ElementKind.QR, ElementKind.BARCODE ->
                    clampElement(
                        element.copy(rotation = normalizeRotation(degrees)),
                        labelWidth,
                        labelHeight,
                    )
            }
        }
    }

    fun deleteElement(id: String) {
        val removed = _ui.value.design.elements.firstOrNull { it.id == id }
        _ui.update { state ->
            state.copy(
                design = state.design.copy(
                    elements = state.design.elements.filterNot { it.id == id },
                ),
                selectedElementId = state.selectedElementId.takeIf { it != id },
            )
        }
        if (removed?.kind == ElementKind.IMAGE) {
            cleanupImages(listOf(removed.imagePath))
        }
        haptics.perform(HapticEvent.Pick)
    }

    private fun updateElement(id: String, transform: (TextElement) -> TextElement) {
        _ui.update { state ->
            state.copy(
                design = state.design.copy(
                    elements = state.design.elements.map { element ->
                        if (element.id == id) transform(element) else element
                    },
                ),
            )
        }
    }

    // ---- Saved labels ----

    fun saveLabel(name: String, folderId: String? = null) {
        val state = _ui.value
        val previousImages = state.currentLabelId
            ?.let { id -> savedLabels.value.firstOrNull { it.id == id } }
            ?.design
            ?.let(::imagePaths)
            .orEmpty()
        val saved = labelRepository.save(
            state.currentLabelId,
            name,
            state.design,
            folderId ?: state.currentLabelFolderId.takeIf { it.isNotBlank() },
        )
        _ui.update {
            it.copy(
                currentLabelId = saved.id,
                currentLabelName = saved.name,
                currentLabelFolderId = saved.folderId,
            )
        }
        cleanupImages(previousImages)
        _messages.trySend(UiText.res(R.string.print_label_saved, saved.name))
    }

    fun openLabel(id: String) {
        val label = savedLabels.value.firstOrNull { it.id == id } ?: return
        val previousImages = imagePaths(_ui.value.design)
        _ui.update {
            it.copy(
                design = label.design,
                selectedElementId = null,
                currentLabelId = label.id,
                currentLabelName = label.name,
                currentLabelFolderId = label.folderId,
            )
        }
        cleanupImages(previousImages)
    }

    fun newLabel() {
        val previousImages = imagePaths(_ui.value.design)
        _ui.update {
            it.copy(
                design = LabelDesign(),
                selectedElementId = null,
                currentLabelId = null,
                currentLabelName = null,
                currentLabelFolderId = "",
            )
        }
        cleanupImages(previousImages)
    }

    fun deleteLabel(id: String) {
        val removed = savedLabels.value.firstOrNull { it.id == id }
        labelRepository.remove(id)
        _ui.update { state ->
            if (state.currentLabelId == id) {
                state.copy(
                    currentLabelId = null,
                    currentLabelName = null,
                    currentLabelFolderId = "",
                )
            } else {
                state
            }
        }
        removed?.design?.let { cleanupImages(imagePaths(it)) }
        _messages.trySend(UiText.res(R.string.print_label_deleted))
    }

    // ---- Printing ----

    /** Entry point for the UI after runtime permissions have been granted. */
    fun print(content: PrintContent) {
        val printer = activePrinter() ?: return
        val id = dispatcher.submit(printer, content)
        val job = jobs.jobs.value.firstOrNull { it.id == id }
        _ui.update { it.copy(activeJob = job) }
        haptics.perform(HapticEvent.Confirm)
        _messages.trySend(UiText.res(R.string.print_queued, printer.name))
    }

    fun cancelActiveJob() {
        val id = _ui.value.activeJob?.id ?: return
        dispatcher.cancel(id)
    }

    fun onPermissionDenied() {
        _messages.trySend(UiText.res(R.string.print_permission_denied))
    }

    private fun activePrinter(): PrinterConfig? {
        val list = printers.value
        return list.firstOrNull { it.id == _ui.value.selectedPrinterId } ?: list.firstOrNull()
    }

    private fun activeLabelWidthDots(): Int = activePrinter()?.labelWidthDots ?: 384

    private fun maxRollCanvasDots(width: Int): Int =
        LabelSize.maxHeightDotsForWidthDots(width)

    private fun rollPaddingDots(width: Int): Int = (width / 24).coerceAtLeast(8)

    private fun maxBottomDots(width: Int, labelHeight: Int?): Int = labelHeight
        ?.coerceAtLeast(TextElement.MIN_BOX_DOTS)
        ?: (maxRollCanvasDots(width) - rollPaddingDots(width))
            .coerceAtLeast(TextElement.MIN_BOX_DOTS)

    private fun elementBounds(
        element: TextElement,
        width: Int,
        labelHeight: Int?,
    ): LabelRenderer.ElementBounds? = renderer
        .layoutDesign(LabelDesign(listOf(element)), width, labelHeight)
        .elements
        .firstOrNull()

    /**
     * Keeps the rotated block inside the label. Position is stored for the unrotated box, so the
     * offset between the unrotated box and its rotated bounding box is used for clamping.
     */
    private fun clampElement(
        element: TextElement,
        width: Int,
        labelHeight: Int?,
    ): TextElement {
        val maxBottom = maxBottomDots(width, labelHeight)
        var candidate = element
        // If a rotated box is larger than the label, shrink the manual box just enough to fit.
        repeat(2) {
            val bounds = elementBounds(candidate, width, labelHeight) ?: return candidate
            if (bounds.width <= width && bounds.height <= maxBottom) return@repeat
            if (candidate.widthDots <= 0 && candidate.heightDots <= 0) return@repeat
            val scaleW = if (bounds.width > width) width.toFloat() / bounds.width else 1f
            val scaleH = if (bounds.height > maxBottom) maxBottom.toFloat() / bounds.height else 1f
            val scale = minOf(scaleW, scaleH, 1f)
            if (scale >= 0.999f) return@repeat
            candidate = candidate.copy(
                widthDots = if (candidate.widthDots > 0) {
                    (candidate.widthDots * scale).roundToInt()
                        .coerceAtLeast(TextElement.MIN_BOX_DOTS)
                } else {
                    0
                },
                heightDots = if (candidate.heightDots > 0) {
                    (candidate.heightDots * scale).roundToInt()
                        .coerceAtLeast(TextElement.MIN_BOX_DOTS)
                } else {
                    0
                },
            )
        }
        val bounds = elementBounds(candidate, width, labelHeight) ?: return candidate
        val offsetX = bounds.left - candidate.xDots
        val offsetY = bounds.top - candidate.yDots
        val minX = -offsetX
        val maxX = (width - offsetX - bounds.width).coerceAtLeast(minX)
        val minY = -offsetY
        val maxY = (maxBottom - offsetY - bounds.height).coerceAtLeast(minY)
        val x = candidate.xDots.coerceIn(minX, maxX)
        val y = candidate.yDots.coerceIn(minY, maxY)
        return if (x == candidate.xDots && y == candidate.yDots) {
            candidate
        } else {
            candidate.copy(xDots = x, yDots = y)
        }
    }

    private fun imagePaths(design: LabelDesign): List<String> = design.elements
        .asSequence()
        .filter { it.kind == ElementKind.IMAGE && it.imagePath.isNotBlank() }
        .map { it.imagePath }
        .distinct()
        .toList()

    /** Image files are shared by saved labels, templates and print history, so only unreferenced ones are removed. */
    private fun cleanupImages(paths: List<String>) {
        if (paths.isEmpty()) return
        val managedDir = runCatching {
            File(context.filesDir, IMAGE_DIR).canonicalFile
        }.getOrNull() ?: return
        val referenced = mutableSetOf<String>()
        fun collect(design: LabelDesign) = referenced.addAll(imagePaths(design))
        collect(_ui.value.design)
        savedLabels.value.forEach { collect(it.design) }
        customTemplates.value.forEach { collect(it.design) }
        jobs.jobs.value.forEach { job ->
            val content = job.content
            if (content is PrintJobContent.Label) collect(content.design)
        }
        paths.distinct().forEach { path ->
            if (path in referenced) return@forEach
            val file = runCatching { File(path).canonicalFile }.getOrNull() ?: return@forEach
            if (file.parentFile != managedDir) return@forEach
            runCatching { if (file.isFile) file.delete() }
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
    }.getOrNull()

    private companion object {
        const val IMAGE_DIR = "label_images"
    }
}
