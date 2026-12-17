package com.privatevault.app.sync

/**
 * Sync windows (spec "sync-windows-v1"): a build without a foreground service can't listen for Wi-Fi sync all the
 * time, so every device in a group wakes at the same agreed times and syncs then. The times come from the group's
 * vault ID, so devices agree without a message on the wire, and Nuvori for Windows (always running) computes the
 * same ones. The schedule isn't secret and grants nothing: it only says when to look. Times are UTC epoch ms.
 *
 * Shared vectors: app/src/test/resources/sync-vectors/sync-windows-v1.json (the same file is in the Windows app).
 */
internal object SyncWindows {
    const val FEATURE = "sync-windows-v1"
    const val PERIOD_MS = 15L * 60 * 1000
    /** How long a window stays open: devices that wake a little late, or whose clocks differ a little, still meet. */
    const val LISTEN_MS = 90_000L
    private const val PREFIX = "nuvori-sync-windows-v1:"

    /** Where this group's windows sit in each 15-minute period, in whole seconds. */
    fun offsetSeconds(vaultId: String): Int = Math.floorMod((PREFIX + vaultId).hashCode(), (PERIOD_MS / 1000).toInt())

    /** The index of the window that starts at or before [nowMs] (negative before 1970). */
    fun index(vaultId: String, nowMs: Long): Long = Math.floorDiv(nowMs - offsetSeconds(vaultId) * 1000L, PERIOD_MS)

    fun startOf(vaultId: String, index: Long): Long = index * PERIOD_MS + offsetSeconds(vaultId) * 1000L

    /** The first window start strictly after [nowMs]. */
    fun nextStartMs(vaultId: String, nowMs: Long): Long = startOf(vaultId, index(vaultId, nowMs) + 1)

    /** The start of the window open at [nowMs], or null between windows. */
    fun openWindowStartMs(vaultId: String, nowMs: Long): Long? =
        startOf(vaultId, index(vaultId, nowMs)).takeIf { nowMs < it + LISTEN_MS }

    /**
     * Whether a window alarm that fires at [nowMs] is on time: a window is still open ([LISTEN_MS]) and it is one this
     * phone joins. An inexact alarm can come long after its window closed; a pass then meets nobody by design, so it
     * must not count as a miss toward the backoff.
     */
    fun alarmOnTime(vaultId: String, nowMs: Long, missedInARow: Int, every: Int = 1): Boolean =
        openWindowStartMs(vaultId, nowMs) != null && shouldJoin(index(vaultId, nowMs), missedInARow, every)

    /** After this many windows in a row that reached no device, this phone wakes for one window in [BACKOFF_EVERY]. */
    const val BACKOFF_AFTER = 4
    const val BACKOFF_EVERY = 4L

    /**
     * Whether this phone wakes for window [index] after [missedInARow] windows that reached nobody (no Wi-Fi peer
     * nearby, for example away from home). Saves battery; the windows it keeps are the same on every phone that backs
     * off (index divisible by [BACKOFF_EVERY]), so two phones that both backed off still meet. Other devices keep
     * every window, and a window that reaches anyone resets the count.
     */
    fun shouldJoin(index: Long, missedInARow: Int, every: Int = 1): Boolean =
        Math.floorMod(index, everyOf(every)) == 0L &&
            (missedInARow < BACKOFF_AFTER || Math.floorMod(index, BACKOFF_EVERY) == 0L)

    /**
     * How often phones wake, in windows: 1 (every 15 minutes), 2 (30 minutes) or 4 (an hour), one setting for the
     * vault that the managing device chooses ([SyncScheduleRules]). Only windows whose index is a multiple of it, so a
     * phone that still keeps another value (an older build keeps every window) shares its windows with every other
     * device's, and Nuvori for Windows dials in every window.
     */
    val EVERY_CHOICES = listOf(1, 2, 4)

    private fun everyOf(every: Int): Long = (if (every in EVERY_CHOICES) every else 1).toLong()

    /** The next window after [nowMs] this phone joins ([shouldJoin]); at most [BACKOFF_EVERY] periods ahead. */
    fun nextJoinedStartMs(vaultId: String, nowMs: Long, missedInARow: Int, every: Int = 1): Long {
        var next = index(vaultId, nowMs) + 1
        while (!shouldJoin(next, missedInARow, every)) next++
        return startOf(vaultId, next)
    }
}
