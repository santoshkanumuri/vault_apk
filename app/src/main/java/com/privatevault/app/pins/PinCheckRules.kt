package com.privatevault.app.pins

import com.privatevault.app.security.gateKeyNeedsNewKey

/*
 * Which check a PIN asks for, and what a passed check is good for. Every time a PIN is shown or copied it is asked again:
 * unlocking the vault doesn't count, nor does a check for a card's security code, and the phone's screen lock is never
 * accepted (whoever took an unlocked phone may know it). Plain Kotlin, so it is tested without a phone.
 */

/** What a PIN asks for. There is no "no check", and no screen lock. */
internal enum class PinCheck { FINGERPRINT_OR_FACE, MASTER_PASSWORD }

/** The state of the key behind the fingerprint check ([PinKey]). */
internal enum class PinKeyState {
    READY,
    /** Never made on this phone: the master password makes it. */
    MISSING,
    /** A fingerprint or face was added or removed since the key was made. */
    CHANGED,
    /** The phone's secure hardware didn't answer. */
    UNAVAILABLE,
}

/** Why the master password is asked for, said in its dialog. */
internal enum class PinPasswordReason { NO_BIOMETRIC, FIRST_TIME, BIOMETRICS_CHANGED, NOT_READ, CHOSEN }

internal object PinCheckRules {
    /** A passed check opens its one PIN within this time. */
    const val PROOF_MILLIS = 20_000L

    /** Wrong master passwords in a row in this check before the vault locks. */
    const val WRONG_PASSWORDS = 5

    /** A Class 3 fingerprint or face with a ready key; otherwise the master password, also when the person chose it. */
    fun check(strongBiometric: Boolean, key: PinKeyState, choosesPassword: Boolean = false): PinCheck =
        if (strongBiometric && key == PinKeyState.READY && !choosesPassword) PinCheck.FINGERPRINT_OR_FACE else PinCheck.MASTER_PASSWORD

    fun passwordReason(strongBiometric: Boolean, key: PinKeyState): PinPasswordReason = when {
        !strongBiometric -> PinPasswordReason.NO_BIOMETRIC
        key == PinKeyState.MISSING -> PinPasswordReason.FIRST_TIME
        key == PinKeyState.CHANGED -> PinPasswordReason.BIOMETRICS_CHANGED
        key == PinKeyState.UNAVAILABLE -> PinPasswordReason.NOT_READ
        else -> PinPasswordReason.CHOSEN
    }

    /**
     * Whether a right master password makes a new key: only then, so a finger added by someone who knows the screen
     * lock opens nothing by itself. After an unlock ([inPinCheck] false) that is only the first key ever. Once the
     * fingerprints or faces changed, only the PIN check makes a new one, because its dialog says what happened.
     */
    fun makesKey(strongBiometric: Boolean, key: PinKeyState, inPinCheck: Boolean): Boolean =
        strongBiometric && (key == PinKeyState.MISSING || inPinCheck && key != PinKeyState.READY)

    /** No key on this phone. When one was made before, Android dropped it with the fingerprints or the screen lock. */
    fun withoutKey(madeBefore: Boolean): PinKeyState = if (madeBefore) PinKeyState.CHANGED else PinKeyState.MISSING

    /** Why the fingerprint or face that is set up can't show PINs yet, asked once a new PIN is saved; null when it can. */
    fun waitsForPassword(strongBiometric: Boolean, key: PinKeyState): PinPasswordReason? =
        if (strongBiometric && (key == PinKeyState.MISSING || key == PinKeyState.CHANGED)) passwordReason(true, key) else null

    /** What a key that failed to load or start means. */
    fun stateAfter(failure: Throwable): PinKeyState = if (gateKeyNeedsNewKey(failure)) PinKeyState.CHANGED else PinKeyState.UNAVAILABLE

    /** Whether a check passed for [checkedId] at [madeAt] opens [pinId] at [now] (times since boot). */
    fun opens(checkedId: String, madeAt: Long, pinId: String, now: Long): Boolean =
        checkedId == pinId && now >= madeAt && now - madeAt < PROOF_MILLIS

    /** Counts wrong master passwords in a row. A right one starts it over. */
    class Misses {
        private var count = 0

        /** A wrong password: how many more tries there are. None: the vault locks now, and the count starts over. */
        @Synchronized fun wrong(): Int {
            count++
            val left = WRONG_PASSWORDS - count
            if (left <= 0) count = 0
            return left.coerceAtLeast(0)
        }

        @Synchronized fun right() { count = 0 }
    }
}
