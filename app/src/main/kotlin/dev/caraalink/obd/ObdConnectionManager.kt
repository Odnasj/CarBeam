package dev.caraalink.obd

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import dev.caraalink.settings.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException

data class ObdDeviceCandidate(
    val name: String,
    val address: String,
    val transport: AppSettings.ObdTransportType,
    val rssi: Int? = null,
    val isBonded: Boolean = false,
    val likelyObd: Boolean = false,
)

/**
 * Manages background ELM327 OBD-II connection lifecycle, supported PID discovery, tiered fast/slow
 * telemetry polling, on-demand Mode 03 DTC fault reads, and BLE + Classic candidate scanning.
 */
object ObdConnectionManager {

    private const val TAG = "ObdConnectionManager"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(ObdLiveSnapshot())
    val state: StateFlow<ObdLiveSnapshot> = _state.asStateFlow()

    private val _scanCandidates = MutableStateFlow<List<ObdDeviceCandidate>>(emptyList())
    val scanCandidates: StateFlow<List<ObdDeviceCandidate>> = _scanCandidates.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    @Volatile
    private var sessionJob: Job? = null

    @Volatile
    private var scanTimeoutJob: Job? = null

    @Volatile
    private var activeTransport: ObdTransport? = null

    @Volatile
    private var pendingDtcScanRequested = false

    @Volatile
    private var activeScanCallback: ScanCallback? = null

    private val discoveredMap = LinkedHashMap<String, ObdDeviceCandidate>()

    private val OBD_NAME_KEYWORDS = listOf(
        "OBD", "ELM", "VEEPEAK", "VGATE", "ICAR", "KONNWEI",
        "BAFX", "CARISTA", "OBDLINK", "SCAN", "V-LINK", "IOS-VLINK",
    )

    private val ESSENTIAL_FALLBACK_PIDS = setOf(
        ObdPidSpec.ENGINE_RPM.pid,
        ObdPidSpec.VEHICLE_SPEED.pid,
        ObdPidSpec.COOLANT_TEMP.pid,
        ObdPidSpec.ENGINE_LOAD.pid,
        ObdPidSpec.THROTTLE_POS.pid,
        ObdPidSpec.CONTROL_VOLTAGE.pid,
    )

