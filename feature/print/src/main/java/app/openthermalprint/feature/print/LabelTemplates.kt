package app.openthermalprint.feature.print

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.Align
import app.openthermalprint.core.model.CustomTemplate
import app.openthermalprint.core.model.ElementKind
import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.LabelFolder
import app.openthermalprint.core.model.LabelFont
import app.openthermalprint.core.model.SavedLabel
import app.openthermalprint.core.model.TextElement
import app.openthermalprint.core.printing.LabelRenderer
import java.util.UUID
import kotlin.math.min
import kotlin.math.roundToInt

/** Built-in sample labels. Every text block stays editable and can use any installed font. */
enum class LabelTemplate(@StringRes val titleRes: Int) {
    PRICE_TAG(R.string.print_template_price),
    PRODUCT(R.string.print_template_product),
    ADDRESS(R.string.print_template_address),
    SALE(R.string.print_template_sale),
    CAFE(R.string.print_template_cafe),
    QR_NOTE(R.string.print_template_qr),
}

object LabelTemplates {

    fun build(template: LabelTemplate, widthDots: Int): LabelDesign {
        val width = widthDots.coerceAtLeast(64)
        val w = width.toFloat()
        val pad = (w * 0.06f).roundToInt().coerceAtLeast(4)
        val contentWidth = (width - pad * 2).coerceAtLeast(32)

        fun text(
            value: String,
            y: Int,
            size: Int,
            bold: Boolean = false,
            align: Align = Align.START,
            font: LabelFont = LabelFont.SANS,
            blockWidth: Int = 0,
            x: Int = pad,
        ) = TextElement(
            id = UUID.randomUUID().toString(),
            kind = ElementKind.TEXT,
            text = value,
            xDots = x,
            yDots = y,
            widthDots = blockWidth,
            fontSizeDots = size.coerceIn(TextElement.MIN_FONT_DOTS, TextElement.MAX_FONT_DOTS),
            bold = bold,
            align = align,
            font = font,
        )

        fun nextY(y: Int, size: Int, factor: Float = 1.28f): Int = y + (size * factor).roundToInt()

        val elements = when (template) {
            LabelTemplate.PRICE_TAG -> {
                val priceSize = (w * 0.22f).roundToInt().coerceIn(36, 100)
                val nameSize = (w * 0.085f).roundToInt().coerceIn(18, 40)
                val smallSize = (w * 0.06f).roundToInt().coerceIn(14, 28)
                val y1 = (pad / 2f).roundToInt()
                val y2 = nextY(y1, priceSize, 1.24f)
                val y3 = nextY(y2, nameSize, 1.4f)
                listOf(
                    text("199 ₽", y1, priceSize, true, Align.CENTER, LabelFont.CONDENSED, contentWidth),
                    text("PRODUCT NAME", y2, nameSize, true, Align.CENTER, LabelFont.CONDENSED, contentWidth),
                    text("SKU 00124 · 100 g", y3, smallSize, false, Align.CENTER, LabelFont.SANS, contentWidth),
                )
            }
            LabelTemplate.PRODUCT -> {
                val titleSize = (w * 0.13f).roundToInt().coerceIn(28, 64)
                val subSize = (w * 0.075f).roundToInt().coerceIn(18, 36)
                val smallSize = (w * 0.06f).roundToInt().coerceIn(14, 28)
                val y1 = pad
                val y2 = y1 + (titleSize * 2.4f).roundToInt()
                val y3 = nextY(y2, subSize, 1.45f)
                listOf(
                    text("HANDMADE\nSOAP", y1, titleSize, true, Align.CENTER, LabelFont.SERIF, contentWidth),
                    text("Lavender · 100 g", y2, subSize, false, Align.CENTER, LabelFont.SANS, contentWidth),
                    text("Batch 024 · 2026", y3, smallSize, false, Align.CENTER, LabelFont.SANS, contentWidth),
                )
            }
            LabelTemplate.ADDRESS -> {
                val labelSize = (w * 0.055f).roundToInt().coerceIn(14, 26)
                val nameSize = (w * 0.11f).roundToInt().coerceIn(26, 56)
                val phoneSize = (w * 0.075f).roundToInt().coerceIn(18, 36)
                val lineSize = (w * 0.06f).roundToInt().coerceIn(14, 28)
                val y1 = pad / 2
                val y2 = nextY(y1, labelSize, 1.4f)
                val y3 = nextY(y2, nameSize, 1.3f)
                val y4 = nextY(y3, phoneSize, 1.35f)
                val y5 = nextY(y4, lineSize, 1.5f)
                listOf(
                    text("TO", y1, labelSize, true, font = LabelFont.CONDENSED),
                    text("Ivan Petrov", y2, nameSize, true),
                    text("+7 900 000-00-00", y3, phoneSize),
                    text("Moscow, Tverskaya 12", y4, lineSize),
                    text("Index 125009", y5, lineSize),
                )
            }
            LabelTemplate.SALE -> {
                val bigSize = (w * 0.30f).roundToInt().coerceIn(60, 120)
                val midSize = (w * 0.08f).roundToInt().coerceIn(18, 40)
                val smallSize = (w * 0.055f).roundToInt().coerceIn(14, 26)
                val y1 = (pad / 2f).roundToInt()
                val y2 = nextY(y1, bigSize, 1.18f)
                val y3 = nextY(y2, midSize, 1.4f)
                listOf(
                    text("-20%", y1, bigSize, true, Align.CENTER, LabelFont.CONDENSED, contentWidth),
                    text("THIS WEEK ONLY", y2, midSize, true, Align.CENTER, LabelFont.SANS, contentWidth),
                    text("Valid until 31.12.2026", y3, smallSize, false, Align.CENTER, LabelFont.SANS, contentWidth),
                )
            }
            LabelTemplate.CAFE -> {
                val titleSize = (w * 0.13f).roundToInt().coerceIn(28, 64)
                val subSize = (w * 0.07f).roundToInt().coerceIn(18, 34)
                val orderSize = (w * 0.085f).roundToInt().coerceIn(20, 40)
                val smallSize = (w * 0.055f).roundToInt().coerceIn(14, 26)
                val y1 = pad / 2
                val y2 = nextY(y1, titleSize, 1.22f)
                val y3 = nextY(y2, subSize, 1.45f)
                val y4 = nextY(y3, orderSize, 1.35f)
                listOf(
                    text("Cappuccino", y1, titleSize, true, Align.CENTER, LabelFont.SERIF, contentWidth),
                    text("350 ml · oat milk", y2, subSize, false, Align.CENTER, LabelFont.SANS, contentWidth),
                    text("Order #042", y3, orderSize, true, Align.CENTER, LabelFont.SANS, contentWidth),
                    text("Thank you!", y4, smallSize, false, Align.CENTER, LabelFont.SANS, contentWidth),
                )
            }
            LabelTemplate.QR_NOTE -> {
                val titleSize = (w * 0.08f).roundToInt().coerceIn(18, 36)
                val qrSize = (w * 0.095f).roundToInt().coerceIn(28, 40)
                val qrDots = qrSize * 4
                val smallSize = (w * 0.055f).roundToInt().coerceIn(14, 26)
                val y1 = (pad / 2f).roundToInt()
                val qrY = nextY(y1, titleSize, 1.25f)
                val footerY = qrY + qrDots + (pad / 3).coerceAtLeast(4)
                listOf(
                    text("SCAN TO PAY", y1, titleSize, true, Align.CENTER, LabelFont.CONDENSED, contentWidth),
                    TextElement(
                        id = UUID.randomUUID().toString(),
                        kind = ElementKind.QR,
                        text = "https://openthermalprint.app",
                        xDots = ((width - qrDots) / 2).coerceAtLeast(0),
                        yDots = qrY,
                        widthDots = qrDots,
                        heightDots = qrDots,
                        fontSizeDots = qrSize,
                    ),
                    text(
                        "OpenThermalPrint",
                        footerY,
                        smallSize,
                        false,
                        Align.CENTER,
                        LabelFont.SANS,
                        contentWidth,
                    ),
                )
            }
        }
        return LabelDesign(elements)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelTemplatesSheet(
    renderer: LabelRenderer,
    widthDots: Int,
    labelHeightDots: Int?,
    customTemplates: List<CustomTemplate>,
    showBuiltIn: Boolean,
    canSaveCurrent: Boolean,
    onPick: (LabelDesign) -> Unit,
    onImportTemplate: () -> Unit,
    onExportTemplate: (CustomTemplate) -> Unit,
    onExportCurrent: () -> Unit,
    onSaveCurrent: () -> Unit,
    onDeleteTemplate: (CustomTemplate) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            Text(
                text = tr(R.string.print_templates_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Text(
                text = tr(R.string.print_templates_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onImportTemplate,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.print_templates_import), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onExportCurrent,
                    enabled = canSaveCurrent,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.print_templates_export), maxLines = 1)
                }
            }
            OutlinedButton(
                onClick = onSaveCurrent,
                enabled = canSaveCurrent,
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Save,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(tr(R.string.print_templates_save_current))
            }
            if (customTemplates.isNotEmpty()) {
                TemplateSectionTitle(tr(R.string.print_templates_custom))
                customTemplates.forEach { template ->
                    TemplateCard(
                        renderer = renderer,
                        design = template.design,
                        widthDots = widthDots,
                        labelHeightDots = labelHeightDots,
                        title = template.name,
                        onClick = { onPick(template.design) },
                        actions = {
                            IconButton(onClick = { onExportTemplate(template) }) {
                                Icon(
                                    imageVector = Icons.Outlined.Share,
                                    contentDescription = tr(R.string.print_templates_export_one),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onDeleteTemplate(template) }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = tr(R.string.print_templates_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            }
            if (showBuiltIn) {
                TemplateSectionTitle(tr(R.string.print_templates_builtin))
                LabelTemplate.entries.forEach { template ->
                    val design = remember(template, widthDots) {
                        LabelTemplates.build(template, widthDots)
                    }
                    TemplateCard(
                        renderer = renderer,
                        design = design,
                        widthDots = widthDots,
                        labelHeightDots = labelHeightDots,
                        title = tr(template.titleRes),
                        onClick = { onPick(design) },
                    )
                }
            }
        }
    }
}

/** Asks for a name when saving the current label as a user template. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SaveTemplateDialog(
    initialName: String,
    folders: List<LabelFolder> = emptyList(),
    initialFolderId: String = "",
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var folderId by remember(initialFolderId, folders) {
        mutableStateOf(folders.firstOrNull { it.id == initialFolderId }?.id ?: "")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.print_templates_save_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr(R.string.print_templates_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (folders.isNotEmpty()) {
                    Text(
                        text = tr(R.string.print_folder),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = folderId.isEmpty(),
                            onClick = { folderId = "" },
                            label = { Text(tr(R.string.print_folder_none)) },
                        )
                        folders.forEach { folder ->
                            FilterChip(
                                selected = folderId == folder.id,
                                onClick = { folderId = folder.id },
                                label = { Text(folder.name) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onSave(name.trim(), folderId) },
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

/** Unified library: saved labels, user templates and built-in templates with user folders. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LabelLibrarySheet(
    renderer: LabelRenderer,
    widthDots: Int,
    labelHeightDots: Int?,
    savedLabels: List<SavedLabel>,
    customTemplates: List<CustomTemplate>,
    folders: List<LabelFolder>,
    showBuiltIn: Boolean,
    canSaveCurrent: Boolean,
    onOpenLabel: (String) -> Unit,
    onDeleteLabel: (String) -> Unit,
    onNewLabel: () -> Unit,
    onPickTemplate: (LabelDesign) -> Unit,
    onImportTemplate: (folderId: String) -> Unit,
    onExportTemplate: (CustomTemplate) -> Unit,
    onExportCurrent: () -> Unit,
    onSaveLabel: (folderId: String) -> Unit,
    onSaveTemplate: (folderId: String) -> Unit,
    onDeleteTemplate: (CustomTemplate) -> Unit,
    onCreateFolder: (String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var currentFolderId by remember { mutableStateOf("") }
    var showNewFolder by remember { mutableStateOf(false) }
    val currentFolder = folders.firstOrNull { it.id == currentFolderId }
    val rootLabels = savedLabels.filter { label ->
        label.folderId.isBlank() || folders.none { it.id == label.folderId }
    }
    val rootTemplates = customTemplates.filter { template ->
        template.folderId.isBlank() || folders.none { it.id == template.folderId }
    }
    val folderLabels = if (currentFolder == null) {
        emptyList()
    } else {
        savedLabels.filter { it.folderId == currentFolder.id }
    }
    val folderTemplates = if (currentFolder == null) {
        emptyList()
    } else {
        customTemplates.filter { it.folderId == currentFolder.id }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (currentFolder != null) {
                    IconButton(onClick = { currentFolderId = "" }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = tr(R.string.print_library_back),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentFolder?.name ?: tr(R.string.print_library_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = if (currentFolder == null) {
                            tr(R.string.print_library_hint)
                        } else {
                            tr(
                                R.string.print_folder_items,
                                folderLabels.size + folderTemplates.size,
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { showNewFolder = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.print_folder_new), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onNewLabel,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.print_editor_new), maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onImportTemplate(currentFolderId) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileDownload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.print_templates_import), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onExportCurrent,
                    enabled = canSaveCurrent,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.print_templates_export), maxLines = 1)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { onSaveLabel(currentFolderId) },
                    enabled = canSaveCurrent,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.print_library_save_label), maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onSaveTemplate(currentFolderId) },
                    enabled = canSaveCurrent,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.print_library_save_template), maxLines = 1)
                }
            }

            if (currentFolder == null) {
                if (folders.isNotEmpty()) {
                    TemplateSectionTitle(tr(R.string.print_folders))
                    folders.forEach { folder ->
                        val count = savedLabels.count { it.folderId == folder.id } +
                            customTemplates.count { it.folderId == folder.id }
                        FolderCard(
                            name = folder.name,
                            count = count,
                            onClick = { currentFolderId = folder.id },
                            onDelete = { onDeleteFolder(folder.id) },
                        )
                    }
                }
                if (rootLabels.isNotEmpty()) {
                    TemplateSectionTitle(tr(R.string.print_labels_title))
                    rootLabels.forEach { label ->
                        TemplateCard(
                            renderer = renderer,
                            design = label.design,
                            widthDots = widthDots,
                            labelHeightDots = labelHeightDots,
                            title = label.name,
                            onClick = { onOpenLabel(label.id) },
                            actions = {
                                IconButton(onClick = { onDeleteLabel(label.id) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = tr(R.string.print_labels_delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                        )
                    }
                }
                if (rootTemplates.isNotEmpty()) {
                    TemplateSectionTitle(tr(R.string.print_templates_custom))
                    rootTemplates.forEach { template ->
                        TemplateCard(
                            renderer = renderer,
                            design = template.design,
                            widthDots = widthDots,
                            labelHeightDots = labelHeightDots,
                            title = template.name,
                            onClick = { onPickTemplate(template.design) },
                            actions = {
                                IconButton(onClick = { onExportTemplate(template) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Share,
                                        contentDescription = tr(R.string.print_templates_export_one),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onDeleteTemplate(template) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = tr(R.string.print_templates_delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                        )
                    }
                }
                if (showBuiltIn) {
                    TemplateSectionTitle(tr(R.string.print_templates_builtin))
                    LabelTemplate.entries.forEach { template ->
                        val design = remember(template, widthDots) {
                            LabelTemplates.build(template, widthDots)
                        }
                        TemplateCard(
                            renderer = renderer,
                            design = design,
                            widthDots = widthDots,
                            labelHeightDots = labelHeightDots,
                            title = tr(template.titleRes),
                            onClick = { onPickTemplate(design) },
                        )
                    }
                }
            } else {
                if (folderLabels.isEmpty() && folderTemplates.isEmpty()) {
                    Text(
                        text = tr(R.string.print_folder_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                if (folderLabels.isNotEmpty()) {
                    TemplateSectionTitle(tr(R.string.print_labels_title))
                    folderLabels.forEach { label ->
                        TemplateCard(
                            renderer = renderer,
                            design = label.design,
                            widthDots = widthDots,
                            labelHeightDots = labelHeightDots,
                            title = label.name,
                            onClick = { onOpenLabel(label.id) },
                            actions = {
                                IconButton(onClick = { onDeleteLabel(label.id) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = tr(R.string.print_labels_delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                        )
                    }
                }
                if (folderTemplates.isNotEmpty()) {
                    TemplateSectionTitle(tr(R.string.print_templates_custom))
                    folderTemplates.forEach { template ->
                        TemplateCard(
                            renderer = renderer,
                            design = template.design,
                            widthDots = widthDots,
                            labelHeightDots = labelHeightDots,
                            title = template.name,
                            onClick = { onPickTemplate(template.design) },
                            actions = {
                                IconButton(onClick = { onExportTemplate(template) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Share,
                                        contentDescription = tr(R.string.print_templates_export_one),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = { onDeleteTemplate(template) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = tr(R.string.print_templates_delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showNewFolder) {
        NewFolderDialog(
            onDismiss = { showNewFolder = false },
            onCreate = { name ->
                onCreateFolder(name)
                showNewFolder = false
            },
        )
    }
}

@Composable
private fun FolderCard(
    name: String,
    count: Int,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(text = name, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = tr(R.string.print_folder_items, count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = tr(R.string.print_library_delete_folder),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun NewFolderDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.print_folder_new)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(tr(R.string.print_folder_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onCreate(name.trim()) },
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
private fun TemplateSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun TemplateCard(
    renderer: LabelRenderer,
    design: LabelDesign,
    widthDots: Int,
    labelHeightDots: Int?,
    title: String,
    onClick: () -> Unit,
    actions: (@Composable () -> Unit)? = null,
) {
    val layout = remember(design, widthDots, labelHeightDots, renderer) {
        renderer.layoutDesign(design, widthDots, labelHeightDots)
    }
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TemplateThumbnail(
                renderer = renderer,
                design = design,
                layout = layout,
                modifier = Modifier
                    .width(132.dp)
                    .height(88.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = tr(R.string.print_labels_elements, design.elements.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            actions?.invoke()
        }
    }
}

@Composable
private fun TemplateThumbnail(
    renderer: LabelRenderer,
    design: LabelDesign,
    layout: LabelRenderer.DesignLayout,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.extraSmall
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color.White)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(4.dp),
        ) {
            val scale = min(
                size.width / layout.widthDots,
                size.height / layout.heightDots,
            )
            val dx = (size.width - layout.widthDots * scale) / 2f
            val dy = (size.height - layout.heightDots * scale) / 2f
            val native = drawContext.canvas.nativeCanvas
            native.save()
            native.translate(dx, dy)
            native.scale(scale, scale)
            renderer.drawDesign(native, design, layout)
            native.restore()
        }
    }
}
