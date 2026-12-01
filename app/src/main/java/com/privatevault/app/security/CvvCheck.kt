package com.privatevault.app.security

import java.security.InvalidKeyException
import java.security.UnrecoverableKeyException

/** How Nuvori confirms it's you before it shows or copies a CVV (card review CARD-1). Never "no check". */
internal enum class CvvCheck {
    /** A fresh Class 3 fingerprint or face, proven by the gate key (security review L-08). */
    STRONG_BIOMETRIC,
    /** No usable fingerprint or face: the screen lock PIN, pattern or password, proven by its own key (Android 11+). */
    SCREEN_LOCK,
    /** No screen lock, so Android can't confirm anyone: the CVV stays hidden until one is set up. */
    SET_UP_SCREEN_LOCK,
    /** Android 10 can't prove a screen lock check to a key: the CVV stays hidden until fingerprint or face unlock is set up. */
    SET_UP_FINGERPRINT,
    /** A fingerprint is set up but its key couldn't be made on Android 10. */
    TRY_AGAIN,
}

/**
 * Picks the check. [strongEnrolled]: Android reports a Class 3 fingerprint or face. [strongKeyReady]: the gate key for
 * it is ready, after replacing a key that a new enrollment invalidated. [screenLockSet]: the phone has a PIN, pattern
 * or password. A phone with a strong biometric always uses it, so the per-use strong biometric of L-08 stays.
 */
internal fun cvvCheck(strongEnrolled: Boolean, strongKeyReady: Boolean, screenLockSet: Boolean, sdkInt: Int): CvvCheck = when {
    strongEnrolled && strongKeyReady -> CvvCheck.STRONG_BIOMETRIC
    !screenLockSet -> CvvCheck.SET_UP_SCREEN_LOCK
    sdkInt >= 30 -> CvvCheck.SCREEN_LOCK
    strongEnrolled -> CvvCheck.TRY_AGAIN
    else -> CvvCheck.SET_UP_FINGERPRINT
}

/**
 * Whether the gate key that failed to load or start must be replaced. Enrolling a fingerprint or face makes Android
 * invalidate it for good (KeyPermanentlyInvalidatedException, an InvalidKeyException); some phones instead fail to
 * load it (UnrecoverableKeyException). The key encrypts nothing kept, so a new one loses nothing, and it still needs
 * a fresh check. Other failures, such as no biometric enrolled when a key is made, aren't fixed by a new key.
 */
internal fun gateKeyNeedsNewKey(failure: Throwable): Boolean =
    failure is InvalidKeyException || failure is UnrecoverableKeyException

/**
 * Starts the gate with the saved key ([load], [start]), or with a new one ([generate]) when there is none or the
 * saved one must be replaced ([gateKeyNeedsNewKey]; [delete] removes it first). A new key that fails is not retried.
 * Pure, so the replacement can be tested without Keystore.
 */
internal fun <K : Any, C> startGateKey(load: () -> K?, start: (K) -> C, delete: () -> Unit, generate: () -> K): C {
    try {
        val saved = load()
        if (saved != null) return start(saved)
    } catch (failure: Exception) {
        if (!gateKeyNeedsNewKey(failure)) throw failure
        delete()
    }
    return start(generate())
}
