package com.scancade.scanner.desktop.receive

import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface

/** Which addresses to put in the QR code, and which callers count as being on this network. */
object LocalNetwork {

    /** Adapters that belong to virtual machines, VPNs and the like; the phone is rarely behind them. */
    private val virtualHints = listOf(
        "virtual", "vethernet", "vmware", "vbox", "hyper-v", "wsl", "docker", "loopback",
        "bluetooth", "tap-", "tun", "wireguard", "tailscale", "zerotier", "hamachi", "npcap",
    )

    data class Address(val host: String, val adapter: String, val virtual: Boolean)

    /**
     * Every IPv4 address of this computer the phone might reach, the one used for the internet
     * first, virtual adapters last. The phone tries them in order (protocol section 1), and each
     * one that does not answer costs it a few seconds, so at most [limit] are listed.
     */
    fun addresses(limit: Int = 4): List<String> {
        val all = runCatching { candidates() }.getOrDefault(emptyList())
        val primary = runCatching { primaryAddress() }.getOrNull()
        return all
            .sortedWith(compareBy<Address>({ it.virtual }, { it.host != primary }, { !isPrivate(InetAddress.getByName(it.host)) }))
            .map { it.host }
            .distinct()
            .take(limit)
    }

    private fun candidates(): List<Address> {
        val found = mutableListOf<Address>()
        for (nif in NetworkInterface.getNetworkInterfaces()) {
            if (!nif.isUp || nif.isLoopback) continue
            val label = "${nif.name} ${nif.displayName}".lowercase()
            val virtual = nif.isVirtual || virtualHints.any { it in label }
            for (address in nif.inetAddresses) {
                if (address !is Inet4Address || address.isLoopbackAddress || address.isLinkLocalAddress || address.isAnyLocalAddress) continue
                found += Address(address.hostAddress, nif.displayName ?: nif.name, virtual)
            }
        }
        return found
    }

    /**
     * The address Windows would use to reach the internet. Connecting a UDP socket sends nothing;
     * it only asks the system which adapter it would pick. 192.0.2.1 is a documentation address.
     */
    private fun primaryAddress(): String? = DatagramSocket().use { socket ->
        socket.connect(InetSocketAddress(InetAddress.getByName("192.0.2.1"), 9))
        (socket.localAddress as? Inet4Address)?.takeUnless { it.isAnyLocalAddress || it.isLoopbackAddress }?.hostAddress
    }

    /**
     * Only phones on the same network may talk to the receiver (protocol section 4): private,
     * link-local and loopback addresses, or any address inside one of this computer's own subnets.
     */
    fun isLocal(remote: InetAddress): Boolean {
        if (remote.isLoopbackAddress || remote.isLinkLocalAddress || isPrivate(remote)) return true
        return runCatching { sameSubnet(remote) }.getOrDefault(false)
    }

    fun isPrivate(address: InetAddress): Boolean {
        if (address.isSiteLocalAddress) return true // 10/8, 172.16/12, 192.168/16, fec0::/10
        val b = address.address
        return when (address) {
            // 100.64/10: carrier-grade NAT, also used by phone hotspots.
            is Inet4Address -> b[0].toInt() and 0xFF == 100 && b[1].toInt() and 0xC0 == 64
            // fc00::/7: unique local IPv6.
            is Inet6Address -> b[0].toInt() and 0xFE == 0xFC
            else -> false
        }
    }

    private fun sameSubnet(remote: InetAddress): Boolean {
        val target = remote.address
        for (nif in NetworkInterface.getNetworkInterfaces()) {
            if (!nif.isUp) continue
            for (ia in nif.interfaceAddresses) {
                val own = ia.address?.address ?: continue
                if (own.size != target.size) continue
                val bits = ia.networkPrefixLength.toInt()
                if (bits <= 0 || bits > own.size * 8) continue
                if (prefixMatches(own, target, bits)) return true
            }
        }
        return false
    }

    private fun prefixMatches(a: ByteArray, b: ByteArray, bits: Int): Boolean {
        var left = bits
        var i = 0
        while (left > 0) {
            val mask = if (left >= 8) 0xFF else (0xFF shl (8 - left)) and 0xFF
            if ((a[i].toInt() and mask) != (b[i].toInt() and mask)) return false
            left -= 8
            i++
        }
        return true
    }
}
