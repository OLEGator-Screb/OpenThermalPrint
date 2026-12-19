package app.openthermalprint.feature.print

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.openthermalprint.core.data.PluginIds
import app.openthermalprint.core.data.PluginSettingDefinition
import app.openthermalprint.core.data.PluginSettingIds
import app.openthermalprint.core.data.PluginSettingKind
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.tr

/** Print settings contributed by enabled plugins. Each plugin adds its own rows here. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginSettingsSheet(
    definitions: List<PluginSettingDefinition>,
    values: Map<String, String>,
    onChange: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = LocalHaptics.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = tr(R.string.print_plugin_settings),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(vertical = 4.dp),
            )
            Text(
                text = tr(R.string.print_plugin_settings_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            definitions
                .groupBy { it.pluginId }
                .forEach { (pluginId, pluginDefinitions) ->
                    Text(
                        text = pluginTitle(pluginId),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    pluginDefinitions.forEach { definition ->
                        val value = values[definition.id] ?: definition.defaultValue
                        when (definition.kind) {
                            PluginSettingKind.BOOLEAN -> BooleanSettingRow(
                                definition = definition,
                                checked = value != "false",
                                onChange = { on ->
                                    haptics.perform(HapticEvent.Toggle)
                                    onChange(definition.id, on.toString())
                                },
                            )
                            PluginSettingKind.CHOICE -> ChoiceSettingRow(
                                definition = definition,
                                value = value,
                                onChange = { option ->
                                    haptics.perform(HapticEvent.Pick)
                                    onChange(definition.id, option)
                                },
                            )
                            PluginSettingKind.TEXT -> TextSettingRow(
                                definition = definition,
                                value = value,
                                onChange = { text ->
                                    onChange(definition.id, text)
                                },
                            )
                            PluginSettingKind.NUMBER -> NumberSettingRow(
                                definition = definition,
                                value = value,
                                onChange = { number ->
                                    onChange(definition.id, number)
                                },
                            )
                        }
                    }
                }
        }
    }
}

@Composable
private fun BooleanSettingRow(
    definition: PluginSettingDefinition,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = settingTitle(definition.id),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = settingSummary(definition.id),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ChoiceSettingRow(
    definition: PluginSettingDefinition,
    value: String,
    onChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = settingTitle(definition.id),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = settingSummary(definition.id),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            definition.options.forEach { option ->
                FilterChip(
                    selected = value == option,
                    onClick = { onChange(option) },
                    label = { Text("$option%") },
                )
            }
        }
    }
}

@Composable
private fun TextSettingRow(
    definition: PluginSettingDefinition,
    value: String,
    onChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = settingTitle(definition.id),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = settingSummary(definition.id),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
    }
}

@Composable
private fun NumberSettingRow(
    definition: PluginSettingDefinition,
    value: String,
    onChange: (String) -> Unit,
) {
    var text by remember { mutableStateOf(value) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = settingTitle(definition.id),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = settingSummary(definition.id),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = text,
            onValueChange = { input ->
                text = input.filter { it.isDigit() }
                onChange(text)
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }
}

@Composable
private fun pluginTitle(pluginId: String): String = tr(
    when (pluginId) {
        PluginIds.TEMPLATE_PACK -> R.string.print_plugin_template_pack
        else -> R.string.print_plugin_settings
    },
)

@Composable
private fun settingTitle(id: String): String = tr(
    when (id) {
        PluginSettingIds.TEMPLATES_SHOW_BUILTIN -> R.string.print_setting_show_builtin
        else -> R.string.print_plugin_settings
    },
)

@Composable
private fun settingSummary(id: String): String = tr(
    when (id) {
        PluginSettingIds.TEMPLATES_SHOW_BUILTIN -> R.string.print_setting_show_builtin_desc
        else -> R.string.print_plugin_settings_hint
    },
)
