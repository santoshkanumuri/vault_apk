package com.privatevault.app

/**
 * Forgot it? Set a new one (security review SEC-3a): which choice the lock screen and the new password dialog offer.
 * Pure, so JVM tests cover it.
 *
 * A new master password without the current one needs a fresh strong fingerprint or face check that opens this
 * phone's fingerprint session ([com.privatevault.app.security.BiometricGate]). While devices share the vault, the
 * rules of Change master password apply ([VaultViewModel.changePassword]): only the managing device sets the
 * group's password, and only when nothing holds the change back.
 */

/** This phone's place in its sync group, as Change master password sees it. */
internal enum class ForgotPasswordRole {
    /** The vault isn't shared: only this phone changes. */
    ALONE,
    /** This phone manages the group: the other devices switch to the new password. */
    MANAGING,
    /** Another device manages the group: only it sets the shared password. */
    NOT_MANAGING,
    /** The group's state is unknown or a change must wait (sync first, a managing-role transfer, an older device). */
    WAITING,
}

internal enum class ForgotPasswordOption {
    /** Locked, with a fingerprint or face session: unlock with it first, then set a new password. */
    UNLOCK_WITH_BIOMETRIC,
    /** Unlocked, with a fingerprint or face session: a fresh check, then the new password. */
    SET_NEW_PASSWORD,
    /** A paired device that doesn't manage the group: the managing device sets the new password. */
    ASK_MANAGING_DEVICE,
    /** The group can't take a new password yet; the reason is shown. */
    WAIT,
    /** No fingerprint or face session: the master password can't be recovered or replaced here. */
    CANNOT_RECOVER,
}

/**
 * [biometricSession] is true only while this phone's fingerprint or face session is valid and a strong biometric
 * can be used. [role] is null while it isn't known, as on the lock screen, where the vault is still closed.
 */
internal fun forgotPasswordOption(unlocked: Boolean, biometricSession: Boolean, role: ForgotPasswordRole?): ForgotPasswordOption = when {
    !unlocked -> if (biometricSession) ForgotPasswordOption.UNLOCK_WITH_BIOMETRIC else ForgotPasswordOption.CANNOT_RECOVER
    // Even with a session, a device that doesn't manage the group never sets the shared password.
    role == ForgotPasswordRole.NOT_MANAGING -> ForgotPasswordOption.ASK_MANAGING_DEVICE
    !biometricSession -> ForgotPasswordOption.CANNOT_RECOVER
    role == ForgotPasswordRole.ALONE || role == ForgotPasswordRole.MANAGING -> ForgotPasswordOption.SET_NEW_PASSWORD
    else -> ForgotPasswordOption.WAIT
}

/**
 * Whether Settings > Security offers Change master password ([VaultViewModel.changePassword] applies the same rules).
 * Unpaired, always. Paired, only the managing device changes the group's shared password, and the other devices
 * switch to it; [role] is null while the check runs, and nothing is offered until it answers.
 */
internal fun canChangeMasterPassword(paired: Boolean, role: ForgotPasswordRole?): Boolean =
    !paired || role == ForgotPasswordRole.MANAGING || role == ForgotPasswordRole.ALONE

/** How long the lock screen's Forgot it? waits for the fingerprint or face unlock it asked for. */
internal const val FORGOT_PASSWORD_REQUEST_MS = 120_000L

/**
 * True when the lock screen's Forgot it? ([requestedAt], elapsed realtime; 0 when none) asked for the unlock that
 * just happened at [now]. A later or unrelated unlock doesn't open the new password dialog.
 */
internal fun forgotPasswordRequestStillWanted(requestedAt: Long, now: Long): Boolean =
    requestedAt > 0L && now >= requestedAt && now - requestedAt <= FORGOT_PASSWORD_REQUEST_MS

/** What the unlocked phone found for Forgot it? ([VaultViewModel.forgotPasswordCheck]). */
internal data class ForgotPasswordCheck(
    val biometricSession: Boolean,
    val role: ForgotPasswordRole,
    /** The managing device's name for [ForgotPasswordRole.NOT_MANAGING], or why a change waits for [ForgotPasswordRole.WAITING]. */
    val detail: String? = null,
)

/**
 * Change master password on a paired device that doesn't manage the group. The message is the one that action has
 * always shown; Forgot it? reads [managerName] to say the same in its own words.
 */
internal class NotManagingDeviceException(val managerName: String?) : IllegalArgumentException(
    "Change the master password on ${managerName ?: "your managing device"}. This phone then asks for the new one.")
