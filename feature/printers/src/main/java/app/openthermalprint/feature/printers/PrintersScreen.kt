package app.openthermalprint.feature.printers

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.openthermalprint.core.data.PrinterRules
import app.openthermalprint.core.designsystem.EmptyState
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.UiText
import app.openthermalprint.core.i18n.LocalStrings
import app.openthermalprint.core.i18n.resolveWith
import app.openthermalprint.core.designsystem.BatteryIndicator
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.Align
import app.openthermalprint.core.model.BatteryDisplay
import app.openthermalprint.core.model.DOTS_PER_MM
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.core.model.LabelPresets
import app.openthermalprint.core.model.LabelSize
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.PrinterManufacturer
import app.openthermalprint.core.model.PrinterModel
import app.openthermalprint.core.model.PrinterModels
import app.openthermalprint.core.model.PrinterProtocolFamily
import app.openthermalprint.core.model.TransportType
import app.openthermalprint.core.printing.BluetoothPermissions
import app.openthermalprint.core.printing.DiscoveredPrinter
import app.openthermalprint.core.printing.DetectedRoll
import app.openthermalprint.core.printing.PrinterStatus
import kotlin.math.roundToInt

/**
 * Printers tab: saved printers, Bluetooth discovery, manual setup and test prints.
 * The printer list persists in [app.openthermalprint.core.data.PrinterRepository].
 */
