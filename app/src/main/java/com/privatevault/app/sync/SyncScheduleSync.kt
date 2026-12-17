package com.privatevault.app.sync

import android.content.Context
import androidx.room.withTransaction
import com.privatevault.app.data.SyncDeviceHeadEntity
import com.privatevault.app.data.SyncOperationEntity
import com.privatevault.app.data.SyncRecordStateEntity
import com.privatevault.app.data.VaultDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * Protocol `sync-schedule-v1` on this phone ([SyncScheduleRules]): how often phones without Auto sync check for the
 * other devices in the background, one setting for the vault that only the managing device changes.
 *
 * Incoming changes are only stored ([IncomingEntryChangeApplier]); the value is read from the stored changes with the
 * vault key ([refresh]): after unlock, after incoming changes applied and after this phone's own write. It is kept in
 * plain preferences ([SyncWindowScheduler.rememberEvery]) because the window alarm runs while the vault is locked.
 */
internal object SyncScheduleSync {
    private val writing = Mutex()

    /**
     * The vault's schedule as this phone sees it. [every] is the value phones follow; [setAtMs] is that of the
     * managing device's change that counts, null when it has none (the value is then the one this phone last saw).
     */
    class State(val vaultId: String, val managerDeviceId: String, val every: Int, val setAtMs: Long?)

    /**
     * Reads the schedule from the stored changes and keeps it for the alarm, which is set again when the value
     * changed. Null, changing nothing, when this vault has no sync group. Decrypts with the vault key, writes
     * preferences at once and reads the sync store: call it off the main thread.
     */
    suspend fun refresh(context: Context, database: VaultDatabase, vaultKey: ByteArray): State? {
        val state = read(context, database, vaultKey) ?: return null
        SyncWindowScheduler.rememberEvery(context.applicationContext, state.vaultId, state.every)
        return state
    }

    private suspend fun read(context: Context, database: VaultDatabase, vaultKey: ByteArray): State? {
        val syncDao = database.syncDao()
        val vaultId = database.dao().settings()?.vaultId ?: return null
        val events = syncDao.membershipEvents(vaultId).map { it.toEvent() }
        if (events.isEmpty()) return null
        val membership = SyncMembershipManager.verify(events)
        val operations = syncDao.operationsForEntity(SyncScheduleRules.ENTITY_TYPE, vaultId).filter {
            it.vaultId == vaultId && it.deviceId == membership.managerDeviceId
        }
        val candidates = mutableListOf<SyncScheduleRules.Candidate>()
        if (operations.isNotEmpty()) {
            val keyring = database.syncKeyring(vaultKey)
            try {
                operations.forEach { operation ->
                    // A change of an epoch whose key this phone lacks stays unread until the key arrives.
                    val plaintext = runCatching { SyncPayloadCrypto.decrypt(operation.toSyncChange(), keyring) }.getOrNull()
                        ?: return@forEach
                    // An invalid change was stored all the same (IncomingEntryChangeApplier): it is ignored here.
                    val schedule = try {
                        SyncScheduleRules.read(vaultId, operation.entityId, operation.kind == "upsert", plaintext)
                    } finally { plaintext.fill(0) }
                    if (schedule != null) candidates += SyncScheduleRules.Candidate(operation.deviceId, operation.hash, schedule)
                }
            } finally { keyring.wipe() }
        }
        val current = SyncScheduleRules.current(candidates, membership.managerDeviceId)
        val every = SyncScheduleRules.currentEvery(candidates, membership.managerDeviceId,
            SyncWindowScheduler.lastSeenEvery(context, vaultId))
        return State(vaultId, membership.managerDeviceId, every, current?.schedule?.setAtMs)
    }

