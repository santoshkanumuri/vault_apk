package com.privatevault.app.sync

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/** What [CloudSyncRunner.connect] did with a new sign-in (shared spec drive-account 6.1, 6.2). */
internal sealed interface DriveConnectResult {
    data class Connected(val account: String) : DriveConnectResult {
        override fun toString() = "Connected(…)"
    }
    /** Another account than the expected one: nothing changed. [signedIn] is the address Google returned. */
    data class Rejected(val signedIn: String) : DriveConnectResult {
        override fun toString() = "Rejected(…)"
    }
    /** An account was expected and Google returned no address: nothing changed. */
    data object NoEmail : DriveConnectResult
}

/** What the Google Drive card shows. [lastError] is a fixed sentence without account or file data. */
data class CloudSyncStatus(val connected: Boolean = false, val account: String = "", val syncing: Boolean = false,
    val lastSyncAt: Long = 0L, val needsSignIn: Boolean = false, val lastError: String? = null)

/**
 * Runs cloud passes one at a time, outside the vault lock: a pass reads and writes only the
 * transport store, so it works while the vault is locked and while Wi-Fi sync is paused. Requests
 * that arrive during a pass coalesce into one follow-up pass.
 */
internal object CloudSyncRunner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val queued = AtomicBoolean(false)
    private val queuedFull = AtomicBoolean(false)
    /** The first pass after app start lists the whole folder. */
    @Volatile private var listedSinceStart = false
    /** A connection saved without its Drive account id asks Google for it once per app run (shared spec 6.6). */
    @Volatile private var accountIdAsked = false
    private val mutableStatus = MutableStateFlow(CloudSyncStatus())
    val status: StateFlow<CloudSyncStatus> = mutableStatus.asStateFlow()

    /**
     * How often the phone checks Google Drive while Nuvori is open and unlocked. 0 = only when it
     * unlocks and on Sync now; this phone's own changes still upload right after each change.
     * The same choices as Windows.
     */
    val CHECK_INTERVALS = listOf(15_000L, 60_000L, 300_000L, 0L)
    private const val DEFAULT_CHECK_INTERVAL = 15_000L
    private const val PREFERENCES = "cloud_sync"
    private val mutableCheckInterval = MutableStateFlow(DEFAULT_CHECK_INTERVAL)
    val checkInterval: StateFlow<Long> = mutableCheckInterval.asStateFlow()

    /** Reads the saved check interval into [checkInterval]. */
    fun loadCheckInterval(context: Context) {
        mutableCheckInterval.value = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getLong("check_interval_ms", DEFAULT_CHECK_INTERVAL).takeIf { it in CHECK_INTERVALS } ?: DEFAULT_CHECK_INTERVAL
    }

    fun setCheckInterval(context: Context, interval: Long) {
        require(interval in CHECK_INTERVALS)
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putLong("check_interval_ms", interval).apply()
        mutableCheckInterval.value = interval
        // H4: the background check follows the setting; "Sync now only" turns it off.
        val app = context.applicationContext
        scope.launch { runCatching { CloudSyncJob.schedulePeriodic(app) } }
    }

    const val QUEUE_FULL = "Unlock Nuvori to apply waiting changes."
    private const val PHOTO_SPACE = "Photo sync needs more free space. Free space, then sync again."
    /** One request may run a few passes when the work bound of a pass stopped it early. */
    private const val PASSES_PER_REQUEST = 4

    /** Reads the saved connection into [status]. */
    fun refresh(context: Context) = scope.launch {
        val store = LanSyncService.store(context.applicationContext)
        val state = runCatching { store.cloudState() }.getOrDefault(CloudSyncState())
        val vaultId = runCatching { store.snapshot()?.vaultId }.getOrNull()
        mutableStatus.update { status ->
            if (!state.enabled) CloudSyncStatus()
            else status.copy(connected = true, account = state.account,
                lastSyncAt = if (state.vaultId == vaultId) state.lastSyncAt else 0L)
        }
    }

    /**
     * Asks for a pass; it does nothing when Google Drive is not connected. [full] lists the whole
     * folder (manual sync). Safe on the main thread: the store is read on the pass's thread.
     */
    fun request(context: Context, full: Boolean = false) {
        val app = context.applicationContext
        if (full) queuedFull.set(true)
        if (!queued.compareAndSet(false, true)) return
        // H4: if Android ends this process before the pass finishes, a background job runs it.
        CloudSyncJob.scheduleSoon(app)
        scope.launch {
            mutex.withLock {
                queued.set(false)
                val outcome = pass(app, queuedFull.getAndSet(false) || !listedSinceStart)
                when {
                    outcome == PassOutcome.DONE && !queued.get() -> CloudSyncJob.cancelSoon(app)
                    // A failed pass tries again later, also while Nuvori is closed.
                    outcome == PassOutcome.RETRY -> CloudSyncJob.scheduleRetry(app)
                }
            }
        }
    }

    /**
     * One pass for [CloudSyncJob], after any pass already running. A background job is the only
     * caller, so it never touches the job schedule itself. False when it should run again later.
     */
    internal suspend fun runInBackground(context: Context): Boolean {
        val app = context.applicationContext
        return mutex.withLock { pass(app, !listedSinceStart) != PassOutcome.RETRY }
    }

    /** DONE: nothing left, or nothing to do. RETRY: failed for a reason that may pass. STOP: needs the person. */
    internal enum class PassOutcome { DONE, RETRY, STOP }

    /**
     * Saves a new sign-in after [GoogleDriveSignIn] returned [accessToken]: reads the account address and
     * Drive's id for it, then forgets the cached file list so the next pass lists the whole folder.
     * With an [expected] account, another account changes nothing (shared spec drive-account 4.3, 6.2):
     * its new token is only dropped, never revoked, since another device may use that account.
     */
    suspend fun connect(context: Context, accessToken: String,
        expected: DriveAccount? = null): DriveConnectResult = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val user = GoogleDrive(object : DriveAccess {
            override fun token() = accessToken
            override fun refresh(stale: String) = GoogleDriveSignIn.clearToken(app, stale)
        }).user()
        when (DriveAccountRules.check(expected, user.email, user.id)) {
            DriveSignInCheck.ACCEPT -> Unit
            DriveSignInCheck.NO_EMAIL -> {
                GoogleDriveSignIn.clearToken(app, accessToken)
                return@withContext DriveConnectResult.NoEmail
            }
            DriveSignInCheck.DIFFERENT -> {
                GoogleDriveSignIn.clearToken(app, accessToken)
                return@withContext DriveConnectResult.Rejected(user.email.orEmpty())
            }
        }
        val account = user.email ?: "Google account"
        mutex.withLock {
            val store = LanSyncService.store(app)
            val previous = runCatching { store.cloudState() }.getOrDefault(CloudSyncState())
            val before = previous.takeIf { it.enabled && DriveAccountRules.validEmail(it.account) }
                ?.let { DriveAccount(it.account, it.accountId, it.connectedAt) }
            // A sign-in again with the same account keeps when it was first connected.
            val since = DriveAccountRules.sinceFor(before, DriveAccount(user.email.orEmpty(), user.id), Instant.now())
            store.forgetCloud()
            // C1: the relay folder may have trimmed changes while Drive was off; the unlocked app
            // rebuilds it in full before the next upload ([LockedSyncStore.refillRelayIfNeeded]).
            store.updateCloudState { CloudSyncState(enabled = true, account = account, relayRefill = true,
                accountId = user.id, connectedAt = since) }
            listedSinceStart = false
            accountIdAsked = false
        }
        mutableStatus.value = CloudSyncStatus(connected = true, account = account)
        CloudSyncJob.schedulePeriodic(app)
        DriveConnectResult.Connected(account)
    }

    /** The saved account Google should use for sync (shared spec D10); null for the "Google account" fallback. */
    private fun syncAccount(saved: String): String? = saved.trim().takeIf(DriveAccountRules::validEmail)

    /**
     * Shared spec drive-account 6.6: a connection saved before this version learns Drive's id for its
     * account once, after a pass that worked. Google's address wins. Its connect time is unknown, so it
     * counts from now. The unlocked app then publishes the claim with the id.
     */
    private fun learnAccountId(store: LockedSyncStore, drive: GoogleDrive) {
        val user = runCatching { drive.user() }.getOrNull() ?: return
        accountIdAsked = true
        if (user.id.isEmpty()) return
        var learned = false
        store.updateCloudState { current ->
            if (!current.enabled || current.accountId.isNotEmpty()) current
            else current.copy(account = user.email ?: current.account, accountId = user.id,
                connectedAt = current.connectedAt.ifEmpty { DriveAccountRules.formatSince(Instant.now()) })
                .also { learned = true }
        }
        if (learned) AppearanceSync.requestFlush()
    }

    /**
     * Signs out on this device: clears Google's cached token and forgets the connection, the file
     * list and the pass state. The encrypted files stay in the Drive for the other devices.
     */
    suspend fun disconnect(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val saved = mutex.withLock {
            val store = LanSyncService.store(app)
            val account = runCatching { store.cloudState().account }.getOrDefault("")
            store.forgetCloud()
            listedSinceStart = false
            account
        }
        CloudSyncJob.cancelAll(app)
        mutableStatus.value = CloudSyncStatus()
        // Best effort, without any screen: only a token Google hands out silently can be cleared,
        // the one of the account this device synced with.
        (GoogleDriveSignIn.authorize(app, syncAccount(saved)) as? GoogleDriveSignIn.Outcome.Token)?.let {
            GoogleDriveSignIn.clearToken(app, it.accessToken)
        }
    }

    /**
     * The sealed Google Drive copy of [notice], made while this device still holds the group keys.
     * Null when Google Drive sync is off.
     */
    fun leaveFile(store: LockedSyncStore, notice: PendingLeaveNotice): Pair<String, ByteArray>? {
        if (!runCatching { store.cloudState().enabled }.getOrDefault(false)) return null
        val mirror = store.snapshot() ?: return null
        val keys = mirror.driveKeys() ?: return null
        val name = keys.leaveName(notice.deviceId)
        return name to keys.seal(name, CloudLeave.encode(notice.request(), notice.signature))
    }

    /** Uploads the Drive copy of a pending leave request once; a failure retries on the next request. */
    private fun uploadPendingLeave(store: LockedSyncStore, app: Context) {
        val notice = store.pendingLeave() ?: return
        if (notice.driveName.isEmpty() || notice.driveFile.isEmpty() || notice.driveUploadedAt > 0) return
        runCatching {
            val account = syncAccount(runCatching { store.cloudState().account }.getOrDefault(""))
            GoogleDrive(GoogleDriveAccess(app, account)).uploadBytes(notice.driveName, java.util.Base64.getUrlDecoder().decode(notice.driveFile))
            store.pendingLeave()?.let { store.savePendingLeave(it.copy(driveUploadedAt = System.currentTimeMillis())) }
        }
    }

    /** True when the last pass saw (or wrote) the drive file of [mirror]'s current membership history. */
    private fun driveHasCurrentMembership(store: LockedSyncStore, state: CloudSyncState, mirror: TransportMirror): Boolean =
        runCatching {
            if (state.vaultId != mirror.vaultId || mirror.membershipEvents.isEmpty()) return@runCatching false
            val keys = mirror.driveKeys() ?: return@runCatching false
            val name = keys.membershipName(mirror.membershipEvents.size.toLong(), mirror.membershipEvents.last().hash)
            store.cloudFiles().any { it.name == name }
        }.getOrDefault(false)

    private suspend fun pass(app: Context, full: Boolean): PassOutcome {
        val store = LanSyncService.store(app)
        val state = runCatching { store.cloudState() }.getOrNull()
        if (state == null || !state.enabled) { mutableStatus.value = CloudSyncStatus(); return PassOutcome.DONE }
        uploadPendingLeave(store, app)
        // Drive sync waits too until this phone switches to the managing device's new master password.
        if (store.masterPasswordSwitchPending()) {
            mutableStatus.update { it.copy(connected = true, account = state.account, syncing = false,
                lastError = MasterPasswordSync.SWITCH_FIRST) }
            // Needs the person: the switch prompt shows after unlock, and the next pass after it syncs.
            return PassOutcome.STOP
        }
        val mirror = runCatching { store.snapshot() }.getOrNull() ?: return PassOutcome.DONE
        if (!MembershipChoices.cloudPassNeeded(mirror.localDeviceId, mirror.members,
                driveHasCurrentMembership(store, state, mirror))) return PassOutcome.DONE
        // An unlocked app writes a pending appearance (if the group allows it); a Drive pass itself
        // never learns handshake features, so it cannot open the appearance gate.
        AppearanceSync.requestFlush()
        mutableStatus.update { it.copy(connected = true, account = state.account, syncing = true) }
        var error: String? = null
        var needsSignIn = false
        var outcome = PassOutcome.DONE
        try {
            val drive = GoogleDrive(GoogleDriveAccess(app, syncAccount(state.account)))
            var round = 0
            while (true) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val report = CloudSyncPass(store, drive).run(full && round == 0)
                if (full && round == 0) listedSinceStart = true
                round++
                report.removed?.let { LanSyncService.recordRemoval(app, it); return PassOutcome.STOP }
                if (report.queueFull) { error = QUEUE_FULL; outcome = PassOutcome.STOP; break }
                if (report.complete) break
                // M6/C1: a file nobody can read or a gap in this device's history needs another
                // device (or a later re-upload), so running again now would only repeat it.
                if (report.stuckAuthors.isNotEmpty()) break
                if (round >= PASSES_PER_REQUEST) { outcome = PassOutcome.RETRY; break }
            }
            if (error == null && state.accountId.isEmpty() && !accountIdAsked) learnAccountId(store, drive)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: CloudException) {
            needsSignIn = failure.error == CloudError.AUTH
            error = failure.error.message
            outcome = if (needsSignIn) PassOutcome.STOP else PassOutcome.RETRY
        }
        catch (_: NotCloudMemberException) { outcome = PassOutcome.STOP }
        catch (_: PhotoStorageFullException) { error = PHOTO_SPACE; outcome = PassOutcome.STOP }
        catch (_: Exception) { error = CloudError.OTHER.message; outcome = PassOutcome.RETRY }
        finally {
            val saved = runCatching { store.cloudState() }.getOrDefault(CloudSyncState())
            mutableStatus.update { status ->
                if (!saved.enabled) CloudSyncStatus()
                else status.copy(connected = true, account = saved.account, syncing = false,
                    lastSyncAt = if (saved.vaultId == mirror.vaultId) saved.lastSyncAt else 0L,
                    needsSignIn = needsSignIn, lastError = error)
            }
        }
        if (needsSignIn) CloudSignInAlert.failed(app) else if (error == null) CloudSignInAlert.passed(app)
        return outcome
    }
}
