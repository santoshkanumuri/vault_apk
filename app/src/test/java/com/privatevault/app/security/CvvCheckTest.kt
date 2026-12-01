package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.InvalidAlgorithmParameterException
import java.security.InvalidKeyException
import java.security.KeyStoreException
import java.security.UnrecoverableKeyException

class CvvCheckTest {
    /** Stands in for android.security.keystore.KeyPermanentlyInvalidatedException, which extends InvalidKeyException. */
    private class PermanentlyInvalidated : InvalidKeyException("Key permanently invalidated")

    @Test fun aStrongBiometricIsUsedWheneverItsKeyIsReady() {
        listOf(29, 30, 34, 36).forEach { sdk ->
            assertEquals(CvvCheck.STRONG_BIOMETRIC, cvvCheck(strongEnrolled = true, strongKeyReady = true, screenLockSet = true, sdkInt = sdk))
        }
    }

    @Test fun aNewFingerprintReplacesTheKeyAndStillAsksForTheCheck() {
        // Enrolling invalidates the key: Cipher.init throws, the key is replaced, and the result is a check, never a skip.
        assertTrue(gateKeyNeedsNewKey(PermanentlyInvalidated()))
        assertEquals(CvvCheck.STRONG_BIOMETRIC, cvvCheck(strongEnrolled = true, strongKeyReady = true, screenLockSet = true, sdkInt = 34))
    }

    @Test fun aKeyThatWontLoadIsReplacedToo() {
        assertTrue(gateKeyNeedsNewKey(UnrecoverableKeyException("Failed to obtain information about key")))
        assertTrue(gateKeyNeedsNewKey(InvalidKeyException("Keystore operation failed")))
    }

    @Test fun failuresANewKeyCantFixAreNotRetried() {
        // No biometric enrolled, or no screen lock, when a key is made.
        assertFalse(gateKeyNeedsNewKey(InvalidAlgorithmParameterException("At least one biometric must be enrolled")))
        assertFalse(gateKeyNeedsNewKey(IllegalStateException("Secure lock screen must be enabled")))
        assertFalse(gateKeyNeedsNewKey(KeyStoreException("Keystore not initialized")))
    }

    @Test fun withoutAStrongBiometricTheScreenLockConfirmsOnAndroid11AndLater() {
        listOf(30, 33, 36).forEach { sdk ->
            assertEquals(CvvCheck.SCREEN_LOCK, cvvCheck(strongEnrolled = false, strongKeyReady = false, screenLockSet = true, sdkInt = sdk))
        }
    }

    @Test fun aStrongKeyThatCantBeMadeFallsBackToTheScreenLock() {
        assertEquals(CvvCheck.SCREEN_LOCK, cvvCheck(strongEnrolled = true, strongKeyReady = false, screenLockSet = true, sdkInt = 31))
        assertEquals(CvvCheck.TRY_AGAIN, cvvCheck(strongEnrolled = true, strongKeyReady = false, screenLockSet = true, sdkInt = 29))
    }

    @Test fun android10WithoutAStrongBiometricKeepsTheCvvHidden() {
        assertEquals(CvvCheck.SET_UP_FINGERPRINT, cvvCheck(strongEnrolled = false, strongKeyReady = false, screenLockSet = true, sdkInt = 29))
    }

    @Test fun withoutAScreenLockNothingCanConfirm() {
        listOf(29, 30, 36).forEach { sdk ->
            assertEquals(CvvCheck.SET_UP_SCREEN_LOCK, cvvCheck(strongEnrolled = false, strongKeyReady = false, screenLockSet = false, sdkInt = sdk))
        }
    }

    @Test fun aKeyIsNeverReadyWithoutAnEnrolledBiometric() {
        // A leftover key doesn't count when Android reports no strong biometric.
        assertEquals(CvvCheck.SCREEN_LOCK, cvvCheck(strongEnrolled = false, strongKeyReady = true, screenLockSet = true, sdkInt = 30))
    }
}
