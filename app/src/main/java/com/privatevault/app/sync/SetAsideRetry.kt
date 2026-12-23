package com.privatevault.app.sync

import java.io.File

/**
 * Changes this phone set aside because it couldn't read them are tried again by themselves once after each app update
 * ([LockedSyncStore.retryRejected]): the new version may read what the earlier one refused, and until then everything
 * that device sent later waits behind them. [marker] holds the version that last did it, so a change that still can't
 * be read is set aside again and then waits for the person's Retry or the next update. Holds no vault data.
 */
internal class SetAsideRetry(private val marker: File, private val version: Int) {
    /** Kept in memory too, so a marker that can't be written never repeats the retry on each pass, and one that is there is read once. */
    private var done = false

    fun due(): Boolean {
        if (!done) done = runCatching { marker.readText().trim().toInt() }.getOrNull() == version
        return !done
    }

    fun markDone() {
        done = true
        runCatching {
            marker.parentFile?.mkdirs()
            marker.writeText(version.toString())
        }
    }
}
