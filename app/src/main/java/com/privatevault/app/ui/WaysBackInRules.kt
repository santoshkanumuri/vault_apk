package com.privatevault.app

/*
 * Ways back in (CARE-1): one read-only Settings page that shows what would bring the vault back if this phone
 * were lost or the master password forgotten, and when each was last checked. The rules are here, free of
 * Android types, so unit tests cover them; the same rules as Windows `src/lib/waysBackIn.ts`. Everything is read
 * on this phone and nothing is sent. A missing safety net is a neutral row with an action, never red.
 */

internal object WaysBackInRules {
    private const val DAY = 86_400_000L
    /** The Recovery Kit page suggests Check my kit after about a year without a check (the backup check: 6 months). */
    const val KIT_CHECK_EVERY_MS = 365 * DAY

    /** What Forgot it? would do for a forgotten master password, as the lock screen decides it. */
    enum class ForgotRoute {
        /** The check hasn't answered yet. */
        CHECKING,
        /** Fingerprint or face sets a new one here; the vault isn't shared. */
        THIS_DEVICE,
        /** Fingerprint or face sets a new one here, and this phone manages the group, so for every device. */
        ALL_DEVICES,
        /** Another device manages the group: it sets the new one. */
        MANAGING_DEVICE,
        /** The group can't take a new password yet (a reason comes with the check). */
        WAITING,
        /** No fingerprint or face session: Forgot it? can't set a new one now. */
        NOT_NOW,
    }

    /**
     * The same rule as Forgot it? ([forgotPasswordOption]): fingerprint or face first opens the vault on the lock
     * screen, and the unlocked rule then decides who sets the new password, so the two never disagree.
     */
    fun forgotRoute(check: ForgotPasswordCheck?): ForgotRoute {
        if (check == null) return ForgotRoute.CHECKING
        return when (forgotPasswordOption(unlocked = true, biometricSession = check.biometricSession, role = check.role)) {
            ForgotPasswordOption.SET_NEW_PASSWORD ->
                if (check.role == ForgotPasswordRole.MANAGING) ForgotRoute.ALL_DEVICES else ForgotRoute.THIS_DEVICE
            ForgotPasswordOption.ASK_MANAGING_DEVICE -> ForgotRoute.MANAGING_DEVICE
            ForgotPasswordOption.WAIT -> ForgotRoute.WAITING
            ForgotPasswordOption.CANNOT_RECOVER, ForgotPasswordOption.UNLOCK_WITH_BIOMETRIC -> ForgotRoute.NOT_NOW
        }
    }

    /** The Google Drive backup row. */
    enum class DriveRow { OFF, NO_BACKUP_YET, BACKED_UP, NEEDS_ATTENTION }

    /** [warning]: the backup health warning (stale or failing) that Home shows; it keeps its own warning tone here. */
    fun driveRow(enabled: Boolean, lastBackupAt: Long, warning: Boolean, needsSignIn: Boolean): DriveRow = when {
        !enabled -> DriveRow.OFF
        warning || needsSignIn -> DriveRow.NEEDS_ATTENTION
        lastBackupAt <= 0L -> DriveRow.NO_BACKUP_YET
        else -> DriveRow.BACKED_UP
    }

    /**
     * The Recovery Kit page's one line: true when the kit hasn't been checked for [KIT_CHECK_EVERY_MS], counted from
     * when it was made while it was never checked. A clock that moved backwards suggests nothing. Never a notification.
     */
    fun kitCheckDue(createdAt: Long, checkedAt: Long, now: Long): Boolean {
        val since = if (checkedAt > 0L) checkedAt else createdAt
        return since > 0L && now >= since && now - since > KIT_CHECK_EVERY_MS
    }

    /** Whole months (of 30 days) between [at] and [now], at least 12 once [kitCheckDue] holds. */
    fun months(at: Long, now: Long): Int = ((now - at).coerceAtLeast(0L) / (30 * DAY)).toInt()
}
