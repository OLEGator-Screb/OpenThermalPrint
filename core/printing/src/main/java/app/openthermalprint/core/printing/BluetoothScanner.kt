package app.openthermalprint.core.printing

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import java.io.IOException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** A printer candidate found via Bluetooth. */
data class DiscoveredPrinter(
    val name: String,
    val address: String,
    val rssi: Int? = null,
    val bonded: Boolean = false,
) {
    val displayName: String get() = name.ifBlank { address }
}

/**
 * Thin wrapper around BluetoothAdapter. Permissions are requested by the UI layer;
 * SecurityException is caught and converted to an IOException-friendly message.
 */
class BluetoothScanner(context: Context) {

    private val adapter =
        (context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    val isAvailable: Boolean get() = adapter != null

    val isEnabled: Boolean
        get() = try {
            adapter?.isEnabled == true
        } catch (_: SecurityException) {
            false
        }

    @SuppressLint("MissingPermission")
    fun pairedDevices(): List<DiscoveredPrinter> = try {
        adapter?.bondedDevices
            ?.map { device ->
                DiscoveredPrinter(
                    name = device.name.orEmpty(),
                    address = device.address,
                    bonded = true,
                )
            }
            ?.sortedBy { it.displayName.lowercase() }
            .orEmpty()
    } catch (_: SecurityException) {
        emptyList()
    }

    /** Scans for BLE advertisers until the collector is cancelled. */
    @SuppressLint("MissingPermission")
    fun scanBle(): Flow<DiscoveredPrinter> = callbackFlow {
        val leScanner = try {
            adapter?.bluetoothLeScanner
        } catch (_: SecurityException) {
            null
        }
        if (leScanner == null) {
            close(IOException("Bluetooth LE scanning is not available"))
            return@callbackFlow
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device
                trySend(
                    DiscoveredPrinter(
                        name = result.scanRecord?.deviceName.orEmpty().ifBlank {
                            runCatching { device.name.orEmpty() }.getOrDefault("")
                        },
                        address = device.address,
                        rssi = result.rssi,
                    ),
                )
            }

            override fun onScanFailed(errorCode: Int) {
                close(IOException("BLE scan failed ($errorCode)"))
            }
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            leScanner.startScan(null, settings, callback)
        } catch (e: SecurityException) {
            close(IOException("Bluetooth permission is missing"))
            return@callbackFlow
        }
        awaitClose {
            runCatching { leScanner.stopScan(callback) }
        }
    }

    companion object {
        const val BLE_SCAN_DURATION_MS = 12_000L
    }
}
