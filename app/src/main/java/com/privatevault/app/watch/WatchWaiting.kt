package com.privatevault.app.watch

import android.content.Context
import android.util.AtomicFile
import com.privatevault.app.sync.LanSyncService
import com.privatevault.app.sync.LockedSyncStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** What this phone last told the watch ([WatchStatus]). Device-only: a time, a checksum and a flag, no vault data. */
internal class WatchLinkStore(context: Context) {
    private val preferences = context.getSharedPreferences("watch_link", Context.MODE_PRIVATE)

    fun status(): WatchStatus? = preferences.getString(STATUS, null)?.let { WatchStatus.parse(it.toByteArray()) }

    /** [told]: whether the watch was sent this status too, not only its copy. */
    fun save(status: WatchStatus, told: Boolean) {
        preferences.edit().putString(STATUS, status.encode().toString(Charsets.UTF_8)).putBoolean(TOLD, told).commit()
    }

    fun told(): Boolean = preferences.getBoolean(TOLD, false)

    /** Codes changed here and have not gone out: the send runs or failed. */
    fun setUnsent(unsent: Boolean) { preferences.edit().putBoolean(UNSENT, unsent).commit() }

    fun unsent(): Boolean = preferences.getBoolean(UNSENT, false)

    /** The vault id the watch knows its codes by. A random id: it says nothing about the vault. */
    fun vaultId(): String? = preferences.getString(VAULT, null)

    fun setVaultId(id: String) { if (id != vaultId() || erasing() != null) preferences.edit().putString(VAULT, id).remove(ERASING).commit() }

    fun forgetStatus() { preferences.edit().remove(STATUS).remove(TOLD).remove(UNSENT).commit() }

    /** The empty copy that erases the watch, until another watch is connected or the same one again. */
    fun erasing(): String? = preferences.getString(ERASING, null)

    /** Forgets all of the pairing but the copy that ends it. */
    fun end(erasing: String?) {
        preferences.edit().clear().apply { if (erasing != null) putString(ERASING, erasing) }.commit()
    }

    private companion object {
        const val STATUS = "status"
        const val TOLD = "told"
        const val UNSENT = "unsent"
        const val VAULT = "vault"
        const val ERASING = "erasing"
    }
}

/**
 * The items that are not codes, so a change that waits while the vault is locked can be told apart: the queue shows
 * only which item changed ([WatchWaiting]). Kept as short hashes of random ids, in the folder that no backup copies.
 */
internal class WatchOtherItems(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "watch-other-items"))

    @Synchronized fun save(ids: List<String>) {
        val bytes = OtherItemIds.encode(ids)
        if (runCatching { file.readFully() }.getOrNull()?.contentEquals(bytes) == true) return
        val output = file.startWrite()
        try { output.write(bytes); file.finishWrite(output) } catch (failure: Exception) { file.failWrite(output); throw failure }
    }

    @Synchronized fun delete() = file.delete()

    /** Null when nothing was kept yet. */
    @Synchronized fun load(): Set<Long>? = runCatching { OtherItemIds.decode(file.readFully()) }.getOrNull()
}

/**
 * Tells the watch when changes to its codes wait on this locked phone. The phone can't read them until it's unlocked,
 * so the watch says to unlock Nuvori instead of looking up to date. It runs only when a change arrives, never on a timer.
 */
internal object WatchWaiting {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean()
    /** Whether the vault is open in Nuvori, which then applies changes as they come. */
    @Volatile var vaultOpen = false

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val app = context.applicationContext
        scope.launch {
            LockedSyncStore.queueEvents.drop(1).collectLatest {
                // A burst counts once, and an unlocked vault has applied its changes by then.
                delay(SETTLE_MS)
                runCatching { check(app) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            }
        }
    }

    private suspend fun check(context: Context) {
        if (vaultOpen || WatchLinkStore(context).status() == null) return
        val others = WatchOtherItems(context).load() ?: return
        if (LanSyncService.store(context).queuesEntryChange { OtherItemIds.of(it) !in others })
            WatchSyncPublisher(context).publishWaiting(true)
    }

    private const val SETTLE_MS = 3_000L
}
