package com.privatevault.app.sync

import java.net.Inet4Address
import java.net.InetAddress
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Which local networks a background sync window ([SyncWindowScheduler]) may run on: only those where a paired device
 * proved its membership before. A window's pass sends this phone's sync hello (vault id, device id, public key,
 * features) before the other side proves anything, and on a cafe or hotel Wi-Fi a stranger could recognise the phone by
 * it every 15 minutes. Sync now, opening Nuvori and saving a change still run on any network.
 *
 * Without location permission Android hides a Wi-Fi network's name and BSSID, so a network is told apart by what its
 * link shows any app: its IPv4 subnets, default gateway, DHCP server, IPv4 DNS servers and search domains. Only a salted
 * hash of that is kept ([hash]); the salt stays in this app's private preferences, which are never backed up. Two
 * networks set up exactly alike (a cafe on the same router defaults as home) look the same; the extra parts make that
 * less likely, and a network that changes only means one more open or Sync now there before the windows resume.
 *
 * Pure logic, no Android types, so it runs in JVM tests; the Android side is [KnownSyncNetworkStore].
 */
internal object KnownSyncNetworks {
    /** At most this many networks are remembered, the most recently used ones. */
    const val CAP = 16

    enum class Kind { WIFI, ETHERNET, HOTSPOT }

    /** One address of this phone on the network, with its prefix length (as Android's LinkAddress gives it). */
    data class LinkAddress(val address: InetAddress, val prefixLength: Int)

    /** What a network shows without location permission. Only the IPv4 parts are used: IPv6 prefixes can change daily. */
    data class Facts(
        val kind: Kind,
        val addresses: List<LinkAddress>,
        val gateways: List<InetAddress> = emptyList(),
        val dhcpServer: InetAddress? = null,
        val dnsServers: List<InetAddress> = emptyList(),
        val domains: String? = null,
    )

    /** A remembered network: the hash of its fingerprint, and when a paired device was last proved on it. */
    data class Remembered(val hash: String, val usedAtMs: Long)

    /** What a window alarm does on the networks this phone is on now. */
    enum class WindowRun { RUN, NO_LOCAL_NETWORK, UNKNOWN_NETWORK }

    /** Interface names a hotspot this phone shares can have (it has no Android Network of its own). */
    val HOTSPOT_NAMES = listOf("ap", "swlan", "softap", "wlan1", "wigig")

    fun isHotspotInterface(name: String): Boolean = HOTSPOT_NAMES.any { name.startsWith(it) }

    /**
     * The text that identifies a network, or null when it has nothing stable to go on (no IPv4 address): such a network
     * is never remembered, so windows don't run there.
     */
    fun fingerprint(facts: Facts): String? {
        val subnets = facts.addresses.mapNotNull { link ->
            val v4 = ipv4(link.address) ?: return@mapNotNull null
            if (link.prefixLength !in 1..32) return@mapNotNull null
            subnet(v4, link.prefixLength) + "/" + link.prefixLength
        }.distinct().sorted()
        if (subnets.isEmpty()) return null
        fun list(addresses: List<InetAddress>) = addresses.mapNotNull { address ->
            ipv4(address)?.takeIf { bytes -> bytes.any { it != 0.toByte() } }?.let(::dotted)
        }.distinct().sorted().joinToString(",")
        val domains = facts.domains.orEmpty().split(' ', ',').map { it.trim().trimEnd('.').lowercase() }
            .filter { it.isNotEmpty() }.distinct().sorted().joinToString(",")
        return listOf("v1", facts.kind.name.lowercase(), "net=" + subnets.joinToString(","),
            "gw=" + list(facts.gateways), "dhcp=" + list(listOfNotNull(facts.dhcpServer)),
            "dns=" + list(facts.dnsServers), "dom=$domains").joinToString("|")
    }

