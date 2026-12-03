package com.privatevault.app.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FinishSetupRulesTest {
    /** A new user on Android 14 or newer: nothing set up yet, no backup. */
    private val fresh = FinishSetupFacts(sdk = 34, autofillOn = false, passkeysOn = false, biometric = BiometricReadiness.READY,
        masterPasswordEveryUnlock = false, fingerprintOn = false, tileAdded = false, backupProtected = false,
        backupNudgeDismissed = false)
    private val allDone = fresh.copy(autofillOn = true, passkeysOn = true, fingerprintOn = true, tileAdded = true, backupProtected = true)
    private val saved = FinishSetupSaved()

    private fun steps(facts: FinishSetupFacts) = FinishSetupRules.rows(facts).map { it.step }
    private fun action(facts: FinishSetupFacts, step: FinishSetupStep) = FinishSetupRules.rows(facts).single { it.step == step }.action

    @Test fun aNewUserOnAndroid14SeesAllFiveStepsInOrderNoneDone() {
        val rows = FinishSetupRules.rows(fresh)
        assertEquals(listOf(FinishSetupStep.AUTOFILL, FinishSetupStep.PASSKEYS, FinishSetupStep.FINGERPRINT,
            FinishSetupStep.QUICK_COPY_TILE, FinishSetupStep.BACKUP), rows.map { it.step })
        assertTrue(rows.none { it.done })
        assertEquals(listOf(FinishSetupAction.OPEN_AUTOFILL_SETTINGS, FinishSetupAction.OPEN_PASSKEY_SETTINGS,
            FinishSetupAction.TURN_ON_FINGERPRINT, FinishSetupAction.ADD_TILE, FinishSetupAction.OPEN_BACKUP_SETTINGS), rows.map { it.action })
    }

    @Test fun eachStepIsDoneByItsOwnFact() {
        val facts = fresh.copy(autofillOn = true, tileAdded = true)
        val done = FinishSetupRules.rows(facts).filter { it.done }.map { it.step }
        assertEquals(listOf(FinishSetupStep.AUTOFILL, FinishSetupStep.QUICK_COPY_TILE), done)
        assertTrue(FinishSetupRules.rows(fresh.copy(backupProtected = true)).single { it.step == FinishSetupStep.BACKUP }.done)
        assertTrue(FinishSetupRules.rows(fresh.copy(passkeysOn = true)).single { it.step == FinishSetupStep.PASSKEYS }.done)
    }

    @Test fun passkeysShowOnlyFromAndroid14AndWhenAndroidAnswers() {
        assertFalse(FinishSetupStep.PASSKEYS in steps(fresh.copy(sdk = 33)))
        assertFalse(FinishSetupStep.PASSKEYS in steps(fresh.copy(sdk = 29, passkeysOn = null)))
        assertFalse(FinishSetupStep.PASSKEYS in steps(fresh.copy(passkeysOn = null)))
        assertTrue(FinishSetupStep.PASSKEYS in steps(fresh.copy(sdk = 36)))
    }

    @Test fun theTileIsRequestedFromAndroid13AndExplainedBefore() {
        assertEquals(FinishSetupAction.ADD_TILE, action(fresh.copy(sdk = 33), FinishSetupStep.QUICK_COPY_TILE))
        assertEquals(FinishSetupAction.SHOW_TILE_STEPS, action(fresh.copy(sdk = 32), FinishSetupStep.QUICK_COPY_TILE))
        assertEquals(FinishSetupAction.SHOW_TILE_STEPS, action(fresh.copy(sdk = 29), FinishSetupStep.QUICK_COPY_TILE))
    }

    @Test fun fingerprintStepFollowsThePhoneAndTheMasterPasswordChoice() {
        // No usable sensor: nothing to set up.
        assertFalse(FinishSetupStep.FINGERPRINT in steps(fresh.copy(biometric = BiometricReadiness.UNAVAILABLE)))
        // "Every unlock" was chosen in Security: fingerprint unlock is off on purpose.
        assertFalse(FinishSetupStep.FINGERPRINT in steps(fresh.copy(masterPasswordEveryUnlock = true)))
        // A sensor without a fingerprint: add one first.
        val enroll = FinishSetupRules.rows(fresh.copy(biometric = BiometricReadiness.NOT_ENROLLED, fingerprintOn = true))
            .single { it.step == FinishSetupStep.FINGERPRINT }
        assertEquals(FinishSetupAction.ADD_FINGERPRINT, enroll.action)
        assertFalse("A session can't count while no fingerprint is enrolled", enroll.done)
        assertTrue(FinishSetupRules.rows(fresh.copy(fingerprintOn = true)).single { it.step == FinishSetupStep.FINGERPRINT }.done)
    }

    @Test fun nothingShowsUntilFactsAndSavedStateAreRead() {
        for (view in listOf(FinishSetupRules.view(null, saved), FinishSetupRules.view(fresh, null), FinishSetupRules.view(null, null))) {
            assertFalse(view.cardVisible)
            assertFalse("The separate nudge waits too, so it never flashes before the card", view.separateBackupNudgeAllowed)
            assertFalse(view.nowComplete)
        }
    }

    @Test fun theCardShowsWhileAStepIsLeft() {
        val view = FinishSetupRules.view(fresh, saved)
        assertTrue(view.cardVisible)
        assertEquals(5, view.rows.size)
        assertFalse(view.nowComplete)
        assertTrue(FinishSetupRules.view(allDone.copy(tileAdded = false), saved).cardVisible)
    }

    @Test fun allDoneHidesTheCardAndAsksToRememberIt() {
        val view = FinishSetupRules.view(allDone, saved)
        assertFalse(view.cardVisible)
        assertTrue(view.nowComplete)
        assertTrue(view.separateBackupNudgeAllowed)
    }

    @Test fun aDismissedOrCompletedCardNeverShowsAgain() {
        for (state in listOf(FinishSetupSaved(dismissed = true), FinishSetupSaved(completed = true))) {
            val view = FinishSetupRules.view(fresh, state)
            assertFalse(view.cardVisible)
            assertFalse(view.nowComplete)
            assertTrue("Once the card is gone, the nudge follows its own rule", view.separateBackupNudgeAllowed)
            assertTrue(FinishSetupRules.view(null, state).separateBackupNudgeAllowed)
        }
    }

    @Test fun theBackupStepAndTheSeparateNudgeNeverShowTogether() {
        val view = FinishSetupRules.view(fresh, saved)
        assertTrue(view.rows.any { it.step == FinishSetupStep.BACKUP })
        assertFalse(view.separateBackupNudgeAllowed)
        // Still the same nudge while it shows as done on the card.
        assertFalse(FinishSetupRules.view(fresh.copy(backupProtected = true), saved).separateBackupNudgeAllowed)
    }

    @Test fun aDismissedNudgeKeepsTheBackupStepOffTheCard() {
        val view = FinishSetupRules.view(fresh.copy(backupNudgeDismissed = true), saved)
        assertTrue(view.cardVisible)
        assertFalse(view.rows.any { it.step == FinishSetupStep.BACKUP })
        // Its own rule keeps the dismissed nudge away; nothing here brings it back.
        assertTrue(view.separateBackupNudgeAllowed)
        assertFalse(FinishSetupRules.dismissEndsBackupNudge(view))
        // With the backup step gone, the other steps alone decide completion.
        assertTrue(FinishSetupRules.view(allDone.copy(backupProtected = false, backupNudgeDismissed = true), saved).nowComplete)
    }

    @Test fun dismissingTheCardEndsTheNudgeOnlyWhileItAskedForABackup() {
        assertTrue(FinishSetupRules.dismissEndsBackupNudge(FinishSetupRules.view(fresh, saved)))
        assertFalse(FinishSetupRules.dismissEndsBackupNudge(FinishSetupRules.view(fresh.copy(backupProtected = true), saved)))
        assertFalse(FinishSetupRules.dismissEndsBackupNudge(FinishSetupRules.view(fresh, FinishSetupSaved(dismissed = true))))
        assertFalse(FinishSetupRules.dismissEndsBackupNudge(FinishSetupRules.view(null, saved)))
    }

    @Test fun android10WithoutPasskeysOrFingerprintStillOffersTheOtherSteps() {
        val facts = fresh.copy(sdk = 29, passkeysOn = null, biometric = BiometricReadiness.UNAVAILABLE)
        assertEquals(listOf(FinishSetupStep.AUTOFILL, FinishSetupStep.QUICK_COPY_TILE, FinishSetupStep.BACKUP), steps(facts))
        assertTrue(FinishSetupRules.view(facts.copy(autofillOn = true, tileAdded = true, backupProtected = true), saved).nowComplete)
    }
}
