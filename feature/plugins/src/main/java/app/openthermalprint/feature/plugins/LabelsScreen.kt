package app.openthermalprint.feature.plugins

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.openthermalprint.core.data.CatalogFormat
import app.openthermalprint.core.data.CatalogLinks
import app.openthermalprint.core.data.InstalledCatalogLabel
import app.openthermalprint.core.data.LabelCatalogEntry
import app.openthermalprint.core.data.installedFor
import app.openthermalprint.core.data.previewKey
import app.openthermalprint.core.data.resolvedShape
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.LocalStrings
import app.openthermalprint.core.i18n.resolveWith
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.ElementKind
import app.openthermalprint.core.model.TextElement

/** Labels tab: searchable, filterable catalog of ready-made label templates. */
@Composable
fun LabelsScreen(
    modifier: Modifier = Modifier,
    viewModel: LabelsViewModel = hiltViewModel(),
) {
    val haptics = LocalHaptics.current
    val context = LocalContext.current
    val strings = LocalStrings.current
    val resources = context.resources
    val catalog by viewModel.labelCatalog.collectAsStateWithLifecycle()
    val previews by viewModel.previews.collectAsStateWithLifecycle()
    val installedLabels by viewModel.installedLabels.collectAsStateWithLifecycle()
    val partPicker by viewModel.partPicker.collectAsStateWithLifecycle()
    val urls by viewModel.urls.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf("") }
    var selectedSizeKey by rememberSaveable { mutableStateOf("") }
    var selectedShape by rememberSaveable { mutableStateOf("") }
    var selectedTag by rememberSaveable { mutableStateOf("") }
    var twoColumns by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(message) {
        val current = message ?: return@LaunchedEffect
        Toast.makeText(context, current.resolveWith(resources, strings), Toast.LENGTH_LONG).show()
        viewModel.clearMessage()
    }
    LaunchedEffect(urls.labelsBaseUrls) { viewModel.refreshLabels() }

    val items = catalog.items
    val facets = catalog.facets
    val categories = facets.categories
    val sizes = facets.sizes
    val shapes = facets.shapes
    val tags = facets.tags

    LaunchedEffect(categories) {
        if (selectedCategory.isNotEmpty() && selectedCategory !in categories) selectedCategory = ""
    }
    LaunchedEffect(sizes) {
        if (selectedSizeKey.isNotEmpty() &&
            sizes.none { sizeKey(it.widthDots, it.heightDots) == selectedSizeKey }
        ) {
            selectedSizeKey = ""
        }
    }
    LaunchedEffect(shapes) {
        if (selectedShape.isNotEmpty() && selectedShape !in shapes) selectedShape = ""
    }
    LaunchedEffect(tags) {
        if (selectedTag.isNotEmpty() && selectedTag !in tags) selectedTag = ""
    }

    val normalizedQuery = query.trim().lowercase()
    val filtered = items.filter { entry ->
        (normalizedQuery.isEmpty() || entry.name.lowercase().contains(normalizedQuery)) &&
            (selectedCategory.isEmpty() || entry.category.equals(selectedCategory, ignoreCase = true)) &&
            (selectedSizeKey.isEmpty() ||
                sizeKey(entry.widthDots, entry.heightDots) == selectedSizeKey) &&
            (selectedShape.isEmpty() ||
                entry.resolvedShape().equals(selectedShape, ignoreCase = true)) &&
            (selectedTag.isEmpty() ||
                entry.tags.any { it.equals(selectedTag, ignoreCase = true) })
    }
    val anyBusy = catalog.busyId != null || catalog.addingId != null
    val appVersion = viewModel.appVersionName()
    val sizeOptions = sizes.map { size ->
        val hasDots = size.widthDots > 0 && size.heightDots > 0
        val dots = if (hasDots) {
            tr(R.string.store_labels_size_value, size.widthDots, size.heightDots)
        } else {
            tr(R.string.store_labels_size_unknown)
        }
        val label = if (hasDots && size.label.isNotBlank()) {
            "${size.label} · $dots"
        } else {
            dots
        }
        FilterOption(
            key = sizeKey(size.widthDots, size.heightDots),
            label = label,
            shortLabel = if (hasDots && size.label.isNotBlank()) {
                size.label
            } else {
                dots
            },
            searchText = "${size.widthDots} ${size.heightDots} ${size.label} $dots",
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = tr(R.string.store_labels_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CommunityBanner(
            message = tr(R.string.community_labels_message),
            primaryLabel = tr(R.string.community_submit_label),
            onPrimary = {
                haptics.perform(HapticEvent.Pick)
                openCatalogUrl(context, CatalogLinks.LABEL_SUBMISSION_FORM)
            },
            githubLabel = tr(R.string.community_open_github),
            onGitHub = {
                haptics.perform(HapticEvent.Pick)
                openCatalogUrl(context, CatalogLinks.LABELS_REPOSITORY)
            },
        )
        val labelError = catalog.error
        if (labelError != null) {
            Text(
                text = tr(R.string.store_labels_error, labelError),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (items.isEmpty() && !catalog.loading) {
            Text(
                text = tr(R.string.store_labels_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (items.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(tr(R.string.store_labels_search)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                        )
                    },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = Icons.Outlined.Clear,
                                    contentDescription = tr(R.string.store_labels_clear_search),
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(50),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier.weight(1f),
                )
                FilledTonalIconButton(
                    onClick = {
                        haptics.perform(HapticEvent.Pick)
                        twoColumns = !twoColumns
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (twoColumns) {
                            Icons.Outlined.ViewAgenda
                        } else {
                            Icons.Outlined.GridView
                        },
                        contentDescription = tr(
                            if (twoColumns) {
                                R.string.store_labels_layout_one
                            } else {
                                R.string.store_labels_layout_two
                            },
                        ),
                    )
                }
                CatalogRefreshButton(
                    label = tr(R.string.store_labels_refresh),
                    loading = catalog.loading,
                    onClick = {
                        haptics.perform(HapticEvent.Pick)
                        viewModel.refreshLabels()
                    },
                    modifier = Modifier.size(48.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (categories.isNotEmpty()) {
                    MaterialSearchableFilter(
                        title = tr(R.string.store_labels_filter_category),
                        options = listOf(
                            FilterOption("", tr(R.string.store_labels_filter_all_categories)),
                        ) + categories.map { FilterOption(it, it) },
                        selectedKey = selectedCategory,
                        onSelect = {
                            haptics.perform(HapticEvent.Pick)
                            selectedCategory = it
                        },
                    )
                }
                if (sizeOptions.isNotEmpty()) {
                    MaterialSearchableFilter(
                        title = tr(R.string.store_labels_filter_size),
                        options = listOf(
                            FilterOption("", tr(R.string.store_labels_filter_all_sizes)),
                        ) + sizeOptions,
                        selectedKey = selectedSizeKey,
                        onSelect = {
                            haptics.perform(HapticEvent.Pick)
                            selectedSizeKey = it
                        },
                    )
                }
                if (shapes.isNotEmpty()) {
                    MaterialSearchableFilter(
                        title = tr(R.string.store_labels_filter_shape),
                        options = listOf(
                            FilterOption("", tr(R.string.store_labels_filter_all_shapes)),
                        ) + shapes.map { FilterOption(it, it) },
                        selectedKey = selectedShape,
                        onSelect = {
                            haptics.perform(HapticEvent.Pick)
                            selectedShape = it
                        },
                    )
                }
                if (tags.isNotEmpty()) {
                    MaterialSearchableFilter(
                        title = tr(R.string.store_labels_filter_tag),
                        options = listOf(
                            FilterOption("", tr(R.string.store_labels_filter_all_tags)),
                        ) + tags.map { FilterOption(it, it) },
                        selectedKey = selectedTag,
                        onSelect = {
                            haptics.perform(HapticEvent.Pick)
                            selectedTag = it
                        },
                    )
                }
            }
            if (filtered.isEmpty()) {
                Text(
                    text = tr(R.string.store_labels_no_results),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val gridEntries = if (twoColumns) filtered.chunked(2) else filtered.map { listOf(it) }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            gridEntries.forEach { rowEntries ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    rowEntries.forEach { entry ->
                        val installedRecord = installedLabels.installedFor(entry)
                        val upToDate = installedRecord != null &&
                            CatalogFormat.compareVersions(installedRecord.version, entry.version) >= 0
                        val supported = CatalogFormat.isAppVersionSupported(
                            appVersion,
                            entry.minAppVersion,
                        )
                        LabelStoreCard(
                            entry = entry,
                            preview = previews[entry.previewKey()],
                            installed = installedRecord,
                            upToDate = upToDate,
                            busy = catalog.busyId == entry.id,
                            adding = catalog.addingId == entry.id,
                            enabled = !anyBusy && supported,
                            supported = supported,
                            onInstall = {
                                haptics.perform(HapticEvent.Pick)
                                viewModel.installLabel(entry)
                            },
                            onAddToEditor = {
                                haptics.perform(HapticEvent.Pick)
                                viewModel.addLabelToEditor(entry)
                            },
                            onOpenParts = {
                                haptics.perform(HapticEvent.Pick)
                                viewModel.openPartPicker(entry)
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (twoColumns && rowEntries.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    val picker = partPicker
    if (picker != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissPartPicker,
            title = { Text(tr(R.string.store_labels_parts_title)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = picker.entry.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    when {
                        picker.loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = tr(R.string.store_labels_parts_loading),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        picker.error != null -> Text(
                            text = tr(R.string.store_labels_parts_error, picker.error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        picker.elements.isEmpty() -> Text(
                            text = tr(R.string.store_labels_parts_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> {
                            Text(
                                text = tr(R.string.store_labels_parts_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            picker.elements.forEachIndexed { index, element ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = partTitle(element, index),
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        val summary = partSummary(element)
                                        if (summary.isNotBlank()) {
                                            Text(
                                                text = summary,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    TextButton(
                                        onClick = {
                                            haptics.perform(HapticEvent.Pick)
                                            viewModel.addPartToEditor(element)
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Add,
                                            contentDescription = null,
                                            modifier = Modifier.size(ButtonDefaults.IconSize),
                                        )
                                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                        Text(tr(R.string.store_labels_part_add))
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (picker.error != null) {
                    TextButton(onClick = { viewModel.openPartPicker(picker.entry) }) {
                        Text(tr(R.string.store_labels_parts_retry))
                    }
                } else {
                    TextButton(onClick = viewModel::dismissPartPicker) {
                        Text(tr(R.string.store_labels_parts_close))
                    }
                }
            },
            dismissButton = {
                if (picker.error != null) {
                    TextButton(onClick = viewModel::dismissPartPicker) {
                        Text(tr(R.string.store_labels_parts_close))
                    }
                }
            },
        )
    }
}

private data class FilterOption(
    val key: String,
    val label: String,
    val shortLabel: String = label,
    val searchText: String = label,
)

@Composable
private fun MaterialSearchableFilter(
    title: String,
    options: List<FilterOption>,
    selectedKey: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    val selected = options.firstOrNull { it.key == selectedKey } ?: options.firstOrNull()
    val active = selectedKey.isNotEmpty()
    val query = search.trim()
    val filteredOptions = if (query.isEmpty()) {
        options
    } else {
        options.filter { option ->
            option.label.contains(query, ignoreCase = true) ||
                option.shortLabel.contains(query, ignoreCase = true) ||
                option.key.contains(query, ignoreCase = true) ||
                option.searchText.contains(query, ignoreCase = true)
        }
    }
    Box(modifier = modifier) {
        Surface(
            onClick = {
                expanded = true
                search = ""
            },
            shape = RoundedCornerShape(50),
            color = if (active) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
            contentColor = if (active) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            border = BorderStroke(
                1.dp,
                if (active) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
            ),
            modifier = Modifier.height(32.dp),
        ) {
            Row(
                modifier = Modifier.padding(
                    start = if (active) 8.dp else 10.dp,
                    end = 4.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (active) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                }
                Text(
                    text = if (active) selected?.shortLabel ?: title else title,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = Icons.Outlined.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier
                .widthIn(min = 260.dp, max = 320.dp)
                .heightIn(max = 360.dp),
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                placeholder = { Text(tr(R.string.store_labels_filter_search)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = if (search.isNotEmpty()) {
                    {
                        IconButton(onClick = { search = "" }) {
                            Icon(
                                imageVector = Icons.Outlined.Clear,
                                contentDescription = tr(R.string.store_labels_clear_search),
                            )
                        }
                    }
                } else {
                    null
                },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
            if (filteredOptions.isEmpty()) {
                DropdownMenuItem(
                    text = { Text(tr(R.string.store_labels_filter_no_matches)) },
                    onClick = {},
                    enabled = false,
                )
            }
            filteredOptions.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option.label,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = {
                        onSelect(option.key)
                        expanded = false
                    },
                    leadingIcon = {
                        if (option.key == selectedKey) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                            )
                        } else {
                            Spacer(Modifier.size(24.dp))
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun LabelStoreCard(
    entry: LabelCatalogEntry,
    preview: Bitmap?,
    installed: InstalledCatalogLabel?,
    upToDate: Boolean,
    busy: Boolean,
    adding: Boolean,
    enabled: Boolean,
    supported: Boolean,
    onInstall: () -> Unit,
    onAddToEditor: () -> Unit,
    onOpenParts: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CatalogPreview(
                bitmap = preview,
                ratio = labelAspectRatio(entry, preview),
            )
            Text(
                text = entry.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            val sizeText = if (entry.widthDots > 0 && entry.heightDots > 0) {
                tr(R.string.store_labels_size_value, entry.widthDots, entry.heightDots)
            } else {
                ""
            }
            if (sizeText.isNotBlank()) {
                Text(
                    text = sizeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (!supported && entry.minAppVersion.isNotBlank()) {
                Text(
                    text = tr(R.string.plugins_catalog_requires_app, entry.minAppVersion),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            when {
                upToDate -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = tr(R.string.store_labels_installed) +
                            " · v${installed?.version.orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                busy -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr(R.string.store_labels_installing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!upToDate && !busy) {
                    val isUpdate = installed != null
                    Button(
                        onClick = onInstall,
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = if (isUpdate) {
                                Icons.Outlined.Refresh
                            } else {
                                Icons.Outlined.CloudDownload
                            },
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                        )
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(
                            tr(
                                if (isUpdate) {
                                    R.string.store_labels_update
                                } else {
                                    R.string.store_labels_install
                                },
                            ),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                OutlinedButton(
                    onClick = onAddToEditor,
                    enabled = enabled && !adding,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (adding) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                        )
                    }
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(
                        text = tr(R.string.store_labels_add_editor),
                        textAlign = TextAlign.Center,
                    )
                }
                OutlinedButton(
                    onClick = onOpenParts,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(
                        text = tr(R.string.store_labels_add_parts),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

private fun labelAspectRatio(entry: LabelCatalogEntry, preview: Bitmap?): Float = when {
    entry.widthDots > 0 && entry.heightDots > 0 ->
        entry.widthDots.toFloat() / entry.heightDots.toFloat()
    preview != null && preview.height > 0 -> preview.width.toFloat() / preview.height.toFloat()
    else -> 384f / 224f
}

private fun sizeKey(widthDots: Int, heightDots: Int): String = "$widthDots:$heightDots"

@Composable
private fun partTitle(element: TextElement, index: Int): String {
    val kind = when (element.kind) {
        ElementKind.TEXT -> tr(R.string.store_labels_part_kind_text)
        ElementKind.QR -> tr(R.string.store_labels_part_kind_qr)
        ElementKind.BARCODE -> tr(R.string.store_labels_part_kind_barcode)
        ElementKind.IMAGE -> tr(R.string.store_labels_part_kind_image)
    }
    return "$kind ${index + 1}"
}

private fun partSummary(element: TextElement): String = when (element.kind) {
    ElementKind.IMAGE -> element.imagePath.substringAfterLast('/')
    else -> element.text.replace('\n', ' ').trim().take(72)
}
