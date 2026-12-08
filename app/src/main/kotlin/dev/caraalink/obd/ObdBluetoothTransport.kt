package dev.caraalink.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

interface ObdTransport : Closeable {
    val kind: ObdTransportKind
    val isConnected: Boolean

    suspend fun connect(timeoutMs: Long = 10_000L)

    suspend fun sendCommand(command: String, timeoutMs: Long = 2_800L): String
}

/**
 * Bluetooth Classic RFCOMM / SPP ELM327 transport (`00001101-0000-1000-8000-00805F9B34FB`),
 * with RFCOMM channel-1 fallback for clones whose SDP record omits the standard SPP UUID.
 */
class ClassicObdTransport(
    private val context: Context,
    private val address: String,
) : ObdTransport {

    override val kind: ObdTransportKind = ObdTransportKind.CLASSIC

    @Volatile
    private var socket: BluetoothSocket? = null

    @Volatile
    private var connectingSocket: BluetoothSocket? = null

    @Volatile
    private var input: InputStream? = null

    @Volatile
    private var output: OutputStream? = null

    private val ioMutex = Mutex()

    override val isConnected: Boolean
        get() = socket?.isConnected == true

    @SuppressLint("MissingPermission")
    override suspend fun connect(timeoutMs: Long) {
        val btManager = context.getSystemService(BluetoothManager::class.java)
            ?: throw IOException("BluetoothManager unavailable")
        val adapter: BluetoothAdapter = btManager.adapter
            ?: throw IOException("Bluetooth adapter unavailable")
        val device = adapter.getRemoteDevice(address)
        runCatching { adapter.cancelDiscovery() }

        val sock = try {
            withTimeout(timeoutMs.coerceAtLeast(1_000L)) {
                withContext(Dispatchers.IO) {
                    try {
                        val spp = device.createRfcommSocketToServiceRecord(SPP_UUID)
                        connectingSocket = spp
                        spp.connect()
                        spp
                    } catch (primaryErr: Exception) {
                        runCatching { connectingSocket?.close() }
                        connectingSocket = null
                        if (primaryErr is kotlinx.coroutines.CancellationException) throw primaryErr
                        Log.w(TAG, "Standard SPP RFCOMM failed (${primaryErr.message}); trying channel 1 fallback")
                        try {
                            @Suppress("DiscouragedPrivateApi")
                            val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                            val fallback = m.invoke(device, 1) as BluetoothSocket
                            connectingSocket = fallback
                            fallback.connect()
                            fallback
                        } catch (fallbackErr: Exception) {
                            runCatching { connectingSocket?.close() }
                            connectingSocket = null
                            if (fallbackErr is kotlinx.coroutines.CancellationException) throw fallbackErr
                            throw IOException("Bluetooth Classic OBD connect failed: ${fallbackErr.message}", primaryErr)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            runCatching { connectingSocket?.close() }
            connectingSocket = null
            throw t
        }

        connectingSocket = null
        socket = sock
        input = sock.inputStream
        output = sock.outputStream
    }

    override suspend fun sendCommand(command: String, timeoutMs: Long): String = ioMutex.withLock {
        withTimeout(timeoutMs) {
            withContext(Dispatchers.IO) {
                val out = output ?: throw IOException("OBD Classic stream closed")
                val inp = input ?: throw IOException("OBD Classic input closed")

                // Drain any stray bytes waiting before issuing a command
                while (runCatching { inp.available() }.getOrDefault(0) > 0) {
                    inp.read()
                }

                val payload = (command.trim() + "\r").toByteArray(Charsets.US_ASCII)
                out.write(payload)
                out.flush()

                val sb = StringBuilder(64)
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val b = inp.read()
                    if (b < 0) throw IOException("OBD Classic EOF")
                    val ch = b.toChar()
                    if (ch == '>') break
                    sb.append(ch)
                    if (sb.length > 4096) break
                }
                sb.toString()
            }
        }
    }

    override fun close() {
        runCatching { connectingSocket?.close() }
        connectingSocket = null
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null
        output = null
        socket = null
    }

    companion object {
        private const val TAG = "ClassicObdTransport"
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}

/**
 * Bluetooth Low Energy (GATT) ELM327 transport supporting common dual-mode adapters
 * (Veepeak BLE, Vgate iCar Pro BLE, OBDLink CX, Carista, generic FFF0 / FFE0 / 18F0 clones).
 */
class BleObdTransport(
    private val context: Context,
    private val address: String,
) : ObdTransport {

    override val kind: ObdTransportKind = ObdTransportKind.BLE

    @Volatile
    private var gatt: BluetoothGatt? = null

    @Volatile
    private var writeChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var notifyChar: BluetoothGattCharacteristic? = null

    @Volatile
    private var negotiatedPayloadBytes = 20

    @Volatile
    private var connectedFlag = false

    private val ioMutex = Mutex()
    private val rxLock = Any()
    private val rxBuffer = StringBuilder(128)

    @Volatile
    private var pendingConnectDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var pendingWriteDeferred: CompletableDeferred<Unit>? = null

    @Volatile
    private var pendingCommandDeferred: CompletableDeferred<String>? = null

    override val isConnected: Boolean
        get() = connectedFlag && gatt != null && writeChar != null

    @SuppressLint("MissingPermission")
    override suspend fun connect(timeoutMs: Long) {
        val btManager = context.getSystemService(BluetoothManager::class.java)
            ?: throw IOException("BluetoothManager unavailable")
        val adapter = btManager.adapter
            ?: throw IOException("Bluetooth adapter unavailable")
        val device = adapter.getRemoteDevice(address)

        val ready = CompletableDeferred<Unit>()
        pendingConnectDeferred = ready

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    connectedFlag = false
                    ready.completeExceptionally(IOException("BLE GATT error status=$status"))
                    pendingCommandDeferred?.completeExceptionally(IOException("BLE disconnected"))
                    return
                }
                when (newState) {
                    BluetoothProfile.STATE_CONNECTED -> {
                        runCatching { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }
                        if (!g.discoverServices()) {
                            ready.completeExceptionally(IOException("BLE discoverServices returned false"))
                        }
                    }
                    BluetoothProfile.STATE_DISCONNECTED -> {
                        connectedFlag = false
                        ready.completeExceptionally(IOException("BLE GATT disconnected"))
                        pendingCommandDeferred?.completeExceptionally(IOException("BLE disconnected"))
                    }
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    ready.completeExceptionally(IOException("BLE service discovery status=$status"))
                    return
                }
                val pair = selectObdCharacteristics(g)
                if (pair == null) {
                    ready.completeExceptionally(IOException("No compatible BLE OBD GATT service found"))
                    return
                }
                writeChar = pair.first
                notifyChar = pair.second

                val enableOk = g.setCharacteristicNotification(pair.second, true)
                val cccd = pair.second.getDescriptor(CCCD_UUID)
                if (!enableOk || cccd == null) {
                    // Some FFE0 clones allow notifications without explicit CCCD write
                    connectedFlag = true
                    runCatching { g.requestMtu(185) }
                    ready.complete(Unit)
                    return
                }
                val supportsIndicate = (pair.second.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                val supportsNotify = (pair.second.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                val value = if (supportsNotify || !supportsIndicate) {
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                } else {
                    BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                }
                val wrote = writeCccdDescriptor(g, cccd, value)
                if (!wrote) {
                    connectedFlag = true
                    ready.complete(Unit)
                }
            }

            override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                if (descriptor.uuid == CCCD_UUID) {
                    if (status == BluetoothGatt.GATT_SUCCESS) {
                        runCatching { g.requestMtu(185) }
                        connectedFlag = true
                        ready.complete(Unit)
                    } else {
                        ready.completeExceptionally(IOException("BLE CCCD enable failed status=$status"))
                    }
                }
            }

            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS && mtu >= 23) {
                    negotiatedPayloadBytes = (mtu - 3).coerceIn(20, 180)
                }
            }

            override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    pendingWriteDeferred?.complete(Unit)
                } else {
                    pendingWriteDeferred?.completeExceptionally(IOException("BLE write status=$status"))
                }
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                @Suppress("DEPRECATION")
                val bytes = characteristic.value ?: return
                onIncomingBytes(bytes)
            }

            override fun onCharacteristicChanged(
                g: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                onIncomingBytes(value)
            }
        }

        val created = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        } else {
            device.connectGatt(context, false, callback)
        } ?: throw IOException("connectGatt returned null")

        gatt = created
        try {
            withTimeout(timeoutMs) {
                ready.await()
            }
        } catch (t: Throwable) {
            close()
            throw t
        }
    }

    private fun onIncomingBytes(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val chunk = bytes.toString(Charsets.US_ASCII)
        var completed: String? = null
        synchronized(rxLock) {
            rxBuffer.append(chunk)
            val promptIdx = rxBuffer.indexOf(">")
            if (promptIdx >= 0) {
                completed = rxBuffer.substring(0, promptIdx)
                rxBuffer.delete(0, promptIdx + 1)
            }
        }
        completed?.let { result ->
            pendingCommandDeferred?.complete(result)
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun sendCommand(command: String, timeoutMs: Long): String = ioMutex.withLock {
        val g = gatt ?: throw IOException("BLE OBD not connected")
        val ch = writeChar ?: throw IOException("BLE OBD write characteristic missing")

        synchronized(rxLock) {
            rxBuffer.clear()
        }
        val responseDeferred = CompletableDeferred<String>()
        pendingCommandDeferred = responseDeferred
        try {
            val bytes = (command.trim() + "\r").toByteArray(Charsets.US_ASCII)
            val chunkLimit = negotiatedPayloadBytes.coerceAtLeast(20)
            val writeType = if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0 &&
                (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) == 0
            ) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }

            var offset = 0
            while (offset < bytes.size) {
                val end = minOf(offset + chunkLimit, bytes.size)
                val slice = bytes.copyOfRange(offset, end)
                val writeWait = if (writeType == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) {
                    CompletableDeferred<Unit>().also { pendingWriteDeferred = it }
                } else {
                    null
                }
                val initiated = writeCharacteristicBytes(g, ch, slice, writeType)
                if (!initiated) {
                    throw IOException("BLE characteristic write failed to initiate")
                }
                if (writeWait != null) {
                    withTimeout(timeoutMs) { writeWait.await() }
                }
                offset = end
            }

            return withTimeout(timeoutMs) {
                responseDeferred.await()
            }
        } finally {
            pendingCommandDeferred = null
            pendingWriteDeferred = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeCccdDescriptor(
        g: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        g.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
    } else {
        @Suppress("DEPRECATION")
        descriptor.value = value
        @Suppress("DEPRECATION")
        g.writeDescriptor(descriptor)
    }

    @SuppressLint("MissingPermission")
    private fun writeCharacteristicBytes(
        g: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        writeType: Int,
    ): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        g.writeCharacteristic(characteristic, value, writeType) == BluetoothStatusCodes.SUCCESS
    } else {
        @Suppress("DEPRECATION")
        characteristic.writeType = writeType
        @Suppress("DEPRECATION")
        characteristic.value = value
        @Suppress("DEPRECATION")
        g.writeCharacteristic(characteristic)
    }

    private fun selectObdCharacteristics(
        g: BluetoothGatt,
    ): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
        val orderedServices = g.services.sortedBy { svc ->
            val short = svc.uuid.toString().lowercase()
            when {
                short.contains("fff0") -> 0
                short.contains("18f0") -> 1
                short.contains("ffe0") -> 2
                short.startsWith("e7810a71") -> 3
                short.startsWith("0000180") -> 99 // skip standard Generic Access / Generic Attribute / Battery
                else -> 10
            }
        }

        for (service in orderedServices) {
            val short = service.uuid.toString().lowercase()
            if (short.startsWith("00001800") || short.startsWith("00001801") || short.startsWith("0000180a")) {
                continue
            }
            val chars = service.characteristics
            val notifyCandidates = chars.filter { c ->
                (c.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0
            }
            val writeCandidates = chars.filter { c ->
                (c.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)) != 0
            }
            if (notifyCandidates.isNotEmpty() && writeCandidates.isNotEmpty()) {
                val write = writeCandidates.firstOrNull { (it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 }
                    ?: writeCandidates.first()
                val notify = notifyCandidates.firstOrNull { (it.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 }
                    ?: notifyCandidates.first()
                return write to notify
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    override fun close() {
        connectedFlag = false
        pendingConnectDeferred?.cancel()
        pendingWriteDeferred?.cancel()
        pendingCommandDeferred?.cancel()
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        writeChar = null
        notifyChar = null
    }

    companion object {
        private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
