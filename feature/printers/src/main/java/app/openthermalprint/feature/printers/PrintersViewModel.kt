package app.openthermalprint.feature.printers

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.openthermalprint.core.data.InkPluginRepository
import app.openthermalprint.core.data.PrinterRepository
import app.openthermalprint.core.data.PrinterRules
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.logging.AppLog
import app.openthermalprint.core.haptics.Haptics
import app.openthermalprint.core.i18n.UiText
import app.openthermalprint.core.model.Align
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.core.model.LabelSize
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.PrinterManufacturer
import app.openthermalprint.core.model.PrinterModel
import app.openthermalprint.core.model.PrinterModels
import app.openthermalprint.core.model.TransportType
import app.openthermalprint.core.printing.ApkPluginHost
import app.openthermalprint.core.printing.BluetoothScanner
import app.openthermalprint.core.printing.DiscoveredPrinter
import app.openthermalprint.core.printing.PrintContent
import app.openthermalprint.core.printing.PrintDispatcher
import app.openthermalprint.core.printing.PrinterStatus
import app.openthermalprint.core.printing.PrinterStatusReader
import app.openthermalprint.core.printing.prioritizeDiscoveredPrinters
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class PrintersUiState(
    val printers: List<PrinterConfig> = emptyList(),
    val scanning: Boolean = false,
    val discovered: List<DiscoveredPrinter> = emptyList(),
    val busyPrinterId: String? = null,
    val progress: Float? = null,
    val statusPrinterId: String? = null,
    val statusBusy: Boolean = false,
    val status: PrinterStatus? = null,
    val statusError: String? = null,
)

