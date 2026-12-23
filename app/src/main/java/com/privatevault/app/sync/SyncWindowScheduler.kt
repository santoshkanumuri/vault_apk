package com.privatevault.app.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Wi-Fi sync while Nuvori is closed, in a build without Auto sync (the Google Play build, see
 * [LanSyncService.autoSyncAvailable]): an alarm wakes the app at this group's next sync window ([SyncWindows]),
 * where a short one-time pass looks for the paired devices, which wake at the same moment. Phones only; Nuvori for
 * Windows runs all the time and dials at the same windows. A setting of this device, on by default.
 *
 * The alarm is exact when the user allowed exact alarms ("Alarms & reminders"), and otherwise inexact, which Android
 * may deliver a few minutes late while the phone sleeps. It is set again after every window, each time Nuvori opens,
 * after a restart, an update, a change of the clock and a change of that permission ([SyncRestartReceiver]).
 */
internal object SyncWindowScheduler {
    private const val PREFERENCES = "sync-service"
    private const val ENABLED = "sync_windows"
    private const val MISSED = "sync_windows_missed"
    private const val ACTION = "com.privatevault.app.SYNC_WINDOW_ALARM"
    private const val REQUEST = 7

    /** Windows are used only where Auto sync isn't available. */
    fun available(): Boolean = !LanSyncService.autoSyncAvailable

    fun enabled(context: Context): Boolean = available() &&
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, enabled).apply()
        Thread { arm(context.applicationContext) }.start()
    }

    /** True when Android delivers this app's alarms on time ("Alarms & reminders"); always before Android 12. */
    fun exactAllowed(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
        runCatching { context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() }.getOrDefault(false)

    /** The page where the user allows exact alarms, or null where there is none. */
    fun exactAlarmSettings(context: Context): Intent? = if (Build.VERSION.SDK_INT < 31) null else
        Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
            .setData(android.net.Uri.parse("package:" + context.packageName))

    private const val EVERY = "sync_windows_every"
    private const val EVERY_VAULT = "sync_windows_every_vault"
    /** When the managing device chose that schedule ([SyncScheduleInherit.Seen.setAtMs]); absent when nobody did. */
    private const val EVERY_SET_AT = "sync_windows_every_set_at"

    /**
     * How often this phone wakes, in 15-minute windows ([SyncWindows.EVERY_CHOICES]): the vault's schedule as this
     * phone last read it with the vault key ([SyncScheduleSync.refresh]), kept here in plain preferences because the
     * alarm runs while the vault is locked. 1 (every window) until it was read for the group of [vaultId].
     */
    fun every(context: Context, vaultId: String?): Int =
        vaultId?.let { lastSeenEvery(context, it) } ?: SyncScheduleRules.DEFAULT_EVERY

    /** The schedule this phone last read as current for the group of [vaultId], or null when it never read one. */
    fun lastSeenEvery(context: Context, vaultId: String): Int? = seen(context)?.takeIf { it.vaultId == vaultId }?.every

    /** The schedule this phone last read, with the group it was for and when it was chosen, or null. */
    fun seen(context: Context): SyncScheduleInherit.Seen? {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        return SyncScheduleInherit.stored(preferences.getString(EVERY_VAULT, null), preferences.getInt(EVERY, 0),
            if (preferences.contains(EVERY_SET_AT)) preferences.getLong(EVERY_SET_AT, 0L) else null)
    }

    /**
     * Keeps [every], chosen at [setAtMs] (null: nobody chose it), as the schedule of the group of [vaultId] and, when it
     * changed, sets the next alarm again. Writes at once and reads the sync store, so call it off the main thread.
     */
    fun rememberEvery(context: Context, vaultId: String, every: Int, setAtMs: Long?) {
        require(every in SyncWindows.EVERY_CHOICES)
        val before = seen(context)
        if (before == SyncScheduleInherit.Seen(vaultId, every, setAtMs)) return
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putString(EVERY_VAULT, vaultId).putInt(EVERY, every)
            .apply { if (setAtMs != null) putLong(EVERY_SET_AT, setAtMs) else remove(EVERY_SET_AT) }.commit()
        if (before == null || before.vaultId != vaultId || before.every != every) runCatching { arm(context.applicationContext) }
    }

    /**
     * This phone started the group of [newVaultId] after its managing device was lost: the schedule it followed in the
     * group of [oldVaultId] stays. The next [SyncScheduleSync.refresh] does the same from what the vault itself saved
     * ([SyncScheduleInherit.keptFor]), should this step be missed; a vault without items saves nothing there.
     */
    fun carryOver(context: Context, oldVaultId: String, newVaultId: String) {
        val kept = seen(context)?.takeIf { it.vaultId == oldVaultId } ?: return
        rememberEvery(context, newVaultId, kept.every, kept.setAtMs)
    }

    /**
     * Whether the alarm that fires now is on time for its window ([SyncWindows.alarmOnTime]). Reads the sync store, so
     * call it off the main thread.
     */
    fun onTime(context: Context): Boolean {
        val app = context.applicationContext
        val vaultId = runCatching { LanSyncService.store(app).snapshot()?.vaultId }.getOrNull() ?: return false
        return SyncWindows.alarmOnTime(vaultId, System.currentTimeMillis(), missed(app), every(app, vaultId))
    }

    internal fun missed(context: Context): Int =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getInt(MISSED, 0)

    /** A window pass ended. [reachedAny]: it exchanged with at least one device ([SyncWindows.shouldJoin]). */
    fun recordOutcome(context: Context, reachedAny: Boolean) {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val next = if (reachedAny) 0 else (preferences.getInt(MISSED, 0) + 1).coerceAtMost(1_000)
        preferences.edit().putInt(MISSED, next).apply()
    }

    /** Nuvori opened, or a device was reached some other way: wake for every window again. */
    fun resetBackoff(context: Context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putInt(MISSED, 0).apply()
    }

    /**
     * Nuvori opened or was unlocked: back to full rate, and the alarm set again. Whatever "Sync when Nuvori opens" says,
     * because a force stop or taking back "Alarms & reminders" cancels the alarm, and opening Nuvori is what brings it
     * back. On a thread of its own: [arm] reads the sync store.
     */
    fun rearmOnOpen(context: Context) {
        if (!available()) return
        val app = context.applicationContext
        Thread {
            resetBackoff(app)
            runCatching { arm(app) }
        }.start()
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(context, REQUEST,
        Intent(context, SyncWindowReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /**
     * Sets the alarm for the next window this phone joins, or cancels it when windows are off or this device isn't in
     * a paired group. Reads the sync store, so call it off the main thread.
     */
    fun arm(context: Context) {
        val app = context.applicationContext
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val vaultId = runCatching { LanSyncService.store(app).snapshot()?.vaultId }.getOrNull()
        if (!enabled(app) || vaultId == null || !LanSyncService.wantsWifiPass(app)) {
            runCatching { alarms.cancel(pendingIntent(app)) }
            return
        }
        val at = SyncWindows.nextJoinedStartMs(vaultId, System.currentTimeMillis(), missed(app), every(app, vaultId))
        val intent = pendingIntent(app)
        // An exact alarm can be refused when the permission was just taken back; the inexact one still works.
        val exact = exactAllowed(app) && runCatching {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }.isSuccess
        if (!exact) runCatching { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent) }
    }

    /**
     * Whether this phone is on a network where paired devices can be: Wi-Fi or Ethernet, or sharing its own hotspot.
     * A window on mobile data alone would only spend battery, and the listener must not wait on a carrier network.
     */
    fun onLocalNetwork(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val local = runCatching { connectivity.allNetworks.any { network ->
            connectivity.getNetworkCapabilities(network)?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            } == true
        } }.getOrDefault(false)
        return local || hotspotUp()
    }

    /** A hotspot this phone shares has no Network of its own; its interface is up with an address. */
    private fun hotspotUp(): Boolean = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().any { network ->
            network.isUp && !network.isLoopback && HOTSPOT_NAMES.any { network.name.startsWith(it) } &&
                network.inetAddresses.toList().any { it is java.net.Inet4Address && it.isSiteLocalAddress }
        }
    }.getOrDefault(false)

    private val HOTSPOT_NAMES = KnownSyncNetworks.HOTSPOT_NAMES
}

