package com.privatevault.app.lock

import androidx.room.withTransaction
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.sync.AndroidDeviceIdentityStore
import com.privatevault.app.sync.LocalEntryChangeWriter

/*
 * Locked items as the rest of the app meets them: covered copies for every list, and the one command that locks and
 * unlocks.
 */

internal val VaultEntry.hasLockMark: Boolean get() = LockRules.isMarked(type.name, network)

/** The item is a covered copy: it has none of what it holds, and must never be saved. */
internal val VaultEntry.isCovered: Boolean get() = network == LockRules.COVERED && LockRules.canLock(type.name)

/**
 * The item without anything it holds: built from what may show, field by field, so a content field added later stays out
 * by itself.
 */
internal fun coveredCopy(entry: VaultEntry): VaultEntry = VaultEntry(id = entry.id, type = entry.type,
    title = LockRules.coveredName(entry.type.name, entry.title, entry.primaryValue, entry.notes), network = LockRules.COVERED,
    color = entry.color, tags = entry.tags, favorite = entry.favorite, lastOpenedAt = entry.lastOpenedAt,
    sortOrder = entry.sortOrder, createdAt = entry.createdAt, updatedAt = entry.updatedAt)

/** [items] with every locked one covered, its photos left out. Turned off ([LockState.OFF]), all of them stay whole. */
internal fun coverLocked(items: List<EntryWithDetails>, state: LockState): List<EntryWithDetails> = items.map { item ->
    val entry = item.entry
    when {
        LockRules.isShut(entry.type.name, entry.network, state) -> item.copy(entry = coveredCopy(entry), photos = emptyList())
        // Only a covered copy made here says that. Such a value from elsewhere is no mark.
        entry.isCovered -> item.copy(entry = entry.copy(network = ""))
        else -> item
    }
}

/** What someone without the code may change of a locked item: whether it is a favorite, and its tags. The rest is content. */
internal fun onlyOpenFieldsDiffer(stored: VaultEntry, changed: VaultEntry): Boolean = stored == changed.copy(
    favorite = stored.favorite, tags = stored.tags, network = stored.network, lastOpenedAt = stored.lastOpenedAt,
    sortOrder = stored.sortOrder, updatedAt = stored.updatedAt)

/** The lock command, the only one that writes the mark. [key] is the open vault's key. */
internal class ItemLocks(private val database: VaultDatabase, identity: AndroidDeviceIdentityStore, private val key: ByteArray) {
    private val writer = LocalEntryChangeWriter(database, identity)

    /**
     * Locks [ids], or takes their lock off, each as its own signed change in one transaction. Their dates stay. Read
     * from the vault now, so an edit that arrived meanwhile stays too, and items that are gone, can't be locked or already
     * are as wanted are skipped. [names]: a name of its own for a question that was called by its question. Returns the
     * IDs that changed.
     */
    suspend fun set(ids: Set<String>, locked: Boolean, names: Map<String, String> = emptyMap()): Set<String> = database.withTransaction {
        ids.filterTo(LinkedHashSet()) { id ->
            val item = database.dao().entry(id) ?: return@filterTo false
            val entry = item.entry
            if (!LockRules.canLock(entry.type.name) || entry.hasLockMark == locked) return@filterTo false
            val name = names[id]?.trim()?.take(300)?.takeIf { locked && it.isNotEmpty() } ?: entry.title
            writer.saveMark(entry.copy(title = name, network = if (locked) LockRules.MARK else ""),
                item.groups.mapTo(HashSet()) { it.id }, key)
            true
        }
    }
}
