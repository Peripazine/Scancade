package com.scancade.scanner.desktop.receive

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class LocalNetworkTest {

    private fun local(address: String) = LocalNetwork.isLocal(InetAddress.getByName(address))

    @Test
    fun acceptsPhonesOnTheHomeNetwork() {
        assertTrue(local("192.168.1.23"))
        assertTrue(local("10.0.0.7"))
        assertTrue(local("172.20.10.2")) // iPhone-style hotspot range
        assertTrue(local("100.64.3.9")) // carrier-grade NAT, used by some hotspots
        assertTrue(local("169.254.10.10"))
        assertTrue(local("127.0.0.1"))
        assertTrue(local("::1"))
        assertTrue(local("fd12:3456::1"))
        assertTrue(local("fe80::1"))
    }

    @Test
    fun refusesTheInternet() {
        assertFalse(local("8.8.8.8"))
        assertFalse(local("1.1.1.1"))
        assertFalse(local("2001:4860:4860::8888"))
    }

    @Test
    fun listsOnlyUsableAddresses() {
        // Whatever this computer has: never loopback or link-local, and no more than asked for.
        val hosts = LocalNetwork.addresses(limit = 3)
        assertTrue(hosts.size <= 3)
        hosts.forEach { host ->
            val address = InetAddress.getByName(host)
            assertFalse(host, address.isLoopbackAddress || address.isLinkLocalAddress)
        }
    }
}
