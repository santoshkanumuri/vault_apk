package com.privatevault.app.ui

import com.privatevault.app.FORGOT_PASSWORD_REQUEST_MS
import com.privatevault.app.canChangeMasterPassword
import com.privatevault.app.ForgotPasswordOption
import com.privatevault.app.ForgotPasswordRole
import com.privatevault.app.NotManagingDeviceException
import com.privatevault.app.forgotPasswordOption
import com.privatevault.app.forgotPasswordRequestStillWanted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Forgot it? Set a new one (SEC-3a): which choice is offered, for every session, lock state and sync role. */
class ForgotPasswordLogicTest {
    private val roles = listOf(null) + ForgotPasswordRole.values().toList()

    @Test
    fun lockedWithSessionUnlocksFirstWhateverTheRole() {
        roles.forEach { role ->
            assertEquals(ForgotPasswordOption.UNLOCK_WITH_BIOMETRIC, forgotPasswordOption(unlocked = false, biometricSession = true, role = role))
        }
    }

    @Test
    fun lockedWithoutSessionCannotRecover() {
        roles.forEach { role ->
            assertEquals(ForgotPasswordOption.CANNOT_RECOVER, forgotPasswordOption(unlocked = false, biometricSession = false, role = role))
        }
    }

    @Test
    fun unlockedWithSessionSetsANewPasswordAloneOrOnTheManagingDevice() {
        assertEquals(ForgotPasswordOption.SET_NEW_PASSWORD, forgotPasswordOption(true, true, ForgotPasswordRole.ALONE))
        assertEquals(ForgotPasswordOption.SET_NEW_PASSWORD, forgotPasswordOption(true, true, ForgotPasswordRole.MANAGING))
    }

    @Test
    fun aDeviceThatDoesNotManageTheGroupAlwaysPointsToTheManagingDevice() {
        assertEquals(ForgotPasswordOption.ASK_MANAGING_DEVICE, forgotPasswordOption(true, true, ForgotPasswordRole.NOT_MANAGING))
        assertEquals(ForgotPasswordOption.ASK_MANAGING_DEVICE, forgotPasswordOption(true, false, ForgotPasswordRole.NOT_MANAGING))
    }

    @Test
    fun aGroupThatCantTakeTheChangeYetWaits() {
        assertEquals(ForgotPasswordOption.WAIT, forgotPasswordOption(true, true, ForgotPasswordRole.WAITING))
        assertEquals(ForgotPasswordOption.WAIT, forgotPasswordOption(true, true, null))
    }

    @Test
    fun unlockedWithoutSessionNeverSetsAPassword() {
        listOf(null, ForgotPasswordRole.ALONE, ForgotPasswordRole.MANAGING, ForgotPasswordRole.WAITING).forEach { role ->
            assertEquals(ForgotPasswordOption.CANNOT_RECOVER, forgotPasswordOption(unlocked = true, biometricSession = false, role = role))
        }
    }

    @Test
    fun onlyAnOpenVaultWithASessionAloneOrManagingSetsAPassword() {
        for (unlocked in listOf(false, true)) for (session in listOf(false, true)) roles.forEach { role ->
            val option = forgotPasswordOption(unlocked, session, role)
            val allowed = unlocked && session && (role == ForgotPasswordRole.ALONE || role == ForgotPasswordRole.MANAGING)
            assertEquals("unlocked=$unlocked session=$session role=$role", allowed, option == ForgotPasswordOption.SET_NEW_PASSWORD)
        }
    }

    @Test
    fun theLockScreenRequestCountsOnlyForTheUnlockRightAfterIt() {
        val at = 5_000_000L
        assertFalse(forgotPasswordRequestStillWanted(0L, at))
        assertTrue(forgotPasswordRequestStillWanted(at, at))
        assertTrue(forgotPasswordRequestStillWanted(at, at + FORGOT_PASSWORD_REQUEST_MS))
        assertFalse(forgotPasswordRequestStillWanted(at, at + FORGOT_PASSWORD_REQUEST_MS + 1))
        // A clock that went back (a reboot resets elapsed realtime) never counts.
        assertFalse(forgotPasswordRequestStillWanted(at, at - 1))
    }

    @Test
    fun aDeviceThatDoesNotManageKeepsChangePasswordsMessage() {
        assertEquals("Change the master password on Pixel 9. This phone then asks for the new one.",
            NotManagingDeviceException("Pixel 9").message)
        assertEquals("Change the master password on your managing device. This phone then asks for the new one.",
            NotManagingDeviceException(null).message)
        // Change master password shows its own message for IllegalArgumentException (VaultViewModel.userMessage).
        val thrown: Throwable = NotManagingDeviceException(null)
        assertTrue(thrown is IllegalArgumentException)
    }

    @Test
    fun changeMasterPasswordIsOfferedOnTheManagingPhoneAndWhenUnpaired() {
        // Unpaired: always, whatever the check says.
        for (role in listOf(null) + ForgotPasswordRole.entries) assertTrue(canChangeMasterPassword(false, role))
        // Paired: the managing phone changes the shared password; the others switch to it.
        assertTrue(canChangeMasterPassword(true, ForgotPasswordRole.MANAGING))
        assertTrue("the group check found no other device", canChangeMasterPassword(true, ForgotPasswordRole.ALONE))
        assertFalse(canChangeMasterPassword(true, ForgotPasswordRole.NOT_MANAGING))
        assertFalse(canChangeMasterPassword(true, ForgotPasswordRole.WAITING))
        assertFalse("nothing is offered until the check answers", canChangeMasterPassword(true, null))
    }
}
