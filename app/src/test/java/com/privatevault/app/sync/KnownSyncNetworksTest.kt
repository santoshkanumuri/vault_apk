package com.privatevault.app.sync

import com.privatevault.app.sync.KnownSyncNetworks.Facts
import com.privatevault.app.sync.KnownSyncNetworks.Kind
import com.privatevault.app.sync.KnownSyncNetworks.LinkAddress
import com.privatevault.app.sync.KnownSyncNetworks.Remembered
import com.privatevault.app.sync.KnownSyncNetworks.WindowRun
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownSyncNetworksTest {
    private val salt = ByteArray(32) { it.toByte() }
    private fun ip(text: String): InetAddress = InetAddress.getByName(text)

    private fun home(phone: String = "192.168.1.23", gateway: String = "192.168.1.1", dns: List<String> = listOf("192.168.1.1"),
        domains: String? = "lan", dhcp: String? = "192.168.1.1", kind: Kind = Kind.WIFI) = Facts(kind,
        listOf(LinkAddress(ip(phone), 24), LinkAddress(ip("fe80::1234"), 64), LinkAddress(ip("2001:db8:1::23"), 64)),
        gateways = listOf(ip(gateway), ip("fe80::1")), dhcpServer = dhcp?.let(::ip), dnsServers = dns.map(::ip), domains = domains)

    private fun hash(facts: Facts) = requireNotNull(KnownSyncNetworks.hashOf(salt, facts))

    @Test fun sameNetworkSameHash() {
        // Another DHCP lease, another IPv6 prefix, DNS and domains in another order: still the same network.
        val again = home(phone = "192.168.1.87", dns = listOf("192.168.1.1")).copy(
            addresses = listOf(LinkAddress(ip("2001:db8:99::5"), 64), LinkAddress(ip("192.168.1.87"), 24)))
        assertEquals(hash(home()), hash(again))
        assertEquals(hash(home(dns = listOf("1.1.1.1", "192.168.1.1"), domains = "lan home.")),
            hash(home(dns = listOf("192.168.1.1", "1.1.1.1"), domains = "HOME lan")))
        assertEquals(KnownSyncNetworks.fingerprint(home()),
            "v1|wifi|net=192.168.1.0/24|gw=192.168.1.1|dhcp=192.168.1.1|dns=192.168.1.1|dom=lan")
    }

    @Test fun anyDifferenceIsAnotherNetwork() {
        val base = hash(home())
        assertNotEquals(base, hash(home(gateway = "192.168.1.254")))
        assertNotEquals(base, hash(home(phone = "192.168.2.23", gateway = "192.168.2.1")))
        assertNotEquals(base, hash(home(dns = listOf("8.8.8.8"))))
        assertNotEquals(base, hash(home(domains = null)))
        assertNotEquals(base, hash(home(dhcp = null)))
        assertNotEquals(base, hash(home(kind = Kind.ETHERNET)))
        assertNotEquals(base, hash(home().copy(addresses = listOf(LinkAddress(ip("192.168.1.23"), 16)))))
        // Another install's salt gives another hash for the same network.
        assertNotEquals(base, KnownSyncNetworks.hashOf(ByteArray(32) { 7 }, home()))
    }

    @Test fun hashHidesTheAddresses() {
        val hash = hash(home())
        assertTrue(Regex("[0-9a-f]{32}").matches(hash))
        assertFalse(hash.contains("192"))
    }

    @Test fun networkWithoutIpv4IsNeverKnown() {
        val ipv6Only = Facts(Kind.WIFI, listOf(LinkAddress(ip("2001:db8::5"), 64)), gateways = listOf(ip("fe80::1")))
        assertNull(KnownSyncNetworks.fingerprint(ipv6Only))
        assertNull(KnownSyncNetworks.hashOf(salt, ipv6Only))
    }

    @Test fun hotspotHasOnlyItsSubnet() {
        val hotspot = Facts(Kind.HOTSPOT, listOf(LinkAddress(ip("192.168.43.1"), 24)))
        assertEquals("v1|hotspot|net=192.168.43.0/24|gw=|dhcp=|dns=|dom=", KnownSyncNetworks.fingerprint(hotspot))
        assertNotEquals(hash(hotspot), hash(Facts(Kind.WIFI, listOf(LinkAddress(ip("192.168.43.7"), 24)))))
        assertTrue(KnownSyncNetworks.isHotspotInterface("swlan0"))
        assertFalse(KnownSyncNetworks.isHotspotInterface("wlan0"))
    }

    @Test fun matchesALocalAddressInEitherForm() {
        val mapped = java.net.Inet6Address.getByAddress(null,
            byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1, -1, -64, -88, 1, 23), null)
        assertTrue(KnownSyncNetworks.sameHost(ip("192.168.1.23"), mapped))
        assertFalse(KnownSyncNetworks.sameHost(ip("192.168.1.24"), mapped))
        assertTrue(KnownSyncNetworks.sameHost(ip("fe80::1234"), ip("fe80::1234%1")))
    }

    @Test fun remembersTheMostRecentFirstAndCaps() {
        var known = emptyList<Remembered>()
        (0 until 20).forEach { known = KnownSyncNetworks.remember(known, "%032x".format(it), 1_000L + it) }
        assertEquals(KnownSyncNetworks.CAP, known.size)
        assertEquals("%032x".format(19), known.first().hash)
        assertFalse(known.any { it.hash == "%032x".format(3) })
        // Using a remembered network again moves it to the front, with its new time, once.
        known = KnownSyncNetworks.remember(known, "%032x".format(10), 500L)
        assertEquals(Remembered("%032x".format(10), 500L), known.first())
        assertEquals(1, known.count { it.hash == "%032x".format(10) })
        assertEquals(KnownSyncNetworks.CAP, known.size)
        // The order is by use, not by the clock, which may have gone back.
        assertEquals("%032x".format(19), known[1].hash)
    }

    @Test fun storedFormReadsBackAndSkipsDamage() {
        val known = listOf(Remembered("a".repeat(32), 5L), Remembered("b".repeat(32), 3L))
        assertEquals(known, KnownSyncNetworks.decode(KnownSyncNetworks.encode(known)))
        assertEquals(emptyList<Remembered>(), KnownSyncNetworks.decode(null))
        assertEquals(emptyList<Remembered>(), KnownSyncNetworks.decode(""))
        assertEquals(known, KnownSyncNetworks.decode(
            "x@1;${"a".repeat(32)}@5;${"A".repeat(32)}@2;${"b".repeat(32)}@3;${"a".repeat(32)}@9;${"c".repeat(32)}@z"))
        val many = (0 until 40).joinToString(";") { "%032x".format(it) + "@" + it }
        assertEquals(KnownSyncNetworks.CAP, KnownSyncNetworks.decode(many).size)
    }

    @Test fun windowRunsOnlyOnARememberedNetwork() {
        val known = KnownSyncNetworks.remember(emptyList(), hash(home()), 1L)
        assertEquals(WindowRun.RUN, KnownSyncNetworks.windowRun(true, listOf(hash(home(phone = "192.168.1.99"))), known))
        // A cafe on other addresses, or on home's subnet behind another gateway.
        assertEquals(WindowRun.UNKNOWN_NETWORK,
            KnownSyncNetworks.windowRun(true, listOf(hash(home(phone = "10.0.0.5", gateway = "10.0.0.1"))), known))
        assertEquals(WindowRun.UNKNOWN_NETWORK, KnownSyncNetworks.windowRun(true, listOf(hash(home(gateway = "192.168.1.2"))), known))
        assertEquals(WindowRun.UNKNOWN_NETWORK, KnownSyncNetworks.windowRun(true, emptyList(), known))
        assertEquals(WindowRun.UNKNOWN_NETWORK, KnownSyncNetworks.windowRun(true, listOf(hash(home())), emptyList()))
        // Home Wi-Fi plus an unknown hotspot: home is enough.
        assertEquals(WindowRun.RUN, KnownSyncNetworks.windowRun(true,
            listOf(hash(Facts(Kind.HOTSPOT, listOf(LinkAddress(ip("192.168.43.1"), 24)))), hash(home())), known))
        assertEquals(WindowRun.NO_LOCAL_NETWORK, KnownSyncNetworks.windowRun(false, listOf(hash(home())), known))
    }

    @Test fun skippedWindowIsNoMiss() {
        assertTrue(KnownSyncNetworks.countsMiss(WindowRun.RUN, onTime = true))
        assertFalse(KnownSyncNetworks.countsMiss(WindowRun.RUN, onTime = false))
        WindowRun.entries.filter { it != WindowRun.RUN }.forEach { run ->
            assertFalse(run.name, KnownSyncNetworks.countsMiss(run, onTime = true))
            assertFalse(run.name, KnownSyncNetworks.countsMiss(run, onTime = false))
        }
        // Skipped windows leave the back-off where it was: a phone away from home keeps joining every window.
        var missed = 0
        (0L until 12L).forEach { index ->
            assertTrue(SyncWindows.shouldJoin(index, missed))
            if (KnownSyncNetworks.countsMiss(WindowRun.UNKNOWN_NETWORK, onTime = true)) missed++
        }
        assertEquals(0, missed)
    }
}
