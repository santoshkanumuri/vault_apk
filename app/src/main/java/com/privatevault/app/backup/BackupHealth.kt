package com.privatevault.app.backup

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.privatevault.app.MainActivity
import com.privatevault.app.R
import com.privatevault.app.sync.CloudSignInAlert
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/*
 * Backup health (SYNC-1): Home and, at most once a week, a notification say when Google Drive
 * backups are stale or keep failing, and a single "Protect against a lost phone" card suggests a
 * backup to someone whose items live on this phone only. Everything here is local: the facts are
 * a few non-secret times and counts in the Drive backup preferences, and no text carries an
 * account, a file name or vault data.
 */

/** The new keys in the Drive backup preferences ([DriveBackupRunner.PREFERENCES]). Times are Unix milliseconds. */
internal object BackupHealthKeys {
    /** Attempts in a row that failed for a reason other than having no network. */
    const val FAILED_IN_A_ROW = "failed_in_a_row"
    /** When Drive backup was turned on, so a backup that never ran also turns stale. */
    const val ENABLED_AT = "enabled_at"
    /** When the stale-backup notification was last posted. */
    const val NOTICE_AT = "health_notice_at"
    /** When an encrypted `.pvault` file was last exported. */
    const val LAST_EXPORT_AT = "last_export_at"
    /** The "Protect against a lost phone" card was dismissed for good. */
    const val NUDGE_DISMISSED = "protect_nudge_dismissed"
}

/** Why Home and the notification ask for attention. */
internal sealed interface BackupWarning {
    /** No good backup for [days] whole days; [never] when none was made since backups were turned on. */
    data class Stale(val days: Int, val never: Boolean) : BackupWarning
    /** The last [attempts] tries failed. */
    data class Failing(val attempts: Int) : BackupWarning
}

/** How one backup attempt counts toward [BackupWarning.Failing]. */
internal enum class BackupAttempt { SUCCEEDED, FAILED, NOT_COUNTED }

/** The rules of the warning, the notification and the nudge. Pure, so the unit tests cover them. */
internal object BackupHealthRules {
    private const val DAY = DriveBackupPlan.DAY
    const val FAILURES_BEFORE_WARNING = 3
    /** A backup is stale after twice its interval, and never before this. */
    const val MIN_STALE_MS = 7 * DAY
    /** At most one notification in this time. */
    const val NOTICE_EVERY_MS = 7 * DAY
    /** The nudge shows from this many items. */
    const val NUDGE_MIN_ITEMS = 20
    /** A backup or export within this time means the nudge stays away. */
    const val NUDGE_QUIET_MS = 14 * DAY

    fun staleAfter(interval: Long): Long = maxOf(2 * interval, MIN_STALE_MS)

    /**
     * Null while Drive backup is off or healthy. [lastBackupAt] is the last good backup (0 for none);
     * without one, the time counts from [enabledAt]. A clock that moved backwards warns of nothing:
     * the schedule makes a backup at once in that case ([DriveBackupPlan.due]).
     */
    fun warning(enabled: Boolean, now: Long, lastBackupAt: Long, enabledAt: Long, interval: Long, failedInARow: Int): BackupWarning? {
        if (!enabled) return null
        if (failedInARow >= FAILURES_BEFORE_WARNING) return BackupWarning.Failing(failedInARow)
        val since = if (lastBackupAt > 0) lastBackupAt else enabledAt
        if (since <= 0 || now < since) return null
        val age = now - since
        return if (age > staleAfter(interval)) BackupWarning.Stale((age / DAY).toInt(), never = lastBackupAt <= 0) else null
    }

    /** One notification while a warning lasts, then at most one a week. A clock that moved backwards allows one. */
    fun shouldNotify(warning: BackupWarning?, lastNoticeAt: Long, now: Long): Boolean =
        warning != null && (lastNoticeAt <= 0L || now - lastNoticeAt !in 0 until NOTICE_EVERY_MS)

    /**
     * The failure count after an attempt. Having no network neither counts nor resets it: being
     * offline is not something to fix, and a long time offline still turns the backup stale.
     */
    fun failuresAfter(previous: Int, attempt: BackupAttempt): Int = when (attempt) {
        BackupAttempt.SUCCEEDED -> 0
        BackupAttempt.FAILED -> (previous.coerceAtLeast(0) + 1).coerceAtMost(1000)
        BackupAttempt.NOT_COUNTED -> previous.coerceAtLeast(0)
    }

