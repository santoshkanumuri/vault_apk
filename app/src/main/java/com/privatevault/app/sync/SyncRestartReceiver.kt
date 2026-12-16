package com.privatevault.app.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * M9: after a reboot or an app update, automatic sync comes back on its own when it was left on, and
 * the background Google Drive check is scheduled again. Nothing starts for a device with no group.
 * Without Auto sync (the Google Play build), the next sync window is set again, also after a clock change and when
 * the exact-alarm permission changes.
 */
class SyncRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in RESTART_ACTIONS) return
        val app = context.applicationContext
        val pending = goAsync()
        // Reading the sync store decrypts a small file; keep it off the main thread.
        Thread {
            try {
                if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED)
                    runCatching { CloudSyncJob.schedulePeriodic(app) }
                // In the Google Play build this sets the next sync window again (see SyncWindowScheduler).
                runCatching { LanSyncService.restartIfOn(app) }
            } finally { pending.finish() }
        }.start()
    }
}

private val RESTART_ACTIONS = setOf(
    Intent.ACTION_BOOT_COMPLETED,
    Intent.ACTION_MY_PACKAGE_REPLACED,
    Intent.ACTION_TIME_CHANGED,
    "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
)
