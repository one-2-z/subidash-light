package com.o2z.subidash.light

import com.o2z.subidash.light.service.AdapterWifi
import com.o2z.subidash.light.service.AdapterWifi.Subnet
import org.junit.Assert.*
import org.junit.Test

class AdapterWifiTest {
    private val router = "router" to listOf(Subnet("192.168.1.70", 24))
    private val adapter = "elm" to listOf(Subnet("192.168.0.21", 25), Subnet("10.0.0.2", 16))

    @Test fun independentOfOrderUsingAllAddressesAndActualMasks() {
        for (links in listOf(mapOf(router, adapter), mapOf(adapter, router))) {
            assertEquals("elm", AdapterWifi.choose("192.168.0.10", links, false))
            assertEquals("elm", AdapterWifi.choose("10.0.4.1", links, false))
            assertNull(AdapterWifi.choose("192.168.0.129", links, true))
        }
    }

    @Test fun uniqueLongestPrefixOnly() {
        val links = mapOf(adapter, "other" to listOf(Subnet("192.168.0.4", 24)))
        assertEquals("elm", AdapterWifi.choose("192.168.0.10", links, false))
        val tied = links + ("duplicate" to listOf(Subnet("192.168.0.5", 25)))
        assertNull(AdapterWifi.choose("192.168.0.10", tied, true))
        assertNull(AdapterWifi.choose("192.168.0.10", tied, false))
    }

    @Test fun noGuessForUnroutableLocalOrAmbiguousHosts() {
        val links = mapOf(adapter)
        for (bad in listOf("", "192.168.0.21", "192.168.0.127", "192.168.0.0", "192.168.0.256",
            "192.168.0.01", "192.168.1", "127.0.0.1", "172.16.0.1")) {
            assertNull(bad, AdapterWifi.choose(bad, links, true))
        }
        assertNull(AdapterWifi.choose("adapter.local", links, false))
        assertNull(AdapterWifi.choose("adapter.local", links + router, true))
        assertEquals("elm", AdapterWifi.choose("adapter.local", links, true))
        assertNull(AdapterWifi.choose("10.0.0.1", emptyMap<String, List<Subnet>>(), true))
    }
}