    /**
     * The "Protect against a lost phone" nudge: [itemCount] of at least [NUDGE_MIN_ITEMS], no paired
     * device, Drive backup off (a broken one gets the warning instead), and no Drive backup or
     * exported file in [NUDGE_QUIET_MS]. Once dismissed, never again. Finish setting up (ranked item 3)
     * shows this same nudge as its "Keep a backup" step, so both read this one rule.
     */
    fun protectNudge(itemCount: Int, pairedDevices: Int, backupEnabled: Boolean, lastBackupAt: Long,
        lastExportAt: Long, dismissed: Boolean, now: Long): Boolean =
        !dismissed && !backupEnabled && pairedDevices == 0 && itemCount >= NUDGE_MIN_ITEMS &&
            !recent(lastBackupAt, now) && !recent(lastExportAt, now)

    /** A time in the future (the clock moved backwards) counts as recent, so nothing nags by mistake. */
    private fun recent(at: Long, now: Long) = at > 0 && (now < at || now - at < NUDGE_QUIET_MS)
}

/** What the nudge needs besides the Drive backup status. [loaded] stays false until the preferences are read. */
internal data class BackupNudgeFacts(val loaded: Boolean = false, val lastExportAt: Long = 0L, val dismissed: Boolean = false)

/** The nudge's two local facts: the last exported file and whether the card was dismissed. */
internal object BackupNudgeStore {
    private val mutableFacts = MutableStateFlow(BackupNudgeFacts())
    val facts: StateFlow<BackupNudgeFacts> = mutableFacts.asStateFlow()

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(DriveBackupRunner.PREFERENCES, Context.MODE_PRIVATE)

    /** Reads the saved facts. Disk work on first use; call it off the main thread. */
    fun load(context: Context) {
        val saved = preferences(context)
        mutableFacts.value = BackupNudgeFacts(loaded = true, lastExportAt = saved.getLong(BackupHealthKeys.LAST_EXPORT_AT, 0L),
            dismissed = saved.getBoolean(BackupHealthKeys.NUDGE_DISMISSED, false))
    }

    /** An encrypted backup file was written. Records only the time. */
    fun exported(context: Context, at: Long = System.currentTimeMillis()) {
        preferences(context).edit().putLong(BackupHealthKeys.LAST_EXPORT_AT, at).apply()
        mutableFacts.update { it.copy(lastExportAt = at) }
    }

    fun dismiss(context: Context) {
        preferences(context).edit().putBoolean(BackupHealthKeys.NUDGE_DISMISSED, true).apply()
        mutableFacts.update { it.copy(dismissed = true) }
    }
}

/**
 * Turning on Google Drive backup asks once for Android's notification permission (Android 13 and
 * later), so the stale-backup notification can reach someone who never turned on Wi-Fi sync. The
 * unlocked vault's screen makes the request ([com.privatevault.app.BackupHealthEffects]).
 */
internal object BackupNoticePermission {
    private val mutablePending = MutableStateFlow(false)
    val pending: StateFlow<Boolean> = mutablePending.asStateFlow()
    fun request() { mutablePending.value = true }
    fun consume() { mutablePending.value = false }
}

/**
 * The stale-backup notification, on the "Sync needs you" channel ([CloudSignInAlert]). It names no
 * account or file, and it opens Backup and import.
 */
internal object BackupHealthNotice {
    private const val NOTIFICATION_ID = 413

    /** True when Android lets the notification show: notifications on for Nuvori and the channel not blocked. */
    fun allowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.areNotificationsEnabled()) return false
        val channel = manager.getNotificationChannel(CloudSignInAlert.CHANNEL) ?: return true
        return channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** Posts the notification when [warning] calls for one and none was posted this week; clears it when healthy. */
    fun update(context: Context, saved: SharedPreferences, warning: BackupWarning?, now: Long) {
        if (warning == null) { cancel(context); return }
        if (!BackupHealthRules.shouldNotify(warning, saved.getLong(BackupHealthKeys.NOTICE_AT, 0L), now)) return
        if (post(context, warning)) saved.edit().putLong(BackupHealthKeys.NOTICE_AT, now).apply()
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
    }

    /** True when the notification was handed to Android. */
    private fun post(context: Context, warning: BackupWarning): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!allowed(context)) return false
        CloudSignInAlert.createChannel(manager)
        val resources = context.resources
        val title = when (warning) {
            is BackupWarning.Failing -> resources.getString(R.string.backup_health_notice_failing_title)
            is BackupWarning.Stale -> if (warning.never) resources.getString(R.string.backup_health_never_title)
                else resources.getQuantityString(R.plurals.backup_health_last_backup_days, warning.days, warning.days)
        }
        val open = PendingIntent.getActivity(context, 3, Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_OPEN_BACKUP_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(NOTIFICATION_ID, Notification.Builder(context, CloudSignInAlert.CHANNEL)
            .setSmallIcon(R.drawable.ic_auto_sync)
            .setContentTitle(title)
            .setContentText(resources.getString(R.string.backup_health_notice_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setLocalOnly(true)
            .build())
        return true
    }
}
