// The UI requests BLUETOOTH_CONNECT before any transport work starts, so every call here is
// already gated; lint cannot see across that boundary.
@file:SuppressLint("MissingPermission")

package app.openthermalprint.core.printing

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import app.openthermalprint.core.logging.AppLog
import app.openthermalprint.core.logging.hexPreview
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** A byte sink for a printer. Implementations handle one connection lifecycle. */
interface PrinterTransport {
    suspend fun connect()

    /** Writes [bytes]; [onProgress] receives the total number of bytes written so far. */
    suspend fun write(bytes: ByteArray, onProgress: (Int) -> Unit = {})

    /** Writes protocol packets one by one (Cat/Meow printers expect whole packets per write). */
    suspend fun writePackets(packets: List<ByteArray>, onProgress: (Int) -> Unit = {}) {
        val all = ByteArray(packets.sumOf { it.size })
        var offset = 0
        for (p in packets) {
            System.arraycopy(p, 0, all, offset, p.size)
            offset += p.size
        }
        write(all, onProgress)
    }

    /** Reads status bytes for [timeoutMs]; returns an empty array when the printer does not answer. */
    suspend fun read(timeoutMs: Long): ByteArray = ByteArray(0)

    suspend fun close()
}

/**
 * Bluetooth Classic RFCOMM (SPP) transport — used by many ESC/POS printers, including
 * printers that also expose BLE.
 */
class SppTransport(private val device: BluetoothDevice) : PrinterTransport {

    private var socket: android.bluetooth.BluetoothSocket? = null

    override suspend fun connect() {
        val address = runCatching { device.address }.getOrDefault("?")
        val name = runCatching { device.name }.getOrNull().orEmpty()
        AppLog.i("SppTransport", "connect start device=$address name=\"$name\"")
        val startedAt = System.currentTimeMillis()
        // Secure SPP first, then insecure SPP (some firmwares only accept that), then RFCOMM channel 1.
        val secure = connectSocket(
            runCatching { device.createRfcommSocketToServiceRecord(SPP_UUID) }.getOrNull(),
            "secure",
        )
        val insecure = if (secure == null) connectSocket(
            runCatching { device.createInsecureRfcommSocketToServiceRecord(SPP_UUID) }.getOrNull(),
            "insecure",
        ) else null
        val channelOne = if (secure == null && insecure == null) {
            connectSocket(createChannelOneSocket(), "channel1")
        } else {
            null
        }
        val connected = secure ?: insecure ?: channelOne
        if (connected == null) {
            socket = null
            AppLog.e(
                "SppTransport",
                "connect failed device=$address elapsedMs=${System.currentTimeMillis() - startedAt}",
            )
            throw IOException("SPP connection failed")
        }
        socket = connected
        AppLog.i(
            "SppTransport",
            "connected device=$address elapsedMs=${System.currentTimeMillis() - startedAt}",
        )
        // Let the printer finish its connection handshake before the first command.
        delay(120)
    }

    private suspend fun connectSocket(
        candidate: android.bluetooth.BluetoothSocket?,
        label: String,
    ): android.bluetooth.BluetoothSocket? {
        if (candidate == null) {
            AppLog.w("SppTransport", "$label socket creation failed")
            return null
        }
        return try {
            cancellableBlockingIo(onCancel = { runCatching { candidate.close() } }) {
                candidate.connect()
            }
            AppLog.i("SppTransport", "$label socket connected")
            candidate
        } catch (e: CancellationException) {
            runCatching { candidate.close() }
            throw e
        } catch (e: IOException) {
            AppLog.w("SppTransport", "$label socket connect failed: ${e.message}", e)
            runCatching { candidate.close() }
            null
        }
    }

    private fun createChannelOneSocket(): android.bluetooth.BluetoothSocket? = runCatching {
        val method = device.javaClass.getMethod(
            "createRfcommSocket",
            Int::class.javaPrimitiveType,
        )
        method.invoke(device, 1) as? android.bluetooth.BluetoothSocket
    }.getOrNull()

