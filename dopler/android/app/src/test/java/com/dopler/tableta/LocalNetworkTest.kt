package com.dopler.tableta

import com.dopler.tableta.net.LocalAddress
import com.dopler.tableta.net.LocalNetwork
import com.dopler.tableta.net.sameSubnet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

class LocalNetworkTest {
    private fun ip(s: String) = InetAddress.getByName(s) as Inet4Address
    private val wifi = LocalAddress("wlan0", ip("192.168.1.34"), 24)
    private val mobile = LocalAddress("rmnet_data0", ip("10.20.30.40"), 30)

    @Test
    fun interfaceKinds() {
        assertEquals("Wi-Fi", LocalAddress.kindOf("wlan0"))
        assertEquals("zona Wi-Fi", LocalAddress.kindOf("swlan0"))
        assertEquals("Ethernet", LocalAddress.kindOf("eth0"))
        assertEquals("USB", LocalAddress.kindOf("rndis0"))
        assertEquals(LocalAddress.MOBILE, LocalAddress.kindOf("rmnet_data1"))
        assertEquals(LocalAddress.VPN, LocalAddress.kindOf("tun0"))
        assertEquals("p2p-wlan0-0", LocalAddress.kindOf("p2p-wlan0-0"))
        assertTrue(wifi.isLan)
        assertFalse(mobile.isLan)
        assertEquals("192.168.1.34 (Wi-Fi)", wifi.toString())
        assertEquals("192.168.1.x", wifi.networkText())
        assertEquals("10.0.5.7/16", LocalAddress("eth0", ip("10.0.5.7"), 16).networkText())
    }

    @Test
    fun subnets() {
        assertTrue(sameSubnet(ip("192.168.1.34"), ip("192.168.1.200"), 24))
        assertFalse(sameSubnet(ip("192.168.1.34"), ip("192.168.0.5"), 24))
        assertTrue(sameSubnet(ip("10.0.0.1"), ip("10.0.200.1"), 16))
        assertFalse(sameSubnet(ip("172.16.15.1"), ip("172.16.16.1"), 20))
        assertTrue(sameSubnet(ip("172.16.15.1"), ip("172.16.0.9"), 20))
    }

    @Test
    fun parsesOnlyIpv4Literals() {
        assertEquals(ip("192.168.1.20"), LocalNetwork.parseIpv4(" 192.168.1.20 "))
        assertNull(LocalNetwork.parseIpv4("192.168.1.256"))
        assertNull(LocalNetwork.parseIpv4("1.2.3"))
        assertNull(LocalNetwork.parseIpv4("mi-pc.local")) // sin buscar en DNS
        assertNull(LocalNetwork.parseIpv4("1.2.3.4.5"))
        assertNull(LocalNetwork.parseIpv4("1.2..4"))
    }

    @Test
    fun warnsWhenTheIpIsOnAnotherNetwork() {
        assertNull(LocalNetwork.otherNetworkHint("192.168.1.20", listOf(wifi, mobile)))
        val other = LocalNetwork.otherNetworkHint("192.168.0.10", listOf(wifi, mobile))
        assertNotNull(other)
        assertTrue(other!!, other.contains("192.168.1.x"))
        assertNull(LocalNetwork.otherNetworkHint("127.0.0.1", listOf(wifi)))
        assertNull(LocalNetwork.otherNetworkHint("mi-pc", listOf(wifi)))
        assertNull(LocalNetwork.otherNetworkHint("", listOf(wifi)))
        // Solo datos móviles: la PC no puede estar ahí.
        val noWifi = LocalNetwork.otherNetworkHint("192.168.1.20", listOf(mobile))
        assertTrue(noWifi!!, noWifi.contains("no está conectada"))
    }

    @Test
    fun listsThisMachinesAddresses() {
        // En la máquina de pruebas no se sabe cuáles hay, pero nunca la local ni 169.254.
        for (a in LocalNetwork.addresses()) {
            assertFalse(a.toString(), a.address.isLoopbackAddress || a.address.isLinkLocalAddress)
        }
    }
}