@HiltViewModel
class PrintersViewModel @Inject constructor(
    private val printerRepository: PrinterRepository,
    private val dispatcher: PrintDispatcher,
    private val scanner: BluetoothScanner,
    private val haptics: Haptics,
    inkPlugins: InkPluginRepository,
    private val apkHost: ApkPluginHost,
    private val statusReader: PrinterStatusReader,
) : ViewModel() {

    val printers: StateFlow<List<PrinterConfig>> = printerRepository.printers

    /** Drivers added by ZIP protocol packs and enabled APK plugins. */
    val extraModels: StateFlow<List<PrinterModel>> = combine(
        inkPlugins.packs,
        apkHost.plugins,
    ) { packs, apk ->
        val fromPacks = packs.filter { it.enabled }.flatMap { pack ->
            pack.profiles.map { profile ->
                PrinterModel(
                    name = "${profile.name} (${pack.manifest.name})",
                    driverId = pack.driverId(profile),
                    manufacturer = PrinterManufacturer.PLUGIN,
                )
            }
        }
        val fromApk = apk.filter { it.enabled }.flatMap { plugin ->
            plugin.descriptor.drivers.map { driver ->
                PrinterModel(
                    name = "${driver.name} (${plugin.descriptor.name})",
                    driverId = Drivers.pluginDriverId(
                        plugin.packageName,
                        driver.id,
                        driver.paperWidthDots,
                    ),
                    manufacturer = PrinterManufacturer.PLUGIN,
                )
            }
        }
        fromPacks + fromApk
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        refreshPlugins()
    }

    /** Re-scans installed APK plugins; enabled ones become selectable models immediately. */
    fun refreshPlugins() {
        viewModelScope.launch { runCatching { apkHost.refresh() } }
    }

    private val _ui = MutableStateFlow(PrintersUiState())
    val ui: StateFlow<PrintersUiState> = _ui.asStateFlow()

    private val _messages = Channel<UiText>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    private var scanJob: Job? = null

    val bluetoothAvailable: Boolean get() = scanner.isAvailable

    fun scan() {
        if (_ui.value.scanning) return
        if (!scanner.isAvailable) {
            _messages.trySend(UiText.res(R.string.printers_bluetooth_unavailable))
            return
        }
        scanJob = viewModelScope.launch {
            _ui.update { it.copy(scanning = true, discovered = emptyList()) }
            AppLog.i("Printers", "Bluetooth scan start")
            val paired = prioritizeDiscoveredPrinters(scanner.pairedDevices())
            AppLog.i("Printers", "paired devices=${paired.size}: ${paired.joinToString { "${it.displayName}/${it.address}" }}")
            _ui.update { it.copy(discovered = paired) }
            val found = mutableListOf<DiscoveredPrinter>()
            try {
                withTimeoutOrNull(BluetoothScanner.BLE_SCAN_DURATION_MS) {
                    scanner.scanBle().collect { printer ->
                        if (found.none { it.address.equals(printer.address, ignoreCase = true) }) {
                            found += printer
                            AppLog.i(
                                "Printers",
                                "BLE found name=\"${printer.displayName}\" address=${printer.address} " +
                                    "detectedDriver=${PrinterModels.detect(printer.displayName)?.driverId ?: "none"}",
                            )
                            val merged = prioritizeDiscoveredPrinters(paired + found)
                            _ui.update { it.copy(discovered = merged) }
                        }
                    }
                }
            } catch (e: IOException) {
                AppLog.e("Printers", "Bluetooth scan failed", e)
                _messages.trySend(UiText.res(R.string.printers_scan_failed, e.message.orEmpty()))
            } catch (e: SecurityException) {
                AppLog.e("Printers", "Bluetooth scan permission denied", e)
                _messages.trySend(UiText.res(R.string.printers_permission_denied))
            } finally {
                _ui.update { it.copy(scanning = false) }
            }
            AppLog.i("Printers", "Bluetooth scan finished, found=${_ui.value.discovered.size}")
            if (_ui.value.discovered.isEmpty()) {
                _messages.trySend(UiText.res(R.string.printers_none_found))
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        _ui.update { it.copy(scanning = false) }
    }

    /** Returns null when the printer was saved, or the validation error to show in the form. */
    fun addPrinter(
        name: String,
        address: String,
        transport: TransportType,
        driverId: String = Drivers.ESC_POS_58,
        labelSize: LabelSize = LabelSize.ROLL,
        port: Int = 9100,
        labelMaxWidthMm: Int = 0,
        labelMaxHeightMm: Int = LabelSize.MAX_HEIGHT_MM,
    ): UiText? {
        val cleanAddress = address.trim()
        val cleanName = name.trim().ifBlank { cleanAddress }
        if (cleanAddress.isBlank()) {
            return UiText.res(R.string.printers_address_required)
        }
        if (transport == TransportType.TCP && !PrinterRules.isValidPort(port)) {
            return UiText.res(R.string.printers_port_invalid)
        }
        val endpointKey = PrinterRules.endpointKey(transport, cleanAddress, port)
        if (printers.value.any { PrinterRules.endpointKey(it) == endpointKey }) {
            return UiText.res(R.string.printers_duplicate)
        }
        AppLog.i(
            "Printers",
            "add printer name=\"$cleanName\" address=$cleanAddress transport=$transport " +
                "driver=$driverId paperWidthDots=${Drivers.paperWidthDots(driverId)} " +
                "label=${labelSize.widthMm}x${labelSize.heightMm}mm port=$port " +
                "maxLabel=${labelMaxWidthMm}x${labelMaxHeightMm}mm",
        )
        printerRepository.add(
            name = cleanName,
            driverId = driverId,
            transport = transport,
            address = cleanAddress,
            port = port,
            labelSize = labelSize,
            // Phomemo M220 labels sit on the right side of the wide print head by default.
            labelAlign = if (driverId == Drivers.PHOMEMO_M220) Align.END else Align.CENTER,
            labelMaxWidthMm = labelMaxWidthMm,
            labelMaxHeightMm = labelMaxHeightMm,
        )
        haptics.perform(HapticEvent.Success)
        _messages.trySend(UiText.res(R.string.printers_added, cleanName))
        _ui.update { it.copy(discovered = it.discovered.filterNot { d -> d.address == cleanAddress }) }
        return null
    }

    /** Returns null when the changes were saved, or the validation error to show in the form. */
    fun updatePrinter(printer: PrinterConfig): UiText? {
        val cleanAddress = printer.address.trim()
        val cleanName = printer.name.trim().ifBlank { cleanAddress }
        if (cleanAddress.isBlank()) {
            return UiText.res(R.string.printers_address_required)
        }
        if (printer.transport == TransportType.TCP && !PrinterRules.isValidPort(printer.port)) {
            return UiText.res(R.string.printers_port_invalid)
        }
        val endpointKey = PrinterRules.endpointKey(printer.transport, cleanAddress, printer.port)
        if (printers.value.any { it.id != printer.id && PrinterRules.endpointKey(it) == endpointKey }) {
            return UiText.res(R.string.printers_duplicate)
        }
        val cleaned = printer.copy(name = cleanName, address = cleanAddress)
        AppLog.i(
            "Printers",
            "update printer id=${cleaned.id} name=\"${cleaned.name}\" driver=${cleaned.driverId} " +
                "transport=${cleaned.transport} address=${cleaned.address} port=${cleaned.port} " +
                "label=${cleaned.labelSize.widthMm}x${cleaned.labelSize.heightMm}mm " +
                "offsets=${cleaned.offsetXMm},${cleaned.offsetYMm}mm",
        )
        printerRepository.update(cleaned)
        haptics.perform(HapticEvent.Success)
        _messages.trySend(UiText.res(R.string.printers_settings_saved))
        return null
    }

    /** Queries battery, firmware and paper sensor from the connected printer. */
    fun queryPrinterStatus(printer: PrinterConfig) {
        if (_ui.value.statusBusy) return
        viewModelScope.launch {
            _ui.update {
                it.copy(
                    statusPrinterId = printer.id,
                    statusBusy = true,
                    status = null,
                    statusError = null,
                )
            }
            AppLog.i("Printers", "status query start id=${printer.id} driver=${printer.driverId}")
            val result = runCatching {
                withContext(Dispatchers.IO) { statusReader.read(printer) }
            }
            val readStatus = result.getOrNull()
            if (readStatus == null) {
                AppLog.w(
                    "Printers",
                    "status query failed id=${printer.id} driver=${printer.driverId}: " +
                        (result.exceptionOrNull()?.message ?: "no status"),
                    result.exceptionOrNull(),
                )
            } else {
                AppLog.i(
                    "Printers",
                    "status query ok id=${printer.id} battery=${readStatus.batteryPercent} " +
                        "firmware=${readStatus.firmwareVersion} paper=${readStatus.paperOk} " +
                        "raw=${readStatus.rawHex.take(120)}",
                )
            }
            if (readStatus?.batteryPercent != null) {
                val current = printerRepository.printers.value.firstOrNull { it.id == printer.id } ?: printer
                printerRepository.update(current.copy(batteryPercent = readStatus.batteryPercent))
            }
            _ui.update {
                it.copy(
                    statusBusy = false,
                    status = readStatus,
                    statusError = result.exceptionOrNull()?.message,
                )
            }
        }
    }

    fun exportConfig(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { printerRepository.exportConfig(uri) }
            }.onSuccess { count ->
                _messages.trySend(UiText.res(R.string.printers_config_exported, count))
            }.onFailure { error ->
                _messages.trySend(UiText.res(R.string.printers_config_failed, error.message.orEmpty()))
            }
        }
    }

    fun importConfig(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { printerRepository.importConfig(uri) }
            }.onSuccess { count ->
                haptics.perform(HapticEvent.Success)
                _messages.trySend(
                    if (count > 0) {
                        UiText.res(R.string.printers_config_imported, count)
                    } else {
                        UiText.res(R.string.printers_config_none)
                    },
                )
            }.onFailure { error ->
                _messages.trySend(UiText.res(R.string.printers_config_failed, error.message.orEmpty()))
            }
        }
    }

    fun removePrinter(printer: PrinterConfig) {
        AppLog.i("Printers", "remove printer id=${printer.id} name=\"${printer.name}\"")
        printerRepository.remove(printer.id)
        haptics.perform(HapticEvent.Warning)
    }

    fun testPrint(printer: PrinterConfig) {
        AppLog.i(
            "Printers",
            "test print requested id=${printer.id} driver=${printer.driverId} " +
                "transport=${printer.transport}",
        )
        dispatcher.submit(printer, PrintContent.TestLabel(printer.name))
        haptics.perform(HapticEvent.Confirm)
        _messages.trySend(UiText.res(R.string.printers_test_queued, printer.name))
    }

    fun message(text: UiText) {
        _messages.trySend(text)
    }

    fun onPermissionDenied() {
        _messages.trySend(UiText.res(R.string.printers_permission_denied))
    }
}
