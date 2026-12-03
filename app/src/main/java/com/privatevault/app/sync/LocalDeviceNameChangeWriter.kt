package com.privatevault.app.sync

import androidx.room.withTransaction
import com.privatevault.app.data.SyncDeviceHeadEntity
import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.data.SyncOperationEntity
import com.privatevault.app.data.SyncRecordStateEntity
import com.privatevault.app.data.VaultDatabase
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

/**
 * This device's `device_name` change: its name, and its Google Drive account claim (shared spec
 * drive-account 3.1). Every write carries the claim ([DriveAccountRules.deviceNamePayload]), so a rename
 * never erases it. Readers take only `name`, and every released build ignores the extra key.
 */
internal class LocalDeviceNameChangeWriter(private val database: VaultDatabase,
    private val identityStore: AndroidDeviceIdentityStore) {
    /** Renames this device. [driveAccount] is this device's current claim ([DriveAccountClaims.desired]). */
    suspend fun save(name: String, vaultKey: ByteArray, driveAccount: DriveClaim.Known) {
        require(DriveAccountRules.validDeviceName(name)) { "Enter a device name of up to 40 characters" }
        require(vaultKey.size == 32)
        val identity = identityStore.getOrCreate()
        database.withTransaction {
            val vaultId = requireNotNull(database.dao().settings()).vaultId
            database.requireLocalSyncAuthor(vaultId, identity.deviceId)
            val member = requireNotNull(database.syncDao().membership(vaultId, identity.deviceId))
            require(member.status == MemberStatus.ACTIVE.name)
            // Nothing to write only when neither the name nor the claim changes.
            val payload = DriveAccountRules.renamePayload(member.displayName, name,
                DriveAccountClaims.published(database, vaultKey, vaultId, identity.deviceId), driveAccount)
                ?: return@withTransaction
            write(vaultId, identity.deviceId, member, name, payload, driveAccount, vaultKey)
        }
    }

    /**
     * Publishes [driveAccount] under this device's current name when its newest `device_name` change says
     * something else (spec 3.5). Only while this device is an active member of a group with another
     * active member. True when a change was written; the caller then publishes it.
     */
    suspend fun publishClaim(driveAccount: DriveClaim.Known, vaultKey: ByteArray): Boolean {
        require(vaultKey.size == 32)
        val identity = identityStore.getOrCreate()
        return database.withTransaction {
            val vaultId = database.dao().settings()?.vaultId ?: return@withTransaction false
            val dao = database.syncDao()
            if (dao.vaultState()?.vaultId != vaultId) return@withTransaction false
            val member = dao.membership(vaultId, identity.deviceId) ?: return@withTransaction false
            if (member.status != MemberStatus.ACTIVE.name || dao.activeMembershipCount(vaultId) < 2) return@withTransaction false
            val payload = DriveAccountRules.publishPayload(member.displayName,
                DriveAccountClaims.published(database, vaultKey, vaultId, identity.deviceId), driveAccount)
                ?: return@withTransaction false
            write(vaultId, identity.deviceId, member, member.displayName, payload, driveAccount, vaultKey)
            true
        }
    }

    /** One signed change in this device's chain; the caller holds the transaction. */
    private suspend fun write(vaultId: String, deviceId: String, member: SyncMembershipEntity, name: String,
        body: JSONObject, driveAccount: DriveClaim.Known, vaultKey: ByteArray) {
        val dao = database.syncDao()
        val head = dao.deviceHead(vaultId, deviceId)
        val state = dao.recordState("device_name", deviceId)
        val current = state?.let { RecordVersion.parse(it.recordVersionJson) }
            ?: RecordVersion(emptyMap())
        val sequence = (head?.sequence ?: 0L) + 1L
        val version = RecordVersion(current.counters.toMutableMap().apply {
            this[deviceId] = (this[deviceId] ?: 0L) + 1L
        })
        val mutationId = UUID.randomUUID().toString()
        val payload = body.toString().toByteArray(Charsets.UTF_8)
        val sealed = try {
            SyncPayloadCrypto.sealFor(database, vaultKey, "device_name", vaultId, mutationId, deviceId, payload)
        } finally { payload.fill(0) }
        val change = SyncChangeRecord.createSigned(vaultId, deviceId, sequence,
            head?.hash ?: GENESIS_HASH, mutationId, "device_name", deviceId,
            ChangeKind.UPSERT, state?.revision ?: 0L, version, Instant.now().toString(),
            sealed.ciphertext, sealed.nonce, identityStore::sign)
        if (member.displayName != name) dao.upsertMembership(member.copy(displayName = name))
        dao.insertOperation(SyncOperationEntity(change.mutationId, change.formatVersion,
            change.vaultId, change.deviceId, change.sequence, change.previousHash,
            change.entityType, change.entityId, change.kind.name.lowercase(), change.baseRevision,
            change.recordVersion.toJson(), change.occurredAtUtc, change.payloadCiphertext,
            change.payloadNonce, change.deviceSignature, change.hash))
        dao.upsertDeviceHead(SyncDeviceHeadEntity(vaultId, deviceId, sequence, change.hash))
        dao.upsertRecordState(SyncRecordStateEntity("device_name", deviceId,
            change.baseRevision + 1L, version.toJson()))
        DriveAccountClaims.wrote(change.hash, driveAccount)
    }
}
