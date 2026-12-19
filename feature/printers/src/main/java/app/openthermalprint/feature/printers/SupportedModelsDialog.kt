package app.openthermalprint.feature.printers

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.DOTS_PER_MM
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.core.model.PrinterManufacturer
import app.openthermalprint.core.model.PrinterModel
import app.openthermalprint.core.model.PrinterModels

/**
 * Catalog of the printer families the app ships drivers for, grouped by manufacturer like a
 * slicer's printer manager. Selecting a model feeds it into the "add printer" flow.
 */
@Composable
fun SupportedModelsDialog(
    selectedDriver: String? = null,
    extraModels: List<PrinterModel> = emptyList(),
    onDismiss: () -> Unit,
    onSelect: (PrinterModel) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 620.dp),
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
                HorizontalDivider()
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    PrinterManufacturer.entries.forEach { manufacturer ->
                        val models = if (manufacturer == PrinterManufacturer.PLUGIN) {
                            extraModels
                        } else {
                            PrinterModels.models(manufacturer)
                        }
                        if (models.isEmpty()) return@forEach
                        item(key = "header-${manufacturer.name}") {
                            Text(
                                text = manufacturerLabel(manufacturer),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp),
                            )
                        }
                        items(models, key = { it.driverId }) { model ->
                            ModelRow(
                                model = model,
                                selected = model.driverId == selectedDriver,
                                onClick = { onSelect(model) },
                            )
                        }
                    }
                }
            }
        }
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
            )
            Text(
                text = tr(
                    R.string.printers_model_subtitle,
                    Drivers.paperWidthDots(model.driverId) / DOTS_PER_MM,
                    protocolLabel(model.driverId),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = tr(R.string.printers_add),
            tint = MaterialTheme.colorScheme.primary,
        )
    }
}
