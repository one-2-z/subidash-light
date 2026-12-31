package com.o2z.subidash.light.service

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.InetSocketAddress

/** Addresses are compared as IPv4 bits, never by DNS or by a fixed three-octet prefix. */
internal object AdapterWifi {
    data class Subnet(val local: String, val prefix: Int)
    data class Route(val network: Network, val host: String) {
        fun endpoint(port: Int) = InetSocketAddress(network.getByName(host), port)
    }

    private fun ipv4(host: String): Int? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        var bits = 0
        for (part in parts) {
            if (part.length !in 1..3 || part.any { it !in '0'..'9' } || part.length > 1 && part[0] == '0') return null
            val n = part.toInt()
            if (n > 255) return null
            bits = (bits shl 8) or n
        }
        return bits
    }

    /** Equal best matches on different networks cannot identify an adapter safely. */
    fun <N : Any> choose(host: String, links: Map<N, List<Subnet>>, manual: Boolean): N? {
        val ip = ipv4(host) ?: return if (manual && host.any { it.isLetter() } &&
            host.all { it.isLetterOrDigit() || it in ".-" }) links.keys.singleOrNull() else null
        if (ip ushr 24 !in 1..223 || ip ushr 24 == 127) return null
        if (links.values.any { list -> list.any { ipv4(it.local) == ip } }) return null
        val scores = links.mapValues { (_, list) ->
            list.maxOfOrNull { subnet ->
                val local = ipv4(subnet.local)
                val prefix = subnet.prefix
                if (local == null || prefix !in 1..31) return@maxOfOrNull 0
                val mask = -1 shl (32 - prefix)
                val suffix = ip and mask.inv()
                if (prefix < 31 && (suffix == 0 || suffix == mask.inv())) return@maxOfOrNull 0
                if ((local and mask) == (ip and mask)) prefix else 0
            } ?: 0
        }
        val best = scores.values.maxOrNull()?.takeIf { it > 0 } ?: return null
        return scores.filterValues { it == best }.keys.singleOrNull()
    }

    @Suppress("DEPRECATION")
    fun find(cm: ConnectivityManager, host: String, manual: Boolean): Route? {
        val links = cm.allNetworks.filter {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }.associateWith { network ->
            cm.getLinkProperties(network)?.linkAddresses.orEmpty().mapNotNull {
                if (it.address is Inet4Address) it.address.hostAddress?.let { ip -> Subnet(ip, it.prefixLength) } else null
            }
        }
        return choose(host, links, manual)?.let { Route(it, host) }
    }
}
