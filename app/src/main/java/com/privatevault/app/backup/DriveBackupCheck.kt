package com.privatevault.app.backup

import android.content.Context
import com.privatevault.app.sync.CloudError
import com.privatevault.app.sync.CloudException
import com.privatevault.app.sync.GoogleDrive
import com.privatevault.app.sync.GoogleDriveAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/** Where a check is. [Opened] and [Failed] stay until the dialog closes ([DriveBackupCheck.reset]). */
internal sealed interface BackupCheckState {
    data object Idle : BackupCheckState
    data object Downloading : BackupCheckState
    data object Opening : BackupCheckState
    /** The backup opened: [items] (authenticators included, as in the restore review), [photos], made at [madeAt]. */
    data class Opened(val items: Int, val photos: Int, val madeAt: Long) : BackupCheckState
    /** [failure] when the backup was reached, otherwise the Drive [driveError]. */
    data class Failed(val failure: BackupCheckFailure?, val driveError: CloudError? = null) : BackupCheckState
}

/** The check's two remembered times ([BackupCheckKeys]), for the card. [loaded] stays false until read. */
internal data class BackupCheckFacts(val loaded: Boolean = false, val lastCheckedAt: Long = 0L,
    val checkedBackupMadeAt: Long = 0L, val passwordChangedAt: Long = 0L)

/**
 * Check a backup (SYNC-3b). One check at a time; it never writes to the vault. The temporary
 * download and the restore preparation's staged photos are deleted on every path ([BackupCheckFiles]).
 */
internal object DriveBackupCheck {
    /** As for a restore: a backup may be large (photos); a download above this is refused. */
    private const val MAX_DOWNLOAD = 4L * 1024 * 1024 * 1024

    private val mutex = Mutex()
    /** Each run and each [reset] takes a new number; a run that is no longer current changes nothing on screen. */
    private val generation = AtomicLong()
    private val mutableState = MutableStateFlow<BackupCheckState>(BackupCheckState.Idle)
    val state: StateFlow<BackupCheckState> = mutableState.asStateFlow()
    private val mutableFacts = MutableStateFlow(BackupCheckFacts())
    val facts: StateFlow<BackupCheckFacts> = mutableFacts.asStateFlow()

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(DriveBackupRunner.PREFERENCES, Context.MODE_PRIVATE)

    /** Reads the remembered times. Disk work on first use; call it off the main thread. */
    fun load(context: Context) {
        val saved = preferences(context)
        mutableFacts.value = BackupCheckFacts(true, saved.getLong(BackupCheckKeys.LAST_CHECKED_AT, 0L),
            saved.getLong(BackupCheckKeys.CHECKED_BACKUP_MADE_AT, 0L), saved.getLong(BackupCheckKeys.PASSWORD_CHANGED_AT, 0L))
    }

    /** The master password changed on this phone: the card suggests a check once a backup with the new one exists. */
    fun passwordChanged(context: Context, at: Long) {
        preferences(context).edit().putLong(BackupCheckKeys.PASSWORD_CHANGED_AT, at).apply()
        mutableFacts.value = mutableFacts.value.copy(passwordChangedAt = at)
    }

    /** Back to [BackupCheckState.Idle] when the dialog closes. A running check stops through its job. */
    fun reset() {
        generation.incrementAndGet()
        mutableState.value = BackupCheckState.Idle
    }

    /** On app start, before any check can run: removes a download left behind when the app was killed. */
    fun sweepLeftovers(context: Context) { runCatching { BackupCheckFiles.sweep(context.applicationContext.cacheDir) } }

    /**
     * Downloads this phone's newest Drive backup, opens it with [password] through
     * [VaultBackupManager.prepareRestore] and discards it. Takes ownership of [password] and [vaultKey]
     * (used only to stage photos encrypted, as a restore does) and clears both. Records "Last checked"
     * only when the backup opened and the check wasn't cancelled.
     */
    suspend fun run(context: Context, manager: VaultBackupManager, password: CharArray, vaultKey: ByteArray) {
        val app = context.applicationContext
        val job = currentCoroutineContext()[Job]
        val mine = generation.incrementAndGet()
        val show: (BackupCheckState) -> Unit = { if (generation.get() == mine) mutableState.value = it }
        try {
            show(BackupCheckState.Downloading)
            mutex.withLock {
                val result = try {
                    withContext(Dispatchers.IO) { check(app, manager, password, vaultKey, show) { job?.isActive != false } }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: CloudException) { BackupCheckState.Failed(null, failure.error) }
                catch (_: Exception) { BackupCheckState.Failed(null, CloudError.OTHER) }
                currentCoroutineContext().ensureActive()
                if (result is BackupCheckState.Opened) {
                    val now = System.currentTimeMillis()
                    preferences(app).edit().putLong(BackupCheckKeys.LAST_CHECKED_AT, now)
                        .putLong(BackupCheckKeys.CHECKED_BACKUP_MADE_AT, result.madeAt).apply()
                    mutableFacts.value = mutableFacts.value.copy(lastCheckedAt = now, checkedBackupMadeAt = result.madeAt)
                }
                show(result)
            }
        } finally {
            password.fill('\u0000')
            vaultKey.fill(0)
        }
    }

    /** Blocking. [wanted] turns false once the check is cancelled, which stops a long download early. */
    private suspend fun check(app: Context, manager: VaultBackupManager, password: CharArray, vaultKey: ByteArray,
        show: (BackupCheckState) -> Unit, wanted: () -> Boolean): BackupCheckState {
        // No check runs now (the mutex), so anything in the folder is a leftover.
        BackupCheckFiles.sweep(app.cacheDir)
        val drive = GoogleBackupDrive(GoogleDrive(GoogleDriveAccess(app)))
        val backupId = preferences(app).getString("backup_id", null)
            ?: return BackupCheckState.Failed(BackupCheckFailure.NO_BACKUP)
        val backup = BackupCheckRules.newest(DriveBackupPlan.available(drive.list()), backupId, { it.backupId }, { it.createdAt })
            ?: return BackupCheckState.Failed(BackupCheckFailure.NO_BACKUP)
        val temporary = BackupCheckFiles.download(app.cacheDir, UUID.randomUUID().toString())
        try {
            temporary.parentFile?.mkdirs()
            FileOutputStream(temporary).use { output ->
                drive.download(backup.fileId, minOf(MAX_DOWNLOAD, backup.size + 1)) { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (!wanted()) throw CancellationException("Check cancelled")
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            if (temporary.length() != backup.size) throw CloudException(CloudError.OTHER, "download incomplete")
            if (!wanted()) throw CancellationException("Check cancelled")
            show(BackupCheckState.Opening)
            val prepared = try {
                FileInputStream(temporary).use { manager.prepareRestore(it, password, vaultKey) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { return BackupCheckState.Failed(BackupCheckRules.failure(failure)) }
            // Nothing is committed: closing deletes the staged photos, and the decrypted data is dropped here.
            return prepared.use { BackupCheckState.Opened(it.data.entries.size, it.data.photos.size, backup.createdAt) }
        } finally {
            temporary.delete()
        }
    }
}