    /** The salted hash kept for [fingerprint]: HMAC-SHA256 with this install's [salt], first 16 bytes in hex. */
    fun hash(salt: ByteArray, fingerprint: String): String {
        require(salt.isNotEmpty())
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(salt, "HmacSHA256")) }
        return mac.doFinal(fingerprint.toByteArray(Charsets.UTF_8)).copyOf(16).joinToString("") { "%02x".format(it) }
    }

    /** The hash of [facts], or null when the network can't be told apart ([fingerprint]). */
    fun hashOf(salt: ByteArray, facts: Facts): String? = fingerprint(facts)?.let { hash(salt, it) }

    /**
     * The list after a paired device was proved on the network of [hash] at [nowMs]: that network first, then the
     * others as they were (most recently used first, whatever the clock did), at most [CAP].
     */
    fun remember(known: List<Remembered>, hash: String, nowMs: Long): List<Remembered> =
        (listOf(Remembered(hash, nowMs)) + known.filter { it.hash != hash }).take(CAP)

    fun isKnown(known: List<Remembered>, current: Collection<String>): Boolean =
        current.any { hash -> known.any { it.hash == hash } }

    /**
     * Whether a window runs. [onLocalNetwork]: Wi-Fi, Ethernet or this phone's hotspot is up. [current]: the hashes of
     * those networks now. A window runs only where one of them is remembered.
     */
    fun windowRun(onLocalNetwork: Boolean, current: Collection<String>, known: List<Remembered>): WindowRun = when {
        !onLocalNetwork -> WindowRun.NO_LOCAL_NETWORK
        isKnown(known, current) -> WindowRun.RUN
        else -> WindowRun.UNKNOWN_NETWORK
    }

    /**
     * Whether reaching nobody in this window counts as a miss toward the hourly back-off ([SyncWindows.shouldJoin]).
     * A skipped window runs no pass, so it never does: away from known networks the phone keeps its full rate for home.
     */
    fun countsMiss(run: WindowRun, onTime: Boolean): Boolean = run == WindowRun.RUN && onTime

    /** Stored form: `hash@ms` entries joined by `;`. */
    fun encode(known: List<Remembered>): String = known.take(CAP).joinToString(";") { "${it.hash}@${it.usedAtMs}" }

    /** Reads [encode]'s form, skipping what doesn't parse, keeping the first of a repeated hash, at most [CAP]. */
    fun decode(stored: String?): List<Remembered> = stored.orEmpty().split(';').mapNotNull { entry ->
        val at = entry.lastIndexOf('@')
        if (at <= 0) return@mapNotNull null
        val hash = entry.substring(0, at)
        val usedAt = entry.substring(at + 1).toLongOrNull() ?: return@mapNotNull null
        if (!HASH.matches(hash)) null else Remembered(hash, usedAt)
    }.distinctBy { it.hash }.take(CAP)

    /** The same host, ignoring an IPv6 scope and an IPv4-mapped IPv6 form (a dual-stack socket's local address). */
    fun sameHost(a: InetAddress, b: InetAddress): Boolean {
        val x = ipv4(a) ?: a.address
        val y = ipv4(b) ?: b.address
        return x.contentEquals(y)
    }

    private val HASH = Regex("[0-9a-f]{32}")

    /** The four bytes of an IPv4 address, also one written as IPv4-mapped IPv6; null for any other address. */
    private fun ipv4(address: InetAddress): ByteArray? {
        val bytes = address.address
        if (address is Inet4Address && bytes.size == 4) return bytes
        if (bytes.size == 16 && (0 until 10).all { bytes[it] == 0.toByte() } &&
            bytes[10] == 0xff.toByte() && bytes[11] == 0xff.toByte()) return bytes.copyOfRange(12, 16)
        return null
    }

    private fun subnet(address: ByteArray, prefixLength: Int): String {
        val value = address.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
        val mask = (0xffffffffL shl (32 - prefixLength)) and 0xffffffffL
        val network = value and mask
        return dotted(ByteArray(4) { ((network shr (24 - 8 * it)) and 0xff).toByte() })
    }

    private fun dotted(bytes: ByteArray): String = bytes.joinToString(".") { (it.toInt() and 0xff).toString() }
}
