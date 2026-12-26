@file:SuppressLint("MissingPermission")

package app.openthermalprint.core.printing

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.core.model.PrinterConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Niimbot printer protocol, ported from the open-source `hass-niimbot` / `niimprint` project
 * (which builds on `niimbluelib` / NiimBlue). Framing: `55 55 cmd len data… bcc AA AA`, where
 * bcc is XOR of cmd, len and data. Transport: BLE service e7810a71-…, single characteristic
 * bef8d6c9-… used for both writes and notifications.
 *
 * Supported sequences:
 * - V4 (B1, B21, B2, B18, B21S): PrintStart(7b) → PageStart → SetPageSize(6b) → rows → PageEnd
 * - D110: PrintStart(1b) → PrintClear → PageStart → SetPageSize(4b) → PrintQuantity → rows → PageEnd
 * - Old D11 / D11S: PrintStart(1b) → PrintClear → PageStart → SetPageSize(rows, 0) → PrintQuantity
 */
class NiimbotPrinter(
    context: Context,
    private val printer: PrinterConfig,
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val packets = Channel<NiimbotPacket>(Channel.UNLIMITED)
    private val notifyBuffer = ByteArrayOutputStream()
    private val writeMutex = kotlinx.coroutines.sync.Mutex()

    private var gatt: BluetoothGatt? = null
    private var characteristic: BluetoothGattCharacteristic? = null
    private var connected = false
    private var connectContinuation: CancellableContinuation<Unit>? = null
    private var writeContinuation: CancellableContinuation<Unit>? = null
    private var notificationsRequested = false

    @Volatile
    private var lastPageIndex = 0
    private var mtu = 23

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected = false
                failConnection("Niimbot printer disconnected")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                failConnection("Niimbot service discovery failed ($status)")
                return
            }
            val service = g.getService(SERVICE_UUID)
            val ch = service?.getCharacteristic(CHARACTERISTIC_UUID)
            if (ch == null) {
                failConnection("Niimbot characteristic not found")
                return
            }
            characteristic = ch
            if (!g.requestMtu(247)) {
                enableNotifications(g, ch)
            }
            mainHandler.postDelayed({
                if (connectContinuation != null) enableNotifications(g, ch)
            }, 900)
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            mtu = if (status == BluetoothGatt.GATT_SUCCESS && newMtu > 23) newMtu else 23
            val ch = characteristic
            if (ch != null) enableNotifications(g, ch)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            connected = true
            finishConnect()
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            ch: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleNotification(value)
        }

        @Deprecated("Used on Android 12 and older")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            handleNotification(ch.value ?: return)
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            ch: BluetoothGattCharacteristic,
            status: Int,
        ) {
            val cont = writeContinuation ?: return
            writeContinuation = null
            if (status == BluetoothGatt.GATT_SUCCESS) {
                if (cont.isActive) cont.resume(Unit)
            } else if (cont.isActive) {
                cont.resumeWithException(IOException("Niimbot write failed ($status)"))
            }
        }
    }

    suspend fun print(raster: RasterImage, onProgress: (Float) -> Unit = {}) {
        connect()
        try {
            negotiateConnect()
            val task = taskFor(printer.driverId)
            val density = if (task == PrintTask.OLD_D11) 2 else 3
            requireAck(transceive(CMD_SET_DENSITY, byteArrayOf(density.toByte()), setOf(CMD_SET_DENSITY + 16)), "density")
            requireAck(transceive(CMD_SET_LABEL_TYPE, byteArrayOf(1), setOf(CMD_SET_LABEL_TYPE + 16)), "label type")
            when (task) {
                PrintTask.OLD_D11 -> printOldD11(raster, onProgress)
                PrintTask.D110 -> printD110(raster, onProgress)
                PrintTask.V4 -> printV4(raster, onProgress)
                PrintTask.H1S -> printH1s(raster, onProgress)
                PrintTask.D110MV4 -> printD110Mv4(raster, onProgress)
            }
        } finally {
            runCatching { close() }
        }
    }

    /** Reads battery/sensor data, firmware and loaded-roll info without starting a print job. */
    suspend fun readStatus(): PrinterStatus {
        connect()
        try {
            negotiateConnect()
            val raw = mutableListOf<String>()

            val statusDataPacket = queryStatus(
                CMD_PRINTER_STATUS_DATA,
                byteArrayOf(1),
                setOf(CMD_PRINTER_STATUS_DATA_RESPONSE),
                timeout = 1000,
            )
            rememberPacket(raw, statusDataPacket)
            val protocolVersion = statusDataPacket?.let { parseNiimbotProtocolVersion(it.data) }

            val heartbeatRequest = if (protocolVersion != null && protocolVersion < 3) {
                HEARTBEAT_ADVANCED1
            } else {
                HEARTBEAT_ADVANCED2
            }
            var heartbeatPacket = queryStatus(
                CMD_HEARTBEAT,
                byteArrayOf(heartbeatRequest.toByte()),
                setOf(CMD_HEARTBEAT_ADVANCED2, CMD_HEARTBEAT_ADVANCED1, CMD_HEARTBEAT_BASIC),
                timeout = 1500,
            )
            if (heartbeatPacket == null || heartbeatPacket.type == CMD_HEARTBEAT_BASIC) {
                // Older firmware only understands the Advanced1 heartbeat.
                val fallback = queryStatus(
                    CMD_HEARTBEAT,
                    byteArrayOf(HEARTBEAT_ADVANCED1.toByte()),
                    setOf(CMD_HEARTBEAT_ADVANCED1),
                    timeout = 1200,
                )
                if (fallback != null) heartbeatPacket = fallback
            }
            rememberPacket(raw, heartbeatPacket)
            val heartbeat = heartbeatPacket?.let {
                parseNiimbotHeartbeat(it.type, it.data)
            }

            val infoPacket = queryStatus(
                CMD_HEARTBEAT,
                byteArrayOf(HEARTBEAT_PRINTER_INFO.toByte()),
                setOf(CMD_HEARTBEAT_PRINTER_INFO),
                timeout = 1200,
            )
            rememberPacket(raw, infoPacket)
            val heartbeatFirmware = infoPacket?.let { parseNiimbotFirmware(it.data) }

            val softwarePacket = queryStatus(
                CMD_PRINTER_INFO,
                byteArrayOf(PRINTER_INFO_SOFTWARE_VERSION.toByte()),
                setOf(CMD_PRINTER_INFO + PRINTER_INFO_SOFTWARE_VERSION),
                timeout = 1000,
            )
            rememberPacket(raw, softwarePacket)
            val firmware = softwarePacket?.let { parseNiimbotSoftwareVersion(it.data) }
                ?: heartbeatFirmware

            val batteryPacket = queryStatus(
                CMD_PRINTER_INFO,
                byteArrayOf(PRINTER_INFO_BATTERY.toByte()),
                setOf(CMD_PRINTER_INFO + PRINTER_INFO_BATTERY),
                timeout = 1000,
            )
            rememberPacket(raw, batteryPacket)
            val infoBattery = batteryPacket?.let { parseNiimbotBatteryLevel(it.data) }

            val modelPacket = queryStatus(
                CMD_PRINTER_INFO,
                byteArrayOf(PRINTER_INFO_MODEL_ID.toByte()),
                setOf(CMD_PRINTER_INFO_MODEL_ID),
                timeout = 1000,
            )
            rememberPacket(raw, modelPacket)
            val modelId = modelPacket?.let { parseNiimbotModelId(it.data) }

            var paperPacket = if (protocolVersion == null || protocolVersion >= 4) {
                queryStatus(
                    CMD_GET_PAPER_INFO,
                    byteArrayOf(1),
                    setOf(CMD_GET_PAPER_INFO_RESPONSE),
                    timeout = 2500,
                )
            } else {
                null
            }
            if (paperPacket == null && (protocolVersion == null || protocolVersion >= 4)) {
                delay(300)
                paperPacket = queryStatus(
                    CMD_GET_PAPER_INFO,
                    byteArrayOf(1),
                    setOf(CMD_GET_PAPER_INFO_RESPONSE),
                    timeout = 2500,
                )
            }
            rememberPacket(raw, paperPacket)
            val paper = paperPacket?.let {
                parseNiimbotPaperInfo(it.data, totalHeightIncludesGap = modelId == B21_PRO_MODEL_ID)
            }

            val rfidPacket = queryStatus(
                CMD_RFID_INFO,
                byteArrayOf(1),
                setOf(CMD_RFID_INFO_RESPONSE),
                timeout = 6000,
            )
            rememberPacket(raw, rfidPacket)
            val rfid = rfidPacket?.let { parseNiimbotRfidInfo(it.data) }

            val total = rfid?.totalLabels?.takeIf { it >= 0 }
            val used = rfid?.usedLabels?.takeIf { it >= 0 }
            val labelsLeft = if (total != null && used != null) {
                maxOf(0, total - used)
            } else {
                null
            }
            val labelType = paper?.labelType?.takeIf { it != 0 }
                ?: rfid?.labelType?.takeIf { it != 0 }
            val roll = if (paper?.hasSize == true || rfid != null) {
                DetectedRoll(
                    widthMm = paper?.widthMm?.takeIf { it > 0f },
                    lengthMm = paper?.labelHeightMm?.takeIf { it > 0f },
                    gapMm = paper?.gapHeightMm?.takeIf { it > 0f },
                    labelType = labelType,
                    tagPresent = rfid != null,
                    labelsTotal = total,
                    labelsUsed = used,
                    labelsLeft = labelsLeft,
                    tagBarcode = rfid?.barcode?.takeIf { it.isNotBlank() },
                    tagSerial = rfid?.serialNumber?.takeIf { it.isNotBlank() },
                )
            } else {
                null
            }

            return PrinterStatus(
                batteryPercent = heartbeat?.batteryPercent ?: infoBattery,
                firmwareVersion = firmware,
                paperOk = heartbeat?.paperInserted,
                lidOpen = heartbeat?.lidClosed?.not(),
                tagRead = heartbeat?.paperRfidSuccess,
                roll = roll,
                rawHex = raw.joinToString(" | "),
            )
        } finally {
            runCatching { close() }
        }
    }

    private suspend fun queryStatus(
        command: Int,
        data: ByteArray,
        responseCodes: Set<Int>,
        timeout: Long,
    ): NiimbotPacket? = try {
        transceive(command, data, responseCodes, timeout)
    } catch (_: IOException) {
        null
    }

    private fun rememberPacket(out: MutableList<String>, packet: NiimbotPacket?) {
        if (packet == null) return
        out += "%02X:".format(packet.type) + packet.data.joinToString(" ") { "%02X".format(it) }
    }

    private suspend fun printV4(raster: RasterImage, onProgress: (Float) -> Unit) {
        requireAck(transceive(CMD_START_PRINT, printStartV4Data(1), setOf(CMD_START_PRINT + 1)), "print start")
        requireAck(transceive(CMD_START_PAGE, byteArrayOf(1), setOf(CMD_START_PAGE + 1)), "page start")
        val size = pageSizeV4Data(raster.height, raster.width, 1)
        requireAck(transceive(CMD_SET_DIMENSION, size, setOf(CMD_SET_DIMENSION + 1)), "page size")
        sendImage(raster, onProgress)
        // B21S can take up to ~3.5 s to acknowledge the end of a page.
        requireAck(
            transceive(CMD_END_PAGE, byteArrayOf(1), setOf(CMD_END_PAGE + 1), timeout = 10_000),
            "page end",
        )
        waitPrintComplete(copies = 1, requirePageSettle = false)
        endPrint()
    }

    private suspend fun printD110(raster: RasterImage, onProgress: (Float) -> Unit) {
        requireAck(transceive(CMD_START_PRINT, byteArrayOf(1), setOf(CMD_START_PRINT + 1)), "print start")
        // niimbluelib D110PrintTask clears before each page; some firmwares ignore it.
        runCatching {
            transceive(CMD_PRINT_CLEAR, byteArrayOf(1), setOf(CMD_PRINT_CLEAR + 16), timeout = 1200)
        }
        requireAck(transceive(CMD_START_PAGE, byteArrayOf(1), setOf(CMD_START_PAGE + 1)), "page start")
        val size = u16(raster.height) + u16(raster.width)
        requireAck(transceive(CMD_SET_DIMENSION, size, setOf(CMD_SET_DIMENSION + 1)), "page size")
        requireAck(transceive(CMD_SET_QUANTITY, u16(1), setOf(CMD_SET_QUANTITY + 1)), "quantity")
        sendImage(raster, onProgress)
        requireAck(
            transceive(CMD_END_PAGE, byteArrayOf(1), setOf(CMD_END_PAGE + 1), timeout = 10_000),
            "page end",
        )
        waitPrintComplete(copies = 1, requirePageSettle = true)
        endPrint()
    }

    private suspend fun printOldD11(raster: RasterImage, onProgress: (Float) -> Unit) {
        requireAck(transceive(CMD_START_PRINT, byteArrayOf(1), setOf(CMD_START_PRINT + 1)), "print start")
        requireAck(transceive(CMD_PRINT_CLEAR, byteArrayOf(1), setOf(CMD_PRINT_CLEAR + 16)), "print clear")
        requireAck(transceive(CMD_START_PAGE, byteArrayOf(1), setOf(CMD_START_PAGE + 1)), "page start")
        // Old D11 expects the width field as 0.
        val size = u16(raster.height) + u16(0)
        requireAck(transceive(CMD_SET_DIMENSION, size, setOf(CMD_SET_DIMENSION + 1)), "page size")
        requireAck(transceive(CMD_SET_QUANTITY, u16(1), setOf(CMD_SET_QUANTITY + 1)), "quantity")
        sendImage(raster, onProgress)
        requireAck(transceive(CMD_END_PAGE, byteArrayOf(1), setOf(CMD_END_PAGE + 1)), "page end")
        waitPrintComplete(copies = 1, requirePageSettle = false)
        endPrint()
    }

    /** H1S: 2-byte PrintStart and 9-byte page size (rows, cols, copies, cutHeight, cutType). */
    private suspend fun printH1s(raster: RasterImage, onProgress: (Float) -> Unit) {
        requireAck(transceive(CMD_START_PRINT, u16(1), setOf(CMD_START_PRINT + 1)), "print start")
        requireAck(transceive(CMD_START_PAGE, byteArrayOf(1), setOf(CMD_START_PAGE + 1)), "page start")
        val size = u16(raster.height) + u16(raster.width) + u16(1) + u16(0) + byteArrayOf(0)
        requireAck(transceive(CMD_SET_DIMENSION, size, setOf(CMD_SET_DIMENSION + 1)), "page size")
        sendImage(raster, onProgress)
        requireAck(
            transceive(CMD_END_PAGE, byteArrayOf(1), setOf(CMD_END_PAGE + 1), timeout = 10_000),
            "page end",
        )
        waitPrintComplete(copies = 1, requirePageSettle = false)
        endPrint()
    }

    /** D110M v4 / B21 Pro: 9-byte PrintStart, 13-byte page size, one-way status before page. */
    private suspend fun printD110Mv4(raster: RasterImage, onProgress: (Float) -> Unit) {
        val start = u16(1) + byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x00, 0x01, 0x00)
        requireAck(transceive(CMD_START_PRINT, start, setOf(CMD_START_PRINT + 1)), "print start")
        // Some B21 Pro units drop the first packet after PrintStart; a one-way status absorbs it.
        sendPacket(CMD_GET_PRINT_STATUS, byteArrayOf(1))
        val size = u16(raster.height) + u16(raster.width) + u16(1) + u16(0) +
            byteArrayOf(0x00, 0x00, 0x00) + u16(0)
        requireAck(transceive(CMD_SET_DIMENSION, size, setOf(CMD_SET_DIMENSION + 1)), "page size")
        sendImage(raster, onProgress)
        requireAck(
            transceive(CMD_END_PAGE, byteArrayOf(1), setOf(CMD_END_PAGE + 1), timeout = 10_000),
            "page end",
        )
        waitPrintComplete(copies = 1, requirePageSettle = false)
        endPrint()
        // B21 Pro drops the first packet after PrintEnd; send a one-way heartbeat to absorb it.
        sendPacket(CMD_HEARTBEAT, byteArrayOf(HEARTBEAT_ADVANCED1.toByte()))
    }

    private suspend fun endPrint() {
        repeat(10) {
            val packet = transceive(CMD_END_PRINT, byteArrayOf(1), setOf(CMD_END_PRINT + 1), timeout = 3000)
            if (packet != null && packet.data.isNotEmpty() && packet.data[0].toInt() != 0) return
            delay(300)
        }
        throw IOException("Niimbot printer did not finish the job")
    }

    private suspend fun waitPrintComplete(copies: Int, requirePageSettle: Boolean) {
        val deadline = System.currentTimeMillis() + 35_000L
        var started = false
        var previousPage = -1
        var doneAt = 0L
        while (System.currentTimeMillis() < deadline) {
            if (lastPageIndex >= copies) return
            val status = withTimeoutOrNull(3000) {
                transceive(CMD_GET_PRINT_STATUS, byteArrayOf(1), setOf(CMD_GET_PRINT_STATUS + 16), timeout = 2500)
            }
            if (status == null || status.data.size < 4) {
                delay(400)
                continue
            }
            val page = ((status.data[0].toInt() and 0xFF) shl 8) or (status.data[1].toInt() and 0xFF)
            val p1 = status.data[2].toInt() and 0xFF
            val p2 = status.data[3].toInt() and 0xFF
            val progress = maxOf(p1, p2)
            if (page >= copies) return
            if (progress < 100 || (previousPage >= 0 && page > previousPage)) started = true
            previousPage = page
            if (started && progress >= 100) {
                if (!requirePageSettle && p2 >= 100) return
                if (doneAt == 0L) doneAt = System.currentTimeMillis()
                val settle = if (requirePageSettle) 15_000L else 5_000L
                if (System.currentTimeMillis() - doneAt >= settle) return
            } else {
                doneAt = 0L
            }
            delay(400)
        }
    }

    private suspend fun sendPacket(command: Int, data: ByteArray) {
        writeRaw(packet(command, data))
    }

    private suspend fun sendImage(raster: RasterImage, onProgress: (Float) -> Unit) {
        val headPixels = printer.paperWidthDots.coerceAtLeast(raster.width)
        val stride = raster.stride
        val total = raster.height
        var y = 0
        var sent = 0

        suspend fun flushEmpty(startRow: Int, count: Int) {
            var left = count
            var row = startRow
            while (left > 0) {
                val n = minOf(255, left)
                sendPacket(CMD_PRINT_EMPTY_ROW, u16(row) + byteArrayOf(n.toByte()))
                row += n
                left -= n
            }
        }

        suspend fun sendRow(row: Int, repeats: Int, data: ByteArray) {
            val counters = counterBytes(data, headPixels)
            val indices = blackIndices(data, raster.width)
            val header = u16(row) + counters + byteArrayOf(repeats.toByte())
            if (indices.size <= INDEXED_LIMIT) {
                val payload = ByteArrayOutputStream(header.size + indices.size * 2)
                payload.write(header)
                indices.forEach { payload.write(u16(it)) }
                sendPacket(CMD_PRINT_BITMAP_ROW_INDEXED, payload.toByteArray())
            } else {
                sendPacket(CMD_PRINT_BITMAP_ROW, header + data)
            }
        }

        while (y < total) {
            val rowStart = y * stride
            val blank = (0 until stride).all { raster.data[rowStart + it].toInt() == 0 }
            if (blank) {
                var count = 0
                while (y < total) {
                    val base = y * stride
                    if ((0 until stride).any { raster.data[base + it].toInt() != 0 }) break
                    y++
                    count++
                }
                flushEmpty(y - count, count)
            } else {
                val rowBytes = raster.data.copyOfRange(rowStart, rowStart + stride)
                var repeats = 1
                y++
                while (y < total && repeats < 255) {
                    val base = y * stride
                    var same = true
                    for (i in 0 until stride) {
                        if (raster.data[base + i] != rowBytes[i]) {
                            same = false
                            break
                        }
                    }
                    if (!same) break
                    y++
                    repeats++
                }
                sendRow(y - repeats, repeats, rowBytes)
            }
            sent = y
            onProgress(sent.toFloat() / total.coerceAtLeast(1))
        }
    }

    private fun counterBytes(row: ByteArray, headPixels: Int): ByteArray {
        val chunkSize = headPixels / 8 / 3
        if (chunkSize > 0 && row.size <= chunkSize * 3) {
            fun count(from: Int, to: Int): Int {
                var bits = 0
                for (i in from until minOf(to, row.size)) bits += Integer.bitCount(row[i].toInt() and 0xFF)
                return bits
            }
            val c0 = count(0, chunkSize)
            val c1 = count(chunkSize, chunkSize * 2)
            val c2 = count(chunkSize * 2, chunkSize * 3)
            if (maxOf(c0, c1, c2) <= 255) return byteArrayOf(c0.toByte(), c1.toByte(), c2.toByte())
        }
        var total = 0
        for (b in row) total += Integer.bitCount(b.toInt() and 0xFF)
        return byteArrayOf(0, (total and 0xFF).toByte(), ((total shr 8) and 0xFF).toByte())
    }

    private fun blackIndices(row: ByteArray, width: Int): List<Int> {
        val out = ArrayList<Int>()
        for (x in 0 until width) {
            val byte = row[x shr 3].toInt()
            if ((byte shr (7 - (x and 7))) and 1 == 1) {
                out += x
                if (out.size > INDEXED_LIMIT) return out
            }
        }
        return out
    }

    // ---- BLE plumbing ----

    private suspend fun connect() = withTimeout(20_000) {
        lastPageIndex = 0
        suspendCancellableCoroutine<Unit> { continuation ->
            connectContinuation = continuation
            continuation.invokeOnCancellation {
                connectContinuation = null
                closeQuietly()
            }
            val adapter = (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            val device: BluetoothDevice? = runCatching { adapter?.getRemoteDevice(printer.address) }.getOrNull()
            if (device == null) {
                continuation.resumeWithException(IOException("Bluetooth printer not found"))
                return@suspendCancellableCoroutine
            }
            runCatching { if (adapter?.isDiscovering == true) adapter.cancelDiscovery() }
            val g = try {
                device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
            } catch (e: Exception) {
                continuation.resumeWithException(IOException("Niimbot BLE connect failed: ${e.message}", e))
                return@suspendCancellableCoroutine
            }
            if (g == null) {
                continuation.resumeWithException(IOException("Niimbot BLE connect failed"))
                return@suspendCancellableCoroutine
            }
            gatt = g
        }
        delay(150)
    }

    private fun enableNotifications(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
        if (notificationsRequested) return
        notificationsRequested = true
        runCatching { g.setCharacteristicNotification(ch, true) }
        val descriptor = ch.getDescriptor(CCCD_UUID)
        if (descriptor == null) {
            connected = true
            finishConnect()
            return
        }
        runOnMain {
            val started = if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                    BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(descriptor)
            }
            if (!started) {
                connected = true
                finishConnect()
            }
        }
        mainHandler.postDelayed({
            if (connectContinuation != null) {
                connected = true
                finishConnect()
            }
        }, 1200)
    }

    private fun finishConnect() {
        val cont = connectContinuation ?: return
        connectContinuation = null
        if (cont.isActive) cont.resume(Unit)
    }

    private fun failConnection(message: String) {
        val cont = connectContinuation ?: return
        connectContinuation = null
        if (cont.isActive) cont.resumeWithException(IOException(message))
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private suspend fun negotiateConnect() {
        withTimeoutOrNull(1600) {
            val bytes = byteArrayOf(0x03) + packet(CMD_CONNECT, byteArrayOf(1))
            writeRaw(bytes)
            val deadline = System.currentTimeMillis() + 1400
            while (System.currentTimeMillis() < deadline) {
                val p = withTimeoutOrNull(deadline - System.currentTimeMillis()) { packets.receive() } ?: break
                if (p.type == CMD_CONNECT + 1) return@withTimeoutOrNull
            }
        }
    }

    private suspend fun transceive(
        command: Int,
        data: ByteArray,
        responseCodes: Set<Int>,
        timeout: Long = 3000,
    ): NiimbotPacket? {
        // Drop stale replies (page notifications are kept out of the way).
        while (true) {
            val p = packets.tryReceive().getOrNull() ?: break
            if (p.type == CMD_PAGE_INDEX) continue
        }
        writeRaw(packet(command, data))
        return withTimeoutOrNull(timeout) {
            while (true) {
                val p = packets.receive()
                when {
                    p.type == CMD_PAGE_INDEX -> continue
                    p.type == CMD_ERROR -> {
                        val code = p.data.firstOrNull()?.let { it.toInt() and 0xFF } ?: 0
                        throw IOException("Niimbot error 0x${code.toString(16)}")
                    }
                    p.type == CMD_UNSUPPORTED -> return@withTimeoutOrNull null
                    p.type in responseCodes -> return@withTimeoutOrNull p
                }
            }
            @Suppress("UNREACHABLE_CODE")
            null
        }
    }

    private fun requireAck(packet: NiimbotPacket?, action: String) {
        if (packet == null || packet.data.isEmpty() || packet.data[0].toInt() == 0) {
            throw IOException("Niimbot printer rejected $action")
        }
    }

    private suspend fun writeRaw(bytes: ByteArray) {
        writeMutex.withLock {
            val g = gatt ?: throw IOException("Niimbot printer is not connected")
            val ch = characteristic ?: throw IOException("Niimbot characteristic is missing")
            if (!connected) throw IOException("Niimbot printer is not connected")
            val noResponse = (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
            val chunkSize = (mtu - 3).coerceIn(20, 237)
            var sent = 0
            while (sent < bytes.size) {
                val end = minOf(sent + chunkSize, bytes.size)
                val chunk = bytes.copyOfRange(sent, end)
                if (noResponse) {
                    @Suppress("DEPRECATION")
                    ch.value = chunk
                    @Suppress("DEPRECATION")
                    val ok = g.writeCharacteristic(ch)
                    if (!ok) throw IOException("Niimbot BLE write failed")
                    delay(6)
                } else {
                    withTimeout(3000) {
                        suspendCancellableCoroutine<Unit> { cont ->
                            writeContinuation = cont
                            @Suppress("DEPRECATION")
                            ch.value = chunk
                            @Suppress("DEPRECATION")
                            val ok = g.writeCharacteristic(ch)
                            if (!ok) {
                                writeContinuation = null
                                cont.resumeWithException(IOException("Niimbot BLE write failed"))
                            }
                        }
                    }
                    delay(4)
                }
                sent = end
            }
        }
    }

    private fun handleNotification(value: ByteArray) {
        synchronized(notifyBuffer) {
            notifyBuffer.write(value)
            var data = notifyBuffer.toByteArray()
            var start = 0
            while (true) {
                var header = -1
                for (i in start until data.size - 1) {
                    if (data[i] == 0x55.toByte() && data[i + 1] == 0x55.toByte()) {
                        header = i
                        break
                    }
                }
                if (header < 0) {
                    start = data.size
                    break
                }
                start = header
                if (data.size - header < 4) break
                val len = data[header + 3].toInt() and 0xFF
                val total = len + 7
                if (data.size - header < total) break
                val type = data[header + 2].toInt() and 0xFF
                val payload = data.copyOfRange(header + 4, header + 4 + len)
                val bcc = data[header + 4 + len].toInt() and 0xFF
                var expected = type xor len
                for (b in payload) expected = expected xor (b.toInt() and 0xFF)
                val tail = data[header + 5 + len].toInt() and 0xFF
                val tail2 = data[header + 6 + len].toInt() and 0xFF
                if (bcc == expected && tail == 0xAA && tail2 == 0xAA) {
                    if (type == CMD_PAGE_INDEX && payload.size >= 2) {
                        lastPageIndex = ((payload[0].toInt() and 0xFF) shl 8) or
                            (payload[1].toInt() and 0xFF)
                    }
                    packets.trySend(NiimbotPacket(type, payload))
                }
                start = header + total
            }
            if (start > 0) {
                val remaining = data.copyOfRange(start.coerceAtMost(data.size), data.size)
                notifyBuffer.reset()
                notifyBuffer.write(remaining)
            }
        }
    }

    private fun closeQuietly() {
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        characteristic = null
        connected = false
    }

    private suspend fun close() = withContext(Dispatchers.IO) {
        mainHandler.removeCallbacksAndMessages(null)
        closeQuietly()
    }

    private data class NiimbotPacket(val type: Int, val data: ByteArray)

    internal enum class PrintTask { V4, D110, OLD_D11, H1S, D110MV4 }

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("e7810a71-73ae-499d-8c15-faa9aef0c3f2")
        val CHARACTERISTIC_UUID: UUID = UUID.fromString("bef8d6c9-9c21-4c9e-b632-bd58c1009f9f")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private const val CMD_START_PRINT = 0x01
        private const val CMD_START_PAGE = 0x03
        private const val CMD_SET_DIMENSION = 0x13
        private const val CMD_SET_QUANTITY = 0x15
        private const val CMD_RFID_INFO = 0x1A
        private const val CMD_RFID_INFO_RESPONSE = 0x1B
        private const val CMD_PRINT_CLEAR = 0x20
        private const val CMD_SET_DENSITY = 0x21
        private const val CMD_SET_LABEL_TYPE = 0x23
        private const val CMD_PRINTER_INFO = 0x40
        private const val PRINTER_INFO_SOFTWARE_VERSION = 9
        private const val PRINTER_INFO_BATTERY = 10
        private const val PRINTER_INFO_MODEL_ID = 8
        private const val CMD_PRINTER_INFO_MODEL_ID = 0x48
        private const val CMD_PRINTER_STATUS_DATA = 0xA5
        private const val CMD_PRINTER_STATUS_DATA_RESPONSE = 0xB5
        private const val CMD_GET_PAPER_INFO = 0x59
        private const val CMD_GET_PAPER_INFO_RESPONSE = 0x69
        private const val CMD_PRINT_BITMAP_ROW_INDEXED = 0x83
        private const val CMD_PRINT_EMPTY_ROW = 0x84
        private const val CMD_PRINT_BITMAP_ROW = 0x85
        private const val CMD_GET_PRINT_STATUS = 0xA3
        private const val CMD_CONNECT = 0xC1
        private const val CMD_HEARTBEAT = 0xDC
        private const val CMD_HEARTBEAT_BASIC = 0xDE
        private const val CMD_HEARTBEAT_ADVANCED1 = 0xDD
        private const val CMD_HEARTBEAT_ADVANCED2 = 0xD9
        private const val CMD_HEARTBEAT_PRINTER_INFO = 0xDF
        private const val CMD_UNSUPPORTED = 0x00
        private const val CMD_ERROR = 0xDB
        private const val CMD_PAGE_INDEX = 0xE0
        private const val CMD_END_PAGE = 0xE3
        private const val CMD_END_PRINT = 0xF3
        private const val HEARTBEAT_ADVANCED1 = 1
        private const val HEARTBEAT_PRINTER_INFO = 3
        private const val HEARTBEAT_ADVANCED2 = 4
        private const val B21_PRO_MODEL_ID = 785
        private const val INDEXED_LIMIT = 6

        internal fun taskFor(driverId: String): PrintTask = when (driverId) {
            Drivers.NIIMBOT_D11 -> PrintTask.OLD_D11
            Drivers.NIIMBOT_D110 -> PrintTask.D110
            // Catalog Niimbot variants: d110/D101/D110M use the D110 flow, d11_v1 uses
            // the old height-only sequence, everything else uses the 7-byte V4 task.
            else -> when (Drivers.builtinSpec(driverId)?.variant) {
                "d11_v1" -> PrintTask.OLD_D11
                "d110" -> PrintTask.D110
                "h1s" -> PrintTask.H1S
                "d110mv4" -> PrintTask.D110MV4
                else -> PrintTask.V4
            }
        }

        /** 7-byte V4/B1 PrintStart payload: total pages (u16), four zero flags, color. */
        internal fun printStartV4Data(totalPages: Int = 1): ByteArray =
            u16(totalPages) + byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x00)

        /** 6-byte V4/B1 page size payload: rows, columns, copies (u16 each). */
        internal fun pageSizeV4Data(rows: Int, cols: Int, copies: Int = 1): ByteArray =
            u16(rows) + u16(cols) + u16(copies)

        fun packet(command: Int, data: ByteArray): ByteArray {
            var bcc = command xor data.size
            for (b in data) bcc = bcc xor (b.toInt() and 0xFF)
            val out = ByteArray(data.size + 7)
            out[0] = 0x55
            out[1] = 0x55
            out[2] = command.toByte()
            out[3] = data.size.toByte()
            System.arraycopy(data, 0, out, 4, data.size)
            out[4 + data.size] = bcc.toByte()
            out[5 + data.size] = 0xAA.toByte()
            out[6 + data.size] = 0xAA.toByte()
            return out
        }

        private fun u16(value: Int): ByteArray =
            byteArrayOf(((value shr 8) and 0xFF).toByte(), (value and 0xFF).toByte())
    }
}
