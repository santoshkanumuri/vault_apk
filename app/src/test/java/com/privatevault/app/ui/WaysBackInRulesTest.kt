package com.privatevault.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ways back in (CARE-1); Windows `waysBackIn.test.mjs` checks the same cases. */
class WaysBackInRulesTest {
    private val day = 86_400_000L
    private val now = 1_790_000_000_000L

    /** The fingerprint row says what Forgot it? would do, never more ([forgotPasswordOption]). */
    @Test fun theForgotRowFollowsTheForgotItRule() {
        fun route(biometric: Boolean, role: ForgotPasswordRole) = WaysBackInRules.forgotRoute(ForgotPasswordCheck(biometric, role))
        assertEquals(WaysBackInRules.ForgotRoute.CHECKING, WaysBackInRules.forgotRoute(null))
        assertEquals(WaysBackInRules.ForgotRoute.THIS_DEVICE, route(true, ForgotPasswordRole.ALONE))
        assertEquals(WaysBackInRules.ForgotRoute.ALL_DEVICES, route(true, ForgotPasswordRole.MANAGING))
        // No session: Forgot it? can't set a new one, whatever the role, except that the managing device can.
        assertEquals(WaysBackInRules.ForgotRoute.NOT_NOW, route(false, ForgotPasswordRole.ALONE))
        assertEquals(WaysBackInRules.ForgotRoute.NOT_NOW, route(false, ForgotPasswordRole.MANAGING))
        assertEquals(WaysBackInRules.ForgotRoute.MANAGING_DEVICE, route(false, ForgotPasswordRole.NOT_MANAGING))
        assertEquals(WaysBackInRules.ForgotRoute.MANAGING_DEVICE, route(true, ForgotPasswordRole.NOT_MANAGING))
        assertEquals(WaysBackInRules.ForgotRoute.WAITING, route(true, ForgotPasswordRole.WAITING))
        assertEquals(WaysBackInRules.ForgotRoute.NOT_NOW, route(false, ForgotPasswordRole.WAITING))
        // Every route that offers fingerprint here is exactly the one where Forgot it? offers Set new password.
        for (biometric in listOf(true, false)) for (role in ForgotPasswordRole.entries) {
            val offers = forgotPasswordOption(true, biometric, role) == ForgotPasswordOption.SET_NEW_PASSWORD
            val shown = route(biometric, role) in setOf(WaysBackInRules.ForgotRoute.THIS_DEVICE, WaysBackInRules.ForgotRoute.ALL_DEVICES)
            assertEquals("$biometric $role", offers, shown)
        }
    }

    @Test fun theDriveRowKeepsWarningsAndIsNeutralWhenOff() {
        assertEquals(WaysBackInRules.DriveRow.OFF, WaysBackInRules.driveRow(false, now, warning = false, needsSignIn = false))
        assertEquals(WaysBackInRules.DriveRow.OFF, WaysBackInRules.driveRow(false, 0, warning = true, needsSignIn = true))
        assertEquals(WaysBackInRules.DriveRow.NO_BACKUP_YET, WaysBackInRules.driveRow(true, 0, warning = false, needsSignIn = false))
        assertEquals(WaysBackInRules.DriveRow.BACKED_UP, WaysBackInRules.driveRow(true, now, warning = false, needsSignIn = false))
        assertEquals(WaysBackInRules.DriveRow.NEEDS_ATTENTION, WaysBackInRules.driveRow(true, now, warning = true, needsSignIn = false))
        assertEquals(WaysBackInRules.DriveRow.NEEDS_ATTENTION, WaysBackInRules.driveRow(true, now, warning = false, needsSignIn = true))
    }

    @Test fun theKitCheckLineComesAfterAYearOnly() {
        assertFalse(WaysBackInRules.kitCheckDue(now - 100 * day, 0L, now))
        assertTrue(WaysBackInRules.kitCheckDue(now - 400 * day, 0L, now))
        assertFalse(WaysBackInRules.kitCheckDue(now - 400 * day, now - 30 * day, now))
        assertTrue(WaysBackInRules.kitCheckDue(now - 900 * day, now - 420 * day, now))
        assertFalse(WaysBackInRules.kitCheckDue(0L, 0L, now))
        // A clock that moved backwards suggests nothing.
        assertFalse(WaysBackInRules.kitCheckDue(now + day, 0L, now))
        assertEquals(14, WaysBackInRules.months(now - 425 * day, now))
        assertEquals(12, WaysBackInRules.months(now - 366 * day, now))
    }
}
