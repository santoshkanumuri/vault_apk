package com.privatevault.app.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OldPasswordBackupHoldTest {
    private val day = 24L * 60 * 60 * 1000
    private val changedAt = 1_800_000_000_000L
    private val until = changedAt + OldPasswordBackupHold.DURATION

    @Test
    fun theHoldLastsThirtyDays() {
        assertEquals(30 * day, OldPasswordBackupHold.DURATION)
        assertEquals(OldPasswordBackupHold.Hold(changedAt, until), OldPasswordBackupHold.after(changedAt, 0L, 0L))
    }

    @Test
    fun theNewestBackupFromBeforeTheChangeIsHeldUntilTheEnd() {
        val own = listOf("old-1" to changedAt - 2 * day, "old-2" to changedAt - day, "new-1" to changedAt + day)
        assertEquals("old-2", OldPasswordBackupHold.held(own, changedAt, until, changedAt + day))
        assertEquals("old-2", OldPasswordBackupHold.held(own, changedAt, until, until - 1))
        assertNull(OldPasswordBackupHold.held(own, changedAt, until, until))
        assertNull(OldPasswordBackupHold.held(own, changedAt, until, until + 365 * day))
    }

    @Test
    fun aClockSetBackStillHoldsIt() {
        val own = listOf("old" to changedAt - day)
        assertEquals("old", OldPasswordBackupHold.held(own, changedAt, until, changedAt - 10 * day))
    }

    @Test
    fun nothingIsHeldWithoutAHoldOrAnOlderBackup() {
        assertNull(OldPasswordBackupHold.held(listOf("old" to changedAt - day), 0L, 0L, changedAt))
        assertNull(OldPasswordBackupHold.held(listOf("new" to changedAt, "newer" to changedAt + day), changedAt, until, changedAt + day))
        assertNull(OldPasswordBackupHold.held(emptyList(), changedAt, until, changedAt))
    }

    @Test
    fun backupsMadeAtTheSameTimeAreHeldInTheSameOrderAsTheBackupList() {
        val own = listOf("b" to changedAt - day, "a" to changedAt - day)
        assertEquals("a", OldPasswordBackupHold.held(own, changedAt, until, changedAt))
    }

    @Test
    fun aSecondChangeKeepsTheFirstBackupAndRunsThirtyDaysFromItself() {
        val first = OldPasswordBackupHold.after(changedAt, 0L, 0L)
        val second = OldPasswordBackupHold.after(changedAt + 10 * day, first.before, first.until)
        assertEquals(OldPasswordBackupHold.Hold(changedAt, changedAt + 40 * day), second)
        // The backup made with the password set in between isn't the one held.
        val own = listOf("first-password" to changedAt - day, "between" to changedAt + 5 * day)
        assertEquals("first-password", OldPasswordBackupHold.held(own, second.before, second.until, changedAt + 35 * day))
    }

    @Test
    fun aChangeAfterTheHoldEndedStartsANewOne() {
        val first = OldPasswordBackupHold.after(changedAt, 0L, 0L)
        val later = changedAt + 60 * day
        assertEquals(OldPasswordBackupHold.Hold(later, later + 30 * day), OldPasswordBackupHold.after(later, first.before, first.until))
    }

    @Test
    fun aClockSetBackNeitherShortensTheHoldNorMovesItToANewerBackup() {
        val first = OldPasswordBackupHold.after(changedAt, 0L, 0L)
        val earlier = changedAt - 2 * day
        assertEquals(OldPasswordBackupHold.Hold(earlier, first.until), OldPasswordBackupHold.after(earlier, first.before, first.until))
    }
}
