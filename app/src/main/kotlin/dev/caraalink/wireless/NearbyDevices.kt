package dev.caraalink.wireless

data class NearbyDevice(
    val name: String,
    val address: String,
    val isCar: Boolean,
    val viaHotspot: Boolean = false,
    val viaWifiLan: Boolean = false,
)

data class RememberedCar(val name: String, val address: String)

sealed interface CarMatch {
    data class Found(val device: NearbyDevice) : CarMatch
    data class SameName(val device: NearbyDevice) : CarMatch
    object None : CarMatch
}

/** By address only; a same-name device is just a suggestion, since every Emgrand reports the same model name. */
fun findCar(peers: List<NearbyDevice>, car: RememberedCar): CarMatch {
    peers.firstOrNull { it.address.equals(car.address, ignoreCase = true) }?.let { return CarMatch.Found(it) }
    peers.firstOrNull { it.name == car.name }?.let { return CarMatch.SameName(it) }
    return CarMatch.None
}

/**
 * On the user's private Hotspot or traditional Wi-Fi LAN, a car that previously paired over Wi-Fi Direct
 * may appear with its local IP instead of its P2P MAC. Match exact IP, last IP, or unique same-name peer.
 */
fun findHotspotCar(
    peers: List<NearbyDevice>,
    car: RememberedCar,
    lastHotspotIp: String?,
): NearbyDevice? {
    val networkPeers = peers.filter { it.viaHotspot || it.viaWifiLan }
    if (networkPeers.isEmpty()) return null
    networkPeers.firstOrNull { it.address.equals(car.address, ignoreCase = true) }?.let { return it }
    if (!lastHotspotIp.isNullOrBlank()) {
        networkPeers.firstOrNull { it.address == lastHotspotIp }?.let { return it }
    }
    val sameName = networkPeers.filter { it.name.equals(car.name, ignoreCase = true) }
    if (sameName.size == 1) return sameName.first()
    if (networkPeers.size == 1 && networkPeers.first().isCar) return networkPeers.first()
    return null
}

/** WPS primary device type "category-OUI-sub": 7 is displays, 8 is multimedia devices. */
fun isCarType(primaryDeviceType: String?): Boolean =
    primaryDeviceType?.substringBefore('-') in setOf("7", "8")

/** Remembered car first, then cars, then everything else, each by name. */
fun listOrder(peers: List<NearbyDevice>, remembered: RememberedCar?): List<NearbyDevice> =
    peers.sortedWith(
        compareByDescending<NearbyDevice> { remembered != null && it.address.equals(remembered.address, ignoreCase = true) }
            .thenByDescending { it.isCar }
            .thenBy { it.name.lowercase() },
    )

internal fun isGenericWirelessLabel(name: String, address: String? = null): Boolean {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return true
    if (!address.isNullOrBlank() && trimmed.equals(address.trim(), ignoreCase = true)) return true
    return trimmed.startsWith("Wi-Fi (", ignoreCase = true) ||
        trimmed.startsWith("Car Wi-Fi (", ignoreCase = true) ||
        trimmed.startsWith("Car Hotspot (", ignoreCase = true) ||
        HotspotNetworkHelper.isIpAddress(trimmed)
}

/**
 * Merges a newly connected car target with any previously saved car so connecting over a transient
 * Hotspot or traditional Wi-Fi IP never erases the saved Wi-Fi Direct MAC or head unit name.
 */
fun mergeRememberedCar(
    previous: RememberedCar?,
    connected: RememberedCar,
    isDirectIp: Boolean,
    resolvedCarName: String? = null,
): RememberedCar {
    val preferredAddress = if (isDirectIp && previous != null && !HotspotNetworkHelper.isIpAddress(previous.address)) {
        previous.address
    } else {
        connected.address
    }
    val preferredName = listOfNotNull(
        resolvedCarName?.trim()?.takeIf { !isGenericWirelessLabel(it, connected.address) },
        connected.name.trim().takeIf { !isGenericWirelessLabel(it, connected.address) },
        previous?.name?.trim()?.takeIf { !isGenericWirelessLabel(it, previous.address) },
    ).firstOrNull()
        ?: connected.name.trim().ifBlank { previous?.name ?: preferredAddress }

    return RememberedCar(name = preferredName, address = preferredAddress)
}
