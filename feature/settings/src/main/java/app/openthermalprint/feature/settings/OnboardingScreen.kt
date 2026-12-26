package app.openthermalprint.feature.settings

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.openthermalprint.core.designsystem.AccentColor
import app.openthermalprint.core.designsystem.AccentPicker
import app.openthermalprint.core.designsystem.AnimationSpeed
import app.openthermalprint.core.designsystem.LocalMotion
import app.openthermalprint.core.designsystem.ThemeMode
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.HapticIntensity
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.core.model.PrinterModels
import app.openthermalprint.core.model.TransportType
import app.openthermalprint.core.printing.BluetoothPermissions
import kotlin.math.roundToInt

/**
 * First-run setup: printer, animation speed, color and haptics. Every choice is applied live
 * through the same callbacks the Settings screen uses, so the wizard itself previews the result.
 */
@Composable
fun OnboardingScreen(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    accent: AccentColor,
    onAccentChange: (AccentColor) -> Unit,
    animationSpeed: AnimationSpeed,
    onAnimationSpeedChange: (AnimationSpeed) -> Unit,
    hapticIntensity: HapticIntensity,
    onHapticIntensityChange: (HapticIntensity) -> Unit,
    autoUpdateCheck: Boolean,
    onAutoUpdateCheckChange: (Boolean) -> Unit,
    onFinished: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    var step by remember { mutableIntStateOf(0) }
    val steps = 5

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = tr(R.string.app_name),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    viewModel.finish()
                    onFinished()
                }) {
                    Text(tr(R.string.onboarding_skip))
                }
            }
            Text(
                text = tr(R.string.onboarding_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { (step + 1f) / steps },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(18.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (step) {
                    0 -> PrinterStep(viewModel)
                    1 -> AnimationStep(animationSpeed, onAnimationSpeedChange)
                    2 -> ColorStep(
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                        dynamicColor = dynamicColor,
                        onDynamicColorChange = onDynamicColorChange,
                        accent = accent,
                        onAccentChange = onAccentChange,
                    )
                    3 -> HapticsStep(hapticIntensity, onHapticIntensityChange)
                    else -> UpdatesStep(autoUpdateCheck, onAutoUpdateCheckChange)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (step > 0) {
                    TextButton(onClick = { step-- }) {
                        Text(tr(R.string.onboarding_back))
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = {
                        if (step < steps - 1) {
                            step++
                        } else {
                            viewModel.finish()
                            onFinished()
                        }
                    },
                ) {
                    Text(
                        if (step < steps - 1) {
                            tr(R.string.onboarding_next)
                        } else {
                            tr(R.string.onboarding_finish)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PrinterStep(viewModel: OnboardingViewModel) {
    val context = LocalContext.current
    val haptics = LocalHaptics.current
    val printers by viewModel.savedPrinters.collectAsStateWithLifecycle()
    val discovered by viewModel.discovered.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    val permissionError = tr(R.string.onboarding_permission)
    var error by remember { mutableStateOf<String?>(null) }

    val enableBluetooth = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result -> if (result.resultCode == Activity.RESULT_OK) viewModel.scan() }

    val permissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.all { it }) viewModel.scan() else error = permissionError
    }

    fun startScan() {
        error = null
        val needed = BluetoothPermissions.forScanning()
        if (!BluetoothPermissions.has(context, needed)) {
            permissions.launch(needed)
            return
        }
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter != null && !adapter.isEnabled) {
            enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return
        }
        viewModel.scan()
    }

    Text(
        text = tr(R.string.onboarding_printer_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (printers.isNotEmpty()) {
        printers.forEach { printer ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Print, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Text(printer.name, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { startScan() }, enabled = !scanning) {
            if (scanning) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    Icons.Outlined.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(tr(R.string.onboarding_scan))
        }
    }
    error?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    if (discovered.isNotEmpty()) {
        discovered.forEach { device ->
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Bluetooth, contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        val detected = remember(device.displayName) {
                            PrinterModels.detect(device.displayName)
                        }
                        Text(device.displayName, style = MaterialTheme.typography.titleSmall)
                        val preferredTransport = detected?.let {
                            Drivers.builtinSpec(it.driverId)?.preferredTransport
                        }
                        Text(
                            text = buildString {
                                append(detected?.name ?: device.address)
                                append(" · ")
                                append(
                                    when {
                                        preferredTransport == TransportType.SPP -> "SPP"
                                        preferredTransport == TransportType.BLE -> "BLE"
                                        detected != null || device.bonded -> "SPP"
                                        else -> "BLE"
                                    },
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = {
                        haptics.perform(HapticEvent.Success)
                        viewModel.addPrinter(device)
                    }) {
                        Icon(Icons.Outlined.Add, contentDescription = tr(R.string.onboarding_scan))
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimationStep(speed: AnimationSpeed, onChange: (AnimationSpeed) -> Unit) {
    val haptics = LocalHaptics.current
    val speeds = AnimationSpeed.entries
    Text(
        text = tr(R.string.onboarding_animation_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Slider(
        value = speeds.indexOf(speed).coerceAtLeast(0).toFloat(),
        onValueChange = { value ->
            val next = speeds[value.roundToInt().coerceIn(0, speeds.lastIndex)]
            if (next != speed) {
                haptics.perform(HapticEvent.Pick)
                onChange(next)
            }
        },
        valueRange = 0f..speeds.lastIndex.toFloat(),
        steps = speeds.size - 2,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        speeds.forEach {
            Text(
                text = tr(it.labelRes()),
                style = MaterialTheme.typography.labelSmall,
                color = if (it == speed) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
    MotionPreview()
}

/** Small looping bar that moves with the current animation speed. */
@Composable
private fun MotionPreview() {
    val motion = LocalMotion.current
    val progress = if (motion.enabled) {
        val transition = rememberInfiniteTransition(label = "onboarding-motion")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = motion.duration(1400),
                    easing = LinearEasing,
                ),
                repeatMode = RepeatMode.Restart,
            ),
            label = "onboarding-progress",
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

@Composable
private fun ColorStep(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColor: Boolean,
    onDynamicColorChange: (Boolean) -> Unit,
    accent: AccentColor,
    onAccentChange: (AccentColor) -> Unit,
) {
    val haptics = LocalHaptics.current
    Text(
        text = tr(R.string.onboarding_color_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        Text(
            text = tr(R.string.settings_dynamic_color),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = dynamicColor, onCheckedChange = onDynamicColorChange)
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
}

@Composable
private fun HapticsStep(intensity: HapticIntensity, onChange: (HapticIntensity) -> Unit) {
    val haptics = LocalHaptics.current
    Text(
        text = tr(R.string.onboarding_haptics_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        HapticIntensity.entries.forEachIndexed { index, option ->
            SegmentedButton(
                selected = intensity == option,
                onClick = {
                    onChange(option)
                    if (option != HapticIntensity.OFF) haptics.perform(HapticEvent.Success)
                },
                shape = SegmentedButtonDefaults.itemShape(index, HapticIntensity.entries.size),
                icon = {},
                label = { Text(tr(option.labelRes())) },
            )
        }
    }
    if (intensity != HapticIntensity.OFF) {
        OutlinedButton(onClick = { haptics.perform(HapticEvent.Success) }) {
            Text(tr(R.string.onboarding_try_haptics))
        }
    }
}

@Composable
private fun UpdatesStep(autoUpdateCheck: Boolean, onAutoUpdateCheckChange: (Boolean) -> Unit) {
    val haptics = LocalHaptics.current
    Text(
        text = tr(R.string.onboarding_updates_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
    }
}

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
