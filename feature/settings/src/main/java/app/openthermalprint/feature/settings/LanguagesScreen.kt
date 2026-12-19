package app.openthermalprint.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.openthermalprint.core.data.LANGUAGE_CUSTOM_PREFIX
import app.openthermalprint.core.data.LANGUAGE_ENGLISH
import app.openthermalprint.core.data.LANGUAGE_SYSTEM
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.LocalStrings
import app.openthermalprint.core.i18n.resolveWith
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.TranslationInfo

/**
 * Language picker. Built-in packs (ru/es/de) are copied from assets on first launch; custom
 * packs are installed through the system file picker and stored in app-private storage.
 */
@Composable
fun LanguagesScreen(
    language: String,
    onLanguageChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LanguagesViewModel = hiltViewModel(),
) {
    val haptics = LocalHaptics.current
    val installed by viewModel.installed.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingDelete by remember { mutableStateOf<TranslationInfo?>(null) }

    val strings = LocalStrings.current
    val resources = LocalContext.current.resources
    val messages = viewModel.messages
    LaunchedEffect(messages) {
        messages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message.resolveWith(resources, strings))
        }
    }

    val installLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.import(uri)
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) viewModel.export(uri)
    }

    val systemLocale = LocalConfiguration.current.locales.get(0)
    val systemLabel = systemLocale.getDisplayName(systemLocale).replaceFirstChar { it.uppercase() }
    val templateFileName = tr(R.string.languages_template_file)

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = tr(R.string.languages_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            if (busy) {
                item {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Column {
                        LanguageRow(
                            selected = language == LANGUAGE_SYSTEM,
                            title = tr(R.string.languages_system),
                            summary = systemLabel,
                            onSelect = {
                                haptics.perform(HapticEvent.Pick)
                                onLanguageChange(LANGUAGE_SYSTEM)
                            },
                        )
                        LanguageRow(
                            selected = language == LANGUAGE_ENGLISH,
                            title = tr(R.string.languages_english),
                            summary = tr(R.string.languages_english_summary),
                            onSelect = {
                                haptics.perform(HapticEvent.Pick)
                                onLanguageChange(LANGUAGE_ENGLISH)
                            },
                        )
                    }
                }
            }

            item {
                Text(
                    text = tr(R.string.languages_installed),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                )
            }

            if (installed.isEmpty()) {
                item {
                    Text(
                        text = tr(R.string.languages_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }

            items(installed, key = { it.id }) { info ->
                val selected = language == LANGUAGE_CUSTOM_PREFIX + info.id
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            haptics.perform(HapticEvent.Pick)
                            onLanguageChange(LANGUAGE_CUSTOM_PREFIX + info.id)
                        },
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = {
                                haptics.perform(HapticEvent.Pick)
                                onLanguageChange(LANGUAGE_CUSTOM_PREFIX + info.id)
                            },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = info.name,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                if (selected) {
                                    Text(
                                        text = " · " + tr(R.string.languages_in_use),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Text(
                                text = tr(
                                    R.string.languages_pack_summary,
                                    info.keyCount,
                                    if (info.builtin) tr(R.string.languages_builtin) else info.languageTag,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { pendingDelete = info }) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = tr(R.string.languages_delete),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            haptics.perform(HapticEvent.Pick)
                            installLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = tr(R.string.languages_install),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.perform(HapticEvent.Pick)
                            exportLauncher.launch(templateFileName)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = tr(R.string.languages_export),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp),
        )
    }

    pendingDelete?.let { info ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            icon = { Icon(Icons.Outlined.Translate, contentDescription = null) },
            title = { Text(tr(R.string.languages_delete_title)) },
            text = { Text(tr(R.string.languages_delete_body, info.name)) },
            confirmButton = {
                TextButton(onClick = {
                    val wasSelected = language == LANGUAGE_CUSTOM_PREFIX + info.id
                    viewModel.delete(info)
                    pendingDelete = null
                    if (wasSelected) onLanguageChange(LANGUAGE_SYSTEM)
                }) {
                    Text(tr(R.string.languages_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(tr(R.string.languages_cancel))
                }
            },
        )
    }
}

@Composable
private fun LanguageRow(
    selected: Boolean,
    title: String,
    summary: String,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onSelect)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 10.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
