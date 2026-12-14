package dev.caraalink.wireless

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.provider.Settings
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket

/** Local IPv4 interface + subnet mask prefix used to match hotspot / Wi-Fi Direct / traditional Wi-Fi traffic. */
data class NetworkEndpoint(
    val interfaceName: String,
    val address: Inet4Address,
    val prefixLength: Int,
)

enum class LanOrHotspotTransport { HOTSPOT, WIFI_LAN }

data class NetworkProbeCandidates(
    val ips: List<String>,
    val wifiClientEnabled: Boolean,
    val endpoints: List<NetworkEndpoint>,
)

/**
 * Resolves Wi-Fi Direct, Hotspot (SoftAP), and traditional Wi-Fi (`wlan*`) interfaces cleanly so:
 * - Phones with Hotspot + Wi-Fi enabled simultaneously discover cars on traditional Wi-Fi AND Hotspot.
 * - Sockets bind directly to the matching Android [android.net.Network] so mobile data / Hotspot
 *   never hijacks traffic away from a car Wi-Fi network without internet.
 */
object HotspotNetworkHelper {

    const val WIFI_AP_STATE_CHANGED_ACTION = "android.net.wifi.WIFI_AP_STATE_CHANGED"
    const val EXTRA_WIFI_AP_STATE = "wifi_state"
    private const val WIFI_AP_STATE_ENABLING = 12
    private const val WIFI_AP_STATE_ENABLED = 13

    /**
     * Interfaces allowed for wireless CarbitLink TCP & hello traffic:
     * Wi-Fi Direct (`p2p*`), Mobile Hotspot SoftAP (`ap0`, `ap_br*`, `swlan*`, `softap*`, `tether*`),
     * and standard local Wi-Fi (`wlan*`). Cellular (`rmnet*`, `ccmni*`), VPN (`tun*`), and `lo` stay blocked.
     */
    fun isWirelessCarInterface(name: String?): Boolean {
        val lower = name?.trim()?.lowercase().orEmpty()
        if (lower.isEmpty()) return false
        return lower.startsWith("p2p") ||
            lower.startsWith("wlan") ||
            isSoftApInterfaceName(lower)
    }

    fun isSoftApInterfaceName(name: String?): Boolean {
        val lower = name?.trim()?.lowercase().orEmpty()
        if (lower.isEmpty()) return false
        return lower.startsWith("swlan") ||
            lower.startsWith("softap") ||
            lower.startsWith("tether") ||
            lower.startsWith("ap_") ||
            (lower.startsWith("ap") && lower.length >= 3 && lower[2].isDigit())
    }

    fun isP2pInterfaceName(name: String?): Boolean =
        name?.trim()?.lowercase()?.startsWith("p2p") == true

    fun isWlanInterfaceName(name: String?): Boolean =
        name?.trim()?.lowercase()?.startsWith("wlan") == true

    fun isIpAddress(address: String?): Boolean {
        val parts = address?.trim()?.split('.') ?: return false
        if (parts.size != 4) return false
        return parts.all { segment ->
            segment.isNotEmpty() &&
                segment.length <= 3 &&
                segment.all { it.isDigit() } &&
                (segment.toIntOrNull() in 0..255)
        }
    }

    fun isHotspotActive(context: Context): Boolean {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        if (wifi != null) {
            val apFlag = runCatching {
                val method = wifi.javaClass.getDeclaredMethod("isWifiApEnabled")
                method.isAccessible = true
                method.invoke(wifi) as? Boolean
            }.getOrNull()
            if (apFlag == true) return true

            val apState = runCatching {
                val method = wifi.javaClass.getDeclaredMethod("getWifiApState")
                method.isAccessible = true
                method.invoke(wifi) as? Int
            }.getOrNull()
            if (apState == WIFI_AP_STATE_ENABLED || apState == WIFI_AP_STATE_ENABLING) return true
        }

        val wifiClientEnabled = wifi?.isWifiEnabled == true
        return hasActiveHotspotInterface(activeEndpoints(), wifiClientEnabled)
    }

    internal fun hasActiveHotspotInterface(
        endpoints: List<NetworkEndpoint>,
        wifiClientEnabled: Boolean,
    ): Boolean = endpoints.any { ep ->
        isHotspotCandidateEndpoint(ep, wifiClientEnabled)
    }

    internal fun isHotspotCandidateEndpoint(
        ep: NetworkEndpoint,
        wifiClientEnabled: Boolean,
    ): Boolean {
        if (isSoftApInterfaceName(ep.interfaceName)) return true
        if (isWlanInterfaceName(ep.interfaceName)) {
            val ip = ep.address.hostAddress.orEmpty()
            // When Wi-Fi STA is off or Android uses classic 192.168.43.1 AP IP on wlan0/wlan1, treat as Hotspot.
            if (!wifiClientEnabled || ip == "192.168.43.1" || ip == "192.168.137.1") return true
        }
        return false
    }

