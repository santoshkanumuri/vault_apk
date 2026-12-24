package com.privatevault.app

import android.app.Application

class VaultApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Discard an unfinished capture after process death, before opening the vault.
        java.io.File(cacheDir, "camera").listFiles()?.forEach { it.delete() }
        // Check a backup: a download left behind when the app was killed during a check (SYNC-3b).
        com.privatevault.app.backup.DriveBackupCheck.sweepLeftovers(this)
        // Paused sync no longer posts a notification. Remove one that an older version left behind.
        com.privatevault.app.sync.LanSyncService.clearLegacyNotifications(this)
        // A change from another device that waits for unlock: the watch says so.
        com.privatevault.app.watch.WatchWaiting.start(this)
    }
}
