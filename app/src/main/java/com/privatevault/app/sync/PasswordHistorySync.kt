package com.privatevault.app.sync

import androidx.room.withTransaction
import com.privatevault.app.data.SyncDeviceHeadEntity
import com.privatevault.app.data.SyncOperationEntity
import com.privatevault.app.data.SyncRecordStateEntity
import com.privatevault.app.data.VaultDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.util.Base64
import java.util.UUID

/**
 * Previous passwords of logins on this phone (protocol [SyncFeatures.PASSWORD_HISTORY], rules in
 * [PasswordHistorySyncRules]).
 *
 * This phone keeps each login's list in `password_history` and the time of its last clear in `password_history_sync`,
 * with a flag for a list that changed here and waits to be written. A received value is merged in ([apply]) and never
 * sent back. [flush] writes what waits while every other active member announced the feature: at unlock, when a sync
 * pass starts and after a local change.
 */
internal object PasswordHistorySync {
    private const val FLUSH_LIMIT = 50
    private val writing = Mutex()

    /** This phone's value of one login: its last clear and its list, normalized. */
    suspend fun local(database: VaultDatabase, entryId: String): PasswordHistorySyncRules.History {
        val dao = database.dao()
        return PasswordHistorySyncRules.normalize(dao.passwordHistorySync(entryId)?.clearedAt ?: 0L,
            dao.passwordHistory(entryId).map { PasswordHistorySyncRules.Previous(it.password, it.replacedAt) })
    }

    /** Stores [history] as this phone's value of [entryId]. [dirty]: whether it waits to be written; null keeps the flag. */
    suspend fun store(database: VaultDatabase, entryId: String, history: PasswordHistorySyncRules.History, dirty: Boolean?) {
        database.dao().storePasswordHistory(entryId, history.clearedAt,
            history.passwords.map { it.password to it.replacedAt }, dirty)
    }

    /**
     * Applies one verified upsert inside the applier's transaction ([IncomingEntryChangeApplier]). Never a conflict to
     * review: a change this phone already holds is obsolete; any other merges into the record version and into this
     * phone's list. A list that waits to be written keeps waiting; a merged one is not written back.
     */
    suspend fun apply(database: VaultDatabase, change: SyncChangeRecord, entryId: String,
        incoming: PasswordHistorySyncRules.History, state: SyncRecordStateEntity?, localVersion: RecordVersion,
        relation: VersionRelation): IncomingResult {
        if (state != null && relation in setOf(VersionRelation.BEFORE, VersionRelation.EQUAL)) return IncomingResult.OBSOLETE
        val merged = PasswordHistorySyncRules.mergeVersions(localVersion, change.recordVersion)
        database.syncDao().upsertRecordState(SyncRecordStateEntity(change.entityType, change.entityId,
            maxOf(state?.revision ?: 0L, change.baseRevision) + 1L, merged.toJson()))
        store(database, entryId, PasswordHistorySyncRules.merge(local(database, entryId), incoming), dirty = null)
        return IncomingResult.APPLIED
    }

    /**
     * A device that joined from a snapshot holds the group's previous-password changes without applying them. It
     * merges what each login settles on ([PasswordHistorySyncRules.current]) into its own lists. A list that then
     * differs from the group's waits to be written, so the group gets what only this phone held. Best effort.
     */
    suspend fun adoptFromSnapshot(database: VaultDatabase, state: SnapshotSyncState) {
        val keyring = state.keyring()
        val contentKey = Base64.getUrlDecoder().decode(state.contentKey)
        try {
            val choices = PasswordHistorySyncRules.current(state.operations) { operation ->
                val plaintext = IncomingEntryChangeApplier.decryptBytes(operation.toSyncChange(), keyring)
                try { PasswordHistorySyncRules.parsePayload(plaintext.toString(Charsets.UTF_8), operation.entityId, contentKey) }
                finally { plaintext.fill(0) }
            }
            database.withTransaction {
                val dao = database.dao()
                dao.insertMissingPasswordHistorySync()
                dao.markAllPasswordHistoriesChanged()
                choices.forEach { choice ->
                    val group = PasswordHistorySyncRules.normalize(choice.history.clearedAt, choice.history.passwords)
                    val merged = PasswordHistorySyncRules.merge(local(database, choice.entryId), group)
                    store(database, choice.entryId, merged, dirty = merged != group)
                }
            }
        } finally { contentKey.fill(0); keyring.wipe() }
    }

