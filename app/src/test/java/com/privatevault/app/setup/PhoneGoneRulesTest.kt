package com.privatevault.app.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** SYNC-2 part 3: where "My old phone is gone" leads, and when the reconnect card shows after a restore. */
class PhoneGoneRulesTest {
    @Test fun eachAnswerLeadsToThePathThatKeepsTheMost() {
        assertEquals(PhoneGoneNext.JOIN, PhoneGoneRules.next(PhoneGoneSurvivor.PHONE_OR_TABLET))
        assertEquals(PhoneGoneNext.NEW_VAULT_FOR_PC, PhoneGoneRules.next(PhoneGoneSurvivor.PC_ONLY))
        assertEquals(PhoneGoneNext.RESTORE, PhoneGoneRules.next(PhoneGoneSurvivor.NOTHING))
        assertEquals("every answer has its own path", PhoneGoneSurvivor.entries.size,
            PhoneGoneSurvivor.entries.map(PhoneGoneRules::next).toSet().size)
    }

    @Test fun theReconnectCardShowsAfterARestoreUntilADevicePairs() {
        assertTrue(PhoneGoneRules.showReconnect(restorePending = true, pairedDevices = 0))
        assertFalse(PhoneGoneRules.showReconnect(restorePending = true, pairedDevices = 1))
        assertFalse("dismissed, or no restore", PhoneGoneRules.showReconnect(restorePending = false, pairedDevices = 0))
    }
}
