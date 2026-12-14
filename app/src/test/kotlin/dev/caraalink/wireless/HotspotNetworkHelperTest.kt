package dev.caraalink.wireless

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address

class HotspotNetworkHelperTest {

    private fun ipv4(value: String): Inet4Address =
        Inet4Address.getByName(value) as Inet4Address

    @Test
    fun wirelessCarInterfaceFilterAcceptsP2pWlanAndHotspotInterfacesOnly() {
        assertTrue(HotspotNetworkHelper.isWirelessCarInterface("p2p-wlan0-0"))
        assertTrue(HotspotNetworkHelper.isWirelessCarInterface("ap0"))
        assertTrue(HotspotNetworkHelper.isWirelessCarInterface("ap_br0"))
        assertTrue(HotspotNetworkHelper.isWirelessCarInterface("swlan0"))
        assertTrue(HotspotNetworkHelper.isWirelessCarInterface("softap0"))
        assertTrue(HotspotNetworkHelper.isWirelessCarInterface("tether0"))
        assertTrue(HotspotNetworkHelper.isWirelessCarInterface("wlan0"))
        assertTrue(HotspotNetworkHelper.isWirelessCarInterface("wlan1"))

        assertFalse(HotspotNetworkHelper.isWirelessCarInterface("lo"))
        assertFalse(HotspotNetworkHelper.isWirelessCarInterface("rmnet_data0"))
        assertFalse(HotspotNetworkHelper.isWirelessCarInterface("tun0"))
        assertFalse(HotspotNetworkHelper.isWirelessCarInterface("ccmni1"))
        assertFalse(HotspotNetworkHelper.isWirelessCarInterface("app0"))
        assertFalse(HotspotNetworkHelper.isWirelessCarInterface(null))
        assertFalse(HotspotNetworkHelper.isWirelessCarInterface(""))
    }

    @Test
    fun localAddressMatchesExactHotspotSubnetOverP2p() {
        val endpoints = listOf(
            NetworkEndpoint("p2p-wlan0-0", ipv4("192.168.49.1"), 24),
            NetworkEndpoint("ap0", ipv4("192.168.43.1"), 24),
            NetworkEndpoint("rmnet_data0", ipv4("10.12.44.5"), 32),
        )
        assertEquals("192.168.43.1", HotspotNetworkHelper.localAddressForHost("192.168.43.128", endpoints)?.hostAddress)
        assertEquals("192.168.49.1", HotspotNetworkHelper.localAddressForHost("192.168.49.24", endpoints)?.hostAddress)
    }

    @Test
    fun parsesArpTableAndFiltersIncompleteOrCellularEntries() {
        val arp = """
            IP address       HW type     Flags       HW address            Mask     Device
            192.168.43.112   0x1         0x2         02:08:22:db:98:fb     *        ap0
            192.168.43.200   0x1         0x0         00:00:00:00:00:00     *        ap0
            10.0.0.2         0x1         0x2         aa:bb:cc:dd:ee:ff     *        rmnet0
            192.168.188.45   0x1         0x2         12:34:56:78:9a:bc     *        swlan0
        """.trimIndent()

        val clients = HotspotNetworkHelper.parseArpClients(arp, setOf("ap0", "swlan0"))
        assertEquals(listOf("192.168.43.112", "192.168.188.45"), clients)
    }

    @Test
    fun hotspotSubnetHostsExcludesOwnAndBroadcastAddresses() {
        val hosts = HotspotNetworkHelper.hotspotSubnetHosts(
            listOf(NetworkEndpoint("ap0", ipv4("192.168.43.1"), 24)),
        )
        assertEquals(253, hosts.size)
        assertFalse(hosts.contains("192.168.43.0"))
        assertFalse(hosts.contains("192.168.43.1"))
        assertFalse(hosts.contains("192.168.43.255"))
        assertTrue(hosts.contains("192.168.43.2"))
        assertTrue(hosts.contains("192.168.43.254"))
    }

