package dev.caraalink.wireless

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pDeviceList
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import dev.caraalink.diagnostics.DiagnosticLogger
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Wi-Fi Direct, Traditional Wi-Fi LAN (`wlan*`), and Hotspot (`ap*`/`swlan*`) discovery to the car:
 * scans all wireless interfaces simultaneously, binds sockets to the matching Android Network, and recovers
 * cleanly if Hotspot forces Wi-Fi Direct off.
 */
@SuppressLint("MissingPermission")
class WirelessLink(
    private val context: Context,
    private val logger: DiagnosticLogger,
    private val listener: Listener,
) {
    interface Listener {
        fun onPeers(peers: List<NearbyDevice>)
        fun onCarReachable(host: String, local: InetAddress?)
        fun onGroupLost()
        fun onWifiOff()
        fun onHotspotBlockingWifiDirect() {}
        fun onWifiDirectRestored() {}
    }

    private val main = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(WifiP2pManager::class.java)
    private val channel = manager?.initialize(context, Looper.getMainLooper(), null)
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private var nsdListener: NsdManager.DiscoveryListener? = null
    private var nsdConnectOnFirst = false
    private val seen = ConcurrentHashMap<String, WifiP2pDevice>()
    private val seenMdns = ConcurrentHashMap<String, NearbyDevice>()
    private val seenNetwork = ConcurrentHashMap<String, NearbyDevice>()
    private val networkProbeBusy = AtomicBoolean(false)
    private var scanning = false
    private var closed = false
    private var groupFormed = false
    private var p2pEnabled = runCatching {
        context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
    }.getOrDefault(false)
    @Volatile
    private var connectedViaDirectIp = false
    @Volatile
    private var preferredScanIp: String? = null

    private val wifiNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (!closed && scanning) {
                main.post {
                    if (!closed && scanning) {
                        ensureScanNsdRunning()
                        probeLanAndHotspotAsync()
                    }
                }
            }
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            if (!closed && scanning) {
                main.post {
                    if (!closed && scanning) {
                        ensureScanNsdRunning()
                        probeLanAndHotspotAsync()
                    }
                }
            }
        }

        override fun onLost(network: Network) {
            if (!closed && scanning) {
                main.post {
                    if (!closed && scanning) probeLanAndHotspotAsync()
                }
            }
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (closed) return
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val enabled = intent.getIntExtra(
                        WifiP2pManager.EXTRA_WIFI_STATE,
                        -1,
                    ) == WifiP2pManager.WIFI_P2P_STATE_ENABLED
                    p2pEnabled = enabled
                    if (enabled) {
                        logger.log("Wi-Fi Direct enabled")
                        listener.onWifiDirectRestored()
                        val mgr = manager
                        val ch = channel
                        if (scanning && mgr != null && ch != null) {
                            mgr.discoverPeers(ch, logged("scan"))
                        }
                    } else {
                        val hotspotActive = HotspotNetworkHelper.isHotspotActive(context)
                        val wifiClientOn = runCatching {
                            context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
                        }.getOrDefault(false)
                        when {
                            connectedViaDirectIp -> {
                                logger.log("Wi-Fi Direct disabled; keeping active Wi-Fi/Hotspot IP car link")
                            }
                            hotspotActive || wifiClientOn -> {
                                logger.log("Wi-Fi Direct disabled (hotspot=$hotspotActive, wifi=$wifiClientOn) — falling back to Wi-Fi/Hotspot scan")
                                if (hotspotActive) listener.onHotspotBlockingWifiDirect()
                                if (groupFormed) {
                                    // Android often kills P2P without emitting groupFormed=false first; trigger recovery immediately.
                                    groupFormed = false
                                    stopNsd()
                                    listener.onGroupLost()
                                } else if (scanning) {
                                    ensureScanNsdRunning()
                                    probeLanAndHotspotAsync()
                                }
                            }
                            else -> {
                                logger.log("Wi-Fi Direct off")
                                listener.onWifiOff()
                            }
                        }
                    }
                }
                HotspotNetworkHelper.WIFI_AP_STATE_CHANGED_ACTION -> {
                    val apState = intent.getIntExtra(HotspotNetworkHelper.EXTRA_WIFI_AP_STATE, -1)
                    if (apState == 13) { // WIFI_AP_STATE_ENABLED
                        logger.log("Hotspot AP enabled")
                        if (!p2pEnabled) listener.onHotspotBlockingWifiDirect()
                        if (scanning) {
                            ensureScanNsdRunning()
                            probeLanAndHotspotAsync()
                        }
                    } else if (apState == 11) { // WIFI_AP_STATE_DISABLED
                        logger.log("Hotspot AP disabled")
                        seenNetwork.entries.removeIf { it.value.viaHotspot }
                        emitCombinedPeers()
                        listener.onWifiDirectRestored()
                        val mgr = manager
                        val ch = channel
                        if (scanning && mgr != null && ch != null) {
                            mgr.discoverPeers(ch, logged("scan"))
                        }
                    }
                }
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    val mgr = manager ?: return
                    val ch = channel ?: return
                    mgr.requestPeers(ch, ::onPeerList)
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    val mgr = manager ?: return
                    val ch = channel ?: return
                    mgr.requestConnectionInfo(ch, ::onConnectionInfo)
                }
            }
        }
    }

    private val rescan = object : Runnable {
        override fun run() {
            if (!scanning || closed) return
            val mgr = manager
            val ch = channel
            if (mgr != null && ch != null) {
                mgr.discoverPeers(
                    ch,
                    object : WifiP2pManager.ActionListener {
                        override fun onSuccess() = logger.log("scan: ok")
                        override fun onFailure(reason: Int) {
                            logger.log("scan failed: reason $reason")
                            if (!closed && HotspotNetworkHelper.isHotspotActive(context)) {
                                listener.onHotspotBlockingWifiDirect()
                            }
                        }
                    },
                )
            }
            ensureScanNsdRunning()
            probeLanAndHotspotAsync()
            main.postDelayed(this, RESCAN_MS)
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(HotspotNetworkHelper.WIFI_AP_STATE_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        runCatching {
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            connectivity?.registerNetworkCallback(req, wifiNetworkCallback)
        }
        if (manager == null || channel == null) {
            logger.log("Wi-Fi Direct unavailable on this device")
        }
    }

    /** Scans across Wi-Fi Direct, traditional Wi-Fi LAN (`wlan*`), mDNS, and Hotspot clients every 8 s. */
    fun scan(priorityIp: String? = null) {
        preferredScanIp = priorityIp?.takeIf { HotspotNetworkHelper.isIpAddress(it) }
        if (scanning || closed) return
        val canProbeAny = (manager != null && channel != null) ||
            HotspotNetworkHelper.isHotspotActive(context) ||
            HotspotNetworkHelper.activeEndpoints().any { HotspotNetworkHelper.isLanOrHotspotCandidateEndpoint(it) } ||
            preferredScanIp != null
        if (!canProbeAny) return
        scanning = true
        rescan.run()
    }

    @SuppressLint("Range")
    fun connect(address: String) {
        stopScanning()
        if (HotspotNetworkHelper.isIpAddress(address)) {
            stopNsd()
            connectedViaDirectIp = true
            val local = HotspotNetworkHelper.localAddressForHost(address)
            logger.log("connecting over Wi-Fi/Hotspot IP to $address (local=${local?.hostAddress})")
            listener.onCarReachable(address, local)
            return
        }
        connectedViaDirectIp = false
        val mgr = manager ?: return
        val ch = channel ?: return
        val device = seen[address]
        val config = WifiP2pConfig().apply {
            deviceAddress = address
            groupOwnerIntent = -1
            if (device == null || device.wpsPbcSupported()) wps.setup = WpsInfo.PBC
        }
        logger.log("connecting to ${device?.deviceName ?: address}")
        mgr.connect(ch, config, logged("connect"))
    }

    fun disconnect() {
        connectedViaDirectIp = false
        val mgr = manager ?: return
        val ch = channel ?: return
        mgr.removeGroup(ch, logged("disconnect"))
    }

    fun close() {
        if (closed) return
        closed = true
        stopScanning()
        stopNsd()
        main.removeCallbacksAndMessages(null)
        val mgr = manager
        val ch = channel
        if (mgr != null && ch != null) {
            runCatching { mgr.stopPeerDiscovery(ch, null) }
            runCatching { mgr.cancelConnect(ch, null) }
        }
        runCatching { context.unregisterReceiver(receiver) }
        runCatching { connectivity?.unregisterNetworkCallback(wifiNetworkCallback) }
        runCatching { ch?.close() }
    }

    private fun stopScanning() {
        scanning = false
        main.removeCallbacks(rescan)
    }

    private fun onPeerList(list: WifiP2pDeviceList) {
        seen.clear()
        list.deviceList.filter { !it.deviceName.isNullOrBlank() }.forEach { d ->
            seen[d.deviceAddress] = d
            // Every drive's log shows whether the car's address changes after a restart.
            logger.log("peer: '${d.deviceName}' ${d.deviceAddress} type=${d.primaryDeviceType} status=${d.status}")
        }
        emitCombinedPeers()
    }

    private fun emitCombinedPeers() {
        if (closed) return
        val byAddress = LinkedHashMap<String, NearbyDevice>()
        seen.values.forEach { d ->
            byAddress[d.deviceAddress] = NearbyDevice(
                name = d.deviceName,
                address = d.deviceAddress,
                isCar = isCarType(d.primaryDeviceType),
            )
        }
        seenNetwork.values.forEach { dev ->
            byAddress[dev.address] = dev
        }
        // Prefer mDNS service names over generic IP labels for the same host.
        seenMdns.values.forEach { dev ->
            byAddress[dev.address] = dev
        }
        listener.onPeers(byAddress.values.toList())
    }

    private fun onConnectionInfo(info: WifiP2pInfo) {
        if (closed) return
        if (info.groupFormed) {
            if (groupFormed) return
            groupFormed = true
            connectedViaDirectIp = false
            logger.log("group formed: phoneIsOwner=${info.isGroupOwner} owner=${info.groupOwnerAddress?.hostAddress}")
            val owner = info.groupOwnerAddress?.hostAddress
            if (!info.isGroupOwner && owner != null) {
                listener.onCarReachable(owner, HotspotNetworkHelper.localAddressForHost(owner) ?: p2pAddress())
            } else {
                findCarByMdns(connectOnFirst = true)
            }
        } else if (groupFormed) {
            groupFormed = false
            stopNsd()
            logger.log("group lost")
            if (!connectedViaDirectIp) {
                listener.onGroupLost()
            }
        }
    }

    private fun ensureScanNsdRunning() {
        if (nsdListener != null && !nsdConnectOnFirst) return
        findCarByMdns(connectOnFirst = false)
    }

    /**
     * Discovers `_EasyConn._tcp.` cars either to auto-connect immediately (P2P Group Owner mode)
     * or to populate reachable cars over traditional Wi-Fi / Hotspot while scanning.
     */
    private fun findCarByMdns(connectOnFirst: Boolean) {
        stopNsd()
        val nsdMgr = nsd ?: return
        nsdConnectOnFirst = connectOnFirst
        val reported = AtomicBoolean(false)
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = logger.log("mDNS: looking for $type (auto=$connectOnFirst)")
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) {
                logger.log("mDNS: start failed $code")
                nsdListener = null
            }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onServiceLost(s: NsdServiceInfo) {
                val removed = seenMdns.entries.removeIf { it.value.name == s.serviceName }
                if (removed && !closed) main.post { emitCombinedPeers() }
            }
            override fun onServiceFound(s: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                nsdMgr.resolveService(s, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(s: NsdServiceInfo, code: Int) = logger.log("mDNS: resolve failed $code")
                    override fun onServiceResolved(s: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val host = s.host?.hostAddress ?: return
                        val port = s.port
                        val label = s.serviceName?.takeIf { it.isNotBlank() } ?: "Car ($host)"
                        logger.log("mDNS: '$label' at $host:$port")
                        if (closed) return
                        if (connectOnFirst) {
                            if (reported.compareAndSet(false, true)) {
                                main.post {
                                    stopNsd()
                                    if (!closed) {
                                        listener.onCarReachable(
                                            host,
                                            HotspotNetworkHelper.localAddressForHost(host) ?: p2pAddress(),
                                        )
                                    }
                                }
                            }
                        } else {
                            val wifiClientOn = runCatching {
                                context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
                            }.getOrDefault(true)
                            val transport = HotspotNetworkHelper.classifyPeerTransport(
                                host = host,
                                wifiClientEnabled = wifiClientOn,
                            )
                            seenMdns[host] = NearbyDevice(
                                name = label,
                                address = host,
                                isCar = true,
                                viaHotspot = transport == LanOrHotspotTransport.HOTSPOT,
                                viaWifiLan = transport == LanOrHotspotTransport.WIFI_LAN,
                            )
                            main.post { emitCombinedPeers() }
                        }
                    }
                })
            }
        }
        runCatching {
            nsdMgr.discoverServices("_EasyConn._tcp.", NsdManager.PROTOCOL_DNS_SD, l)
            nsdListener = l
        }.onFailure {
            logger.log("mDNS: exception starting discovery: ${it.message}")
        }
    }

    /**
     * Probes traditional Wi-Fi (`wlan*`) gateways/peers AND Hotspot (`ap*`/`swlan*`) clients on TCP [CarHello.PORT]
     * so cars on traditional Wi-Fi or Hotspot appear without requiring mDNS or Wi-Fi Direct.
     */
    private fun probeLanAndHotspotAsync() {
        if (!networkProbeBusy.compareAndSet(false, true)) return
        Thread({
            try {
                val explicitIp = preferredScanIp
                val probe = HotspotNetworkHelper.lanAndHotspotCandidates(
                    context = context,
                    priorityIp = explicitIp,
                )
                if (probe.ips.isEmpty() || closed || !scanning) {
                    val hadAny = seenNetwork.isNotEmpty()
                    seenNetwork.clear()
                    if (hadAny && !closed) main.post { emitCombinedPeers() }
                    return@Thread
                }

                // Fast-path: check an explicit or last-known car IP right away instead of waiting for a /24 sweep.
                if (explicitIp != null && !closed && scanning && isCarHelloListening(explicitIp, probe.endpoints, timeoutMs = 450)) {
                    val dev = buildProbeDevice(explicitIp, probe.endpoints, probe.wifiClientEnabled)
                    seenNetwork[explicitIp] = dev
                    logger.log("Wi-Fi/Hotspot priority probe matched $explicitIp")
                    main.post { emitCombinedPeers() }
                    if (!scanning || closed) return@Thread
                }

                val remaining = if (explicitIp != null) probe.ips.filter { it != explicitIp } else probe.ips
                val pool = Executors.newFixedThreadPool(16)
                val latch = CountDownLatch(remaining.size)
                val foundNow = ConcurrentHashMap<String, NearbyDevice>()
                if (explicitIp != null) {
                    seenNetwork[explicitIp]?.let { foundNow[explicitIp] = it }
                }
                for (ip in remaining) {
                    pool.execute {
                        try {
                            if (!closed && scanning && isCarHelloListening(ip, probe.endpoints)) {
                                foundNow[ip] = buildProbeDevice(ip, probe.endpoints, probe.wifiClientEnabled)
                            }
                        } finally {
                            latch.countDown()
                        }
                    }
                }
                val completedCleanly = latch.await(2_500L, TimeUnit.MILLISECONDS)
                pool.shutdownNow()
                if (!closed) {
                    val removedStale = if (completedCleanly && scanning) {
                        seenNetwork.keys.retainAll(foundNow.keys)
                    } else {
                        false
                    }
                    if (foundNow.isNotEmpty()) {
                        seenNetwork.putAll(foundNow)
                        logger.log("Wi-Fi/Hotspot probe found ${foundNow.keys.joinToString()}")
                    }
                    if (removedStale || foundNow.isNotEmpty()) {
                        main.post { emitCombinedPeers() }
                    }
                }
            } finally {
                networkProbeBusy.set(false)
            }
        }, "lan-hotspot-car-probe").apply {
            isDaemon = true
            start()
        }
    }

    private fun buildProbeDevice(
        ip: String,
        endpoints: List<NetworkEndpoint>,
        wifiClientEnabled: Boolean,
    ): NearbyDevice {
        val transport = HotspotNetworkHelper.classifyPeerTransport(
            host = ip,
            endpoints = endpoints,
            wifiClientEnabled = wifiClientEnabled,
        )
        val isHotspot = transport == LanOrHotspotTransport.HOTSPOT
        val label = if (isHotspot) "Car Hotspot ($ip)" else "Car Wi-Fi ($ip)"
        return NearbyDevice(
            name = label,
            address = ip,
            isCar = true,
            viaHotspot = isHotspot,
            viaWifiLan = !isHotspot,
        )
    }

    private fun isCarHelloListening(
        ip: String,
        endpoints: List<NetworkEndpoint>,
        timeoutMs: Int = 140,
    ): Boolean {
        val socket = Socket()
        return try {
            val local = HotspotNetworkHelper.localAddressForHost(ip, endpoints)
            HotspotNetworkHelper.bindSocketToLocalNetwork(context, socket, local)
            if (local != null) {
                socket.bind(InetSocketAddress(local, 0))
            }
            socket.connect(InetSocketAddress(ip, CarHello.PORT), timeoutMs)
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun stopNsd() {
        val mgr = nsd
        nsdListener?.let { if (mgr != null) runCatching { mgr.stopServiceDiscovery(it) } }
        nsdListener = null
    }

    private fun logged(what: String) = object : WifiP2pManager.ActionListener {
        override fun onSuccess() = logger.log("$what: ok")
        override fun onFailure(reason: Int) = logger.log("$what failed: reason $reason")
    }

    companion object {
        private const val RESCAN_MS = 8_000L

        /** The phone's own address on the Wi-Fi Direct interface, so the hello leaves through it. */
        fun p2pAddress(): Inet4Address? = HotspotNetworkHelper.p2pAddress()
    }
}
