package app.openthermalprint.feature.plugins

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.hilt.navigation.compose.hiltViewModel
import app.openthermalprint.core.data.CatalogLinks
import app.openthermalprint.core.i18n.LocalStrings
import app.openthermalprint.core.i18n.UiText
import app.openthermalprint.core.i18n.resolveWith
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.feature.plugins.R

/** Plugins tab: installed plugins, ZIP protocol packs and APK plugins. */
@Composable
fun PluginsScreen(
    onOpenCatalog: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PluginsViewModel = hiltViewModel(),
) {
    val haptics = LocalHaptics.current
    val context = LocalContext.current
    val strings = LocalStrings.current
    val resources = context.resources
    val lifecycleOwner = LocalLifecycleOwner.current
    val packs by viewModel.packs.collectAsStateWithLifecycle()
    val apkPlugins by viewModel.apkPlugins.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()

    val inkImport = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importInkPlugin(uri) }

    val apkUninstall = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        // Refresh even when the user cancels, so the card always matches the device.
        viewModel.refreshApkPlugins()
        if (result.resultCode != Activity.RESULT_OK) {
            viewModel.setMessage(null)
        }
    }

    LaunchedEffect(ui.message) {
        val message = ui.message ?: return@LaunchedEffect
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        viewModel.setMessage(null)
    }

    // Re-scan after the system installer or uninstaller dialog closes, and when the
    // package list changes (some devices return from the uninstaller before the package
    // manager has finished removing the APK).
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshApkPlugins()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        val packageReceiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                viewModel.refreshApkPlugins()
            }
        }
        ContextCompat.registerReceiver(
            context,
            packageReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { context.unregisterReceiver(packageReceiver) }
        }
    }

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
        Button(
            onClick = {
                haptics.perform(HapticEvent.Pick)
                onOpenCatalog()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.Outlined.Storefront,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(tr(R.string.plugins_open_catalog))
        }

        CommunityBanner(
            message = tr(R.string.community_plugins_message),
            primaryLabel = tr(R.string.community_submit_plugin),
            onPrimary = {
                haptics.perform(HapticEvent.Pick)
                openCatalogUrl(context, CatalogLinks.PLUGIN_SUBMISSION_FORM)
            },
            githubLabel = tr(R.string.community_open_github),
            onGitHub = {
                haptics.perform(HapticEvent.Pick)
                openCatalogUrl(context, CatalogLinks.PLUGINS_REPOSITORY)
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
            val appIcon = remember(plugin.packageName) {
                runCatching {
                    context.packageManager.getApplicationIcon(plugin.packageName)
                        .toBitmap(96, 96)
                        .asImageBitmap()
                }.getOrNull()
            }
            PluginCard(
                icon = Icons.Outlined.Extension,
                iconBitmap = appIcon,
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
                action = {
                    IconButton(onClick = {
                        haptics.perform(HapticEvent.Warning)
                        runCatching {
                            apkUninstall.launch(
                                viewModel.uninstallApkIntent(plugin.packageName),
                            )
                        }.onFailure { error ->
                            Toast.makeText(
                                context,
                                UiText.res(
                                    R.string.plugins_uninstall_failed,
                                    error.message.orEmpty(),
                                ).resolveWith(resources, strings),
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = tr(R.string.plugins_uninstall),
                        )
                    }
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
            if (ui.scanning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
            }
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
    iconBitmap: ImageBitmap? = null,
    title: String,
    body: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    action: (@Composable () -> Unit)? = null,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                if (iconBitmap != null) {
                    Image(
                        bitmap = iconBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape),
                    )
                } else {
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
