package com.privatevault.app.sync

import androidx.room.withTransaction
import com.privatevault.app.data.SyncDeviceHeadEntity
import com.privatevault.app.data.SyncOperationEntity
import com.privatevault.app.data.SyncRecordStateEntity
import com.privatevault.app.data.SyncTombstoneEntity
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.data.PasskeyEventKind
import com.privatevault.app.data.PasskeyOrigin
import com.privatevault.app.data.VaultPasskey
import com.privatevault.app.data.logPasskeyEvents
import com.privatevault.app.data.keepDeletedPasskey
import com.privatevault.app.data.passkeyBack
import com.privatevault.app.passkeys.PasskeyLedger
import com.privatevault.app.passkeys.PasskeyCrypto
import org.json.JSONObject
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.UUID

class LocalPasskeyChangeWriter(
    private val database: VaultDatabase,
    private val identityStore: AndroidDeviceIdentityStore,
    private val random: SecureRandom = SecureRandom(),
) {
    /** A new passkey made on this device. [origin]: the app that asked, with its icon, for the passkeys page. */
    suspend fun save(passkey: VaultPasskey, vaultKey: ByteArray, origin: PasskeyOrigin? = null) =
        write(passkey, vaultKey, ChangeKind.UPSERT, origin = origin)
    /** A passkey [importPasskeys][com.privatevault.app.data.VaultDao.importPasskeys] just saved. [source]: the exporter. */
    suspend fun recordSaved(passkey: VaultPasskey, vaultKey: ByteArray, source: String = "") =
        write(passkey, vaultKey, ChangeKind.UPSERT, alreadySaved = true, source = source)
    /** Deletes the passkey; Recently deleted keeps its copy for [PasskeyTrashRules.DAYS] days. */
    suspend fun delete(passkey: VaultPasskey, vaultKey: ByteArray) = write(passkey, vaultKey, ChangeKind.DELETE)

    /**
     * Recently deleted: saves the kept copy of [passkeyId] again, with its own credential ID, as this device's next
     * signed change of that passkey ([PasskeyTrashRules.restoreVersion]). Every paired device applies it after the
     * delete, so the passkey comes back everywhere. [PasskeyTrashRules.Restore.ALREADY_SAVED]: the vault holds it
     * again, and only the copy goes. [PasskeyTrashRules.Restore.DIFFERENT_PASSKEY]: nothing changes.
     */
    internal suspend fun restore(passkeyId: String, vaultKey: ByteArray): PasskeyTrashRules.Restore = database.withTransaction {
        val kept = requireNotNull(database.passkeyTrash().kept(passkeyId)) { "That passkey is no longer in Recently deleted" }
            .toPasskey()
        val saved = database.dao().allPasskeys().firstOrNull { it.id == kept.id }
        PasskeyTrashRules.restore(kept, saved).also { decision ->
            when (decision) {
                PasskeyTrashRules.Restore.SAVE -> write(kept, vaultKey, ChangeKind.UPSERT, restored = true)
                PasskeyTrashRules.Restore.ALREADY_SAVED -> database.passkeyTrash().forget(passkeyId)
                PasskeyTrashRules.Restore.DIFFERENT_PASSKEY -> {}
            }
        }
    }

    private suspend fun write(passkey: VaultPasskey, vaultKey: ByteArray, kind: ChangeKind,
        alreadySaved: Boolean = false, origin: PasskeyOrigin? = null, source: String = "", restored: Boolean = false) {
        require(vaultKey.size == 32) { "Invalid vault key" }
        // One restored from Recently deleted was taken from another device before, so it is checked as it was then.
        if (kind == ChangeKind.UPSERT) {
            if (restored) PasskeyCrypto.validateReceived(passkey) else PasskeyCrypto.validateStored(passkey)
        }
        val identity = identityStore.getOrCreate()
        database.withTransaction {
            val vaultId = requireNotNull(database.dao().settings()?.vaultId?.takeIf(String::isNotBlank)) {
                "Vault ID is missing"
            }
            database.requireLocalSyncAuthor(vaultId, identity.deviceId)
            val dao = database.syncDao()
            val head = dao.deviceHead(vaultId, identity.deviceId)
            val state = dao.recordState("passkey", passkey.id)
            val previous = state?.let { RecordVersion.parse(it.recordVersionJson) }
            // A restore also includes the deletes this device holds as open conflicts (deleted on two devices at once).
            val openDeletes = if (!restored) emptyList() else {
                val deletes = dao.operationsForEntity("passkey", passkey.id).filter { it.kind == "delete" }
                    .mapTo(hashSetOf()) { it.hash }
                dao.conflicts().filter { it.entityType == "passkey" && it.entityId == passkey.id &&
                    it.resolvedAtUtc.isEmpty() && it.remoteChangeHash in deletes }
            }
            val version = if (restored) PasskeyTrashRules.restoreVersion(previous,
                openDeletes.map { RecordVersion.parse(it.remoteVersionJson) }, identity.deviceId)
                else PasskeyTrashRules.nextVersion(previous, identity.deviceId)
            val mutationId = UUID.randomUUID().toString()
            val sequence = (head?.sequence ?: 0L) + 1L
            val payload = if (kind == ChangeKind.UPSERT) JSONObject().put("passkey", JSONObject()
                .put("id", passkey.id).put("rpId", passkey.rpId).put("userHandle", passkey.userHandle)
                .put("username", passkey.username).put("displayName", passkey.displayName)
                .put("privateKey", passkey.privateKey).put("publicKey", passkey.publicKey)
                .put("createdAt", passkey.createdAt)) else JSONObject().put("deleted", true)
            val plaintext = payload.toString().toByteArray(Charsets.UTF_8)
            val encrypted = try {
                SyncPayloadCrypto.sealFor(database, vaultKey, "passkey", vaultId, mutationId, passkey.id, plaintext)
                    .let { it.ciphertext to it.nonce }
            } finally { plaintext.fill(0) }
            val change = SyncChangeRecord.createSigned(vaultId, identity.deviceId, sequence,
                head?.hash ?: GENESIS_HASH, mutationId, "passkey", passkey.id, kind,
                state?.revision ?: 0L, version, Instant.now().toString(), encrypted.first,
                encrypted.second, identityStore::sign)
            if (kind == ChangeKind.UPSERT) {
                if (alreadySaved) require(database.dao().allPasskeys().any { it == passkey }) {
                    "Passkey changed during import"
                } else database.dao().insertPasskeys(listOf(passkey))
                if (alreadySaved) database.logPasskeyEvents(listOf(passkey), PasskeyEventKind.IMPORTED, detail = source)
                else if (restored) {
                    database.passkeyBack(passkey)
                    database.logPasskeyEvents(listOf(passkey), PasskeyEventKind.RESTORED, detail = PasskeyLedger.FROM_RECENTLY_DELETED)
                }
                else {
                    origin?.takeIf { it.passkeyId == passkey.id }?.let { database.passkeyHistory().saveOrigin(it) }
                    database.logPasskeyEvents(listOf(passkey), PasskeyEventKind.CREATED,
                        appPackage = origin?.appPackage.orEmpty(), appLabel = origin?.appLabel.orEmpty())
                }
            }
            else {
                val stored = requireNotNull(database.dao().allPasskeys().firstOrNull { it.id == passkey.id }) { "Passkey is missing" }
                database.keepDeletedPasskey(stored, elsewhere = false)
                database.dao().deletePasskey(passkey.id)
                database.passkeyHistory().deleteOrigin(passkey.id)
                database.logPasskeyEvents(listOf(passkey), PasskeyEventKind.DELETED)
            }
            dao.insertOperation(SyncOperationEntity(change.mutationId, change.formatVersion, change.vaultId,
                change.deviceId, change.sequence, change.previousHash, change.entityType, change.entityId,
                change.kind.name.lowercase(), change.baseRevision, change.recordVersion.toJson(),
                change.occurredAtUtc, change.payloadCiphertext, change.payloadNonce, change.deviceSignature, change.hash))
            if (kind == ChangeKind.DELETE) dao.upsertTombstone(SyncTombstoneEntity(mutationId, "passkey", passkey.id,
                identity.deviceId, sequence, version.toJson(), change.occurredAtUtc, change.hash))
            dao.upsertDeviceHead(SyncDeviceHeadEntity(vaultId, identity.deviceId, sequence, change.hash))
            dao.upsertRecordState(SyncRecordStateEntity("passkey", passkey.id,
                change.baseRevision + 1L, version.toJson()))
            // As when a paired device's change includes both sides of a conflict (IncomingEntryChangeApplier).
            if (restored) dao.conflicts().filter { it.entityType == "passkey" && it.entityId == passkey.id &&
                it.resolvedAtUtc.isEmpty() && ConflictVersions.settles(version,
                    RecordVersion.parse(it.localVersionJson), RecordVersion.parse(it.remoteVersionJson)) }
                .forEach { dao.resolveConflict(it.conflictId, Instant.now().toString()) }
        }
    }
}
