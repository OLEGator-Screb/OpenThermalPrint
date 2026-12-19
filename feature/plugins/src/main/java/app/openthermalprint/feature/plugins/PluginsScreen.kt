package app.openthermalprint.feature.plugins

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.openthermalprint.core.data.PluginIds
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.feature.plugins.R

/** Plugins tab: built-in label template pack, ZIP protocol packs and APK plugins. */
@Composable
fun PluginsScreen(
    modifier: Modifier = Modifier,
    viewModel: PluginsViewModel = hiltViewModel(),
) {
    val haptics = LocalHaptics.current
    val enabled by viewModel.enabled.collectAsStateWithLifecycle()
    val packs by viewModel.packs.collectAsStateWithLifecycle()
    val apkPlugins by viewModel.apkPlugins.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()

    val inkImport = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importInkPlugin(uri) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = tr(R.string.plugins_intro),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        PluginCard(
            icon = Icons.Outlined.Dashboard,
            title = tr(R.string.plugins_templates_title),
            body = tr(R.string.plugins_templates_body),
            enabled = PluginIds.TEMPLATE_PACK in enabled,
            onToggle = { on ->
                haptics.perform(HapticEvent.Toggle)
                viewModel.setEnabled(PluginIds.TEMPLATE_PACK, on)
            },
        )

        SectionTitle(tr(R.string.plugins_ink_title), tr(R.string.plugins_ink_body))
        packs.forEach { pack ->
            PluginCard(
                icon = Icons.Outlined.Extension,
                title = pack.manifest.name,
                body = buildString {
                    append(tr(R.string.plugins_pack_profiles, pack.profiles.size))
                    if (pack.manifest.author.isNotBlank()) append(" · ").append(pack.manifest.author)
                    if (pack.manifest.description.isNotBlank()) append("\n").append(pack.manifest.description)
                },
                enabled = pack.enabled,
                onToggle = { on ->
                    haptics.perform(HapticEvent.Toggle)
                    viewModel.setInkPluginEnabled(pack.manifest.id, on)
                },
                action = {
                    IconButton(onClick = {
                        haptics.perform(HapticEvent.Warning)
                        viewModel.removeInkPlugin(pack.manifest.id)
                    }) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = tr(R.string.plugins_delete))
                    }
                },
            )
        }
        if (packs.isEmpty()) {
            Text(
                text = tr(R.string.plugins_ink_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        OutlinedButton(
            onClick = {
                haptics.perform(HapticEvent.Pick)
                inkImport.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Outlined.UploadFile,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(tr(R.string.plugins_ink_import))
        }

        SectionTitle(tr(R.string.plugins_apk_title), tr(R.string.plugins_apk_body))
        if (ui.scanning) {
            Text(
                text = tr(R.string.plugins_apk_scanning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        apkPlugins.forEach { plugin ->
            PluginCard(
                icon = Icons.Outlined.Extension,
                title = plugin.descriptor.name,
                body = buildString {
                    append(
                        tr(
                            R.string.plugins_apk_meta,
                            plugin.packageName,
                            plugin.descriptor.version,
                            plugin.descriptor.author.ifBlank { "-" },
                        ),
                    )
                    val drivers = plugin.descriptor.drivers.joinToString { it.name }
                    if (drivers.isNotBlank()) {
                        append("\n")
                        append(tr(R.string.plugins_apk_drivers, drivers))
                    }
                    if (plugin.descriptor.description.isNotBlank()) {
                        append("\n")
                        append(plugin.descriptor.description)
                    }
                },
                enabled = plugin.enabled,
                onToggle = { on ->
                    haptics.perform(HapticEvent.Toggle)
                    viewModel.setApkPluginEnabled(plugin.packageName, on)
                },
            )
        }
        if (apkPlugins.isEmpty() && !ui.scanning) {
            Text(
                text = tr(R.string.plugins_apk_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        OutlinedButton(
            onClick = {
                haptics.perform(HapticEvent.Pick)
                viewModel.refreshApkPlugins()
            },
            enabled = !ui.scanning,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Outlined.Refresh,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(tr(R.string.plugins_apk_refresh))
        }
    }
}

@Composable
private fun SectionTitle(title: String, body: String) {
    Column(
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PluginCard(
    icon: ImageVector,
    title: String,
    body: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    action: (@Composable () -> Unit)? = null,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggle,
                )
            }
            if (action != null) {
                Spacer(Modifier.size(4.dp))
                action()
            }
        }
    }
}
