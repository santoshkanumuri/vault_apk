package com.privatevault.app.sync

import com.privatevault.app.data.VaultDatabase

/**
 * The Google Drive account claims of this vault's sync group (shared spec drive-account), read from
 * each active member's newest `device_name` change, and this device's own claim published when it
 * changed. Other devices' claims are never stored apart from those changes. Nothing here logs.
 */
internal object DriveAccountClaims {
    private const val DEVICE_NAME = "device_name"
    /** The newest change this app run wrote, so a claim it can't read back never writes again and again. */
    @Volatile private var lastWritten: Pair<String, DriveClaim.Known>? = null

    internal fun wrote(hash: String, claim: DriveClaim.Known) { lastWritten = hash to claim }

    /** This device's claim from its live Google Drive connection (spec 3.5). */
    fun desired(store: LockedSyncStore): DriveClaim.Known {
        val state = runCatching { store.cloudState() }.getOrDefault(CloudSyncState())
        return DriveAccountRules.desired(state.enabled, state.account, state.accountId, state.connectedAt)
    }

    /** The claim in [deviceId]'s newest `device_name` change (highest sequence), or [DriveClaim.Absent]. */
    suspend fun published(database: VaultDatabase, vaultKey: ByteArray, vaultId: String, deviceId: String): DriveClaim {
        val newest = newest(database, vaultId, deviceId) ?: return DriveClaim.Absent
        lastWritten?.takeIf { it.first == newest.hash }?.let { return it.second }
        val keyring = database.syncKeyring(vaultKey)
        return try { claimOf(newest, keyring) } finally { keyring.wipe() }
    }

    private suspend fun newest(database: VaultDatabase, vaultId: String, deviceId: String) =
        database.syncDao().operationsForEntity(DEVICE_NAME, deviceId)
            .filter { it.vaultId == vaultId && it.deviceId == deviceId && it.kind == "upsert" }
            .maxByOrNull { it.sequence }

    /** A change that can't be opened (for example a key this device lacks) or read counts as absent. */
    private fun claimOf(operation: com.privatevault.app.data.SyncOperationEntity, keyring: SyncKeyring): DriveClaim =
        runCatching {
            val plaintext = SyncPayloadCrypto.decrypt(operation.toSyncChange(), keyring)
            try { DriveAccountRules.claimOfText(plaintext.toString(Charsets.UTF_8)) } finally { plaintext.fill(0) }
        }.getOrDefault(DriveClaim.Absent)

    /** Writes this device's claim when it changed. True when a change was written; the caller publishes it. */
    suspend fun publishIfChanged(database: VaultDatabase, identityStore: AndroidDeviceIdentityStore,
        store: LockedSyncStore, vaultKey: ByteArray): Boolean =
        LocalDeviceNameChangeWriter(database, identityStore).publishClaim(desired(store), vaultKey)

    /**
     * What this device's Google Drive card shows (spec 4, 5), with this device's live connection in place
     * of its published claim. Null when this device isn't in a group with another active device.
     */
    suspend fun view(database: VaultDatabase, identityStore: AndroidDeviceIdentityStore, store: LockedSyncStore,
        vaultKey: ByteArray): DriveAccountView? {
        val vaultId = database.dao().settings()?.vaultId ?: return null
        val syncDao = database.syncDao()
        if (syncDao.vaultState()?.vaultId != vaultId) return null
        val events = syncDao.membershipEvents(vaultId)
        if (events.isEmpty()) return null
        val manager = SyncMembershipManager.verify(events.map { it.toEvent() }).managerDeviceId
        val self = identityStore.getOrCreate().deviceId
        val active = syncDao.memberships(vaultId).filter { it.status == MemberStatus.ACTIVE.name }
        if (active.none { it.deviceId == self } || active.size < 2) return null
        val connected = runCatching { store.cloudState().enabled }.getOrDefault(false)
        val own = desired(store)
        val keyring = database.syncKeyring(vaultKey)
        val members = try {
            active.map { member ->
                DriveMember(member.deviceId, member.displayName,
                    if (member.deviceId == self) own
                    else newest(database, vaultId, member.deviceId)?.let { claimOf(it, keyring) } ?: DriveClaim.Absent)
            }
        } finally { keyring.wipe() }
        return DriveAccountRules.view(self, manager, members, connected)
    }
}
