package com.privatevault.app.sync

import android.content.Context
import android.provider.Settings

/**
 * What the Wi-Fi sync settings show about background checks ([SyncWindowScheduler]): the next one, the last one, and
 * whether the clock is set automatically. Kept apart from the scheduler, in its preferences file under keys of its
 * own; the words are in [SyncWindowStatusText].
 */
internal object SyncWindowStatus {
    private const val PREFERENCES = "sync-service"
    private const val LAST_AT = "sync_windows_last_at"
    private const val LAST_REACHED = "sync_windows_last_reached"

    /** The last background check: when it started, and the devices it exchanged with (device IDs). */
    data class LastCheck(val atMs: Long, val reachedDeviceIds: List<String>)

    /** A background check ([LanSyncService.windowPass]) ended. [startedAtMs]: wall-clock time it started. */
    fun recordCheck(context: Context, startedAtMs: Long, reachedDeviceIds: Collection<String>) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putLong(LAST_AT, startedAtMs)
            .putString(LAST_REACHED, SyncWindowStatusText.encodeReached(reachedDeviceIds))
            .apply()
    }

    fun lastCheck(context: Context): LastCheck? {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val at = preferences.getLong(LAST_AT, 0L).takeIf { it > 0L } ?: return null
        return LastCheck(at, SyncWindowStatusText.decodeReached(preferences.getString(LAST_REACHED, null)))
    }

    /**
     * When the next background check starts, worked out as [SyncWindowScheduler.arm] sets its alarm; null when none is
     * set (checks off, or no paired device). Reads the sync store, so call it off the main thread.
     */
    fun nextCheckMs(context: Context): Long? {
        val app = context.applicationContext
        if (!SyncWindowScheduler.enabled(app)) return null
        val vaultId = runCatching { LanSyncService.store(app).snapshot()?.vaultId }.getOrNull() ?: return null
        if (!LanSyncService.wantsWifiPass(app)) return null
        return SyncWindows.nextJoinedStartMs(vaultId, System.currentTimeMillis(), SyncWindowScheduler.missed(app),
            SyncWindowScheduler.every(app, vaultId))
    }

    /** True when "Set time automatically" is off: this phone's windows may then not line up with the other devices'. */
    fun automaticTimeOff(context: Context): Boolean =
        runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.AUTO_TIME, 1) == 0 }
            .getOrDefault(false)
}
