package com.privatevault.app.backup

import java.io.File
import javax.crypto.AEADBadTagException

/*
 * Check a backup (SYNC-3b): the rules, kept free of Android and Drive types so the unit tests cover
 * them. The check downloads this phone's newest Google Drive backup into the app's private cache,
 * opens it with a password through the restore preparation (in memory; photos are staged encrypted
 * under the vault key, never decrypted on disk), counts what it holds, and then discards all of it.
 * Nothing in the vault changes. Only two times are kept, in the Drive backup preferences.
 */

/** The check's keys in the Drive backup preferences ([DriveBackupRunner.PREFERENCES]). Times are Unix milliseconds. */
internal object BackupCheckKeys {
    /** When a backup last opened in a check. */
    const val LAST_CHECKED_AT = "check_last_checked_at"
    /** When the backup that last opened in a check was made. */
    const val CHECKED_BACKUP_MADE_AT = "check_backup_made_at"
    /** When the master password last changed on this phone. */
    const val PASSWORD_CHANGED_AT = "check_password_changed_at"
}

/** Why the Drive backup card suggests a check. */
internal enum class BackupCheckSuggestion {
    NONE,
    /** The master password changed, a backup with the new one exists, and no backup that new has opened in a check. */
    PASSWORD_CHANGED,
    /** No check in [BackupCheckRules.CHECK_EVERY_MS], counted from turning backups on when there was never one. */
    DUE,
}

/** What went wrong in a check that reached the backup. A Drive error is told apart by the caller. */
internal enum class BackupCheckFailure {
    /** This phone has no backup in the Drive. */
    NO_BACKUP,
    /** The password doesn't open the backup's key (or its header changed, which looks the same). */
    WRONG_PASSWORD,
    /** A newer Nuvori made the backup. */
    NEWER_FORMAT,
    /** The backup has no password slot: it opens only with its Recovery Kit (SPEC 4.6), so no password can open it. */
    KIT_ONLY,
    /** The key opened, but the backup is damaged or incomplete. */
    DAMAGED,
}

internal object BackupCheckRules {
    private const val DAY = 86_400_000L
    /** About six months. */
    const val CHECK_EVERY_MS = 182 * DAY

    /**
     * The gentle suggestion in the Drive backup card. Nothing while backups are off or none was made yet.
     * After a password change it waits for the first backup with the new password, so the check tests that
     * one. A clock that moved backwards suggests nothing.
     */
    fun suggestion(enabled: Boolean, now: Long, lastBackupAt: Long, enabledAt: Long, lastCheckedAt: Long,
        checkedBackupMadeAt: Long, passwordChangedAt: Long): BackupCheckSuggestion {
        if (!enabled || lastBackupAt <= 0L) return BackupCheckSuggestion.NONE
        if (passwordChangedAt > 0L && lastBackupAt >= passwordChangedAt && checkedBackupMadeAt < passwordChangedAt)
            return BackupCheckSuggestion.PASSWORD_CHANGED
        val since = if (lastCheckedAt > 0L) lastCheckedAt else enabledAt
        if (since <= 0L || now < since) return BackupCheckSuggestion.NONE
        return if (now - since > CHECK_EVERY_MS) BackupCheckSuggestion.DUE else BackupCheckSuggestion.NONE
    }

    /** This phone's newest backup among [files]: the one a restore of this phone would most likely use. */
    fun <T> newest(files: List<T>, backupId: String, idOf: (T) -> String, madeAt: (T) -> Long): T? =
        files.filter { idOf(it) == backupId }.maxByOrNull(madeAt)

    /**
     * A failure while opening the downloaded file. A wrong password fails while unwrapping the key with
     * AES-GCM, before any of the body is read; a damaged body fails later, wrapped in an I/O error.
     */
    fun failure(error: Throwable): BackupCheckFailure = when {
        error is AEADBadTagException -> BackupCheckFailure.WRONG_PASSWORD
        error is BackupFormatException && error.failure == BackupHeader.Failure.NO_PASSWORD_SLOT -> BackupCheckFailure.KIT_ONLY
        error is IllegalArgumentException && error.message?.startsWith("Unsupported backup") == true -> BackupCheckFailure.NEWER_FORMAT
        else -> BackupCheckFailure.DAMAGED
    }
}

/**
 * The check's temporary download lives in its own folder in the app's private cache. Every path of a
 * check deletes it; anything left after the app was killed is deleted on the next start and before the
 * next check, when no check can be running.
 */
internal object BackupCheckFiles {
    const val FOLDER = "backup-check"
    private const val PREFIX = "check-"
    private const val SUFFIX = ".pvault.tmp"

    fun folder(cacheDir: File): File = File(cacheDir, FOLDER)

    fun download(cacheDir: File, id: String): File {
        require(id.isNotEmpty() && id.all { it.isLetterOrDigit() || it == '-' }) { "Invalid temporary name" }
        return File(folder(cacheDir), PREFIX + id + SUFFIX)
    }

    /** Deletes everything in the check's folder. True when nothing is left. Call it only while no check runs. */
    fun sweep(cacheDir: File): Boolean {
        val folder = folder(cacheDir)
        folder.listFiles()?.forEach { it.deleteRecursively() }
        return folder.listFiles().isNullOrEmpty()
    }
}