    override suspend fun write(bytes: ByteArray, onProgress: (Int) -> Unit) {
        val s = socket ?: throw IOException("Printer is not connected")
        val out = s.outputStream
        val startedAt = System.currentTimeMillis()
        var sent = 0
        var chunks = 0
        try {
            while (sent < bytes.size) {
                val count = min(CHUNK, bytes.size - sent)
                val offset = sent
                cancellableBlockingIo(onCancel = { runCatching { s.close() } }) {
                    out.write(bytes, offset, count)
                    out.flush()
                }
                sent += count
                chunks++
                onProgress(sent)
                // Thermal printers have a small buffer; pacing 512-byte chunks prevents overruns.
                if (sent < bytes.size) delay(CHUNK_DELAY_MS)
            }
            AppLog.i(
                "SppTransport",
                "write ok bytes=${bytes.size} chunks=$chunks chunkSize=$CHUNK " +
                    "elapsedMs=${System.currentTimeMillis() - startedAt} prefix=${hexPreview(bytes, 32)}",
            )
        } catch (error: Throwable) {
            AppLog.e(
                "SppTransport",
                "write failed sent=$sent/${bytes.size} chunks=$chunks elapsedMs=${System.currentTimeMillis() - startedAt}",
                error,
            )
            throw error
        }
    }

    override suspend fun read(timeoutMs: Long): ByteArray = withContext(Dispatchers.IO) {
        val s = socket ?: return@withContext ByteArray(0)
        val bytes = readStream(s.inputStream, timeoutMs)
        AppLog.i("SppTransport", "read timeoutMs=$timeoutMs bytes=${bytes.size} data=${hexPreview(bytes, 48)}")
        bytes
    }

    override suspend fun close() = withContext(Dispatchers.IO) {
        runCatching { socket?.close() }
        socket = null
        AppLog.d("SppTransport", "closed")
    }

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val CHUNK = 512
        private const val CHUNK_DELAY_MS = 20L
    }
}

/**
 * BLE GATT transport. Finds the first writable characteristic (or uses the UUIDs supplied
 * in the printer config), requests a larger MTU where possible and writes in chunks,
 * waiting for write callbacks when the characteristic supports them.
 */
