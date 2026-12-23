package com.privatevault.app.pins

import androidx.room.withTransaction
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.TrashedEntry
import com.privatevault.app.data.VaultDao
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.sync.AndroidDeviceIdentityStore
import com.privatevault.app.sync.LocalEntryChangeWriter
import com.privatevault.app.sync.SyncEntryCodec
import java.util.UUID

/**
 * Keeps the PIN of [replaced] on this phone in Recently deleted, as an item of its own named "… (old)": it was replaced
 * by an edit, or not chosen when two devices changed it apart.
 */
internal suspend fun VaultDao.keepOldPin(replaced: VaultEntry, now: Long = System.currentTimeMillis()) {
    val old = replaced.copy(id = UUID.randomUUID().toString(), title = PinRules.oldName(replaced.title))
    insertTrash(TrashedEntry(entryId = old.id, type = old.type, title = old.title,
        entryJson = with(SyncEntryCodec) { old.toTrashJson() }, groupIds = "", deletedAt = now, deletedElsewhere = false))
}

/** Changes to PINs that are already saved, each an ordinary signed change that syncs. [key] is the open vault's key. */
internal class PinStore(private val database: VaultDatabase, identity: AndroidDeviceIdentityStore, private val key: ByteArray) {
    private val writer = LocalEntryChangeWriter(database, identity)

    /**
     * Saves an edit. [pin] null keeps the saved PIN. A replaced PIN is kept on this phone in Recently deleted, as an
     * item of its own named "… (old)".
     */
    suspend fun update(id: String, title: String, linkedId: String, pin: String?, now: Long = System.currentTimeMillis()) =
        database.withTransaction {
            val saved = pin(id)
            val value = pin ?: saved.secondaryValue
            if (title == saved.title && linkedId == saved.tertiaryValue && value == saved.secondaryValue) return@withTransaction
            // A name that came from elsewhere may be longer than what can be typed here: it stays as long as it isn't changed.
            require(PinRules.nameFits(title) || title == saved.title.trim()) { "Enter a name of up to ${PinRules.NAME_MAX} characters." }
            if (PinRules.keepsOther(value, saved.secondaryValue)) database.dao().keepOldPin(saved, now)
            save(saved.copy(title = title, secondaryValue = value, tertiaryValue = linkedId))
        }

    suspend fun delete(id: String) = writer.delete(pin(id), key)

    /**
     * A card or login came back with a new ID, or a duplicate login gave way to the one that stays: its PINs follow, the
     * ones in Recently deleted too (those don't sync).
     */
    suspend fun moveLinks(from: String, to: String) = database.withTransaction {
        if (from.isBlank() || from == to) return@withTransaction
        database.dao().pinsLinkedTo(from).forEach { save(it.copy(tertiaryValue = to)) }
        database.dao().trashedPins().forEach { item ->
            val old = runCatching { SyncEntryCodec.parseTrash(item.entryJson) }.getOrNull()
            if (old != null && old.tertiaryValue == from)
                database.dao().setTrashJson(item.id, with(SyncEntryCodec) { old.copy(tertiaryValue = to).toTrashJson() })
        }
    }

    private suspend fun save(entry: VaultEntry) = writer.save(entry, database.dao().groupIdsOf(entry.id).toSet(), key)

    private suspend fun pin(id: String): VaultEntry =
        requireNotNull(database.dao().entryRow(id)?.takeIf { it.type == EntryType.PIN }) { "That PIN isn't here anymore." }
}