    /**
     * Writes [every] as the vault's schedule: one signed upsert of ([SyncScheduleRules.ENTITY_TYPE], the vault ID) in
     * this phone's chain. Only the managing device writes one, only while it has at least one other active member (as
     * on Windows: a lone device writes nothing, so a device on an older build paired later never gets the change in
     * its pairing snapshot), and only when every other active member announced the feature (an older build would hold
     * the change back). Writes the same value again too: a new managing device confirms the value it inherited. Then
     * reads the value again ([refresh]). The caller publishes it.
     */
    suspend fun write(context: Context, database: VaultDatabase, identityStore: AndroidDeviceIdentityStore,
        store: LockedSyncStore, vaultKey: ByteArray, every: Int, clock: Clock = Clock.systemUTC()): State? = writing.withLock {
        require(vaultKey.size == 32)
        require(every in SyncWindows.EVERY_CHOICES) { "Choose 15 minutes, 30 minutes or 1 hour" }
        val waiting = requireNotNull(store.devicesWithoutSyncSchedule()) { "This phone isn't in a sync group" }
        require(waiting.isEmpty()) { "Update Nuvori on ${waiting.joinToString()} first" }
        val before = read(context, database, vaultKey)
        val identity = identityStore.getOrCreate()
        val type = SyncScheduleRules.ENTITY_TYPE
        database.withTransaction {
            val vaultId = requireNotNull(database.dao().settings()).vaultId
            val dao = database.syncDao()
            requireNotNull(dao.vaultState()) { "This vault has no sync group" }
            database.requireLocalSyncAuthor(vaultId, identity.deviceId)
            val membership = SyncMembershipManager.verify(dao.membershipEvents(vaultId).map { it.toEvent() })
            require(membership.managerDeviceId == identity.deviceId) { "Only the managing device changes how often devices check" }
            require(SyncScheduleRules.hasOtherActive(membership.members.filter { it.status == MemberStatus.ACTIVE.name }
                .map { it.deviceId }, identity.deviceId)) { "Pair another device first" }
            // Later than this phone's current change even when its clock went back, so the new choice counts.
            val previousSetAt = before?.takeIf { it.vaultId == vaultId && it.managerDeviceId == identity.deviceId }?.setAtMs
            val schedule = SyncScheduleRules.Schedule(every, SyncScheduleRules.nextSetAt(clock.millis(), previousSetAt))
            val head = dao.deviceHead(vaultId, identity.deviceId)
            val state = dao.recordState(type, vaultId)
            val current = state?.let { RecordVersion.parse(it.recordVersionJson) } ?: RecordVersion(emptyMap())
            val sequence = (head?.sequence ?: 0L) + 1L
            val version = RecordVersion(current.counters.toMutableMap().apply {
                this[identity.deviceId] = (this[identity.deviceId] ?: 0L) + 1L
            })
            val mutationId = UUID.randomUUID().toString()
            val payload = SyncScheduleRules.encodePayload(schedule)
            val sealed = try {
                SyncPayloadCrypto.sealFor(database, vaultKey, type, vaultId, mutationId, vaultId, payload)
            } finally { payload.fill(0) }
            val change = SyncChangeRecord.createSigned(vaultId, identity.deviceId, sequence,
                head?.hash ?: GENESIS_HASH, mutationId, type, vaultId,
                ChangeKind.UPSERT, state?.revision ?: 0L, version, Instant.now(clock).toString(),
                sealed.ciphertext, sealed.nonce, identityStore::sign)
            dao.insertOperation(SyncOperationEntity(change.mutationId, change.formatVersion,
                change.vaultId, change.deviceId, change.sequence, change.previousHash,
                change.entityType, change.entityId, change.kind.name.lowercase(), change.baseRevision,
                change.recordVersion.toJson(), change.occurredAtUtc, change.payloadCiphertext,
                change.payloadNonce, change.deviceSignature, change.hash))
            dao.upsertDeviceHead(SyncDeviceHeadEntity(vaultId, identity.deviceId, sequence, change.hash))
            dao.upsertRecordState(SyncRecordStateEntity(type, vaultId, change.baseRevision + 1L, version.toJson()))
        }
        refresh(context, database, vaultKey)
    }
}
