package app.openthermalprint.feature.plugins

import android.graphics.Bitmap
import android.widget.Toast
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.openthermalprint.core.data.CatalogFormat
import app.openthermalprint.core.data.CatalogTier
import app.openthermalprint.core.data.PluginCatalogEntry
import app.openthermalprint.core.data.previewKey
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.LocalStrings
import app.openthermalprint.core.i18n.resolveWith
import app.openthermalprint.core.i18n.tr

/** Plugins → Plugin catalog: installs and updates ZIP packs and APK plugins. */
@Composable
fun PluginCatalogScreen(
    modifier: Modifier = Modifier,
    viewModel: PluginCatalogViewModel = hiltViewModel(),
) {
    val haptics = LocalHaptics.current
    val context = LocalContext.current
    val strings = LocalStrings.current
    val resources = context.resources
    val lifecycleOwner = LocalLifecycleOwner.current
    val official by viewModel.official.collectAsStateWithLifecycle()
    val community by viewModel.community.collectAsStateWithLifecycle()
    val packs by viewModel.packs.collectAsStateWithLifecycle()
    val apkPlugins by viewModel.apkPlugins.collectAsStateWithLifecycle()
    val urls by viewModel.urls.collectAsStateWithLifecycle()
    val previews by viewModel.previews.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    var tier by rememberSaveable { mutableStateOf(CatalogTier.OFFICIAL) }

    LaunchedEffect(message) {
        val current = message ?: return@LaunchedEffect
        Toast.makeText(context, current.resolveWith(resources, strings), Toast.LENGTH_LONG).show()
        viewModel.clearMessage()
    }

    // Re-scan APK plugins after the system installer dialog closes.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshApkPlugins()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(urls.pluginsBaseUrls) {
        viewModel.refreshPlugins(CatalogTier.OFFICIAL)
        viewModel.refreshPlugins(CatalogTier.COMMUNITY)
    }

    val appVersion = viewModel.appVersionName()
    val anyBusy = official.busyId != null || community.busyId != null

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = tr(R.string.plugins_catalog_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CatalogTier.entries.forEach { item ->
                FilterChip(
                    selected = tier == item,
                    onClick = {
                        haptics.perform(HapticEvent.Pick)
                        tier = item
                    },
                    shape = RoundedCornerShape(50),
                    label = {
                        Text(
                            tr(
                                if (item == CatalogTier.OFFICIAL) {
                                    R.string.plugins_catalog_official
                                } else {
                                    R.string.plugins_catalog_community
                                },
                            ),
                        )
                    },
                )
            }
        }
        if (tier == CatalogTier.COMMUNITY) {
            Text(
                text = tr(R.string.plugins_catalog_community_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        val state = if (tier == CatalogTier.OFFICIAL) official else community
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            CatalogRefreshButton(
                label = tr(R.string.plugins_catalog_refresh),
                loading = state.loading,
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    viewModel.refreshPlugins(tier)
                },
            )
        }
        if (state.error != null) {
            Text(
                text = tr(R.string.plugins_catalog_error, state.error),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (state.items.isEmpty() && !state.loading) {
            Text(
                text = tr(R.string.plugins_catalog_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.items.forEach { entry ->
            val installedVersion = if (entry.isApk) {
                apkPlugins.firstOrNull { it.packageName == entry.packageName }
                    ?.descriptor?.version
            } else {
                packs.firstOrNull { it.manifest.id == entry.id }?.manifest?.version
            }
            val upToDate = installedVersion != null &&
                CatalogFormat.compareVersions(installedVersion, entry.version) >= 0
            val busy = state.busyId == entry.id
            val supported = CatalogFormat.isAppVersionSupported(
                appVersion,
                entry.minAppVersion,
            )
            PluginStoreCard(
                entry = entry,
                preview = previews[entry.previewKey(tier)],
                installedVersion = installedVersion,
                upToDate = upToDate,
                busy = busy,
                enabled = !anyBusy && supported,
                supported = supported,
                onInstall = {
                    haptics.perform(HapticEvent.Pick)
                    viewModel.installPlugin(tier, entry)
                },
            )
        }
    }

}

@Composable
private fun PluginStoreCard(
    entry: PluginCatalogEntry,
    preview: Bitmap?,
    installedVersion: String?,
    upToDate: Boolean,
    busy: Boolean,
    enabled: Boolean,
    supported: Boolean,
    onInstall: () -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CatalogPreview(
                bitmap = preview,
                ratio = preview?.takeIf { it.height > 0 }
                    ?.let { it.width.toFloat() / it.height.toFloat() }
                    ?: (16f / 9f),
                maxHeight = 180.dp,
            )
            Text(
                text = entry.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = tr(
                    R.string.plugins_catalog_version_line,
                    tr(
                        if (entry.isApk) {
                            R.string.plugins_catalog_kind_apk
                        } else {
                            R.string.plugins_catalog_kind_pack
                        },
                    ),
                    entry.version,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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
                        text = tr(R.string.plugins_catalog_installed) +
                            " · v${installedVersion.orEmpty()}",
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
                        text = tr(R.string.plugins_catalog_installing),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> {
                    val isUpdate = installedVersion != null
                    Button(
                        onClick = onInstall,
                        enabled = enabled,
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
                                    R.string.plugins_catalog_update
                                } else {
                                    R.string.plugins_catalog_install
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}