    /**
     * Writes the lists that changed on this phone, while the gate is open ([LockedSyncStore.passwordHistorySyncOpen]).
     * True when it wrote one; the caller publishes them. Outside a sync group nothing is written and the lists wait.
     */
    suspend fun flush(database: VaultDatabase, identityStore: AndroidDeviceIdentityStore, store: LockedSyncStore,
        vaultKey: ByteArray, clock: Clock = Clock.systemUTC()): Boolean = writing.withLock {
        if (database.dao().changedPasswordHistories(1).isEmpty() || !store.passwordHistorySyncOpen()) return@withLock false
        val identity = identityStore.getOrCreate()
        database.withTransaction {
            val vaultId = database.dao().settings()?.vaultId.orEmpty()
            if (database.syncDao().vaultState()?.vaultId != vaultId) return@withTransaction false
            database.requireLocalSyncAuthor(vaultId, identity.deviceId)
            val contentKey = database.syncContentKey(vaultKey)
            try {
                var written = false
                database.dao().changedPasswordHistories(FLUSH_LIMIT).forEach { row ->
                    written = write(database, identityStore, identity, vaultId, vaultKey, contentKey, row.entryId,
                        Instant.now(clock).toString()) || written
                    database.dao().passwordHistoryWritten(row.entryId)
                }
                written
            } finally { contentKey.fill(0) }
        }
    }

    /**
     * Signs an upsert of this phone's list of [entryId] as this device's next link, with the version of the record
     * state plus one for this device. False when there is nothing to write: an id other devices refuse, or an empty
     * list that the group never held.
     */
    private suspend fun write(database: VaultDatabase, identityStore: AndroidDeviceIdentityStore, identity: DeviceIdentity,
        vaultId: String, vaultKey: ByteArray, contentKey: ByteArray, entryId: String, occurredAt: String): Boolean {
        if (!PasswordHistorySyncRules.validEntryId(entryId)) return false
        val syncDao = database.syncDao()
        val type = PasswordHistorySyncRules.ENTITY_TYPE
        val entityId = PasswordHistorySyncRules.entityId(contentKey, entryId)
        val state = syncDao.recordState(type, entityId)
        val history = local(database, entryId)
        if (state == null && history.clearedAt == 0L && history.passwords.isEmpty()) return false
        val head = syncDao.deviceHead(vaultId, identity.deviceId)
        val sequence = (head?.sequence ?: 0L) + 1L
        val counters = state?.let { RecordVersion.parse(it.recordVersionJson).counters } ?: emptyMap()
        val version = RecordVersion(counters.toMutableMap().apply {
            this[identity.deviceId] = (this[identity.deviceId] ?: 0L) + 1L
        })
        val revision = state?.revision ?: 0L
        val mutationId = UUID.randomUUID().toString()
        val payload = PasswordHistorySyncRules.payload(entryId, history)
        // The entity ID stays the epoch-1 HMAC; the payload uses the newest content key.
        val sealed = try { SyncPayloadCrypto.sealFor(database, vaultKey, type, vaultId, mutationId, entityId, payload) }
        finally { payload.fill(0) }
        val change = SyncChangeRecord.createSigned(vaultId, identity.deviceId, sequence, head?.hash ?: GENESIS_HASH,
            mutationId, type, entityId, ChangeKind.UPSERT, revision, version, occurredAt,
            sealed.ciphertext, sealed.nonce, identityStore::sign)
        syncDao.insertOperation(SyncOperationEntity(change.mutationId, change.formatVersion, change.vaultId, change.deviceId,
            change.sequence, change.previousHash, change.entityType, change.entityId, change.kind.name.lowercase(),
            change.baseRevision, change.recordVersion.toJson(), change.occurredAtUtc, change.payloadCiphertext,
            change.payloadNonce, change.deviceSignature, change.hash))
        syncDao.upsertDeviceHead(SyncDeviceHeadEntity(vaultId, identity.deviceId, sequence, change.hash))
        syncDao.upsertRecordState(SyncRecordStateEntity(type, entityId, revision + 1L, version.toJson()))
        return true
    }
}
