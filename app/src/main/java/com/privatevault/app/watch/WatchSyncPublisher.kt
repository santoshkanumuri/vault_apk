package com.privatevault.app.watch

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import com.privatevault.app.SiteIconSettings
import com.privatevault.app.SiteIcons
import com.privatevault.app.codeIconSites
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.ItemUsageStore
import com.privatevault.app.security.UsageSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * What the phone knows about its watch: names Wear OS can reach now (null when unavailable), the last send time,
 * and whether the watch still uses the key derived from the vault key (paired before random watch keys).
 */
data class WatchConnection(val names: List<String>?, val lastSentAt: Long, val legacyKey: Boolean = false,
    /** What the watch said about the last copy, and the last copy it has: its arrival by the watch's clock, or 0. */
    val delivery: WatchDelivery = WatchDelivery.UNCONFIRMED, val arrivedAt: Long = 0L,
    /** Watch codes are off, and the watch hasn't said that it erased its codes. */
    val erasing: Boolean = false)

class WatchSyncPublisher(private val context: Context) {
    private val pairing = WatchPairingStore(File(context.noBackupFilesDir, "watch-pairing"))
    private val link = WatchLinkStore(context)

    /** True when no random watch key is stored yet. Reads the record type only; no vault key is needed. */
    suspend fun usesLegacyKey(): Boolean = withContext(Dispatchers.IO) {
        runCatching { pairing.state() == WatchPairingStore.State.NONE }.getOrDefault(false)
    }

    /** Watches the Wear OS companion reaches right now. Asks the Data Layer only; nothing is sent to the watch. */
    suspend fun connectedWatches(): List<String>? = withContext(Dispatchers.IO) {
        runCatching {
            Tasks.await(Wearable.getNodeClient(context).connectedNodes, 5, TimeUnit.SECONDS).map { it.displayName }.sorted()
        }.getOrNull()
    }

