package app.openthermalprint.feature.settings

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Animation
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import app.openthermalprint.core.data.AppLinks
import app.openthermalprint.core.data.CatalogFormat
import app.openthermalprint.core.data.CatalogLinks
import app.openthermalprint.core.designsystem.AccentColor
import app.openthermalprint.core.designsystem.AccentPicker
import app.openthermalprint.core.designsystem.AnimationSpeed
import app.openthermalprint.core.designsystem.LocalMotion
import app.openthermalprint.core.designsystem.ThemeMode
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.HapticIntensity
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.logging.AppLog
import app.openthermalprint.core.logging.LogExporter
import app.openthermalprint.core.model.BatteryDisplay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    accent: AccentColor,
    onAccentChange: (AccentColor) -> Unit,
    batteryDisplay: BatteryDisplay,
    onBatteryDisplayChange: (BatteryDisplay) -> Unit,
    hapticsIntensity: HapticIntensity,
    onHapticsIntensityChange: (HapticIntensity) -> Unit,
    animationSpeed: AnimationSpeed,
    onAnimationSpeedChange: (AnimationSpeed) -> Unit,
    languageLabel: String,
    onOpenLanguages: () -> Unit,
    onOpenWizard: () -> Unit,
    appVersion: String,
    autoUpdateCheck: Boolean,
    onAutoUpdateCheckChange: (Boolean) -> Unit,
    feedbackPromptEnabled: Boolean,
    onFeedbackPromptChange: (Boolean) -> Unit,
    onSendFeedback: () -> Unit,
    modifier: Modifier = Modifier,
    updateViewModel: UpdateViewModel = hiltViewModel(),
    catalogSourcesViewModel: CatalogSourcesViewModel = hiltViewModel(),
) {
    val haptics = LocalHaptics.current
    val darkAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val context = LocalContext.current
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()
    val catalogUrls by catalogSourcesViewModel.urls.collectAsStateWithLifecycle()
    var pluginsUrls by rememberSaveable(
        catalogUrls.pluginsBaseUrls,
        stateSaver = stringListStateSaver,
    ) {
        mutableStateOf(catalogUrls.pluginsBaseUrls)
    }
    var labelsUrls by rememberSaveable(
        catalogUrls.labelsBaseUrls,
        stateSaver = stringListStateSaver,
    ) {
        mutableStateOf(catalogUrls.labelsBaseUrls)
    }
    var newPluginsUrl by rememberSaveable { mutableStateOf("") }
    var newLabelsUrl by rememberSaveable { mutableStateOf("") }
    var catalogError by remember { mutableStateOf<String?>(null) }

    var showLog by remember { mutableStateOf(false) }
    var showFeedbackDisableDialog by remember { mutableStateOf(false) }
    var logText by remember { mutableStateOf("") }
    val logsEmptyText = tr(R.string.settings_logs_empty)
    val logsSavedText = tr(R.string.settings_logs_saved)
    val logsSaveFailedTemplate = tr(R.string.settings_logs_save_failed, "__ERROR__")
    val logsShareFailedTemplate = tr(R.string.settings_logs_share_failed, "__ERROR__")
    val catalogSavedText = tr(R.string.settings_catalog_saved)
    val catalogInvalidText = tr(R.string.settings_catalog_url_invalid)
    val catalogDuplicateText = tr(R.string.settings_catalog_source_duplicate)

    fun addCatalogSource(
        current: List<String>,
        candidate: String,
        onAdd: (List<String>) -> Unit,
    ): Boolean {
        val trimmed = candidate.trim()
        if (!CatalogFormat.isValidBaseUrl(trimmed)) {
            catalogError = catalogInvalidText
            return false
        }
        val normalized = CatalogFormat.normalizeBaseUrl(trimmed)
        if (current.any { it.trimEnd('/').equals(normalized.trimEnd('/'), ignoreCase = true) }) {
            catalogError = catalogDuplicateText
            return false
        }
        onAdd(current + normalized)
        catalogError = null
        return true
    }

    val saveLogsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(LogExporter.MIME_TYPE),
    ) { uri ->
        if (uri != null) {
            runCatching { LogExporter.writeReportTo(context, uri) }
                .onSuccess {
                    AppLog.i("Settings", "Diagnostic log saved by user")
                    Toast.makeText(context, logsSavedText, Toast.LENGTH_SHORT).show()
                }
                .onFailure { error ->
                    AppLog.e("Settings", "Diagnostic log save failed", error)
                    Toast.makeText(
                        context,
                        logsSaveFailedTemplate.replace("__ERROR__", error.message.orEmpty()),
                        Toast.LENGTH_LONG,
                    ).show()
                }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SettingsSection(
            icon = Icons.Outlined.Palette,
            title = tr(R.string.settings_appearance),
        ) {
            Text(
                text = tr(R.string.settings_theme),
                style = MaterialTheme.typography.titleSmall,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = themeMode == mode,
                        onClick = {
                            haptics.perform(HapticEvent.Pick)
                            onThemeModeChange(mode)
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, ThemeMode.entries.size),
                        icon = {},
                        label = { Text(tr(mode.labelRes())) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(R.string.settings_dynamic_color),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = tr(R.string.settings_dynamic_color_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = dynamicColor && darkAvailable,
                    onCheckedChange = {
                        if (darkAvailable) {
                            haptics.perform(HapticEvent.Toggle)
                            onDynamicColorChange(it)
                        }
                    },
                    enabled = darkAvailable,
                )
            }
            Text(
                text = tr(R.string.settings_accent),
                style = MaterialTheme.typography.titleSmall,
            )
            AccentPicker(
                selected = accent,
                onSelect = {
                    haptics.perform(HapticEvent.Pick)
                    onAccentChange(it)
                },
            )
            Text(
                text = tr(R.string.settings_accent_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = tr(R.string.settings_battery_display),
                style = MaterialTheme.typography.titleSmall,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                BatteryDisplay.entries.forEachIndexed { index, display ->
                    SegmentedButton(
                        selected = batteryDisplay == display,
                        onClick = {
                            haptics.perform(HapticEvent.Pick)
                            onBatteryDisplayChange(display)
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, BatteryDisplay.entries.size),
                        icon = {},
                        label = { Text(tr(display.labelRes())) },
                    )
                }
            }
            Text(
                text = tr(R.string.settings_battery_display_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsSection(
            icon = Icons.Outlined.Animation,
            title = tr(R.string.settings_motion),
        ) {
            Text(
                text = tr(R.string.settings_animation),
                style = MaterialTheme.typography.titleSmall,
            )
            val speeds = AnimationSpeed.entries
            Slider(
                value = speeds.indexOf(animationSpeed).coerceAtLeast(0).toFloat(),
                onValueChange = { value ->
                    val speed = speeds[value.roundToInt().coerceIn(0, speeds.lastIndex)]
                    if (speed != animationSpeed) {
                        haptics.perform(HapticEvent.Pick)
                        onAnimationSpeedChange(speed)
                    }
                },
                valueRange = 0f..speeds.lastIndex.toFloat(),
                steps = speeds.size - 2,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                speeds.forEach { speed ->
                    Text(
                        text = tr(speed.labelRes()),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (speed == animationSpeed) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            Text(
                text = tr(R.string.settings_animation_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MotionPreview(speed = animationSpeed)
        }

        SettingsSection(
            icon = Icons.Outlined.Translate,
            title = tr(R.string.settings_language_section),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable {
                        haptics.perform(HapticEvent.Pick)
                        onOpenLanguages()
                    }
                    .padding(vertical = 4.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(R.string.settings_language),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = languageLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = tr(R.string.settings_language_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SettingsSection(
            icon = Icons.Outlined.Vibration,
            title = tr(R.string.settings_feedback),
        ) {
            Text(
                text = tr(R.string.settings_haptics_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                HapticIntensity.entries.forEachIndexed { index, intensity ->
                    SegmentedButton(
                        selected = hapticsIntensity == intensity,
                        onClick = {
                            haptics.perform(HapticEvent.Pick)
                            onHapticsIntensityChange(intensity)
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, HapticIntensity.entries.size),
                        icon = {},
                        label = { Text(tr(intensity.labelRes())) },
                    )
                }
            }
        }

        SettingsSection(
            icon = Icons.Outlined.Feedback,
            title = tr(R.string.settings_feedback_prompt_section),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(R.string.settings_feedback_prompt),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = tr(R.string.settings_feedback_prompt_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = feedbackPromptEnabled,
                    onCheckedChange = { enabled ->
                        haptics.perform(HapticEvent.Toggle)
                        if (enabled) {
                            onFeedbackPromptChange(true)
                        } else {
                            showFeedbackDisableDialog = true
                        }
                    },
                )
            }
            OutlinedButton(
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    onSendFeedback()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Send,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(tr(R.string.settings_feedback_send))
            }
        }

        SettingsSection(
            icon = Icons.Outlined.Update,
            title = tr(R.string.settings_updates),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(R.string.settings_auto_update),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = tr(R.string.settings_auto_update_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = autoUpdateCheck,
                    onCheckedChange = {
                        haptics.perform(HapticEvent.Toggle)
                        onAutoUpdateCheckChange(it)
                    },
                )
            }
            OutlinedButton(
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    updateViewModel.checkNow()
                },
                enabled = updateState !is UpdateUiState.Checking,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (updateState is UpdateUiState.Checking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(tr(R.string.settings_checking_updates))
                } else {
                    Text(tr(R.string.settings_check_updates))
                }
            }
            when (val current = updateState) {
                is UpdateUiState.Available -> {
                    Text(
                        text = tr(R.string.settings_update_available, current.update.version),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Button(
                        onClick = {
                            haptics.perform(HapticEvent.Pick)
                            openReleaseUrl(context, current.update.downloadUrl)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(tr(R.string.settings_update_download))
                    }
                }
                UpdateUiState.UpToDate -> Text(
                    text = tr(R.string.settings_update_up_to_date),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                UpdateUiState.Failed -> Text(
                    text = tr(R.string.settings_update_check_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                UpdateUiState.Idle, UpdateUiState.Checking -> Unit
            }
        }

        SettingsSection(
            icon = Icons.Outlined.Cloud,
            title = tr(R.string.settings_catalog_sources),
        ) {
            Text(
                text = tr(R.string.settings_catalog_sources_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = tr(R.string.settings_catalog_plugins_sources_title),
                style = MaterialTheme.typography.titleSmall,
            )
            if (pluginsUrls.isEmpty()) {
                Text(
                    text = tr(R.string.settings_catalog_sources_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            pluginsUrls.forEachIndexed { index, url ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { updated ->
                            pluginsUrls = pluginsUrls.toMutableList().also { it[index] = updated }
                            catalogError = null
                        },
                        label = { Text(tr(R.string.settings_catalog_source_number, index + 1)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        haptics.perform(HapticEvent.Warning)
                        pluginsUrls = pluginsUrls.filterIndexed { i, _ -> i != index }
                        catalogError = null
                    }) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = tr(R.string.settings_catalog_source_remove),
                        )
                    }
                }
            }
            OutlinedTextField(
                value = newPluginsUrl,
                onValueChange = {
                    newPluginsUrl = it
                    catalogError = null
                },
                label = { Text(tr(R.string.settings_catalog_new_plugins_url)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    if (addCatalogSource(pluginsUrls, newPluginsUrl) { updated ->
                            pluginsUrls = updated
                            newPluginsUrl = ""
                        }
                    ) {
                        catalogError = null
                    }
                },
                modifier = Modifier.align(Alignment.End),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(tr(R.string.settings_catalog_source_add))
            }
            Text(
                text = tr(R.string.settings_catalog_labels_sources_title),
                style = MaterialTheme.typography.titleSmall,
            )
            if (labelsUrls.isEmpty()) {
                Text(
                    text = tr(R.string.settings_catalog_sources_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            labelsUrls.forEachIndexed { index, url ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { updated ->
                            labelsUrls = labelsUrls.toMutableList().also { it[index] = updated }
                            catalogError = null
                        },
                        label = { Text(tr(R.string.settings_catalog_source_number, index + 1)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = {
                        haptics.perform(HapticEvent.Warning)
                        labelsUrls = labelsUrls.filterIndexed { i, _ -> i != index }
                        catalogError = null
                    }) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = tr(R.string.settings_catalog_source_remove),
                        )
                    }
                }
            }
            OutlinedTextField(
                value = newLabelsUrl,
                onValueChange = {
                    newLabelsUrl = it
                    catalogError = null
                },
                label = { Text(tr(R.string.settings_catalog_new_labels_url)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    if (addCatalogSource(labelsUrls, newLabelsUrl) { updated ->
                            labelsUrls = updated
                            newLabelsUrl = ""
                        }
                    ) {
                        catalogError = null
                    }
                },
                modifier = Modifier.align(Alignment.End),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(tr(R.string.settings_catalog_source_add))
            }
            if (catalogError != null) {
                Text(
                    text = catalogError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            TextButton(
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    pluginsUrls = listOf(CatalogLinks.DEFAULT_PLUGINS_REPOSITORY_URL)
                    labelsUrls = listOf(CatalogLinks.DEFAULT_LABELS_REPOSITORY_URL)
                    newPluginsUrl = ""
                    newLabelsUrl = ""
                    catalogError = null
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(tr(R.string.settings_catalog_reset_defaults))
            }
            Button(
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    if (catalogSourcesViewModel.save(pluginsUrls, labelsUrls)) {
                        catalogError = null
                        Toast.makeText(
                            context,
                            catalogSavedText,
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        catalogError = catalogInvalidText
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(tr(R.string.settings_catalog_save))
            }
        }

        SettingsSection(
            icon = Icons.Outlined.BugReport,
            title = tr(R.string.settings_diagnostics),
        ) {
            Text(
                text = tr(R.string.settings_diagnostics_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    AppLog.i("Settings", "Diagnostic log share requested")
                    runCatching { context.startActivity(LogExporter.createShareIntent(context)) }
                        .onFailure { error ->
                            AppLog.e("Settings", "Diagnostic log share failed", error)
                            Toast.makeText(
                                context,
                                logsShareFailedTemplate.replace("__ERROR__", error.message.orEmpty()),
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(tr(R.string.settings_logs_share))
            }
            OutlinedButton(
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    saveLogsLauncher.launch(LogExporter.exportFileName())
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(tr(R.string.settings_logs_save))
            }
            TextButton(
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    logText = AppLog.readTail(300).joinToString("\n").ifBlank { logsEmptyText }
                    showLog = true
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(tr(R.string.settings_logs_view))
            }
        }

        SettingsSection(
            icon = Icons.Outlined.Info,
            title = tr(R.string.settings_about),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = tr(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = tr(R.string.settings_tagline),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = tr(R.string.settings_version, appVersion),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = tr(R.string.settings_links_title),
                style = MaterialTheme.typography.titleSmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        haptics.perform(HapticEvent.Pick)
                        openReleaseUrl(context, AppLinks.GITHUB)
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(tr(R.string.settings_github))
                }
                OutlinedButton(
                    onClick = {
                        haptics.perform(HapticEvent.Pick)
                        openReleaseUrl(context, AppLinks.WEBSITE)
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(tr(R.string.settings_website))
                }
            }
            Button(
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    openReleaseUrl(context, AppLinks.BUG_REPORT)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.BugReport,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(tr(R.string.settings_report_bug))
            }
            Text(
                text = tr(R.string.settings_report_bug_summary),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = {
                    haptics.perform(HapticEvent.Pick)
                    onOpenWizard()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(tr(R.string.settings_restart_wizard))
            }
        }
    }

    if (showFeedbackDisableDialog) {
        AlertDialog(
            onDismissRequest = { showFeedbackDisableDialog = false },
            title = { Text(tr(R.string.settings_feedback_disable_title)) },
            text = { Text(tr(R.string.settings_feedback_disable_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showFeedbackDisableDialog = false
                        onFeedbackPromptChange(false)
                    },
                ) {
                    Text(tr(R.string.settings_feedback_disable_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showFeedbackDisableDialog = false }) {
                    Text(tr(R.string.settings_cancel))
                }
            },
        )
    }

    if (showLog) {
        AlertDialog(
            onDismissRequest = { showLog = false },
            title = { Text(tr(R.string.settings_logs_dialog_title)) },
            text = {
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = logText,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLog = false }) {
                    Text(tr(R.string.languages_cancel))
                }
            },
        )
    }
}

/** Looping bar that visibly speeds up or slows down with the chosen animation speed. */
@Composable
private fun MotionPreview(speed: AnimationSpeed) {
    key(speed) {
        val motion = LocalMotion.current
        val progress = if (motion.enabled) {
            val transition = rememberInfiniteTransition(label = "motion-preview")
            transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = motion.duration(PREVIEW_DURATION_MS),
                        easing = LinearEasing,
                    ),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "preview-progress",
            )
        } else {
            remember { mutableStateOf(1f) }
        }
        val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
        val barColor = MaterialTheme.colorScheme.primary

        // Reading the animated value only in the draw phase avoids recomposing every frame.
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp),
        ) {
            val radius = CornerRadius(size.height / 2f)
            drawRoundRect(color = trackColor, cornerRadius = radius)
            val filled = size.width * progress.value
            if (filled > 0f) {
                drawRoundRect(
                    color = barColor,
                    size = Size(filled, size.height),
                    cornerRadius = radius,
                )
            }
        }
    }
}

@Composable
private fun SettingsSection(
    icon: ImageVector,
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        }
    }
}

private val stringListStateSaver = listSaver<List<String>, String>(
    save = { it },
    restore = { it },
)

private const val PREVIEW_DURATION_MS = 1400

private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

private fun HapticIntensity.labelRes(): Int = when (this) {
    HapticIntensity.OFF -> R.string.settings_haptics_off
    HapticIntensity.SUBTLE -> R.string.settings_haptics_subtle
    HapticIntensity.FULL -> R.string.settings_haptics_full
}

private fun AnimationSpeed.labelRes(): Int = when (this) {
    AnimationSpeed.OFF -> R.string.settings_animation_off
    AnimationSpeed.SLOW -> R.string.settings_animation_slow
    AnimationSpeed.NORMAL -> R.string.settings_animation_normal
    AnimationSpeed.FAST -> R.string.settings_animation_fast
}

private fun BatteryDisplay.labelRes(): Int = when (this) {
    BatteryDisplay.TEXT -> R.string.settings_battery_text
    BatteryDisplay.BAR -> R.string.settings_battery_bar
}
