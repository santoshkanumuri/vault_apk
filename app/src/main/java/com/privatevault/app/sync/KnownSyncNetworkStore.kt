package com.privatevault.app.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Base64
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.SecureRandom

/**
 * The Android side of [KnownSyncNetworks]: reads what the current networks show (no location permission, no new
 * permission at all: ConnectivityManager and the network interfaces only), keeps this install's salt and the remembered
 * hashes in private preferences, and answers whether a sync window may run here.
 *
 * The list belongs to one sync group: when this phone joins another vault, the networks of the old group are dropped.
 */
internal object KnownSyncNetworkStore {
    private const val PREFERENCES = "sync-networks"
    private const val SALT = "salt"
    private const val KNOWN = "known"
    private const val VAULT = "vault"

    /** What a window alarm does now ([KnownSyncNetworks.windowRun]). Reads the sync store, so call it off the main thread. */
    fun windowRun(context: Context, onLocalNetwork: Boolean): KnownSyncNetworks.WindowRun {
        val app = context.applicationContext
        if (!onLocalNetwork) return KnownSyncNetworks.WindowRun.NO_LOCAL_NETWORK
        val vaultId = runCatching { LanSyncService.store(app).snapshot()?.vaultId }.getOrNull()
            ?: return KnownSyncNetworks.WindowRun.UNKNOWN_NETWORK
        val salt = salt(app)
        val current = runCatching { currentFacts(app).mapNotNull { KnownSyncNetworks.hashOf(salt, it) } }.getOrDefault(emptyList())
        return KnownSyncNetworks.windowRun(true, current, known(app, vaultId))
    }

    /**
     * A paired device proved its membership over a connection whose local end is [local]: remembers the network that
     * address is on. Only where sync windows are used. Reads the sync store and the network state, so call it off the
     * main thread; never throws.
     */
    fun rememberProved(context: Context, local: InetAddress?) {
        if (local == null || !SyncWindowScheduler.available()) return
        runCatching {
            val app = context.applicationContext
            val vaultId = LanSyncService.store(app).snapshot()?.vaultId ?: return
            val facts = factsFor(app, local) ?: return
            val hash = KnownSyncNetworks.hashOf(salt(app), facts) ?: return
            synchronized(this) {
                val updated = KnownSyncNetworks.remember(known(app, vaultId), hash, System.currentTimeMillis())
                preferences(app).edit().putString(VAULT, vaultId).putString(KNOWN, KnownSyncNetworks.encode(updated)).apply()
            }
        }
    }

    private fun known(context: Context, vaultId: String): List<KnownSyncNetworks.Remembered> {
        val preferences = preferences(context)
        if (preferences.getString(VAULT, null) != vaultId) return emptyList()
        return KnownSyncNetworks.decode(preferences.getString(KNOWN, null))
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized private fun salt(context: Context): ByteArray {
        val preferences = preferences(context)
        preferences.getString(SALT, null)?.let { stored ->
            runCatching { Base64.decode(stored, Base64.NO_WRAP) }.getOrNull()?.takeIf { it.size == 32 }?.let { return it }
        }
        val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
        // A new salt makes every remembered hash unreadable, so the list goes with the old one.
        preferences.edit().putString(SALT, Base64.encodeToString(fresh, Base64.NO_WRAP)).remove(KNOWN).commit()
        return fresh
    }

    /** The facts of every Wi-Fi and Ethernet network this phone is on, and of a hotspot it shares. */
    private fun currentFacts(context: Context): List<KnownSyncNetworks.Facts> {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return hotspotFacts(null)
        val networks = runCatching { connectivity.allNetworks.toList() }.getOrDefault(emptyList()).mapNotNull { network ->
            val kind = kindOf(connectivity.getNetworkCapabilities(network)) ?: return@mapNotNull null
            connectivity.getLinkProperties(network)?.let { facts(kind, it) }
        }
        return networks + hotspotFacts(null)
    }

    /** The facts of the network [local] is an address on, or null when it is no Wi-Fi, Ethernet or hotspot of this phone. */
    private fun factsFor(context: Context, local: InetAddress): KnownSyncNetworks.Facts? {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        connectivity?.let { manager ->
            runCatching { manager.allNetworks.toList() }.getOrDefault(emptyList()).forEach { network ->
                val kind = kindOf(manager.getNetworkCapabilities(network)) ?: return@forEach
                val properties = manager.getLinkProperties(network) ?: return@forEach
                if (properties.linkAddresses.any { KnownSyncNetworks.sameHost(it.address, local) }) return facts(kind, properties)
            }
        }
        return hotspotFacts(local).firstOrNull()
    }

    /** Wi-Fi or Ethernet, not a VPN (whose capabilities can carry the transport it runs over). */
    private fun kindOf(capabilities: NetworkCapabilities?): KnownSyncNetworks.Kind? = when {
        capabilities == null || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> null
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> KnownSyncNetworks.Kind.WIFI
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> KnownSyncNetworks.Kind.ETHERNET
        else -> null
    }

    private fun facts(kind: KnownSyncNetworks.Kind, properties: LinkProperties) = KnownSyncNetworks.Facts(
        kind = kind,
        addresses = properties.linkAddresses.map { KnownSyncNetworks.LinkAddress(it.address, it.prefixLength) },
        gateways = properties.routes.filter { it.isDefaultRoute }.mapNotNull { it.gateway },
        dhcpServer = if (Build.VERSION.SDK_INT >= 30) properties.dhcpServerAddress else null,
        dnsServers = properties.dnsServers,
        domains = properties.domains,
    )

    /**
     * A hotspot this phone shares has no Network of its own: its interface's addresses are the facts. With [local],
     * only the hotspot that address is on.
     */
    private fun hotspotFacts(local: InetAddress?): List<KnownSyncNetworks.Facts> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().filter { network ->
            network.isUp && !network.isLoopback && KnownSyncNetworks.isHotspotInterface(network.name) &&
                (local == null || network.interfaceAddresses.any { KnownSyncNetworks.sameHost(it.address, local) })
        }.map { network ->
            KnownSyncNetworks.Facts(KnownSyncNetworks.Kind.HOTSPOT,
                network.interfaceAddresses.map { KnownSyncNetworks.LinkAddress(it.address, it.networkPrefixLength.toInt()) })
        }
    }.getOrDefault(emptyList())
}