    internal fun isLanOrHotspotCandidateEndpoint(ep: NetworkEndpoint): Boolean =
        isSoftApInterfaceName(ep.interfaceName) || isWlanInterfaceName(ep.interfaceName)

    fun classifyPeerTransport(
        host: String,
        endpoints: List<NetworkEndpoint> = activeEndpoints(),
        wifiClientEnabled: Boolean = true,
    ): LanOrHotspotTransport {
        val targetIp = runCatching {
            if (isIpAddress(host)) ipv4ToInt(InetAddress.getByName(host) as? Inet4Address) else null
        }.getOrNull()
        val matched = if (targetIp != null) {
            endpoints.firstOrNull { isWirelessCarInterface(it.interfaceName) && sameSubnet(it, targetIp) }
        } else {
            null
        }
        return if (matched != null && isHotspotCandidateEndpoint(matched, wifiClientEnabled)) {
            LanOrHotspotTransport.HOTSPOT
        } else if (matched == null && !wifiClientEnabled) {
            LanOrHotspotTransport.HOTSPOT
        } else {
            LanOrHotspotTransport.WIFI_LAN
        }
    }

    fun activeEndpoints(): List<NetworkEndpoint> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { iface ->
                val name = iface.name ?: return@flatMap emptyList()
                iface.interfaceAddresses.orEmpty().mapNotNull { ia ->
                    val ipv4 = ia.address as? Inet4Address ?: return@mapNotNull null
                    if (ipv4.isLoopbackAddress) return@mapNotNull null
                    NetworkEndpoint(
                        interfaceName = name,
                        address = ipv4,
                        prefixLength = ia.networkPrefixLength.toInt().coerceIn(0, 32),
                    )
                }
            }
    }.getOrDefault(emptyList())

    fun p2pAddress(): Inet4Address? =
        activeEndpoints().firstOrNull { isP2pInterfaceName(it.interfaceName) }?.address

    fun localAddressForHost(
        host: String?,
        endpoints: List<NetworkEndpoint> = activeEndpoints(),
    ): Inet4Address? {
        val trimmedHost = host?.trim().orEmpty()
        if (isIpAddress(trimmedHost)) {
            val targetIp = ipv4ToInt(InetAddress.getByName(trimmedHost) as? Inet4Address)
            if (targetIp != null) {
                endpoints
                    .filter { isWirelessCarInterface(it.interfaceName) }
                    .firstOrNull { ep -> sameSubnet(ep, targetIp) }
                    ?.let { return it.address }
            }
        }
        return endpoints.firstOrNull { isP2pInterfaceName(it.interfaceName) }?.address
            ?: endpoints.firstOrNull { isSoftApInterfaceName(it.interfaceName) }?.address
            ?: endpoints.firstOrNull { isWirelessCarInterface(it.interfaceName) }?.address
    }

    /**
     * Explicitly binds [socket] to the Android [android.net.Network] owning [localAddress], preventing
     * mobile data or dual-Wi-Fi policy routing from diverting packets destined for a car Wi-Fi network.
     */
    fun bindSocketToLocalNetwork(context: Context, socket: Socket, localAddress: InetAddress?) {
        if (localAddress == null) return
        runCatching {
            val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java) ?: return
            @Suppress("DEPRECATION")
            val networks = cm.allNetworks
            for (net in networks) {
                val props = cm.getLinkProperties(net) ?: continue
                val matches = props.linkAddresses.any { it.address == localAddress }
                if (matches) {
                    net.bindSocket(socket)
                    return
                }
            }
        }
    }

    /** Returns the active Wi-Fi default IPv4 gateway (e.g. `192.168.43.1` or `192.168.1.1`) if present. */
    fun currentWifiGatewayIp(context: Context): String? = runCatching {
        val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
        if (cm != null) {
            @Suppress("DEPRECATION")
            for (net in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(net) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
                val props = cm.getLinkProperties(net) ?: continue
                val gw = props.routes
                    .firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
                    ?.gateway
                    ?.hostAddress
                if (isIpAddress(gw)) return gw
            }
        }
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java) ?: return@runCatching null
        @Suppress("DEPRECATION")
        val raw = wifi.dhcpInfo?.gateway ?: 0
        if (raw == 0) return@runCatching null
        val ip = "${raw and 0xFF}.${(raw ushr 8) and 0xFF}.${(raw ushr 16) and 0xFF}.${(raw ushr 24) and 0xFF}"
        ip.takeIf { isIpAddress(it) && it != "0.0.0.0" }
    }.getOrNull()

    internal fun sameSubnet(endpoint: NetworkEndpoint, targetIpInt: Int): Boolean {
        val localInt = ipv4ToInt(endpoint.address) ?: return false
        val prefix = endpoint.prefixLength
        if (prefix <= 0 || prefix > 32) return false
        val mask = if (prefix == 32) -1 else (-1 shl (32 - prefix))
        return (localInt and mask) == (targetIpInt and mask)
    }

    private fun ipv4ToInt(addr: Inet4Address?): Int? {
        val bytes = addr?.address ?: return null
        if (bytes.size != 4) return null
        return ((bytes[0].toInt() and 0xFF) shl 24) or
            ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or
            (bytes[3].toInt() and 0xFF)
    }

    fun lanAndHotspotCandidates(
        context: Context,
        arpTextOverride: String? = null,
        priorityIp: String? = null,
    ): NetworkProbeCandidates {
        val wifiClientEnabled = runCatching {
            context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
        }.getOrDefault(false)
        val endpoints = activeEndpoints().filter { isLanOrHotspotCandidateEndpoint(it) }
        if (endpoints.isEmpty() && !isIpAddress(priorityIp)) {
            return NetworkProbeCandidates(emptyList(), wifiClientEnabled, emptyList())
        }

        val ifaceSet = endpoints.map { it.interfaceName.lowercase() }.toSet()
        val arpText = arpTextOverride ?: runCatching { File("/proc/net/arp").readText() }.getOrDefault("")
        val gateway = currentWifiGatewayIp(context)
        val fromArp = parseArpClients(arpText, ifaceSet)
        val fromSubnet = hotspotSubnetHosts(endpoints)
        val ordered = buildList {
            if (isIpAddress(priorityIp)) add(priorityIp!!.trim())
            if (!gateway.isNullOrBlank()) add(gateway)
            addAll(fromArp)
            addAll(fromSubnet)
        }.distinct()
        return NetworkProbeCandidates(ordered, wifiClientEnabled, endpoints)
    }

    internal fun parseArpClients(
        arpTableText: String,
        allowedInterfaces: Set<String>,
    ): List<String> {
        if (arpTableText.isBlank()) return emptyList()
        val normalized = allowedInterfaces.map { it.lowercase() }.toSet()
        return arpTableText.lineSequence()
            .drop(1)
            .mapNotNull { line ->
                val cols = line.trim().split(Regex("\\s+"))
                if (cols.size < 6) return@mapNotNull null
                val ip = cols[0]
                val flags = cols[2]
                val mac = cols[3]
                val dev = cols[5].lowercase()
                if (!isIpAddress(ip)) return@mapNotNull null
                if (flags == "0x0" || mac == "00:00:00:00:00:00") return@mapNotNull null
                if (normalized.isNotEmpty() && dev !in normalized && !isWirelessCarInterface(dev)) {
                    return@mapNotNull null
                }
                ip
            }
            .distinct()
            .toList()
    }

    internal fun hotspotSubnetHosts(endpoints: List<NetworkEndpoint>): List<String> {
        val out = LinkedHashSet<String>()
        for (ep in endpoints) {
            val localInt = ipv4ToInt(ep.address) ?: continue
            // Only sweep practical /24 subnets to keep discovery fast and low-overhead.
            val effectivePrefix = maxOf(ep.prefixLength, 24)
            val hostBits = 32 - effectivePrefix
            if (hostBits !in 1..8) continue
            val network = localInt and (-1 shl hostBits)
            val count = 1 shl hostBits
            // Try .1 first (traditional router / car AP gateway), then rest of /24.
            val gw = network or 1
            if (gw != localInt) {
                out += "${(gw ushr 24) and 0xFF}.${(gw ushr 16) and 0xFF}.${(gw ushr 8) and 0xFF}.${gw and 0xFF}"
            }
            for (host in 2 until (count - 1)) {
                val candidate = network or host
                if (candidate == localInt) continue
                val ip = "${(candidate ushr 24) and 0xFF}.${(candidate ushr 16) and 0xFF}.${(candidate ushr 8) and 0xFF}.${candidate and 0xFF}"
                out += ip
            }
        }
        return out.toList()
    }

    fun openHotspotSettings(context: Context) {
        val intents = listOf(
            Intent().apply {
                setClassName("com.android.settings", "com.android.settings.TetherSettings")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent("android.settings.TETHER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        for (intent in intents) {
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
    }
}
