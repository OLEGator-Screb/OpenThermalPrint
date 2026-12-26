package app.openthermalprint.feature.plugins

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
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
import app.openthermalprint.core.data.LabelCatalogSize
import app.openthermalprint.core.data.installedFor
import app.openthermalprint.core.data.previewKey
import app.openthermalprint.core.data.resolvedShape
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.LocalStrings
import app.openthermalprint.core.i18n.resolveWith
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.DOTS_PER_MM
import app.openthermalprint.core.model.ElementKind
import app.openthermalprint.core.model.TextElement
import java.util.Locale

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
    var selectedKind by rememberSaveable { mutableStateOf("") }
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
    val kinds = remember(facets.kinds, items) {
        val declared = facets.kinds
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        if (declared.isNotEmpty()) {
            declared
        } else {
            items.map { it.kind.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
        }
    }
    val defaultKind = remember(kinds) { preferredKindOf(kinds) }
    val activeKind = when {
        kinds.isEmpty() -> ""
        kinds.any { it.equals(selectedKind, ignoreCase = true) } -> selectedKind
        else -> defaultKind
    }
    LaunchedEffect(kinds, selectedKind) {
        if (kinds.isNotEmpty() && kinds.none { it.equals(selectedKind, ignoreCase = true) }) {
            selectedKind = defaultKind
        }
    }

    val kindItems = remember(items, activeKind) {
        if (activeKind.isEmpty()) {
            items
        } else {
            items.filter { it.kind.trim().equals(activeKind, ignoreCase = true) }
        }
    }
    val kindCounts = remember(items) {
        items.groupingBy { it.kind.trim().lowercase() }.eachCount()
    }
    val kindCategories = remember(facets.categories, kindItems) {
        scopedStringValues(facets.categories, kindItems.map { it.category })
    }
    val kindSizes = remember(facets.sizes, kindItems) {
        scopedSizes(facets.sizes, kindItems)
    }
    val kindShapes = remember(facets.shapes, kindItems) {
        scopedStringValues(facets.shapes, kindItems.map { it.resolvedShape() })
    }
    val kindTags = remember(facets.tags, kindItems) {
        scopedStringValues(facets.tags, kindItems.flatMap { it.tags })
    }

    LaunchedEffect(kindCategories) {
        if (selectedCategory.isNotEmpty() &&
            (kindCategories.size <= 1 ||
                kindCategories.none { it.equals(selectedCategory, ignoreCase = true) })
        ) {
            selectedCategory = ""
        }
    }
    LaunchedEffect(kindSizes) {
        if (selectedSizeKey.isNotEmpty() &&
            kindSizes.none { sizeKey(it.widthDots, it.heightDots) == selectedSizeKey }
        ) {
            selectedSizeKey = ""
        }
    }
    LaunchedEffect(kindShapes) {
        if (selectedShape.isNotEmpty() &&
            kindShapes.none { it.equals(selectedShape, ignoreCase = true) }
        ) {
            selectedShape = ""
        }
    }
    LaunchedEffect(kindTags) {
        if (selectedTag.isNotEmpty() &&
            kindTags.none { it.equals(selectedTag, ignoreCase = true) }
        ) {
            selectedTag = ""
        }
    }

    val normalizedQuery = query.trim().lowercase()
    val filtered = kindItems.filter { entry ->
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
    val categoryCounts = remember(kindItems) {
        kindItems.groupingBy { it.category.trim().lowercase() }.eachCount()
    }
    val sizeCounts = remember(kindItems) {
        kindItems.groupingBy { sizeKey(it.widthDots, it.heightDots) }.eachCount()
    }
    val contentScroll = rememberScrollState()
    LaunchedEffect(activeKind) { contentScroll.scrollTo(0) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = tr(R.string.store_labels_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            CatalogRefreshButton(
                label = tr(R.string.store_labels_refresh),
                loading = catalog.loading,
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    viewModel.refreshLabels()
                },
                modifier = Modifier.size(44.dp),
            )
        }
        if (items.isNotEmpty() && kinds.isNotEmpty()) {
            KindSelector(
                kinds = kinds,
                selectedKind = activeKind,
                kindCounts = kindCounts,
                onSelect = { kind ->
                    if (!kind.equals(activeKind, ignoreCase = true)) {
                        haptics.perform(HapticEvent.Pick)
                        selectedKind = kind
                    }
                },
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(contentScroll)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val labelError = catalog.error
            if (labelError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = tr(R.string.store_labels_error, labelError),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            if (items.isEmpty() && catalog.loading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = tr(R.string.store_labels_loading),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (items.isEmpty() && !catalog.loading) {
                EmptyStateSurface(
                    icon = Icons.Outlined.Inbox,
                    text = tr(R.string.store_labels_empty),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            if (items.isNotEmpty()) {
                if (kindItems.isEmpty()) {
                    EmptyStateSurface(
                        icon = Icons.Outlined.Inbox,
                        text = tr(R.string.store_labels_kind_empty),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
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
                    }
                    if (kindCategories.size > 1) {
                        FilterChipRow {
                            GalleryFilterChip(
                                selected = selectedCategory.isEmpty(),
                                label = countLabel(
                                    tr(R.string.store_labels_filter_all_categories),
                                    kindItems.size,
                                ),
                                onClick = {
                                    haptics.perform(HapticEvent.Pick)
                                    selectedCategory = ""
                                },
                            )
                            kindCategories.forEach { category ->
                                GalleryFilterChip(
                                    selected = selectedCategory.equals(category, ignoreCase = true),
                                    label = countLabel(
                                        category,
                                        categoryCounts[category.trim().lowercase()] ?: 0,
                                    ),
                                    onClick = {
                                        haptics.perform(HapticEvent.Pick)
                                        selectedCategory = category
                                    },
                                )
                            }
                        }
                    }
                    if (kindSizes.isNotEmpty()) {
                        FilterChipRow {
                            GalleryFilterChip(
                                selected = selectedSizeKey.isEmpty(),
                                label = countLabel(
                                    tr(R.string.store_labels_filter_all_sizes),
                                    kindItems.size,
                                ),
                                onClick = {
                                    haptics.perform(HapticEvent.Pick)
                                    selectedSizeKey = ""
                                },
                            )
                            kindSizes.forEach { size ->
                                val key = sizeKey(size.widthDots, size.heightDots)
                                GalleryFilterChip(
                                    selected = selectedSizeKey == key,
                                    label = countLabel(
                                        sizeChipLabel(size.widthDots, size.heightDots),
                                        sizeCounts[key] ?: 0,
                                    ),
                                    onClick = {
                                        haptics.perform(HapticEvent.Pick)
                                        selectedSizeKey = key
                                    },
                                )
                            }
                        }
                    }
                    if (kindShapes.isNotEmpty() || kindTags.isNotEmpty()) {
                        FilterChipRow {
                            if (kindShapes.isNotEmpty()) {
                                MaterialSearchableFilter(
                                    title = tr(R.string.store_labels_filter_shape),
                                    options = listOf(
                                        FilterOption("", tr(R.string.store_labels_filter_all_shapes)),
                                    ) + kindShapes.map { FilterOption(it, it) },
                                    selectedKey = selectedShape,
                                    onSelect = {
                                        haptics.perform(HapticEvent.Pick)
                                        selectedShape = it
                                    },
                                )
                            }
                            if (kindTags.isNotEmpty()) {
                                MaterialSearchableFilter(
                                    title = tr(R.string.store_labels_filter_tag),
                                    options = listOf(
                                        FilterOption("", tr(R.string.store_labels_filter_all_tags)),
                                    ) + kindTags.map { FilterOption(it, it) },
                                    selectedKey = selectedTag,
                                    onSelect = {
                                        haptics.perform(HapticEvent.Pick)
                                        selectedTag = it
                                    },
                                )
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        EmptyStateSurface(
                            icon = Icons.Outlined.SearchOff,
                            text = tr(R.string.store_labels_no_results),
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    } else {
                        val gridEntries = if (twoColumns) filtered.chunked(2) else filtered.map { listOf(it) }
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            gridEntries.forEach { rowEntries ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    rowEntries.forEach { entry ->
                                        val installedRecord = installedLabels.installedFor(entry)
                                        val upToDate = installedRecord != null &&
                                            CatalogFormat.compareVersions(
                                                installedRecord.version,
                                                entry.version,
                                            ) >= 0
                                        val supported = CatalogFormat.isAppVersionSupported(
                                            appVersion,
                                            entry.minAppVersion,
                                        )
                                        key(entry.id) {
                                            LabelStoreCard(
                                                entry = entry,
                                                preview = previews[entry.previewKey()],
                                                installed = installedRecord,
                                                upToDate = upToDate,
                                                busy = catalog.busyId == entry.id,
                                                adding = catalog.addingId == entry.id,
                                                enabled = !anyBusy && supported,
                                                supported = supported,
                                                compact = twoColumns,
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
                                    }
                                    if (twoColumns && rowEntries.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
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
                modifier = Modifier.padding(horizontal = 16.dp),
            )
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

@Composable
private fun KindSelector(
    kinds: List<String>,
    selectedKind: String,
    kindCounts: Map<String, Int>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (kinds.size <= 4) {
        SingleChoiceSegmentedButtonRow(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            kinds.forEachIndexed { index, kind ->
                val count = kindCounts[kind.trim().lowercase()] ?: 0
                SegmentedButton(
                    selected = kind.equals(selectedKind, ignoreCase = true),
                    onClick = { onSelect(kind) },
                    shape = SegmentedButtonDefaults.itemShape(index, kinds.size),
                    icon = {},
                    label = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = kindLabel(kind),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = "($count)",
                                style = MaterialTheme.typography.labelSmall,
                                color = LocalContentColor.current.copy(alpha = 0.72f),
                                maxLines = 1,
                            )
                        }
                    },
                )
            }
        }
    } else {
        FilterChipRow(modifier = modifier) {
            kinds.forEach { kind ->
                val count = kindCounts[kind.trim().lowercase()] ?: 0
                GalleryFilterChip(
                    selected = kind.equals(selectedKind, ignoreCase = true),
                    label = countLabel(kindLabel(kind), count),
                    onClick = { onSelect(kind) },
                )
            }
        }
    }
}

@Composable
private fun kindLabel(kind: String): String = when (kind.trim().lowercase()) {
    "labels" -> tr(R.string.store_labels_kind_labels)
    "borders" -> tr(R.string.store_labels_kind_borders)
    "shapes" -> tr(R.string.store_labels_kind_shapes)
    "icons" -> tr(R.string.store_labels_kind_icons)
    else -> kind
}

private fun preferredKindOf(kinds: List<String>): String =
    kinds.firstOrNull { it.equals("Labels", ignoreCase = true) } ?: kinds.firstOrNull().orEmpty()

/** Keeps the declared facet order for values present in one kind, then appends new values. */
private fun scopedStringValues(
    declared: List<String>,
    presentValues: List<String>,
): List<String> {
    val present = presentValues
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }
    if (present.isEmpty()) return emptyList()
    val presentKeys = present.mapTo(HashSet()) { it.lowercase() }
    val seen = HashSet<String>()
    val result = ArrayList<String>()
    (declared.map { it.trim() } + present.sortedBy { it.lowercase() }).forEach { value ->
        if (value.isNotEmpty() && value.lowercase() in presentKeys && seen.add(value.lowercase())) {
            result += value
        }
    }
    return result
}

/** Keeps declared size order for sizes present in one kind, then appends derived sizes. */
private fun scopedSizes(
    declared: List<LabelCatalogSize>,
    kindItems: List<LabelCatalogEntry>,
): List<LabelCatalogSize> {
    val presentKeys = kindItems.mapTo(HashSet()) { sizeKey(it.widthDots, it.heightDots) }
    if (presentKeys.isEmpty()) return emptyList()
    val seen = HashSet<String>()
    val result = ArrayList<LabelCatalogSize>()
    declared.forEach { size ->
        val key = sizeKey(size.widthDots, size.heightDots)
        if (key in presentKeys && seen.add(key)) result += size.copy(label = size.label.trim())
    }
    kindItems
        .map { LabelCatalogSize(it.widthDots, it.heightDots) }
        .distinctBy { sizeKey(it.widthDots, it.heightDots) }
        .sortedWith(
            compareBy(
                { it.widthDots <= 0 || it.heightDots <= 0 },
                { it.widthDots },
                { it.heightDots },
            ),
        )
        .forEach { size ->
            val key = sizeKey(size.widthDots, size.heightDots)
            if (seen.add(key)) result += size
        }
    return result
}

@Composable
private fun EmptyStateSurface(
    icon: ImageVector,
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun FilterChipRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun GalleryFilterChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        shape = RoundedCornerShape(50),
        modifier = modifier,
    )
}

private fun countLabel(label: String, count: Int): String = "$label ($count)"

@Composable
private fun sizeChipLabel(widthDots: Int, heightDots: Int): String =
    sizeTextMm(widthDots, heightDots) ?: tr(R.string.store_labels_size_unknown)

@Composable
private fun sizeTextMm(widthDots: Int, heightDots: Int): String? {
    if (widthDots <= 0 || heightDots <= 0) return null
    return tr(
        R.string.store_labels_size_mm,
        mmText(widthDots),
        mmText(heightDots),
    )
}

private fun mmText(dots: Int): String =
    if (dots % DOTS_PER_MM == 0) {
        (dots / DOTS_PER_MM).toString()
    } else {
        String.format(Locale.getDefault(), "%.1f", dots.toFloat() / DOTS_PER_MM)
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
    compact: Boolean,
    onInstall: () -> Unit,
    onAddToEditor: () -> Unit,
    onOpenParts: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) {
        if (!enabled) menuExpanded = false
    }
    val showInstall = !upToDate && !busy
    val primaryIsAddLabel = !showInstall
    val imageBitmap = remember(preview) { preview?.asImageBitmap() }

    ElevatedCard(
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(if (compact) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(if (compact) 4f / 3f else 2f),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(if (compact) 8.dp else 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (imageBitmap != null) {
                            Image(
                                bitmap = imageBitmap,
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.size(if (compact) 28.dp else 36.dp),
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (adding && !primaryIsAddLabel) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            }
                        }
                    } else {
                        FilledTonalIconButton(
                            onClick = { menuExpanded = true },
                            enabled = enabled && !adding,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MoreVert,
                                contentDescription = tr(R.string.store_labels_more_actions),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            if (!primaryIsAddLabel) {
                                DropdownMenuItem(
                                    text = { Text(tr(R.string.store_labels_add_editor)) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Add,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        onAddToEditor()
                                    },
                                    enabled = enabled && !adding,
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(tr(R.string.store_labels_add_parts)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Outlined.Widgets,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onOpenParts()
                                },
                                enabled = enabled,
                            )
                        }
                    }
                }
            }
            Text(
                text = entry.name,
                style = if (compact) {
                    MaterialTheme.typography.titleSmall
                } else {
                    MaterialTheme.typography.titleMedium
                },
                color = MaterialTheme.colorScheme.onSurface,
                minLines = if (compact) 2 else 1,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val sizeText = sizeTextMm(entry.widthDots, entry.heightDots)
            if (sizeText != null) {
                Text(
                    text = sizeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!supported && entry.minAppVersion.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = tr(R.string.plugins_catalog_requires_app, entry.minAppVersion),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            when {
                upToDate -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = tr(R.string.store_labels_installed) +
                            " · v${installed?.version.orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                busy -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = tr(R.string.store_labels_installing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Button(
                onClick = if (primaryIsAddLabel) onAddToEditor else onInstall,
                enabled = if (primaryIsAddLabel) enabled && !adding else enabled,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (primaryIsAddLabel) {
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    val isUpdate = installed != null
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
                        text = tr(
                            if (isUpdate) {
                                R.string.store_labels_update
                            } else {
                                R.string.store_labels_install
                            },
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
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
