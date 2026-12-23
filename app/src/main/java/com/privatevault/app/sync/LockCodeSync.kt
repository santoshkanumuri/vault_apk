package com.privatevault.app.sync

import android.content.Context
import androidx.room.withTransaction
import com.privatevault.app.data.SyncRecordStateEntity
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.lock.LockCodeStore
import com.privatevault.app.lock.LockState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.time.Clock

/**
 * Protocol `lock-code-v1` on this phone ([LockCodeRules]). Incoming changes are only stored ([IncomingEntryChangeApplier]);
 * the record is read from them with the vault key after unlock, after incoming changes applied and after this phone's
 * own write. The one that counts is also kept outside the group ([LockCodeStore]), so it outlives the group.
 */
internal object LockCodeSync {
    private val writing = Mutex()

    /**
     * What this phone knows of the lock code. [manages]: this phone sets it, because it manages the group or is alone.
     * [current]: the managing device's change that counts. [kept]: the record kept here.
     */
    class Read(val managerDeviceId: String?, val manages: Boolean, val transferPending: Boolean, val others: Int,
        val current: LockCodeRecord?, val kept: LockCodeRecord?) {
        /** The record this phone goes by; null when no code is known here. */
        val record: LockCodeRecord? = LockCodeRules.effective(current, kept, manages)
        /** [refresh] signed the kept record just now. */
        var signed = false
            internal set
        val state: LockState get() = LockCodeRules.state(record)
    }

    fun store(context: Context) = LockCodeStore(context.applicationContext.noBackupFilesDir)

    /** Reads the record without changing anything. Decrypts with the vault key: call it off the main thread. */
    suspend fun read(context: Context, database: VaultDatabase, vaultKey: ByteArray): Read {
        val kept = store(context).read(vaultKey)
        val syncDao = database.syncDao()
        val vaultId = database.dao().settings()?.vaultId.orEmpty()
        val events = syncDao.membershipEvents(vaultId).map { it.toEvent() }
        // No group yet: this phone is on its own.
        if (events.isEmpty()) return Read(null, manages = true, transferPending = false, others = 0, current = null, kept = kept)
        val membership = SyncMembershipManager.verify(events)
        val self = AndroidDeviceIdentityStore(context).getOrCreate().deviceId
        val active = membership.members.filter { it.status == MemberStatus.ACTIVE.name }.map { it.deviceId }
        val operations = syncDao.operationsForEntity(LockCodeRules.ENTITY_TYPE, vaultId).filter {
            it.vaultId == vaultId && it.deviceId == membership.managerDeviceId
        }
        val candidates = mutableListOf<LockCodeRules.Candidate>()
        if (operations.isNotEmpty()) {
            val keyring = database.syncKeyring(vaultKey)
            try {
                operations.forEach { operation ->
                    // A change of an epoch whose key this phone lacks stays unread until the key arrives.
                    val plaintext = runCatching { SyncPayloadCrypto.decrypt(operation.toSyncChange(), keyring) }.getOrNull()
                        ?: return@forEach
                    // An invalid change was stored all the same (IncomingEntryChangeApplier): it is ignored here.
                    val record = try { LockCodeRules.read(vaultId, operation.entityId, operation.kind == "upsert", plaintext) }
                        finally { plaintext.fill(0) }
                    if (record != null) candidates += LockCodeRules.Candidate(operation.deviceId, operation.hash, record)
                }
            } finally { keyring.wipe() }
        }
        return Read(membership.managerDeviceId, membership.managerDeviceId == self && self in active,
            membership.pendingTransferDeviceId != null, active.count { it != self },
            LockCodeRules.current(candidates, membership.managerDeviceId)?.record, kept)
    }

