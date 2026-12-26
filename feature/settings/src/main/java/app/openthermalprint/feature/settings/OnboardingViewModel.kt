package app.openthermalprint.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.openthermalprint.core.data.OpenThermalPrintSettings
import app.openthermalprint.core.data.PrinterRepository
import app.openthermalprint.core.data.PrinterRules
import app.openthermalprint.core.model.Align
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.core.model.PrinterConfig
import app.openthermalprint.core.model.TransportType
import app.openthermalprint.core.printing.BluetoothScanner
import app.openthermalprint.core.printing.DiscoveredPrinter
import app.openthermalprint.core.printing.prioritizeDiscoveredPrinters
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Small standalone printer setup for the first-run wizard. */
@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val settings: OpenThermalPrintSettings,
    private val printerRepository: PrinterRepository,
    private val scanner: BluetoothScanner,
) : ViewModel() {

    val savedPrinters: StateFlow<List<PrinterConfig>> = printerRepository.printers

    private val _discovered = MutableStateFlow<List<DiscoveredPrinter>>(emptyList())
    val discovered: StateFlow<List<DiscoveredPrinter>> = _discovered.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private var scanJob: Job? = null

    fun scan() {
        if (_scanning.value || !scanner.isAvailable) return
        scanJob = viewModelScope.launch {
            _scanning.value = true
            _discovered.value = emptyList()
            val paired = prioritizeDiscoveredPrinters(
                runCatching { scanner.pairedDevices() }.getOrDefault(emptyList()),
            )
            _discovered.value = paired
            val found = mutableListOf<DiscoveredPrinter>()
            try {
                withTimeoutOrNull(BluetoothScanner.BLE_SCAN_DURATION_MS) {
                    scanner.scanBle().collect { printer ->
                        if (found.none { it.address.equals(printer.address, ignoreCase = true) }) {
                            found += printer
                            _discovered.value = prioritizeDiscoveredPrinters(paired + found)
                        }
                    }
                }
            } catch (_: IOException) {
                // Keep whatever was found so far.
            } catch (_: SecurityException) {
                // Permission was revoked mid-scan; the UI re-requests it.
            } finally {
                _scanning.value = false
            }
        }
    }

    fun addPrinter(device: DiscoveredPrinter) {
        val driver = Drivers.detectFromName(device.displayName)
        val spec = Drivers.builtinSpec(driver)
        // Built-in catalog entries declare their preferred link (SPP for PeriPage/S8-style,
        // BLE for the rest). Legacy Phomemo printers still default to Classic when bonded.
        val transport = when {
            spec != null -> spec.preferredTransport
            driver != Drivers.ESC_POS_58 || device.bonded -> TransportType.SPP
            else -> TransportType.BLE
        }
        val endpointKey = PrinterRules.endpointKey(transport, device.address, PrinterRules.DEFAULT_TCP_PORT)
        if (printerRepository.printers.value.any { PrinterRules.endpointKey(it) == endpointKey }) {
            _discovered.update { list -> list.filterNot { it.address == device.address } }
            return
        }
        printerRepository.add(
            name = device.displayName,
            driverId = driver,
            transport = transport,
            address = device.address,
            labelAlign = if (driver == Drivers.PHOMEMO_M220) Align.END else Align.CENTER,
        )
        _discovered.update { list -> list.filterNot { it.address == device.address } }
    }

    fun finish() {
        settings.setWizardCompleted(true)
        scanJob?.cancel()
    }
}
