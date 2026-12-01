package com.privatevault.app.backup

/**
 * Forgot it? safety net (security review SEC-3a). A new master password set with only a fingerprint or face may be a
 * mistake, or not the owner's doing. So after such a change, this phone's newest Google Drive backup made before it,
 * which still opens with the old master password, stays for [DURATION]: neither the number of backups kept
 * ([DriveBackupPlan.KEEP]) nor the cleanup of old-password backups (L-16) deletes it until then. Its older backups go
 * as before. Change master password, which needs the old password, holds nothing. Pure, so the JVM tests cover it.
 */
internal object OldPasswordBackupHold {
    /** 30 days. */
    const val DURATION = 30L * 24 * 60 * 60 * 1000

    /** Backups made before [before] (Unix milliseconds) are held until [until]. */
    data class Hold(val before: Long, val until: Long)

    /**
     * The hold after a Forgot it? change at [now], given the saved one ([heldBefore] and [heldUntil], 0 when none).
     * It lasts at least [DURATION] from the latest change. A hold still running keeps its earlier start and never ends
     * sooner, so a second change can't move it from the backup with the first password to one with the password set
     * in between.
     */
    fun after(now: Long, heldBefore: Long, heldUntil: Long): Hold =
        if (heldBefore > 0 && now < heldUntil) Hold(minOf(heldBefore, now), maxOf(heldUntil, now + DURATION))
        else Hold(now, now + DURATION)

    /**
     * The file ID of the backup held, of this phone's backups ([own]: file ID and creation time): the newest made
     * before [heldBefore], while [now] is before [heldUntil]. A clock set back holds it longer, never shorter.
     * Null when nothing is held.
     */
    fun held(own: List<Pair<String, Long>>, heldBefore: Long, heldUntil: Long, now: Long): String? {
        if (heldBefore <= 0 || now >= heldUntil) return null
        return own.filter { (_, createdAt) -> createdAt < heldBefore }
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
            .firstOrNull()?.first
    }
}
