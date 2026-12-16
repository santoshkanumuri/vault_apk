package com.privatevault.app.sync

import android.content.Context
import androidx.room.withTransaction
import com.privatevault.app.data.SyncDeviceHeadEntity
import com.privatevault.app.data.SyncOperationEntity
import com.privatevault.app.data.SyncRecordStateEntity
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.security.ItemUsageStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * Shares this device's uses with the sync group (protocol [ItemUsageSyncRules.FEATURE]).
 *
 * Uses wait in [ItemUsageStore]. The unlocked app writes this device's record ([flush]) on the same ticks as the
 * appearance (unlock, each sync pass, a peer's features), at most every [ItemUsageSyncRules.MIN_PUBLISH_MS] unless
 * a reset waits. Incoming records go to [apply]; a device that joins from a snapshot takes them in
 * [adoptFromSnapshot].
 */
internal object ItemUsageSync {
    private val writing = Mutex()

    /** The group for usage totals: this device and the active members. Null outside a group. */
    fun group(context: Context): ItemUsageStore.Group? {
        val mirror = LanSyncService.store(context).snapshot() ?: return null
        val active = mirror.members.filter { it.status == MemberStatus.ACTIVE.name }.mapTo(HashSet()) { it.deviceId }
        if (mirror.localDeviceId !in active || active.size < 2) return null
        return ItemUsageStore.Group(mirror.localDeviceId, active)
    }

    /** Writes this device's record when it is due and the gate is open. True when a change was written. */
    suspend fun flush(context: Context, database: VaultDatabase, identityStore: AndroidDeviceIdentityStore,
        store: LockedSyncStore, vaultKey: ByteArray): Boolean = writing.withLock {
        if (!store.itemUsageSyncOpen()) return@withLock false
        val pending = ItemUsageStore.pendingPublish(context) ?: return@withLock false
        val vaultId = store.snapshot()?.vaultId ?: return@withLock false
        if (!LocalItemUsageChangeWriter(database, identityStore).write(vaultKey, vaultId, pending.record)) return@withLock false
        ItemUsageStore.markPublished(context, pending)
        true
    }

    /**
     * Applies a verified incoming record ([record], from [change]) inside the applier's transaction. A record with a
     * newer reset makes this device forget its own uses too. Never a conflict to review, never an echo.
     */
    suspend fun apply(context: Context, database: VaultDatabase, change: SyncChangeRecord, record: ItemUsageSyncRules.Record,
        state: SyncRecordStateEntity?, localVersion: RecordVersion, relation: VersionRelation): IncomingResult {
        val stored = ItemUsageStore.peers(context)[change.deviceId]
        val outcome = ItemUsageSyncRules.decide(relation, stored?.occurredAt, stored?.let { change.deviceId },
            change.occurredAtUtc, change.deviceId)
        if (outcome == AppearanceOutcome.OBSOLETE) return IncomingResult.OBSOLETE
        database.syncDao().upsertRecordState(SyncRecordStateEntity(change.entityType, change.entityId,
            maxOf(state?.revision ?: 0L, change.baseRevision) + 1L, AppearanceSyncRules.merge(localVersion, change.recordVersion).toJson()))
        ItemUsageStore.savePeer(context, change.deviceId, record, change.occurredAtUtc)
        ItemUsageStore.adoptReset(context, record.reset)
        return IncomingResult.APPLIED
    }

    /**
     * A device that joined from a snapshot holds the group's usage records without applying them. It keeps each
     * device's newest ([ItemUsageSyncRules.currentByDevice]) and adopts the latest reset. Best effort: the next
     * record of each device corrects it.
     */
    internal fun adoptFromSnapshot(context: Context, state: SnapshotSyncState) {
        val keyring = state.keyring()
        try {
            ItemUsageSyncRules.currentByDevice(state.operations).forEach { (device, operation) ->
                runCatching {
                    val plaintext = IncomingEntryChangeApplier.decryptBytes(operation.toSyncChange(), keyring)
                    val record = try { ItemUsageSyncRules.parsePayload(plaintext.toString(Charsets.UTF_8)) } finally { plaintext.fill(0) }
                    ItemUsageStore.savePeer(context, device, record, operation.occurredAtUtc)
                    ItemUsageStore.adoptReset(context, record.reset)
                }
            }
        } finally { keyring.wipe() }
    }
}

/**
 * Writes this device's usage record as one signed upsert of ([ItemUsageSyncRules.ENTITY_TYPE], this device's ID),
 * like [LocalAppearanceChangeWriter]. The caller checks the gate first ([ItemUsageSync.flush]).
 */
internal class LocalItemUsageChangeWriter(private val database: VaultDatabase,
    private val identityStore: AndroidDeviceIdentityStore, private val clock: Clock = Clock.systemUTC()) {
    /** False, writing nothing, when this device is not an active member of an enrolled group for [vaultId]. */
    suspend fun write(vaultKey: ByteArray, vaultId: String, record: ItemUsageSyncRules.Record): Boolean {
        require(vaultKey.size == 32)
        val identity = identityStore.getOrCreate()
        val entityId = identity.deviceId
        return database.withTransaction {
            val dao = database.syncDao()
            if (database.dao().settings()?.vaultId != vaultId) return@withTransaction false
            if (dao.vaultState()?.vaultId != vaultId) return@withTransaction false
            if (dao.membership(vaultId, identity.deviceId)?.status != MemberStatus.ACTIVE.name) return@withTransaction false
            val head = dao.deviceHead(vaultId, identity.deviceId)
            val state = dao.recordState(ItemUsageSyncRules.ENTITY_TYPE, entityId)
            val current = state?.let { RecordVersion.parse(it.recordVersionJson) } ?: RecordVersion(emptyMap())
            val sequence = (head?.sequence ?: 0L) + 1L
            val version = RecordVersion(current.counters.toMutableMap().apply {
                this[identity.deviceId] = (this[identity.deviceId] ?: 0L) + 1L
            })
            val mutationId = UUID.randomUUID().toString()
            val payload = ItemUsageSyncRules.encodePayload(record)
            val sealed = try {
                SyncPayloadCrypto.sealFor(database, vaultKey, ItemUsageSyncRules.ENTITY_TYPE, vaultId, mutationId, entityId, payload)
            } finally { payload.fill(0) }
            val change = SyncChangeRecord.createSigned(vaultId, identity.deviceId, sequence,
                head?.hash ?: GENESIS_HASH, mutationId, ItemUsageSyncRules.ENTITY_TYPE, entityId,
                ChangeKind.UPSERT, state?.revision ?: 0L, version, Instant.now(clock).toString(),
                sealed.ciphertext, sealed.nonce, identityStore::sign)
            dao.insertOperation(SyncOperationEntity(change.mutationId, change.formatVersion,
                change.vaultId, change.deviceId, change.sequence, change.previousHash,
                change.entityType, change.entityId, change.kind.name.lowercase(), change.baseRevision,
                change.recordVersion.toJson(), change.occurredAtUtc, change.payloadCiphertext,
                change.payloadNonce, change.deviceSignature, change.hash))
            dao.upsertDeviceHead(SyncDeviceHeadEntity(vaultId, identity.deviceId, sequence, change.hash))
            dao.upsertRecordState(SyncRecordStateEntity(ItemUsageSyncRules.ENTITY_TYPE, entityId,
                change.baseRevision + 1L, version.toJson()))
            true
        }
    }
}