    fun requiredRuntimePermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun hasConnectPermission(context: Context): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    } else {
        context.checkSelfPermission(Manifest.permission.BLUETOOTH) == PackageManager.PERMISSION_GRANTED || true
    }

    fun hasScanPermission(context: Context): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    } else {
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    fun isConfigured(context: Context): Boolean = !AppSettings.obdDeviceAddress(context).isNullOrBlank()

    fun shouldShowMotorTab(context: Context): Boolean =
        isConfigured(context) || _state.value.isBusyOrConnected || AppSettings.obdKeepMotorTabVisible(context)

    fun startIfAutoConnectEnabled(context: Context) {
        val appCtx = context.applicationContext
        if (!AppSettings.obdAutoConnect(appCtx)) return
        val address = AppSettings.obdDeviceAddress(appCtx) ?: return
        if (!hasConnectPermission(appCtx)) return
        if (sessionJob?.isActive == true && _state.value.deviceAddress == address) return
        connect(appCtx, address, AppSettings.obdDeviceName(appCtx), AppSettings.obdTransportType(appCtx))
    }

    fun connect(
        context: Context,
        address: String,
        name: String? = null,
        transport: AppSettings.ObdTransportType = AppSettings.obdTransportType(context),
    ) {
        val appCtx = context.applicationContext
        if (!hasConnectPermission(appCtx)) {
            _state.value = _state.value.copy(
                connectionState = ObdConnectionState.ERROR,
                deviceAddress = address,
                deviceName = name,
                statusMessage = "Bluetooth permission required",
            )
            return
        }
        sessionJob?.cancel()
        closeActiveTransport()

        sessionJob = scope.launch {
            var backoffMs = 3_000L
            while (isActive) {
                val success = runSingleConnectionSession(appCtx, address, name, transport)
                if (!isActive) break
                if (success) {
                    backoffMs = 3_000L
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(20_000L)
            }
        }
    }

    fun reconnectNow(context: Context) {
        val appCtx = context.applicationContext
        val address = AppSettings.obdDeviceAddress(appCtx) ?: return
        connect(appCtx, address, AppSettings.obdDeviceName(appCtx), AppSettings.obdTransportType(appCtx))
    }

    fun disconnect() {
        sessionJob?.cancel()
        sessionJob = null
        closeActiveTransport()
        _state.value = ObdLiveSnapshot(connectionState = ObdConnectionState.DISCONNECTED)
    }

    fun requestDtcScan(context: Context) {
        if (!_state.value.isConnected) {
            reconnectNow(context)
            return
        }
        pendingDtcScanRequested = true
        _state.value = _state.value.copy(dtcScanInProgress = true)
    }

    @SuppressLint("MissingPermission")
    fun refreshBondedCandidates(context: Context) {
        val appCtx = context.applicationContext
        if (!hasConnectPermission(appCtx)) return
        val adapter = appCtx.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        synchronized(discoveredMap) {
            val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
            for (dev in bonded) {
                val devName = dev.name?.takeIf { it.isNotBlank() } ?: dev.address
                val likely = isLikelyObdName(devName)
                val transport = when (dev.type) {
                    BluetoothDevice.DEVICE_TYPE_LE -> AppSettings.ObdTransportType.BLE
                    BluetoothDevice.DEVICE_TYPE_CLASSIC -> AppSettings.ObdTransportType.CLASSIC
                    else -> AppSettings.ObdTransportType.AUTO
                }
                val existing = discoveredMap[dev.address]
                discoveredMap[dev.address] = ObdDeviceCandidate(
                    name = devName,
                    address = dev.address,
                    transport = existing?.transport ?: transport,
                    rssi = existing?.rssi,
                    isBonded = true,
                    likelyObd = likely,
                )
            }
            emitSortedCandidatesLocked()
        }
    }

    @SuppressLint("MissingPermission")
    fun startCandidateScan(context: Context) {
        val appCtx = context.applicationContext
        refreshBondedCandidates(appCtx)
        if (!hasScanPermission(appCtx)) return
        val adapter = appCtx.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!adapter.isEnabled) return

        stopCandidateScan(appCtx)
        val scanner = adapter.bluetoothLeScanner ?: return
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                val devName = runCatching { result.scanRecord?.deviceName ?: dev.name }.getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: return
                val hasObdUuid = result.scanRecord?.serviceUuids?.any { parcel ->
                    val s = parcel.uuid.toString().lowercase()
                    s.contains("fff0") || s.contains("ffe0") || s.contains("18f0") || s.startsWith("e7810a71")
                } == true
                val likely = hasObdUuid || isLikelyObdName(devName)
                synchronized(discoveredMap) {
                    val prev = discoveredMap[dev.address]
                    discoveredMap[dev.address] = ObdDeviceCandidate(
                        name = devName,
                        address = dev.address,
                        transport = if (prev?.isBonded == true && dev.type == BluetoothDevice.DEVICE_TYPE_DUAL) {
                            AppSettings.ObdTransportType.AUTO
                        } else {
                            AppSettings.ObdTransportType.BLE
                        },
                        rssi = result.rssi,
                        isBonded = prev?.isBonded == true || dev.bondState == BluetoothDevice.BOND_BONDED,
                        likelyObd = likely || (prev?.likelyObd == true),
                    )
                    emitSortedCandidatesLocked()
                }
            }
        }

        activeScanCallback = callback
        _isScanning.value = true
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        runCatching { scanner.startScan(null, settings, callback) }
            .onFailure {
                Log.w(TAG, "BLE scan start failed: ${it.message}")
                _isScanning.value = false
                activeScanCallback = null
                return
            }

        scanTimeoutJob?.cancel()
        scanTimeoutJob = scope.launch {
            delay(10_000L)
            stopCandidateScan(appCtx)
        }
    }

    @SuppressLint("MissingPermission")
    fun stopCandidateScan(context: Context) {
        scanTimeoutJob?.cancel()
        scanTimeoutJob = null
        val cb = activeScanCallback ?: run {
            _isScanning.value = false
            return
        }
        activeScanCallback = null
        _isScanning.value = false
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        runCatching { adapter.bluetoothLeScanner?.stopScan(cb) }
    }

    private fun emitSortedCandidatesLocked() {
        _scanCandidates.value = discoveredMap.values.sortedWith(
            compareByDescending<ObdDeviceCandidate> { it.likelyObd }
                .thenByDescending { it.isBonded }
                .thenByDescending { it.rssi ?: Int.MIN_VALUE }
                .thenBy { it.name.lowercase() },
        )
    }

    private fun isLikelyObdName(name: String): Boolean {
        val up = name.uppercase()
        return OBD_NAME_KEYWORDS.any { up.contains(it) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun runSingleConnectionSession(
        appCtx: Context,
        address: String,
        preferredName: String?,
        transportPref: AppSettings.ObdTransportType,
    ): Boolean {
        val btAdapter: BluetoothAdapter? = appCtx.getSystemService(BluetoothManager::class.java)?.adapter
        val device = runCatching { btAdapter?.getRemoteDevice(address) }.getOrNull()
        val resolvedName = preferredName ?: runCatching { device?.name }.getOrNull() ?: address

        _state.value = ObdLiveSnapshot(
            connectionState = ObdConnectionState.CONNECTING,
            deviceName = resolvedName,
            deviceAddress = address,
            statusMessage = "Connecting…",
        )

        val transportOrder = resolveTransportOrder(transportPref, device?.type)
        var connectedTransport: ObdTransport? = null
        var lastError: Throwable? = null

        for (kind in transportOrder) {
            val candidate: ObdTransport = when (kind) {
                AppSettings.ObdTransportType.BLE -> BleObdTransport(appCtx, address)
                AppSettings.ObdTransportType.CLASSIC,
                AppSettings.ObdTransportType.AUTO,
                -> ClassicObdTransport(appCtx, address)
            }
            try {
                candidate.connect(timeoutMs = 9_000L)
                kotlin.coroutines.coroutineContext.ensureActive()
                connectedTransport = candidate
                activeTransport = candidate
                break
            } catch (ce: CancellationException) {
                candidate.close()
                throw ce
            } catch (t: Throwable) {
                candidate.close()
                lastError = t
                Log.w(TAG, "OBD connect attempt via $kind failed: ${t.message}")
            }
        }

        if (connectedTransport == null) {
            _state.value = _state.value.copy(
                connectionState = ObdConnectionState.ERROR,
                transportUsed = ObdTransportKind.NONE,
                speedKmh = null,
                rpm = null,
                statusMessage = lastError?.message ?: "Adapter unreachable",
            )
            return false
        }

        try {
            _state.value = _state.value.copy(
                connectionState = ObdConnectionState.INITIALIZING,
                transportUsed = connectedTransport.kind,
                statusMessage = "Initializing ELM327…",
            )

            for (cmd in ObdProtocol.INIT_COMMANDS) {
                runCatching { connectedTransport.sendCommand(cmd, timeoutMs = 2_500L) }
                if (cmd == "AT Z") delay(450L)
            }

            val protoRaw = runCatching { connectedTransport.sendCommand("AT DP", timeoutMs = 2_000L) }.getOrNull()
            val protocolName = protoRaw?.let { ObdProtocol.cleanResponseLines(it).firstOrNull() }

            var snapshot = _state.value.copy(
                connectionState = ObdConnectionState.CONNECTED,
                protocolName = protocolName,
                statusMessage = null,
                lastUpdatedMs = System.currentTimeMillis(),
            )

            // Read initial battery voltage via AT RV before ignition check
            val rvRaw = runCatching { connectedTransport.sendCommand("AT RV", timeoutMs = 1_500L) }.getOrNull()
            val rvVolts = rvRaw?.let { ObdProtocol.parseAtRvVoltage(it) }
            if (rvVolts != null) {
                snapshot = snapshot.copy(voltageV = rvVolts)
            }

            // Discover all supported Mode 01 PIDs cleanly via SAE J1979 chaining
            val supportedPids = discoverSupportedPids(connectedTransport)
            snapshot = snapshot.copy(supportedPids = supportedPids)
            _state.value = snapshot

            val effectivePids = if (supportedPids.isNotEmpty()) supportedPids else ESSENTIAL_FALLBACK_PIDS
            val fastQueue = ObdPidSpec.entries.filter { it.isFastTier && it.pid in effectivePids }
            val slowQueue = ObdPidSpec.entries.filter { !it.isFastTier && it.pid in effectivePids }

            val disabledPids = HashSet<Int>()
            val noDataStreak = HashMap<Int, Int>()
            var slowCursor = 0
            var fastCycleCounter = 0
            var consecutiveTransportErrors = 0

            while (kotlin.coroutines.coroutineContext.isActive && connectedTransport.isConnected) {
                // High-priority on-demand DTC scan
                if (pendingDtcScanRequested) {
                    pendingDtcScanRequested = false
                    snapshot = executeDtcScan(connectedTransport, snapshot)
                    _state.value = snapshot
                }

                val activeFast = fastQueue.filter { it.pid !in disabledPids }
                if (activeFast.isEmpty()) {
                    // Vehicle ignition is likely off (sleeping / ECU unreachable); keep checking battery & RPM gently
                    delay(2_000L)
                    val rvRetry = runCatching { connectedTransport.sendCommand("AT RV", timeoutMs = 1_800L) }.getOrNull()
                    val v = rvRetry?.let { ObdProtocol.parseAtRvVoltage(it) }
                    if (v != null) {
                        snapshot = snapshot.copy(voltageV = v, lastUpdatedMs = System.currentTimeMillis())
                        _state.value = snapshot
                    }
                    // Periodically re-probe RPM in case engine was started
                    val rpmProbe = runCatching { connectedTransport.sendCommand(ObdPidSpec.ENGINE_RPM.command, timeoutMs = 2_000L) }.getOrNull()
                    if (rpmProbe != null) {
                        val parsed = ObdProtocol.parseMode01Pid(ObdPidSpec.ENGINE_RPM.pid, rpmProbe, snapshot, System.currentTimeMillis())
                        if (parsed != null) {
                            disabledPids.clear()
                            snapshot = parsed
                            _state.value = snapshot
                        }
                    }
                    continue
                }

                for (spec in activeFast) {
                    if (sessionJob?.isActive != true) break
                    val nowMs = System.currentTimeMillis()
                    val result = runCatching { connectedTransport.sendCommand(spec.command, timeoutMs = 1_800L) }
                    if (result.isFailure) {
                        consecutiveTransportErrors++
                        if (consecutiveTransportErrors >= 5) {
                            throw result.exceptionOrNull() ?: IOException("OBD polling aborted after errors")
                        }
                        continue
                    }
                    consecutiveTransportErrors = 0
                    val raw = result.getOrNull().orEmpty()
                    val updated = ObdProtocol.parseMode01Pid(spec.pid, raw, snapshot, nowMs)
                    if (updated != null) {
                        noDataStreak[spec.pid] = 0
                        snapshot = updated
                        _state.value = snapshot
                    } else if (ObdProtocol.isErrorResponse(raw)) {
                        val count = (noDataStreak[spec.pid] ?: 0) + 1
                        noDataStreak[spec.pid] = count
                        if (count >= 4) disabledPids.add(spec.pid)
                    }
                }

                // Interleave one slow metric every 4 fast passes
                fastCycleCounter++
                val activeSlow = slowQueue.filter { it.pid !in disabledPids }
                if (fastCycleCounter % 4 == 0) {
                    if (activeSlow.isNotEmpty()) {
                        val spec = activeSlow[slowCursor % activeSlow.size]
                        slowCursor++
                        val nowMs = System.currentTimeMillis()
                        val raw = runCatching { connectedTransport.sendCommand(spec.command, timeoutMs = 2_000L) }.getOrNull()
                        if (raw != null) {
                            val updated = ObdProtocol.parseMode01Pid(spec.pid, raw, snapshot, nowMs)
                            if (updated != null) {
                                noDataStreak[spec.pid] = 0
                                snapshot = updated
                                _state.value = snapshot
                            } else if (ObdProtocol.isErrorResponse(raw)) {
                                val count = (noDataStreak[spec.pid] ?: 0) + 1
                                noDataStreak[spec.pid] = count
                                if (count >= 3) disabledPids.add(spec.pid)
                            }
                        }
                    }
                    if (ObdPidSpec.CONTROL_VOLTAGE.pid !in activeSlow.map { it.pid }) {
                        val rv = runCatching { connectedTransport.sendCommand("AT RV", timeoutMs = 1_500L) }.getOrNull()
                        val volts = rv?.let { ObdProtocol.parseAtRvVoltage(it) }
                        if (volts != null) {
                            snapshot = snapshot.copy(voltageV = volts, lastUpdatedMs = System.currentTimeMillis())
                            _state.value = snapshot
                        }
                    }
                }

                delay(65L)
            }
            return true
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "OBD session ended: ${t.message}")
            _state.value = _state.value.copy(
                connectionState = ObdConnectionState.ERROR,
                speedKmh = null,
                rpm = null,
                statusMessage = t.message ?: "OBD disconnected",
            )
            return false
        } finally {
            closeTransportIfSame(connectedTransport)
        }
    }

    private suspend fun discoverSupportedPids(transport: ObdTransport): Set<Int> {
        val all = LinkedHashSet<Int>()
        for ((basePid, cmd) in ObdProtocol.DISCOVERY_BASES) {
            val raw = runCatching { transport.sendCommand(cmd, timeoutMs = 3_000L) }.getOrNull() ?: break
            val parsed = ObdProtocol.parseSupportedPidsBitmask(basePid, raw)
            if (parsed.isEmpty()) break
            all.addAll(parsed)
            val nextRangeMarker = basePid + 0x20
            if (nextRangeMarker !in parsed) break
        }
        return all
    }

    private suspend fun executeDtcScan(
        transport: ObdTransport,
        current: ObdLiveSnapshot,
    ): ObdLiveSnapshot {
        val nowMs = System.currentTimeMillis()
        var next = current.copy(dtcScanInProgress = true)
        _state.value = next

        val statusRaw = runCatching { transport.sendCommand(ObdPidSpec.MIL_STATUS.command, timeoutMs = 2_400L) }.getOrNull()
        if (statusRaw != null) {
            ObdProtocol.parseMode01Pid(0x01, statusRaw, next, nowMs)?.let { next = it }
        }
        val dtcRaw = runCatching { transport.sendCommand("03", timeoutMs = 3_200L) }.getOrNull()
        val dtcs = dtcRaw?.let { ObdProtocol.parseMode03Dtcs(it) } ?: emptyList()

        return next.copy(
            dtcs = dtcs,
            ecuDtcCount = maxOf(next.ecuDtcCount, dtcs.size),
            dtcScanInProgress = false,
            lastDtcScanMs = System.currentTimeMillis(),
            lastUpdatedMs = System.currentTimeMillis(),
        )
    }

    private fun resolveTransportOrder(
        pref: AppSettings.ObdTransportType,
        deviceType: Int?,
    ): List<AppSettings.ObdTransportType> = when (pref) {
        AppSettings.ObdTransportType.CLASSIC -> listOf(AppSettings.ObdTransportType.CLASSIC)
        AppSettings.ObdTransportType.BLE -> listOf(AppSettings.ObdTransportType.BLE)
        AppSettings.ObdTransportType.AUTO -> when (deviceType) {
            BluetoothDevice.DEVICE_TYPE_LE -> listOf(AppSettings.ObdTransportType.BLE, AppSettings.ObdTransportType.CLASSIC)
            BluetoothDevice.DEVICE_TYPE_CLASSIC -> listOf(AppSettings.ObdTransportType.CLASSIC, AppSettings.ObdTransportType.BLE)
            else -> listOf(AppSettings.ObdTransportType.CLASSIC, AppSettings.ObdTransportType.BLE)
        }
    }

    private fun closeActiveTransport() {
        val t = activeTransport
        activeTransport = null
        runCatching { t?.close() }
    }

    private fun closeTransportIfSame(expected: ObdTransport) {
        if (activeTransport === expected) {
            activeTransport = null
        }
        runCatching { expected.close() }
    }
}
