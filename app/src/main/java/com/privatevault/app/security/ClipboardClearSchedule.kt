package com.privatevault.app.security

import com.privatevault.app.LockReason

/** How long a copied secret stays on the clipboard. */
internal const val CLIPBOARD_CLEAR_MS = 30_000L

/**
 * When Nuvori must take its last copied value off the clipboard ([ClipboardGuard]). Pure logic with an injected
 * clock (time since boot) for tests. Each copy restarts the timer; a clear ends it.
 *
 * Nothing here looks at what is on the clipboard: since Android 10 an app in the background can't read it, so a
 * check that the value is still Nuvori's fails exactly when you have switched apps to paste.
 */
internal class ClipboardClearSchedule(private val clock: () -> Long, val timeoutMs: Long = CLIPBOARD_CLEAR_MS) {
    private var dueAt: Long? = null
    private var knowsCopies = false

    /** True while a copied value waits to be cleared, as far as this process knows. */
    val pending: Boolean get() = dueAt != null

    /** A value was copied. Returns when it must be cleared. */
    fun copied(): Long = (clock() + timeoutMs).also { dueAt = it; knowsCopies = true }

    /**
     * A timer set for the copy due at [firedFor] went off. True when the clipboard must be cleared now.
     * - A process that started after the copy (Android stopped Nuvori) knows nothing, so the alarm that survived
     *   decides: clear.
     * - Already cleared (a lock, the screen turning off or the other timer): nothing to do, so something you copied
     *   in another app since then stays.
     * - A timer from an older copy never cuts a newer copy short; the newer copy's own timer clears it.
     */
    fun timerFired(firedFor: Long): Boolean {
        if (!knowsCopies) return true
        val due = dueAt ?: return false
        return firedFor >= due && clock() >= due
    }

    /** The clipboard was cleared. A timer that still fires afterwards finds nothing to do. */
    fun cleared() { dueAt = null; knowsCopies = true }
}

/**
 * Whether a vault lock clears a copied value at once: "Lock now", the screen turning off and the lock after a restore.
 * The locks that run while you may be in another app don't (leaving Nuvori, inactivity): you may be pasting there,
 * maybe a value from Quick copy, and when the vault locks immediately after leaving, that lock would come before every
 * paste. The 30-second timer clears those.
 */
internal fun lockClearsClipboard(reason: LockReason): Boolean = when (reason) {
    LockReason.MANUAL, LockReason.SCREEN_OFF, LockReason.RESTORED -> true
    LockReason.BACKGROUND, LockReason.INACTIVITY, LockReason.STARTUP -> false
}