    @Test
    fun findHotspotCarMatchesByLastIpOrUniqueName() {
        val remembered = RememberedCar("EC-KY-4350", "02:08:22:db:98:fb")
        val peers = listOf(
            NearbyDevice("Other Phone", "192.168.43.55", isCar = false, viaHotspot = true),
            NearbyDevice("EC-KY-4350", "192.168.43.112", isCar = true, viaHotspot = true),
        )
        assertEquals("192.168.43.112", findHotspotCar(peers, remembered, null)?.address)
        assertEquals("192.168.43.55", findHotspotCar(peers, remembered, "192.168.43.55")?.address)
    }

    @Test
    fun detectsHotspotEndpointOnClassicApIpOrSoftApInterface() {
        assertTrue(
            HotspotNetworkHelper.hasActiveHotspotInterface(
                listOf(NetworkEndpoint("swlan0", ipv4("192.168.188.1"), 24)),
                wifiClientEnabled = true,
            ),
        )
        assertTrue(
            HotspotNetworkHelper.hasActiveHotspotInterface(
                listOf(NetworkEndpoint("wlan0", ipv4("192.168.43.1"), 24)),
                wifiClientEnabled = false,
            ),
        )
        assertFalse(
            HotspotNetworkHelper.hasActiveHotspotInterface(
                listOf(NetworkEndpoint("wlan0", ipv4("192.168.1.50"), 24)),
                wifiClientEnabled = true,
            ),
        )
    }

    @Test
    fun lanOrHotspotEndpointIncludesTraditionalWifiClientInterfaces() {
        assertTrue(HotspotNetworkHelper.isLanOrHotspotCandidateEndpoint(NetworkEndpoint("wlan0", ipv4("192.168.1.50"), 24)))
        assertTrue(HotspotNetworkHelper.isLanOrHotspotCandidateEndpoint(NetworkEndpoint("wlan1", ipv4("10.0.0.15"), 24)))
        assertTrue(HotspotNetworkHelper.isLanOrHotspotCandidateEndpoint(NetworkEndpoint("ap0", ipv4("192.168.43.1"), 24)))
        assertFalse(HotspotNetworkHelper.isLanOrHotspotCandidateEndpoint(NetworkEndpoint("p2p-wlan0-0", ipv4("192.168.49.1"), 24)))
        assertFalse(HotspotNetworkHelper.isLanOrHotspotCandidateEndpoint(NetworkEndpoint("rmnet_data0", ipv4("10.12.44.5"), 32)))
    }

    @Test
    fun classifiesWifiLanVsHotspotEvenWhenBothAreActive() {
        val endpoints = listOf(
            NetworkEndpoint("wlan0", ipv4("192.168.10.22"), 24),
            NetworkEndpoint("ap0", ipv4("192.168.43.1"), 24),
        )
        assertEquals(
            LanOrHotspotTransport.WIFI_LAN,
            HotspotNetworkHelper.classifyPeerTransport("192.168.10.1", endpoints, wifiClientEnabled = true),
        )
        assertEquals(
            LanOrHotspotTransport.HOTSPOT,
            HotspotNetworkHelper.classifyPeerTransport("192.168.43.112", endpoints, wifiClientEnabled = true),
        )
    }

    @Test
    fun hotspotSubnetHostsPlacesGatewayFirstForTraditionalWifi() {
        val hosts = HotspotNetworkHelper.hotspotSubnetHosts(
            listOf(NetworkEndpoint("wlan0", ipv4("192.168.1.45"), 24)),
        )
        assertEquals("192.168.1.1", hosts.first())
        assertEquals(253, hosts.size)
        assertFalse(hosts.contains("192.168.1.45"))
    }

    @Test
    fun findHotspotCarMatchesTraditionalWifiLanPeersToo() {
        val remembered = RememberedCar("EC-KY-4350", "02:08:22:db:98:fb")
        val peers = listOf(
            NearbyDevice("EC-KY-4350", "192.168.1.1", isCar = true, viaWifiLan = true),
        )
        assertEquals("192.168.1.1", findHotspotCar(peers, remembered, null)?.address)
    }
}
