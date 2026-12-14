package dev.caraalink.link

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SocketTransportTest {
    @Test
    fun acceptsWifiDirectHotspotAndWlanInterfacesOnly() {
        assertTrue(SocketTransport.acceptsInterface("p2p-wlan0-0"))
        assertTrue(SocketTransport.acceptsInterface("ap0"))
        assertTrue(SocketTransport.acceptsInterface("swlan0"))
        assertTrue(SocketTransport.acceptsInterface("wlan0"))
        assertFalse(SocketTransport.acceptsInterface("rmnet_data0"))
        assertFalse(SocketTransport.acceptsInterface("tun0"))
        assertFalse(SocketTransport.acceptsInterface("lo"))
        assertFalse(SocketTransport.acceptsInterface(null))
    }
}
