package com.privatevault.app

import com.privatevault.app.sync.markManagerLost
import com.privatevault.app.sync.clearManagerLost
import com.privatevault.app.sync.startGroupAfterLostManager
import com.privatevault.app.sync.startOwnGroupAfterRecoveryKit
import com.privatevault.app.sync.removeOnlyPairedDevice
import com.privatevault.app.sync.leaveSyncGroup
import com.privatevault.app.sync.leaveRemovedSyncGroup
import com.privatevault.app.sync.prepareLeaveNotice
import com.privatevault.app.sync.reconcileDeviceIdentity
import com.privatevault.app.sync.removeSyncMember
import com.privatevault.app.sync.offerAuthorityTransfer
import com.privatevault.app.sync.acceptAuthorityTransfer
import com.privatevault.app.sync.completeAuthorityTransfer
import com.privatevault.app.sync.cancelAuthorityTransfer

import androidx.room.withTransaction
import com.privatevault.app.sync.captureEntryUpserts

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.privatevault.app.backup.VaultBackupManager
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.LoginImportAction
import com.privatevault.app.data.LoginImportMatch
import com.privatevault.app.data.LoginImportRequest
import com.privatevault.app.data.importLoginsWithExtras
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.data.VaultPhoto
import com.privatevault.app.lock.hasLockMark
import com.privatevault.app.security.EncryptedPhotoStore
import com.privatevault.app.security.BiometricGate
import com.privatevault.app.security.VaultKeyManager
import com.privatevault.app.security.PasswordColumnMapping
import com.privatevault.app.security.PasswordColumnMappingRequired
import com.privatevault.app.security.PasswordColumnPreview
import com.privatevault.app.security.toSavedCard
import com.privatevault.app.security.toSavedCode
import com.privatevault.app.security.toVaultEntry
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.crypto.Cipher
import java.util.UUID

enum class LockReason { STARTUP, BACKGROUND, INACTIVITY, SCREEN_OFF, MANUAL, RESTORED }

data class AuthorityTransferState(val targetDeviceId: String, val accepted: Boolean)

/** The managing device changed the shared master password and this phone hasn't switched yet ([com.privatevault.app.sync.MasterPasswordSync]). */
data class MasterPasswordSwitchState(val managerName: String, val epoch: Long)

/**
 * How often phones without Auto sync check in the background, one setting for the vault
 * ([com.privatevault.app.sync.SyncScheduleSync]): every [every] 15-minute windows. [waitingOn] names the other devices
 * that need a Nuvori update before the managing device can change it.
 */
/**
 * The vault's background Wi-Fi schedule as this phone shows it. [managerChose]: the current managing device has a choice
 * of its own stored here; false while [every] is only the value last seen (after a transfer of the managing role).
 */
data class SyncScheduleState(val every: Int, val waitingOn: List<String>, val managerChose: Boolean = true)

internal data class DraftPhoto(val id: String, val encryptedFileName: String, val encryptedThumbnailFileName: String)

sealed interface VaultStatus {
    data object NeedsSetup : VaultStatus
    data class Locked(val reason: LockReason, val canUseBiometric: Boolean) : VaultStatus
    data object Unlocked : VaultStatus
}

enum class PasswordImportStatus { NEW, ALREADY_SAVED, PASSWORD_DIFFERS, AMBIGUOUS }

enum class PasswordImportFilter(val label: String) {
    ALL("All"),
    NEW("New"),
    ALREADY_SAVED("Already saved"),
    NEEDS_DECISION("Needs decision")
}

internal fun PasswordImportFilter.matches(status: PasswordImportStatus): Boolean = when (this) {
    PasswordImportFilter.ALL -> true
    PasswordImportFilter.NEW -> status == PasswordImportStatus.NEW
    PasswordImportFilter.ALREADY_SAVED -> status == PasswordImportStatus.ALREADY_SAVED
    PasswordImportFilter.NEEDS_DECISION -> status == PasswordImportStatus.PASSWORD_DIFFERS || status == PasswordImportStatus.AMBIGUOUS
}

enum class PasswordImportDecision { KEEP_SAVED, USE_IMPORTED }

data class PasswordImportItem(
    val rowId: String,
    val matchedSavedEntryId: String?,
    val label: String,
    val status: PasswordImportStatus,
    val decision: PasswordImportDecision? = null,
    val selected: Boolean = status == PasswordImportStatus.NEW,
    /** Other websites the login will fill on, shown because each is a new place autofill offers the password. */
    val linkedWebsites: List<String> = emptyList(),
    val hasCode: Boolean = false,
)

data class PasswordImportPreview(
    val items: List<PasswordImportItem>,
    val incomingRows: Int,
    val duplicateRows: Int,
    val newCount: Int,
    val alreadySavedCount: Int,
    val conflictCount: Int,
    val ambiguousCount: Int,
    /** Codes, folders, cards and what stays behind. */
    val extras: com.privatevault.app.security.ImportExtrasReview = com.privatevault.app.security.ImportExtrasReview(),
)

internal data class PasswordDuplicateReview(
    val groups: List<com.privatevault.app.security.ExactPasswordDuplicateGroup>,
    val selectedIds: Set<String> = emptySet()
) {
    val duplicateCount: Int get() = groups.sumOf { it.duplicates.size }
}

enum class PasskeyTransferStatus { NEW, ALREADY_SAVED, CONFLICT }

data class PasskeyTransferItem(
    val id: String,
    val rpId: String,
    val username: String,
    val status: PasskeyTransferStatus
)

data class PasskeyTransferPreview(
    val exporter: String,
    val sourcePackage: String,
    val items: List<PasskeyTransferItem>,
    val unsupported: Int,
    /** Imported for sign-in; their extension data (a PRF secret, say) is not kept. */
    val extensionDataDropped: Int = 0,
)

/** How often an unlocked app in the foreground checks Google Drive. */

internal data class PasswordImportMappingRequest(
    val columns: List<PasswordColumnPreview>,
    val suggested: PasswordColumnMapping
)

/** Wait after unlock before the first Google Drive backup check, so unlock-time work finishes first. */
private const val DRIVE_BACKUP_FIRST_CHECK_MS = 20_000L
/** How long the password typed at "Join" setup waits for the first pairing ([VaultViewModel.joinWithSetupPassword]). */
private const val JOIN_PASSWORD_HOLD_MS = 10 * 60_000L
/** How often an unlocked, visible vault checks whether a Google Drive backup is due. */
private const val DRIVE_BACKUP_CHECK_MS = 5 * 60_000L
/** The main screen's hold on the synced website icons in memory. */
private const val SITE_ICON_CACHE_OWNER = "vault"

class VaultViewModel(application: Application) : AndroidViewModel(application) {
    private val keyManager = VaultKeyManager(application)
    private val biometricGate = BiometricGate(application)
    private val photoStore = EncryptedPhotoStore(application)
    private val deviceIdentityStore = com.privatevault.app.sync.AndroidDeviceIdentityStore(application)
    private val devicePairing = com.privatevault.app.sync.AndroidPairing(application)
    private val lockedSyncStore = com.privatevault.app.sync.LanSyncService.store(application)
    private var incomingSyncJob: kotlinx.coroutines.Job? = null
    private var cloudSyncJob: kotlinx.coroutines.Job? = null
    private var appearanceSyncJob: kotlinx.coroutines.Job? = null
    private var driveBackupJob: kotlinx.coroutines.Job? = null
    /** Google Drive backup: on or off, schedule, last backup and the last problem. */
    val driveBackupStatus = com.privatevault.app.backup.DriveBackupRunner.status
    private val _driveBackups = MutableStateFlow<List<com.privatevault.app.backup.DriveBackupFile>?>(null)
    /** Backups found in Google Drive for a restore; null until the user looks. */
    internal val driveBackups = _driveBackups.asStateFlow()
    /** Google Drive sync: connection, last pass and the last problem, for the Devices screen. */
    val cloudSyncStatus = com.privatevault.app.sync.CloudSyncRunner.status
    val devicePairingState = devicePairing.state
    val deviceSyncStatus: kotlinx.coroutines.flow.StateFlow<com.privatevault.app.sync.DeviceSyncStatus> =
        com.privatevault.app.sync.LanSyncService.status
    val devicePeerStatus = com.privatevault.app.sync.LanSyncService.peerStatus
    val nearbySyncServices = com.privatevault.app.sync.LanSyncService.nearbyCount
    private val _syncConflicts = kotlinx.coroutines.flow.MutableStateFlow<List<com.privatevault.app.sync.SyncConflictReview>>(emptyList())
    val syncConflicts = _syncConflicts.asStateFlow()
    private val _rejectedSyncChanges = MutableStateFlow(0)
    val rejectedSyncChanges = _rejectedSyncChanges.asStateFlow()
    private val _pairedDevices = MutableStateFlow<List<com.privatevault.app.data.SyncMembershipEntity>>(emptyList())
    val pairedDevices = _pairedDevices.asStateFlow()
    private val _localSyncDevice = MutableStateFlow<com.privatevault.app.data.SyncMembershipEntity?>(null)
    val localSyncDevice = _localSyncDevice.asStateFlow()
    private val _canRemoveOnlyPeer = MutableStateFlow(false)
    val canRemoveOnlyPeer = _canRemoveOnlyPeer.asStateFlow()
    /** "Mark as lost" on this device: the managing device it froze the group against, or null. */
    private val _lostManager = MutableStateFlow<com.privatevault.app.data.SyncLostManagerEntity?>(null)
    val lostManager = _lostManager.asStateFlow()
    private val _syncManagerDeviceId = MutableStateFlow<String?>(null)
    val syncManagerDeviceId = _syncManagerDeviceId.asStateFlow()
    private val _authorityTransfer = MutableStateFlow<AuthorityTransferState?>(null)
    val authorityTransfer = _authorityTransfer.asStateFlow()
    /** The newest completed handoff of the managing role in the signed history, for "Replace this phone". */
    private val _lastAuthorityTransfer = MutableStateFlow<com.privatevault.app.sync.ReplaceTransfer?>(null)
    internal val lastAuthorityTransfer = _lastAuthorityTransfer.asStateFlow()
    private val _masterPasswordSwitch = MutableStateFlow<MasterPasswordSwitchState?>(null)
    /** Non-null while this phone owes a switch to its managing device's new master password; sync waits until then. */
    val masterPasswordSwitch = _masterPasswordSwitch.asStateFlow()
    private val _switchingMasterPassword = MutableStateFlow(false)
    val switchingMasterPassword = _switchingMasterPassword.asStateFlow()
    private val _masterPasswordSwitchError = MutableStateFlow<String?>(null)
    /** Why the last switch failed, shown in the switch dialog. */
    val masterPasswordSwitchError = _masterPasswordSwitchError.asStateFlow()
    fun clearMasterPasswordSwitchError() { _masterPasswordSwitchError.value = null }
    private val _syncSchedule = MutableStateFlow<SyncScheduleState?>(null)
    /** The vault's background Wi-Fi schedule; null while locked or outside a sync group. */
    val syncSchedule = _syncSchedule.asStateFlow()
    private val _canHostDevicePairing = MutableStateFlow(false)
    val canHostDevicePairing = _canHostDevicePairing.asStateFlow()
    /** Set after a verified removal by the managing device; stays until [dismissRemovedNotice]. */
    private val _removedNotice = MutableStateFlow<com.privatevault.app.sync.SyncRemovalNotice?>(null)
    val removedNotice = _removedNotice.asStateFlow()
    /** This device left a group and is still telling the managing device (retried for up to 30 days). */
    private val _pendingLeave = MutableStateFlow(false)
    val pendingLeave = _pendingLeave.asStateFlow()
    /** Items changed by other devices; see [com.privatevault.app.sync.RemoteEntryChanges]. */
    val remoteEntryChanges = com.privatevault.app.sync.RemoteEntryChanges.changes
    fun remoteChangeRevision(): Long = com.privatevault.app.sync.RemoteEntryChanges.revision()
    fun acknowledgeRemoteEntryChange(entryId: String) = com.privatevault.app.sync.RemoteEntryChanges.acknowledge(entryId)
    fun deviceSyncProgress(deviceId: String): String {
        val mirror = lockedSyncStore.snapshot() ?: return "No sync status yet"
        val local = mirror.heads.firstOrNull { it.deviceId == mirror.localDeviceId }?.sequence ?: 0L
        if (local == 0L) return "No changes made here since pairing"
        val progress = mirror.peerProgress[deviceId] ?: return "Waiting to check this device"
        val received = progress.received[mirror.localDeviceId]?.sequence ?: 0L
        val applied = progress.applied[mirror.localDeviceId]?.sequence ?: 0L
        return when {
            applied >= local -> "All your changes applied on this device"
            received >= local -> "All your changes received by this device; waiting to apply"
            else -> "Changes from this device: $received of $local received, $applied applied"
        }
    }

    /** Names of paired devices that have not yet received everything [deviceId] changed. Reads sync files. */
    fun devicesMissingChangesFrom(deviceId: String): List<String> = runCatching {
        val mirror = lockedSyncStore.snapshot() ?: return emptyList()
        com.privatevault.app.sync.RemovalReadiness.peersBehind(deviceId, mirror.localDeviceId, mirror.members,
            lockedSyncStore.progress().received, mirror.peerProgress).map { it.displayName.ifBlank { "A paired device" } }
    }.getOrDefault(emptyList())

    /**
     * Devices that block new sync keys at a removal of [deviceId]: they never sent a signed key
     * statement (an older Nuvori, or not synced since the update). Empty when the keys change.
     */
    fun devicesNeedingUpdateForRemoval(deviceId: String): List<String> = runCatching {
        val mirror = lockedSyncStore.snapshot() ?: return emptyList()
        val verified = com.privatevault.app.sync.SyncMembershipManager.verify(mirror.membershipEvents.map { it.toEvent() })
        com.privatevault.app.sync.EpochKeyRotation.missingStatements(verified, deviceId, mirror.localDeviceId, mirror.keyStatements)
            .map { id -> mirror.members.firstOrNull { it.deviceId == id }?.displayName?.ifBlank { null } ?: "A paired device" }
    }.getOrDefault(emptyList())

    /**
     * A device that has not synced for months and holds back the cleanup of old sync history, with
     * the suggestion text ([com.privatevault.app.sync.HistoryCompaction.blockingSuggestion]). Only a
     * suggestion: nothing is removed automatically.
     */
    fun syncCleanupSuggestion(now: Long = System.currentTimeMillis()): Pair<String, String>? = runCatching {
        val mirror = lockedSyncStore.snapshot() ?: return null
        com.privatevault.app.sync.HistoryCompaction.blockingSuggestion(mirror.localDeviceId, mirror.members,
            lockedSyncStore.progress().applied.mapValues { it.value.sequence },
            mirror.peerProgress.mapValues { (_, progress) -> progress.applied.mapValues { it.value.sequence } },
            mirror.members.associate { it.deviceId to deviceSyncContact(it.deviceId).let { (contact, exchange) -> maxOf(contact, exchange) } }, now)
    }.getOrNull()

    /** True while changes wait for new sync keys from the managing device ([com.privatevault.app.sync.EpochKeys]). */
    fun waitingForSyncKeys(): Boolean = lockedSyncStore.waitingForKeys()

    /** "On your devices" for one item ([com.privatevault.app.sync.ItemDevicesRules]); null outside a sync group or while locked. */
    internal suspend fun itemDevices(entryId: String, unnamed: String): com.privatevault.app.sync.ItemDevicesRules.Result? {
        val vault = database ?: return null
        return try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.privatevault.app.sync.ItemDevicesReader.read(vault, lockedSyncStore.snapshot(), entryId, unnamed)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { null }
    }

    internal fun deviceSyncCounts(deviceId: String): com.privatevault.app.sync.PeerSyncCounts {
        val mirror = lockedSyncStore.snapshot() ?: return com.privatevault.app.sync.PeerSyncCounts(0, 0, 0, 0)
        return com.privatevault.app.sync.peerSyncCounts(mirror.localDeviceId, deviceId,
            lockedSyncStore.progress(), mirror.peerProgress[deviceId])
    }

    /**
     * What the one sync status reads, over Wi-Fi and Google Drive together ([com.privatevault.app.sync.SyncOverviewRules]).
     * Reads sync files: call it off the main thread where it runs often. Null before a sync group exists.
     */
    internal fun syncFacts(devices: List<com.privatevault.app.data.SyncMembershipEntity>,
        lan: com.privatevault.app.sync.DeviceSyncStatus,
        peerStatus: Map<String, com.privatevault.app.sync.DevicePeerStatus>,
        cloud: com.privatevault.app.sync.CloudSyncStatus, conflicts: Int, rejected: Int,
        now: Long = System.currentTimeMillis()): com.privatevault.app.sync.SyncFacts? = runCatching {
        val mirror = lockedSyncStore.snapshot() ?: return null
        val active = devices.filter { it.status == com.privatevault.app.sync.MemberStatus.ACTIVE.name }
        com.privatevault.app.sync.SyncOverviewRules.facts(now,
            active.map { it.deviceId to it.displayName.ifBlank { "A paired device" } }, mirror.localDeviceId,
            runCatching { lockedSyncStore.progress() }.getOrNull(), mirror.peerProgress, mirror.lastContactAt,
            mirror.lastExchangeAt, lan, peerStatus, cloud, conflicts, rejected,
            runCatching { lockedSyncStore.waitingForKeys() }.getOrDefault(false),
            runCatching { deviceSyncQueueStatus() != null }.getOrDefault(false),
            runCatching { lockedSyncStore.waitingForUpdate() }.getOrDefault(emptyMap()),
            runCatching { lockedSyncStore.blockedBehindSetAside() }.getOrDefault(emptyMap()),
            autoSync = com.privatevault.app.sync.LanSyncService.autoSyncAvailable)
    }.getOrNull()

    fun deviceSyncAddress(deviceId: String): String =
        lockedSyncStore.snapshot()?.peerAddresses?.get(deviceId).orEmpty()
    fun deviceSyncContact(deviceId: String): Pair<Long, Long> {
        val mirror = lockedSyncStore.snapshot()
        return (mirror?.lastContactAt?.get(deviceId) ?: 0L) to
            (mirror?.lastExchangeAt?.get(deviceId) ?: 0L)
    }
    fun deviceSyncQueueStatus(): String? {
        val photos = lockedSyncStore.missingPhotos().size
        val waiting = lockedSyncStore.queuedCount()
        return when {
            photos > 0 -> "Photo data waiting for transfer"
            waiting > 0 -> "$waiting encrypted changes waiting to apply"
            else -> null
        }
    }
    private val watchSyncPublisher = com.privatevault.app.watch.WatchSyncPublisher(application)
    private var lastWatchAccounts: List<com.privatevault.app.watch.WatchAccount>? = null
    private var watchPublishJob: Job? = null
    private var watchSends = 0L
    /** While Connect runs, a refresh neither sends nor takes anything back. */
    private var watchConnecting = false
    private val watchScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    private val _watchConnection = MutableStateFlow(com.privatevault.app.watch.WatchConnection(null, 0L))
    val watchConnection = _watchConnection.asStateFlow()
    private var preparedRestore: com.privatevault.app.backup.PreparedRestore? = null
    private val _restoreSummary = MutableStateFlow<String?>(null)
    val restoreSummary = _restoreSummary.asStateFlow()
    /** What the reviewed restore does to this device's sync group, shown before "Replace vault". */
    private val _restoreSyncImpact = MutableStateFlow(com.privatevault.app.backup.RestoreSyncImpact.NONE)
    internal val restoreSyncImpact = _restoreSyncImpact.asStateFlow()
    /** True when another Android device can take the managing role before a restore. */
    private val _restoreCanMoveRole = MutableStateFlow(false)
    internal val restoreCanMoveRole = _restoreCanMoveRole.asStateFlow()
    private var pendingLoginRequests = emptyList<LoginImportRequest>()
    /** The reviewed export's codes (by incoming login ID) and cards. Cleared with the review, and on lock. */
    private var pendingImportFile: com.privatevault.app.security.PasswordImportFile? = null
    private var pendingLoginCodes = emptyMap<String, com.privatevault.app.security.TotpSetup>()
    private var pendingPasswordImportUri: Uri? = null
    private val _importPreview = MutableStateFlow<PasswordImportPreview?>(null)
    val importPreview = _importPreview.asStateFlow()
    private val _importMapping = MutableStateFlow<PasswordImportMappingRequest?>(null)
    internal val importMapping = _importMapping.asStateFlow()
    private val _passwordDuplicateReview = MutableStateFlow<PasswordDuplicateReview?>(null)
    internal val passwordDuplicateReview = _passwordDuplicateReview.asStateFlow()
    private var pendingTransferredPasskeys = emptyList<com.privatevault.app.data.VaultPasskey>()
    private val _passkeyTransferPreview = MutableStateFlow<PasskeyTransferPreview?>(null)
    val passkeyTransferPreview = _passkeyTransferPreview.asStateFlow()

    fun cancelPasswordImport() {
        pendingLoginRequests = emptyList()
        pendingImportFile = null
        pendingLoginCodes = emptyMap()
        pendingPasswordImportUri = null
        _importPreview.value = null
        _importMapping.value = null
    }

    internal fun checkPasswordDuplicates() = securedLaunch("Couldn't check for duplicates.") {
        val groups = com.privatevault.app.security.exactPasswordDuplicateGroups(dao().allEntries())
        if (groups.isEmpty()) {
            _passwordDuplicateReview.value = null
            notify("No exact password duplicates found.", StatusKind.INFO)
        } else {
            _passwordDuplicateReview.value = PasswordDuplicateReview(groups)
        }
    }

    internal fun setPasswordDuplicateSelected(id: String, selected: Boolean) {
        val review = _passwordDuplicateReview.value ?: return
        if (review.groups.none { group -> group.duplicates.any { it.entry.id == id } }) return
        _passwordDuplicateReview.value = review.copy(selectedIds = if (selected) review.selectedIds + id else review.selectedIds - id)
    }

    internal fun setAllPasswordDuplicatesSelected(selected: Boolean) {
        val review = _passwordDuplicateReview.value ?: return
        val ids = review.groups.flatMap { it.duplicates }.mapTo(linkedSetOf()) { it.entry.id }
        _passwordDuplicateReview.value = review.copy(selectedIds = if (selected) ids else emptySet())
    }

    internal fun cancelPasswordDuplicateReview() {
        _passwordDuplicateReview.value = null
    }

    internal fun deleteSelectedPasswordDuplicates() = securedLaunch("Couldn't delete the duplicates.") {
        val selectedIds = _passwordDuplicateReview.value?.selectedIds.orEmpty()
        require(selectedIds.isNotEmpty()) { "Select at least one duplicate." }
        val db = requireNotNull(database)
        val deleted = db.withTransaction {
            val entries = selectedIds.map { id -> requireNotNull(db.dao().entry(id)) { "Passwords changed after review" }.entry }
            val keepers = com.privatevault.app.security.exactPasswordDuplicateGroups(db.dao().allEntries())
                .flatMap { group -> group.duplicates.map { it.entry.id to group.keeper.entry.id } }.toMap()
            val count = db.dao().deleteExactPasswordDuplicates(selectedIds)
            val writer = com.privatevault.app.sync.LocalEntryChangeWriter(db, deviceIdentityStore)
            entries.forEach { writer.recordDeletedEntry(it, requireNotNull(sessionKey)) }
            // The PINs of a removed duplicate move to the login that stays.
            val pinStore = com.privatevault.app.pins.PinStore(db, deviceIdentityStore, requireNotNull(sessionKey))
            selectedIds.forEach { id -> keepers[id]?.let { pinStore.moveLinks(id, it) } }
            count
        }
        cancelPasswordDuplicateReview()
        refresh()
        notify("Deleted $deleted exact password ${if (deleted == 1) "duplicate" else "duplicates"}.", StatusKind.SUCCESS)
    }

    fun cancelCredentialTransfer() {
        pendingTransferredPasskeys = emptyList()
        _passkeyTransferPreview.value = null
    }

