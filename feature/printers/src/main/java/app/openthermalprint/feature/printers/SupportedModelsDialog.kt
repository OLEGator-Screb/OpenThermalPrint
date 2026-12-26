package app.openthermalprint.feature.printers

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.DOTS_PER_MM
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.core.model.PrinterManufacturer
import app.openthermalprint.core.model.PrinterModel
import app.openthermalprint.core.model.PrinterModels

private data class SearchEntry(val model: PrinterModel, val haystack: String)

private sealed interface PickerItem {
    data class Header(val manufacturer: PrinterManufacturer, val count: Int) : PickerItem
    data class Entry(val model: PrinterModel) : PickerItem
}

/**
 * Catalog of the printer families the app ships drivers for, grouped by manufacturer like a
 * slicer's printer manager. Selecting a model feeds it into the "add printer" flow.
 */
@Composable
fun SupportedModelsDialog(
    selectedDriver: String? = null,
    extraModels: List<PrinterModel> = emptyList(),
    initialManufacturer: PrinterManufacturer? = null,
    onDismiss: () -> Unit,
    onSelect: (PrinterModel) -> Unit,
) {
    val availableGroups = remember(extraModels) {
        PrinterManufacturer.entries.mapNotNull { manufacturer ->
            val models = if (manufacturer == PrinterManufacturer.PLUGIN) {
                extraModels
            } else {
                PrinterModels.models(manufacturer)
            }
            if (models.isEmpty()) null else manufacturer to models
        }
    }
    var query by remember { mutableStateOf("") }
    var manufacturerFilter by remember(initialManufacturer, availableGroups) {
        mutableStateOf(
            initialManufacturer?.takeIf { candidate ->
                availableGroups.any { it.first == candidate }
            },
        )
    }
    val manufacturerLabels = availableGroups.associate { (manufacturer, _) ->
        manufacturer to manufacturerLabel(manufacturer)
    }
    val searchIndex = remember(availableGroups, manufacturerLabels) {
        availableGroups.associate { (manufacturer, models) ->
            manufacturer to models.map { model ->
                val spec = Drivers.builtinSpec(model.driverId)
                val haystack = buildString {
                    append(model.name).append(' ')
                    append(manufacturerLabels[manufacturer].orEmpty()).append(' ')
                    append(manufacturer.name).append(' ')
                    append(protocolName(model.driverId)).append(' ')
                    append(model.driverId).append(' ')
                    spec?.let { profile ->
                        append(profile.displayName).append(' ')
                        append(profile.modelKey).append(' ')
                        append(profile.variant).append(' ')
                        append(profile.family.name).append(' ')
                        profile.aliases.forEach { alias -> append(alias).append(' ') }
                    }
                }.lowercase()
                SearchEntry(model, haystack)
            }
        }
    }
    val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val visibleGroups = availableGroups.mapNotNull { (manufacturer, models) ->
        if (manufacturerFilter != null && manufacturerFilter != manufacturer) {
            return@mapNotNull null
        }
        val matched = if (tokens.isEmpty()) {
            models
        } else {
            searchIndex[manufacturer].orEmpty()
                .filter { entry -> tokens.all { entry.haystack.contains(it) } }
                .map { it.model }
        }
        if (matched.isEmpty()) null else manufacturer to matched
    }
    val listItems = buildList {
        visibleGroups.forEach { (manufacturer, models) ->
            if (manufacturerFilter == null) {
                add(PickerItem.Header(manufacturer, models.size))
            }
            models.forEach { add(PickerItem.Entry(it)) }
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        val selectedIndex = listItems.indexOfFirst {
            it is PickerItem.Entry && it.model.driverId == selectedDriver
        }
        if (selectedIndex > 0) listState.scrollToItem(selectedIndex - 1)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 640.dp),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr(R.string.printers_models_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = tr(R.string.printers_models_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = tr(R.string.printers_cancel))
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    placeholder = { Text(tr(R.string.printers_models_search)) },
                    leadingIcon = {
                        Icon(Icons.Outlined.Search, contentDescription = null)
                    },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = tr(R.string.printers_models_clear_search),
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = manufacturerFilter == null,
                        onClick = { manufacturerFilter = null },
                        label = {
                            Text(
                                "${tr(R.string.printers_models_all)} (${availableGroups.sumOf { it.second.size }})",
                            )
                        },
                    )
                    availableGroups.forEach { (manufacturer, models) ->
                        FilterChip(
                            selected = manufacturerFilter == manufacturer,
                            onClick = {
                                manufacturerFilter = if (manufacturerFilter == manufacturer) {
                                    null
                                } else {
                                    manufacturer
                                }
                            },
                            label = {
                                Text("${manufacturerLabels[manufacturer]} (${models.size})")
                            },
                        )
                    }
                }
                HorizontalDivider()
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f, fill = false),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (listItems.isEmpty()) {
                        item(key = "empty-state") {
                            EmptySearchState(
                                query = query,
                                hasFilter = manufacturerFilter != null,
                                onReset = {
                                    query = ""
                                    manufacturerFilter = null
                                },
                            )
                        }
                    } else {
                        items(
                            items = listItems,
                            key = { item ->
                                when (item) {
                                    is PickerItem.Header -> "header-${item.manufacturer.name}"
                                    is PickerItem.Entry -> item.model.driverId + item.model.name
                                }
                            },
                        ) { item ->
                            when (item) {
                                is PickerItem.Header -> GroupHeader(
                                    text = manufacturerLabels[item.manufacturer]
                                        ?: manufacturerLabel(item.manufacturer),
                                    count = item.count,
                                )
                                is PickerItem.Entry -> ModelRow(
                                    model = item.model,
                                    selected = item.model.driverId == selectedDriver,
                                    onClick = { onSelect(item.model) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupHeader(text: String, count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptySearchState(
    query: String,
    hasFilter: Boolean,
    onReset: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(36.dp),
        )
        Text(
            text = if (query.isBlank()) {
                tr(R.string.printers_models_empty)
            } else {
                tr(R.string.printers_models_no_results, query.trim())
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (query.isNotBlank() || hasFilter) {
            TextButton(onClick = onReset) {
                Text(tr(R.string.printers_models_reset))
            }
        }
    }
}

/** Small pill showing whether a model has been verified on real hardware. */
@Composable
internal fun ModelTestStatusBadge(driverId: String, modifier: Modifier = Modifier) {
    val tested = Drivers.isModelTested(driverId)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (tested) Color(0xFFD9F2DF) else Color(0xFFF9DEDC))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(
            text = tr(
                if (tested) {
                    R.string.printers_model_tested
                } else {
                    R.string.printers_model_untested
                },
            ),
            style = MaterialTheme.typography.labelSmall,
            color = if (tested) Color(0xFF1E6B34) else Color(0xFF9B2C2C),
        )
    }
}

@Composable
private fun ModelRow(model: PrinterModel, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    Color.Transparent
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 84.dp, height = 62.dp)
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            PrinterThumbnail(model)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = model.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = tr(
                    R.string.printers_model_subtitle,
                    Drivers.paperWidthDots(model.driverId) / DOTS_PER_MM,
                    protocolLabel(model.driverId),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ModelTestStatusBadge(
                driverId = model.driverId,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Icon(
            imageVector = if (selected) Icons.Outlined.Check else Icons.Outlined.Add,
            contentDescription = if (selected) {
                tr(R.string.printers_selected_model)
            } else {
                tr(R.string.printers_add)
            },
            tint = if (selected) {
                MaterialTheme.colorScheme.onSecondaryContainer
            } else {
                MaterialTheme.colorScheme.primary
            },
        )
    }
}