@Composable
fun PrintersScreen(
    batteryDisplay: BatteryDisplay = BatteryDisplay.TEXT,
    modifier: Modifier = Modifier,
    viewModel: PrintersViewModel = hiltViewModel(),
) {
    val haptics = LocalHaptics.current
    val state by viewModel.ui.collectAsStateWithLifecycle()
    val printers by viewModel.printers.collectAsStateWithLifecycle()
    val extraModels by viewModel.extraModels.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Installed/removed APK plugins change the extra model list; rescan when returning.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshPlugins()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showAddDialog by remember { mutableStateOf(false) }
    var addMenu by remember { mutableStateOf(false) }
    var addMode by remember { mutableStateOf(AddMode.AUTO) }
    var addPrefill by remember { mutableStateOf<DiscoveredPrinter?>(null) }
    var initialDriver by remember { mutableStateOf<String?>(null) }
    var showModels by remember { mutableStateOf(false) }
    var printerToDelete by remember { mutableStateOf<PrinterConfig?>(null) }
    var printerToEdit by remember { mutableStateOf<PrinterConfig?>(null) }
    var addFormError by remember { mutableStateOf<UiText?>(null) }
    var editFormError by remember { mutableStateOf<UiText?>(null) }

    val strings = LocalStrings.current
    val resources = LocalContext.current.resources

    // Refresh a missing battery value automatically once Bluetooth permission is already granted.
    var autoStatusTried by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(printers.map { it.id to it.address }, state.statusBusy) {
        if (state.statusBusy) return@LaunchedEffect
        val candidate = printers.firstOrNull {
            it.batteryPercent == null && it.id !in autoStatusTried &&
                (Drivers.usesNiimbotProtocol(it.driverId) ||
                    Drivers.usesPhomemoProtocol(it.driverId))
        } ?: return@LaunchedEffect
        val permissions = if (candidate.transport == TransportType.TCP) {
            emptyArray()
        } else {
            BluetoothPermissions.forPrinting()
        }
        val granted = permissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
        if (granted) {
            autoStatusTried = autoStatusTried + candidate.id
            viewModel.queryPrinterStatus(candidate)
        }
    }
    val messages = viewModel.messages
    LaunchedEffect(messages) {
        messages.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message.resolveWith(resources, strings))
        }
    }

    val enableBluetoothLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.scan()
        } else {
            viewModel.message(UiText.res(R.string.printers_bluetooth_off))
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.all { it }) viewModel.scan() else viewModel.onPermissionDenied()
    }

    // Printing can need BLUETOOTH_CONNECT / POST_NOTIFICATIONS.
    var pendingPrint by remember { mutableStateOf<PrinterConfig?>(null) }
    val printPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val printer = pendingPrint
        pendingPrint = null
        val denied = result.any { (name, granted) ->
            !granted && name != Manifest.permission.POST_NOTIFICATIONS
        }
        if (!denied && printer != null) {
            viewModel.testPrint(printer)
        } else {
            viewModel.onPermissionDenied()
        }
    }

    // Reading firmware status also needs Bluetooth permission on Android 12+.
    var pendingStatus by remember { mutableStateOf<PrinterConfig?>(null) }
    val statusPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val printer = pendingStatus
        pendingStatus = null
        if (result.values.all { it } && printer != null) {
            viewModel.queryPrinterStatus(printer)
        } else if (result.values.any { !it }) {
            viewModel.onPermissionDenied()
        }
    }

    fun startStatusQuery(printer: PrinterConfig) {
        val permissions: Array<String> = if (printer.transport == TransportType.TCP) {
            emptyArray()
        } else {
            BluetoothPermissions.forPrinting()
        }
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            viewModel.queryPrinterStatus(printer)
        } else {
            pendingStatus = printer
            statusPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    fun startTestPrint(printer: PrinterConfig) {
        haptics.perform(HapticEvent.Confirm)
        val permissions = buildList {
            if (printer.transport != TransportType.TCP) addAll(BluetoothPermissions.forPrinting())
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            viewModel.testPrint(printer)
        } else {
            pendingPrint = printer
            printPermissionLauncher.launch(missing.toTypedArray())
        }
    }

    fun startScan() {
        val scanPermissions = BluetoothPermissions.forScanning()
        if (!BluetoothPermissions.has(context, scanPermissions)) {
            permissionLauncher.launch(scanPermissions)
            return
        }
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (adapter != null && !adapter.isEnabled) {
            val intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
            runCatching { enableBluetoothLauncher.launch(intent) }
                .onFailure { viewModel.message(UiText.res(R.string.printers_bluetooth_off)) }
            return
        }
        haptics.perform(HapticEvent.Pick)
        viewModel.scan()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) viewModel.exportConfig(uri) }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importConfig(uri) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Button(
                    onClick = {
                        haptics.perform(HapticEvent.Pick)
                        addMenu = true
                    },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(tr(R.string.printers_add))
                }
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(tr(R.string.printers_add_auto)) },
                        leadingIcon = { Icon(Icons.Outlined.AutoAwesome, contentDescription = null) },
                        onClick = {
                            addMenu = false
                            addPrefill = null
                            initialDriver = null
                            addMode = AddMode.AUTO
                            addFormError = null
                            showAddDialog = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(tr(R.string.printers_add_model)) },
                        leadingIcon = { Icon(Icons.Outlined.Print, contentDescription = null) },
                        onClick = {
                            addMenu = false
                            addPrefill = null
                            initialDriver = null
                            addMode = AddMode.MODEL
                            addFormError = null
                            showAddDialog = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(tr(R.string.printers_models_title)) },
                        leadingIcon = { Icon(Icons.Outlined.Category, contentDescription = null) },
                        onClick = {
                            addMenu = false
                            showModels = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(tr(R.string.printers_add_manual)) },
                        leadingIcon = { Icon(Icons.Outlined.Keyboard, contentDescription = null) },
                        onClick = {
                            addMenu = false
                            addPrefill = null
                            initialDriver = null
                            addMode = AddMode.MANUAL
                            addFormError = null
                            showAddDialog = true
                        },
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = {
                haptics.perform(HapticEvent.Pick)
                exportLauncher.launch("openthermalprint-printers.json")
            }) {
                Icon(Icons.Outlined.FileDownload, contentDescription = tr(R.string.printers_config_export))
            }
            IconButton(onClick = {
                haptics.perform(HapticEvent.Pick)
                importLauncher.launch(arrayOf("*/*"))
            }) {
                Icon(Icons.Outlined.FileUpload, contentDescription = tr(R.string.printers_config_import))
            }
        }

        if (printers.isEmpty()) {
            Box(modifier = Modifier.weight(1f)) {
                EmptyState(
                    icon = Icons.Outlined.Print,
                    title = tr(R.string.printers_empty_title),
                    body = tr(R.string.printers_empty_body),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 0.dp,
                    bottom = 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { SectionTitle(tr(R.string.printers_saved)) }
                items(printers, key = { it.id }) { printer ->
                    PrinterCard(
                        printer = printer,
                        batteryDisplay = batteryDisplay,
                        onSettings = {
                            haptics.perform(HapticEvent.Pick)
                            editFormError = null
                            printerToEdit = printer
                        },
                        onDelete = {
                            haptics.perform(HapticEvent.LongPress)
                            printerToDelete = printer
                        },
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(16.dp),
        )
    }

    if (showModels) {
        SupportedModelsDialog(
            selectedDriver = initialDriver,
            extraModels = extraModels,
            onDismiss = { showModels = false },
            onSelect = { model ->
                showModels = false
                addPrefill = null
                initialDriver = model.driverId
                addMode = AddMode.MODEL
                addFormError = null
                showAddDialog = true
            },
        )
    }

    if (showAddDialog) {
        AddPrinterDialog(
            mode = addMode,
            prefill = addPrefill,
            initialDriver = initialDriver,
            discovered = state.discovered,
            extraModels = extraModels,
            scanning = state.scanning,
            errorText = addFormError?.resolveWith(resources, strings),
            onScan = { startScan() },
            onDismiss = {
                addFormError = null
                showAddDialog = false
            },
            onConfirm = { name, address, transport, driverId, labelSize, port, maxWidthMm, maxHeightMm ->
                val error = viewModel.addPrinter(
                    name = name,
                    address = address,
                    transport = transport,
                    driverId = driverId,
                    labelSize = labelSize,
                    port = port,
                    labelMaxWidthMm = maxWidthMm,
                    labelMaxHeightMm = maxHeightMm,
                )
                if (error == null) {
                    addFormError = null
                    showAddDialog = false
                } else {
                    addFormError = error
                }
            },
        )
    }

    printerToEdit?.let { editing ->
        val printer = printers.firstOrNull { it.id == editing.id } ?: editing
        PrinterSettingsDialog(
            printer = printer,
            batteryDisplay = batteryDisplay,
            extraModels = extraModels,
            busy = state.busyPrinterId == printer.id,
            progress = if (state.busyPrinterId == printer.id) state.progress else null,
            status = state.status.takeIf { state.statusPrinterId == printer.id },
            statusBusy = state.statusBusy && state.statusPrinterId == printer.id,
            statusError = state.statusError.takeIf { state.statusPrinterId == printer.id },
            errorText = editFormError?.resolveWith(resources, strings),
            onQueryStatus = { candidate -> startStatusQuery(candidate) },
            onDismiss = {
                editFormError = null
                printerToEdit = null
            },
            onTest = { candidate -> startTestPrint(candidate) },
            onSave = { updated ->
                val error = viewModel.updatePrinter(updated)
                if (error == null) {
                    editFormError = null
                    printerToEdit = null
                } else {
                    editFormError = error
                }
            },
        )
    }

    printerToDelete?.let { printer ->
        AlertDialog(
            onDismissRequest = { printerToDelete = null },
            title = { Text(tr(R.string.printers_delete_title)) },
            text = { Text(tr(R.string.printers_delete_body, printer.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removePrinter(printer)
                    printerToDelete = null
                }) {
                    Text(tr(R.string.printers_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { printerToDelete = null }) {
                    Text(tr(R.string.printers_cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun DiscoveredRow(
    device: DiscoveredPrinter,
    selected: Boolean = false,
    actionIcon: ImageVector = Icons.Outlined.Add,
    actionLabel: String? = null,
    onAction: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onAction),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.secondaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
            leadingContent = {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Bluetooth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
            headlineContent = { Text(device.displayName) },
            supportingContent = {
                val pairedLabel = tr(R.string.printers_paired)
                val model = remember(device.displayName) { PrinterModels.detect(device.displayName) }
                Text(
                    buildString {
                        append(device.address)
                        device.rssi?.let { append(" · ").append(it).append(" dBm") }
                        if (device.bonded) append(" · ").append(pairedLabel)
                        model?.let { append(" · ").append(it.name) }
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            trailingContent = {
                IconButton(onClick = onAction) {
                    Icon(actionIcon, contentDescription = actionLabel)
                }
            },
        )
    }
}

@Composable
private fun PrinterCard(
    printer: PrinterConfig,
    batteryDisplay: BatteryDisplay,
    onSettings: () -> Unit,
    onDelete: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.Print,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = printer.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = tr(
                            R.string.printers_summary,
                            transportLabel(printer.transport),
                            driverLabel(printer.driverId),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = printer.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = tr(
                            R.string.printers_label_line,
                            labelSizeText(printer.labelSize, printer.paperWidthDots),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    printer.batteryPercent?.let { percent ->
                        BatteryIndicator(
                            percent = percent,
                            display = batteryDisplay,
                            text = tr(R.string.printers_status_battery, percent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                IconButton(onClick = onSettings) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = tr(R.string.printers_settings_title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = tr(R.string.printers_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

        }
    }
}

private enum class AddMode { AUTO, MODEL, MANUAL }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddPrinterDialog(
    mode: AddMode,
    prefill: DiscoveredPrinter?,
    initialDriver: String? = null,
    discovered: List<DiscoveredPrinter>,
    extraModels: List<PrinterModel>,
    scanning: Boolean,
    errorText: String?,
    onScan: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (
        name: String,
        address: String,
        transport: TransportType,
        driverId: String,
        labelSize: LabelSize,
        port: Int,
        maxWidthMm: Int,
        maxHeightMm: Int,
    ) -> Unit,
) {
    var name by remember { mutableStateOf(prefill?.displayName.orEmpty()) }
    var address by remember { mutableStateOf(prefill?.address.orEmpty()) }
    var port by remember { mutableStateOf("9100") }
    var transport by remember {
        mutableStateOf(
            if (prefill == null || prefill.bonded) TransportType.SPP else TransportType.BLE,
        )
    }
    var driverId by remember {
        mutableStateOf(initialDriver ?: Drivers.detectFromName(prefill?.displayName))
    }
    var labelSize by remember { mutableStateOf(LabelSize.ROLL) }
    val initialHeadWidthMm = Drivers.paperWidthDots(driverId) / DOTS_PER_MM
    var maxWidthText by remember { mutableStateOf(initialHeadWidthMm.toString()) }
    var maxHeightText by remember { mutableStateOf(LabelSize.MAX_HEIGHT_MM.toString()) }
    var maxWidthTouched by remember { mutableStateOf(false) }
    val headWidthMm = Drivers.paperWidthDots(driverId) / DOTS_PER_MM
    val portInvalid = transport == TransportType.TCP &&
        port.toIntOrNull()?.let { PrinterRules.isValidPort(it) } != true
    val effectiveMaxWidth = maxWidthText.toIntOrNull()
        ?.takeIf { it >= LabelSize.MIN_WIDTH_MM }
        ?: headWidthMm
    val effectiveMaxHeight = maxHeightText.toIntOrNull()
        ?.takeIf { it >= LabelSize.MIN_HEIGHT_MM }
        ?: LabelSize.MAX_HEIGHT_MM
    LaunchedEffect(headWidthMm) {
        if (!maxWidthTouched) maxWidthText = headWidthMm.toString()
    }
    var selectedAddress by remember { mutableStateOf(prefill?.address) }
    var showModelPicker by remember { mutableStateOf(false) }
    val haptics = LocalHaptics.current

    LaunchedEffect(mode) {
        if (mode == AddMode.AUTO) onScan()
    }

    LaunchedEffect(driverId) {
        if (transport == TransportType.TCP) return@LaunchedEffect
        val preferred = defaultTransportFor(driverId, bonded = transport == TransportType.SPP)
        val shouldSwitch = !supportsTransport(driverId, transport) ||
            (Drivers.builtinSpec(driverId) != null && supportsTransport(driverId, preferred))
        if (shouldSwitch) {
            transport = preferred.takeIf { supportsTransport(driverId, it) }
                ?: if (supportsTransport(driverId, TransportType.SPP)) {
                    TransportType.SPP
                } else {
                    TransportType.BLE
                }
        }
    }

    fun pick(device: DiscoveredPrinter, driver: String) {
        name = device.displayName
        address = device.address
        selectedAddress = device.address
        transport = defaultTransportFor(driver, device.bonded)
        driverId = driver
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.printers_add)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = when (mode) {
                        AddMode.AUTO -> tr(R.string.printers_auto_hint)
                        AddMode.MODEL -> tr(R.string.printers_model_hint)
                        AddMode.MANUAL -> tr(R.string.printers_manual_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (errorText != null) {
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (mode != AddMode.MANUAL) {
                    OutlinedButton(onClick = onScan, enabled = !scanning) {
                        if (scanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize),
                            )
                        }
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(
                            if (scanning) tr(R.string.printers_scanning) else tr(R.string.printers_scan),
                        )
                    }
                }
                if (mode != AddMode.AUTO) {
                    Text(
                        text = tr(R.string.printers_model),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    ModelSelectorCard(
                        driverId = driverId,
                        extraModels = extraModels,
                        onClick = {
                            haptics.perform(HapticEvent.Pick)
                            showModelPicker = true
                        },
                    )
                }
                if (mode != AddMode.MANUAL) {
                    if (discovered.isNotEmpty()) {
                        HorizontalDivider()
                        Text(
                            text = tr(R.string.printers_discovered),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        discovered.forEach { device ->
                            DiscoveredRow(
                                device = device,
                                selected = selectedAddress == device.address,
                                actionIcon = if (mode == AddMode.AUTO) {
                                    Icons.Outlined.Add
                                } else {
                                    Icons.Outlined.Check
                                },
                                actionLabel = tr(R.string.printers_add),
                                onAction = {
                                    haptics.perform(HapticEvent.Pick)
                                    val detectedDriver =
                                        PrinterModels.detect(device.displayName)?.driverId
                                    if (mode == AddMode.AUTO) {
                                        val chosenDriver = detectedDriver ?: driverId
                                        val adjustedSize = if (labelSize.isRoll) {
                                            LabelSize(
                                                labelSize.widthMm.takeIf {
                                                    it in LabelSize.MIN_WIDTH_MM..effectiveMaxWidth
                                                } ?: effectiveMaxWidth,
                                                0,
                                            )
                                        } else {
                                            LabelSize(
                                                labelSize.widthMm.coerceIn(
                                                    LabelSize.MIN_WIDTH_MM,
                                                    effectiveMaxWidth,
                                                ),
                                                labelSize.heightMm.coerceIn(
                                                    LabelSize.MIN_HEIGHT_MM,
                                                    effectiveMaxHeight,
                                                ),
                                            )
                                        }
                                        onConfirm(
                                            device.displayName,
                                            device.address,
                                            defaultTransportFor(chosenDriver, device.bonded),
                                            chosenDriver,
                                            adjustedSize,
                                            9100,
                                            effectiveMaxWidth,
                                            effectiveMaxHeight,
                                        )
                                    } else {
                                        pick(device, detectedDriver ?: driverId)
                                    }
                                },
                            )
                        }
                    }
                }
                HorizontalDivider()
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr(R.string.printers_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = {
                        address = it
                        selectedAddress = null
                    },
                    label = { Text(if (transport == TransportType.TCP) tr(R.string.printers_address_tcp) else tr(R.string.printers_address)) },
                    placeholder = { Text(if (transport == TransportType.TCP) "192.0.2.10" else "66:22:33:44:55:66") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (mode == AddMode.MANUAL) {
                    Text(
                        text = tr(R.string.printers_transport),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = transport == TransportType.SPP,
                            enabled = supportsTransport(driverId, TransportType.SPP),
                            onClick = {
                                haptics.perform(HapticEvent.Pick)
                                transport = TransportType.SPP
                            },
                            label = { Text(tr(R.string.printers_transport_spp)) },
                        )
                        FilterChip(
                            selected = transport == TransportType.BLE,
                            enabled = supportsTransport(driverId, TransportType.BLE),
                            onClick = {
                                haptics.perform(HapticEvent.Pick)
                                transport = TransportType.BLE
                            },
                            label = { Text(tr(R.string.printers_transport_ble)) },
                        )
                        FilterChip(
                            selected = transport == TransportType.TCP,
                            onClick = {
                                haptics.perform(HapticEvent.Pick)
                                transport = TransportType.TCP
                            },
                            label = { Text(tr(R.string.printers_transport_tcp)) },
                        )
                    }
                    if (transport == TransportType.TCP) {
                        OutlinedTextField(
                            value = port,
                            onValueChange = { port = it.filter(Char::isDigit).take(5) },
                            label = { Text(tr(R.string.printers_port)) },
                            singleLine = true,
                            isError = portInvalid,
                            supportingText = if (portInvalid) {
                                { Text(tr(R.string.printers_port_invalid)) }
                            } else {
                                null
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    HorizontalDivider()
                    Text(
                        text = tr(R.string.printers_driver),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        (listOf(
                            Drivers.ESC_POS_58,
                            Drivers.ESC_POS_80,
                            Drivers.PHOMEMO_M110,
                            Drivers.PHOMEMO_M220,
                            Drivers.PHOMEMO_M221,
                            Drivers.TSPL_58,
                            Drivers.TSPL_80,
                            Drivers.CPCL_58,
                            Drivers.CPCL_80,
                            Drivers.NIIMBOT_B1,
                            Drivers.NIIMBOT_B21S,
                            Drivers.NIIMBOT_D11,
                            Drivers.NIIMBOT_D110,
                            Drivers.CAT_MEOW,
                        ) + extraModels.map { it.driverId }).forEach { id ->
                            val label = extraModels.firstOrNull { it.driverId == id }?.name ?: driverLabel(id)
                            FilterChip(
                                selected = driverId == id,
                                onClick = {
                                    haptics.perform(HapticEvent.Pick)
                                    driverId = id
                                    labelSize = LabelSize.ROLL
                                },
                                label = { Text(label) },
                            )
                        }
                    }
                }
                HorizontalDivider()
                Text(
                    text = tr(R.string.printers_label_size),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = tr(R.string.printers_label_limits),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = maxWidthText,
                        onValueChange = {
                            maxWidthText = it.filter(Char::isDigit).take(5)
                            maxWidthTouched = true
                        },
                        label = { Text(tr(R.string.printers_label_max_width)) },
                        suffix = { Text("mm") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = maxHeightText,
                        onValueChange = {
                            maxHeightText = it.filter(Char::isDigit).take(5)
                        },
                        label = { Text(tr(R.string.printers_label_max_height)) },
                        suffix = { Text("mm") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = tr(R.string.printers_label_limits_hint, headWidthMm),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                key(driverId) {
                    LabelSizePicker(
                        widthMm = labelSize.widthMm,
                        heightMm = labelSize.heightMm,
                        maxWidthMm = effectiveMaxWidth,
                        maxHeightMm = effectiveMaxHeight,
                        headWidthMm = headWidthMm,
                        paperWidthDots = Drivers.paperWidthDots(driverId),
                        onChange = { labelSize = it },
                    )
                }
                Spacer(Modifier.height(2.dp))
            }
        },
        confirmButton = {
            TextButton(
                enabled = address.isNotBlank() && !portInvalid,
                onClick = {
                    val maxWidth = effectiveMaxWidth
                    val maxHeight = effectiveMaxHeight
                    val adjustedSize = if (labelSize.isRoll) {
                        LabelSize(
                            labelSize.widthMm.takeIf {
                                it in LabelSize.MIN_WIDTH_MM..maxWidth
                            } ?: maxWidth,
                            0,
                        )
                    } else {
                        LabelSize(
                            labelSize.widthMm.coerceIn(LabelSize.MIN_WIDTH_MM, maxWidth),
                            labelSize.heightMm.coerceIn(LabelSize.MIN_HEIGHT_MM, maxHeight),
                        )
                    }
                    onConfirm(
                        name.ifBlank { address },
                        address,
                        transport,
                        driverId,
                        adjustedSize,
                        port.toIntOrNull() ?: 9100,
                        maxWidth,
                        maxHeight,
                    )
                },
            ) {
                Text(tr(R.string.printers_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr(R.string.printers_cancel))
            }
        },
    )
    if (showModelPicker) {
        SupportedModelsDialog(
            selectedDriver = driverId,
            extraModels = extraModels,
            initialManufacturer = PrinterModels.manufacturerFor(driverId)
                .takeIf { it != PrinterManufacturer.GENERIC },
            onDismiss = { showModelPicker = false },
            onSelect = { model ->
                showModelPicker = false
                haptics.perform(HapticEvent.Pick)
                driverId = model.driverId
                labelSize = LabelSize.ROLL
                transport = transportAfterModelChange(
                    driverId = model.driverId,
                    current = transport,
                    bonded = prefill?.bonded == true,
                )
            },
        )
    }
}

@Composable
fun manufacturerLabel(manufacturer: PrinterManufacturer): String = when (manufacturer) {
    PrinterManufacturer.PHOMEMO -> tr(R.string.printers_manufacturer_phomemo)
    PrinterManufacturer.NIIMBOT -> tr(R.string.printers_manufacturer_niimbot)
    PrinterManufacturer.CAT_MEOW -> tr(R.string.printers_manufacturer_cat)
    PrinterManufacturer.V5 -> tr(R.string.printers_manufacturer_v5)
    PrinterManufacturer.LUCK -> tr(R.string.printers_manufacturer_luck)
    PrinterManufacturer.MARKLIFE -> tr(R.string.printers_manufacturer_marklife)
    PrinterManufacturer.PERIPAGE -> tr(R.string.printers_manufacturer_peripage)
    PrinterManufacturer.TOPRINT -> tr(R.string.printers_manufacturer_toprint)
    PrinterManufacturer.ELEPH -> tr(R.string.printers_manufacturer_eleph)
    PrinterManufacturer.FUNNY_LX -> tr(R.string.printers_manufacturer_funny_lx)
    PrinterManufacturer.INSTAPRINT -> tr(R.string.printers_manufacturer_instaprint)
    PrinterManufacturer.YK_ASTRA -> tr(R.string.printers_manufacturer_yk_astra)
    PrinterManufacturer.ESC_POS -> tr(R.string.printers_manufacturer_escpos)
    PrinterManufacturer.TSPL -> tr(R.string.printers_manufacturer_tspl)
    PrinterManufacturer.CPCL -> tr(R.string.printers_manufacturer_cpcl)
    PrinterManufacturer.PLUGIN -> tr(R.string.printers_manufacturer_plugin)
    PrinterManufacturer.GENERIC -> tr(R.string.printers_manufacturer_other)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabelSizePicker(
    widthMm: Int,
    heightMm: Int,
    maxWidthMm: Int,
    maxHeightMm: Int,
    headWidthMm: Int,
    paperWidthDots: Int,
    onChange: (LabelSize) -> Unit,
) {
    val presets = remember(maxWidthMm, maxHeightMm) {
        LabelPresets.forPaperWidth(maxWidthMm * DOTS_PER_MM)
            .filter { it.heightMm <= maxHeightMm }
    }
    val isRoll = heightMm <= 0
    val isPreset = presets.any { it.widthMm == widthMm && it.heightMm == heightMm }
    var customOpen by remember { mutableStateOf(!isPreset && !isRoll) }
    var widthText by remember {
        mutableStateOf((if (widthMm <= 0) maxWidthMm else widthMm).toString())
    }
    var heightText by remember { mutableStateOf(if (heightMm > 0) heightMm.toString() else "") }
    var rollWidthText by remember {
        mutableStateOf((if (widthMm <= 0) maxWidthMm else widthMm).toString())
    }

    fun applyCustom(widthValue: String, heightValue: String) {
        val width = widthValue.toIntOrNull() ?: return
        val height = heightValue.toIntOrNull() ?: return
        if (width !in LabelSize.MIN_WIDTH_MM..maxWidthMm) return
        if (height !in LabelSize.MIN_HEIGHT_MM..maxHeightMm) return
        val size = LabelSize(width, height)
        if (!size.fitsBitmapBudget(paperWidthDots)) return
        onChange(size)
    }

    val parsedRollWidth = rollWidthText.toIntOrNull()
    val rollInRange = parsedRollWidth != null &&
        parsedRollWidth in LabelSize.MIN_WIDTH_MM..maxWidthMm
    val rollFits = rollInRange &&
        LabelSize(parsedRollWidth!!, 0).fitsBitmapBudget(paperWidthDots)
    val rollError = if (isRoll && !customOpen) {
        when {
            !rollInRange -> tr(
                R.string.printers_label_invalid_roll_width,
                LabelSize.MIN_WIDTH_MM,
                maxWidthMm,
            )
            !rollFits -> tr(R.string.printers_label_roll_too_large, LabelSize.maxRollWidthMm())
            else -> null
        }
    } else {
        null
    }
    val parsedCustomWidth = widthText.toIntOrNull()
    val parsedCustomHeight = heightText.toIntOrNull()
    val customInRange = parsedCustomWidth != null &&
        parsedCustomWidth in LabelSize.MIN_WIDTH_MM..maxWidthMm &&
        parsedCustomHeight != null &&
        parsedCustomHeight in LabelSize.MIN_HEIGHT_MM..maxHeightMm
    val customFits = customInRange &&
        LabelSize(parsedCustomWidth!!, parsedCustomHeight!!).fitsBitmapBudget(paperWidthDots)
    val customError = if (customOpen) {
        when {
            !customInRange -> tr(
                R.string.printers_label_invalid_custom,
                LabelSize.MIN_WIDTH_MM,
                maxWidthMm,
                LabelSize.MIN_HEIGHT_MM,
                maxHeightMm,
            )
            !customFits -> tr(
                R.string.printers_label_too_large,
                parsedCustomWidth ?: maxWidthMm,
                LabelSize.maxHeightMmFor(parsedCustomWidth ?: maxWidthMm, paperWidthDots),
            )
            else -> null
        }
    } else {
        null
    }
    val effectiveWidthMm = if (widthMm <= 0) maxWidthMm else widthMm

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = isRoll && !customOpen,
            onClick = {
                customOpen = false
                val upper = minOf(maxWidthMm, LabelSize.maxRollWidthMm())
                val width = rollWidthText.toIntOrNull()
                    ?.coerceIn(LabelSize.MIN_WIDTH_MM, upper)
                    ?: upper
                rollWidthText = width.toString()
                widthText = width.toString()
                heightText = ""
                onChange(LabelSize(width, 0))
            },
            label = { Text(tr(R.string.printers_label_roll)) },
        )
        presets.forEach { preset ->
            FilterChip(
                selected = !customOpen && widthMm == preset.widthMm && heightMm == preset.heightMm,
                onClick = {
                    customOpen = false
                    rollWidthText = preset.widthMm.toString()
                    widthText = preset.widthMm.toString()
                    heightText = preset.heightMm.toString()
                    onChange(preset)
                },
                label = {
                    Text(tr(R.string.printers_label_size_mm, preset.widthMm, preset.heightMm))
                },
            )
        }
        FilterChip(
            selected = customOpen,
            onClick = { customOpen = true },
            label = { Text(tr(R.string.printers_label_custom)) },
        )
    }

    if (isRoll && !customOpen) {
        OutlinedTextField(
            value = rollWidthText,
            onValueChange = {
                rollWidthText = it.filter(Char::isDigit).take(5)
                val width = rollWidthText.toIntOrNull() ?: return@OutlinedTextField
                val size = LabelSize(width, 0)
                if (width in LabelSize.MIN_WIDTH_MM..maxWidthMm &&
                    size.fitsBitmapBudget(paperWidthDots)
                ) {
                    widthText = width.toString()
                    onChange(size)
                }
            },
            label = { Text(tr(R.string.printers_label_roll_width)) },
            suffix = { Text("mm") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = rollError ?: tr(R.string.printers_label_roll_range, maxWidthMm),
            style = MaterialTheme.typography.bodySmall,
            color = if (rollError != null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }

    if (customOpen) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = widthText,
                onValueChange = {
                    widthText = it.filter(Char::isDigit).take(5)
                    applyCustom(widthText, heightText)
                },
                label = { Text(tr(R.string.printers_label_width)) },
                suffix = { Text("mm") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.weight(1f),
            )
            Text("×")
            OutlinedTextField(
                value = heightText,
                onValueChange = {
                    heightText = it.filter(Char::isDigit).take(5)
                    applyCustom(widthText, heightText)
                },
                label = { Text(tr(R.string.printers_label_height)) },
                suffix = { Text("mm") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = customError ?: tr(R.string.printers_label_range, maxWidthMm, maxHeightMm),
            style = MaterialTheme.typography.bodySmall,
            color = if (customError != null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }

    LabelShapePreview(widthMm = widthMm, heightMm = heightMm, maxWidthMm = maxWidthMm)
    if (effectiveWidthMm > headWidthMm) {
        Text(
            text = tr(
                R.string.printers_label_wider_than_head,
                effectiveWidthMm,
                headWidthMm,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/** Schematic rectangle that shows the label's aspect ratio while picking a size. */
@Composable
private fun LabelShapePreview(widthMm: Int, heightMm: Int, maxWidthMm: Int) {
    val effectiveWidth = if (widthMm <= 0) maxWidthMm else widthMm
    val ratio = if (heightMm > 0) {
        (effectiveWidth.toFloat() / heightMm).coerceIn(0.25f, 4f)
    } else {
        1.6f
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(110.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .heightIn(max = 104.dp)
                .aspectRatio(ratio)
                .clip(MaterialTheme.shapes.small)
                .background(Color.White)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = MaterialTheme.shapes.small,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (heightMm > 0) {
                    tr(R.string.printers_label_size_mm, effectiveWidth, heightMm)
                } else {
                    tr(R.string.printers_label_roll_size_mm, effectiveWidth)
                },
                style = MaterialTheme.typography.labelSmall,
                color = Color.Black,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrinterSettingsDialog(
    printer: PrinterConfig,
    batteryDisplay: BatteryDisplay,
    extraModels: List<PrinterModel>,
    busy: Boolean,
    progress: Float?,
    status: PrinterStatus?,
    statusBusy: Boolean,
    statusError: String?,
    errorText: String?,
    onQueryStatus: (PrinterConfig) -> Unit,
    onDismiss: () -> Unit,
    onTest: (PrinterConfig) -> Unit,
    onSave: (PrinterConfig) -> Unit,
) {
    var name by remember(printer.id) { mutableStateOf(printer.name) }
    var driverId by remember(printer.id) { mutableStateOf(printer.driverId) }
    var transport by remember(printer.id) { mutableStateOf(printer.transport) }
    var port by remember(printer.id) { mutableStateOf(printer.port.toString()) }
    var showModelPicker by remember(printer.id) { mutableStateOf(false) }
    var labelSize by remember(printer.id) { mutableStateOf(printer.labelSize) }
    var align by remember(printer.id) { mutableStateOf(printer.labelAlign) }
    var offsetX by remember(printer.id) { mutableStateOf(printer.offsetXMm.toString()) }
    var offsetY by remember(printer.id) { mutableStateOf(printer.offsetYMm.toString()) }
    val initialHeadWidth = Drivers.paperWidthDots(printer.driverId) / DOTS_PER_MM
    var maxWidthText by remember(printer.id) {
        mutableStateOf(
            (if (printer.labelMaxWidthMm > 0) printer.labelMaxWidthMm else initialHeadWidth)
                .coerceAtLeast(LabelSize.MIN_WIDTH_MM)
                .toString(),
        )
    }
    var maxHeightText by remember(printer.id) {
        mutableStateOf(printer.maxLabelHeightMm.toString())
    }
    val driverMaxWidthMm = Drivers.paperWidthDots(driverId) / DOTS_PER_MM
    val portInvalid = transport == TransportType.TCP &&
        port.toIntOrNull()?.let { PrinterRules.isValidPort(it) } != true
    val effectiveMaxWidth = maxWidthText.toIntOrNull()
        ?.takeIf { it >= LabelSize.MIN_WIDTH_MM }
        ?: driverMaxWidthMm
    val effectiveMaxHeight = maxHeightText.toIntOrNull()
        ?.takeIf { it >= LabelSize.MIN_HEIGHT_MM }
        ?: printer.maxLabelHeightMm

    fun selectDriver(id: String) {
        val previousHeadWidth = Drivers.paperWidthDots(driverId) / DOTS_PER_MM
        val headWidth = Drivers.paperWidthDots(id) / DOTS_PER_MM
        driverId = id
        if (transport != TransportType.TCP && !supportsTransport(id, transport)) {
            transport = defaultTransportFor(id, bonded = transport == TransportType.SPP)
        }
        if (id == Drivers.PHOMEMO_M220) align = Align.END
        val typedWidth = maxWidthText.toIntOrNull()
        // Keep a manually entered limit; only follow the head when the field still holds
        // the previous driver's default width.
        if (typedWidth == null || typedWidth == previousHeadWidth) {
            maxWidthText = headWidth.toString()
        }
        val maxWidth = (maxWidthText.toIntOrNull() ?: headWidth)
            .coerceAtLeast(LabelSize.MIN_WIDTH_MM)
        val maxHeight = (maxHeightText.toIntOrNull() ?: LabelSize.MAX_HEIGHT_MM)
            .coerceAtLeast(LabelSize.MIN_HEIGHT_MM)
        if (labelSize.isRoll) {
            val rollWidth = labelSize.widthMm.takeIf { it in LabelSize.MIN_WIDTH_MM..maxWidth }
                ?: maxWidth
            labelSize = LabelSize(rollWidth, 0)
        } else {
            labelSize = LabelSize(
                labelSize.widthMm.coerceIn(LabelSize.MIN_WIDTH_MM, maxWidth),
                labelSize.heightMm.coerceIn(LabelSize.MIN_HEIGHT_MM, maxHeight),
            )
        }
    }

    fun current(): PrinterConfig {
        val headWidth = Drivers.paperWidthDots(driverId) / DOTS_PER_MM
        val maxWidth = maxWidthText.toIntOrNull()
            ?.takeIf { it >= LabelSize.MIN_WIDTH_MM }
            ?: headWidth
        val maxHeight = maxHeightText.toIntOrNull()
            ?.takeIf { it >= LabelSize.MIN_HEIGHT_MM }
            ?: printer.maxLabelHeightMm.coerceAtLeast(LabelSize.MIN_HEIGHT_MM)
        val adjustedSize = if (labelSize.isRoll) {
            LabelSize(
                labelSize.widthMm.takeIf { it in LabelSize.MIN_WIDTH_MM..maxWidth } ?: maxWidth,
                0,
            )
        } else {
            LabelSize(
                labelSize.widthMm.coerceIn(LabelSize.MIN_WIDTH_MM, maxWidth),
                labelSize.heightMm.coerceIn(LabelSize.MIN_HEIGHT_MM, maxHeight),
            )
        }
        return printer.copy(
            name = name.trim().ifBlank { printer.name },
            driverId = driverId,
            transport = transport,
            port = port.toIntOrNull() ?: printer.port,
            labelSize = adjustedSize,
            labelAlign = align,
            offsetXMm = offsetX.toIntOrNull()?.coerceIn(-MAX_OFFSET_MM, MAX_OFFSET_MM) ?: 0,
            offsetYMm = offsetY.toIntOrNull()?.coerceIn(-MAX_OFFSET_MM, MAX_OFFSET_MM) ?: 0,
            labelMaxWidthMm = maxWidth,
            labelMaxHeightMm = maxHeight,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.printers_settings_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = (if (printer.address.isBlank()) {
                        transportLabel(transport)
                    } else {
                        printer.address
                    }) + " · " + driverLabel(driverId),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (errorText != null) {
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr(R.string.printers_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                HorizontalDivider()
                Text(
                    text = tr(R.string.printers_transport),
                    style = MaterialTheme.typography.titleSmall,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(TransportType.SPP, TransportType.BLE, TransportType.TCP).forEach { option ->
                        FilterChip(
                            selected = transport == option,
                            enabled = supportsTransport(driverId, option),
                            onClick = { transport = option },
                            label = { Text(transportLabel(option)) },
                        )
                    }
                }
                if (transport == TransportType.TCP) {
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit).take(5) },
                        label = { Text(tr(R.string.printers_port)) },
                        singleLine = true,
                        isError = portInvalid,
                        supportingText = if (portInvalid) {
                            { Text(tr(R.string.printers_port_invalid)) }
                        } else {
                            null
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = tr(R.string.printers_model),
                    style = MaterialTheme.typography.titleSmall,
                )
                ModelSelectorCard(
                    driverId = driverId,
                    extraModels = extraModels,
                    onClick = { showModelPicker = true },
                )
                HorizontalDivider()
                Text(
                    text = tr(R.string.printers_label_size),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = tr(R.string.printers_label_limits),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = maxWidthText,
                        onValueChange = { maxWidthText = it.filter(Char::isDigit).take(5) },
                        label = { Text(tr(R.string.printers_label_max_width)) },
                        suffix = { Text("mm") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = maxHeightText,
                        onValueChange = { maxHeightText = it.filter(Char::isDigit).take(5) },
                        label = { Text(tr(R.string.printers_label_max_height)) },
                        suffix = { Text("mm") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = tr(
                        R.string.printers_label_limits_hint,
                        driverMaxWidthMm,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LabelSizePicker(
                    widthMm = labelSize.widthMm,
                    heightMm = labelSize.heightMm,
                    maxWidthMm = effectiveMaxWidth,
                    maxHeightMm = effectiveMaxHeight,
                    headWidthMm = driverMaxWidthMm,
                    paperWidthDots = Drivers.paperWidthDots(driverId),
                    onChange = { labelSize = it },
                )
                Text(
                    text = tr(R.string.printers_label_align),
                    style = MaterialTheme.typography.titleSmall,
                )
                val options = listOf(Align.START, Align.CENTER, Align.END)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    options.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = align == option,
                            onClick = { align = option },
                            shape = SegmentedButtonDefaults.itemShape(index, options.size),
                            icon = {},
                            label = { Text(tr(alignLabelRes(option))) },
                        )
                    }
                }
                Text(
                    text = tr(R.string.printers_label_offsets),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = offsetX,
                        onValueChange = {
                            offsetX = it.filter { c -> c.isDigit() || c == '-' }.take(4)
                        },
                        label = { Text("X") },
                        suffix = { Text("mm") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = offsetY,
                        onValueChange = {
                            offsetY = it.filter { c -> c.isDigit() || c == '-' }.take(4)
                        },
                        label = { Text("Y") },
                        suffix = { Text("mm") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = tr(R.string.printers_label_offsets_hint, MAX_OFFSET_MM),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider()
                Text(
                    text = tr(R.string.printers_status_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                if (Drivers.usesPhomemoProtocol(driverId) || Drivers.usesNiimbotProtocol(driverId)) {
                    OutlinedButton(
                        onClick = { onQueryStatus(current()) },
                        enabled = !statusBusy && !portInvalid,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (statusBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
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
                        Text(
                            if (statusBusy) {
                                tr(R.string.printers_status_reading)
                            } else {
                                tr(R.string.printers_status_read)
                            },
                        )
                    }
                    if (statusBusy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (status != null) {
                        if (status.isEmpty) {
                            Text(
                                text = tr(R.string.printers_status_no_answer),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                status.batteryPercent?.let { percent ->
                                    BatteryIndicator(
                                        percent = percent,
                                        display = batteryDisplay,
                                        text = tr(R.string.printers_status_battery, percent),
                                        textStyle = MaterialTheme.typography.bodyMedium,
                                        textColor = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                status.firmwareVersion?.let { version ->
                                    Text(
                                        text = tr(R.string.printers_status_firmware, version),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                status.paperOk?.let { ok ->
                                    Text(
                                        text = tr(
                                            if (ok) {
                                                R.string.printers_status_paper_ok
                                            } else {
                                                R.string.printers_status_paper_missing
                                            },
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                status.lidOpen?.let { open ->
                                    Text(
                                        text = tr(
                                            if (open) {
                                                R.string.printers_status_lid_open
                                            } else {
                                                R.string.printers_status_lid_closed
                                            },
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                if (status.tagRead == false && status.roll?.tagPresent != true) {
                                    Text(
                                        text = tr(R.string.printers_status_tag_missing),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                status.serialNumber?.let { serial ->
                                    Text(
                                        text = tr(R.string.printers_status_serial, serial),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                status.roll?.let { roll ->
                                    RollStatusBlock(
                                        roll = roll,
                                        onApplySize = { widthMm, heightMm ->
                                            val widthLimit = minOf(driverMaxWidthMm, effectiveMaxWidth)
                                            val heightLimit = effectiveMaxHeight
                                            labelSize = LabelSize(
                                                widthMm = widthMm.coerceIn(
                                                    LabelSize.MIN_WIDTH_MM,
                                                    widthLimit.coerceAtLeast(LabelSize.MIN_WIDTH_MM),
                                                ),
                                                heightMm = heightMm.coerceIn(
                                                    LabelSize.MIN_HEIGHT_MM,
                                                    heightLimit.coerceAtLeast(LabelSize.MIN_HEIGHT_MM),
                                                ),
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                    statusError?.let { error ->
                        Text(
                            text = tr(R.string.printers_status_error, error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                } else {
                    Text(
                        text = tr(R.string.printers_status_unsupported),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = { onTest(current()) },
                    enabled = !busy && !portInvalid,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Print,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(if (busy) tr(R.string.printers_sending) else tr(R.string.printers_test))
                }
                if (busy) {
                    LinearProgressIndicator(
                        progress = { progress ?: 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !portInvalid,
                onClick = { onSave(current()) },
            ) {
                Text(tr(R.string.printers_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr(R.string.printers_cancel))
            }
        },
    )
    if (showModelPicker) {
        SupportedModelsDialog(
            selectedDriver = driverId,
            extraModels = extraModels,
            initialManufacturer = PrinterModels.manufacturerFor(driverId)
                .takeIf { it != PrinterManufacturer.GENERIC },
            onDismiss = { showModelPicker = false },
            onSelect = { model ->
                showModelPicker = false
                selectDriver(model.driverId)
            },
        )
    }
}

@Composable
private fun RollStatusBlock(
    roll: DetectedRoll,
    onApplySize: (widthMm: Int, heightMm: Int) -> Unit,
) {
    if (roll.hasSize) {
        Text(
            text = tr(
                R.string.printers_status_roll_detected,
                formatMm(roll.widthMm ?: 0f),
                formatMm(roll.lengthMm ?: 0f),
            ),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
    } else if (roll.tagPresent) {
        Text(
            text = tr(R.string.printers_status_roll_tag_only),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    roll.gapMm?.takeIf { it > 0f }?.let { gap ->
        Text(
            text = tr(R.string.printers_status_roll_gap, formatMm(gap)),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    roll.labelsLeft?.let { left ->
        val total = roll.labelsTotal ?: (left + (roll.labelsUsed ?: 0))
        Text(
            text = tr(R.string.printers_status_roll_left, left, total),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    labelTypeName(roll.labelType)?.let { type ->
        Text(
            text = tr(R.string.printers_status_roll_type, type),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    roll.tagBarcode?.takeIf { it.isNotBlank() }?.let { barcode ->
        Text(
            text = tr(R.string.printers_status_roll_tag, barcode),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (roll.hasSize) {
        val widthMm = (roll.widthMm ?: 0f).roundToInt().coerceAtLeast(LabelSize.MIN_WIDTH_MM)
        val heightMm = (roll.lengthMm ?: 0f).roundToInt().coerceAtLeast(LabelSize.MIN_HEIGHT_MM)
        OutlinedButton(
            onClick = { onApplySize(widthMm, heightMm) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(tr(R.string.printers_status_roll_apply))
        }
    }
}

@Composable
private fun labelTypeName(labelType: Int?): String? {
    val res = when (labelType) {
        1 -> R.string.printers_status_roll_type_gaps
        2 -> R.string.printers_status_roll_type_black
        3 -> R.string.printers_status_roll_type_continuous
        4 -> R.string.printers_status_roll_type_perforated
        5 -> R.string.printers_status_roll_type_transparent
        6 -> R.string.printers_status_roll_type_pvc
        10 -> R.string.printers_status_roll_type_black_gap
        11 -> R.string.printers_status_roll_type_tube
        else -> null
    } ?: return null
    return tr(res)
}

private fun formatMm(value: Float): String {
    val rounded = kotlin.math.round(value * 10f) / 10f
    return if (rounded == rounded.toInt().toFloat()) {
        rounded.toInt().toString()
    } else {
        rounded.toString()
    }
}

@Composable
private fun alignLabelRes(align: Align): Int = when (align) {
    Align.START -> R.string.printers_align_left
    Align.CENTER -> R.string.printers_align_center
    Align.END -> R.string.printers_align_right
}

private const val MAX_OFFSET_MM = 15

@Composable
private fun labelSizeText(size: LabelSize, paperWidthDots: Int): String =
    if (size.isRoll) {
        val widthMm = if (size.widthMm > 0) size.widthMm else paperWidthDots / DOTS_PER_MM
        tr(R.string.printers_label_roll_size_mm, widthMm)
    } else {
        tr(R.string.printers_label_size_mm, size.widthMm, size.heightMm)
    }

@Composable
private fun transportLabel(transport: TransportType): String = when (transport) {
    TransportType.SPP -> tr(R.string.printers_transport_spp)
    TransportType.BLE -> tr(R.string.printers_transport_ble)
    TransportType.TCP -> tr(R.string.printers_transport_tcp)
}

@Composable
private fun ModelSelectorCard(
    driverId: String,
    extraModels: List<PrinterModel>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val model = PrinterModels.fromDriver(driverId)
        ?: extraModels.firstOrNull { it.driverId == driverId }
    val title = model?.name ?: driverLabel(driverId)
    val widthMm = Drivers.paperWidthDots(driverId) / DOTS_PER_MM
    val subtitle = tr(R.string.printers_model_subtitle, widthMm, protocolLabel(driverId))
    OutlinedCard(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Print,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tr(R.string.printers_selected_model),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ModelTestStatusBadge(
                    driverId = driverId,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            TextButton(onClick = onClick) {
                Text(tr(R.string.printers_change_model))
            }
        }
    }
}

@Composable
fun driverLabel(driverId: String): String = when (driverId) {
    Drivers.ESC_POS_58 -> tr(R.string.printers_driver_58)
    Drivers.ESC_POS_80 -> tr(R.string.printers_driver_80)
    Drivers.PHOMEMO_M220 -> tr(R.string.printers_driver_m220)
    Drivers.PHOMEMO_M221 -> tr(R.string.printers_driver_m221)
    Drivers.PHOMEMO_M110 -> tr(R.string.printers_driver_m110)
    Drivers.NIIMBOT_B1 -> tr(R.string.printers_driver_niimbot_b1)
    Drivers.NIIMBOT_B21S -> tr(R.string.printers_driver_niimbot_b21s)
    Drivers.NIIMBOT_D11 -> tr(R.string.printers_driver_niimbot_d11)
    Drivers.NIIMBOT_D110 -> tr(R.string.printers_driver_niimbot_d110)
    Drivers.CAT_MEOW -> tr(R.string.printers_driver_cat_meow)
    Drivers.TSPL_58 -> "TSPL 58 mm"
    Drivers.TSPL_80 -> "TSPL 80 mm"
    Drivers.CPCL_58 -> "CPCL 58 mm"
    Drivers.CPCL_80 -> "CPCL 80 mm"
    else -> PrinterModels.fromDriver(driverId)?.name
        ?: if (Drivers.isTemplateDriver(driverId) || Drivers.isPluginDriver(driverId)) {
            driverId
        } else {
            tr(R.string.printers_driver_58)
        }
}

@Composable
fun protocolLabel(driverId: String): String = when {
    Drivers.isTemplateDriver(driverId) -> tr(R.string.printers_protocol_pack)
    Drivers.isPluginDriver(driverId) -> tr(R.string.printers_protocol_apk_plugin)
    else -> protocolName(driverId)
}

internal fun protocolName(driverId: String): String {
    Drivers.protocolFamily(driverId)?.let { family ->
        return when (family) {
            PrinterProtocolFamily.ESC_POS -> "ESC/POS"
            PrinterProtocolFamily.TSPL,
            PrinterProtocolFamily.TOPRINT_TSPL,
            PrinterProtocolFamily.ELEPH_TSPL,
            -> "TSPL"
            PrinterProtocolFamily.CPCL -> "CPCL"
            PrinterProtocolFamily.CAT_TINY -> "Cat / Meow"
            PrinterProtocolFamily.V5G -> "V5G"
            PrinterProtocolFamily.V5X -> "V5X"
            PrinterProtocolFamily.V5C -> "V5C"
            PrinterProtocolFamily.NIIMBOT -> "Niimbot"
            PrinterProtocolFamily.PHOMEMO,
            PrinterProtocolFamily.PHOMEMO_P12,
            PrinterProtocolFamily.PHOMEMO_D,
            PrinterProtocolFamily.PHOMEMO_M04,
            -> "Phomemo"
            PrinterProtocolFamily.PRINTMASTER -> "PrintMaster"
            PrinterProtocolFamily.LUCK_NORMAL -> "Luck"
            PrinterProtocolFamily.LUCK_A4 -> "Luck A4"
            PrinterProtocolFamily.PERIPAGE -> "PeriPage"
            PrinterProtocolFamily.MARKLIFE_L11 -> "Marklife L11"
            PrinterProtocolFamily.MARKLIFE_X2 -> "Marklife X2"
            PrinterProtocolFamily.MARKLIFE_P50 -> "Marklife P50"
            PrinterProtocolFamily.MARKLIFE_S8 -> "Marklife S8"
            PrinterProtocolFamily.TOPRINT_HPRT_ESC -> "HPRT ESC"
            PrinterProtocolFamily.ELEPH_ESC -> "ELEPH ESC"
            PrinterProtocolFamily.FUNNY_LX -> "Funny LX"
            PrinterProtocolFamily.INSTAPRINT -> "InstaPrint"
            PrinterProtocolFamily.YK_ASTRA -> "YK Astra"
        }
    }
    return when {
        Drivers.isTemplateDriver(driverId) -> "Protocol pack"
        Drivers.isPluginDriver(driverId) -> "APK plugin"
        Drivers.usesPhomemoProtocol(driverId) -> "Phomemo"
        Drivers.usesNiimbotProtocol(driverId) -> "Niimbot"
        Drivers.usesCatProtocol(driverId) -> "Cat / Meow"
        Drivers.usesTsplProtocol(driverId) -> "TSPL"
        Drivers.usesCpclProtocol(driverId) -> "CPCL"
        else -> "ESC/POS"
    }
}

/** Built-in catalog families that only talk over one Bluetooth transport. */
private val BLE_ONLY_FAMILIES = setOf(
    PrinterProtocolFamily.V5G,
    PrinterProtocolFamily.V5X,
    PrinterProtocolFamily.V5C,
    PrinterProtocolFamily.NIIMBOT,
    PrinterProtocolFamily.MARKLIFE_L11,
    PrinterProtocolFamily.MARKLIFE_X2,
    PrinterProtocolFamily.MARKLIFE_P50,
    PrinterProtocolFamily.FUNNY_LX,
)

private val SPP_ONLY_FAMILIES = setOf(
    PrinterProtocolFamily.PERIPAGE,
    PrinterProtocolFamily.MARKLIFE_S8,
)

private fun isBleOnlyDriver(driverId: String): Boolean {
    val family = Drivers.protocolFamily(driverId)
    if (family != null) return family in BLE_ONLY_FAMILIES
    return Drivers.usesNiimbotProtocol(driverId) || Drivers.usesCatProtocol(driverId)
}

private fun isSppOnlyDriver(driverId: String): Boolean =
    Drivers.protocolFamily(driverId)?.let { it in SPP_ONLY_FAMILIES } == true

private fun supportsTransport(driverId: String, transport: TransportType): Boolean =
    when (transport) {
        TransportType.TCP -> true
        TransportType.SPP -> !isBleOnlyDriver(driverId)
        TransportType.BLE -> !isSppOnlyDriver(driverId)
    }

private fun defaultTransportFor(driverId: String, bonded: Boolean): TransportType {
    Drivers.builtinSpec(driverId)?.let { spec -> return spec.preferredTransport }
    return when {
        isBleOnlyDriver(driverId) -> TransportType.BLE
        bonded -> TransportType.SPP
        else -> TransportType.BLE
    }
}

/** Keeps the user's connection choice unless the new model cannot use it. */
private fun transportAfterModelChange(
    driverId: String,
    current: TransportType,
    bonded: Boolean,
): TransportType {
    if (current == TransportType.TCP) return current
    Drivers.builtinSpec(driverId)?.let { spec -> return spec.preferredTransport }
    if (supportsTransport(driverId, current)) return current
    return defaultTransportFor(driverId, bonded)
}

