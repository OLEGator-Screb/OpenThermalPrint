package app.openthermalprint.feature.print

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.openthermalprint.core.data.PluginSettingsCatalog
import app.openthermalprint.core.designsystem.BatteryIndicator
import app.openthermalprint.core.designsystem.EmptyState
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.LocalStrings
import app.openthermalprint.core.i18n.resolveWith
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.BatteryDisplay
import app.openthermalprint.core.model.DOTS_PER_MM
import app.openthermalprint.core.model.ElementKind
import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.LabelFont
import app.openthermalprint.core.model.LabelPresets
import app.openthermalprint.core.model.LabelSize
import app.openthermalprint.core.model.PrintJobStatus
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.TransportType
import app.openthermalprint.core.printing.BluetoothPermissions
import app.openthermalprint.core.printing.LabelRenderer
import app.openthermalprint.core.printing.PrintContent

/**
 * Label editor: compose a label from draggable text blocks, save designs and send them to a
 * thermal printer. The canvas uses the same renderer as the print pipeline.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrintScreen(
    onOpenPrinters: () -> Unit,
    batteryDisplay: BatteryDisplay = BatteryDisplay.TEXT,
    modifier: Modifier = Modifier,
    viewModel: PrintViewModel = hiltViewModel(),
) {
    val haptics = LocalHaptics.current
    val printers by viewModel.printers.collectAsStateWithLifecycle()
    val savedLabels by viewModel.savedLabels.collectAsStateWithLifecycle()
    val fonts by viewModel.fonts.collectAsStateWithLifecycle()
    val customTemplates by viewModel.customTemplates.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val enabledPlugins by viewModel.enabledPlugins.collectAsStateWithLifecycle()
    val pluginSettings by viewModel.pluginSettings.collectAsStateWithLifecycle()
    val pluginSettingDefinitions = remember(enabledPlugins) {
        PluginSettingsCatalog.forEnabledPlugins(enabledPlugins)
    }
    val state by viewModel.ui.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    val strings = LocalStrings.current
    val context = LocalContext.current
    val resources = context.resources
    val renderer = remember(context) { LabelRenderer(context) }
    val messages = viewModel.messages
    LaunchedEffect(messages) {
        messages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message.resolveWith(resources, strings))
        }
    }

    // BLUETOOTH_CONNECT / POST_NOTIFICATIONS can be missing when printing from a fresh install.
    var pendingPrint by remember { mutableStateOf<PrintContent?>(null) }
    val printPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val content = pendingPrint
        pendingPrint = null
        val denied = result.any { (name, granted) ->
            !granted && name != Manifest.permission.POST_NOTIFICATIONS
        }
        if (!denied && content != null) {
            viewModel.print(content)
        } else {
            viewModel.onPermissionDenied()
        }
    }

    fun startPrint(printer: PrinterConfig, content: PrintContent) {
        val permissions = buildList {
            if (printer.transport != TransportType.TCP) {
                addAll(BluetoothPermissions.forPrinting())
            }
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = permissions.filterNot {
            ContextCompat.checkSelfPermission(context, it) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            viewModel.print(content)
        } else {
            pendingPrint = content
            printPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    var showLibrary by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showFontPicker by remember { mutableStateOf(false) }
    var showImageSource by remember { mutableStateOf(false) }
    var showCodeSheet by remember { mutableStateOf(false) }
    var showPluginSettings by remember { mutableStateOf(false) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var cropElementId by remember { mutableStateOf<String?>(null) }
    var saveLabelFolder by remember { mutableStateOf("") }
    var saveTemplateFolder by remember { mutableStateOf("") }
    var pendingImportFolder by remember { mutableStateOf("") }
    var pendingExport by remember { mutableStateOf<Pair<String, LabelDesign>?>(null) }
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.addImageElement(uri)
    }
    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.addImageElement(uri)
    }
    val templateImportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importTemplate(uri, pendingImportFolder)
    }
    val templateExportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val pending = pendingExport
        pendingExport = null
        if (uri != null && pending != null) {
            viewModel.exportTemplate(uri, pending.first, pending.second)
        }
    }
    val fontFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.importFont(uri)
    }
    val fontMimeTypes = arrayOf(
        "font/ttf",
        "font/otf",
        "font/ttc",
        "font/*",
        "application/x-font-ttf",
        "application/x-font-otf",
        "application/octet-stream",
    )
    val activePrinter = printers.firstOrNull { it.id == state.selectedPrinterId } ?: printers.firstOrNull()
    val defaultLabelName = tr(R.string.print_labels_default_name)

    Box(modifier = modifier.fillMaxSize()) {
        if (printers.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.Print,
                title = tr(R.string.print_no_printer_title),
                body = tr(R.string.print_no_printer_body),
                action = {
                    Button(onClick = {
                        haptics.perform(HapticEvent.Pick)
                        onOpenPrinters()
                    }) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                        )
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(tr(R.string.print_add_printer))
                    }
                },
            )
        } else {
            val active = activePrinter ?: printers.first()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = tr(R.string.print_printer),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                PrinterChips(
                    printers = printers,
                    selectedId = active.id,
                    onSelect = {
                        haptics.perform(HapticEvent.Pick)
                        viewModel.selectPrinter(it)
                    },
                )
                active.batteryPercent?.let { percent ->
                    BatteryIndicator(
                        percent = percent,
                        display = batteryDisplay,
                        text = tr(R.string.print_printer_battery, percent),
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    LabelOptions(
                        labelSize = active.labelSize,
                        paperWidthDots = active.paperWidthDots,
                        maxWidthMm = active.maxLabelWidthMm,
                        maxHeightMm = active.maxLabelHeightMm,
                        onSizeChange = viewModel::setLabelSize,
                    )
                    OutlinedButton(
                        onClick = {
                            haptics.perform(HapticEvent.Pick)
                            showLibrary = true
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            tr(
                                R.string.print_library_button,
                                savedLabels.size + customTemplates.size,
                            ),
                        )
                    }
                    if (pluginSettingDefinitions.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                haptics.perform(HapticEvent.Pick)
                                showPluginSettings = true
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(tr(R.string.print_plugin_settings_button))
                        }
                    }
                }
                if (active.labelWidthDots > active.paperWidthDots) {
                    Text(
                        text = tr(
                            R.string.print_label_wider_than_head,
                            active.labelWidthDots / DOTS_PER_MM,
                            active.paperWidthDots / DOTS_PER_MM,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                val currentName = state.currentLabelName
                if (currentName != null) {
                    Text(
                        text = tr(R.string.print_editor_editing, currentName),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                LabelEditorCanvas(
                    renderer = renderer,
                    design = state.design,
                    widthDots = active.labelWidthDots,
                    heightDots = active.labelHeightDots,
                    selectedId = state.selectedElementId,
                    onSelect = viewModel::selectElement,
                    onTransform = viewModel::transformElement,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = viewModel::addTextElement,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = tr(R.string.print_editor_add_text),
                            textAlign = TextAlign.Center,
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            haptics.perform(HapticEvent.Pick)
                            showCodeSheet = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.QrCode2,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = tr(R.string.print_editor_codes),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.perform(HapticEvent.Pick)
                            showImageSource = true
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = tr(R.string.print_editor_upload),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                val selected = state.design.elements.firstOrNull { it.id == state.selectedElementId }
                if (selected != null) {
                    ElementInspector(
                        element = selected,
                        onTextChange = { viewModel.updateElementText(selected.id, it) },
                        onFontSizeChange = { viewModel.changeFontSize(selected.id, it) },
                        onBoldChange = { viewModel.setBold(selected.id, it) },
                        onItalicChange = { viewModel.setItalic(selected.id, it) },
                        onMonoChange = { mono ->
                            viewModel.setFont(selected.id, if (mono) LabelFont.MONO else LabelFont.SANS)
                        },
                        onAlignChange = { viewModel.setAlign(selected.id, it) },
                        onBarcodeTypeChange = { viewModel.setBarcodeType(selected.id, it) },
                        onFlipXChange = { viewModel.setFlipX(selected.id, it) },
                        onFlipYChange = { viewModel.setFlipY(selected.id, it) },
                        fontName = textElementFontName(selected, fonts),
                        onPickFont = { showFontPicker = true },
                        onPosition = { target -> viewModel.moveElementTo(selected.id, target) },
                        onStepMove = { dx, dy -> viewModel.moveElement(selected.id, dx, dy) },
                        onRotationChange = { viewModel.setRotation(selected.id, it) },
                        onCrop = { cropElementId = selected.id },
                        onFit = { viewModel.fitElementToText(selected.id) },
                        onDelete = { viewModel.deleteElement(selected.id) },
                    )
                }
                val activeJob = state.activeJob
                if (activeJob != null && activeJob.active) {
                    LinearProgressIndicator(
                        progress = { if (activeJob.totalBytes > 0) activeJob.progress else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = when (activeJob.status) {
                            PrintJobStatus.QUEUED -> tr(R.string.print_status_queued)
                            PrintJobStatus.RENDERING -> tr(R.string.print_status_rendering)
                            PrintJobStatus.SENDING -> tr(R.string.print_status_sending)
                            else -> tr(R.string.print_status_queued)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            haptics.perform(HapticEvent.Confirm)
                            startPrint(active, PrintContent.Label(state.design))
                        },
                        enabled = state.design.hasPrintableContent,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Print,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                        )
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(tr(R.string.print_send))
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.perform(HapticEvent.Pick)
                            showSaveDialog = true
                        },
                        enabled = state.design.elements.isNotEmpty(),
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(tr(R.string.print_editor_save))
                    }
                }
                if (activeJob != null && activeJob.active) {
                    OutlinedButton(
                        onClick = { viewModel.cancelActiveJob() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(tr(R.string.print_cancel_job))
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp),
        )
    }

    if (showLibrary && activePrinter != null) {
        val active = activePrinter
        LabelLibrarySheet(
            renderer = renderer,
            widthDots = active.labelWidthDots,
            labelHeightDots = active.labelHeightDots,
            savedLabels = savedLabels,
            customTemplates = customTemplates,
            folders = folders,
            showBuiltIn = true,
            canSaveCurrent = state.design.elements.isNotEmpty(),
            onOpenLabel = {
                viewModel.openLabel(it)
                showLibrary = false
            },
            onDeleteLabel = viewModel::deleteLabel,
            onNewLabel = {
                viewModel.newLabel()
                showLibrary = false
            },
            onPickTemplate = { design ->
                viewModel.applyTemplate(design)
                showLibrary = false
            },
            onImportTemplate = { folderId ->
                pendingImportFolder = folderId
                haptics.perform(HapticEvent.Pick)
                templateImportPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
            },
            onExportTemplate = { template ->
                haptics.perform(HapticEvent.Pick)
                pendingExport = template.name to template.design
                templateExportPicker.launch("${template.name}.otptemplate.json")
            },
            onExportCurrent = {
                haptics.perform(HapticEvent.Pick)
                val name = state.currentLabelName ?: defaultLabelName
                pendingExport = name to state.design
                templateExportPicker.launch("$name.otptemplate.json")
            },
            onSaveLabel = { folderId ->
                saveLabelFolder = folderId
                showSaveDialog = true
            },
            onSaveTemplate = { folderId ->
                saveTemplateFolder = folderId
                showSaveTemplateDialog = true
            },
            onDeleteTemplate = { viewModel.deleteTemplate(it.id) },
            onCreateFolder = viewModel::createFolder,
            onDeleteFolder = viewModel::deleteFolder,
            onDismiss = { showLibrary = false },
        )
    }

    if (showSaveDialog) {
        SaveLabelDialog(
            initialName = state.currentLabelName ?: tr(R.string.print_labels_default_name),
            folders = folders,
            initialFolderId = if (saveLabelFolder.isNotBlank()) {
                saveLabelFolder
            } else {
                state.currentLabelFolderId
            },
            onDismiss = { showSaveDialog = false },
            onSave = { name, folderId ->
                viewModel.saveLabel(name, folderId)
                saveLabelFolder = ""
                showSaveDialog = false
            },
        )
    }

    val fontElement = state.design.elements.firstOrNull {
        it.id == state.selectedElementId && it.kind == ElementKind.TEXT
    }
    if (showFontPicker && fontElement != null) {
        FontPickerSheet(
            selectedFont = fontElement.font,
            selectedFontPath = fontElement.fontPath,
            sample = fontPreviewSample(fontElement),
            fonts = fonts,
            busyFamily = state.fontBusy,
            onSelect = { font, path ->
                viewModel.setFont(fontElement.id, font, path)
                showFontPicker = false
            },
            onImportFile = { fontFilePicker.launch(fontMimeTypes) },
            onDownloadGoogle = { viewModel.downloadGoogleFont(it) },
            onDeleteFont = viewModel::removeFont,
            onDismiss = { showFontPicker = false },
        )
    }

    if (showImageSource) {
        AlertDialog(
            onDismissRequest = { showImageSource = false },
            title = { Text(tr(R.string.print_editor_upload_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            showImageSource = false
                            haptics.perform(HapticEvent.Pick)
                            galleryPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(tr(R.string.print_editor_upload_gallery))
                    }
                    OutlinedButton(
                        onClick = {
                            showImageSource = false
                            haptics.perform(HapticEvent.Pick)
                            photoPicker.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(tr(R.string.print_editor_upload_file))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showImageSource = false }) {
                    Text(tr(R.string.print_cancel))
                }
            },
        )
    }

    if (showCodeSheet) {
        CodeInsertSheet(
            onAddQr = {
                viewModel.addQrElement()
                showCodeSheet = false
            },
            onAddBarcode = { type ->
                viewModel.addBarcodeElement(type)
                showCodeSheet = false
            },
            onDismiss = { showCodeSheet = false },
        )
    }

    if (showPluginSettings) {
        PluginSettingsSheet(
            definitions = pluginSettingDefinitions,
            values = pluginSettings,
            onChange = viewModel::setPluginSetting,
            onDismiss = { showPluginSettings = false },
        )
    }

    if (showSaveTemplateDialog) {
        SaveTemplateDialog(
            initialName = state.currentLabelName ?: defaultLabelName,
            folders = folders,
            initialFolderId = saveTemplateFolder,
            onDismiss = { showSaveTemplateDialog = false },
            onSave = { name, folderId ->
                viewModel.saveCurrentAsTemplate(name, folderId)
                saveTemplateFolder = ""
                showSaveTemplateDialog = false
            },
        )
    }

    val cropElement = state.design.elements.firstOrNull { it.id == cropElementId }
    if (cropElement != null && cropElement.kind == ElementKind.IMAGE) {
        CropImageDialog(
            element = cropElement,
            onDismiss = { cropElementId = null },
            onApply = { left, top, right, bottom ->
                viewModel.applyImageCrop(cropElement.id, left, top, right, bottom)
                cropElementId = null
            },
        )
    }
}

@Composable
private fun LabelOptions(
    labelSize: LabelSize,
    paperWidthDots: Int,
    maxWidthMm: Int,
    maxHeightMm: Int,
    onSizeChange: (LabelSize) -> Unit,
) {
    var sizeDialog by remember { mutableStateOf(false) }

    AssistChip(
        onClick = { sizeDialog = true },
        leadingIcon = {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Label,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        },
        label = { Text(labelSizeText(labelSize, paperWidthDots)) },
    )

    if (sizeDialog) {
        LabelSizeDialog(
            current = labelSize,
            maxWidthMm = maxWidthMm,
            maxHeightMm = maxHeightMm,
            paperWidthDots = paperWidthDots,
            onDismiss = { sizeDialog = false },
            onSave = {
                onSizeChange(it)
                sizeDialog = false
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabelSizeDialog(
    current: LabelSize,
    maxWidthMm: Int,
    maxHeightMm: Int,
    paperWidthDots: Int,
    onDismiss: () -> Unit,
    onSave: (LabelSize) -> Unit,
) {
    val presets = remember(maxWidthMm, maxHeightMm) {
        LabelPresets.forPaperWidth(maxWidthMm * DOTS_PER_MM)
            .filter { it.heightMm <= maxHeightMm }
    }
    var size by remember {
        mutableStateOf(
            if (current.widthMm <= 0 && current.heightMm <= 0) {
                LabelSize(maxWidthMm, 0)
            } else {
                current
            },
        )
    }
    var customOpen by remember {
        mutableStateOf(size.heightMm > 0 && presets.none { it == size })
    }
    var widthText by remember {
        mutableStateOf((if (size.widthMm > 0) size.widthMm else maxWidthMm).toString())
    }
    var heightText by remember { mutableStateOf(if (size.heightMm > 0) size.heightMm.toString() else "") }

    val customWidth = widthText.toIntOrNull()
    val customHeight = heightText.toIntOrNull()
    val customInRange = customWidth != null && customWidth in LabelSize.MIN_WIDTH_MM..maxWidthMm &&
        customHeight != null && customHeight in LabelSize.MIN_HEIGHT_MM..maxHeightMm
    val customFits = customInRange &&
        LabelSize(customWidth!!, customHeight!!).fitsBitmapBudget(paperWidthDots)
    val customValid = customInRange && customFits
    val rollInRange = customWidth != null && customWidth in LabelSize.MIN_WIDTH_MM..maxWidthMm
    val rollFits = rollInRange && LabelSize(customWidth!!, 0).fitsBitmapBudget(paperWidthDots)
    val rollWidthValid = rollInRange && rollFits
    val customError = when {
        !customInRange -> tr(
            R.string.print_label_invalid_custom,
            LabelSize.MIN_WIDTH_MM,
            maxWidthMm,
            LabelSize.MIN_HEIGHT_MM,
            maxHeightMm,
        )
        !customFits -> tr(
            R.string.print_label_too_large,
            customWidth ?: maxWidthMm,
            LabelSize.maxHeightMmFor(customWidth ?: maxWidthMm, paperWidthDots),
        )
        else -> null
    }
    val rollError = when {
        !rollInRange -> tr(
            R.string.print_label_invalid_roll_width,
            LabelSize.MIN_WIDTH_MM,
            maxWidthMm,
        )
        !rollFits -> tr(R.string.print_label_roll_too_large, LabelSize.maxRollWidthMm())
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.print_label)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = size.isRoll && !customOpen,
                        onClick = {
                            customOpen = false
                            val width = widthText.toIntOrNull()
                                ?.coerceIn(LabelSize.MIN_WIDTH_MM, maxWidthMm)
                                ?: maxWidthMm
                            widthText = width.toString()
                            heightText = ""
                            size = LabelSize(width, 0)
                        },
                        label = { Text(tr(R.string.print_label_roll)) },
                    )
                    presets.forEach { preset ->
                        FilterChip(
                            selected = !customOpen && size == preset,
                            onClick = {
                                customOpen = false
                                size = preset
                                widthText = preset.widthMm.toString()
                                heightText = preset.heightMm.toString()
                            },
                            label = { Text(tr(R.string.print_label_size_mm, preset.widthMm, preset.heightMm)) },
                        )
                    }
                    FilterChip(
                        selected = customOpen,
                        onClick = { customOpen = true },
                        label = { Text(tr(R.string.print_label_custom)) },
                    )
                }
                if (size.isRoll && !customOpen) {
                    OutlinedTextField(
                        value = widthText,
                        onValueChange = {
                            widthText = it.filter(Char::isDigit).take(5)
                            val width = widthText.toIntOrNull()
                            if (width != null && width in LabelSize.MIN_WIDTH_MM..maxWidthMm) {
                                size = LabelSize(width, 0)
                            }
                        },
                        label = { Text(tr(R.string.print_label_roll_width)) },
                        suffix = { Text("mm") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = rollError ?: tr(R.string.print_label_roll_range, maxWidthMm),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (rollError != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (customOpen) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = widthText,
                            onValueChange = { widthText = it.filter(Char::isDigit).take(5) },
                            label = { Text(tr(R.string.print_label_width)) },
                            suffix = { Text("mm") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        Text("×")
                        OutlinedTextField(
                            value = heightText,
                            onValueChange = { heightText = it.filter(Char::isDigit).take(5) },
                            label = { Text(tr(R.string.print_label_height)) },
                            suffix = { Text("mm") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = customError ?: tr(R.string.print_label_range, maxWidthMm, maxHeightMm),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (customError != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = when {
                    customOpen -> customValid
                    size.isRoll -> rollWidthValid
                    else -> true
                },
                onClick = {
                    val result = when {
                        customOpen -> LabelSize.custom(
                            customWidth ?: 0,
                            customHeight ?: 0,
                            maxWidthMm,
                            maxHeightMm,
                        )
                        size.isRoll -> LabelSize(
                            (customWidth ?: maxWidthMm).coerceIn(LabelSize.MIN_WIDTH_MM, maxWidthMm),
                            0,
                        )
                        else -> size
                    }
                    onSave(result)
                },
            ) {
                Text(tr(R.string.print_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr(R.string.print_cancel))
            }
        },
    )
}

@Composable
private fun labelSizeText(size: LabelSize, paperWidthDots: Int): String =
    if (size.isRoll) {
        val widthMm = if (size.widthMm > 0) size.widthMm else paperWidthDots / DOTS_PER_MM
        tr(R.string.print_label_roll_size_mm, widthMm)
    } else {
        tr(R.string.print_label_size_mm, size.widthMm, size.heightMm)
    }

@Composable
private fun PrinterChips(
    printers: List<PrinterConfig>,
    selectedId: String,
    onSelect: (String) -> Unit,
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(vertical = 2.dp),
    ) {
        items(printers, key = { it.id }) { printer ->
            FilterChip(
                selected = printer.id == selectedId,
                onClick = { onSelect(printer.id) },
                label = { Text(printer.name) },
            )
        }
    }
}
