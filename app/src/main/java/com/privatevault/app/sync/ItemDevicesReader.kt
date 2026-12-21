package com.privatevault.app.sync

import androidx.room.withTransaction
import com.privatevault.app.data.SyncOperationEntity
import com.privatevault.app.data.VaultDatabase
import java.time.Instant

/**
 * Reads what "On your devices" needs ([ItemDevicesRules]) from what sync already stores: the item's
 * record state and held changes, the group's members, and each active peer's verified progress
 * ([TransportMirror.peerProgress], from a Wi-Fi exchange or a signed Google Drive report). Nothing is
 * written or sent.
 */
internal object ItemDevicesReader {
    private const val ENTITY_TYPE = "entry"

    /** A held change without its payload; null when its version can't be read (it then explains nothing). */
    fun held(operation: SyncOperationEntity): ItemDevicesRules.Held? {
        val counters = runCatching { RecordVersion.parse(operation.recordVersionJson).counters }.getOrNull() ?: return null
        val at = runCatching { Instant.parse(operation.occurredAtUtc).toEpochMilli() }.getOrDefault(0L)
        return ItemDevicesRules.Held(operation.deviceId, operation.sequence, operation.kind == "delete", counters, at)
    }

    /** Null outside a sync group, before the sync mirror matches this vault, or when nothing explains the item's state. */
    suspend fun read(database: VaultDatabase, mirror: TransportMirror?, entryId: String, unnamed: String): ItemDevicesRules.Result? {
        if (mirror == null) return null
        return database.withTransaction {
            val vaultId = database.dao().settings()?.vaultId.orEmpty()
            if (vaultId.isBlank() || mirror.vaultId != vaultId) return@withTransaction null
            val dao = database.syncDao()
            val members = dao.memberships(vaultId).map {
                ItemDevicesRules.Member(it.deviceId, it.displayName.ifBlank { unnamed }, it.status == MemberStatus.ACTIVE.name)
            }
            val active = members.filter { it.active }.mapTo(hashSetOf()) { it.deviceId }
            val state = dao.recordState(ENTITY_TYPE, entryId)?.let {
                runCatching { RecordVersion.parse(it.recordVersionJson).counters }.getOrNull()
            }
            val changes = dao.operationsForEntity(ENTITY_TYPE, entryId).filter { it.vaultId == vaultId }.mapNotNull(::held)
            // Only active members' verified reports count (a removed device may report anything).
            val applied = mirror.peerProgress.filterKeys { it in active }
                .mapValues { (_, progress) -> progress.applied.mapValues { it.value.sequence } }
            ItemDevicesRules.result(mirror.localDeviceId, members, state, changes, applied)
        }
    }
}