    fun previewCredentialTransfer(json: String, sourcePackage: String) = securedLaunch("Couldn't read the credential transfer.") {
        cancelCredentialTransfer()
        val activeKey = requireNotNull(sessionKey)
        val transfer = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.privatevault.app.passkeys.readCxfPasskeys(json)
        }
        if (sessionKey !== activeKey || _status.value !is VaultStatus.Unlocked) return@securedLaunch
        val existing = dao().allPasskeys().associateBy { it.id }
        val items = transfer.passkeys.map { incoming ->
            val saved = existing[incoming.id]
            val status = when {
                saved == null -> PasskeyTransferStatus.NEW
                saved.copy(createdAt = incoming.createdAt) == incoming -> PasskeyTransferStatus.ALREADY_SAVED
                else -> PasskeyTransferStatus.CONFLICT
            }
            PasskeyTransferItem(incoming.id, incoming.rpId, incoming.username, status)
        }
        pendingTransferredPasskeys = transfer.passkeys
        _passkeyTransferPreview.value = PasskeyTransferPreview(
            transfer.exporterDisplayName, sourcePackage.take(200), items, transfer.unsupportedPasskeys,
            transfer.extensionDataDropped
        )
    }

    fun confirmCredentialTransfer() = securedLaunch("Couldn't import the passkeys.") {
        val preview = requireNotNull(_passkeyTransferPreview.value)
        require(preview.items.none { it.status == PasskeyTransferStatus.CONFLICT }) {
            "Resolve passkey credential-ID conflicts before importing."
        }
        val db = requireNotNull(database)
        val result = db.withTransaction {
            val before = db.dao().allPasskeys().map { it.id }.toSet()
            val imported = db.dao().importPasskeys(pendingTransferredPasskeys)
            val writer = com.privatevault.app.sync.LocalPasskeyChangeWriter(db, deviceIdentityStore)
            db.dao().allPasskeys().filter { it.id !in before }.forEach {
                writer.recordSaved(it, requireNotNull(sessionKey), preview.exporter)
            }
            imported
        }
        // L2: imported passkeys go to the other devices now, not at the next unlock.
        if (result.added > 0) com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
        cancelCredentialTransfer()
        refreshPasskeys()
        notify("Imported ${quantity(result.added, "passkey")}. ${result.alreadySaved} already saved.",
            if (result.added > 0) StatusKind.SUCCESS else StatusKind.INFO)
    }

    fun credentialTransferFailed(cancelled: Boolean) {
        externalFlowActive = false
        touch()
        if (!cancelled) notify("No compatible passkey transfer was available. The source manager must support Android credential transfer.", StatusKind.WARNING)
    }

    internal fun previewPasswordImport(uri: Uri, mapping: PasswordColumnMapping? = null) = securedLaunch("Couldn't read that file.") {
        cancelPasswordImport()
        val activeKey = requireNotNull(sessionKey)
        val file = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                requireNotNull(getApplication<Application>().contentResolver.openInputStream(uri)).buffered().use {
                    com.privatevault.app.security.readBrowserPasswords(it, mapping)
                }
            }
        } catch (required: PasswordColumnMappingRequired) {
            if (sessionKey === activeKey && _status.value is VaultStatus.Unlocked) {
                pendingPasswordImportUri = uri
                _importMapping.value = PasswordImportMappingRequest(required.columns, required.suggested)
            }
            return@securedLaunch
        }
        val imported = file.logins.map { it to it.toVaultEntry() }
        val parsed = imported.map { it.second }
        val unique = com.privatevault.app.security.deduplicateImportedLogins(parsed)
        if (sessionKey !== activeKey || _status.value !is VaultStatus.Unlocked) return@securedLaunch
        val savedEntries = dao().allEntries().map { it.entry }
        val existing = savedEntries.filter { it.type == com.privatevault.app.data.EntryType.PASSWORD }
        val loginCodes = imported.mapNotNull { (login, entry) -> login.code?.let { entry.id to it } }.toMap()
        if (sessionKey === activeKey && _status.value is VaultStatus.Unlocked) {
            val requests = unique.map { entry ->
                val matches = existing.filter { com.privatevault.app.security.sameImportedAccount(it, entry) }
                val action = when {
                    matches.isEmpty() -> LoginImportAction.ADD
                    matches.size > 1 -> LoginImportAction.SKIP_AMBIGUOUS
                    com.privatevault.app.security.sameImportedLogin(matches.single(), entry) -> LoginImportAction.SKIP_EXACT
                    else -> LoginImportAction.KEEP_SAVED
                }
                LoginImportRequest(entry, action, matches.map(LoginImportMatch::from), matches.singleOrNull()?.id)
            }
            // The codes this import saves, by the same rule as the import: see importedCodeOwners.
            val (codeOwners, ambiguousCodes) = com.privatevault.app.data.importedCodeOwners(requests, loginCodes, savedEntries)
            val linkedCodeLogins = codeOwners.mapTo(hashSetOf()) { it.incoming.id }
            val items = requests.map { request ->
                val status = when (request.action) {
                    LoginImportAction.ADD -> PasswordImportStatus.NEW
                    LoginImportAction.SKIP_EXACT -> PasswordImportStatus.ALREADY_SAVED
                    LoginImportAction.KEEP_SAVED, LoginImportAction.USE_IMPORTED -> PasswordImportStatus.PASSWORD_DIFFERS
                    LoginImportAction.SKIP_AMBIGUOUS -> PasswordImportStatus.AMBIGUOUS
                }
                PasswordImportItem(request.incoming.id, request.matchedSavedEntryId,
                    "${request.incoming.title} · ${request.incoming.primaryValue}", status,
                    if (status == PasswordImportStatus.PASSWORD_DIFFERS) PasswordImportDecision.KEEP_SAVED else null,
                    linkedWebsites = request.incoming.autofillOrigins.lines().filter(String::isNotBlank),
                    hasCode = request.incoming.id in linkedCodeLogins)
            }
            val codeMatches = com.privatevault.app.security.matchImportedCodes(
                savedEntries.filter { it.type == com.privatevault.app.data.EntryType.AUTHENTICATOR }.map { it.toSavedCode() },
                (codeOwners + ambiguousCodes).map { loginCodes.getValue(it.incoming.id) } + file.separateCodes)
            pendingLoginRequests = requests
            pendingImportFile = file
            pendingLoginCodes = loginCodes
            _importPreview.value = PasswordImportPreview(items, parsed.size, parsed.size - unique.size,
                items.count { it.status == PasswordImportStatus.NEW },
                items.count { it.status == PasswordImportStatus.ALREADY_SAVED },
                items.count { it.status == PasswordImportStatus.PASSWORD_DIFFERS },
                items.count { it.status == PasswordImportStatus.AMBIGUOUS },
                com.privatevault.app.security.importExtrasReview(file, codeMatches,
                    savedEntries.filter { it.type == com.privatevault.app.data.EntryType.CARD }.map { it.toSavedCard() }))
        }
    }

    internal fun retryPasswordImport(mapping: PasswordColumnMapping) {
        val uri = pendingPasswordImportUri ?: return
        previewPasswordImport(uri, mapping)
    }

    fun setPasswordImportDecision(id: String, decision: PasswordImportDecision) {
        val preview = _importPreview.value ?: return
        if (preview.items.none { it.rowId == id && it.status == PasswordImportStatus.PASSWORD_DIFFERS }) return
        _importPreview.value = preview.copy(items = preview.items.map { if (it.rowId == id) it.copy(decision = decision) else it })
        pendingLoginRequests = pendingLoginRequests.map { request ->
            if (request.incoming.id != id) request else request.copy(action = when (decision) {
                PasswordImportDecision.KEEP_SAVED -> LoginImportAction.KEEP_SAVED
                PasswordImportDecision.USE_IMPORTED -> LoginImportAction.USE_IMPORTED
            })
        }
    }

    fun setAllPasswordImportDecisions(decision: PasswordImportDecision) {
        _importPreview.value?.items?.filter { it.status == PasswordImportStatus.PASSWORD_DIFFERS }
            ?.forEach { setPasswordImportDecision(it.rowId, decision) }
    }

    fun setPasswordImportSelected(id: String, selected: Boolean) {
        val preview = _importPreview.value ?: return
        if (preview.items.none { it.rowId == id && it.status == PasswordImportStatus.NEW }) return
        _importPreview.value = preview.copy(items = preview.items.map {
            if (it.rowId == id) it.copy(selected = selected) else it
        })
    }

    fun setImportedCardSelected(index: Int, selected: Boolean) {
        val preview = _importPreview.value ?: return
        _importPreview.value = preview.copy(extras = preview.extras.copy(cards = preview.extras.cards.map {
            if (it.index == index && !it.alreadySaved) it.copy(selected = selected) else it
        }))
    }

    fun confirmPasswordImport() = securedLaunch("Couldn't import the logins.") {
        val preview = _importPreview.value
        val file = pendingImportFile
        if (preview != null && file != null) {
            require(preview?.items?.filter { it.status == PasswordImportStatus.PASSWORD_DIFFERS }
                ?.all { it.decision != null } == true) { "Choose how to handle every changed password." }
            val selectedNewRows = preview.items.filter { it.status == PasswordImportStatus.NEW && it.selected }
                .mapTo(hashSetOf()) { it.rowId }
            val requests = pendingLoginRequests.filter { it.action != LoginImportAction.ADD || it.incoming.id in selectedNewRows }
            val cards = preview.extras.cards.filter { it.selected && !it.alreadySaved }.map { file.cards[it.index] }
            val outcome = requireNotNull(database).let { db ->
                db.captureEntryUpserts(deviceIdentityStore, requireNotNull(sessionKey)) {
                    importLoginsWithExtras(requests, pendingLoginCodes, file.separateCodes, cards)
                }
            }
            val result = outcome.logins
            cancelPasswordImport()
            refresh()
            val duplicateRows = preview?.duplicateRows ?: 0
            val extras = listOfNotNull(
                quantity(outcome.codesAdded, "code").takeIf { outcome.codesAdded > 0 },
                quantity(outcome.cardsAdded, "card").takeIf { outcome.cardsAdded > 0 },
            )
            val skippedExtras = listOfNotNull(
                "${quantity(outcome.codeConflicts, "code")} whose name is saved with another setup key".takeIf { outcome.codeConflicts > 0 },
                "${quantity(outcome.cardsAlreadySaved, "card")} already saved".takeIf { outcome.cardsAlreadySaved > 0 },
            )
            notify("Added ${quantity(result.added, "login")} and updated ${result.updated}. " +
                "Skipped ${quantity(result.skippedExact + duplicateRows, "duplicate")} and ${quantity(result.skippedConflicts, "incoming password change")}. " +
                (if (extras.isEmpty()) "" else "Also added ${extras.joinToString(" and ")}. ") +
                (if (skippedExtras.isEmpty()) "" else "Skipped ${skippedExtras.joinToString(" and ")}. ") +
                "Delete the readable export file after checking your logins.",
                when {
                    outcome.codeConflicts > 0 -> StatusKind.WARNING
                    result.added + result.updated + outcome.codesAdded + outcome.cardsAdded + outcome.savedLoginsLinked > 0 -> StatusKind.SUCCESS
                    else -> StatusKind.INFO
                })
        }
    }
    fun cancelRestore() {
        preparedRestore?.close()
        preparedRestore = null
        _restoreSummary.value = null
        _restoreSyncImpact.value = com.privatevault.app.backup.RestoreSyncImpact.NONE
        _restoreCanMoveRole.value = false
        restoreKitId = null
    }
    private var pendingCameraFile: java.io.File? = null
    private var pendingCameraUri: Uri? = null

    fun prepareCamera(): Uri? {
        if (_status.value !is VaultStatus.Unlocked) return null
        clearCamera()
        val context = getApplication<Application>()
        val directory = java.io.File(context.cacheDir, "camera").apply { mkdirs() }
        return runCatching {
            val file = java.io.File.createTempFile("capture-", ".jpg", directory)
            pendingCameraFile = file
            androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.camera", file)
                .also { pendingCameraUri = it; externalFlowActive = true }
        }.getOrElse { clearCamera(); notify("Couldn't open the camera.", StatusKind.ERROR); null }
    }

    fun clearCamera() {
        pendingCameraUri?.let {
            getApplication<Application>().revokeUriPermission(it, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        pendingCameraUri = null
        pendingCameraFile?.delete()
        pendingCameraFile = null
        // Security review L-09: no plaintext capture outlives its flow, including one an earlier flow left behind.
        java.io.File(getApplication<Application>().cacheDir, "camera").listFiles()?.forEach { it.delete() }
    }

    fun finishCamera(entryId: String, success: Boolean) = viewModelScope.launch {
        externalFlowActive = false
        val uri = pendingCameraUri
        try {
            if (success && _status.value !is VaultStatus.Unlocked) notify(PickerResults.lockedNotice(PickerAction.PHOTO, true), StatusKind.WARNING)
            if (success && uri != null && _status.value is VaultStatus.Unlocked) addPhoto(entryId, uri).join()
        } finally { clearCamera() }
    }
    private var database: VaultDatabase? = null
    private var sessionKey: ByteArray? = null
    private var inactivityJob: Job? = null
    private var backgroundJob: Job? = null
    private var backgroundDeadline: Long? = null
    private var inactivityDeadline = 0L
    private var lastActivityElapsed = 0L
    private val _securitySettings = MutableStateFlow(com.privatevault.app.data.VaultSettings())
    val securitySettings = _securitySettings.asStateFlow()
    @Volatile private var backgrounded = false
    private var externalReturnPending = false
    /** The lock code of chosen notes, questions and PINs, and the one item that is open because of it (lock/). */
    internal val locks = com.privatevault.app.lock.VaultLocks(application, object : com.privatevault.app.lock.VaultLocks.Host {
        override val database get() = this@VaultViewModel.database
        override val session get() = sessionKey.takeIf { _status.value is VaultStatus.Unlocked }
        override suspend fun checkMasterPassword(password: CharArray) = this@VaultViewModel.checkMasterPassword(password)
    }, lockedSyncStore, deviceIdentityStore)
    /** Refreshes are numbered as they start, so one that read the vault earlier never replaces what a later one shows. */
    private var refreshStarted = 0
    private var refreshShown = 0

    /** The item editor's draft: kept through screen rebuilds, sealed at lock, offered after unlock (AND-1, AND-3). */
    internal val editorDrafts = EditorDrafts(com.privatevault.app.drafts.SealedDraftFile(application.noBackupFilesDir),
        typed = { touchFromUser() },
        kept = { notify(getApplication<Application>().getString(R.string.keep_drafts_kept), StatusKind.INFO) },
        guarded = { id, type, network -> locks.guards(id, type, network) })

    private val _status = MutableStateFlow<VaultStatus>(
        if (keyManager.isInitialized) VaultStatus.Locked(LockReason.STARTUP, biometricGate.hasValidDailySession) else VaultStatus.NeedsSetup
    )
    val status = _status.asStateFlow()
    private val _entries = MutableStateFlow<List<EntryWithDetails>>(emptyList())
    /** Every item but PINs: those are listed by name only, in [pins]. A locked item is a covered copy ([locks]). */
    val entries = _entries.asStateFlow()
    private val _pins = MutableStateFlow<List<com.privatevault.app.pins.PinItem>>(emptyList())
    /** PINs by name and link, never the PIN itself ([readPin]). */
    internal val pins = _pins.asStateFlow()
    private val _passkeys = MutableStateFlow<List<com.privatevault.app.data.PasskeySummary>>(emptyList())
    val passkeys = _passkeys.asStateFlow()
    /** The passkeys page: public details, creating apps, the ledger and this device's use counts. */
    private val _passkeyPage = MutableStateFlow(PasskeyPageData())
    internal val passkeyPage = _passkeyPage.asStateFlow()
    private val _groups = MutableStateFlow<List<VaultGroup>>(emptyList())
    val groups = _groups.asStateFlow()
    /** The open vault's items and groups are here. Until then an empty list doesn't mean that something was deleted. */
    private val _loaded = MutableStateFlow(false)
    val loaded = _loaded.asStateFlow()
    private val _notice = MutableStateFlow<UserNotice?>(null)
    val notice = _notice.asStateFlow()

    /** Shows a short confirmation or problem report. Never include passwords, codes, keys or card numbers. */
    internal fun notify(text: String, kind: StatusKind = StatusKind.INFO) { _notice.value = UserNotice(text, kind) }
    /** Same as [notify], with a cheap follow-up such as Undo offered on the snackbar. */
    internal fun notify(text: String, kind: StatusKind, actionLabel: String, onAction: () -> Unit) {
        _notice.value = UserNotice(text, kind, actionLabel = actionLabel, onAction = onAction)
    }
    private val _requestDailyBiometric = MutableStateFlow(false)
    val requestDailyBiometric = _requestDailyBiometric.asStateFlow()
    /** True while the master password is being checked (Argon2id, about one second). */
    private val _checkingPassword = MutableStateFlow(false)
    val checkingPassword = _checkingPassword.asStateFlow()

    var externalFlowActive = false

    /** A file chosen while the vault locked. It waits for the next unlock; see [pickerReturned]. */
    private val _pendingPick = MutableStateFlow<PendingPick?>(null)
    internal val pendingPick = _pendingPick.asStateFlow()

    /**
     * Call first in every picker result. Returns true when the vault is open and [uri] is set, so the
     * caller continues. When the vault locked while the picker was open, a resumable [action] keeps
     * only the chosen address for after unlock, and the lock screen says what happened.
     */
    internal fun pickerReturned(action: PickerAction, uri: Uri?): Boolean {
        externalFlowActive = false
        if (_status.value is VaultStatus.Unlocked) return uri != null
        if (uri != null && action.resumable) _pendingPick.value = PendingPick(action, uri)
        if (uri != null || action == PickerAction.OTHER) notify(PickerResults.lockedNotice(action, uri != null), StatusKind.WARNING)
        return false
    }

    /** Like [pickerReturned] for a screen that returns no file: false, with a notice, when the vault locked meanwhile. */
    internal fun externalScreenReturned(): Boolean = _status.value is VaultStatus.Unlocked || pickerReturned(PickerAction.OTHER, null)

    /** Takes the file chosen while the vault was locked, once, when the vault is open again. */
    internal fun takePendingPick(): PendingPick? {
        if (_status.value !is VaultStatus.Unlocked) return null
        val pick = _pendingPick.value ?: return null
        _pendingPick.value = null
        _notice.value?.takeIf { it.text == PickerResults.lockedNotice(pick.action, true) }?.let(::clearNotice)
        return pick
    }
    private val preferences = application.getSharedPreferences("vault_preferences", Application.MODE_PRIVATE)
    private val _lightMode = MutableStateFlow(preferences.getBoolean("light_mode", false))
    val lightMode = _lightMode.asStateFlow()

    fun setLightMode(enabled: Boolean) {
        if (preferences.edit().putBoolean("light_mode", enabled).commit()) _lightMode.value = enabled
        else notify("Couldn't save appearance preference.", StatusKind.ERROR)
        persistSettings()
    }

    /** Accent and background ids. Device-only copy; see [com.privatevault.app.appearance.AppearanceStore]. */
    internal val appearance = com.privatevault.app.appearance.AppearanceStore.flow(application)
    // The watch follows the vault accent and background while watch sync is on and the vault is unlocked. Colors are not secret.
    private val watchAppearanceJob = viewModelScope.launch {
        kotlinx.coroutines.flow.combine(
            appearance.map { it.appearance },
            _securitySettings.map { it.watchSyncEnabled },
            _status.map { it is VaultStatus.Unlocked },
        ) { colors, enabled, unlocked -> colors.takeIf { enabled && unlocked } }
            .filterNotNull().distinctUntilChanged()
            .collect { colors -> runCatching { watchSyncPublisher.publishAppearance(colors.accent, colors.surface) } }
    }

    // An open vault applies waiting changes itself, so only a locked one has news for the watch.
    private val watchWaitingJob = viewModelScope.launch {
        _status.collect { com.privatevault.app.watch.WatchWaiting.vaultOpen = it is VaultStatus.Unlocked }
    }

    /** The home screen widget's Lock button: "Lock now", when the vault is open. */
    private val lockFromWidget: () -> Unit = { if (_status.value is VaultStatus.Unlocked) lock(LockReason.MANUAL) }
    init { com.privatevault.app.widget.VaultLocker.register(lockFromWidget) }

    /** Applies at once on this device, then [publishAppearance] shares it with the sync group when the group allows it. */
    fun setAppearance(accent: String, surface: String) {
        val next = runCatching { com.privatevault.app.appearance.Appearance(accent, surface) }.getOrNull() ?: return
        if (appearance.value.appearance == next) return
        runCatching {
            com.privatevault.app.appearance.AppearanceStore.setLocal(getApplication(), next, java.time.Instant.now().toString(), null)
        }.onFailure { notify("Couldn't save appearance preference.", StatusKind.ERROR); return }
        publishAppearance()
    }

    /**
     * Writes a pending appearance to the sync group when the group allows it (see
     * [com.privatevault.app.sync.AppearanceSync]), then publishes it. Needs the open vault; a locked
     * device keeps the value pending until the next unlock.
     */
    private fun publishAppearance() {
        val db = database ?: return
        if (_status.value !is VaultStatus.Unlocked) return
        val key = sessionKey?.copyOf() ?: return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                // This device's Google Drive account claim goes out on the same ticks (drive-account spec 3.5).
                // It needs no gate, and its own failure leaves the rest to run; the next tick tries again.
                try {
                    if (database === db && com.privatevault.app.sync.DriveAccountClaims.publishIfChanged(db, deviceIdentityStore, lockedSyncStore, key))
                        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
                    if (database === db) refreshDriveAccount()
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { }
                if (database === db && com.privatevault.app.sync.AppearanceSync.flush(getApplication(), db,
                        deviceIdentityStore, lockedSyncStore, key))
                    com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
                // Sign-in method deletes that waited for the same kind of gate go out on the same ticks.
                if (database === db && com.privatevault.app.sync.SignInMethodSync.flush(db, deviceIdentityStore, lockedSyncStore, key))
                    com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
                // This device's use counts, when due (ItemUsageSyncRules.publishDue). Its own failure leaves the rest.
                try {
                    if (database === db && com.privatevault.app.sync.ItemUsageSync.flush(getApplication(), db, deviceIdentityStore, lockedSyncStore, key))
                        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled } catch (_: Exception) { }
                // So do previous passwords that changed on this phone (a replaced password, a clear, a restore).
                if (database === db && com.privatevault.app.sync.PasswordHistorySync.flush(db, deviceIdentityStore, lockedSyncStore, key))
                    com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            // The value stays pending; the next sync pass or unlock tries again.
            catch (_: Exception) { }
            finally { key.fill(0) }
        }
    }

    /**
     * Writes the previous passwords that changed on this phone when every device reads them
     * ([com.privatevault.app.sync.PasswordHistorySync.flush]), then publishes them. Otherwise they wait for the next
     * unlock or sync pass ([publishAppearance]).
     */
    private fun publishPasswordHistory() {
        val db = database ?: return
        if (_status.value !is VaultStatus.Unlocked) return
        val key = sessionKey?.copyOf() ?: return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                if (database === db && com.privatevault.app.sync.PasswordHistorySync.flush(db, deviceIdentityStore, lockedSyncStore, key))
                    com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { }
            finally { key.fill(0) }
        }
    }

    /** A peer's features arrived or a pass started: the devices the schedule waits on may have updated. */
    private fun refreshSyncScheduleGate() {
        if (_syncSchedule.value == null) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val waiting = runCatching { lockedSyncStore.devicesWithoutSyncSchedule() }.getOrNull() ?: return@launch
            _syncSchedule.value = _syncSchedule.value?.copy(waitingOn = waiting)
        }
    }

    /**
     * The same for the lock code: which devices it waits on, and a new managing device signs the code it kept once every
     * device can read it ([com.privatevault.app.sync.LockCodeSync.refresh]).
     */
    private suspend fun refreshLockCode(db: VaultDatabase) {
        if (!_loaded.value || _pairedDevices.value.isEmpty()) return
        val key = sessionKey?.copyOf() ?: return
        val loaded = try { locks.load(db, key) } finally { key.fill(0) }
        if (database !== db || _status.value !is VaultStatus.Unlocked) return
        if (loaded.read?.signed == true)
            runCatching { com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db) }
        // The lists were covered by the record known then: a changed one reads them again.
        val shown = locks.view.value
        if (loaded.state != shown.state || loaded.waitingOn != shown.waitingOn || (loaded.read?.manages == true) != shown.manages)
            runCatching { refresh() }
    }

    // The lock code (lock/). Every command's failure is said; none names an item.

    /** Locks [ids]. [done] runs once they are, with how many. */
    internal fun lockItems(ids: Set<String>, names: Map<String, String> = emptyMap(), done: (Int) -> Unit = {}) =
        securedLaunch(lockText(R.string.lock_failed)) {
            val changed = locks.lock(ids, names)
            finishLocks(changed.size, R.plurals.lock_done)
            done(changed.size)
        }

    /** Takes the lock off [ids]. [pass] is from the lock code, or the master password, for exactly them. */
    internal fun unlockItems(ids: Set<String>, pass: com.privatevault.app.lock.LockPass?, done: (Int) -> Unit = {}) =
        securedLaunch(lockText(R.string.lock_failed)) {
            val changed = locks.unlock(ids, pass)
            finishLocks(changed.size, R.plurals.lock_removed)
            done(changed.size)
        }

    /** [com.privatevault.app.lock.VaultLocks.publish], here or for a lock that came from another device. */
    private fun showLocks(lock: com.privatevault.app.lock.VaultLocks.Loaded, entries: List<EntryWithDetails>, opened: EntryWithDetails?) {
        // Pictures already decoded for the lists must not outlive the lock.
        if (locks.publish(lock, entries, opened)) CoverThumbnails.clear()
    }

    private suspend fun finishLocks(count: Int, text: Int) {
        publishPasswordHistory()
        refresh()
        if (count > 0) notify(getApplication<Application>().resources.getQuantityString(text, count, count), StatusKind.SUCCESS)
    }

    /** Turns the lock code on, or changes it. [done] is told whether it worked. Clears [code]. */
    internal fun setLockCode(pass: com.privatevault.app.lock.LockPass, code: CharArray, done: (Boolean) -> Unit) = viewModelScope.launch {
        changeLockCode(done) { if (locks.setCode(pass, code)) R.string.lock_code_changed else R.string.lock_code_on }
    }

    internal fun turnOffLockCode(pass: com.privatevault.app.lock.LockPass, done: (Boolean) -> Unit) = viewModelScope.launch {
        changeLockCode(done) { locks.turnOff(pass); R.string.lock_code_off }
    }

    internal fun setLockScramble(scramble: Boolean) = viewModelScope.launch {
        changeLockCode({}) { locks.setScramble(scramble); null }
    }

    private suspend fun changeLockCode(done: (Boolean) -> Unit, change: suspend () -> Int?) {
        touch()
        val saved = runCatching {
            val said = change()
            val db = requireNotNull(database) { "Vault is locked" }
            runCatching { com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db) }
            refresh()
            if (said != null) notify(lockText(said), StatusKind.SUCCESS)
        }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            notify(it.userMessage(lockText(R.string.lock_code_failed)), StatusKind.ERROR)
        }.isSuccess
        done(saved)
    }

    private fun lockText(@androidx.annotation.StringRes text: Int) = getApplication<Application>().getString(text)

    /**
     * The managing device sets how often phones check in the background, for every device of the vault
     * ([com.privatevault.app.sync.SyncScheduleSync.write]): every [every] 15-minute windows (1, 2 or 4).
     */
    fun setSyncSchedule(every: Int) = securedLaunch("Couldn't change how often devices check. Try again.") {
        val db = requireNotNull(database) { "Vault is locked" }
        // The same value writes nothing, unless it is only the value last seen: a new managing device confirms it.
        _syncSchedule.value?.let { if (it.every == every && it.managerChose) return@securedLaunch }
        val key = requireNotNull(sessionKey) { "Vault is locked" }.copyOf()
        try {
            val written = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.privatevault.app.sync.SyncScheduleSync.write(getApplication(), db, deviceIdentityStore, lockedSyncStore, key, every)
            }
            runCatching { com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db) }
            if (database === db && written != null)
                _syncSchedule.value = SyncScheduleState(written.every, _syncSchedule.value?.waitingOn.orEmpty(),
                    written.setAtMs != null)
        } finally { key.fill(0) }
        notify("Phones now check in every ${scheduleLabel(every)}", StatusKind.SUCCESS)
    }

    private fun scheduleLabel(every: Int): String =
        if (every >= 4) "hour" else "${com.privatevault.app.sync.SyncScheduleRules.minutes(every)} minutes"

    private val _nfcEnabled = MutableStateFlow(preferences.getBoolean("nfc_enabled", false))
    val nfcEnabled = _nfcEnabled.asStateFlow()
    val nfcSupported = application.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_NFC)
    private val _nfcScanning = MutableStateFlow(false)
    val nfcScanning = _nfcScanning.asStateFlow()
    private val _nfcResult = MutableStateFlow<com.privatevault.app.nfc.CardImport?>(null)
    val nfcResult = _nfcResult.asStateFlow()

    fun setNfcEnabled(enabled: Boolean) {
        val value = enabled && nfcSupported
        if (!value) cancelNfcScan()
        if (preferences.edit().putBoolean("nfc_enabled", value).commit()) _nfcEnabled.value = value
        else { _nfcEnabled.value = false; notify("Couldn't save NFC preference. NFC is off for this session.", StatusKind.ERROR) }
        persistSettings()
    }

    private fun persistSettings() {
        val db = database ?: return
        viewModelScope.launch {
            runCatching {
                val current = db.dao().settings() ?: com.privatevault.app.data.VaultSettings(
                    vaultId = UUID.randomUUID().toString(),
                )
                db.dao().saveSettings(
                    current.copy(lightMode = _lightMode.value, nfcEnabled = _nfcEnabled.value),
                )
            }
        }
    }

    fun setBackgroundTimeout(value: Long) = updateSecuritySettings(value, null, null)
    fun setInactivityTimeout(value: Long) = updateSecuritySettings(null, value, null)
    fun setMasterPasswordInterval(value: Long) = updateSecuritySettings(null, null, value)

    fun connectWatch() = securedLaunch("Couldn't connect the watch.") {
        watchPublishJob?.cancel()
        val db = requireNotNull(database)
        val key = requireNotNull(sessionKey).copyOf()
        watchConnecting = true
        var settled = false
        try {
            val current = requireNotNull(db.dao().settings())
            // Logins too: a linked login gives a code its logo on the watch. Only codes are sent.
            val entries = db.dao().loginAndCodeEntries()
            val delivered = watchSyncPublisher.pair(current.vaultId, key, entries,
                appearance.value.appearance.let { it.accent to it.surface })
            val accounts = watchSyncPublisher.accountsFor(entries)
            if (database !== db || _status.value !is VaultStatus.Unlocked) return@securedLaunch
            // Connecting takes a while, and the sync group may have changed meanwhile. What went to the watch under the old
            // group is then erased.
            val connected = db.dao().setWatchSync(true, current.vaultId) == 1
            _securitySettings.value = requireNotNull(db.dao().settings())
            if (!connected) {
                notify(kitText(R.string.watch_group_changed_connecting), StatusKind.WARNING)
                return@securedLaunch
            }
            settled = true
            lastWatchAccounts = accounts
            recordWatchSent()
            watchConnecting = false
            refresh()
            if (delivered) notify("Codes saved on the watch.", StatusKind.SUCCESS)
            else notify("Watch paired. Codes are queued; open Nuvori on the watch to receive them.", StatusKind.INFO)
        } finally {
            watchConnecting = false
            key.fill(0)
            // A refresh that came meanwhile was skipped.
            if (!settled) sendToWatch()
        }
    }

    fun removeWatchCodes() = securedLaunch("Couldn't remove the watch codes.") {
        watchPublishJob?.cancel()
        val db = requireNotNull(database)
        val key = requireNotNull(sessionKey).copyOf()
        try {
            val current = requireNotNull(db.dao().settings())
            _securitySettings.value = current.copy(watchSyncEnabled = false)
            // Sends the empty snapshot with the current key, then deletes that key on this phone.
            try { watchSyncPublisher.remove(current.vaultId, key) }
            catch (failure: Exception) { _securitySettings.value = db.dao().settings() ?: current; throw failure }
            if (database !== db || _status.value !is VaultStatus.Unlocked) return@securedLaunch
            db.dao().setWatchSync(false, current.vaultId)
            _securitySettings.value = requireNotNull(db.dao().settings())
            lastWatchAccounts = null
            recordWatchSent()
            notify("Removal queued. A disconnected watch will erase its codes when it reconnects.", StatusKind.INFO)
        } finally { key.fill(0) }
    }

    /** Device-only record of the last successful send, shown on the Watch codes page. Contains no vault data. */
    private fun recordWatchSent() {
        val now = System.currentTimeMillis()
        preferences.edit().putLong("watch_last_sent_at", now).apply()
        _watchConnection.value = _watchConnection.value.copy(lastSentAt = now)
        refreshWatchConnection()
    }

    fun refreshWatchConnection() {
        viewModelScope.launch {
            val names = watchSyncPublisher.connectedWatches()
            val (delivery, arrivedAt) = watchSyncPublisher.delivery()
            _watchConnection.value = com.privatevault.app.watch.WatchConnection(names, preferences.getLong("watch_last_sent_at", 0L),
                watchSyncPublisher.usesLegacyKey(), delivery, arrivedAt, watchSyncPublisher.erasing())
        }
    }

    /** Keeps the Watch page true while it's open: it changes when the watch confirms a copy. */
    suspend fun followWatch() {
        refreshWatchConnection()
        runCatching { watchSyncPublisher.answers().collect { refreshWatchConnection() } }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    private fun updateSecuritySettings(background: Long?, inactivity: Long?, master: Long?) {
        if (background != null) require(background in com.privatevault.app.security.backgroundTimeouts)
        if (inactivity != null) require(inactivity in com.privatevault.app.security.inactivityTimeouts)
        if (master != null) require(master in com.privatevault.app.security.masterPasswordIntervals)
        val db = database ?: return
        if (master != null && master != _securitySettings.value.masterPasswordIntervalMs) {
            biometricGate.clearDailySession()
            _requestDailyBiometric.value = false
        }
        viewModelScope.launch {
            runCatching {
                val current = db.dao().settings() ?: return@runCatching
                val updated = current.copy(
                    backgroundTimeoutMs = background ?: current.backgroundTimeoutMs,
                    inactivityTimeoutMs = inactivity ?: current.inactivityTimeoutMs,
                    masterPasswordIntervalMs = master ?: current.masterPasswordIntervalMs
                )
                db.dao().saveSettings(updated)
                if (database !== db || _status.value !is VaultStatus.Unlocked) return@runCatching
                _securitySettings.value = updated
                if (inactivity != null) scheduleInactivity()
                notify("Security settings saved", StatusKind.SUCCESS)
            }.onFailure { notify("Couldn't save security settings.", StatusKind.ERROR) }
        }
    }

    fun requestNfcScan() {
        if (_nfcEnabled.value && nfcSupported && _status.value is VaultStatus.Unlocked && !backgrounded) {
            touch()
            _nfcResult.value = null
            _nfcScanning.value = true
        }
    }

    fun cancelNfcScan() { _nfcScanning.value = false; _nfcResult.value = null }
    fun canReadNfc() = _nfcEnabled.value && _nfcScanning.value && _status.value is VaultStatus.Unlocked && !backgrounded
    fun finishNfcScan(result: com.privatevault.app.nfc.CardImport) {
        if (!canReadNfc()) return
        _nfcScanning.value = false
        _nfcResult.value = result
        touch()
    }
    fun failNfcScan(message: String) { cancelNfcScan(); notify(message, StatusKind.ERROR) }
    fun consumeNfcResult() { _nfcResult.value = null }

    /** [keepForJoin]: "Join an existing vault", so pairing uses this password without asking again ([joinWithSetupPassword]). */
    fun setup(password: CharArray, enableNfc: Boolean = false, keepForJoin: Boolean = false) = viewModelScope.launch {
        if (_checkingPassword.value) { password.fill('\u0000'); return@launch }
        _checkingPassword.value = true
        // Argon2id takes about a second: keep it off the main thread.
        runCatching {
            // SEC-4: a new password must pass the strength check; Join keeps the other device's password as it is.
            if (!keepForJoin) requireStrongMasterPassword(password)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { keyManager.create(password) }
        }
            .onSuccess {
                open(it)
                preparePinKey()
                setNfcEnabled(enableNfc)
                if (keepForJoin) holdJoinSetupPassword(password.copyOf())
                _requestDailyBiometric.value = _securitySettings.value.masterPasswordIntervalMs > 0
            }
            .onFailure { notify(it.userMessage("Couldn't create the vault"), StatusKind.ERROR) }
        password.fill('\u0000')
        _checkingPassword.value = false
    }

    fun unlock(password: CharArray) = viewModelScope.launch {
        if (_checkingPassword.value) { password.fill('\u0000'); return@launch }
        val failures = preferences.getInt(UNLOCK_FAILURES, 0)
        val wait = com.privatevault.app.security.UnlockThrottle.waitMillis(failures,
            preferences.getLong(UNLOCK_FAILED_AT, 0L), System.currentTimeMillis())
        if (wait > 0) {
            password.fill('\u0000')
            notify("Too many wrong passwords. Try again in ${com.privatevault.app.security.UnlockThrottle.describe(wait)}.", StatusKind.ERROR)
            return@launch
        }
        _checkingPassword.value = true
        runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { keyManager.unlock(password) } }
            .onSuccess {
                preferences.edit().remove(UNLOCK_FAILURES).remove(UNLOCK_FAILED_AT).apply()
                // The master password worked, so a Forgot it? from the lock screen no longer applies.
                forgotPasswordRequestedAt = 0L
                // An earlier wrong-password error must not stay on screen inside the unlocked vault.
                _notice.value?.takeIf { n -> n.text == wrongMasterPassword }?.let(::clearNotice)
                open(it)
                preparePinKey()
                _requestDailyBiometric.value = _securitySettings.value.masterPasswordIntervalMs > 0
                strengthenDriveBackupKey(password.copyOf(), it.copyOf())
                settleMasterPassword(password.copyOf())
                checkMasterPasswordAtUnlock(password.copyOf())
            }
            .onFailure {
                // A newer format or a Keystore failure is not a wrong password: retrying can't help.
                val newer = it is com.privatevault.app.security.UnsupportedVaultFormatException ||
                    it is com.privatevault.app.security.VaultKeyUnavailableException
                // Security review L-03: wrong passwords in a row slow down later tries, across restarts.
                if (!newer) preferences.edit().putInt(UNLOCK_FAILURES, (failures + 1).coerceAtMost(1000))
                    .putLong(UNLOCK_FAILED_AT, System.currentTimeMillis()).commit()
                notify(if (newer) it.message.orEmpty() else wrongMasterPassword, StatusKind.ERROR)
            }
        password.fill('\u0000')
        _checkingPassword.value = false
    }

    private val wrongMasterPassword = "That master password isn't right. Try again."
    private companion object {
        const val UNLOCK_FAILURES = "unlock_failures"
        const val UNLOCK_FAILED_AT = "unlock_failed_at"
        /** The vault ID while this managing phone owes its group a password check ([settleMasterPassword]). */
        const val MASTER_PASSWORD_CHECK_OWED = "master_password_check_owed"
        private const val MASTER_PASSWORD_SWITCH_FAILURES = "master_password_switch_failures"
        private const val MASTER_PASSWORD_SWITCH_FAILED_AT = "master_password_switch_failed_at"
    }

    /** In the background after an unlock: moves an older Drive backup key to the timed settings. */
    private fun strengthenDriveBackupKey(password: CharArray, vaultKey: ByteArray) = viewModelScope.launch {
        try { com.privatevault.app.backup.DriveBackupRunner.strengthenKey(getApplication(), password, vaultKey) }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { /* The old key keeps working; the next unlock tries again. */ }
        finally { password.fill('\u0000'); vaultKey.fill(0) }
    }

    fun requireMasterPasswordForBiometric() {
        val current = _status.value
        if (current is VaultStatus.Locked) _status.value = current.copy(canUseBiometric = false)
        notify("Enter your master password. Fingerprint or face unlock works again after that.", StatusKind.WARNING)
    }

    fun unlockWithBiometric(key: ByteArray) {
        _requestDailyBiometric.value = false
        viewModelScope.launch {
            runCatching { open(key) }
                .onFailure { key.fill(0); biometricGate.clearDailySession(); notify("Enter your master password. Fingerprint or face unlock works again after that.", StatusKind.WARNING) }
        }
    }

    private suspend fun open(key: ByteArray) {
        endKitReset()
        database?.close()
        sessionKey = key
        database = VaultDatabase.open(getApplication(), key)
        dao().convertCardFoldersToGroups()
        // Recently deleted keeps items for 30 days on this phone; older copies go now.
        runCatching { dao().purgeTrash() }
        checkRecoveryKitAtUnlock(key)
        val storedOptions = dao().settings()
        val options = when {
            storedOptions == null -> com.privatevault.app.data.VaultSettings(vaultId = UUID.randomUUID().toString())
            storedOptions.vaultId.isBlank() -> storedOptions.copy(vaultId = UUID.randomUUID().toString())
            else -> storedOptions
        }.let { it.copy(masterPasswordIntervalMs = com.privatevault.app.security.capMasterPasswordInterval(it.masterPasswordIntervalMs)) }
        if (storedOptions != null) {
            _lightMode.value = options.lightMode
            _nfcEnabled.value = options.nfcEnabled && nfcSupported
            preferences.edit().putBoolean("light_mode", _lightMode.value).putBoolean("nfc_enabled", _nfcEnabled.value).commit()
        }
        if (storedOptions != options) dao().saveSettings(options.copy(lightMode = _lightMode.value, nfcEnabled = _nfcEnabled.value))
        val db = requireNotNull(database)
        // Finishes a device identity change that starting a new group began but did not complete, before anything asks for
        // this device's identity: the old one would join the new group as a second device that never answers.
        val identityFinished = runCatching { db.reconcileDeviceIdentity(deviceIdentityStore) }.getOrDefault(false)
        val identity = deviceIdentityStore.getOrCreate()
        db.withTransaction {
            if (db.syncDao().membership(options.vaultId, identity.deviceId) == null) {
                db.syncDao().upsertMembership(com.privatevault.app.data.SyncMembershipEntity.from(
                    com.privatevault.app.sync.DeviceMembership(options.vaultId, identity.deviceId, "This device",
                        identity.publicKeyBase64Url, com.privatevault.app.sync.MemberStatus.ACTIVE,
                        identity.deviceId, 1, 1)))
            }
        }
        _securitySettings.value = options
        _status.value = VaultStatus.Unlocked
        refresh()
        // Only while this unlock is still the open one: a lock during refresh() wiped the key, and a kept draft that
        // doesn't open is deleted. After the items have loaded, because Restore looks up the item that was edited.
        if (sessionKey === key) editorDrafts.unlocked(key)
        // Website icons other devices shared: in memory only while unlocked. Icons of sites without a login or
        // passkey are deleted first.
        viewModelScope.launch {
            val icons = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.privatevault.app.data.SiteIconPurge.purge(db) }
                    .recoverCatching { db.syncedSiteIcons().all() }.getOrDefault(emptyList())
            }
            if (database === db && _status.value is VaultStatus.Unlocked)
                com.privatevault.app.sync.SyncedSiteIconCache.open(SITE_ICON_CACHE_OWNER, icons)
        }
        // Every photo in the vault, not only those the lists show: a locked item's are left out of its covered copy, and a
        // file that isn't in this list is deleted.
        // A lock while the lists loaded closed the database: then nothing is cleaned up, or known, and the next unlock does it.
        if (sessionKey !== key || database !== db) return
        val photos = runCatching { db.dao().allPhotos() }.getOrElse { if (database === db) throw it else return }
        photoStore.cleanupAbandonedRestore(photos.flatMap { listOf(it.encryptedFileName, it.encryptedThumbnailFileName) }.toSet())
        // unknown-types-v1: items a restore or a join kept aside, whose type this version reads now, join the vault.
        val setAsideKey = key.copyOf()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val added = runCatching { VaultBackupManager(getApplication(), db.dao(), photoStore).importSetAside(setAsideKey) }
                    .getOrDefault(0)
                if (added > 0) {
                    // Their photos and covers that waited in the sync history are tried on the next pass.
                    runCatching { lockedSyncStore.retrySetAside() }
                    if (database === db && _status.value is VaultStatus.Unlocked) refresh()
                }
            } finally { setAsideKey.fill(0) }
        }
        val photoUpgradeKey = key.copyOf()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.privatevault.app.sync.PhotoOrphanSweeper(db, photoStore).sweep() }
            // Security review L-10: photos from 2.3.x move to their own key, until the vault locks.
            try { runCatching { photoStore.upgradeToPhotoKey(photoUpgradeKey) { database === db && _status.value is VaultStatus.Unlocked } } }
            finally { photoUpgradeKey.fill(0) }
        }
        touch()
        // The sync window alarm comes back on every unlock too (SyncWindowScheduler.rearmOnOpen).
        com.privatevault.app.sync.SyncWindowScheduler.rearmOnOpen(getApplication())
        incomingSyncJob?.cancel()
        incomingSyncJob = viewModelScope.launch {
            // The rest of a new group that stopped halfway: the sync store follows the vault, without the old group.
            if (identityFinished || runCatching { db.reconcileDeviceIdentity(deviceIdentityStore) }.getOrDefault(false) ||
                runCatching { lockedSyncStore.holdsAnotherGroup(db) }.getOrDefault(false))
                runCatching { lockedSyncStore.publish(db) }
            completeRemovalIfNeeded(db)
            // H5: changes that arrived while locked apply right after unlock, then as soon as the sync
            // service queues one (a short pause lets a burst finish), with a 5 s check as a fallback.
            val queueEvents = com.privatevault.app.sync.LockedSyncStore.queueEvents
            var seen = -1L
            while (database === db && _status.value is VaultStatus.Unlocked) {
                if (seen >= 0 && kotlinx.coroutines.withTimeoutOrNull(5_000) { queueEvents.first { it != seen } } != null)
                    kotlinx.coroutines.delay(400)
                seen = queueEvents.value
                if (database !== db || _status.value !is VaultStatus.Unlocked) break
                completeRemovalIfNeeded(db)
                val membershipWaiting = lockedSyncStore.hasPendingMembership(db)
                if (lockedSyncStore.queuedCount() == 0 && !membershipWaiting && !lockedSyncStore.retryDue()) continue
                val syncKey = sessionKey?.copyOf() ?: break
                try {
                    val photoWaiting = lockedSyncStore.missingPhotos().isNotEmpty()
                    val applied = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        lockedSyncStore.applyQueued(db, syncKey)
                    }
                    if (applied > 0) runCatching {
                        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
                    }
                    if (!photoWaiting && lockedSyncStore.missingPhotos().isNotEmpty() && !backgrounded)
                        runCatching { com.privatevault.app.sync.LanSyncService.syncNow(getApplication()) }
                    if (database === db && _status.value is VaultStatus.Unlocked &&
                        (applied > 0 || membershipWaiting ||
                            lockedSyncStore.rejectedCount() != _rejectedSyncChanges.value)) refresh()
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) {
                    if (database === db && _status.value is VaultStatus.Unlocked)
                        notify("Some synced changes are waiting. Retry after unlocking.", StatusKind.WARNING)
                } finally { syncKey.fill(0) }
            }
        }
        // Cloud sync after unlock, then at the chosen interval while the app is in the foreground.
        // A new interval takes effect at once: the wait ends when the setting changes.
        cloudSyncJob?.cancel()
        cloudSyncJob = viewModelScope.launch {
            val runner = com.privatevault.app.sync.CloudSyncRunner
            runner.loadCheckInterval(getApplication())
            runner.refresh(getApplication())
            // C1: after Drive was connected, or a pass found the drive emptied, the relay folder is
            // rebuilt from the vault so the next pass can upload every change the drive lacks.
            suspend fun refillRelay(): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { lockedSyncStore.refillRelayIfNeeded(db) }.getOrDefault(false)
            }
            refillRelay()
            // H4: Drive connected before this version gets its background check here (and after the update).
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.privatevault.app.sync.CloudSyncJob.schedulePeriodic(getApplication()) }
            }
            runner.request(getApplication())
            launch {
                runner.status.collect { status ->
                    if (!status.syncing && database === db && refillRelay()) runner.request(getApplication())
                }
            }
            while (database === db && _status.value is VaultStatus.Unlocked) {
                val every = runner.checkInterval.value
                val changed = kotlinx.coroutines.withTimeoutOrNull(if (every > 0) every else Long.MAX_VALUE) {
                    runner.checkInterval.first { it != every }
                }
                if (changed == null && every > 0 && !backgrounded) runner.request(getApplication())
            }
        }
        // A pending appearance is written at unlock and whenever a sync pass starts or a peer's
        // handshake features arrive (the state flow delivers its current value at once).
        appearanceSyncJob?.cancel()
        appearanceSyncJob = viewModelScope.launch {
            com.privatevault.app.sync.AppearanceSync.requests.collect {
                if (database === db && _status.value is VaultStatus.Unlocked) {
                    publishAppearance()
                    refreshSyncScheduleGate()
                    refreshLockCode(db)
                }
            }
        }
        // Google Drive backup: checked shortly after unlock, then every few minutes while the vault
        // is unlocked and on screen. The vault data can be read only while it is unlocked.
        driveBackupJob?.cancel()
        driveBackupJob = viewModelScope.launch {
            com.privatevault.app.backup.DriveBackupRunner.load(getApplication())
            // SYNC-1: a due backup starts from this unlock even if the app is left or locked right away.
            sessionKey?.copyOf()?.let { com.privatevault.app.backup.DriveBackupRunner.requestAfterUnlock(getApplication(), it) }
            delay(DRIVE_BACKUP_FIRST_CHECK_MS)
            while (database === db && _status.value is VaultStatus.Unlocked) {
                if (!backgrounded) requestDriveBackup(force = false)
                delay(DRIVE_BACKUP_CHECK_MS)
            }
        }
    }

    /** Hands a copy of the vault key to the backup runner, which clears it. Does nothing while locked. */
    private fun requestDriveBackup(force: Boolean) {
        val db = database ?: return
        val key = sessionKey?.copyOf() ?: return
        com.privatevault.app.backup.DriveBackupRunner.request(getApplication(),
            VaultBackupManager(getApplication(), db.dao(), photoStore), key, force)
    }

    fun dailyBiometricEncryptionCipher(): Cipher? = runCatching {
        biometricGate.dailyEncryptionCipher(_securitySettings.value.masterPasswordIntervalMs) }
        .onFailure { notify("Fingerprint or face unlock isn't available. Use the master password next time.", StatusKind.WARNING) }
        .getOrNull()

    fun enableDailyBiometric(cipher: Cipher) {
        val key = sessionKey ?: return
        val interval = _securitySettings.value.masterPasswordIntervalMs
        if (interval == 0L) { _requestDailyBiometric.value = false; return }
        runCatching { biometricGate.enableDailySession(cipher, key, interval) }
            .onSuccess { _requestDailyBiometric.value = false; notify("Fingerprint or face unlock is on for the interval you chose.", StatusKind.SUCCESS) }
            .onFailure { biometricGate.clearDailySession(); _requestDailyBiometric.value = false; notify("Couldn't turn on fingerprint or face unlock. Use the master password next time.", StatusKind.ERROR) }
    }

    fun skipDailyBiometric() { _requestDailyBiometric.value = false }

    /**
     * Finish setting up: turns on fingerprint or face unlock from the open vault. As after a password unlock, the
     * session starts only after the master password: [password] is checked against this vault's key, then the
     * fingerprint prompt follows ([requestDailyBiometric]). False for a wrong password.
     */
    suspend fun turnOnFingerprintUnlock(password: CharArray): Boolean {
        try {
            if (_checkingPassword.value || _status.value !is VaultStatus.Unlocked) return false
            val matches = isMasterPassword(password)
            if (matches && _securitySettings.value.masterPasswordIntervalMs > 0) _requestDailyBiometric.value = true
            return matches
        } catch (failure: IllegalStateException) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            notify(failure.userMessage(lockText(R.string.pins_password_failed)), StatusKind.ERROR)
            return false
        } finally {
            password.fill('\u0000')
        }
    }

    fun lock(reason: LockReason) {
        incomingSyncJob?.cancel()
        cloudSyncJob?.cancel()
        driveBackupJob?.cancel()
        _driveBackups.value = null
        cancelDriveBackupCheck()
        appearanceSyncJob?.cancel()
        com.privatevault.app.sync.RemoteEntryChanges.clear()
        // A remembered "just signed in" login must not outlive a lock.
        com.privatevault.app.autofill.RecentLoginFills.clear()
        com.privatevault.app.autofill.SignInUnlock.end()
        // "Lock now" also ends Quick copy. Background and inactivity locks of this app leave it alone: Quick copy is a
        // separate session, and it must not end while you paste on a payment page. It has its own 3-minute limit.
        if (reason == LockReason.MANUAL) com.privatevault.app.QuickCopySession.end(getApplication())
        // A copied value leaves the clipboard on "Lock now" and screen off, even when the vault was already locked.
        if (com.privatevault.app.security.lockClearsClipboard(reason))
            com.privatevault.app.security.ClipboardGuard.clearIfPending(getApplication())
        devicePairing.cancel()
        cancelPasswordImport()
        cancelPasswordDuplicateReview()
        cancelCredentialTransfer()
        cancelRestore()
        clearCamera()
        cancelNfcScan()
        externalFlowActive = false
        externalReturnPending = false
        clearJoinSetupPassword()
        _weakMasterPasswordPrompt.value = false
        backgroundJob?.cancel()
        backgroundDeadline = null
        closeRecoveryKit()
        if (_status.value !is VaultStatus.Unlocked) return
        inactivityJob?.cancel()
        database?.close()
        database = null
        _entries.value = emptyList()
        _pins.value = emptyList()
        lastWatchAccounts = null
        _passkeys.value = emptyList()
        _passkeyPage.value = PasskeyPageData()
        _trash.value = emptyList()
        _passkeyTrash.value = emptyList()
        com.privatevault.app.sync.SyncedSiteIconCache.close(SITE_ICON_CACHE_OWNER)
        // Cover pictures in lists are decoded photos: they never outlive the open vault.
        CoverThumbnails.clear()
        _loaded.value = false
        _groups.value = emptyList()
        _pairedDevices.value = emptyList()
        _localSyncDevice.value = null
        _canRemoveOnlyPeer.value = false
        _lostManager.value = null
        _syncManagerDeviceId.value = null
        _authorityTransfer.value = null
        _lastAuthorityTransfer.value = null
        _masterPasswordSwitch.value = null
        _syncSchedule.value = null
        _canHostDevicePairing.value = false
        _syncConflicts.value = emptyList()
        _rejectedSyncChanges.value = 0
        // Unsaved editor changes are sealed under the vault key before it is wiped; a restored backup drops them.
        editorDrafts.lock(sessionKey, keep = reason != LockReason.RESTORED)
        // After the draft, which asks it whether the item was locked.
        locks.vaultLocked()
        com.privatevault.app.security.SetupLinks.vaultLocked()
        sessionKey?.fill(0)
        sessionKey = null
        _requestDailyBiometric.value = false
        _status.value = VaultStatus.Locked(reason, biometricGate.hasValidDailySession)
    }

    fun touch() {
        if (_status.value !is VaultStatus.Unlocked || backgrounded || externalReturnPending || externalFlowActive) return
        lastActivityElapsed = android.os.SystemClock.elapsedRealtime()
        scheduleInactivity()
    }

    fun touchFromUser() {
        externalReturnPending = false
        touch()
    }

    private fun scheduleInactivity() {
        if (_status.value !is VaultStatus.Unlocked) return
        inactivityJob?.cancel()
        inactivityDeadline = lastActivityElapsed + _securitySettings.value.inactivityTimeoutMs
        val remaining = inactivityDeadline - android.os.SystemClock.elapsedRealtime()
        if (remaining <= 0) { lock(LockReason.INACTIVITY); return }
        inactivityJob = viewModelScope.launch {
            editorDrafts.waitForLock(remaining)
            // Locking cancels pairing, which closes the QR listener while the other device is still
            // scanning or receiving. Pairing has its own two-minute expiry, so it counts as activity.
            if (devicePairingActive()) {
                lastActivityElapsed = android.os.SystemClock.elapsedRealtime()
                scheduleInactivity()
            } else lock(LockReason.INACTIVITY)
        }
    }

    private fun devicePairingActive() =
        devicePairing.state.value.stage in setOf("offering", "connecting", "confirm", "transferring")

    fun onAppBackgrounded() {
        backgrounded = true
        endKitReset()
        runCatching { com.privatevault.app.sync.LanSyncService.onAppLeft(getApplication()) }
        if (_status.value !is VaultStatus.Unlocked) return
        sessionKey?.let(editorDrafts::keepCopy)
        val now = android.os.SystemClock.elapsedRealtime()
        // A picker or camera that Nuvori opened is part of using the item; anything else locks it again.
        if (!externalFlowActive) locks.closeAll()
        if (externalFlowActive) externalReturnPending = true
        val deadline = com.privatevault.app.security.backgroundLockDeadline(now, inactivityDeadline, externalFlowActive, _securitySettings.value.backgroundTimeoutMs)
        // A picker that Nuvori opened counts as time in the app: only [deadline] may lock, not the inactivity timer.
        if (externalFlowActive) inactivityJob?.cancel()
        externalFlowActive = false
        backgroundDeadline = deadline
        if (deadline <= now) { lock(LockReason.BACKGROUND); return }
        backgroundJob?.cancel()
        val pickerOpen = externalReturnPending
        backgroundJob = viewModelScope.launch {
            delay((deadline - now).coerceAtLeast(0L))
            // The picker limit ended: say "after inactivity", as the person never left Nuvori.
            lock(if (pickerOpen) LockReason.INACTIVITY else LockReason.BACKGROUND)
        }
    }

    fun onAppForegrounded() {
        val now = android.os.SystemClock.elapsedRealtime()
        // Back from a picker that Nuvori opened, in time: the time in the picker counted as activity.
        if (_status.value is VaultStatus.Unlocked && externalReturnPending && backgroundDeadline?.let { now < it } == true) {
            lastActivityElapsed = now
            inactivityDeadline = now + _securitySettings.value.inactivityTimeoutMs
            externalReturnPending = false
        }
        if (_status.value is VaultStatus.Unlocked && now >= inactivityDeadline) lock(LockReason.INACTIVITY)
        if (backgroundDeadline?.let { now >= it } == true) lock(if (externalReturnPending) LockReason.INACTIVITY else LockReason.BACKGROUND)
        backgroundJob?.cancel()
        backgroundDeadline = null
        backgrounded = false
        // Opening Nuvori syncs on its own (Wi-Fi and Google Drive), locked or not, unless turned off.
        com.privatevault.app.sync.LanSyncService.syncOnOpen(getApplication())
        if (_status.value is VaultStatus.Unlocked) {
            editorDrafts.dropCopy()
            scheduleInactivity()
            com.privatevault.app.sync.CloudSyncRunner.request(getApplication())
        }
        val activeDatabase = database
        if (activeDatabase != null && _status.value is VaultStatus.Unlocked) viewModelScope.launch {
            // Autofill's separate authenticated activity can save while this screen is away.
            runCatching {
                val turn = ++refreshStarted
                val key = requireNotNull(sessionKey).copyOf()
                val lock = try { locks.load(activeDatabase, key) } finally { key.fill(0) }
                val current = activeDatabase.dao().screenEntries(lock.state)
                val pinItems = activeDatabase.dao().pinItems()
                val opened = locks.readOpened(activeDatabase)
                if (database === activeDatabase && _status.value is VaultStatus.Unlocked && turn > refreshShown) {
                    refreshShown = turn
                    _entries.value = current
                    _pins.value = pinItems
                    showLocks(lock, current, opened)
                }
            }
        }
    }

    /** Saves [entry]; [notice] replaces the usual "Note updated" (Untick all says "All unticked", as on Windows). */
    fun saveEntry(entry: VaultEntry, groupIds: Set<String>, notice: String? = null) = securedLaunch("Couldn't save that entry.") {
        val open = locks.isOpenNow(entry.id)
        refusePin(entry.type)
        if (entry.type == com.privatevault.app.data.EntryType.AUTHENTICATOR) {
            com.privatevault.app.security.Totp.validate(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, entry.totpPeriod)
        }
        val existed = dao().entry(entry.id) != null
        saveLocalEntry(entry, groupIds, open)
        refresh()
        notify(notice ?: "${entry.type.noticeName()} ${if (existed) "updated" else "saved"}", StatusKind.SUCCESS)
    }

    internal fun saveEntryWithPhotos(entry: VaultEntry, groupIds: Set<String>, drafts: List<DraftPhoto>) = securedLaunch("Couldn't save that entry.") {
        val open = locks.isOpenNow(entry.id) || locks.keepDraftOpen(entry)
        val remaining = drafts.toMutableList()
        val key = requireNotNull(sessionKey).copyOf()
        var existed = false
        var photosFailed = false
        try {
            refusePin(entry.type)
            if (entry.type == com.privatevault.app.data.EntryType.AUTHENTICATOR) {
                com.privatevault.app.security.Totp.validate(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, entry.totpPeriod)
            }
            existed = dao().entry(entry.id) != null
            saveLocalEntry(entry, groupIds, open)
            // A copy of an open locked note stays open as it is saved, as an edited one does.
            if (!existed && open) locks.showSaved(entry.id)
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val writer = com.privatevault.app.sync.LocalPhotoChangeWriter(requireNotNull(database), deviceIdentityStore,
                        lockedSyncStore.photoBlobs, photoStore)
                    for (draft in drafts) {
                        writer.save(VaultPhoto(draft.id, entry.id, draft.encryptedFileName, draft.encryptedThumbnailFileName), key)
                        remaining.remove(draft)
                    }
                }
            } catch (failure: Exception) {
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                photosFailed = true
                dropUnaddedNotePhotos(entry, groupIds, remaining.map { it.id }, open || !existed)
                notify("Entry saved, but some photos could not be added. Open the entry to add them again.", StatusKind.WARNING)
            }
        } finally {
            remaining.forEach(::discardDraftPhoto)
            key.fill(0)
            refresh()
        }
        if (!photosFailed) notify("${entry.type.noticeName()} ${if (existed) "updated" else "saved"}", StatusKind.SUCCESS)
    }

    /**
     * A note keeps no place for a photo that couldn't be added (spec note-photo-block.md, section 4): the note
     * is saved again without those photos' blocks, so no device shows an empty spot for them.
     */
    private suspend fun dropUnaddedNotePhotos(entry: VaultEntry, groupIds: Set<String>, photoIds: List<String>, open: Boolean) {
        if (entry.type != com.privatevault.app.data.EntryType.NOTE || photoIds.isEmpty()) return
        val note = com.privatevault.app.notes.RichNotes.load(entry)
        if (note.source != com.privatevault.app.notes.RichNoteSource.RICH) return
        val placed = com.privatevault.app.notes.RichNotes.placedPhotoIds(note.document)
        if (photoIds.none { it in placed }) return
        try {
            saveLocalEntry(com.privatevault.app.notes.RichNotes.applyTo(entry,
                com.privatevault.app.notes.RichNotes.withoutPhotos(note.document, photoIds)), groupIds, open)
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
        }
    }

    fun refreshAutofillCopy() = securedLaunch { refresh() }

    fun importAuthenticatorAccounts(accounts: List<com.privatevault.app.security.TotpSetup>) = securedLaunch("Couldn't import the accounts.") {
        require(accounts.isNotEmpty() && accounts.size <= com.privatevault.app.security.MAX_IMPORTED_CODES)
        // Large exports go in parts, one transaction each. A part that fails leaves the earlier ones saved, and
        // importing the file again shows them as already saved.
        val result = requireNotNull(database).let { db ->
            accounts.chunked(com.privatevault.app.security.CODE_IMPORT_BATCH).map { batch ->
                db.captureEntryUpserts(deviceIdentityStore, requireNotNull(sessionKey)) {
                    importAuthenticatorAccounts(batch)
                }
            }.reduce { a, b -> com.privatevault.app.data.AuthenticatorImportResult(a.added + b.added, a.alreadySaved + b.alreadySaved, a.conflicts + b.conflicts) }
        }
        refresh()
        notify("Imported ${quantity(result.added, "authenticator account")}. ${result.alreadySaved} already saved. ${quantity(result.conflicts, "conflict")} skipped.",
            when {
                result.conflicts > 0 -> StatusKind.WARNING
                result.added == 0 -> StatusKind.INFO
                else -> StatusKind.SUCCESS
            })
    }

    fun refreshPasskeys() = securedLaunch {
        _passkeys.value = dao().passkeySummaries()
        com.privatevault.app.passkeys.PasskeySiteIndexStore.refresh(getApplication()) { dao().passkeySummaries().map { it.rpId } }
        val history = requireNotNull(database).passkeyHistory()
        val usage = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.privatevault.app.security.ItemUsageStore.snapshot(getApplication())
        }
        _passkeyPage.value = PasskeyPageData(history.passkeyInfos(), history.origins().associateBy { it.passkeyId },
            history.recent(com.privatevault.app.data.PasskeyOrigins.MAX_EVENTS), usage)
    }

    /** Empties the passkey ledger on this device. The passkeys and their creating apps stay. */
    fun clearPasskeyHistory() = securedLaunch("Couldn't clear the passkey history.") {
        requireNotNull(database).passkeyHistory().clear()
        refreshPasskeys()
        notify("Passkey history cleared", StatusKind.SUCCESS)
    }

    /**
     * Sign-in methods that Nuvori for Windows remembered and sync brought here, most recently used first. Empty while
     * the vault is locked. Collect it only from unlocked screens.
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    internal val signInMethods: kotlinx.coroutines.flow.StateFlow<List<com.privatevault.app.data.SignInMethod>> by lazy {
        _status.flatMapLatest { status ->
            val db = database
            if (status !is VaultStatus.Unlocked || db == null) kotlinx.coroutines.flow.flowOf(emptyList())
            else db.signInMethods().observe().catch { emit(emptyList()) }
        }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000), emptyList())
    }

    /** Forgets one sign-in method here and in the sync group (a delete waits while the group cannot read it yet). */
    fun deleteSignInMethod(method: com.privatevault.app.data.SignInMethod) = securedLaunch("Couldn't forget that sign-in method.") {
        val db = requireNotNull(database) { "Vault is locked" }
        val key = requireNotNull(sessionKey).copyOf()
        val written = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.privatevault.app.sync.SignInMethodSync.delete(db, deviceIdentityStore, lockedSyncStore, key, method)
            }
        } finally { key.fill(0) }
        if (written) com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
        notify("Sign-in method forgotten", StatusKind.SUCCESS)
    }

    fun deletePasskey(id: String) = securedLaunch("Couldn't delete that passkey.") {
        val passkey = requireNotNull(dao().allPasskeys().firstOrNull { it.id == id }) { "Passkey is missing" }
        com.privatevault.app.sync.LocalPasskeyChangeWriter(requireNotNull(database), deviceIdentityStore)
            .delete(passkey, requireNotNull(sessionKey))
        // L2: the removal goes to the other devices now, not at the next unlock.
        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), requireNotNull(database))
        refreshPasskeys()
        notify(getApplication<Application>().getString(R.string.passkey_trash_deleted_notice), StatusKind.SUCCESS)
    }

    fun markOpened(id: String) = securedLaunch {
        dao().markOpened(id, System.currentTimeMillis())
        refresh()
    }

    fun toggleFavorite(entry: VaultEntry): Job = securedLaunch("Couldn't update favorites.") {
        val current = requireNotNull(dao().entry(entry.id)) { "Entry is missing" }
        refusePin(current.entry.type)
        val favorite = !current.entry.favorite
        saveLocalEntry(current.entry.copy(favorite = favorite), current.groups.map { it.id }.toSet())
        refresh()
        // Notes say "Pin" where other items say "favorite".
        val note = current.entry.type == EntryType.NOTE
        val message = when {
            note -> getApplication<Application>().getString(if (favorite) R.string.notebook_pinned_done else R.string.notebook_unpinned_done)
            favorite -> "Added to favorites"
            else -> "Removed from favorites"
        }
        notify(message, StatusKind.SUCCESS, "Undo") {
            if (_status.value is VaultStatus.Unlocked) toggleFavorite(current.entry)
        }
    }

    /**
     * "Also use on": links [origin], the website that lists this login's Android app as its own
     * ([com.privatevault.app.security.AppWebsiteCheck]), so the login fills there too. Only this login changes, as
     * Add a website in the editor would change it.
     */
    fun linkAppWebsite(entry: VaultEntry, origin: String): Job = securedLaunch(getApplication<Application>().getString(R.string.app_logins_link_failed)) {
        require(com.privatevault.app.security.httpsOrigin(origin) == origin) { "Not a website" }
        val current = requireNotNull(dao().entry(entry.id)) { "Entry is missing" }
        val linked = com.privatevault.app.security.withLinkedWebsite(current.entry.autofillOrigins, origin)
        saveLocalEntry(current.entry.copy(autofillOrigins = linked), current.groups.map { it.id }.toSet())
        refresh()
        notify(getApplication<Application>().getString(R.string.app_logins_linked, com.privatevault.app.security.websiteLabel(origin)), StatusKind.SUCCESS)
    }

    fun duplicateEntry(item: EntryWithDetails) = securedLaunch("Couldn't create a copy.") {
        val open = locks.isOpenNow(item.entry.id)
        // As the vault holds it: the screen's copy of a locked item has nothing in it.
        val source = requireNotNull(dao().entry(item.entry.id)) { "Entry is missing" }.entry
        refusePin(source.type)
        if (!open) locks.requireOpen(source)
        require(source.type != com.privatevault.app.data.EntryType.AUTHENTICATOR) { "Add each authenticator using its own setup key." }
        val duplicate = source.copy(
            id = UUID.randomUUID().toString(),
            title = com.privatevault.app.forms.copyName(source.title),
            primaryValue = if (source.type == com.privatevault.app.data.EntryType.CARD) "" else source.primaryValue,
            secondaryValue = "",
            // A note's fourth value is its formatting (notes/RichNote.kt); a card's is its CVV.
            fourthValue = if (source.type == com.privatevault.app.data.EntryType.NOTE) source.fourthValue else "",
            linkedAuthenticatorId = "",
            favorite = false,
            lastOpenedAt = 0,
            sortOrder = System.currentTimeMillis(),
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        saveLocalEntry(duplicate, item.groups.map { it.id }.toSet())
        refresh()
        notify("Copy created", StatusKind.SUCCESS)
    }

    fun deleteEntry(item: EntryWithDetails) = securedLaunch("Couldn't delete that entry.") {
        // Asked first: the page closes as this starts, and its item with it.
        val open = locks.isOpenNow(item.entry.id)
        // Its photos too, which the screen's copy of a locked item doesn't have.
        val stored = requireNotNull(dao().entry(item.entry.id)) { "Entry is missing" }
        if (!open) locks.requireOpen(stored.entry)
        com.privatevault.app.sync.LocalEntryChangeWriter(requireNotNull(database), deviceIdentityStore)
            .delete(stored.entry, requireNotNull(sessionKey))
        stored.photos.forEach {
            photoStore.delete(it.encryptedFileName)
            if (it.encryptedThumbnailFileName.isNotBlank()) photoStore.delete(it.encryptedThumbnailFileName)
        }
        refresh()
        notify("${item.entry.type.noticeName()} deleted", StatusKind.SUCCESS)
    }

    /**
     * Saves a new group. The caller makes it, so it knows the id: once this job ends, the group is in [groups], or an
     * error was shown and it isn't. No notice when it worked: the group's page, or its row in the chooser, shows it.
     */
    fun addGroup(group: VaultGroup): Job = securedLaunch("Couldn't save that group.") {
        require(group.name.isNotBlank() && group.folderType == null) { "Enter a group name." }
        saveLocalGroup(group.copy(name = group.name.trim(), notes = group.notes.trim()))
        refresh()
    }

    fun addFolder(name: String, type: com.privatevault.app.data.EntryType) = securedLaunch("Couldn't save that folder.") {
        require(name.isNotBlank()) { "Enter a folder name." }
        require(type != com.privatevault.app.data.EntryType.CARD) { "Cards do not use folders." }
        saveLocalGroup(VaultGroup(name = name.trim(), folderType = type))
        refresh()
        notify("Folder created", StatusKind.SUCCESS)
    }

    fun renameFolder(folder: VaultGroup, name: String) = securedLaunch("Couldn't save that folder.") {
        require(folder.folderType != null && name.isNotBlank()) { "Enter a folder name." }
        saveLocalGroup(folder.copy(name = name.trim()))
        refresh()
        notify("Folder renamed", StatusKind.SUCCESS)
    }

    fun deleteGroup(group: VaultGroup) = securedLaunch(if (group.folderType != null) "Couldn't delete that folder." else "Couldn't delete that group.") {
        com.privatevault.app.sync.LocalGroupChangeWriter(requireNotNull(database), deviceIdentityStore)
            .delete(group, requireNotNull(sessionKey))
        refresh()
        notify(if (group.folderType != null) "Folder deleted" else "Group deleted", StatusKind.SUCCESS)
    }

    fun editGroup(group: VaultGroup, name: String, notes: String) = securedLaunch("Couldn't save that group.") {
        require(name.isNotBlank()) { "Enter a group name." }
        saveLocalGroup(group.copy(name = name.trim(), notes = notes.trim()))
        refresh()
        notify("Group updated", StatusKind.SUCCESS)
    }

    /** Puts the items [add] in the group and takes [remove] out of it. Only these change: see [changeMemberships]. */
    fun changeGroupItems(groupId: String, add: Set<String>, remove: Set<String>): Job = securedLaunch("Couldn't save that group.") {
        require(_groups.value.any { it.id == groupId }) { getApplication<Application>().getString(R.string.groups_gone) }
        changeMemberships(add + remove) { id -> if (id in add) setOf(groupId) to emptySet<String>() else emptySet<String>() to setOf(groupId) }
        refresh()
        notify(getApplication<Application>().getString(R.string.groups_saved_group), StatusKind.SUCCESS)
    }

    /** Puts one item in the groups [add] and takes it out of [remove], from its page. */
    fun changeItemGroups(entryId: String, add: Set<String>, remove: Set<String>): Job = securedLaunch("Couldn't save its groups.") {
        changeMemberships(setOf(entryId)) { add to remove }
        refresh()
        notify(getApplication<Application>().getString(R.string.groups_saved_item), StatusKind.SUCCESS)
    }

    /** "Remove from group" on a group's page, with Undo. The item itself stays as it is. */
    fun removeFromGroup(entryId: String, group: VaultGroup): Job = securedLaunch("Couldn't save that group.") {
        changeMemberships(setOf(entryId)) { emptySet<String>() to setOf(group.id) }
        refresh()
        notify(getApplication<Application>().getString(R.string.groups_removed, group.name), StatusKind.SUCCESS, "Undo") {
            if (_status.value is VaultStatus.Unlocked) securedLaunch("Couldn't save that group.") {
                changeMemberships(setOf(entryId)) { setOf(group.id) to emptySet<String>() }
                refresh()
            }
        }
    }

    /**
     * Writes each item's groups as its own signed change, in one transaction: [change] gives the groups to add an item to
     * and to take it out of. Read from the vault now, not from the screen, so memberships and edits that arrived by sync
     * meanwhile stay, and items or groups deleted meanwhile are skipped. The items keep their dates (saveMembership).
     */
    private suspend fun changeMemberships(entryIds: Set<String>, change: (String) -> Pair<Set<String>, Set<String>>) {
        val db = requireNotNull(database) { "Vault is locked" }
        val key = requireNotNull(sessionKey)
        db.withTransaction {
            val known = db.dao().allGroups().mapTo(HashSet()) { it.id }
            val writer = com.privatevault.app.sync.LocalEntryChangeWriter(db, deviceIdentityStore)
            entryIds.forEach { id ->
                val item = db.dao().entry(id) ?: return@forEach
                // A PIN is in no group.
                if (item.entry.type == EntryType.PIN) return@forEach
                val current = item.groups.map { it.id }.toSet()
                val (add, remove) = change(id)
                val next = com.privatevault.app.groups.GroupTicks.apply(current, add, remove, known)
                if (next != current) writer.saveMembership(item.entry, next, key)
            }
        }
    }

    /** The photos of a locked item are part of what it holds: they change only while it is open. */
    private suspend fun requireOpenItem(entryId: String) { dao().entryRow(entryId)?.let(locks::requireOpen) }

    fun addPhoto(entryId: String, uri: Uri) = securedLaunch("Couldn't add that photo.") {
        requireOpenItem(entryId)
        val key = requireNotNull(sessionKey).copyOf()
        val id = UUID.randomUUID().toString()
        val name = "$id.vaultphoto"
        val thumbnailName = "$id.vaultthumb"
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    getApplication<Application>().contentResolver.openInputStream(uri).use { input ->
                        requireNotNull(input) { "Couldn't open that image." }
                        photoStore.encrypt(input, name, key)
                    }
                    photoStore.createThumbnail(name, thumbnailName, key)
                    com.privatevault.app.sync.LocalPhotoChangeWriter(requireNotNull(database), deviceIdentityStore,
                        lockedSyncStore.photoBlobs, photoStore).save(VaultPhoto(id, entryId, name, thumbnailName), key)
                } catch (failure: Exception) {
                    photoStore.delete(name); photoStore.delete(thumbnailName)
                    throw failure
                }
            }
        } finally { key.fill(0) }
        refresh()
        notify("Photo added", StatusKind.SUCCESS)
    }

    internal suspend fun stagePhoto(uri: Uri): DraftPhoto {
        val key = requireNotNull(sessionKey).copyOf()
        val id = UUID.randomUUID().toString()
        val draft = DraftPhoto(id, "draft-$id.vaultphoto", "draft-$id.vaultthumb")
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "Couldn't open that image." }
                    photoStore.encrypt(input, draft.encryptedFileName, key)
                }
                photoStore.createThumbnail(draft.encryptedFileName, draft.encryptedThumbnailFileName, key)
            }
            return draft
        } catch (failure: Throwable) {
            discardDraftPhoto(draft)
            throw failure
        } finally { key.fill(0) }
    }

    internal suspend fun finishDraftCamera(success: Boolean): DraftPhoto? {
        externalFlowActive = false
        if (success && _status.value !is VaultStatus.Unlocked) notify(PickerResults.lockedNotice(PickerAction.PHOTO, true), StatusKind.WARNING)
        return try {
            if (success && _status.value is VaultStatus.Unlocked) pendingCameraUri?.let { stagePhoto(it) } else null
        } finally { clearCamera() }
    }

    internal fun discardDraftPhoto(draft: DraftPhoto) {
        photoStore.delete(draft.encryptedFileName)
        photoStore.delete(draft.encryptedThumbnailFileName)
    }

    internal fun loadDraftThumbnail(draft: DraftPhoto): ByteArray? = runCatching {
        photoStore.decryptedBytes(draft.encryptedThumbnailFileName, requireNotNull(sessionKey))
    }.getOrNull()

    fun deletePhoto(photo: VaultPhoto) = securedLaunch("Couldn't delete that photo.") {
        requireOpenItem(photo.entryId)
        val key = requireNotNull(sessionKey).copyOf()
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.privatevault.app.sync.LocalPhotoChangeWriter(requireNotNull(database), deviceIdentityStore,
                    lockedSyncStore.photoBlobs, photoStore).delete(photo, key)
                photoStore.delete(photo.encryptedFileName)
                if (photo.encryptedThumbnailFileName.isNotBlank()) photoStore.delete(photo.encryptedThumbnailFileName)
            }
        } finally { key.fill(0) }
        // A photo placed in a note leaves its text too (spec note-photo-block.md, section 5).
        dao().entry(photo.entryId)?.takeIf { it.entry.type == com.privatevault.app.data.EntryType.NOTE }?.let { owner ->
            val note = com.privatevault.app.notes.RichNotes.load(owner.entry)
            if (note.source == com.privatevault.app.notes.RichNoteSource.RICH &&
                photo.id in com.privatevault.app.notes.RichNotes.placedPhotoIds(note.document))
                saveLocalEntry(com.privatevault.app.notes.RichNotes.applyTo(owner.entry,
                    com.privatevault.app.notes.RichNotes.withoutPhotos(note.document, listOf(photo.id))), owner.groups.map { it.id }.toSet(), open = true)
        }
        refresh()
        notify("Photo deleted", StatusKind.SUCCESS)
    }

    /** A locked item's photos are read only while it is open. */
    private fun mayShow(photo: VaultPhoto) = !locks.shutsNow(photo.entryId) || locks.isOpenNow(photo.entryId)

    /** The photo's record as the vault holds it now, from the lists or the opened item. */
    internal fun photoNow(photo: VaultPhoto): VaultPhoto? = (locks.opened.value?.takeIf { it.entry.id == photo.entryId }
        ?: _entries.value.firstOrNull { it.entry.id == photo.entryId })?.photos?.firstOrNull { it.id == photo.id }

    fun loadPhoto(photo: VaultPhoto): ByteArray? = runCatching {
        require(mayShow(photo))
        photoStore.decryptedBytes(photo.encryptedFileName, requireNotNull(sessionKey))
    }.getOrNull()

    fun loadThumbnail(photo: VaultPhoto): ByteArray? = runCatching {
        require(mayShow(photo))
        val file = photo.encryptedThumbnailFileName.ifBlank { photo.encryptedFileName }
        photoStore.decryptedBytes(file, requireNotNull(sessionKey))
    }.getOrNull()

    fun setCoverPhoto(photo: VaultPhoto) = securedLaunch("Couldn't set the cover photo.") {
        requireOpenItem(photo.entryId)
        val key = requireNotNull(sessionKey).copyOf()
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.privatevault.app.sync.LocalPhotoChangeWriter(requireNotNull(database), deviceIdentityStore,
                    lockedSyncStore.photoBlobs, photoStore).setCover(photo, key)
            }
        } finally { key.fill(0) }
        // Chosen here: lists on this phone may show it, however old the photo (CoverRules.listed).
        CoverListSetting.markChosen(getApplication<Application>(), photo.id)
        refresh()
        notify("Cover photo set", StatusKind.SUCCESS)
    }

    /** Show in lists: a cover from before covers in lists, chosen again on this phone. Nothing syncs. */
    fun showCoverInLists(photo: VaultPhoto) {
        CoverListSetting.markChosen(getApplication<Application>(), photo.id)
        notify(getApplication<Application>().getString(R.string.covers_shown_in_lists), StatusKind.SUCCESS)
    }

    fun transformPhoto(photo: VaultPhoto, rotateDegrees: Float = 0f, crop: com.privatevault.app.security.PhotoCrop? = null) = securedLaunch("Couldn't update that photo.") {
        requireOpenItem(photo.entryId)
        val version = UUID.randomUUID().toString()
        val imageName = "$version.vaultphoto"
        val thumbnailName = "$version.vaultthumb"
        val key = requireNotNull(sessionKey).copyOf()
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    photoStore.transform(photo.encryptedFileName, imageName, thumbnailName,
                        key, rotateDegrees, crop)
                    com.privatevault.app.sync.LocalPhotoChangeWriter(requireNotNull(database), deviceIdentityStore,
                        lockedSyncStore.photoBlobs, photoStore).save(photo.copy(encryptedFileName = imageName,
                            encryptedThumbnailFileName = thumbnailName), key)
                } catch (failure: Exception) {
                    photoStore.delete(imageName); photoStore.delete(thumbnailName)
                    throw failure
                }
            }
        } finally { key.fill(0) }
        refresh()
        notify(if (crop != null) "Photo cropped" else "Photo rotated", StatusKind.SUCCESS)
    }

    fun changePassword(current: CharArray, replacement: CharArray) = securedLaunch("Couldn't change the master password. Check your current password.") {
        try {
            requireStrongMasterPassword(replacement)
            val db = requireNotNull(database)
            val vaultId = requireNotNull(db.dao().settings()).vaultId
            val group = passwordChangeGroup(db, vaultId)
            require(isMasterPassword(current)) { "That isn't your current master password. Try again." }
            // Saved before the change: if the check isn't written, the next unlock with the new password writes it.
            if (group != null) preferences.edit().putString(MASTER_PASSWORD_CHECK_OWED, vaultId).commit()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { keyManager.changePassword(current, replacement) }
            val checkSaved = group == null || runCatching {
                val key = requireNotNull(sessionKey).copyOf()
                try { writeMasterPasswordCheck(db, key, group, replacement) } finally { key.fill(0) }
                preferences.edit().remove(MASTER_PASSWORD_CHECK_OWED).commit()
                runCatching { com.privatevault.app.sync.LanSyncService.syncNow(getApplication()) }
            }.isSuccess
            biometricGate.clearDailySession()
            editorDrafts.forgetSaved()
            _requestDailyBiometric.value = true
            val driveBackup = com.privatevault.app.backup.DriveBackupRunner.status.value.enabled
            // Later Drive backups open with the new password. Once one is saved, this phone's Drive backups with the
            // old password are deleted (L-16); one runs now so that happens soon.
            val key = requireNotNull(sessionKey).copyOf()
            try { com.privatevault.app.backup.DriveBackupRunner.changePassword(getApplication(), replacement, key) }
            finally { key.fill(0) }
            if (driveBackup) requestDriveBackup(force = true)
            val devices = when {
                group == null -> ""
                checkSaved -> " Your other devices ask for the new password the next time they open and sync."
                else -> " Your other devices learn it after you next unlock this phone with the new password."
            }
            notify(if (driveBackup) "Master password changed. Nuvori makes a new Google Drive backup now and then deletes this phone's Drive backups that use the old password. Backup files you saved yourself keep their original password.$devices"
                else "Master password changed. Backup files you saved yourself keep their original password.$devices",
                if (checkSaved) StatusKind.SUCCESS else StatusKind.WARNING)
        } finally {
            current.fill('\u0000'); replacement.fill('\u0000')
        }
    }

    /**
     * The sync group that a new master password must follow, by the rules of [changePassword]: null when the vault
     * isn't shared, and the group's state when this phone manages it. While devices share the vault, all of them keep
     * the managing device's password: only it changes the password, and it writes a password check that the others
     * switch to (MasterPasswordSync). Throws [NotManagingDeviceException] on another device, and says why otherwise.
     */
    private suspend fun passwordChangeGroup(db: VaultDatabase, vaultId: String,
        vaultKey: ByteArray? = null): com.privatevault.app.sync.MasterPasswordSync.State? =
        if (db.syncDao().activeMembershipCount(vaultId) > 1) {
            // [vaultKey]: a Recovery Kit unlock's key, before the vault opens (SPEC 5.2); otherwise this session's.
            val key = (vaultKey ?: requireNotNull(sessionKey)).copyOf()
            val state = try {
                masterPasswordState(db, key)
            } finally { key.fill(0) }
            requireNotNull(state) { "Sync once with your other devices, then try again." }
            if (!state.manages)
                throw NotManagingDeviceException(db.syncDao().membership(vaultId, state.managerDeviceId)?.displayName?.ifBlank { null })
            require(!state.transferPending) { "Finish or cancel the managing-role transfer first." }
            val older = requireNotNull(lockedSyncStore.devicesWithoutMasterPasswordSync()) {
                "Sync once with your other devices, then try again."
            }
            require(older.isEmpty()) {
                "Update Nuvori on ${older.joinToString()} and sync once first. Older versions can't learn a new password."
            }
            state
        } else null

    // Forgot it? Set a new one (security review SEC-3a; ForgotPasswordLogic.kt, ForgotPasswordUi.kt).

    /** When the lock screen's Forgot it? asked for a fingerprint or face unlock (elapsed realtime), or 0. */
    @Volatile private var forgotPasswordRequestedAt = 0L

    /**
     * Counts [setForgottenPassword] calls. The new password dialog closes when it changes, so one shown again after the
     * screen rotated during the fingerprint or face prompt closes as well ([ForgotMasterPasswordDialog]).
     */
    private val _forgotPasswordSubmissions = MutableStateFlow(0)
    val forgotPasswordSubmissions: kotlinx.coroutines.flow.StateFlow<Int> = _forgotPasswordSubmissions.asStateFlow()

    /** The lock screen's Forgot it?: the new password dialog opens after the fingerprint or face unlock that follows. */
    fun requestForgotPasswordAfterUnlock() { forgotPasswordRequestedAt = android.os.SystemClock.elapsedRealtime() }

    /** True while the lock screen's Forgot it? still waits for its unlock, so the update reminder stays away. Reads only. */
    fun forgotPasswordRequestWaiting(): Boolean =
        forgotPasswordRequestStillWanted(forgotPasswordRequestedAt, android.os.SystemClock.elapsedRealtime())

    /** True once, in the unlocked vault, when [requestForgotPasswordAfterUnlock] came shortly before the unlock. */
    fun takeForgotPasswordRequest(): Boolean {
        val requestedAt = forgotPasswordRequestedAt
        forgotPasswordRequestedAt = 0L
        return _status.value is VaultStatus.Unlocked &&
            forgotPasswordRequestStillWanted(requestedAt, android.os.SystemClock.elapsedRealtime())
    }

    /** What Forgot it? can offer on this unlocked phone ([forgotPasswordOption]). Reads only; changes nothing. */
    internal suspend fun forgotPasswordCheck(): ForgotPasswordCheck {
        val biometric = _status.value is VaultStatus.Unlocked && biometricGate.hasValidDailySession
        return try {
            val db = requireNotNull(database) { "Vault is locked" }
            val group = passwordChangeGroup(db, requireNotNull(db.dao().settings()).vaultId)
            ForgotPasswordCheck(biometric, if (group == null) ForgotPasswordRole.ALONE else ForgotPasswordRole.MANAGING)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (other: NotManagingDeviceException) { ForgotPasswordCheck(biometric, ForgotPasswordRole.NOT_MANAGING, other.managerName) }
        catch (failure: Exception) {
            ForgotPasswordCheck(biometric, ForgotPasswordRole.WAITING, failure.userMessage(forgotText(R.string.forgot_password_check_failed)))
        }
    }

    /**
     * The cipher of this phone's fingerprint or face session, for the fresh check before [setForgottenPassword]; null
     * when the vault is locked or the session has ended.
     */
    fun forgotPasswordCipher(): Cipher? =
        if (_status.value is VaultStatus.Unlocked) biometricGate.dailyDecryptionCipher() else null

    /**
     * Forgot it? Set a new one. [authenticated] is [forgotPasswordCipher] after a fresh strong fingerprint or face check:
     * Keystore lets it decrypt only then, so it opens this phone's fingerprint session, and the vault key it gives must
     * be the open vault's. That key is saved under [replacement] without the current password
     * ([VaultKeyManager.adoptPassword], checked before anything is saved), by the rules of [changePassword]: in a sync
     * group only the managing device sets a new password, and it writes the group's password check. The fingerprint
     * session is neither ended nor renewed: the vault key didn't change, so the session opens the vault until its
     * own end, and this flow never makes it last longer.
     */
    fun setForgottenPassword(authenticated: Cipher, replacement: CharArray) = securedLaunch(forgotText(R.string.forgot_password_failed)) {
        _forgotPasswordSubmissions.value += 1
        val open = sessionKey?.copyOf()
        var proven: ByteArray? = null
        try {
            require(replacement.size >= com.privatevault.app.security.PasswordCrypto.MIN_PASSWORD_LENGTH)
            requireStrongMasterPassword(replacement)
            val db = requireNotNull(database) { "Vault is locked" }
            val openKey = checkNotNull(open) { "Vault is locked" }
            check(_status.value is VaultStatus.Unlocked) { "Vault is locked" }
            val vaultId = requireNotNull(db.dao().settings()).vaultId
            // A failed or stale check changes nothing, and the session stays as it was.
            val key = runCatching { biometricGate.finishDailyUnlock(authenticated) }.getOrNull()
                ?: throw IllegalStateException(forgotText(R.string.forgot_password_biometric_failed))
            proven = key
            check(java.security.MessageDigest.isEqual(key, openKey)) { forgotText(R.string.forgot_password_biometric_failed) }
            val group = passwordChangeGroup(db, vaultId)
            // Saved before the change, as in changePassword: if the check isn't written, the next unlock with the new
            // password writes it.
            if (group != null) preferences.edit().putString(MASTER_PASSWORD_CHECK_OWED, vaultId).commit()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { keyManager.adoptPassword(key, replacement) }
            editorDrafts.forgetSaved()
            // Wrong tries with the old password no longer count: the new one works at once, as after an unlock.
            preferences.edit().remove(UNLOCK_FAILURES).remove(UNLOCK_FAILED_AT).commit()
            finishNewMasterPassword(db, key, group, replacement, forgotText(R.string.forgot_password_done))
        } finally {
            proven?.fill(0); open?.fill(0); replacement.fill('\u0000')
        }
    }

    /**
     * The end of a new master password set without the old one, after [VaultKeyManager.adoptPassword] saved it: Forgot it?
     * ([setForgottenPassword]) and the Recovery Kit (SPEC 5.2, [saveRecoveryKitPassword]). In a sync [group], writes the
     * group's password check and syncs; moves Drive backups to [replacement] with the 30-day hold, or turns them off when
     * that fails; then says what happened, starting with [done]. [key] is the open vault's key; this doesn't wipe it.
     */
    private suspend fun finishNewMasterPassword(db: VaultDatabase, key: ByteArray,
        group: com.privatevault.app.sync.MasterPasswordSync.State?, replacement: CharArray, done: String) {
        val checkSaved = group == null || runCatching {
            val copy = key.copyOf()
            try { writeMasterPasswordCheck(db, copy, group, replacement) } finally { copy.fill(0) }
            preferences.edit().remove(MASTER_PASSWORD_CHECK_OWED).commit()
            runCatching { com.privatevault.app.sync.LanSyncService.syncNow(getApplication()) }
        }.isSuccess
        // Drive backups move to the new password as in changePassword (L-16 then deletes the old ones), except that
        // this phone's newest backup with the old password stays for 30 days (OldPasswordBackupHold).
        val driveBackup = com.privatevault.app.backup.DriveBackupRunner.status.value.enabled
        val driveMoved = runCatching {
            val copy = key.copyOf()
            try { com.privatevault.app.backup.DriveBackupRunner.changePassword(getApplication(), replacement, copy, holdOldBackup = true) }
            finally { copy.fill(0) }
        }.isSuccess
        // A backup key still under the old password must make no more backups with a password the user forgot:
        // Drive backup turns off (its files stay) until it's turned on again with the new password.
        val driveOff = driveBackup && !driveMoved &&
            runCatching { com.privatevault.app.backup.DriveBackupRunner.turnOff(getApplication()) }.isSuccess
        if (driveBackup && driveMoved) requestDriveBackup(force = true)
        val message = listOfNotNull(
            done,
            when {
                !driveBackup -> null
                driveMoved -> forgotText(R.string.forgot_password_done_drive)
                driveOff -> forgotText(R.string.forgot_password_done_drive_off)
                else -> forgotText(R.string.forgot_password_done_drive_failed)
            },
            forgotText(R.string.forgot_password_done_files),
            when {
                group == null -> null
                checkSaved -> forgotText(R.string.forgot_password_done_devices)
                else -> forgotText(R.string.forgot_password_done_devices_later)
            },
        ).joinToString(" ")
        notify(message, if (checkSaved && (driveMoved || !driveBackup)) StatusKind.SUCCESS else StatusKind.WARNING)
    }

    private fun forgotText(id: Int): String = getApplication<Application>().getString(id)

    // ---- Recovery Kit (shared spec recovery-kit/SPEC.md; RecoveryKitUi.kt, RecoveryKitLockUi.kt) ----------------
    //
    // One kit per device, nothing synced (SPEC 5.4). The record is in RecoveryKitStore and the decisions are in
    // RecoveryKitRules. A typed key, a key just made and every vault key copy here are filled with zero after use
    // (SPEC 7.4); logs get only the fixed sentences of RecoveryKitRules (SPEC 7.2).

    private val recoveryKits by lazy { com.privatevault.app.security.RecoveryKitStore(getApplication()) }

    private fun kitText(id: Int, vararg args: Any): String =
        getApplication<Application>().let { app -> if (args.isEmpty()) app.getString(id) else app.getString(id, *args) }

    private fun kitIdText(id: ByteArray): String = com.privatevault.app.security.RecoveryKit.kitIdText(id)

    private fun kitDateText(time: Long): String =
        java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(time))

    /** How long a key just made, or the new password screen after a kit unlock, stays in memory. */
    private val kitHoldMillis = 10 * 60_000L

    private val _recoveryKit = MutableStateFlow<RecoveryKitInfo?>(null)
    /** This device's kit while the vault is open (Settings > Security), or null while it's locked. */
    internal val recoveryKit = _recoveryKit.asStateFlow()

    private val _recoveryKitOffer = MutableStateFlow<RecoveryKitOffer?>(null)
    /** The one-time prompt waiting in the open vault, if any. */
    internal val recoveryKitOffer = _recoveryKitOffer.asStateFlow()

    private val _recoveryKitSetupCard = MutableStateFlow(false)
    /** The one card that introduces kits, in Settings > Security, until it's dismissed or a kit is made (SPEC 7.1). */
    internal val recoveryKitSetupCard = _recoveryKitSetupCard.asStateFlow()

    private val _recoveryKitDriveNote = MutableStateFlow(false)
    /** The Drive backup card's one note about kits, after backup was first turned on without one (SPEC 7.1). */
    internal val recoveryKitDriveNote = _recoveryKitDriveNote.asStateFlow()

    private fun showRecoveryKit(device: com.privatevault.app.security.RecoveryKitRules.DeviceKit) {
        val none = device == com.privatevault.app.security.RecoveryKitRules.DeviceKit.None
        _recoveryKit.value = when (device) {
            com.privatevault.app.security.RecoveryKitRules.DeviceKit.None -> RecoveryKitInfo.None
            com.privatevault.app.security.RecoveryKitRules.DeviceKit.Unsupported -> RecoveryKitInfo.Unsupported
            is com.privatevault.app.security.RecoveryKitRules.DeviceKit.Kit -> kitIdText(device.id).let { id ->
                RecoveryKitInfo.On(id, device.createdAt, runCatching { recoveryKits.checkedAt(id) }.getOrDefault(0L))
            }
        }
        _recoveryKitSetupCard.value = none && runCatching { !recoveryKits.setupCardDismissed }.getOrDefault(false)
        _recoveryKitDriveNote.value = none && runCatching { recoveryKits.driveCardDue }.getOrDefault(false)
    }

    /**
     * The checks at every unlock (SPEC 3.5), once the database has proved [key]: a record that doesn't match the vault
     * goes. Then at most one one-time prompt; the others wait for a later unlock. Never throws.
     */
    private fun checkRecoveryKitAtUnlock(key: ByteArray) {
        val noKit = com.privatevault.app.security.RecoveryKitRules.DeviceKit.None
        val device = runCatching { recoveryKits.checkAtUnlock(key) }.getOrDefault(noKit)
        showRecoveryKit(device)
        _recoveryKitOffer.value = runCatching {
            when {
                recoveryKits.takeRemovedNotice() -> RecoveryKitOffer.REMOVED
                recoveryKits.takeNewKitOffer() && device is com.privatevault.app.security.RecoveryKitRules.DeviceKit.Kit ->
                    RecoveryKitOffer.MAKE_NEW
                // After a restore with a kit, unless this device already has that kit, or one a newer Nuvori made.
                recoveryKits.takeAddKitOffer()?.let { restored ->
                    device == noKit || (device is com.privatevault.app.security.RecoveryKitRules.DeviceKit.Kit &&
                        !java.security.MessageDigest.isEqual(device.id, restored))
                } == true -> RecoveryKitOffer.ADD
                else -> null
            }
        }.getOrNull()
    }

    /** Before every lock: the kit screens' state and secrets go (SPEC 7.4). */
    private fun closeRecoveryKit() {
        endKitReset()
        clearRecoveryKitDraft()
        _recoveryKit.value = null
        _recoveryKitOffer.value = null
        _recoveryKitSetupCard.value = false
        _recoveryKitDriveNote.value = false
    }

    internal fun dismissRecoveryKitOffer() { _recoveryKitOffer.value = null }

    internal fun dismissRecoveryKitSetupCard() {
        runCatching { recoveryKits.setupCardDismissed = true }
        _recoveryKitSetupCard.value = false
    }

    internal fun dismissRecoveryKitDriveNote() {
        runCatching { recoveryKits.dismissDriveCard() }
        _recoveryKitDriveNote.value = false
    }

    /** Google Drive backup was just turned on with [key]'s vault: one note about kits, the first time and only without a kit. */
    private fun noteDriveBackupTurnedOn(key: ByteArray) {
        runCatching {
            if (recoveryKits.device(key) != com.privatevault.app.security.RecoveryKitRules.DeviceKit.None) return
            recoveryKits.driveBackupTurnedOn()
            _recoveryKitDriveNote.value = recoveryKits.driveCardDue
        }
    }

    /** The device's kit for a sealing step, checked right now (SPEC 3.5); null while locked. */
    private fun sealingKit(key: ByteArray): com.privatevault.app.security.RecoveryKitRules.DeviceKit.Kit? =
        runCatching { recoveryKits.device(key) as? com.privatevault.app.security.RecoveryKitRules.DeviceKit.Kit }.getOrNull()

    /** The kit ID a manual export also opens with, for the export dialog; null without a kit or while locked. */
    internal fun exportKitId(): String? = sessionKey?.let { key -> sealingKit(key)?.let { kitIdText(it.id) } }

    // Messages: the SPEC 1.5, 4.6 and 5.1 kinds in this app's words. The character of an invalid-character failure
    // comes from the text the user typed, for the screen only, never for a log (SPEC 7.2).

    private fun kitFailureText(failure: com.privatevault.app.security.RecoveryKitException, typed: CharArray? = null): String =
        when (failure.failure) {
            com.privatevault.app.security.RecoveryKit.Failure.INVALID_CHARACTER ->
                typed?.let { com.privatevault.app.security.RecoveryKitRules.shownInvalidCharacter(java.nio.CharBuffer.wrap(it)) }
                    ?.let { kitText(R.string.recovery_kit_invalid_character, it) }
                    ?: kitText(R.string.recovery_kit_invalid_character_unnamed)
            com.privatevault.app.security.RecoveryKit.Failure.TOO_SHORT -> kitText(R.string.recovery_kit_too_short)
            com.privatevault.app.security.RecoveryKit.Failure.TOO_LONG -> kitText(R.string.recovery_kit_too_long)
            com.privatevault.app.security.RecoveryKit.Failure.CHECKSUM -> kitText(R.string.recovery_kit_typo)
            com.privatevault.app.security.RecoveryKit.Failure.DIFFERENT_KIT -> failure.kitId
                ?.let { kitText(R.string.recovery_kit_different_kit, kitIdText(it)) } ?: kitText(R.string.recovery_kit_different_kit_unnamed)
            com.privatevault.app.security.RecoveryKit.Failure.INVALID_RECORD -> kitText(R.string.recovery_kit_invalid_record)
            com.privatevault.app.security.RecoveryKit.Failure.UNSUPPORTED_RECORD -> kitText(R.string.recovery_kit_unsupported_record)
            com.privatevault.app.security.RecoveryKit.Failure.STALE_RECORD -> kitText(R.string.recovery_kit_stale_record)
        }

    /** A Recovery Kit failure of a restore or a kit step, in this app's words; null for anything else ([userMessage]). */
    private fun recoveryKitMessage(failure: Throwable): String? = when (failure) {
        is com.privatevault.app.security.RecoveryKitException -> kitFailureText(failure)
        is com.privatevault.app.backup.BackupFormatException -> when (failure.failure) {
            com.privatevault.app.backup.BackupHeader.Failure.NO_PASSWORD_SLOT -> kitText(R.string.recovery_kit_backup_kit_only)
            com.privatevault.app.backup.BackupHeader.Failure.NO_KIT_SLOT -> kitText(R.string.recovery_kit_backup_no_kit)
            com.privatevault.app.backup.BackupHeader.Failure.DIFFERENT_KIT -> failure.kitId
                ?.let { kitText(R.string.recovery_kit_backup_other_kit, kitIdText(it)) } ?: kitText(R.string.recovery_kit_backup_other_kit_unnamed)
            com.privatevault.app.backup.BackupHeader.Failure.WRONG_SECRET_OR_DAMAGED -> kitText(R.string.recovery_kit_backup_not_opened)
            else -> null
        }
        else -> null
    }

    // Restore with the kit (SPEC 5.3).

    /** The public kit ID of a backup being restored with its kit, for the offer after the restore. */
    private var restoreKitId: ByteArray? = null

    /** Opens a backup for the restore review with its password, or with the kit typed as [secret] ([withKit]). */
    private suspend fun openBackup(input: java.io.InputStream, secret: CharArray, vaultKey: ByteArray,
        withKit: Boolean): com.privatevault.app.backup.PreparedRestore {
        val manager = VaultBackupManager(getApplication(), dao(), photoStore)
        if (!withKit) return manager.prepareRestore(input, secret, vaultKey)
        val key = com.privatevault.app.security.RecoveryKit.parse(java.nio.CharBuffer.wrap(secret))
        try {
            val prepared = manager.prepareRestoreWithKit(input, key, vaultKey)
            restoreKitId = com.privatevault.app.security.RecoveryKit.derive(key).use { it.id.copyOf() }
            return prepared
        } finally { key.fill(0) }
    }

    // Settings > Security > Recovery Kit (SPEC 6).

    /** A key just made, until it's typed back (SPEC 6.2), cancelled, the vault locks or [kitHoldMillis] pass. */
    private class KitDraft(val key: ByteArray, val password: CharArray, val createdAt: Long, val replacing: Boolean) {
        var expiry: Job? = null
    }
    private var kitDraft: KitDraft? = null

    private fun clearRecoveryKitDraft() {
        val draft = kitDraft ?: return
        kitDraft = null
        draft.expiry?.cancel()
        draft.key.fill(0)
        draft.password.fill('\u0000')
    }

    /** Cancel on the Make screens: the key on screen is forgotten and nothing was written (SPEC 6.2). */
    internal fun cancelNewRecoveryKit() = clearRecoveryKitDraft()

    /** SPEC 6.1 step 1: [password] opens this vault's key file to the open vault's key. False for a wrong password. */
    private suspend fun masterPasswordOpensVault(password: CharArray): Boolean {
        checkNotNull(sessionKey) { kitText(R.string.recovery_kit_change_failed) }
        return isMasterPassword(password)
    }

    /**
     * Make a kit, or a new one (SPEC 6.2 steps 2 and 3, 6.4): checks [password], then makes a key and shows it. The key
     * and a copy of the password stay in memory only until [saveNewRecoveryKit], [cancelNewRecoveryKit], a lock or
     * [kitHoldMillis].
     */
    internal suspend fun startNewRecoveryKit(password: CharArray): KitAnswer<RecoveryKitShown> {
        clearRecoveryKitDraft()
        touch()
        try {
            val session = sessionKey ?: return KitAnswer.Error(kitText(R.string.recovery_kit_change_failed))
            val device = recoveryKits.device(session)
            if (device == com.privatevault.app.security.RecoveryKitRules.DeviceKit.Unsupported)
                return KitAnswer.Error(kitText(R.string.recovery_kit_unsupported_record))
            if (!masterPasswordOpensVault(password)) return KitAnswer.Error(wrongMasterPassword)
            if (sessionKey !== session || _status.value !is VaultStatus.Unlocked) return KitAnswer.Error(kitText(R.string.recovery_kit_change_failed))
            val key = ByteArray(com.privatevault.app.security.RecoveryKit.KEY_BYTES).also(java.security.SecureRandom()::nextBytes)
            val createdAt = System.currentTimeMillis()
            val shown = try {
                com.privatevault.app.security.RecoveryKit.derive(key).use { kit ->
                    RecoveryKitShown(com.privatevault.app.security.RecoveryKit.encode(key), kitIdText(kit.id), createdAt,
                        (device as? com.privatevault.app.security.RecoveryKitRules.DeviceKit.Kit)?.let { kitIdText(it.id) })
                }
            } catch (failure: Exception) { key.fill(0); throw failure }
            val draft = KitDraft(key, password.copyOf(), createdAt, replacing = device is com.privatevault.app.security.RecoveryKitRules.DeviceKit.Kit)
            draft.expiry = viewModelScope.launch { delay(kitHoldMillis); if (kitDraft === draft) clearRecoveryKitDraft() }
            kitDraft = draft
            return KitAnswer.Ok(shown)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { return KitAnswer.Error(kitText(R.string.recovery_kit_change_failed)) }
        finally { password.fill('\u0000') }
    }

    /**
     * SPEC 6.2 steps 4 to 6: [typed] must be the whole key on screen. Then the kit is saved (SPEC 6.1) and the answer
     * says so. A typo or another key keeps the key on screen for another try.
     */
    internal suspend fun saveNewRecoveryKit(typed: CharArray): KitAnswer<String> {
        touch()
        try {
            val draft = kitDraft ?: return KitAnswer.Error(kitText(R.string.recovery_kit_draft_gone))
            val matches = try {
                com.privatevault.app.security.RecoveryKitRules.typedBackMatches(java.nio.CharBuffer.wrap(typed), draft.key)
            } catch (failure: com.privatevault.app.security.RecoveryKitException) { return KitAnswer.Error(kitFailureText(failure, typed)) }
            if (!matches) return KitAnswer.Error(kitText(R.string.recovery_kit_typed_mismatch))
            val change = if (draft.replacing) com.privatevault.app.security.RecoveryKitRules.Change.REPLACED
                else com.privatevault.app.security.RecoveryKitRules.Change.MADE
            val answer = changeRecoveryKit(change, draft.password, draft.key, draft.createdAt)
            if (answer is KitAnswer.Ok && kitDraft === draft) clearRecoveryKitDraft()
            return answer
        } finally { typed.fill('\u0000') }
    }

    /** Add a kit you already have (SPEC 6.6): the typed key and the master password. */
    internal suspend fun addRecoveryKit(text: CharArray, password: CharArray): KitAnswer<String> {
        touch()
        val key = try {
            com.privatevault.app.security.RecoveryKit.parse(java.nio.CharBuffer.wrap(text))
        } catch (failure: com.privatevault.app.security.RecoveryKitException) {
            password.fill('\u0000')
            return KitAnswer.Error(kitFailureText(failure, text))
        } finally { text.fill('\u0000') }
        try {
            return changeRecoveryKit(com.privatevault.app.security.RecoveryKitRules.Change.ADDED, password, key, System.currentTimeMillis())
        } finally { key.fill(0); password.fill('\u0000') }
    }

    /** Remove the kit (SPEC 6.5), after the master password. */
    internal suspend fun removeRecoveryKit(password: CharArray): KitAnswer<String> {
        touch()
        try {
            return changeRecoveryKit(com.privatevault.app.security.RecoveryKitRules.Change.REMOVED, password, null, 0L)
        } finally { password.fill('\u0000') }
    }

    /**
     * Every kit change (SPEC 6.1): the master password first, then a new Drive key with a new keyset while Drive backup
     * is on, the record, the Drive key, and for a replace or a remove the deletion of older Drive backups. [newKey] is the
     * kit that remains (null for a remove). Takes copies first, so a lock meanwhile can wipe the caller's arrays.
     */
    private suspend fun changeRecoveryKit(change: com.privatevault.app.security.RecoveryKitRules.Change, password: CharArray,
        newKey: ByteArray?, createdAt: Long): KitAnswer<String> {
        val typed = password.copyOf()
        val kitKey = newKey?.copyOf()
        val session = sessionKey
        val vaultKey = session?.copyOf()
        try {
            if (vaultKey == null || _status.value !is VaultStatus.Unlocked) return KitAnswer.Error(kitText(R.string.recovery_kit_change_failed))
            if (!masterPasswordOpensVault(typed)) return KitAnswer.Error(wrongMasterPassword)
            val rules = com.privatevault.app.security.RecoveryKitRules
            val before = recoveryKits.device(vaultKey)
            if (before == com.privatevault.app.security.RecoveryKitRules.DeviceKit.Unsupported)
                return KitAnswer.Error(kitText(R.string.recovery_kit_unsupported_record))
            val record = kitKey?.let { com.privatevault.app.security.RecoveryKit.buildRecord(it, vaultKey, createdAt) }
            val kit = record?.let { checkNotNull(rules.device(it, vaultKey) as? com.privatevault.app.security.RecoveryKitRules.DeviceKit.Kit) }
            val oldKitGone = rules.oldKitGone(before, kit?.id)
            check(sessionKey === session && _status.value is VaultStatus.Unlocked)
            // Once started, the change runs to the end even if its screen closes, so the screen state matches the record.
            val after = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                com.privatevault.app.backup.DriveBackupRunner.changeKit(getApplication(), typed, vaultKey, kit, oldKitGone) {
                    if (record != null) recoveryKits.save(record) else recoveryKits.remove()
                }
                recoveryKits.device(vaultKey)
            }
            if (after !is com.privatevault.app.security.RecoveryKitRules.DeviceKit.Kit) _recoveryKitOffer.value = null
            else runCatching { recoveryKits.dismissDriveCard() }
            if (_status.value is VaultStatus.Unlocked) showRecoveryKit(after)
            val driveOn = com.privatevault.app.backup.DriveBackupRunner.status.value.enabled
            // A new backup soon: with the new kit's slot, and the one that lets L-16 delete the old kit's backups.
            if (driveOn) requestDriveBackup(force = true)
            val done = when (change) {
                com.privatevault.app.security.RecoveryKitRules.Change.MADE -> kitText(R.string.recovery_kit_made, kitIdText(requireNotNull(kit).id))
                com.privatevault.app.security.RecoveryKitRules.Change.REPLACED -> kitText(R.string.recovery_kit_replaced, kitIdText(requireNotNull(kit).id))
                com.privatevault.app.security.RecoveryKitRules.Change.ADDED -> kitText(R.string.recovery_kit_added, kitIdText(requireNotNull(kit).id))
                com.privatevault.app.security.RecoveryKitRules.Change.REMOVED -> kitText(R.string.recovery_kit_removed)
            }
            return KitAnswer.Ok(listOfNotNull(done,
                kitText(R.string.recovery_kit_old_drive_backups).takeIf { oldKitGone && driveOn },
                kitText(R.string.recovery_kit_old_files).takeIf { oldKitGone }).joinToString("\n\n"))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) {
            vaultKey?.let { key -> runCatching { showRecoveryKit(recoveryKits.device(key)) } }
            return KitAnswer.Error(kitText(R.string.recovery_kit_change_failed))
        } finally {
            typed.fill('\u0000'); kitKey?.fill(0); vaultKey?.fill(0)
        }
    }

    /** Check my kit (SPEC 6.3): no password, and nothing is written. */
    internal suspend fun checkRecoveryKit(text: CharArray): KitAnswer<String> {
        touch()
        val key = sessionKey?.copyOf()
        try {
            if (key == null || _status.value !is VaultStatus.Unlocked) return KitAnswer.Error(kitText(R.string.recovery_kit_change_failed))
            val record = recoveryKits.record()
            val checked = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.privatevault.app.security.RecoveryKitRules.check(java.nio.CharBuffer.wrap(text), record, key)
            }
            // Ways back in and the Recovery Kit page remember when the kit last opened this vault (local only).
            val checkedId = kitIdText(checked.kitId)
            val checkedAt = System.currentTimeMillis()
            runCatching { recoveryKits.markChecked(checkedId, checkedAt) }
            (_recoveryKit.value as? RecoveryKitInfo.On)?.takeIf { it.kitId == checkedId }?.let { _recoveryKit.value = it.copy(checkedAt = checkedAt) }
            return KitAnswer.Ok(kitText(R.string.recovery_kit_check_ok, checkedId, kitDateText(checked.createdAt)))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: com.privatevault.app.security.RecoveryKitException) { return KitAnswer.Error(kitFailureText(failure, text)) }
        catch (_: Exception) { return KitAnswer.Error(kitText(R.string.recovery_kit_change_failed)) }
        finally {
            key?.fill(0); text.fill('\u0000')
        }
    }

    // The lock screen (SPEC 5.1) and the forced new master password (SPEC 5.2). The vault stays Locked throughout:
    // nothing is listed, and autofill, Quick copy, passkeys, the Drive backup after unlock and fingerprint offers see
    // a locked vault. Only Save opens it, as an unlock with the kit's key would.

    /** The lock screen offers the kit only when this device has a record (SPEC 5.1). */
    internal fun lockScreenHasRecoveryKit(): Boolean = runCatching { recoveryKits.hasRecord }.getOrDefault(false)

    /**
     * The open vault behind the new password screen: the kit-opened key, its database and vault ID (another one after
     * [useOnlyThisDeviceAfterKit] started a new group). [takingOver] while that runs; [ownGroup] once it has.
     */
    private class KitResetSession(val key: ByteArray, val db: VaultDatabase, var vaultId: String, val words: List<String>) {
        var takingOver = false
        var ownGroup = false
        var timeout: Job? = null
        var watch: Job? = null
    }
    private var kitResetSession: KitResetSession? = null

    private val _kitReset = MutableStateFlow<KitResetView?>(null)
    /** The new password screen after a kit unlock, or null. */
    internal val kitReset = _kitReset.asStateFlow()

    /**
     * Use your Recovery Kit (SPEC 5.1): [text] is the typed key. Returns null when the new password screen opens (or
     * nothing happened), otherwise the message to show under the field. Kit tries don't touch the password throttle.
     */
    internal suspend fun unlockWithRecoveryKit(text: CharArray): String? {
        if (_checkingPassword.value || kitResetSession != null || _status.value !is VaultStatus.Locked) { text.fill('\u0000'); return null }
        _checkingPassword.value = true
        val app = getApplication<Application>()
        var opened: VaultDatabase? = null
        var held: ByteArray? = null
        var vaultId = ""
        try {
            val record = recoveryKits.record()
            val key = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.privatevault.app.security.RecoveryKitRules.unlock(java.nio.CharBuffer.wrap(text), record) { candidate ->
                    // Step 5, the way a fingerprint unlock opens it. A wrong key fails as SQLCipher's
                    // SQLiteNotADatabaseException, which isn't treated as corruption, so nothing is deleted.
                    val candidateDb = VaultDatabase.open(app, candidate)
                    val works = try {
                        vaultId = candidateDb.dao().settings()?.vaultId.orEmpty()
                        true
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { candidateDb.close(); throw cancelled }
                    catch (_: Exception) { false }
                    if (works) opened = candidateDb else candidateDb.close()
                    works
                }
            }
            held = key
            val db = requireNotNull(opened)
            com.privatevault.app.backup.DriveBackupRunner.load(app)
            val words = try { kitResetWords(db) }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { emptyList() }
            // Left the app meanwhile, or the vault opened another way: nothing stays open.
            if (backgrounded || _status.value !is VaultStatus.Locked || kitResetSession != null) return null
            startKitReset(KitResetSession(key, db, vaultId, words))
            held = null
            opened = null
            return null
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: com.privatevault.app.security.RecoveryKitException) {
            return kitFailureText(failure, text)
        } catch (_: Exception) {
            return kitText(R.string.recovery_kit_unlock_failed)
        } finally {
            held?.fill(0)
            opened?.let { runCatching { it.close() } }
            text.fill('\u0000')
            _checkingPassword.value = false
        }
    }

    /** The user's own words for the strength check, as [masterPasswordContext] reads them, from the kit-opened vault. */
    private suspend fun kitResetWords(db: VaultDatabase): List<String> {
        val account = com.privatevault.app.backup.DriveBackupRunner.status.value.account
        val profiles = db.dao().autofillProfileEntries().take(10)
            .mapNotNull { com.privatevault.app.autofill.AutofillProfile.decode(it.primaryValue) }
        return buildList {
            if ('@' in account) add(account)
            profiles.forEach { profile -> add(profile.name); add(profile.email) }
        }
    }

    private fun startKitReset(session: KitResetSession) {
        endKitReset()
        kitResetSession = session
        session.timeout = viewModelScope.launch {
            delay(kitHoldMillis)
            if (kitResetSession === session) {
                endKitReset()
                notify(kitText(R.string.recovery_kit_reset_timeout), StatusKind.WARNING)
            }
        }
        // Wi-Fi and Drive sync keep running while the vault is locked, into the locked queue. What they queue while this
        // screen waits, the managing device's new password among it, applies to this session's database, as autofill's
        // unlock applies it (UnlockedSyncApply), and the role is checked again: the wait screen ends by itself.
        session.watch = viewModelScope.launch {
            val queued = com.privatevault.app.sync.LockedSyncStore.queueEvents
            var seen = queued.value
            while (kitResetSession === session) {
                seen = queued.first { it != seen }
                delay(400)
                val shown = _kitReset.value
                if (kitResetSession === session && shown != null && !shown.busy &&
                    (shown.stage == KitResetStage.NOT_MANAGING || shown.stage == KitResetStage.WAITING)) checkKitResetRole(quiet = true)
            }
        }
        checkKitResetRole()
    }

    /** Try again on the wait screens: asks Wi-Fi and Drive sync for news, then checks the role again. */
    internal fun retryKitResetRole() {
        if (kitResetSession == null) return
        runCatching { com.privatevault.app.sync.LanSyncService.syncNow(getApplication()) }
        checkKitResetRole()
    }

    /** Cancel, Lock, a lock, leaving the app or [kitHoldMillis]: the key is wiped and nothing changed (SPEC 5.2). */
    private fun endKitReset() {
        val session = kitResetSession
        kitResetSession = null
        _kitReset.value = null
        if (session == null) return
        session.timeout?.cancel()
        session.watch?.cancel()
        session.key.fill(0)
        runCatching { session.db.close() }
    }

    internal fun cancelRecoveryKitReset() = endKitReset()

    /**
     * The device's role decides what the screen offers (SPEC 5.2). Changes waiting in the locked sync queue apply
     * first, so a switch to the managing device's new password that arrived while locked is seen. [quiet] keeps the
     * screen as it is while the check runs.
     */
    private fun checkKitResetRole(quiet: Boolean = false) {
        val session = kitResetSession ?: return
        if (session.takingOver) return
        if (!quiet) _kitReset.value = KitResetView(KitResetStage.CHECKING, words = session.words)
        viewModelScope.launch {
            val key = session.key.copyOf()
            val view = try {
                // A new group that stopped halfway ([useOnlyThisDeviceAfterKit], then the app ended): finish it first.
                runCatching { session.db.reconcileDeviceIdentity(deviceIdentityStore) }
                com.privatevault.app.sync.UnlockedSyncApply.applyWaiting(getApplication(), session.db, key)
                kitResetRole(session, key)
            } finally { key.fill(0) }
            // A takeover that started meanwhile shows its own result.
            if (kitResetSession === session && !session.takingOver) _kitReset.value = view
        }
    }

    /** What the new password screen shows for this device's role now, with the changes that have applied. */
    private suspend fun kitResetRole(session: KitResetSession, key: ByteArray): KitResetView {
        val view = try {
            val group = passwordChangeGroup(session.db, session.vaultId, key)
            KitResetView(KitResetStage.NEW_PASSWORD, inGroup = group != null, ownGroup = session.ownGroup)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (other: NotManagingDeviceException) {
            // A switch to the managing device's new password already waits: that prompt instead.
            val pending = try { masterPasswordState(session.db, key)?.pending } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) { null }
            if (pending != null) KitResetView(KitResetStage.SWITCH, name = pending.managerName)
            else KitResetView(KitResetStage.NOT_MANAGING, name = other.managerName.orEmpty())
        } catch (failure: Exception) {
            KitResetView(KitResetStage.WAITING, reason = failure.userMessage(forgotText(R.string.forgot_password_check_failed)))
        }
        val openConflicts = runCatching { session.db.syncDao().conflicts().any { it.resolvedAtUtc.isEmpty() } }.getOrDefault(false)
        return view.copy(words = session.words, openConflicts = openConflicts)
    }

    /**
     * "I no longer have [name]" and "Use only this phone" ([KitWayOut]), after their question: this device starts a group
     * of its own with its items, as Make this the managing device does in Devices & sync, and the screen goes on to the
     * new master password. Only here, on a vault that a Recovery Kit just opened: without the kit there is no session,
     * and nothing outside this screen calls it. The vault stays Locked, and still opens only once Save has stored a new
     * strong password ([saveRecoveryKitPassword]).
     *
     * Every step may stop (the app ends, the phone locks) and the next kit unlock goes on from there: before the vault's
     * transaction nothing has changed, after it this device is alone in its new group, and the identity and the sync
     * store catch up ([checkKitResetRole], [open]). The vault key and the key file aren't touched, so the kit and the old
     * password keep opening the vault until Save.
     */
    internal fun useOnlyThisDeviceAfterKit() {
        val session = kitResetSession ?: return
        val asked = _kitReset.value ?: return
        if (asked.busy || session.takingOver || kitWayOut(asked.stage) == KitWayOut.NONE) return
        session.takingOver = true
        _kitReset.value = asked.copy(busy = true, error = null)
        viewModelScope.launch {
            val key = session.key.copyOf()
            val app = getApplication<Application>()
            val wasPaused = com.privatevault.app.sync.LanSyncService.isPaused(app)
            com.privatevault.app.sync.LanSyncService.pause(app)
            var shown = asked.copy(busy = false, error = kitText(R.string.lost_kit_failed))
            try {
                // What already arrived applies first, so no change is left behind and the question is asked of the group
                // as it is now.
                val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { lockedSyncStore.applyQueued(session.db, key) }
                    kitResetRole(session, key)
                }
                if (kitResetSession !== session) return@launch
                if (!kitWayOutStillAsked(asked, found)) { shown = found; return@launch }
                // Not stopped halfway by a screen that goes away: only the end of the app can.
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) {
                    // What could not apply, and the other side of open conflicts, goes to Recently deleted while the old
                    // group's key still exists.
                    lockedSyncStore.archiveUnapplied(session.db, key)
                    val before = session.vaultId
                    session.vaultId = session.db.startOwnGroupAfterRecoveryKit(deviceIdentityStore)
                    session.ownGroup = true
                    lockedSyncStore.clear()
                    // A removal by the old group is settled with this, as in completeRemovalIfNeeded.
                    runCatching { lockedSyncStore.removalNotice()?.takeIf { it.vaultId == before && !it.leftLocally }
                        ?.let { lockedSyncStore.recordRemoval(it.copy(leftLocally = true)) } }
                    runCatching { com.privatevault.app.sync.SyncWindowScheduler.carryOver(app, before, session.vaultId) }
                    runCatching { lockedSyncStore.publish(session.db) }
                }
                shown = kitResetRole(session, key)
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) {
                // Started, but a later step failed: the next unlock finishes it, and the new password can be set now.
                if (session.ownGroup) shown = kitResetRole(session, key)
            } finally {
                key.fill(0)
                if (!wasPaused) com.privatevault.app.sync.LanSyncService.allowFutureSync(app)
                session.takingOver = false
                if (kitResetSession === session) _kitReset.value = shown
            }
        }
    }

    /**
     * Save on the new password screen, on a device alone or managing its group (SPEC 5.2): as [setForgottenPassword]
     * after its fingerprint proof, with the kit-opened key as the proof. Then the vault opens, without starting, ending
     * or extending a fingerprint or face session, and "Make a new kit" is offered once.
     */
    internal fun saveRecoveryKitPassword(replacement: CharArray) = viewModelScope.launch {
        val session = kitResetSession
        val view = _kitReset.value
        if (session == null || view == null || view.busy || view.stage != KitResetStage.NEW_PASSWORD) {
            replacement.fill('\u0000'); return@launch
        }
        _kitReset.value = view.copy(busy = true, error = null)
        val key = session.key.copyOf()
        var saved = false
        var handedOver = false
        try {
            require(replacement.size >= com.privatevault.app.security.PasswordCrypto.MIN_PASSWORD_LENGTH)
            requireStrongMasterPassword(replacement, session.words)
            val group = passwordChangeGroup(session.db, session.vaultId, key)
            check(kitResetSession === session) { kitText(R.string.recovery_kit_reset_ended) }
            if (group != null) preferences.edit().putString(MASTER_PASSWORD_CHECK_OWED, session.vaultId).commit()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { keyManager.adoptPassword(key, replacement) }
            // Saved: from here the vault opens with the new password whatever happens next.
            saved = true
            preferences.edit().remove(UNLOCK_FAILURES).remove(UNLOCK_FAILED_AT).commit()
            runCatching { recoveryKits.offerNewKit() }
            if (kitResetSession !== session || backgrounded) {
                notify(kitText(R.string.recovery_kit_password_saved_locked), StatusKind.WARNING)
                return@launch
            }
            handedOver = true
            openWithRecoveryKit(key)
            val db = requireNotNull(database)
            val copy = requireNotNull(sessionKey).copyOf()
            try { finishNewMasterPassword(db, copy, group, replacement, kitText(R.string.recovery_kit_password_done)) }
            finally { copy.fill(0) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: NotManagingDeviceException) { if (kitResetSession === session) checkKitResetRole() }
        catch (failure: Exception) {
            if (saved) kitPasswordSavedAnyway()
            else if (kitResetSession === session) _kitReset.value = _kitReset.value?.copy(busy = false,
                error = failure.userMessage(forgotText(R.string.forgot_password_failed)))
        } finally {
            if (!handedOver) key.fill(0)
            replacement.fill('\u0000')
            if (kitResetSession === session) _kitReset.value = _kitReset.value?.copy(busy = false)
        }
    }

    /**
     * A device that doesn't manage its group, with a switch to the managing device's new password waiting (SPEC 5.2):
     * as [switchMasterPassword], with the kit-opened key. [password] must pass the group's check.
     */
    internal fun switchWithRecoveryKit(password: CharArray) = viewModelScope.launch {
        val session = kitResetSession
        val view = _kitReset.value
        if (session == null || view == null || view.busy || view.stage != KitResetStage.SWITCH) {
            password.fill('\u0000'); return@launch
        }
        val throttle = com.privatevault.app.security.UnlockThrottle
        val failures = preferences.getInt(MASTER_PASSWORD_SWITCH_FAILURES, 0)
        val wait = throttle.waitMillis(failures, preferences.getLong(MASTER_PASSWORD_SWITCH_FAILED_AT, 0L), System.currentTimeMillis())
        if (wait > 0) {
            password.fill('\u0000')
            _kitReset.value = view.copy(error = kitText(R.string.recovery_kit_switch_wait, throttle.describe(wait)))
            return@launch
        }
        _kitReset.value = view.copy(busy = true, error = null)
        val key = session.key.copyOf()
        var saved = false
        var handedOver = false
        try {
            val pending = masterPasswordState(session.db, key)?.pending
            if (pending == null) { checkKitResetRole(); return@launch }
            val matches = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { pending.matches(password) }
            if (!matches) {
                preferences.edit().putInt(MASTER_PASSWORD_SWITCH_FAILURES, (failures + 1).coerceAtMost(1000))
                    .putLong(MASTER_PASSWORD_SWITCH_FAILED_AT, System.currentTimeMillis()).commit()
                throw IllegalArgumentException(pending.managerName.takeIf { it.isNotBlank() }
                    ?.let { kitText(R.string.recovery_kit_switch_wrong, it) } ?: kitText(R.string.recovery_kit_switch_wrong_unnamed))
            }
            preferences.edit().remove(MASTER_PASSWORD_SWITCH_FAILURES).remove(MASTER_PASSWORD_SWITCH_FAILED_AT).commit()
            check(kitResetSession === session) { kitText(R.string.recovery_kit_reset_ended) }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { keyManager.adoptPassword(key, password) }
            saved = true
            com.privatevault.app.sync.MasterPasswordSync.writeSwitched(session.db, deviceIdentityStore, key, pending.epoch)
            preferences.edit().remove(UNLOCK_FAILURES).remove(UNLOCK_FAILED_AT).commit()
            runCatching { recoveryKits.offerNewKit() }
            if (kitResetSession !== session || backgrounded) {
                notify(kitText(R.string.recovery_kit_password_saved_locked), StatusKind.WARNING)
                return@launch
            }
            handedOver = true
            openWithRecoveryKit(key)
            // Drive backups move to the new password, as in switchMasterPassword.
            val driveBackup = com.privatevault.app.backup.DriveBackupRunner.status.value.enabled
            val copy = requireNotNull(sessionKey).copyOf()
            val driveMoved = try {
                runCatching { com.privatevault.app.backup.DriveBackupRunner.changePassword(getApplication(), password, copy) }.isSuccess
            } finally { copy.fill(0) }
            if (driveBackup) requestDriveBackup(force = true)
            runCatching { com.privatevault.app.sync.LanSyncService.syncNow(getApplication()) }
            notify(kitText(if (driveMoved) R.string.recovery_kit_switch_done else R.string.recovery_kit_switch_done_drive_failed),
                if (driveMoved) StatusKind.SUCCESS else StatusKind.WARNING)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (saved) kitPasswordSavedAnyway()
            else if (kitResetSession === session) _kitReset.value = _kitReset.value?.copy(busy = false,
                error = failure.userMessage(kitText(R.string.recovery_kit_switch_failed)))
        } finally {
            if (!handedOver) key.fill(0)
            password.fill('\u0000')
            if (kitResetSession === session) _kitReset.value = _kitReset.value?.copy(busy = false)
        }
    }

    /** A step after the new password was saved failed: the screen is gone, so a notice says what holds. */
    private fun kitPasswordSavedAnyway() {
        endKitReset()
        notify(kitText(if (_status.value is VaultStatus.Unlocked) R.string.recovery_kit_password_saved
            else R.string.recovery_kit_password_saved_locked), StatusKind.WARNING)
    }

    /**
     * After Save: the new password screen closes and the vault opens with [key], which becomes the session key, as after
     * a fingerprint unlock. No fingerprint offer, no strength prompt: the password was just checked.
     */
    private suspend fun openWithRecoveryKit(key: ByteArray) {
        endKitReset()
        forgotPasswordRequestedAt = 0L
        _notice.value?.takeIf { it.text == wrongMasterPassword }?.let(::clearNotice)
        try { open(key) } catch (failure: Exception) { key.fill(0); throw failure }
        com.privatevault.app.backup.DriveBackupRunner.load(getApplication())
    }

    // Master password strength (security review SEC-4; MasterPasswordStrength.kt, MasterPasswordCheckUi.kt).

    /**
     * The user's own words for [com.privatevault.app.security.MasterPasswordStrength.check]: the Google account of
     * Drive backups and the names and emails in Autofill details. Read from memory while unlocked; nothing is saved.
     */
    internal fun masterPasswordContext(): List<String> = buildList {
        com.privatevault.app.backup.DriveBackupRunner.status.value.account.takeIf { '@' in it }?.let(::add)
        _entries.value.asSequence().map { it.entry }.filter { it.type == EntryType.AUTOFILL }.take(10)
            .mapNotNull { com.privatevault.app.autofill.AutofillProfile.decode(it.primaryValue) }
            .forEach { add(it.name); add(it.email) }
    }

    /** The last word on a new master password; the screens check it first ([rememberMasterPasswordCheck]). */
    private suspend fun requireStrongMasterPassword(password: CharArray, words: List<String>? = null) {
        val context = words ?: masterPasswordContext()
        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.privatevault.app.security.MasterPasswordStrength.check(java.nio.CharBuffer.wrap(password), context)
        }
        if (result.acceptable) return
        val app = getApplication<Application>()
        throw IllegalArgumentException(
            if (result.reason == com.privatevault.app.security.MasterPasswordStrength.Reason.TOO_SHORT) {
                app.getString(R.string.master_password_check_too_short, com.privatevault.app.security.MasterPasswordStrength.MIN_LENGTH)
            } else {
                app.getString(R.string.master_password_check_refused)
            },
        )
    }

    private val _weakMasterPasswordPrompt = MutableStateFlow(false)
    /** True after a password unlock with a master password that doesn't pass, until the prompt closes or the vault locks. */
    val weakMasterPasswordPrompt = _weakMasterPasswordPrompt.asStateFlow()
    private val masterPasswordPromptShownAt = "master_password_prompt_shown_at"

    /**
     * After a password unlock: scores [password] in memory and asks once ([WeakMasterPasswordPrompt]) when it doesn't
     * pass, on the managing device or one that isn't paired, at most every 30 days. Only the time the prompt showed is
     * saved, never the password, its score or the result.
     */
    private fun checkMasterPasswordAtUnlock(password: CharArray) = viewModelScope.launch {
        try {
            val db = database ?: return@launch
            val lastShown = preferences.getLong(masterPasswordPromptShownAt, 0L)
            if (!com.privatevault.app.security.WeakMasterPasswordPromptTiming.due(lastShown, System.currentTimeMillis())) return@launch
            if (!canSetMasterPasswordHere(db)) return@launch
            val context = masterPasswordContext()
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.privatevault.app.security.MasterPasswordStrength.check(java.nio.CharBuffer.wrap(password), context)
            }
            if (!result.acceptable && database === db && _status.value is VaultStatus.Unlocked) _weakMasterPasswordPrompt.value = true
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { /* No prompt this time; the next unlock checks again. */ }
        finally { password.fill('\u0000') }
    }

    /** This phone sets the master password: it isn't paired, or it is the managing device ([passwordChangeGroup]). */
    private suspend fun canSetMasterPasswordHere(db: VaultDatabase): Boolean {
        val vaultId = db.dao().settings()?.vaultId ?: return false
        if (db.syncDao().activeMembershipCount(vaultId) <= 1) return true
        val key = sessionKey?.copyOf() ?: return false
        return try { masterPasswordState(db, key)?.manages == true } finally { key.fill(0) }
    }

    /** The prompt is on screen: it doesn't show again for 30 days ([com.privatevault.app.security.WeakMasterPasswordPromptTiming]). */
    fun weakMasterPasswordPromptShown() {
        preferences.edit().putLong(masterPasswordPromptShownAt, System.currentTimeMillis()).apply()
    }

    fun dismissWeakMasterPasswordPrompt() { _weakMasterPasswordPrompt.value = false }

    /**
     * The managing device's password check for [password] ([com.privatevault.app.sync.MasterPasswordRules]): a fresh
     * salt and the Argon2id passes of this phone's own vault key, under the next epoch and the newest membership event.
     */
    private suspend fun writeMasterPasswordCheck(db: VaultDatabase, key: ByteArray,
        state: com.privatevault.app.sync.MasterPasswordSync.State, password: CharArray) {
        val rules = com.privatevault.app.sync.MasterPasswordRules
        val salt = ByteArray(16).also(java.security.SecureRandom()::nextBytes)
        val iterations = keyManager.kdf.iterations.coerceIn(rules.MIN_ITERATIONS, rules.MAX_ITERATIONS)
        val check = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            rules.create(state.vaultId, password, state.nextEpoch, state.membershipSequence, salt, iterations)
        }
        com.privatevault.app.sync.MasterPasswordSync.writeCheck(db, deviceIdentityStore, key, check)
    }

    /**
     * Switches this phone to the managing device's new master password: [password] must pass its check. The vault key
     * stays the same and is saved under [password]; the old password isn't needed, because the vault is open.
     */
    fun switchMasterPassword(password: CharArray) = viewModelScope.launch {
        touch()
        if (_switchingMasterPassword.value) { password.fill('\u0000'); return@launch }
        // Wrong tries wait as they do at unlock (UnlockThrottle), counted apart and kept across restarts, so the
        // check can't be guessed quickly from an open phone.
        val failures = preferences.getInt(MASTER_PASSWORD_SWITCH_FAILURES, 0)
        val wait = com.privatevault.app.security.UnlockThrottle.waitMillis(failures,
            preferences.getLong(MASTER_PASSWORD_SWITCH_FAILED_AT, 0L), System.currentTimeMillis())
        if (wait > 0) {
            password.fill('\u0000')
            _masterPasswordSwitchError.value =
                "Too many wrong passwords. Try again in ${com.privatevault.app.security.UnlockThrottle.describe(wait)}."
            return@launch
        }
        _switchingMasterPassword.value = true
        _masterPasswordSwitchError.value = null
        var driveMoved = true
        try {
            val db = requireNotNull(database) { "Vault is locked" }
            val key = requireNotNull(sessionKey) { "Vault is locked" }.copyOf()
            try {
                val pending = masterPasswordState(db, key)?.pending
                if (pending != null) {
                    val matches = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { pending.matches(password) }
                    if (!matches) preferences.edit().putInt(MASTER_PASSWORD_SWITCH_FAILURES, (failures + 1).coerceAtMost(1000))
                        .putLong(MASTER_PASSWORD_SWITCH_FAILED_AT, System.currentTimeMillis()).commit()
                    require(matches) {
                        "That isn't the new master password from ${pending.managerName.ifBlank { "your managing device" }}. Try again."
                    }
                    preferences.edit().remove(MASTER_PASSWORD_SWITCH_FAILURES).remove(MASTER_PASSWORD_SWITCH_FAILED_AT).commit()
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { keyManager.adoptPassword(key, password) }
                    com.privatevault.app.sync.MasterPasswordSync.writeSwitched(db, deviceIdentityStore, key, pending.epoch)
                    biometricGate.clearDailySession()
                    editorDrafts.forgetSaved()
                    _requestDailyBiometric.value = true
                    // Drive backups move to the new password too, as on the managing device.
                    val driveBackup = com.privatevault.app.backup.DriveBackupRunner.status.value.enabled
                    driveMoved = runCatching {
                        com.privatevault.app.backup.DriveBackupRunner.changePassword(getApplication(), password, key)
                    }.isSuccess
                    if (driveBackup) requestDriveBackup(force = true)
                }
            } finally { key.fill(0) }
            refresh()
            runCatching { com.privatevault.app.sync.LanSyncService.syncNow(getApplication()) }
            if (driveMoved) notify("This phone now opens with the new master password, and sync continues. Backup files you saved yourself keep their original password.",
                StatusKind.SUCCESS)
            else notify("This phone now opens with the new master password, and sync continues. Google Drive backups couldn't move to it yet: turn Drive backup off and on to try again.",
                StatusKind.WARNING)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) {
            _masterPasswordSwitchError.value = failure.userMessage("Couldn't switch to the new master password. Try again.")
        } finally {
            password.fill('\u0000')
            _switchingMasterPassword.value = false
        }
    }

    /**
     * After a password unlock ([com.privatevault.app.sync.MasterPasswordSync]). A phone that owes a switch to the
     * check [password] passes already opens with that password (a switch stopped after its key was saved), so it
     * records the switch. On the managing phone, a change stopped before its check was saved writes the check now.
     */
    /**
     * The shared master password as this phone sees it ([com.privatevault.app.sync.MasterPasswordSync.state]), with
     * the check it was last asked for, which still counts until the managing device has a check of its own.
     */
    private suspend fun masterPasswordState(db: VaultDatabase, key: ByteArray,
        self: String? = null): com.privatevault.app.sync.MasterPasswordSync.State? =
        com.privatevault.app.sync.MasterPasswordSync.state(db, key, self ?: deviceIdentityStore.getOrCreate().deviceId) {
            lockedSyncStore.masterPasswordSwitchHeld(it)
        }

    private fun settleMasterPassword(password: CharArray) = viewModelScope.launch {
        try {
            val db = database ?: return@launch
            val key = sessionKey?.copyOf() ?: return@launch
            try {
                val state = masterPasswordState(db, key)
                    ?: return@launch
                val pending = state.pending
                val cpu = kotlinx.coroutines.Dispatchers.Default
                if (pending != null) {
                    if (kotlinx.coroutines.withContext(cpu) { pending.matches(password) }) {
                        com.privatevault.app.sync.MasterPasswordSync.writeSwitched(db, deviceIdentityStore, key, pending.epoch)
                        if (database === db) refresh()
                    }
                } else if (state.manages && preferences.getString(MASTER_PASSWORD_CHECK_OWED, null) == state.vaultId) {
                    val current = state.current
                    if (current == null || !kotlinx.coroutines.withContext(cpu) { current.check.matches(state.vaultId, password) })
                        writeMasterPasswordCheck(db, key, state, password)
                    preferences.edit().remove(MASTER_PASSWORD_CHECK_OWED).commit()
                }
            } finally { key.fill(0) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { /* The next unlock with the master password tries again. */ }
        finally { password.fill('\u0000') }
    }

    fun exportBackup(uri: Uri, password: CharArray) = securedLaunch("Couldn't create the backup. Check your master password and the chosen location.") {
        try {
            // Authenticate before opening/truncating the chosen destination.
            require(isMasterPassword(password)) { "That isn't your master password. Try again." }
            val resolver = getApplication<Application>().contentResolver
            // A copy, so a lock while the file is written can't leave parts of the vault out of it.
            val vaultKey = requireNotNull(sessionKey).copyOf()
            val (kit, output) = try {
                // With a kit, the file opens with it too (SPEC 4.7): only from a record that checks out right now.
                val deviceKit = sealingKit(vaultKey)
                val backup = VaultBackupManager(getApplication(), dao(), photoStore)
                // The chosen file may be an older, larger backup: nothing of it may stay behind the new one.
                val file = com.privatevault.app.backup.MeasuredOutput(
                    com.privatevault.app.backup.openEmptied { mode -> resolver.openOutputStream(uri, mode) })
                try {
                    file.use { backup.export(it, password, vaultKey, deviceKit) }
                } catch (failure: Exception) {
                    if (failure is kotlinx.coroutines.CancellationException || failure is IllegalArgumentException) throw failure
                    throw IllegalStateException(getApplication<Application>().getString(R.string.backup_file_unfinished))
                }
                deviceKit to file
            } finally {
                // Neither is needed to check the file, which can take a while.
                vaultKey.fill(0)
                password.fill('\u0000')
            }
            // Only a file that reads back whole counts as a backup (Home's backup reminder and Ways back in).
            val state = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.privatevault.app.backup.checkBackupFile(output.length, output.sha256()) { resolver.openInputStream(uri) }
            }
            when (state) {
                com.privatevault.app.backup.BackupFileState.WHOLE -> Unit
                com.privatevault.app.backup.BackupFileState.LEFTOVER ->
                    throw IllegalStateException(getApplication<Application>().getString(R.string.backup_file_leftover))
                com.privatevault.app.backup.BackupFileState.UNCONFIRMED -> {
                    notify(getApplication<Application>().getString(R.string.backup_file_unconfirmed), StatusKind.WARNING)
                    return@securedLaunch
                }
            }
            com.privatevault.app.backup.BackupNudgeStore.exported(getApplication())
            notify(kit?.let { kitText(R.string.recovery_kit_backup_created, kitIdText(it.id)) } ?: "Encrypted backup created.", StatusKind.SUCCESS)
        } finally {
            password.fill('\u0000')
        }
    }

    /** One unencrypted export the master password approved in this unlock; see [approvePlainExport]. */
    private class PlainExportApproval(
        val kind: com.privatevault.app.security.PlainExportKind,
        val includeCodes: Boolean,
        val session: ByteArray,
    )
    private var plainExportApproval: PlainExportApproval? = null

    /**
     * Checks [password] for one unencrypted export (Settings > Backup and import). Only the master password counts,
     * never fingerprint or screen lock, because the file holds secrets anyone can read. True approves one
     * [writePlainExport] or [codeTransferPages] while the vault stays unlocked; false for a wrong password; null when
     * the check couldn't run (a notice says so).
     */
    internal suspend fun approvePlainExport(
        kind: com.privatevault.app.security.PlainExportKind, includeCodes: Boolean, password: CharArray,
    ): Boolean? {
        plainExportApproval = null
        touch()
        try {
            val session = sessionKey ?: return null
            if (_status.value !is VaultStatus.Unlocked) return null
            if (!isMasterPassword(password)) return false
            if (sessionKey !== session || _status.value !is VaultStatus.Unlocked) return null
            plainExportApproval = PlainExportApproval(kind, includeCodes, session)
            return true
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            notify(failure.userMessage("Couldn't check the master password. Try again."), StatusKind.ERROR)
            return null
        } finally {
            password.fill('\u0000')
        }
    }

    /** Drops an approval whose file picker was cancelled. */
    internal fun cancelPlainExport() { plainExportApproval = null }

    /** Takes the approval for [kind], once, if it belongs to this unlock. */
    private fun takePlainExportApproval(kind: com.privatevault.app.security.PlainExportKind): PlainExportApproval? {
        val approval = plainExportApproval
        plainExportApproval = null
        return approval?.takeIf { it.kind == kind && it.session === sessionKey && _status.value is VaultStatus.Unlocked }
    }

    /** Writes the approved unencrypted export to [uri], the file the user just created in the system file picker. */
    internal fun writePlainExport(uri: Uri) = securedLaunch("Couldn't save the export.") {
        val approval = plainExportApproval?.kind?.let(::takePlainExportApproval)
            ?: throw IllegalArgumentException("Enter your master password again to export.")
        val entries = dao().allEntries()
        val resolver = getApplication<Application>().contentResolver
        val saved = try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                requireNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8).use { out ->
                    when (approval.kind) {
                        com.privatevault.app.security.PlainExportKind.LOGINS ->
                            com.privatevault.app.security.exportedLogins(entries, approval.includeCodes)
                                .also { com.privatevault.app.security.writeLoginsCsv(it, approval.includeCodes, out) }.size
                        com.privatevault.app.security.PlainExportKind.CODES ->
                            com.privatevault.app.security.exportedCodes(entries)
                                .also { com.privatevault.app.security.writeCodesText(it, out) }.size
                    }
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            runCatching { android.provider.DocumentsContract.deleteDocument(resolver, uri) }
            throw cancelled
        } catch (_: Exception) {
            // Leave no half-written readable file behind, or say where it is.
            val deleted = runCatching { android.provider.DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
            throw IllegalStateException(if (deleted) "Couldn't save the export. The unfinished file was deleted."
                else "Couldn't save the export. Delete the unfinished file where you chose to save it.")
        }
        val codesInVault = entries.count { it.entry.type == EntryType.AUTHENTICATOR }
        notify(when (approval.kind) {
            com.privatevault.app.security.PlainExportKind.LOGINS ->
                "Saved ${quantity(saved, "login")} in a file that isn't encrypted. Delete it once you've imported it."
            com.privatevault.app.security.PlainExportKind.CODES ->
                "Saved ${quantity(saved, "code")} in a file that isn't encrypted. Delete it once you've imported it." +
                    (if (saved < codesInVault) " ${quantity(codesInVault - saved, "code")} with an unreadable setup key left out." else "")
        }, StatusKind.SUCCESS)
    }

    /** Google Authenticator transfer QR codes for every code, after [approvePlainExport] for codes. Null without one. */
    internal suspend fun codeTransferPages(): com.privatevault.app.security.CodeTransferPages? {
        takePlainExportApproval(com.privatevault.app.security.PlainExportKind.CODES) ?: return null
        return try {
            val codes = com.privatevault.app.security.exportedCodes(dao().allEntries())
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.privatevault.app.security.googleAuthenticatorTransfer(codes, java.security.SecureRandom().nextInt())
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            notify("Couldn't make the transfer QR codes. Try again.", StatusKind.ERROR)
            null
        }
    }

    fun restoreBackup(uri: Uri, password: CharArray, withKit: Boolean = false) = securedLaunch("Couldn't open that backup. Check the file and its password.") {
        try {
            cancelRestore()
            val activeKey = requireNotNull(sessionKey)
            val input = requireNotNull(getApplication<Application>().contentResolver.openInputStream(uri))
            val prepared = input.use { openBackup(it, password, activeKey, withKit) }
            if (sessionKey !== activeKey || _status.value !is VaultStatus.Unlocked) { prepared.close(); return@securedLaunch }
            preparedRestore = prepared
            val data = prepared.data
            showRestoreReview(data)
        } finally {
            password.fill('\u0000')
        }
    }

    /** The restore review: what the backup holds and what happens to this device's sync group. */
    private suspend fun showRestoreReview(data: com.privatevault.app.backup.BackupData) {
        val impact = currentRestoreSyncImpact()
        val localId = deviceIdentityStore.getOrCreate().deviceId
        _restoreSyncImpact.value = impact
        _restoreCanMoveRole.value = impact.role == com.privatevault.app.backup.RestoreGroupRole.MANAGER &&
            managingRoleCandidates(_pairedDevices.value).any { it.deviceId != localId }
        _restoreSummary.value = (com.privatevault.app.backup.RestoreReview.contents(data.entries.size,
            data.entries.count { it.type == com.privatevault.app.data.EntryType.AUTHENTICATOR },
            data.groups.size, data.photos.size, data.passkeys.size,
            pins = data.entries.count { it.type == EntryType.PIN }) + " " +
            com.privatevault.app.backup.RestoreReview.setAsideNote(data.setAsideItems) + " " +
            com.privatevault.app.backup.RestoreReview.syncNote(impact)).replace("  ", " ").trim()
    }

    private suspend fun currentRestoreSyncImpact(): com.privatevault.app.backup.RestoreSyncImpact {
        val db = database ?: return com.privatevault.app.backup.RestoreSyncImpact.NONE
        val vaultId = db.dao().settings()?.vaultId ?: return com.privatevault.app.backup.RestoreSyncImpact.NONE
        return com.privatevault.app.backup.RestoreReview.syncImpact(
            db.syncDao().membershipEvents(vaultId).map { it.toEvent() }, deviceIdentityStore.getOrCreate().deviceId)
    }

    /** What [leaveGroupBeforeRestore] did: a signed leave request saved, and the local split done. */
    private data class RestoreLeave(val requestSaved: Boolean, val split: Boolean)

    /**
     * Before a restore replaces the vault, this device leaves its sync group the way "Leave the group"
     * does: a member first signs a leave request (sent later over Wi-Fi and Google Drive), so the
     * managing device removes it and the others learn; then the local split gives this device a new
     * identity, so it can pair with the old group again. The managing device has nobody to ask.
     */
    private suspend fun leaveGroupBeforeRestore(): RestoreLeave {
        val role = currentRestoreSyncImpact().role
        if (role == com.privatevault.app.backup.RestoreGroupRole.NONE) return RestoreLeave(false, false)
        val db = requireNotNull(database)
        var saved = false
        if (role == com.privatevault.app.backup.RestoreGroupRole.MEMBER) {
            val vaultId = requireNotNull(db.dao().settings()).vaultId
            val mirror = lockedSyncStore.snapshot()
            val addresses = mirror?.peerAddresses?.filterKeys { id -> id !in mirror.clientOnlyPeers }?.values?.toList().orEmpty()
            val notice = db.prepareLeaveNotice(deviceIdentityStore, addresses, com.privatevault.app.sync.LanSyncService.syncPort(vaultId))
            // Sealed for Google Drive while this device still holds the group keys.
            val drive = runCatching { com.privatevault.app.sync.CloudSyncRunner.leaveFile(lockedSyncStore, notice) }.getOrNull()
            lockedSyncStore.savePendingLeave(if (drive == null) notice else notice.copy(driveName = drive.first,
                driveFile = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(drive.second)))
            saved = true
        }
        // The restore replaces every sync table anyway; only the new identity matters here. Unresolved
        // conflicts can refuse the split, and the restore then goes on with the current identity.
        val split = runCatching { db.leaveSyncGroup(deviceIdentityStore) }.isSuccess
        return RestoreLeave(saved, split)
    }

    fun confirmRestore() = securedLaunch("Couldn't restore the backup.") {
        val prepared = preparedRestore ?: return@securedLaunch
        getApplication<Application>().stopService(android.content.Intent(getApplication(), com.privatevault.app.sync.LanSyncService::class.java))
        val leave = leaveGroupBeforeRestore()
        try { VaultBackupManager(getApplication(), dao(), photoStore).commitRestore(prepared) }
        catch (failure: Exception) {
            // Without the split, nothing changed: this device stays in its group and asks nobody to remove it.
            // After the split, it already left: its new group is published.
            if (leave.requestSaved && !leave.split) lockedSyncStore.clearPendingLeave()
            if (leave.split) { lockedSyncStore.clear(); runCatching { lockedSyncStore.publish(requireNotNull(database)) } }
            throw failure
        }
        lockedSyncStore.clear()
        // A restore leaves this device in a group of its own: Devices & sync explains how to reconnect the others.
        com.privatevault.app.setup.RestoreReconnectStore.restored(getApplication())
        // PK-1: the restored passkeys get a new site index under a new key before the vault locks.
        com.privatevault.app.passkeys.PasskeySiteIndexStore.refresh(getApplication(), newKey = true) { dao().passkeySummaries().map { it.rpId } }
        if (leave.requestSaved) {
            // The service and the Drive pass deliver the saved leave request (it survives clear()).
            runCatching { com.privatevault.app.sync.LanSyncService.start(getApplication()) }
            com.privatevault.app.sync.CloudSyncRunner.request(getApplication())
        }
        _lightMode.value = prepared.data.lightMode
        // Backups made before Nuvori 2.2.4 have no colors; the vault then keeps the colors of this device.
        prepared.data.appearanceAccent?.let { accent -> prepared.data.appearanceSurface?.let { surface ->
            runCatching { com.privatevault.app.appearance.AppearanceStore.setLocal(getApplication(), com.privatevault.app.appearance.Appearance(accent, surface), java.time.Instant.now().toString(), null) }
        } }
        _nfcEnabled.value = prepared.data.nfcEnabled && nfcSupported
        _securitySettings.value = (dao().settings() ?: com.privatevault.app.data.VaultSettings())
        preferences.edit().putBoolean("light_mode", _lightMode.value).putBoolean("nfc_enabled", _nfcEnabled.value).commit()
        biometricGate.clearDailySession()
        // Opened with its kit: "Use this Recovery Kit on this device too?" at the next unlock (SPEC 5.3).
        restoreKitId?.let { id -> runCatching { recoveryKits.offerToAddKit(id) } }
        cancelRestore()
        notify("Backup restored. Unlock with your current master password, not the backup's. Then turn on fingerprint or face unlock again. If you use other devices, reconnect them in Devices & sync.", StatusKind.SUCCESS)
        lock(LockReason.RESTORED)
    }

    /**
     * Google sign-in for Drive backup and for a restore from Drive. Call it first with no [answer];
     * when it returns a screen, the UI shows it and calls again with Google's [answer]. Returns null
     * when finished. [onSignedIn] runs once the account is ready.
     */
    internal suspend fun signInForDriveBackup(answer: android.content.Intent? = null, fromGoogle: Boolean = false,
        onSignedIn: suspend () -> Unit): android.app.PendingIntent? {
        touch()
        val app = getApplication<Application>()
        val signIn = com.privatevault.app.sync.GoogleDriveSignIn
        try {
            val outcome = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                if (fromGoogle) signIn.fromIntent(app, answer) else signIn.authorize(app)
            }
            when (outcome) {
                is com.privatevault.app.sync.GoogleDriveSignIn.Outcome.NeedsUser -> {
                    if (!fromGoogle) return outcome.intent
                    notify("Google didn't allow access to Drive. Nothing changed.", StatusKind.WARNING)
                }
                com.privatevault.app.sync.GoogleDriveSignIn.Outcome.Canceled ->
                    notify("Google sign-in was cancelled. Nothing changed.", StatusKind.INFO)
                is com.privatevault.app.sync.GoogleDriveSignIn.Outcome.Failed -> notify(outcome.message, StatusKind.ERROR)
                is com.privatevault.app.sync.GoogleDriveSignIn.Outcome.Token -> {
                    com.privatevault.app.backup.DriveBackupRunner.connect(app, outcome.accessToken)
                    onSignedIn()
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: com.privatevault.app.sync.CloudException) {
            notify(com.privatevault.app.backup.DriveBackupRunner.message(failure.error), StatusKind.ERROR)
        } catch (_: Exception) { notify("Couldn't connect Google Drive. Try again.", StatusKind.ERROR) }
        return null
    }

    /** Turns on Google Drive backup after sign-in. [password] must be the current master password. */
    fun turnOnDriveBackup(password: CharArray, interval: Long) = securedLaunch("Couldn't turn on Google Drive backup. Check your master password.") {
        try {
            // The backups open with this password, so it must be the master password the user knows.
            require(isMasterPassword(password)) { "That isn't your master password. Try again." }
            val key = requireNotNull(sessionKey).copyOf()
            try {
                com.privatevault.app.backup.DriveBackupRunner.turnOn(getApplication(), password, key, interval)
                noteDriveBackupTurnedOn(key)
            } finally { key.fill(0) }
            requestDriveBackup(force = true)
            notify("Google Drive backup is on. The first backup is running.", StatusKind.SUCCESS)
        } finally {
            password.fill('\u0000')
        }
    }

    fun turnOffDriveBackup() = securedLaunch("Couldn't turn off Google Drive backup.") {
        com.privatevault.app.backup.DriveBackupRunner.turnOff(getApplication())
        notify("Google Drive backup is off. Backups already in your Drive stay there.", StatusKind.SUCCESS)
    }

    fun setDriveBackupInterval(interval: Long) {
        touch()
        com.privatevault.app.backup.DriveBackupRunner.setInterval(getApplication(), interval)
        // A shorter interval can make a backup due at once.
        requestDriveBackup(force = false)
    }

    fun backUpToDriveNow() {
        touch()
        if (sessionKey == null) return
        requestDriveBackup(force = true)
        notify("Backing up to Google Drive…", StatusKind.PROGRESS)
    }

    /** Lists the backups in Google Drive into [driveBackups]. Call it from [signInForDriveBackup]. */
    internal suspend fun findDriveBackups() {
        try {
            _driveBackups.value = com.privatevault.app.backup.DriveBackupRunner.list(getApplication())
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: com.privatevault.app.sync.CloudException) {
            notify(com.privatevault.app.backup.DriveBackupRunner.message(failure.error), StatusKind.ERROR)
        } catch (_: Exception) { notify("Couldn't read your Google Drive. Try again.", StatusKind.ERROR) }
    }

    fun closeDriveBackups() { _driveBackups.value = null }

    /**
     * Downloads [backup] and validates it with [password], like a file restore. The usual review
     * then asks before anything is replaced; the restored vault gets a new vault ID.
     */
    internal fun restoreFromDrive(backup: com.privatevault.app.backup.DriveBackupFile, password: CharArray, withKit: Boolean = false) =
        securedLaunch("Couldn't open that backup. Check its password and your connection.") {
            val app = getApplication<Application>()
            val temporary = java.io.File(app.cacheDir, "drive-restore-${UUID.randomUUID()}.tmp")
            try {
                cancelRestore()
                val activeKey = requireNotNull(sessionKey)
                notify("Downloading the backup…", StatusKind.PROGRESS)
                com.privatevault.app.backup.DriveBackupRunner.download(app, backup, temporary)
                val prepared = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    java.io.FileInputStream(temporary).use { openBackup(it, password, activeKey, withKit) }
                }
                if (sessionKey !== activeKey || _status.value !is VaultStatus.Unlocked) { prepared.close(); return@securedLaunch }
                _driveBackups.value = null
                preparedRestore = prepared
                val data = prepared.data
                showRestoreReview(data)
            } finally {
                temporary.delete()
                password.fill('\u0000')
            }
        }

    private var driveBackupCheckJob: kotlinx.coroutines.Job? = null

    /**
     * Check a backup (SYNC-3b): downloads this phone's newest Drive backup and opens it with [password],
     * like the first half of a restore, then discards it. Nothing in the vault changes. Clears [password].
     */
    internal fun checkDriveBackup(password: CharArray) {
        touch()
        val db = database
        val key = sessionKey?.copyOf()
        if (db == null || key == null || _status.value !is VaultStatus.Unlocked) { password.fill('\u0000'); key?.fill(0); return }
        driveBackupCheckJob?.cancel()
        driveBackupCheckJob = viewModelScope.launch {
            com.privatevault.app.backup.DriveBackupCheck.run(getApplication(), VaultBackupManager(getApplication(), db.dao(), photoStore),
                password, key)
        }
    }

    /** Stops a running check (its files are still deleted) and closes its result. */
    internal fun cancelDriveBackupCheck() {
        driveBackupCheckJob?.cancel()
        driveBackupCheckJob = null
        com.privatevault.app.backup.DriveBackupCheck.reset()
    }

    fun clearNotice(shown: UserNotice) { _notice.compareAndSet(shown, null) }

    private fun securedLaunch(failure: String = "That action failed", block: suspend () -> Unit) = viewModelScope.launch {
        touch()
        runCatching { block() }.onFailure {
            if (it is kotlinx.coroutines.CancellationException) throw it
            notify(it.userMessage(failure), StatusKind.ERROR)
        }
    }

    private fun dao() = requireNotNull(database) { "Vault is locked" }.dao()

    /**
     * WALL-1: the paired devices that must update before other cards can be added (they would set them aside); empty
     * when every device reads them, or with no sync group. Unreadable sync state keeps adding closed.
     */
    fun devicesWithoutOtherCards(): List<String> = devicesWithoutType(EntryType.PASS)

    /** The same for PINs. */
    internal fun devicesWithoutPins(): List<String> = devicesWithoutType(EntryType.PIN)

    private fun devicesWithoutType(type: EntryType): List<String> =
        runCatching { lockedSyncStore.devicesWithoutItemType(type.name) }.getOrDefault(listOf("your other devices"))

    /** Why adding an item of [type] waits, or null: every paired device reads it, or it is one every version reads. */
    private fun addingWaits(type: EntryType): String? = when (type) {
        EntryType.PASS -> com.privatevault.app.cards.OtherCardRules.waitingLine(devicesWithoutOtherCards())
        EntryType.PIN -> com.privatevault.app.pins.PinRules.waitingLine(devicesWithoutPins())
        EntryType.CARD, EntryType.QUESTION, EntryType.PASSWORD, EntryType.NOTE, EntryType.AUTHENTICATOR, EntryType.AUTOFILL -> null
    }

    private fun EntryType.noticeName() = when (this) {
        EntryType.CARD -> "Card"
        EntryType.PASSWORD -> "Login"
        EntryType.QUESTION -> "Security question"
        EntryType.NOTE -> "Note"
        EntryType.AUTHENTICATOR -> "Authenticator"
        EntryType.AUTOFILL -> "Autofill details"
        EntryType.PASS -> "Other card"
        EntryType.PIN -> "PIN"
    }

    private fun quantity(amount: Int, noun: String) = "$amount ${if (amount == 1) noun else noun + "s"}"

    /**
     * [open]: the locked item was open when this save was asked for. The grant may end before the save gets here, as the app
     * leaves the screen, and what was typed must not be lost for that.
     */
    private suspend fun saveLocalEntry(entry: VaultEntry, groupIds: Set<String>, open: Boolean = false) {
        val activeDatabase = requireNotNull(database) { "Vault is locked" }
        // WALL-1: a new other card or PIN waits until every paired device reads them, whatever screen saves it (the add
        // rows say so too). A device that doesn't would keep it aside and not show it. Editing one already here goes on.
        val stored = activeDatabase.dao().entryRow(entry.id)
        if (stored == null) addingWaits(entry.type)?.let { throw IllegalArgumentException(it) }
        // Without the code, only whether a locked item is a favorite, its tags and its groups change.
        else if (!open && !com.privatevault.app.lock.onlyOpenFieldsDiffer(stored, entry)) locks.requireOpen(stored)
        com.privatevault.app.sync.LocalEntryChangeWriter(activeDatabase, deviceIdentityStore)
            .save(entry, groupIds, requireNotNull(sessionKey))
        // A replaced password joins the login's previous passwords, which sync on their own.
        publishPasswordHistory()
    }

    // Previous passwords sync with the group (PasswordHistorySync). Recently deleted stays on this phone (TrashedEntry).

    private val _trash = MutableStateFlow<List<com.privatevault.app.data.TrashedEntry>>(emptyList())
    val trash = _trash.asStateFlow()
    /** Deleted passkeys kept on this device (no keys in the list). */
    private val _passkeyTrash = MutableStateFlow<List<com.privatevault.app.data.TrashedPasskeySummary>>(emptyList())
    val passkeyTrash = _passkeyTrash.asStateFlow()

    /** A login's earlier passwords, newest first. Empty while the vault is locked. */
    suspend fun passwordHistory(entryId: String): List<com.privatevault.app.data.PasswordHistoryEntry> =
        database?.dao()?.passwordHistory(entryId).orEmpty()

    /** Password health: each login's newest Previous passwords time, by login id. Empty while the vault is locked. */
    suspend fun passwordChangeTimes(): Map<String, Long> =
        database?.dao()?.passwordChangeTimes().orEmpty().associate { it.entryId to it.replacedAt }

    fun clearPasswordHistory(entryId: String, done: () -> Unit = {}) = securedLaunch("Couldn't clear the previous passwords.") {
        dao().clearPasswordHistory(entryId)
        // Paired devices forget them too, once every device reads previous passwords.
        publishPasswordHistory()
        done()
        notify("Previous passwords cleared", StatusKind.SUCCESS)
    }

    fun loadTrash() = securedLaunch("Couldn't open Recently deleted.") {
        _trash.value = screenTrash(dao())
        _passkeyTrash.value = requireNotNull(database).passkeyTrash().summaries()
    }

    /** Recently deleted as its page holds it: names only, and a locked item by its covered name. Restore reads the row. */
    private suspend fun screenTrash(dao: com.privatevault.app.data.VaultDao) = dao.trash().map { item ->
        val name = if (!com.privatevault.app.lock.LockRules.canLock(item.type.name)) item.title
            else runCatching { com.privatevault.app.sync.SyncEntryCodec.parseTrash(item.entryJson) }.getOrNull().let { kept ->
                if (kept == null || kept.hasLockMark) com.privatevault.app.lock.LockRules.coveredName(item.type.name, item.title,
                    kept?.primaryValue.orEmpty(), kept?.notes.orEmpty())
                else item.title
            }
        item.copy(title = name, entryJson = "")
    }

    /**
     * Saves a deleted passkey again with its own credential ID, as this device's next signed change of it, so every
     * paired device puts it back too ([com.privatevault.app.sync.LocalPasskeyChangeWriter.restore]).
     */
    fun restoreTrashedPasskey(item: com.privatevault.app.data.TrashedPasskeySummary) = securedLaunch("Couldn't restore that passkey.") {
        val db = requireNotNull(database) { "Vault is locked" }
        val key = requireNotNull(sessionKey).copyOf()
        val result = try {
            com.privatevault.app.sync.LocalPasskeyChangeWriter(db, deviceIdentityStore).restore(item.passkeyId, key)
        } finally { key.fill(0) }
        if (result == com.privatevault.app.sync.PasskeyTrashRules.Restore.SAVE)
            com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
        _passkeyTrash.value = db.passkeyTrash().summaries()
        refreshPasskeys()
        val app = getApplication<Application>()
        when (result) {
            com.privatevault.app.sync.PasskeyTrashRules.Restore.SAVE ->
                notify(app.getString(R.string.passkey_trash_restored_notice), StatusKind.SUCCESS)
            com.privatevault.app.sync.PasskeyTrashRules.Restore.ALREADY_SAVED ->
                notify(app.getString(R.string.passkey_trash_already_saved_notice), StatusKind.INFO)
            com.privatevault.app.sync.PasskeyTrashRules.Restore.DIFFERENT_PASSKEY ->
                notify(app.getString(R.string.passkey_trash_different_passkey_notice), StatusKind.WARNING)
        }
    }

    fun forgetTrashedPasskey(item: com.privatevault.app.data.TrashedPasskeySummary) = securedLaunch("Couldn't delete that passkey.") {
        val db = requireNotNull(database) { "Vault is locked" }
        db.passkeyTrash().forget(item.passkeyId)
        _passkeyTrash.value = db.passkeyTrash().summaries()
    }

    /**
     * Restores a deleted entry as a new entry (new ID), through the normal signed change, so it
     * syncs to paired devices like any new item. It goes back into folders that still exist and
     * take its type, and keeps its previous passwords. Photos were not kept.
     */
    fun restoreTrashed(item: com.privatevault.app.data.TrashedEntry) = securedLaunch("Couldn't restore that item.") {
        val db = requireNotNull(database) { "Vault is locked" }
        // Read again: the page's copy of a PIN has no PIN in it (screenTrash).
        val kept = requireNotNull(db.dao().trashed(item.id)) { "That item isn't in Recently deleted anymore." }
        val stored = com.privatevault.app.sync.SyncEntryCodec.parseTrash(kept.entryJson)
        val authenticator = stored.linkedAuthenticatorId.takeIf { id ->
            id.isNotBlank() && stored.type == com.privatevault.app.data.EntryType.PASSWORD &&
                db.dao().entry(id)?.entry?.type == com.privatevault.app.data.EntryType.AUTHENTICATOR
        }.orEmpty()
        val wanted = item.groupIds.lines().filter(String::isNotBlank).toSet()
        val groups = db.dao().allGroupsWithEntries().map { it.group }
            .filter { it.id in wanted && (it.folderType == null || it.folderType == stored.type) }
        // One typed folder at most, as the editor allows.
        val groupIds = (groups.filter { it.folderType == null } + groups.filter { it.folderType != null }.take(1)).map { it.id }.toSet()
        val now = System.currentTimeMillis()
        val restored = stored.copy(id = UUID.randomUUID().toString(), linkedAuthenticatorId = authenticator, updatedAt = now, lastOpenedAt = 0)
        saveLocalEntry(restored, groupIds)
        db.withTransaction {
            db.dao().moveHistory(item.entryId, restored.id)
            db.dao().deleteTrashRow(item.id)
            // A card or login comes back with a new ID: the PINs linked to the old one follow it.
            if (restored.type.name in com.privatevault.app.pins.PinRules.LINK_TYPES && db.dao().entryRow(item.entryId) == null)
                com.privatevault.app.pins.PinStore(db, deviceIdentityStore, requireNotNull(sessionKey)).moveLinks(item.entryId, restored.id)
        }
        publishPasswordHistory()
        _trash.value = screenTrash(db.dao())
        refresh()
        notify("${restored.type.noticeName()} restored", StatusKind.SUCCESS)
    }

    fun forgetTrashed(item: com.privatevault.app.data.TrashedEntry) = securedLaunch("Couldn't delete that item.") {
        dao().forgetTrashed(item.id)
        // Paired devices drop the previous passwords of a login deleted for good.
        publishPasswordHistory()
        _trash.value = screenTrash(dao())
    }

    // PINs (pins/). The screens hold names and links; a PIN is read one at a time with the proof of its own check.

    private val pinMisses = com.privatevault.app.pins.PinCheckRules.Misses()

    /** Starts the check for one PIN: a fingerprint or face, or why it is the master password. Null while locked. */
    internal fun startPinCheck(id: String): com.privatevault.app.pins.PinStart? {
        touch()
        val session = sessionKey ?: return null
        if (_status.value !is VaultStatus.Unlocked) return null
        return com.privatevault.app.pins.PinStart.of(getApplication(), id, session)
    }

    /** The master password check for one PIN ([checkMasterPassword]). Clears [password]. */
    internal suspend fun checkPinPassword(id: String, password: CharArray): com.privatevault.app.pins.PinPasswordResult {
        val session = sessionKey
        return when (val check = checkMasterPassword(password)) {
            is com.privatevault.app.lock.MasterPasswordCheck.Right -> session
                ?.let { com.privatevault.app.pins.PinProof.afterMasterPassword(id, it, check.proof) }
                ?.let { com.privatevault.app.pins.PinPasswordResult.Passed(it) } ?: com.privatevault.app.pins.PinPasswordResult.NotChecked
            is com.privatevault.app.lock.MasterPasswordCheck.Wrong -> com.privatevault.app.pins.PinPasswordResult.Wrong(check.left)
            is com.privatevault.app.lock.MasterPasswordCheck.Wait -> com.privatevault.app.pins.PinPasswordResult.Wait(check.time)
            com.privatevault.app.lock.MasterPasswordCheck.Locked -> com.privatevault.app.pins.PinPasswordResult.Locked
            com.privatevault.app.lock.MasterPasswordCheck.NotChecked -> com.privatevault.app.pins.PinPasswordResult.NotChecked
        }
    }

    /**
     * The open vault's master password, asked for by a PIN or the lock code. Wrong passwords count with the lock
     * screen's, so its wait applies here and there; [com.privatevault.app.pins.PinCheckRules.WRONG_PASSWORDS] in a row, for
     * both together, lock the vault. A right one also makes the PINs' fingerprint key when there is none, and wrong lock
     * codes start over. Clears [password].
     */
    private suspend fun checkMasterPassword(password: CharArray): com.privatevault.app.lock.MasterPasswordCheck {
        val app = getApplication<Application>()
        val session = sessionKey
        if (session == null || _status.value !is VaultStatus.Unlocked || _checkingPassword.value) {
            password.fill('\u0000')
            return com.privatevault.app.lock.MasterPasswordCheck.NotChecked
        }
        touch()
        val failures = preferences.getInt(UNLOCK_FAILURES, 0)
        val wait = com.privatevault.app.security.UnlockThrottle.waitMillis(failures,
            preferences.getLong(UNLOCK_FAILED_AT, 0L), System.currentTimeMillis())
        if (wait > 0) {
            password.fill('\u0000')
            return com.privatevault.app.lock.MasterPasswordCheck.Wait(com.privatevault.app.security.UnlockThrottle.describe(wait))
        }
        _checkingPassword.value = true
        try {
            val proof = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.privatevault.app.security.MasterPasswordProof.check(session, password) { keyManager.unlock(it) }
            }
            if (proof == null) {
                preferences.edit().putInt(UNLOCK_FAILURES, (failures + 1).coerceAtMost(1000))
                    .putLong(UNLOCK_FAILED_AT, System.currentTimeMillis()).commit()
                val left = pinMisses.wrong()
                if (left > 0) return com.privatevault.app.lock.MasterPasswordCheck.Wrong(left)
                if (sessionKey === session) {
                    notify(app.getString(R.string.pins_locked_notice), StatusKind.WARNING)
                    lock(LockReason.MANUAL)
                }
                return com.privatevault.app.lock.MasterPasswordCheck.Locked
            }
            pinMisses.right()
            locks.masterPasswordRight()
            preferences.edit().remove(UNLOCK_FAILURES).remove(UNLOCK_FAILED_AT).apply()
            if (sessionKey !== session || _status.value !is VaultStatus.Unlocked)
                return com.privatevault.app.lock.MasterPasswordCheck.NotChecked
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.privatevault.app.pins.PinKey.prepareAfterMasterPassword(app, inPinCheck = true)
            }
            return com.privatevault.app.lock.MasterPasswordCheck.Right(proof)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return com.privatevault.app.lock.MasterPasswordCheck.NotChecked
        } finally {
            password.fill('\u0000')
            _checkingPassword.value = false
        }
    }

    /**
     * [checkMasterPassword] for everything else that asks for it while the vault is open, so no other place lets someone
     * try passwords without end. False for a wrong one; throws an [IllegalStateException] that says why when it wasn't
     * checked. [password] stays as it is: the caller still needs it, and wipes it.
     */
    private suspend fun isMasterPassword(password: CharArray): Boolean = when (val check = checkMasterPassword(password.copyOf())) {
        is com.privatevault.app.lock.MasterPasswordCheck.Right -> true
        is com.privatevault.app.lock.MasterPasswordCheck.Wrong -> false
        is com.privatevault.app.lock.MasterPasswordCheck.Wait ->
            throw IllegalStateException(getApplication<Application>().getString(R.string.pins_password_wait, check.time))
        com.privatevault.app.lock.MasterPasswordCheck.Locked -> throw IllegalStateException(lockText(R.string.pins_locked_notice))
        com.privatevault.app.lock.MasterPasswordCheck.NotChecked -> throw IllegalStateException(lockText(R.string.pins_password_failed))
    }

    /**
     * One PIN, for the check in [proof], once. A locked PIN also takes the lock code's [pass], once, however the screen came
     * here: its stored row decides. Null when one of them doesn't open it, the vault locked or the PIN is gone.
     */
    internal suspend fun readPin(id: String, proof: com.privatevault.app.pins.PinProof,
        pass: com.privatevault.app.lock.LockPass? = null): com.privatevault.app.pins.ShownPin? {
        val db = database ?: return null
        val session = sessionKey ?: return null
        if (_status.value !is VaultStatus.Unlocked || !proof.open(id, session)) return null
        val entry = runCatching { db.dao().entryRow(id) }.getOrElse {
            if (it is kotlinx.coroutines.CancellationException) throw it
            null
        }
        if (sessionKey !== session || _status.value !is VaultStatus.Unlocked) return null
        if (entry == null || entry.type != EntryType.PIN || locks.shutsPin(entry) && !locks.opensPin(id, pass)) return null
        return com.privatevault.app.pins.ShownPin(entry.secondaryValue)
    }

    /** Copies a PIN that was just read, as a sensitive clip that clears by itself. False when Android refused it. */
    internal fun copyPin(pin: com.privatevault.app.pins.ShownPin): Boolean {
        touch()
        val app = getApplication<Application>()
        val copied = runCatching { com.privatevault.app.security.ClipboardGuard.copy(app, "PIN", pin.text) }.isSuccess
        notify(app.getString(if (copied) R.string.pins_copied else R.string.pins_copy_failed),
            if (copied) StatusKind.SUCCESS else StatusKind.ERROR)
        return copied
    }

    /** Why a PIN wasn't copied ([text]), where no PIN sheet says it. */
    internal fun notifyPinNotRead(@androidx.annotation.StringRes text: Int) =
        notify(getApplication<Application>().getString(text), StatusKind.WARNING)

    /** Adds a PIN ([id] null) or saves an edit; [pin] null keeps the saved one. [done] runs once it is saved. */
    internal fun savePin(id: String?, name: String, linkedId: String, pin: String?, done: () -> Unit) = securedLaunch("Couldn't save that PIN.") {
        val open = id != null && locks.isOpenNow(id)
        val rules = com.privatevault.app.pins.PinRules
        // An edit may leave a longer name from another device as it is (PinStore.update).
        require(id != null || rules.nameFits(name)) { "Enter a name of up to ${rules.NAME_MAX} characters." }
        val value = pin?.let { requireNotNull(rules.normalize(it)) { "A PIN is ${rules.PIN_MIN} to ${rules.PIN_MAX} digits or letters." } }
        if (id == null) saveLocalEntry(VaultEntry(type = EntryType.PIN, title = name.trim(),
            secondaryValue = requireNotNull(value) { "Enter the PIN." }, tertiaryValue = linkedId), emptySet())
        else {
            if (!open) requireOpenItem(id)
            com.privatevault.app.pins.PinStore(requireNotNull(database) { "Vault is locked" }, deviceIdentityStore,
                requireNotNull(sessionKey)).update(id, name.trim(), linkedId, value)
        }
        done()
        refresh()
        notify("PIN saved", StatusKind.SUCCESS)
    }

    internal fun deletePin(id: String) = securedLaunch("Couldn't delete that PIN.") {
        if (!locks.isOpenNow(id)) requireOpenItem(id)
        com.privatevault.app.pins.PinStore(requireNotNull(database) { "Vault is locked" }, deviceIdentityStore,
            requireNotNull(sessionKey)).delete(id)
        refresh()
        notify("PIN deleted", StatusKind.SUCCESS)
    }

    /** PINs have their own screens and their own check: the ways other items are saved, copied and starred refuse them. */
    private fun refusePin(type: EntryType) = require(type != EntryType.PIN) { "PINs are changed on the PINs page." }

    /** Why the fingerprint or face can't show PINs yet; null when it can, or when there is none. */
    internal suspend fun pinFingerprintWaits(): com.privatevault.app.pins.PinPasswordReason? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.privatevault.app.pins.PinKey.waitsForPassword(getApplication()) }.getOrNull()
        }

    /**
     * Right after the master password opened the vault: the PIN check's first fingerprint key is ready before it is
     * needed. One that a changed fingerprint or face ended isn't replaced here: the PIN check asks and says why.
     */
    private fun preparePinKey() {
        pinMisses.right()
        locks.masterPasswordRight()
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            com.privatevault.app.pins.PinKey.prepareAfterMasterPassword(getApplication(), inPinCheck = false)
        }
    }

    fun emptyTrash() = securedLaunch("Couldn't empty Recently deleted.") {
        dao().emptyTrash()
        publishPasswordHistory()
        _trash.value = emptyList()
        _passkeyTrash.value = emptyList()
        notify("Recently deleted is empty", StatusKind.SUCCESS)
    }

    private suspend fun saveLocalGroup(group: VaultGroup) {
        com.privatevault.app.sync.LocalGroupChangeWriter(requireNotNull(database), deviceIdentityStore)
            .save(group, requireNotNull(sessionKey))
    }

    private suspend fun refresh() {
        val syncDatabase = database ?: return
        try {
            refreshFrom(syncDatabase)
        } catch (closed: kotlinx.coroutines.CancellationException) {
            throw closed
        } catch (closed: Exception) {
            // The vault locked while this refresh waited: lock() closed its database ("connection pool has been
            // closed") and dropped the session key (requireNotNull fails). Nothing is left to show, so stop
            // quietly. Any error while the same vault is still open is real and still surfaces.
            if (database === syncDatabase && _status.value is VaultStatus.Unlocked) throw closed
        }
    }

    private suspend fun refreshFrom(syncDatabase: VaultDatabase) {
        val syncDao = syncDatabase.dao()
        val passkeys = syncDao.passkeySummaries()
        // PK-1: the passkey sheet's site index follows every unlock and every change; it re-reads inside its own lock.
        com.privatevault.app.passkeys.PasskeySiteIndexStore.refresh(getApplication()) { syncDao.passkeySummaries().map { it.rpId } }
        val turn = ++refreshStarted
        // The lock code first: it decides which items the lists get as covered copies.
        val lock = requireNotNull(sessionKey).copyOf().let { key -> try { locks.load(syncDatabase, key) } finally { key.fill(0) } }
        val entries = syncDao.screenEntries(lock.state)
        val pinItems = syncDao.pinItems()
        val opened = locks.readOpened(syncDatabase)
        val groups = syncDao.allGroupsWithEntries().map { it.group }
        val vaultId = syncDao.settings()?.vaultId.orEmpty()
        val self = deviceIdentityStore.getOrCreate().deviceId
        val members = syncDatabase.syncDao().memberships(vaultId)
        val paired = members.filter { it.deviceId != self }
        val membershipEvents = syncDatabase.syncDao().membershipEvents(vaultId)
        val membership = membershipEvents.takeIf { it.isNotEmpty() }?.let {
            com.privatevault.app.sync.SyncMembershipManager.verify(it.map { event -> event.toEvent() })
        }
        val canHostPairing = if (membership != null)
            membership.managerDeviceId == self && membership.pendingTransferDeviceId == null
            else paired.isEmpty() && syncDatabase.syncDao().vaultState() == null
        val canRemoveOnlyPeer = paired.count { it.status == com.privatevault.app.sync.MemberStatus.ACTIVE.name } == 1 &&
            membership != null && membership.pendingTransferDeviceId == null && membership.members.any {
                it.deviceId == self && it.status == com.privatevault.app.sync.MemberStatus.ACTIVE.name
            }
        val conflicts = com.privatevault.app.sync.SyncConflictResolver(syncDatabase, deviceIdentityStore,
            lockedSyncStore.photoBlobs, getApplication())
            .reviews(requireNotNull(sessionKey))
        val lostManager = syncDatabase.syncDao().lostManager(vaultId)
        // The shared master password (MasterPasswordSync): a failed read leaves the last known state as it is.
        val masterPassword = runCatching {
            val key = requireNotNull(sessionKey).copyOf()
            try { masterPasswordState(syncDatabase, key, self) } finally { key.fill(0) }
        }
        // The vault's background Wi-Fi schedule (SyncScheduleSync), kept for the window alarm. A failed read leaves it.
        val scheduleRead = runCatching {
            val key = requireNotNull(sessionKey).copyOf()
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    // A new managing device signs the schedule it inherited here; the publish below sends it.
                    com.privatevault.app.sync.SyncScheduleSync.refreshAndConfirm(getApplication(), syncDatabase,
                        deviceIdentityStore, lockedSyncStore, key)?.let {
                        SyncScheduleState(it.every, lockedSyncStore.devicesWithoutSyncSchedule().orEmpty(), it.setAtMs != null)
                    }
                }
            } finally { key.fill(0) }
        }
        if (database !== syncDatabase || _status.value !is VaultStatus.Unlocked) return
        _lostManager.value = lostManager
        _passkeys.value = passkeys
        // Not over what a later refresh shows already: an item locked meanwhile must not come back whole.
        if (turn > refreshShown) {
            refreshShown = turn
            _entries.value = entries
            _pins.value = pinItems
            showLocks(lock, entries, opened)
        }
        runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.privatevault.app.autofill.UnlockedProfileStore(getApplication()).publish(vaultId, entries.map { it.entry })
        } }
            .onFailure { notify("Autofill details could not be updated on this device.", StatusKind.WARNING) }
        _groups.value = groups
        _loaded.value = true
        // Before the other devices' part below, which can fail on its own: the watch gets the change either way.
        sendToWatch()
        _pairedDevices.value = paired
        _localSyncDevice.value = members.firstOrNull { it.deviceId == self }
        _canRemoveOnlyPeer.value = canRemoveOnlyPeer
        _syncManagerDeviceId.value = membership?.managerDeviceId
        _authorityTransfer.value = membership?.pendingTransferDeviceId?.let {
            AuthorityTransferState(it, membership.transferAccepted)
        }
        _lastAuthorityTransfer.value = membership?.events?.lastOrNull { it.action == com.privatevault.app.sync.MembershipAction.TRANSFER }
            ?.let { com.privatevault.app.sync.ReplaceTransfer(it.issuerDeviceId, it.subjectDeviceId) }
        scheduleRead.onSuccess { _syncSchedule.value = it }
        masterPassword.onSuccess { state ->
            val pending = state?.pending
            _masterPasswordSwitch.value = pending?.let { MasterPasswordSwitchState(it.managerName, it.epoch) }
            // Sync waits, locked or not, until this phone switches.
            runCatching { lockedSyncStore.setMasterPasswordSwitchPending(pending?.vaultId, pending?.current?.hash) }
        }
        _canHostDevicePairing.value = canHostPairing
        _removedNotice.value = lockedSyncStore.removalNotice()
        _pendingLeave.value = lockedSyncStore.pendingLeave() != null
        _syncConflicts.value = conflicts
        _rejectedSyncChanges.value = lockedSyncStore.rejectedCount()
        if (syncDatabase.syncDao().activeMembershipCount(vaultId) > 1 &&
            syncDatabase.syncDao().vaultState()?.transportSecret?.isNotBlank() == true) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { lockedSyncStore.publish(syncDatabase) }
            // At most once a day: drop history every active member already applied (HistoryCompaction).
            runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                lockedSyncStore.snapshot()?.let { com.privatevault.app.sync.HistoryCompaction.run(syncDatabase, it, lockedSyncStore.cloudState()) }
            } }
            if (database !== syncDatabase || _status.value !is VaultStatus.Unlocked) return
            if (!backgrounded && (android.os.Build.VERSION.SDK_INT < 33 ||
                    androidx.core.content.ContextCompat.checkSelfPermission(getApplication(), android.Manifest.permission.POST_NOTIFICATIONS) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED)) {
                runCatching { com.privatevault.app.sync.LanSyncService.start(getApplication()) }
                    .onFailure { notify("Open Devices & sync to resume automatic sync.", StatusKind.WARNING) }
            }
        }
    }

    /**
     * Sends the codes to the watch when it would show something new: a code, a name, a favorite, the most used order
     * or a logo. One send at a time, and only the newest of those that wait. It isn't tied to this screen: a lock or
     * closing Nuvori right after a change doesn't stop the send, which then wipes its key and forgets the codes.
     */
    private fun sendToWatch() {
        if (watchConnecting) return
        val activeDatabase = database ?: return
        val key = sessionKey?.copyOf() ?: return
        if (!_securitySettings.value.watchSyncEnabled) {
            settleWatch(activeDatabase, key)
            return
        }
        val vaultId = _securitySettings.value.vaultId
        val turn = com.privatevault.app.watch.WatchSyncPublisher.nextTurn()
        // Logins too, for the codes' logos on the watch (codeIconSites), but not their passwords.
        val shown = _entries.value.mapNotNull { row ->
            when (row.entry.type) {
                com.privatevault.app.data.EntryType.AUTHENTICATOR -> row.entry
                com.privatevault.app.data.EntryType.PASSWORD -> row.entry.copy(secondaryValue = "")
                else -> null
            }
        }
        val otherIds = _entries.value.mapNotNull { row ->
            row.entry.id.takeIf { row.entry.type != com.privatevault.app.data.EntryType.AUTHENTICATOR }
        } + _pins.value.map { it.id }
        val before = watchPublishJob
        val mine = ++watchSends
        // A locked vault is still this one; another database means that it was replaced.
        fun sameVault() = database === activeDatabase || database == null
        fun open() = database === activeDatabase && _status.value is VaultStatus.Unlocked
        watchPublishJob = watchScope.launch {
            try {
                // Read after the codes. Another id, or off: the sync group changed and this screen doesn't know yet, so
                // these may be the new group's codes, and the watch isn't connected to it.
                val stored = activeDatabase.dao().settings() ?: return@launch
                if (stored.vaultId != vaultId || !stored.watchSyncEnabled) {
                    if (open() && !watchConnecting) {
                        _securitySettings.value = stored
                        settleWatch(activeDatabase, key.copyOf())
                    }
                    return@launch
                }
                before?.join()
                if (mine != watchSends || !sameVault()) return@launch
                val accounts = watchSyncPublisher.accountsFor(shown)
                if (!sameVault()) return@launch
                watchSyncPublisher.keepOtherIds(otherIds)
                if (open() && accounts == lastWatchAccounts) {
                    // A change that waited may have left the codes as they were: nothing waits now.
                    watchSyncPublisher.publishWaiting(false)
                    return@launch
                }
                // Known again only once it went out, so a failed send is repeated by the next refresh.
                lastWatchAccounts = null
                val sent = watchSyncPublisher.publishAccounts(vaultId, key, accounts, turn)
                // Not after a lock: the list holds the setup keys.
                if (sent && open()) {
                    lastWatchAccounts = accounts
                    recordWatchSent()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (open()) {
                    refreshWatchConnection()
                    notify("Watch sync did not complete. Reconnect the watch and tap Sync codes.", StatusKind.WARNING)
                }
            } finally { key.fill(0) }
        }
    }

    /**
     * Watch codes are off, though the watch may still hold codes. After a change of sync group they go now, or with the
     * next refresh when that fails. A Connect that a lock cut short is finished instead. Wipes [key].
     */
    private fun settleWatch(activeDatabase: com.privatevault.app.data.VaultDatabase, key: ByteArray) {
        lastWatchAccounts = null
        watchScope.launch {
            try {
                // What is stored counts: Connect and Remove change the setting on screen first.
                val stored = activeDatabase.dao().settings() ?: return@launch
                if (stored.watchSyncEnabled) return@launch
                val earlier = listOfNotNull(activeDatabase.syncDao().lineageVaultId())
                // A Connect that started meanwhile replaces the watch's codes itself.
                fun superseded() = watchConnecting || _securitySettings.value.watchSyncEnabled
                if (superseded()) return@launch
                if (watchSyncPublisher.connectedTo(stored.vaultId, key)) {
                    if (superseded() || activeDatabase.dao().setWatchSync(true, stored.vaultId) == 0) return@launch
                    if (database !== activeDatabase || _status.value !is VaultStatus.Unlocked) return@launch
                    _securitySettings.value = requireNotNull(activeDatabase.dao().settings())
                    notify(kitText(R.string.watch_group_connect_finished), StatusKind.SUCCESS)
                    sendToWatch()
                } else if (!superseded() && watchSyncPublisher.eraseLeftover(key, earlier)) refreshWatchConnection()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Google Play services didn't take it, or the vault locked: the next refresh or unlock tries again.
            } finally { key.fill(0) }
        }
    }

    // Parser, crypto and I/O messages can quote the data being processed, so only the app's own
    // require/check messages are shown. Everything else gets the caller's fallback.
    private fun Throwable.userMessage(fallback: String): String {
        recoveryKitMessage(this)?.let { return it }
        val own = (this is IllegalArgumentException && this !is NumberFormatException) ||
            (this is IllegalStateException && this !is kotlinx.coroutines.CancellationException)
        val text = message
        return if (own && text != null && text.length < 160 && cause?.toString() != text &&
            text != "Failed requirement." && text != "Required value was null." && text != "Check failed.") text else fallback
    }

    suspend fun hostDevicePairing(password: CharArray, reverseLink: String? = null) {
        touch()
        try {
            val activeDatabase = requireNotNull(database) { "Unlock your vault before pairing" }
            val activeKey = requireNotNull(sessionKey) { "Unlock your vault before pairing" }
            require(_canHostDevicePairing.value) { "Add devices from the managing device" }
            // A new device proves the group's current password while pairing, so this phone must hold it.
            require(_masterPasswordSwitch.value == null) { "Enter the new master password first, then add the device." }
            require(isMasterPassword(password)) { "Incorrect master password" }
            check(database === activeDatabase && sessionKey === activeKey && _status.value is VaultStatus.Unlocked) {
                "Vault locked during verification. Unlock and try again."
            }
            devicePairing.host(activeDatabase, activeKey, password, reverseLink)
        } finally { password.fill('\u0000') }
    }

    /**
     * First run, "Join an existing vault": the master password typed once at setup, so pairing doesn't ask for it
     * again. Only in memory, only for the first pairing after setup: wiped when the vault locks and after
     * [JOIN_PASSWORD_HOLD_MS].
     */
    private var joinSetupPassword: CharArray? = null
    private var joinSetupPasswordUsed = false
    private var joinSetupPasswordExpiry: Job? = null

    private fun holdJoinSetupPassword(password: CharArray) {
        clearJoinSetupPassword()
        joinSetupPassword = password
        joinSetupPasswordExpiry = viewModelScope.launch { delay(JOIN_PASSWORD_HOLD_MS); clearJoinSetupPassword() }
    }

    private fun clearJoinSetupPassword() {
        joinSetupPassword?.fill('\u0000')
        joinSetupPassword = null
        joinSetupPasswordUsed = false
        joinSetupPasswordExpiry?.cancel()
        joinSetupPasswordExpiry = null
    }

    /**
     * Pairs with the password typed at "Join" setup, for the first pairing QR scanned after it. False when there is
     * none or it was already tried: the caller then asks for the password as before.
     */
    internal fun joinWithSetupPassword(link: String): Boolean {
        val held = joinSetupPassword ?: return false
        if (joinSetupPasswordUsed) return false
        joinSetupPasswordUsed = true
        val password = held.copyOf()
        viewModelScope.launch {
            try { joinDevicePairing(link, password) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            // The master password was changed since setup: scanning again asks for it.
            catch (_: java.security.GeneralSecurityException) { notify("The current password on this device is incorrect.", StatusKind.ERROR) }
            catch (error: Exception) { notify(error.message ?: "Couldn't start pairing. Try again.", StatusKind.ERROR) }
        }
        return true
    }

    suspend fun joinDevicePairing(link: String, password: CharArray) {
        try {
            require(isMasterPassword(password)) { "Incorrect master password on this device" }
            devicePairing.join(requireNotNull(database), requireNotNull(sessionKey), link, password)
        } finally { password.fill('\u0000') }
    }

    suspend fun changePasswordAndJoinDevice(link: String, current: CharArray, replacement: CharArray) {
        try {
            require(replacement.size >= com.privatevault.app.security.PasswordCrypto.MIN_PASSWORD_LENGTH) {
                "Use at least 12 characters for the new master password"
            }
            com.privatevault.app.sync.PairingInvitation.decode(link.trim())
            val db = requireNotNull(database)
            val vaultId = requireNotNull(db.dao().settings()).vaultId
            require(db.syncDao().activeMembershipCount(vaultId) <= 1 &&
                db.dao().allEntries().isEmpty() && db.dao().allPasskeys().isEmpty() &&
                db.dao().allGroupsWithEntries().isEmpty()) {
                "Change the password here only for an empty, unpaired vault"
            }
            // Join asks for the password once, without a confirmation. If the one typed at setup had a typo, the person
            // can't know this "current" password: the one kept from setup ([joinWithSetupPassword]) stands in for it.
            val setup = joinSetupPassword?.copyOf()
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    try { keyManager.changePassword(current, replacement) }
                    catch (wrong: java.security.GeneralSecurityException) { keyManager.changePassword(setup ?: throw wrong, replacement) }
                }
            } finally { setup?.fill('\u0000') }
            clearJoinSetupPassword()
            biometricGate.clearDailySession()
            editorDrafts.forgetSaved()
            devicePairing.join(db, requireNotNull(sessionKey), link, replacement)
        } finally { current.fill('\u0000'); replacement.fill('\u0000') }
    }

    fun approveDevicePairing() { touch(); devicePairing.approve() }
    fun cancelDevicePairing() = devicePairing.cancel()

    fun resumeDeviceSync() = securedLaunch {
        lockedSyncStore.publish(requireNotNull(database))
        com.privatevault.app.sync.LanSyncService.start(getApplication(), resume = true)
        notify("Automatic sync on", StatusKind.SUCCESS)
    }

    fun pauseDeviceSync() {
        com.privatevault.app.sync.LanSyncService.pause(getApplication())
        notify("Automatic sync paused", StatusKind.INFO)
    }

    fun setDeviceSyncInterval(interval: Long) {
        com.privatevault.app.sync.LanSyncService.setSyncInterval(getApplication(), interval)
        val label = when (interval) {
            30_000L -> "30 seconds"
            60_000L -> "1 minute"
            300_000L -> "5 minutes"
            else -> "15 minutes"
        }
        notify("Checks every $label", StatusKind.SUCCESS)
    }

    /** How often Google Drive is checked while Nuvori is open; 0 = only on unlock and Sync now. */
    fun setCloudCheckInterval(interval: Long) {
        com.privatevault.app.sync.CloudSyncRunner.setCheckInterval(getApplication(), interval)
        notify(when (interval) {
            15_000L -> "Checks Google Drive every 15 seconds"
            60_000L -> "Checks Google Drive every minute"
            300_000L -> "Checks Google Drive every 5 minutes"
            else -> "Checks Google Drive when you open Nuvori and on Sync now"
        }, StatusKind.SUCCESS)
    }

    fun syncDevicesNow() = securedLaunch {
        lockedSyncStore.publish(requireNotNull(database))
        // A manual sync lists the whole Drive folder, in case files changed out of order.
        com.privatevault.app.sync.CloudSyncRunner.request(getApplication(), full = true)
        com.privatevault.app.sync.LanSyncService.syncNow(getApplication())
        notify("Checking paired devices…", StatusKind.PROGRESS)
    }

    /**
     * Connects Google Drive. Call it first with no [answer]; when it returns a screen, the UI shows
     * it and calls again with Google's [answer]. Returns null when finished; a notice says how.
     * A canceled sign-in or missing Google Play services changes nothing. In a sync group, Connect
     * preselects and requires the group's account, or the account [picked] in the system list
     * (drive-account spec 4.3, 6.4); another account changes nothing.
     */
    suspend fun connectGoogleDrive(answer: android.content.Intent? = null, fromGoogle: Boolean = false,
        picked: String? = null): android.app.PendingIntent? {
        touch()
        val app = getApplication<Application>()
        val signIn = com.privatevault.app.sync.GoogleDriveSignIn
        // The plan survives Google's screen; after a process restart it is worked out again (it then expects the group's account).
        val plan = (if (fromGoogle) driveConnectPlan else null) ?: driveConnectPlanFor(picked)
        driveConnectPlan = plan
        try {
            val outcome = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                if (fromGoogle) signIn.fromIntent(app, answer) else signIn.authorize(app, plan.preselect)
            }
            when (outcome) {
                is com.privatevault.app.sync.GoogleDriveSignIn.Outcome.NeedsUser -> {
                    if (!fromGoogle) return outcome.intent
                    notify("Google didn't allow access to Drive. Nothing changed.", StatusKind.WARNING)
                }
                com.privatevault.app.sync.GoogleDriveSignIn.Outcome.Canceled ->
                    notify("Google sign-in was cancelled. Nothing changed.", StatusKind.INFO)
                is com.privatevault.app.sync.GoogleDriveSignIn.Outcome.Failed -> notify(driveSignInFailure(outcome, plan), StatusKind.ERROR)
                is com.privatevault.app.sync.GoogleDriveSignIn.Outcome.Token -> {
                    when (val result = com.privatevault.app.sync.CloudSyncRunner.connect(app, outcome.accessToken, plan.expected)) {
                        is com.privatevault.app.sync.DriveConnectResult.Connected -> {
                            // Every change this device made goes back into the transport store for the first upload,
                            // with this device's new Drive account claim.
                            database?.let { db ->
                                runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    if (publishDriveAccount(db)) com.privatevault.app.sync.LanSyncService.publishCredentialChanges(app, db)
                                    lockedSyncStore.publish(db)
                                } }
                            }
                            com.privatevault.app.sync.CloudSyncRunner.request(app, full = true)
                            notify(driveConnectedNotice(result.account, plan), StatusKind.SUCCESS)
                        }
                        is com.privatevault.app.sync.DriveConnectResult.Rejected -> notify(
                            if (plan.picked) app.getString(R.string.drive_account_move_rejected, result.signedIn, plan.expected?.email.orEmpty())
                            else listOfNotNull(app.getString(R.string.drive_account_rejected, result.signedIn, plan.expected?.email.orEmpty()),
                                lostManagerWords()).joinToString(" "),
                            StatusKind.WARNING)
                        com.privatevault.app.sync.DriveConnectResult.NoEmail ->
                            notify(app.getString(R.string.drive_account_no_email), StatusKind.WARNING)
                    }
                    refreshDriveAccount()
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: com.privatevault.app.sync.CloudException) { notify(failure.error.message, StatusKind.ERROR) }
        catch (_: Exception) { notify("Couldn't connect Google Drive. Try again.", StatusKind.ERROR) }
        driveConnectPlan = null
        return null
    }

    /** Signs out of Google Drive on this device. Wi-Fi sync and the files in the Drive stay. */
    fun disconnectGoogleDrive() = viewModelScope.launch {
        try {
            com.privatevault.app.sync.CloudSyncRunner.disconnect(getApplication())
            // Changes kept only for the Drive can now go once every peer has them. The group learns
            // that this device no longer syncs through Drive (drive-account spec 6.5).
            database?.let { db ->
                runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (publishDriveAccount(db)) com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
                    lockedSyncStore.publish(db)
                } }
            }
            notify("Google Drive disconnected on this device", StatusKind.SUCCESS)
            refreshDriveAccount()
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { notify("Couldn't disconnect Google Drive. Try again.", StatusKind.ERROR) }
    }

    // ---- One Google account for Drive sync (shared spec drive-account) ----

    private val _driveAccount = MutableStateFlow<com.privatevault.app.sync.DriveAccountView?>(null)
    /** What the Google Drive card shows about the group's account; null when not in a group or locked. */
    internal val driveAccount = _driveAccount.asStateFlow()
    /** How the Connect in progress runs, kept across Google's screen. */
    private var driveConnectPlan: com.privatevault.app.sync.DriveConnectPlan? = null

    init {
        // The group's addresses stay in memory only while the vault is open.
        viewModelScope.launch { _status.collect { if (it !is VaultStatus.Unlocked) _driveAccount.value = null } }
    }

    /** Rereads the group's claims. A failed read keeps the last view; a locked vault shows none. */
    internal suspend fun refreshDriveAccount() {
        val db = database
        val key = sessionKey?.copyOf()
        if (db == null || key == null || _status.value !is VaultStatus.Unlocked) { key?.fill(0); _driveAccount.value = null; return }
        try {
            val view = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.privatevault.app.sync.DriveAccountClaims.view(db, deviceIdentityStore, lockedSyncStore, key)
            }
            if (database === db && _status.value is VaultStatus.Unlocked) _driveAccount.value = view
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { }
        finally { key.fill(0) }
    }

    /** Writes this device's claim when it changed (spec 3.5). True when a change was written. */
    private suspend fun publishDriveAccount(db: com.privatevault.app.data.VaultDatabase): Boolean {
        if (database !== db || _status.value !is VaultStatus.Unlocked) return false
        val key = sessionKey?.copyOf() ?: return false
        return try {
            com.privatevault.app.sync.DriveAccountClaims.publishIfChanged(db, deviceIdentityStore, lockedSyncStore, key)
        } finally { key.fill(0) }
    }

    private suspend fun driveConnectPlanFor(picked: String?): com.privatevault.app.sync.DriveConnectPlan {
        refreshDriveAccount()
        return com.privatevault.app.sync.DriveAccountRules.connectPlan(_driveAccount.value, cloudSyncStatus.value.account, picked)
    }

    /**
     * "Use another Google account" picked [email] in the system list. Returns what the card does next;
     * when this device already uses that account, a notice says so and nothing changes.
     */
    internal fun pickDriveAccount(email: String): com.privatevault.app.sync.DrivePick? {
        touch()
        val pick = com.privatevault.app.sync.DriveAccountRules.pick(_driveAccount.value, email)
        when (pick) {
            is com.privatevault.app.sync.DrivePick.Already ->
                notify(getApplication<Application>().getString(R.string.drive_account_already, pick.email), StatusKind.INFO)
            null -> notify(getApplication<Application>().getString(R.string.drive_account_picker_failed), StatusKind.ERROR)
            else -> Unit
        }
        return pick
    }

    private fun driveConnectedNotice(account: String, plan: com.privatevault.app.sync.DriveConnectPlan): String {
        val app = getApplication<Application>()
        return when {
            plan.move -> app.getString(R.string.drive_account_moved, account)
            plan.othersAccount -> app.getString(R.string.drive_account_connected_as, account)
            else -> "Google Drive connected as $account. Connect the same Google account on your other devices."
        }
    }

    /** A failure with an account preselected most likely means that account isn't on this device (spec 5.5). */
    private fun driveSignInFailure(failed: com.privatevault.app.sync.GoogleDriveSignIn.Outcome.Failed,
        plan: com.privatevault.app.sync.DriveConnectPlan): String {
        val preselect = plan.preselect
        return if (preselect != null && failed.reason == com.privatevault.app.sync.GoogleDriveSignIn.FailReason.OTHER)
            getApplication<Application>().getString(R.string.drive_account_preselect_failed, preselect)
        else failed.message
    }

    fun setDeviceSyncAddress(deviceId: String, address: String) = securedLaunch {
        lockedSyncStore.recordPeerAddress(deviceId, address.trim())
        com.privatevault.app.sync.LanSyncService.syncNow(getApplication())
    }

    fun nameThisDevice(name: String) = securedLaunch {
        val db = requireNotNull(database)
        val driveAccount = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.privatevault.app.sync.DriveAccountClaims.desired(lockedSyncStore)
        }
        com.privatevault.app.sync.LocalDeviceNameChangeWriter(db, deviceIdentityStore)
            .save(name.trim(), requireNotNull(sessionKey), driveAccount)
        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
        refresh()
        notify("Device renamed", StatusKind.SUCCESS)
    }

    fun retryRejectedSyncChanges() = securedLaunch {
        notify("Retrying changes", StatusKind.PROGRESS)
        lockedSyncStore.retryRejected()
        val key = requireNotNull(sessionKey).copyOf()
        try { lockedSyncStore.applyQueued(requireNotNull(database), key) }
        finally { key.fill(0) }
        refresh()
    }

    private suspend fun requireAuthorityTransferReady(peerDeviceId: String) {
        require(_syncConflicts.value.isEmpty() && lockedSyncStore.queuedCount() == 0 &&
            lockedSyncStore.rejectedCount() == 0 && lockedSyncStore.missingPhotos().isEmpty()) {
            "Resolve conflicts and waiting changes before transferring management"
        }
        val db = requireNotNull(database)
        val vaultId = requireNotNull(db.dao().settings()).vaultId
        val peerApplied = requireNotNull(lockedSyncStore.peerProgress(peerDeviceId)?.applied) {
            "Sync with the other device before transferring management"
        }
        require(db.syncDao().deviceHeads(vaultId).all { head ->
            peerApplied[head.deviceId]?.let { it.sequence == head.sequence && it.hash == head.hash } == true
        }) { "Both devices must apply the same changes before transferring management" }
    }

    /** Devices in [devices] that can accept the managing role: Android only, Windows can't sign an acceptance. */
    internal fun managingRoleCandidates(devices: List<com.privatevault.app.data.SyncMembershipEntity>) =
        com.privatevault.app.sync.MembershipChoices.managingRoleCandidates(devices,
            runCatching { lockedSyncStore.snapshot()?.clientOnlyPeers }.getOrNull().orEmpty())

    fun offerAuthorityTransfer(deviceId: String) = securedLaunch {
        require(managingRoleCandidates(_pairedDevices.value).any { it.deviceId == deviceId }) {
            "Only an Android phone or tablet can manage the group"
        }
        requireAuthorityTransferReady(deviceId)
        val db = requireNotNull(database)
        db.offerAuthorityTransfer(deviceIdentityStore, deviceId)
        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
        refresh()
        notify("Management offer sent. The other device must accept it.", StatusKind.INFO)
    }

    fun acceptAuthorityTransfer() = securedLaunch {
        // The managing device's password is the group's password, so this phone must hold the current one first.
        require(_masterPasswordSwitch.value == null) { "Enter the new master password first, then accept the managing role." }
        val manager = requireNotNull(_syncManagerDeviceId.value)
        requireAuthorityTransferReady(manager)
        val db = requireNotNull(database)
        // Only the managing device's password checks count (MasterPasswordRules.current), so before the role
        // moves here this phone signs a copy of the current check: the group keeps the same password, and the
        // current managing device completes the handoff only once it holds that copy.
        val key = requireNotNull(sessionKey).copyOf()
        try {
            val state = masterPasswordState(db, key)
            if (state != null) {
                require(state.pending == null) { "Enter the new master password first, then accept the managing role." }
                val current = state.current?.takeIf { it.author == state.managerDeviceId }
                if (current != null && !state.carriedOverBy(state.localDeviceId))
                    com.privatevault.app.sync.MasterPasswordSync.writeCarryOver(db, deviceIdentityStore, key, current.check)
            }
        } finally { key.fill(0) }
        db.acceptAuthorityTransfer(deviceIdentityStore)
        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
        refresh()
        notify("Managing role accepted. The current managing device completes the handoff.", StatusKind.SUCCESS)
    }

    fun completeAuthorityTransfer() = securedLaunch {
        val target = requireNotNull(_authorityTransfer.value?.takeIf { it.accepted }?.targetDeviceId)
        requireAuthorityTransferReady(target)
        val db = requireNotNull(database)
        // The other device signs a copy of the current password check when it accepts (acceptAuthorityTransfer).
        // Without it, the group would have no check its new managing device signed.
        val key = requireNotNull(sessionKey).copyOf()
        val state = try { masterPasswordState(db, key) } finally { key.fill(0) }
        if (state != null) require(state.carriedOverBy(target)) {
            val name = db.syncDao().membership(state.vaultId, target)?.displayName?.ifBlank { null }
            "Sync once with ${name ?: "the other device"} first, then complete the handoff."
        }
        db.completeAuthorityTransfer(deviceIdentityStore)
        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
        refresh()
        notify("Management transferred. The other device can add devices after it receives this change.", StatusKind.SUCCESS)
    }

    fun cancelAuthorityTransfer() = securedLaunch {
        val db = requireNotNull(database)
        db.cancelAuthorityTransfer(deviceIdentityStore)
        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(getApplication(), db)
        refresh()
        notify("Managing role transfer cancelled", StatusKind.INFO)
    }

    fun removeOnlyPairedDevice(deviceId: String) = resetSyncGroup(deviceId)

    /**
     * Leaves the group. With [emptyItems] ("Leave and empty this phone") the vault starts empty,
     * ready to join another group; entries stay in Recently deleted for 30 days.
     */
    fun leaveSyncGroup(emptyItems: Boolean = false) = resetSyncGroup(null, emptyItems)

    /**
     * True when "Leave and empty this phone" can't lose edits: every change this phone made has
     * reached at least one other device ([com.privatevault.app.sync.MembershipChoices.changesHeldElsewhere]).
     */
    fun changesHeldElsewhere(): Boolean = runCatching {
        val mirror = lockedSyncStore.snapshot() ?: return true
        com.privatevault.app.sync.MembershipChoices.changesHeldElsewhere(mirror.localDeviceId,
            lockedSyncStore.progress().applied[mirror.localDeviceId]?.sequence ?: 0L, mirror.members, mirror.peerProgress)
    }.getOrDefault(false)

    /** The managing device's name when it is another device, or null when that isn't known. */
    private fun managingDeviceName(): String? =
        _pairedDevices.value.firstOrNull { it.deviceId == _syncManagerDeviceId.value }?.displayName?.ifBlank { null }

    /** The way out for a notice that holds because of the managing device's choice, as [lostManagerLine] on the screens. */
    private fun lostManagerWords(): String? {
        val hint = lostManagerHint(_pairedDevices.value.any { it.status == com.privatevault.app.sync.MemberStatus.ACTIVE.name },
            deviceIdentityStore.getOrCreate().deviceId, _syncManagerDeviceId.value, _lostManager.value?.deviceId)
        val name = managingDeviceName()?.trim().orEmpty()
        return when (hint) {
            LostManagerHint.NONE -> null
            LostManagerHint.MARK_AS_LOST -> if (name.isEmpty()) kitText(R.string.lost_hint_mark_unnamed) else kitText(R.string.lost_hint_mark, name)
            LostManagerHint.TAKE_OVER -> if (name.isEmpty()) kitText(R.string.lost_hint_take_over_unnamed) else kitText(R.string.lost_hint_take_over, name)
        }
    }

    private fun resetSyncGroup(deviceId: String?, emptyItems: Boolean = false) = securedLaunch {
        if (deviceId != null) require(_canRemoveOnlyPeer.value &&
            _syncManagerDeviceId.value == deviceIdentityStore.getOrCreate().deviceId &&
            _pairedDevices.value.any {
            it.deviceId == deviceId && it.status == com.privatevault.app.sync.MemberStatus.ACTIVE.name
        }) { "This device cannot be removed from the current sync group" }
        else require(_pairedDevices.value.any {
            it.status == com.privatevault.app.sync.MemberStatus.ACTIVE.name
        }) { "This device is not sharing a vault" }
        require(_syncConflicts.value.isEmpty()) { "Resolve sync conflicts before removing the device" }
        require(lockedSyncStore.queuedCount() == 0 && lockedSyncStore.rejectedCount() == 0 &&
            lockedSyncStore.missingPhotos().isEmpty()) {
            // Only the managing device may have had them. If it is gone they never come: that has another way out.
            if (deviceId != null) "Apply or retry waiting changes and photos before removing this device"
            // A found phone whose other devices moved on waits for them the same way: removing them needs no answer.
            else if (_syncManagerDeviceId.value == deviceIdentityStore.getOrCreate().deviceId) kitText(R.string.lost_separate_refused)
            else managingDeviceName()?.let { kitText(R.string.lost_leave_refused, shortDeviceName(it)) }
                ?: kitText(R.string.lost_leave_refused_unnamed)
        }
        val wasPaused = com.privatevault.app.sync.LanSyncService.isPaused(getApplication())
        val wasManager = _syncManagerDeviceId.value == deviceIdentityStore.getOrCreate().deviceId
        com.privatevault.app.sync.LanSyncService.pause(getApplication())
        try {
            require(lockedSyncStore.queuedCount() == 0 && lockedSyncStore.rejectedCount() == 0 &&
                lockedSyncStore.missingPhotos().isEmpty()) {
                "A sync was still finishing. Review it, then retry removal"
            }
            requireNotNull(database).let {
                val leaveVaultId = requireNotNull(it.dao().settings()).vaultId
                if (deviceId == null && !com.privatevault.app.sync.MembershipChoices.leaveSendsRequest(
                        it.syncDao().membershipEvents(leaveVaultId).map { event -> event.toEvent() },
                        deviceIdentityStore.getOrCreate().deviceId)) {
                    // The managing device has nobody to ask: it only starts its separate group.
                    it.leaveSyncGroup(deviceIdentityStore)
                    lockedSyncStore.clear()
                }
                else if (deviceId == null) {
                    // Sign the leave request for the old group before leaving it locally.
                    val mirror = lockedSyncStore.snapshot()
                    val addresses = mirror?.peerAddresses?.filterKeys { id -> id !in mirror.clientOnlyPeers }
                        ?.values?.toList().orEmpty()
                    val notice = it.prepareLeaveNotice(deviceIdentityStore, addresses,
                        com.privatevault.app.sync.LanSyncService.syncPort(leaveVaultId))
                    // With Google Drive sync on, the request also goes to Drive, sealed while this
                    // device still holds the group keys. The managing device finds it from anywhere.
                    val drive = runCatching { com.privatevault.app.sync.CloudSyncRunner.leaveFile(lockedSyncStore, notice) }.getOrNull()
                    // Saved before the local split, so a crash after the split still sends it later.
                    // A split that fails withdraws it.
                    if (emptyItems) require(changesHeldElsewhere()) {
                        "Some changes from this device have not reached another device yet. Sync first, then leave and empty this device."
                    }
                    lockedSyncStore.savePendingLeave(if (drive == null) notice else notice.copy(driveName = drive.first,
                        driveFile = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(drive.second)))
                    try { it.leaveSyncGroup(deviceIdentityStore, emptyItems) }
                    catch (failure: Exception) { lockedSyncStore.clearPendingLeave(); throw failure }
                    lockedSyncStore.clear()
                    if (drive != null) com.privatevault.app.sync.CloudSyncRunner.request(getApplication())
                }
                else {
                    it.removeOnlyPairedDevice(deviceIdentityStore, deviceId)
                    lockedSyncStore.clear()
                }
                lockedSyncStore.publish(it)
            }
        } finally {
            if (!wasPaused) com.privatevault.app.sync.LanSyncService.allowFutureSync(getApplication())
        }
        if (deviceId == null && !wasPaused) runCatching { com.privatevault.app.sync.LanSyncService.start(getApplication()) }
        // PK-1: a new group starts a new passkey site index under a new key; refresh() writes it.
        com.privatevault.app.passkeys.PasskeySiteIndexStore.wipe(getApplication())
        _securitySettings.value = requireNotNull(dao().settings())
        editorDrafts.forgetSaved()
        // An emptied phone starts over, also with the lock code. Otherwise the code it knows keeps working.
        if (deviceId == null && emptyItems && !wasManager) runCatching { com.privatevault.app.sync.LockCodeSync.store(getApplication()).forget() }
        refresh()
        if (deviceId == null && wasManager) notify("This device started a separate sync group and keeps its items. Your other devices stay in the old group until they leave it.", StatusKind.SUCCESS)
        else if (deviceId == null && emptyItems) notify("This device left the sync group and is empty, ready to pair again. Its items are in Recently deleted for 30 days. The managing device is told when it can be reached.", StatusKind.SUCCESS)
        else if (deviceId == null) notify("This device left the sync group and keeps its items. The managing device is told when it can be reached.", StatusKind.SUCCESS)
        else notify("This device now has a separate sync group and keeps its vault copy. Pair a new empty device when ready; pair the watch again for codes.", StatusKind.SUCCESS)
    }

    /**
     * The managing device removes [deviceId] with a signed REMOVE. No approval from that device is
     * needed; it keeps its own copy and learns of the removal the next time it reaches any member.
     */
    fun removeSyncDevice(deviceId: String) = securedLaunch("Couldn't remove that device.") {
        val db = requireNotNull(database)
        val key = requireNotNull(sessionKey).copyOf()
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                // Bring in membership events the service received while locked, then sign on top of them.
                lockedSyncStore.applyQueued(db, key)
                // Peers keep accepting what this device holds from it (see RemovalCutoff).
                db.removeSyncMember(deviceIdentityStore, deviceId, lockedSyncStore.removalCutoff(deviceId),
                    lockedSyncStore.keyStatements())
                lockedSyncStore.publish(db)
            }
        } finally { key.fill(0) }
        refresh()
        runCatching { com.privatevault.app.sync.LanSyncService.start(getApplication()) }
        // Also when this device is now alone: the removed device may sync only through Google Drive.
        com.privatevault.app.sync.CloudSyncRunner.request(getApplication())
        notify("Device removed. It keeps its own copy and will see that it was removed.", StatusKind.SUCCESS)
    }

    /**
     * "Mark as lost": the managing device is gone. This device stops accepting membership changes and
     * new changes from it (local only). It keeps syncing with the other devices until it moves.
     */
    fun markSyncManagerLost() = securedLaunch("Couldn't mark that device as lost.") {
        val db = requireNotNull(database)
        val key = requireNotNull(sessionKey).copyOf()
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                // Apply what already arrived, so the freeze starts from everything known here.
                runCatching { lockedSyncStore.applyQueued(db, key) }
                db.markManagerLost(deviceIdentityStore)
                lockedSyncStore.publish(db)
            }
        } finally { key.fill(0) }
        refresh()
        notify("Marked as lost. This device no longer takes changes from it.", StatusKind.SUCCESS)
    }

    /** The managing device was not lost after all: the freeze ends. */
    fun undoSyncManagerLost() = securedLaunch {
        val db = requireNotNull(database)
        db.clearManagerLost()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { lockedSyncStore.publish(db) }
        refresh()
        notify("The managing device is trusted again.", StatusKind.INFO)
    }

    /**
     * After "Mark as lost": this device starts a new group that it manages, and keeps its items.
     * Other devices then pair with it and keep their items too, without duplicates.
     */
    fun startGroupAfterLostManager() = securedLaunch("Couldn't start the new group.") {
        val db = requireNotNull(database)
        val key = requireNotNull(sessionKey).copyOf()
        val lostName = managingDeviceName()
        var kept = 0
        val wasPaused = com.privatevault.app.sync.LanSyncService.isPaused(getApplication())
        com.privatevault.app.sync.LanSyncService.pause(getApplication())
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { lockedSyncStore.applyQueued(db, key) }
                // What could not apply, and the other side of open conflicts, goes to Recently deleted while the old
                // group's key still exists.
                kept = lockedSyncStore.archiveUnapplied(db, key).keptEntries
                val before = requireNotNull(db.dao().settings()).vaultId
                val started = db.startGroupAfterLostManager(deviceIdentityStore)
                lockedSyncStore.clear()
                // How often phones check stays as it was; this phone signs it once its other devices are paired.
                runCatching { com.privatevault.app.sync.SyncWindowScheduler.carryOver(getApplication(), before, started) }
            }
        } finally {
            key.fill(0)
            if (!wasPaused) com.privatevault.app.sync.LanSyncService.allowFutureSync(getApplication())
        }
        _securitySettings.value = requireNotNull(dao().settings())
        refresh()
        notify(listOfNotNull(lostName?.let { kitText(R.string.lost_take_over_done, it) } ?: kitText(R.string.lost_take_over_done_unnamed),
            com.privatevault.app.sync.RemovalArchive.Summary(kept, 0).message()).joinToString(" "), StatusKind.SUCCESS)
    }

    fun dismissRemovedNotice() {
        // Until the local leave has finished, the notice file is also what makes the next unlock
        // retry it (completeRemovalIfNeeded). Hide the banner then, but keep the file.
        if (lockedSyncStore.removalNotice()?.leftLocally != false) lockedSyncStore.dismissRemovalNotice()
        _removedNotice.value = null
    }

    /** After a verified removal, leave the old group locally: items stay, sync state is reset. */
    private var removalLeaveFailedFor: com.privatevault.app.data.VaultDatabase? = null
    private suspend fun completeRemovalIfNeeded(db: com.privatevault.app.data.VaultDatabase) {
        val notice = lockedSyncStore.removalNotice() ?: return
        if (notice.leftLocally || database !== db || _status.value !is VaultStatus.Unlocked ||
            removalLeaveFailedFor === db) return
        val vaultId = db.dao().settings()?.vaultId ?: return
        if (notice.vaultId != vaultId || !lockedSyncStore.verifiedRemovalOf(vaultId)) return
        val key = sessionKey?.copyOf() ?: return
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                // Apply what already arrived from the old group, then detach. Items are kept.
                runCatching { lockedSyncStore.applyQueued(db, key) }
                // What could not apply goes to Recently deleted while the group's key still
                // exists. If that fails, stay attached and retry on the next unlock.
                val kept = lockedSyncStore.archiveUnapplied(db, key)
                db.leaveRemovedSyncGroup(deviceIdentityStore)
                lockedSyncStore.clear()
                lockedSyncStore.recordRemoval(notice.copy(leftLocally = true))
                lockedSyncStore.publish(db)
                kept
            }.let { kept ->
                _securitySettings.value = requireNotNull(db.dao().settings())
                refresh()
                notify(listOfNotNull("This device was removed from the sync group. Your items stay on this device.",
                    kept.message()).joinToString(" "), StatusKind.WARNING)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) {
            removalLeaveFailedFor = db
            notify("This device was removed from the sync group. Unlock again to finish leaving.", StatusKind.WARNING)
        } finally { key.fill(0) }
    }

    /** [pass]: the lock code's, for the item, when either version of it is locked ([com.privatevault.app.sync.SyncConflictReview.lockedItem]). */
    internal fun resolveSyncConflict(id: String, useIncoming: Boolean, expectedVersion: String, combineNotes: Boolean = false,
        pass: com.privatevault.app.lock.LockPass? = null) = securedLaunch {
        val resolver = com.privatevault.app.sync.SyncConflictResolver(requireNotNull(database), deviceIdentityStore,
            lockedSyncStore.photoBlobs, getApplication())
        val key = requireNotNull(sessionKey)
        resolver.lockedItem(id, key)?.let { locks.requirePass(setOf(it), pass) }
        // Keeping an entry against a delete signs its photos again (sealing, file reads, decryption):
        // off the main thread. The screen updates below stay on the main thread.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            resolver.resolve(id, useIncoming, key, expectedVersion, combineNotes)
        }
        // The password the other version replaced joins this login's previous passwords and syncs.
        publishPasswordHistory()
        refresh()
        notify("Conflict resolved", StatusKind.SUCCESS)
    }

    init {
        viewModelScope.launch {
            devicePairingState.collect { state ->
                if (state.stage in setOf("paired", "enrolled_pending") && _status.value is VaultStatus.Unlocked) {
                    _securitySettings.value = requireNotNull(dao().settings())
                    refresh()
                }
            }
        }
    }

    override fun onCleared() {
        com.privatevault.app.widget.VaultLocker.unregister(lockFromWidget)
        com.privatevault.app.watch.WatchWaiting.vaultOpen = false
        incomingSyncJob?.cancel()
        cloudSyncJob?.cancel()
        driveBackupJob?.cancel()
        devicePairing.close()
        cancelPasswordImport()
        cancelPasswordDuplicateReview()
        cancelRestore()
        clearCamera()
        database?.close()
        sessionKey?.fill(0)
        clearJoinSetupPassword()
        super.onCleared()
    }
}