/** The window alarm ([SyncWindowScheduler]). Not exported: only this app's own PendingIntent reaches it. */
class SyncWindowReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        Thread {
            try {
                // An alarm Android delivered after its window closed (an inexact one, while the phone slept): the pass
                // still runs, but finding nobody then is no miss, so it doesn't slow this phone down to hourly checks.
                val onTime = runCatching { SyncWindowScheduler.onTime(app) }.getOrDefault(false)
                // The next alarm first, so a window that fails here still leaves the chain armed.
                runCatching { SyncWindowScheduler.arm(app) }
                if (SyncWindowScheduler.enabled(app)) {
                    // Only on a network where a paired device proved itself before ([KnownSyncNetworks]): elsewhere
                    // the pass would show this phone's sync hello to whoever is there. A skipped window is no miss.
                    val run = KnownSyncNetworkStore.windowRun(app, SyncWindowScheduler.onLocalNetwork(app))
                    if (run == KnownSyncNetworks.WindowRun.RUN) runCatching {
                        LanSyncService.windowPass(app, countsMiss = KnownSyncNetworks.countsMiss(run, onTime))
                    }
                }
            } finally { pending.finish() }
        }.start()
    }
}

/**
 * Keeps Nuvori running, and its network open while the phone sleeps, until a one-time Wi-Fi pass that started in the
 * background (a window, or a change saved after leaving Nuvori) finishes. An expedited job where Android allows one;
 * it spends that quota only for as long as the pass runs.
 */
class SyncWindowJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            val started = SystemClock.elapsedRealtime()
            // Give the pass a moment to start, then wait for it to end, at most [HOLD_MS].
            delay(2_000)
            while (LanSyncService.oneTimePassRunning() && SystemClock.elapsedRealtime() - started < HOLD_MS) delay(1_000)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return false
    }

    companion object {
        private const val ID = 4_201
        /** Longer than a window pass ([LanSyncService] ends one after about a minute), shorter than Android's limit. */
        private const val HOLD_MS = 150_000L

        fun hold(context: Context) {
            val app = context.applicationContext
            val scheduler = app.getSystemService(JobScheduler::class.java) ?: return
            val builder = JobInfo.Builder(ID, ComponentName(app, SyncWindowJob::class.java))
            val expedited = Build.VERSION.SDK_INT >= 31 && runCatching {
                scheduler.schedule(builder.setExpedited(true).build()) == JobScheduler.RESULT_SUCCESS
            }.getOrDefault(false)
            if (!expedited) runCatching {
                scheduler.schedule(JobInfo.Builder(ID, ComponentName(app, SyncWindowJob::class.java))
                    .setOverrideDeadline(0).build())
            }
        }
    }
}