    /**
     * [read], then keeps what counts now, and signs the kept record when this phone manages a group that doesn't have it
     * from this phone yet ([LockCodeRules.inherits]): after it took over from a lost device or was handed the role, or
     * once a device paired. The caller publishes what this signed.
     */
    suspend fun refresh(context: Context, database: VaultDatabase, store: LockedSyncStore, vaultKey: ByteArray): Read = writing.withLock {
        var read = read(context, database, vaultKey)
        var signed = false
        val kept = read.kept
        if (kept != null && read.manages && read.others > 0 && LockCodeRules.inherits(read.manages, read.transferPending, read.others,
                store.devicesWithoutLockCode()?.isEmpty() == true, read.current, kept)) {
            // Not signed now: the kept record still counts here, and the next refresh tries again.
            try {
                write(context, database, vaultKey, kept)
                read = read(context, database, vaultKey)
                signed = true
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { }
        }
        val current = read.current
        if (current != null && read.record == current && current != read.kept) {
            // Not saved: the group's change still counts, and the next refresh tries again.
            if (runCatching { store(context).write(current, vaultKey) }.isSuccess)
                read = Read(read.managerDeviceId, read.manages, read.transferPending, read.others, current, current)
        }
        read.also { it.signed = signed }
    }

    /**
     * Sets the record that [change] makes from the one known here and the time of the choice. Only the managing device,
     * or a device on its own, which only keeps it: a device paired later gets it then ([refresh]). In a group it waits
     * until every other device announced the feature. The caller checked the master password, and publishes.
     */
    suspend fun set(context: Context, database: VaultDatabase, store: LockedSyncStore, vaultKey: ByteArray,
        clock: Clock = Clock.systemUTC(), change: (known: LockCodeRecord?, setAtMs: Long) -> LockCodeRecord): Read = writing.withLock {
        val before = read(context, database, vaultKey)
        require(before.manages) { "Only the managing device changes the lock code." }
        require(!before.transferPending) { "Finish or cancel the managing-role transfer first." }
        if (before.others > 0) LockCodeRules.waitingLine(requireNotNull(store.devicesWithoutLockCode()) {
            "Sync once with your other devices, then try again."
        })?.let { throw IllegalArgumentException(it) }
        val record = change(before.record, LockCodeRules.nextSetAt(clock.millis(), before.current, before.kept))
        repeat(TRIES) { attempt ->
            if (before.others > 0 || attempt > 0) {
                write(context, database, vaultKey, record)
                runCatching { store(context).write(record, vaultKey) }
            } else store(context).write(record, vaultKey)
            // Never say "changed" while an earlier record still counts. That happens when a former managing device left one
            // with the latest possible time: both times are the same then and the change's hash decides, so another try has
            // another hash.
            val now = read(context, database, vaultKey)
            if (now.record == record) return@withLock now
        }
        throw IllegalStateException("The lock code couldn't be changed. Try again.")
    }

    /** How often [set] writes a record that doesn't count yet. One alone wins half the time against another one. */
    private const val TRIES = 12

    /** One signed upsert of ([LockCodeRules.ENTITY_TYPE], the vault ID) in this phone's chain, in one transaction. */
    private suspend fun write(context: Context, database: VaultDatabase, vaultKey: ByteArray, record: LockCodeRecord) {
        require(vaultKey.size == 32)
        val identityStore = AndroidDeviceIdentityStore(context)
        val identity = identityStore.getOrCreate()
        database.withTransaction {
            val vaultId = requireNotNull(database.dao().settings()).vaultId
            val dao = database.syncDao()
            requireNotNull(dao.vaultState()) { "This vault has no sync group" }
            database.requireLocalSyncAuthor(vaultId, identity.deviceId)
            val membership = SyncMembershipManager.verify(dao.membershipEvents(vaultId).map { it.toEvent() })
            require(membership.managerDeviceId == identity.deviceId && membership.pendingTransferDeviceId == null) {
                "Only the managing device changes the lock code."
            }
            val state = dao.recordState(LockCodeRules.ENTITY_TYPE, vaultId)
            val counters = state?.let { RecordVersion.parse(it.recordVersionJson).counters }.orEmpty()
            val version = RecordVersion(counters + (identity.deviceId to (counters[identity.deviceId] ?: 0L) + 1L))
            val keyring = database.syncKeyring(vaultKey)
            try {
                SyncPayloadCrypto.signAndStore(database, identityStore, vaultId, keyring.writing(), LockCodeRules.ENTITY_TYPE,
                    vaultId, ChangeKind.UPSERT, JSONObject().put("lockCode", JSONObject(record.toJson().toString())), version,
                    state?.revision ?: 0L)
            } finally { keyring.wipe() }
            dao.upsertRecordState(SyncRecordStateEntity(LockCodeRules.ENTITY_TYPE, vaultId, (state?.revision ?: 0L) + 1L, version.toJson()))
        }
    }
}