    suspend fun pair(vaultId: String, vaultKey: ByteArray, entries: List<VaultEntry>, appearanceAfterPair: Pair<String, String>? = null) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val nodes = Tasks.await(Wearable.getNodeClient(context).connectedNodes, 10, TimeUnit.SECONDS)
            require(nodes.isNotEmpty()) { "No Wear OS watch is connected through Google Play services. Check the phone's watch companion app, then try again." }
            val messages = Wearable.getMessageClient(context)
            var needsScreenLock = false
            val ready = nodes.mapNotNull { node ->
                val response = runCatching { Tasks.await(messages.sendRequest(node.id, WatchSync.PROBE_PATH, byteArrayOf()), 20, TimeUnit.SECONDS) }.getOrNull()
                if (response?.contentEquals(byteArrayOf(0)) == true) needsScreenLock = true
                if (response?.contentEquals(byteArrayOf(1)) == true) node else null
            }
            require(ready.isNotEmpty()) {
                if (needsScreenLock) "Set a PIN or pattern on the watch, unlock it, then try again."
                else "Nuvori did not respond. Use Play Store builds on both devices, or matching signed APKs. Open Nuvori on the watch and retry."
            }
            require(ready.size == 1) { "More than one Nuvori watch is connected. Disconnect the other watch, then try again." }
            // A new random key for each pairing. The PAIR message format is unchanged, so released watch builds accept it.
            val key = ByteArray(32).also(SecureRandom()::nextBytes)
            try {
                val message = ByteArrayOutputStream().also { stream ->
                    DataOutputStream(stream).use { it.writeUTF(vaultId); it.write(key) }
                }.toByteArray()
                try {
                    val response = Tasks.await(messages.sendRequest(ready.single().id, WatchSync.PAIR_PATH, message), 30, TimeUnit.SECONDS)
                    require(!response.contentEquals(byteArrayOf(WatchSync.PAIR_OTHER_PHONE))) {
                        "This watch is connected to Nuvori on another phone. Remove the watch there first, or turn the other phone's Bluetooth off, then try again."
                    }
                    require(response.contentEquals(byteArrayOf(WatchSync.PAIR_SAVED))) { "The watch could not save the pairing. Check its screen lock, then try again." }
                } finally { message.fill(0) }
                // Stored only after the watch accepted it, so a failed attempt keeps the previous pairing working.
                pairing.savePaired(vaultId, vaultKey, key)
                link.setVaultId(vaultId)
                // What this or another watch said before belongs to the old pairing.
                deleteItems(WatchLink.ACK_PATH)
                val payload = publishLocked(vaultId, key, watchAccounts(entries))
                appearanceAfterPair?.let { (accent, surface) -> runCatching {
                    Tasks.await(Wearable.getDataClient(context).putDataItem(
                        PutDataRequest.create(WatchSync.APPEARANCE_PATH).setData(encodeWatchAppearance(accent, surface)).setUrgent()), 15, TimeUnit.SECONDS)
                } }
                runCatching { Tasks.await(messages.sendRequest(ready.single().id, WatchSync.SNAPSHOT_PATH, payload),
                    15, TimeUnit.SECONDS).contentEquals(byteArrayOf(1)) }.getOrDefault(false)
            } finally { key.fill(0) }
        }
    }

    /**
     * Sends a new snapshot with the stored watch key. Returns false and sends nothing after the codes were removed, or
     * when codes read later ([turn], from [nextTurn] just before [entries] were read) went out already.
     */
    suspend fun publish(vaultId: String, vaultKey: ByteArray, entries: List<VaultEntry>, turn: Long): Boolean =
        publishAccounts(vaultId, vaultKey, accountsFor(entries), turn)

    /** [publish] for codes already prepared by [accountsFor]. */
    suspend fun publishAccounts(vaultId: String, vaultKey: ByteArray, accounts: List<WatchAccount>, turn: Long): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (turn < lastTurn) return@withContext false
            val key = currentKey(vaultId, vaultKey) ?: return@withContext false
            // For [eraseLeftover]. Also for a watch paired by a version that didn't keep it.
            link.setVaultId(vaultId)
            // Until it went out, neither side may say that the watch is up to date.
            link.setUnsent(true)
            try { publishLocked(vaultId, key, accounts) }
            catch (failure: Exception) { link.status()?.let { putStatus(it.copy(waiting = true)) }; throw failure }
            finally { key.fill(0) }
            lastTurn = turn
            true
        }
    }

    /**
     * The codes exactly as a watch gets them: names, keys, favorites, the most used order and logos. Comparing two of
     * these tells whether the watch would show anything new. [entries] may hold logins too: they give a code its
     * website's logo, as on the phone ([codeIconSites]). Only codes are sent.
     */
    suspend fun accountsFor(entries: List<VaultEntry>): List<WatchAccount> = withContext(Dispatchers.IO) { watchAccounts(entries) }

    /**
     * Sends the ids of the vault's accent and background (plain JSON, urgent) so the watch can use them. Sends nothing after the watch was removed.
     * The caller checks that watch sync is on. Returns true when the DataItem was put.
     */
    suspend fun publishAppearance(accent: String, surface: String): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (pairing.state() == WatchPairingStore.State.REMOVED) return@withContext false
            val request = PutDataRequest.create(WatchSync.APPEARANCE_PATH).setData(encodeWatchAppearance(accent, surface)).setUrgent()
            Tasks.await(Wearable.getDataClient(context).putDataItem(request), 15, TimeUnit.SECONDS)
            true
        }
    }

    /**
     * Sends an empty snapshot with the current key, then replaces the stored key with the removal marker.
     * Later publish calls send nothing until the watch is connected again with a new key.
     */
    suspend fun remove(vaultId: String, vaultKey: ByteArray) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val key = currentKey(vaultId, vaultKey) ?: return@withContext
            try { publishLocked(vaultId, key, emptyList()) } finally { key.fill(0) }
            finishRemoval()
        }
    }

    /**
     * Erases the codes of a vault that watch codes were on for before its sync group changed: joining, leaving, being
     * removed or restoring a backup gives the vault a new id and turns watch codes off. The empty copy goes out under the
     * id the watch knows, so older watch apps take it too, and it waits for a watch that is out of reach. Call it only
     * while watch codes are off. [earlierVaultIds]: where this vault came from, for a phone that didn't keep the id yet.
     * Does nothing once done. A failure changes nothing here, so the next refresh tries again.
     */
    suspend fun eraseLeftover(vaultKey: ByteArray, earlierVaultIds: List<String>): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            val known = link.vaultId()
            val found = pairing.find(listOfNotNull(known) + earlierVaultIds, vaultKey, legacyId = known)
            if (found == null) {
                forgetStatus()
                return@withContext false
            }
            val (vaultId, key) = found
            try { publishLocked(vaultId, key, emptyList()) } finally { key.fill(0) }
            finishRemoval()
            true
        }
    }

    /** After the empty copy went out: no later copy can be made for that watch until it is connected again. */
    private fun finishRemoval() {
        val sent = link.status()?.of
        pairing.markRemoved()
        // The watch returns to the default colors. A failed delete must not undo the removal.
        deleteItems(WatchSync.APPEARANCE_PATH)
        forgetStatus()
        link.end(sent)
    }

    /** Takes back what this phone said about the watch's copy. Does nothing when it said nothing. */
    private fun forgetStatus() {
        WatchOtherItems(context).delete()
        if (link.status() == null) return
        deleteItems(WatchLink.STATUS_PATH)
        link.forgetStatus()
    }

    /**
     * Tells the watch whether changes to codes wait on this phone, still locked ([WatchStatus.waiting]). Sends nothing
     * when the watch knows already, was removed, or never got a copy from this version.
     */
    suspend fun publishWaiting(waiting: Boolean): Unit = mutex.withLock {
        withContext(Dispatchers.IO) {
            val last = link.status() ?: return@withContext
            if ((last.waiting == waiting && link.told()) || pairing.state() == WatchPairingStore.State.REMOVED) return@withContext
            putStatus(last.copy(waiting = waiting))
        }
    }

    /** Keeps which items are not codes, for [WatchWaiting]. A failure costs that hint, never the codes. */
    suspend fun keepOtherIds(ids: List<String>): Unit = withContext(Dispatchers.IO) {
        runCatching { WatchOtherItems(context).save(ids) }
    }

    /** What the watch last said about its copy, with when that copy arrived. */
    suspend fun delivery(): Pair<WatchDelivery, Long> = withContext(Dispatchers.IO) {
        val sent = link.status()?.of
        val ack = WatchDelivery.pick(sent, acks())
        val delivery = WatchDelivery.of(sent, ack)
        (if (delivery == WatchDelivery.CURRENT && link.unsent()) WatchDelivery.ON_ITS_WAY else delivery) to (ack?.at ?: 0L)
    }

    /** Whether a watch that answers still has codes that were taken back. An older watch app never answers. */
    suspend fun erasing(): Boolean = withContext(Dispatchers.IO) {
        val copy = link.erasing() ?: return@withContext false
        WatchDelivery.erasing(copy, acks())
    }

    /** True for a watch connected to the vault as it is now. While watch codes are off, that is a Connect cut short. */
    suspend fun connectedTo(vaultId: String, vaultKey: ByteArray): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) { pairing.find(listOf(vaultId), vaultKey, legacyId = null)?.also { it.second.fill(0) } != null }
    }

    private fun acks(): List<WatchAck> = runCatching {
        val items = Tasks.await(Wearable.getDataClient(context).getDataItems(anyNode(WatchLink.ACK_PATH)), 10, TimeUnit.SECONDS)
        try { items.mapNotNull { item -> item.data?.let(WatchAck::parse) } } finally { items.release() }
    }.getOrDefault(emptyList())

    /** Ticks each time the watch says something new, while someone listens. */
    fun answers(): Flow<Unit> = callbackFlow {
        val client = Wearable.getDataClient(context)
        val listener = DataClient.OnDataChangedListener { trySend(Unit) }
        client.addListener(listener, anyNode(WatchLink.ACK_PATH), DataClient.FILTER_LITERAL)
        awaitClose { client.removeListener(listener) }
    }

    private fun anyNode(path: String): Uri = Uri.Builder().scheme("wear").authority("*").path(path).build()

    private fun deleteItems(path: String) {
        runCatching { Tasks.await(Wearable.getDataClient(context).deleteDataItems(
            Uri.Builder().scheme("wear").path(path).build()), 15, TimeUnit.SECONDS) }
    }

    /** Older watches ignore this item. A failure leaves them no worse off than the copy alone. */
    private fun putStatus(status: WatchStatus) {
        runCatching { Tasks.await(Wearable.getDataClient(context).putDataItem(
            PutDataRequest.create(WatchLink.STATUS_PATH).setData(status.encode()).setUrgent()), 15, TimeUnit.SECONDS) }
            .onSuccess { link.save(status, told = true) }
    }

    private fun currentKey(vaultId: String, vaultKey: ByteArray): ByteArray? = when (val stored = pairing.load(vaultId, vaultKey)) {
        is WatchPairing.Paired -> stored.key
        // Watches paired before random keys still hold the derived key. The next Connect replaces it.
        WatchPairing.Legacy -> WatchSync.keyFromVault(vaultKey)
        WatchPairing.Removed -> null
    }

    private fun publishLocked(vaultId: String, key: ByteArray, accounts: List<WatchAccount>): ByteArray {
        val snapshot = WatchMarks.fit(WatchSnapshot(vaultId, accounts))
        val plaintext = WatchSync.encode(snapshot)
        try {
            val payload = WatchSync.encrypt(key, plaintext)
            require(payload.size <= 100_000)
            val request = PutDataRequest.create(WatchSync.SNAPSHOT_PATH).setData(payload).setUrgent()
            Tasks.await(Wearable.getDataClient(context).putDataItem(request), 15, TimeUnit.SECONDS)
            // Kept before it is told: this copy went out, whatever becomes of its status.
            val status = WatchStatus(System.currentTimeMillis(), WatchLink.digest(payload), waiting = false)
            link.save(status, told = false)
            link.setUnsent(false)
            putStatus(status)
            return payload
        } finally { plaintext.fill(0) }
    }

    /**
     * The codes as the watch lists them, A to Z, each with what "Your codes" needs: favorite, its place among the
     * most used (every synced device's uses, as on the phone's Codes list) and its built-in logo. The logo follows
     * the phone's order without captured website pictures: the website's icon, then the issuer's brand, else none
     * (the watch draws the letter). None when "Website icons" is off. A failure here costs the extras, never the codes.
     */
    private suspend fun watchAccounts(entries: List<VaultEntry>): List<WatchAccount> {
        val codes = entries.filter { it.type == EntryType.AUTHENTICATOR }
            .sortedWith(compareBy({ it.title.lowercase() }, { it.primaryValue.lowercase() }, { it.id }))
        if (codes.isEmpty()) return emptyList()
        val usage = runCatching { ItemUsageStore.snapshot(context) }.getOrDefault(UsageSnapshot.EMPTY)
        val ranks = WatchYourCodes.ranks(codes.map { WatchCodeUse(it.id, usage.score(it.id), usage.count(it.id)) })
        val icons = runCatching { if (SiteIconSettings.enabled(context)) SiteIcons.load(context) else null }.getOrNull()
        val sites: Map<String, String> = if (icons == null) emptyMap() else runCatching { codeIconSites(entries) }.getOrDefault(emptyMap())
        return codes.mapNotNull { code ->
            val icon = icons?.let { set -> set.lookup(sites[code.id]) ?: set.lookup(set.brandDomain(code.title)) }
            WatchSync.readable(WatchAccount(code.id, code.title, code.primaryValue, code.secondaryValue, code.totpAlgorithm,
                code.totpDigits, code.totpPeriod, favorite = code.favorite.takeIf { it }, rank = ranks[code.id],
                mark = icon?.let { WatchMarks.glyph(it.pathData, it.rgb) }))
        }
    }

    companion object {
        /** One for the whole app: the open vault and Quick copy each make a publisher. */
        private val mutex = Mutex()
        private val turns = AtomicLong()
        /** The newest codes that went out. Only touched inside [mutex]. */
        private var lastTurn = 0L

        /** Take one just before reading the codes to send, so an older list never lands after a newer one. */
        fun nextTurn(): Long = turns.incrementAndGet()
    }
}