class BleTransport(
    context: Context,
    private val device: BluetoothDevice,
    private val serviceUuid: UUID? = null,
    private val writeUuid: UUID? = null,
) : PrinterTransport {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val writeMutex = Mutex()

    private var gatt: BluetoothGatt? = null
    private var characteristic: BluetoothGattCharacteristic? = null
    private var connectContinuation: CancellableContinuation<Unit>? = null
    private var writeContinuation: CancellableContinuation<Unit>? = null
    private var mtu = 23
    private var connected = false
    private val readBuffer = ByteArrayOutputStream()
    @Volatile
    private var notifyCount = 0

    private val callback = object : android.bluetooth.BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            AppLog.i("BleTransport", "connection state status=$status newState=$newState")
            if (newState == android.bluetooth.BluetoothProfile.STATE_CONNECTED) {
                gatt.discoverServices()
            } else if (newState == android.bluetooth.BluetoothProfile.STATE_DISCONNECTED) {
                connected = false
                failConnection("Disconnected from printer")
                failWrite("Disconnected from printer")
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            AppLog.i(
                "BleTransport",
                "services discovered status=$status services=${
                    formatGattServices(gatt)
                }",
            )
            if (status != android.bluetooth.BluetoothGatt.GATT_SUCCESS) {
                failConnection("Service discovery failed ($status)")
                return
            }
            val selected = pickCharacteristic(gatt)
            if (selected == null) {
                failConnection("No writable BLE characteristic found")
                return
            }
            characteristic = selected
            connected = true
            AppLog.i(
                "BleTransport",
                "selected write characteristic uuid=${selected.uuid} props=${formatProperties(selected.properties)}",
            )
            enableNotifications(gatt, selected)
            val mtuRequested = try {
                gatt.requestMtu(247)
            } catch (_: Exception) {
                false
            }
            AppLog.i("BleTransport", "request MTU 247 requested=$mtuRequested")
            if (!mtuRequested) finishConnect()
            // Some devices never report the MTU change; do not block printing forever.
            mainHandler.postDelayed({ if (connectContinuation != null) finishConnect() }, 900)
        }

        override fun onMtuChanged(gatt: BluetoothGatt, newMtu: Int, status: Int) {
            mtu = if (status == android.bluetooth.BluetoothGatt.GATT_SUCCESS && newMtu > 23) newMtu else 23
            AppLog.i("BleTransport", "MTU changed requested=$newMtu status=$status effective=$mtu")
            finishConnect()
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            ch: BluetoothGattCharacteristic,
            status: Int,
        ) {
            val continuation = writeContinuation ?: return
            writeContinuation = null
            if (!continuation.isActive) return
            if (status == android.bluetooth.BluetoothGatt.GATT_SUCCESS) {
                continuation.resume(Unit)
            } else {
                AppLog.e(
                    "BleTransport",
                    "write callback failed uuid=${ch.uuid} status=$status",
                )
                continuation.resumeWithException(IOException("BLE write failed ($status)"))
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            AppLog.i("BleTransport", "descriptor write uuid=${descriptor.uuid} status=$status")
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            ch: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            synchronized(readBuffer) { readBuffer.write(value) }
            logNotification(ch.uuid, value)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            val value = ch.value ?: return
            synchronized(readBuffer) { readBuffer.write(value) }
            logNotification(ch.uuid, value)
        }
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications(
        gatt: BluetoothGatt,
        writeCharacteristic: BluetoothGattCharacteristic,
    ) {
        val all = gatt.services.orEmpty().flatMap { it.characteristics.orEmpty() }
        val candidates = all.filter { ch ->
            (ch.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0
        }
        // Phomemo and many BLE printers answer status queries on ff03.
        val notify = candidates.firstOrNull { it.uuid.toString().endsWith("ff03") }
            ?: candidates.firstOrNull { it.uuid != writeCharacteristic.uuid }
            ?: run {
                AppLog.w("BleTransport", "no notify/indicate characteristic found")
                return
            }
        AppLog.i(
            "BleTransport",
            "enabling notifications uuid=${notify.uuid} props=${formatProperties(notify.properties)}",
        )
        runCatching {
            gatt.setCharacteristicNotification(notify, true)
            val descriptor = notify.getDescriptor(CCCD_UUID)
            if (descriptor == null) {
                AppLog.w("BleTransport", "notify characteristic ${notify.uuid} has no CCCD descriptor")
                return
            }
            @Suppress("DEPRECATION")
            descriptor.value = if ((notify.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            } else {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            }
            @Suppress("DEPRECATION")
            val written = gatt.writeDescriptor(descriptor)
            AppLog.d("BleTransport", "CCCD writeDescriptor started=$written")
        }.onFailure { error ->
            AppLog.w("BleTransport", "enabling notifications failed", error)
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun connect() = withTimeout(CONNECT_TIMEOUT_MS) {
        val address = runCatching { device.address }.getOrDefault("?")
        AppLog.i(
            "BleTransport",
            "connect start device=$address serviceUuid=${serviceUuid ?: "auto"} writeUuid=${writeUuid ?: "auto"}",
        )
        val startedAt = System.currentTimeMillis()
        try {
            suspendCancellableCoroutine<Unit> { continuation ->
                connectContinuation = continuation
                continuation.invokeOnCancellation {
                    connectContinuation = null
                    closeQuietly()
                }
                val g = try {
                    device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
                } catch (e: Exception) {
                    connectContinuation = null
                    if (continuation.isActive) {
                        continuation.resumeWithException(IOException("BLE connection failed: ${e.message}", e))
                    }
                    return@suspendCancellableCoroutine
                }
                if (g == null) {
                    connectContinuation = null
                    if (continuation.isActive) {
                        continuation.resumeWithException(IOException("BLE connection failed"))
                    }
                    return@suspendCancellableCoroutine
                }
                gatt = g
                if (!continuation.isActive) {
                    // Cancelled while connectGatt was still starting.
                    runCatching { g.disconnect() }
                    runCatching { g.close() }
                    gatt = null
                }
            }
            AppLog.i(
                "BleTransport",
                "connected device=$address mtu=$mtu elapsedMs=${System.currentTimeMillis() - startedAt}",
            )
            delay(150) // let the printer settle before the first write
        } catch (error: Throwable) {
            connectContinuation = null
            closeQuietly()
            AppLog.e(
                "BleTransport",
                "connect failed device=$address elapsedMs=${System.currentTimeMillis() - startedAt}",
                error,
            )
            throw error
        }
    }

    private fun pickCharacteristic(gatt: BluetoothGatt): BluetoothGattCharacteristic? {
        val services = gatt.services.orEmpty()
        if (writeUuid != null) {
            val service = if (serviceUuid != null) {
                services.firstOrNull { it.uuid == serviceUuid }
            } else {
                null
            }
            val candidate = service?.getCharacteristic(writeUuid)
                ?: services.firstNotNullOfOrNull { it.getCharacteristic(writeUuid) }
            if (candidate != null) return candidate
        }
        val writableServices = if (serviceUuid != null) {
            services.filter { it.uuid == serviceUuid }.ifEmpty { services }
        } else {
            services
        }
        val characteristics = writableServices.flatMap { it.characteristics.orEmpty() }
            .filter { it.isWritable() }
        // Many BLE printers expose a vendor service whose write characteristic ends with ff02.
        return characteristics.firstOrNull { it.uuid.toString().endsWith("ff02") }
            ?: characteristics.firstOrNull()
    }

    override suspend fun writePackets(packets: List<ByteArray>, onProgress: (Int) -> Unit) {
        var sent = 0
        for (packet in packets) {
            write(packet) { local -> onProgress(sent + local) }
            sent += packet.size
        }
    }

    override suspend fun read(timeoutMs: Long): ByteArray {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val first = synchronized(readBuffer) {
                if (readBuffer.size() > 0) {
                    readBuffer.toByteArray().also { readBuffer.reset() }
                } else {
                    null
                }
            }
            if (first != null) {
                // Collect the rest of a multi-packet response.
                delay(120)
                val result = synchronized(readBuffer) {
                    val rest = if (readBuffer.size() > 0) {
                        readBuffer.toByteArray().also { readBuffer.reset() }
                    } else {
                        ByteArray(0)
                    }
                    first + rest
                }
                AppLog.i(
                    "BleTransport",
                    "read timeoutMs=$timeoutMs bytes=${result.size} data=${hexPreview(result, 48)}",
                )
                return result
            }
            if (System.currentTimeMillis() >= deadline) {
                AppLog.d("BleTransport", "read timeoutMs=$timeoutMs no data")
                return ByteArray(0)
            }
            delay(30)
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun write(bytes: ByteArray, onProgress: (Int) -> Unit) {
        writeMutex.withLock {
            val g = gatt ?: throw IOException("Printer is not connected")
            val ch = characteristic ?: throw IOException("No writable BLE characteristic")
            if (!connected) throw IOException("Printer is not connected")
            val chunkSize = (mtu - 3).coerceIn(20, 240)
            val expectResponse =
                (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
            val verbose = bytes.size >= 128
            val startedAt = System.currentTimeMillis()
            if (verbose) {
                AppLog.i(
                    "BleTransport",
                    "write start bytes=${bytes.size} uuid=${ch.uuid} mtu=$mtu chunkSize=$chunkSize " +
                        "expectResponse=$expectResponse prefix=${hexPreview(bytes, 32)}",
                )
            }
            var sent = 0
            var chunks = 0
            try {
                while (sent < bytes.size) {
                    val count = min(chunkSize, bytes.size - sent)
                    val chunk = bytes.copyOfRange(sent, sent + count)
                    if (expectResponse) {
                        writeChunkAwaitingResponse(g, ch, chunk)
                    } else {
                        writeChunk(g, ch, chunk)
                        delay(12)
                    }
                    sent += count
                    chunks++
                    onProgress(sent)
                }
                if (verbose) {
                    AppLog.i(
                        "BleTransport",
                        "write ok bytes=${bytes.size} chunks=$chunks elapsedMs=${System.currentTimeMillis() - startedAt}",
                    )
                }
            } catch (error: Throwable) {
                AppLog.e(
                    "BleTransport",
                    "write failed sent=$sent/${bytes.size} chunks=$chunks mtu=$mtu elapsedMs=${System.currentTimeMillis() - startedAt}",
                    error,
                )
                throw error
            }
        }
    }

    private suspend fun writeChunkAwaitingResponse(
        g: BluetoothGatt,
        ch: BluetoothGattCharacteristic,
        chunk: ByteArray,
    ) = withTimeout(WRITE_TIMEOUT_MS) {
        suspendCancellableCoroutine<Unit> { continuation ->
            writeContinuation = continuation
            continuation.invokeOnCancellation {
                if (writeContinuation === continuation) writeContinuation = null
            }
            val started = try {
                @Suppress("DEPRECATION")
                ch.value = chunk
                @Suppress("DEPRECATION")
                g.writeCharacteristic(ch)
            } catch (e: Exception) {
                if (writeContinuation === continuation) writeContinuation = null
                if (continuation.isActive) {
                    continuation.resumeWithException(IOException("BLE write failed: ${e.message}", e))
                }
                return@suspendCancellableCoroutine
            }
            if (!started) {
                if (writeContinuation === continuation) writeContinuation = null
                if (continuation.isActive) {
                    continuation.resumeWithException(IOException("BLE write failed"))
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeChunk(g: BluetoothGatt, ch: BluetoothGattCharacteristic, chunk: ByteArray) {
        @Suppress("DEPRECATION")
        ch.value = chunk
        @Suppress("DEPRECATION")
        val started = g.writeCharacteristic(ch)
        if (!started) throw IOException("BLE write failed")
    }

    private fun finishConnect() {
        val continuation = connectContinuation ?: return
        connectContinuation = null
        if (continuation.isActive) continuation.resume(Unit)
    }

    private fun failConnection(message: String) {
        val continuation = connectContinuation ?: return
        connectContinuation = null
        if (continuation.isActive) continuation.resumeWithException(IOException(message))
    }

    private fun failWrite(message: String) {
        val continuation = writeContinuation ?: return
        writeContinuation = null
        if (continuation.isActive) continuation.resumeWithException(IOException(message))
    }

    @SuppressLint("MissingPermission")
    private fun closeQuietly() {
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        characteristic = null
        connected = false
    }

    override suspend fun close() = withContext(Dispatchers.IO) {
        mainHandler.removeCallbacksAndMessages(null)
        closeQuietly()
    }

    private fun BluetoothGattCharacteristic.isWritable(): Boolean {
        val props = properties
        return (props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
            (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
    }

    private fun logNotification(uuid: UUID, value: ByteArray) {
        val count = ++notifyCount
        if (count <= 10 || count % 25 == 0) {
            AppLog.i(
                "BleTransport",
                "notification #$count uuid=$uuid bytes=${value.size} data=${hexPreview(value, 48)}",
            )
        }
    }

    private fun formatGattServices(gatt: BluetoothGatt): String =
        gatt.services.orEmpty().joinToString(" ; ") { service ->
            val chars = service.characteristics.orEmpty().joinToString(",") { ch ->
                "${ch.uuid}[${formatProperties(ch.properties)}]"
            }
            "${service.uuid}{$chars}"
        }

    private fun formatProperties(props: Int): String {
        val names = buildList {
            if (props and BluetoothGattCharacteristic.PROPERTY_READ != 0) add("READ")
            if (props and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) add("WRITE")
            if (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) add("WRITE_NO_RESPONSE")
            if (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) add("NOTIFY")
            if (props and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) add("INDICATE")
        }
        return if (names.isEmpty()) "0x${props.toString(16)}" else names.joinToString("|")
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 20_000L
        const val WRITE_TIMEOUT_MS = 6_000L
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")
    }
}

/** Raw TCP printer transport (JetDirect port 9100 by default). */
class TcpTransport(
    private val host: String,
    private val port: Int,
) : PrinterTransport {

    private var socket: Socket? = null

    override suspend fun connect() {
        AppLog.i("TcpTransport", "connect start host=$host:$port")
        val s = Socket()
        try {
            cancellableBlockingIo(onCancel = { runCatching { s.close() } }) {
                s.connect(InetSocketAddress(host, port), 10_000)
                s.soTimeout = 10_000
            }
            socket = s
            AppLog.i("TcpTransport", "connected host=$host:$port")
        } catch (e: CancellationException) {
            runCatching { s.close() }
            throw e
        } catch (e: Exception) {
            runCatching { s.close() }
            AppLog.e("TcpTransport", "connect failed host=$host:$port", e)
            throw IOException("TCP connection failed: ${e.message}", e)
        }
    }

    override suspend fun write(bytes: ByteArray, onProgress: (Int) -> Unit) {
        val s = socket ?: throw IOException("Printer is not connected")
        val out = s.getOutputStream()
        val startedAt = System.currentTimeMillis()
        var sent = 0
        try {
            while (sent < bytes.size) {
                val count = min(4096, bytes.size - sent)
                val offset = sent
                cancellableBlockingIo(onCancel = { runCatching { s.close() } }) {
                    out.write(bytes, offset, count)
                    out.flush()
                }
                sent += count
                onProgress(sent)
            }
            AppLog.i(
                "TcpTransport",
                "write ok bytes=${bytes.size} elapsedMs=${System.currentTimeMillis() - startedAt} prefix=${hexPreview(bytes, 32)}",
            )
        } catch (error: Throwable) {
            AppLog.e(
                "TcpTransport",
                "write failed sent=$sent/${bytes.size} elapsedMs=${System.currentTimeMillis() - startedAt}",
                error,
            )
            throw error
        }
    }

    override suspend fun read(timeoutMs: Long): ByteArray = withContext(Dispatchers.IO) {
        val s = socket ?: return@withContext ByteArray(0)
        val bytes = readStream(s.inputStream, timeoutMs)
        AppLog.i("TcpTransport", "read timeoutMs=$timeoutMs bytes=${bytes.size} data=${hexPreview(bytes, 48)}")
        bytes
    }

    override suspend fun close() = withContext(Dispatchers.IO) {
        runCatching { socket?.close() }
        socket = null
        AppLog.d("TcpTransport", "closed")
    }
}

/** Shared IO scope for blocking socket operations that must be abortable via [onCancel]. */
private val transportIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Runs a blocking socket operation off the main thread. Cancelling the calling coroutine closes
 * the socket via [onCancel] so a blocked connect/write returns immediately instead of hanging
 * until its timeout.
 */
private suspend fun <T> cancellableBlockingIo(
    onCancel: () -> Unit,
    block: () -> T,
): T = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { runCatching { onCancel() } }
    transportIoScope.launch {
        val result = runCatching(block)
        if (continuation.isActive) {
            result.fold(
                onSuccess = { continuation.resume(it) },
                onFailure = { continuation.resumeWithException(it) },
            )
        }
    }
}

/** Polls a stream for available bytes and stops after a short quiet period. */
private suspend fun readStream(input: java.io.InputStream, timeoutMs: Long): ByteArray {
    val out = ByteArrayOutputStream()
    val deadline = System.currentTimeMillis() + timeoutMs
    var quietUntil = 0L
    while (System.currentTimeMillis() < deadline) {
        val available = runCatching { input.available() }.getOrDefault(0)
        if (available > 0) {
            val buf = ByteArray(available)
            val count = runCatching { input.read(buf, 0, available) }.getOrDefault(-1)
            if (count > 0) {
                out.write(buf, 0, count)
                quietUntil = System.currentTimeMillis() + 120
            }
        } else if (out.size() > 0 && System.currentTimeMillis() >= quietUntil) {
            break
        } else {
            delay(25)
        }
    }
    return out.toByteArray()
}

object TransportFactory {

    @SuppressLint("MissingPermission")
    fun create(context: Context, printer: app.openthermalprint.core.model.PrinterConfig): PrinterTransport {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        AppLog.i(
            "TransportFactory",
            "create printer=\"${printer.name}\" driver=${printer.driverId} transport=${printer.transport} " +
                "address=${printer.address} port=${printer.port} " +
                "serviceUuid=${printer.serviceUuid ?: "auto"} writeUuid=${printer.writeUuid ?: "auto"} " +
                "adapter=${if (adapter == null) "missing" else "present"}",
        )
        if (printer.transport == app.openthermalprint.core.model.TransportType.SPP ||
            printer.transport == app.openthermalprint.core.model.TransportType.BLE
        ) {
            // Discovery slows connections down on many phones; cancel it before printing.
            val discovering = runCatching { adapter?.isDiscovering == true }.getOrDefault(false)
            if (discovering) AppLog.i("TransportFactory", "cancelling active Bluetooth discovery before connect")
            runCatching { if (adapter?.isDiscovering == true) adapter.cancelDiscovery() }
        }
        return when (printer.transport) {
            app.openthermalprint.core.model.TransportType.SPP -> {
                val device = adapter?.getRemoteDevice(printer.address)
                    ?: throw IOException("Bluetooth is not available")
                SppTransport(device)
            }
            app.openthermalprint.core.model.TransportType.BLE -> {
                val device = adapter?.getRemoteDevice(printer.address)
                    ?: throw IOException("Bluetooth is not available")
                val cat = app.openthermalprint.core.model.Drivers.usesCatProtocol(printer.driverId)
                BleTransport(
                    context = context,
                    device = device,
                    serviceUuid = printer.serviceUuid?.toUuidOrNull()
                        ?: if (cat) UUID.fromString(CatPrinter.SERVICE_UUID) else null,
                    writeUuid = printer.writeUuid?.toUuidOrNull()
                        ?: if (cat) UUID.fromString(CatPrinter.WRITE_UUID) else null,
                )
            }
            app.openthermalprint.core.model.TransportType.TCP -> TcpTransport(printer.address, printer.port)
        }
    }

    private fun String.toUuidOrNull(): UUID? = runCatching { UUID.fromString(this) }.getOrNull()
}
