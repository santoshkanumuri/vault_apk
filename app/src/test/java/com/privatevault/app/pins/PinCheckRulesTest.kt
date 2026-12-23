package com.privatevault.app.pins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.InvalidKeyException
import java.security.ProviderException
import java.security.UnrecoverableKeyException

/** The check in front of a PIN: which one, what makes its key, and what a passed one opens. */
class PinCheckRulesTest {
    @Test fun onlyAReadyKeyAndAStrongFingerprintSpareTheMasterPassword() {
        PinKeyState.entries.forEach { key ->
            listOf(true, false).forEach { strong ->
                listOf(true, false).forEach { chosen ->
                    val expected = if (strong && key == PinKeyState.READY && !chosen) PinCheck.FINGERPRINT_OR_FACE else PinCheck.MASTER_PASSWORD
                    assertEquals("$key $strong $chosen", expected, PinCheckRules.check(strong, key, chosen))
                }
            }
        }
        // There is no third way: not the screen lock, and not "no check".
        assertEquals(2, PinCheck.entries.size)
    }

    @Test fun thePasswordDialogSaysWhy() {
        assertEquals(PinPasswordReason.NO_BIOMETRIC, PinCheckRules.passwordReason(false, PinKeyState.READY))
        assertEquals(PinPasswordReason.FIRST_TIME, PinCheckRules.passwordReason(true, PinKeyState.MISSING))
        assertEquals(PinPasswordReason.BIOMETRICS_CHANGED, PinCheckRules.passwordReason(true, PinKeyState.CHANGED))
        assertEquals(PinPasswordReason.NOT_READ, PinCheckRules.passwordReason(true, PinKeyState.UNAVAILABLE))
        assertEquals(PinPasswordReason.CHOSEN, PinCheckRules.passwordReason(true, PinKeyState.READY))
    }

    @Test fun anAddedFingerprintAsksForTheMasterPasswordFirst() {
        // Android reports the change when the key is loaded or started; both need the master password, then a new key.
        listOf(InvalidKeyException("invalidated"), UnrecoverableKeyException("gone")).forEach {
            val state = PinCheckRules.stateAfter(it)
            assertEquals(PinKeyState.CHANGED, state)
            assertEquals(PinCheck.MASTER_PASSWORD, PinCheckRules.check(true, state))
            assertTrue(PinCheckRules.makesKey(true, state, inPinCheck = true))
            // An unlock with the master password doesn't make it silently: the PIN check says why it asks.
            assertFalse(PinCheckRules.makesKey(true, state, inPinCheck = false))
        }
        assertEquals(PinKeyState.UNAVAILABLE, PinCheckRules.stateAfter(ProviderException("busy")))
        // A good key isn't replaced, and without a strong fingerprint there is nothing to make.
        listOf(true, false).forEach { inPinCheck ->
            assertFalse(PinCheckRules.makesKey(true, PinKeyState.READY, inPinCheck))
            PinKeyState.entries.forEach { assertFalse(PinCheckRules.makesKey(false, it, inPinCheck)) }
        }
        // The first key ever may be made by an unlock. A key that is gone was dropped with the fingerprints.
        assertEquals(PinKeyState.MISSING, PinCheckRules.withoutKey(madeBefore = false))
        assertTrue(PinCheckRules.makesKey(true, PinKeyState.MISSING, inPinCheck = false))
        assertEquals(PinKeyState.CHANGED, PinCheckRules.withoutKey(madeBefore = true))
    }

    @Test fun savingAPinAsksForThePasswordOnlyWhenTheFingerprintIsNotReady() {
        assertEquals(PinPasswordReason.FIRST_TIME, PinCheckRules.waitsForPassword(true, PinKeyState.MISSING))
        assertEquals(PinPasswordReason.BIOMETRICS_CHANGED, PinCheckRules.waitsForPassword(true, PinKeyState.CHANGED))
        assertEquals(null, PinCheckRules.waitsForPassword(true, PinKeyState.READY))
        assertEquals(null, PinCheckRules.waitsForPassword(true, PinKeyState.UNAVAILABLE))
        PinKeyState.entries.forEach { assertEquals(null, PinCheckRules.waitsForPassword(false, it)) }
    }

    @Test fun aPassedCheckOpensItsOwnPinForTwentySeconds() {
        assertTrue(PinCheckRules.opens("a", 1_000L, "a", 1_000L))
        assertTrue(PinCheckRules.opens("a", 1_000L, "a", 20_999L))
        assertFalse(PinCheckRules.opens("a", 1_000L, "a", 21_000L))
        assertFalse(PinCheckRules.opens("a", 1_000L, "b", 1_000L))
        assertFalse(PinCheckRules.opens("a", 1_000L, "a", 999L))
    }

    @Test fun fiveWrongPasswordsInARowLock() {
        val misses = PinCheckRules.Misses()
        assertEquals(listOf(4, 3, 2, 1, 0), List(5) { misses.wrong() })
        // It starts over after the lock, and after a right password.
        assertEquals(listOf(4, 3, 2, 1), List(4) { misses.wrong() })
        misses.right()
        assertEquals(listOf(4, 3, 2, 1, 0), List(5) { misses.wrong() })
    }
}
