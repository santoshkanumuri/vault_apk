package com.privatevault.app.drafts

/**
 * When to warn before an inactivity lock while the editor holds unsaved changes (review AND-3): [LEAD_MS] before the
 * lock, or at once when less time is left. The shortest inactivity setting is 60 seconds, so a fresh timer always
 * warns 15 seconds ahead.
 */
internal object DraftLockWarning {
    const val LEAD_MS = 15_000L

    /** For a lock [remainingMs] away: how long to wait before the warning, then how long it shows before the lock. */
    fun plan(remainingMs: Long): Pair<Long, Long> {
        val remaining = remainingMs.coerceAtLeast(0L)
        val lead = minOf(LEAD_MS, remaining)
        return (remaining - lead) to lead
    }
}
