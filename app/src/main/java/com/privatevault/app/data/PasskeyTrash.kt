package com.privatevault.app.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.privatevault.app.sync.PasskeyTrashRules

/**
 * A deleted passkey, kept in Recently deleted on this device for [PasskeyTrashRules.DAYS] days. It is a copy of the
 * [VaultPasskey] row, private key included, in the same SQLCipher vault, so it is protected exactly as the passkey
 * was. It never syncs and is not in backups ([VaultDao.backupSnapshot] reads only the passkeys table). A restore saves
 * it again with the same credential ID ([com.privatevault.app.sync.LocalPasskeyChangeWriter.restore]).
 */
@Entity(tableName = "passkey_trash")
class TrashedPasskey(
    @PrimaryKey val passkeyId: String,
    val rpId: String,
    val userHandle: String,
    val username: String,
    val displayName: String,
    val privateKey: String,
    val publicKey: String,
    val createdAt: Long,
    val deletedAt: Long,
    /** Deleted on a paired device, or by the group in a merge join; this device kept its copy. */
    val deletedElsewhere: Boolean,
) {
    fun toPasskey() = VaultPasskey(passkeyId, rpId, userHandle, username, displayName, privateKey, publicKey, createdAt)

    /** Never prints the keys. */
    override fun toString() = "TrashedPasskey(rpId=$rpId, deletedAt=$deletedAt)"

    companion object {
        fun of(passkey: VaultPasskey, deletedAt: Long, elsewhere: Boolean) = TrashedPasskey(passkey.id, passkey.rpId,
            passkey.userHandle, passkey.username, passkey.displayName, passkey.privateKey, passkey.publicKey,
            passkey.createdAt, deletedAt, elsewhere)
    }
}

/** A Recently deleted row for the page: no keys. */
data class TrashedPasskeySummary(val passkeyId: String, val rpId: String, val username: String, val deletedAt: Long,
    val deletedElsewhere: Boolean)

@Dao
interface PasskeyTrashDao {
    /** One copy per credential ID: a later delete of the same passkey replaces the older copy. */
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun keep(item: TrashedPasskey)

    /** Copies of passkeys the vault does not hold now, newest first. A copy whose passkey came back stays hidden. */
    @Query("SELECT passkeyId, rpId, username, deletedAt, deletedElsewhere FROM passkey_trash " +
        "WHERE passkeyId NOT IN (SELECT id FROM passkeys) ORDER BY deletedAt DESC, passkeyId")
    suspend fun summaries(): List<TrashedPasskeySummary>

    @Query("SELECT * FROM passkey_trash WHERE passkeyId = :passkeyId") suspend fun kept(passkeyId: String): TrashedPasskey?
    @Query("DELETE FROM passkey_trash WHERE passkeyId = :passkeyId") suspend fun forget(passkeyId: String)
    @Query("DELETE FROM passkey_trash") suspend fun clear()
    @Query("DELETE FROM passkey_trash WHERE deletedAt < :before") suspend fun deleteBefore(before: Long)

    /** The passkey is in the vault again: its delete no longer counts here (as on Windows, an upsert ends a tombstone). */
    @Query("DELETE FROM sync_tombstones WHERE entityType = 'passkey' AND entityId = :passkeyId")
    suspend fun forgetDelete(passkeyId: String)
}

/** Before a passkey delete, in the same transaction: keeps its copy in Recently deleted. */
suspend fun VaultDatabase.keepDeletedPasskey(passkey: VaultPasskey, elsewhere: Boolean, now: Long = System.currentTimeMillis()) =
    passkeyTrash().keep(TrashedPasskey.of(passkey, now, elsewhere))

/**
 * A passkey is in the vault again (a restore here, or a paired device's restore): its old delete tombstone goes, and
 * so does a kept copy of exactly this passkey. A kept copy that differs stays.
 */
suspend fun VaultDatabase.passkeyBack(passkey: VaultPasskey) {
    val trash = passkeyTrash()
    if (trash.kept(passkey.id)?.toPasskey() == passkey) trash.forget(passkey.id)
    trash.forgetDelete(passkey.id)
}
