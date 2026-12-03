package com.privatevault.app.security

import com.privatevault.app.LockReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardClearScheduleTest {
    private var now = 1_000L
    private val schedule = ClipboardClearSchedule({ now })

    @Test fun aCopyIsClearedThirtySecondsLater() {
        assertEquals(30_000L, CLIPBOARD_CLEAR_MS)
        val dueAt = schedule.copied()
        assertEquals(31_000L, dueAt)
        assertTrue(schedule.pending)
        now = dueAt
        assertTrue(schedule.timerFired(dueAt))
    }

    @Test fun aLateAlarmStillClears() {
        // Android delivers the inexact alarm late, or after a deep sleep the main-thread timer is late too.
        val dueAt = schedule.copied()
        now = dueAt + 22_500L
        assertTrue(schedule.timerFired(dueAt))
    }

    @Test fun neverClearsBeforeItIsDue() {
        val dueAt = schedule.copied()
        now = dueAt - 1
        assertFalse(schedule.timerFired(dueAt))
    }

    @Test fun aNewerCopyRestartsTheTimer() {
        val first = schedule.copied()
        now += 20_000L
        val second = schedule.copied()
        assertEquals(first + 20_000L, second)
        // The first copy's timer, if it still fires, must not cut the second copy short.
        now = first
        assertFalse(schedule.timerFired(first))
        now = second
        assertTrue(schedule.timerFired(second))
    }

    @Test fun afterAClearALaterTimerLeavesTheClipboardAlone() {
        // The main-thread timer or a lock cleared it; what you copy in another app since then stays.
        val dueAt = schedule.copied()
        now = dueAt
        assertTrue(schedule.timerFired(dueAt))
        schedule.cleared()
        assertFalse(schedule.pending)
        now += 15_000L
        assertFalse(schedule.timerFired(dueAt))
    }

    @Test fun anAlarmThatOutlivedTheProcessClears() {
        // Android stopped Nuvori after the copy; the new process knows nothing, so the alarm decides.
        val fresh = ClipboardClearSchedule({ 90_000L })
        assertFalse(fresh.pending)
        assertTrue(fresh.timerFired(31_000L))
        assertTrue(fresh.timerFired(0L))
    }

    @Test fun afterALockInANewProcessALateAlarmLeavesTheClipboardAlone() {
        // Android stopped Nuvori; "Lock now" then cleared through the alarm that was still pending.
        val fresh = ClipboardClearSchedule({ 40_000L })
        fresh.cleared()
        assertFalse(fresh.timerFired(31_000L))
    }

    @Test fun lockNowAndScreenOffClear() {
        assertTrue(lockClearsClipboard(LockReason.MANUAL))
        assertTrue(lockClearsClipboard(LockReason.SCREEN_OFF))
        assertTrue(lockClearsClipboard(LockReason.RESTORED))
    }

    @Test fun locksWhileYouMayBePastingElsewhereLeaveTheTimerToClear() {
        // Locking right after leaving Nuvori would clear before every paste.
        assertFalse(lockClearsClipboard(LockReason.BACKGROUND))
        assertFalse(lockClearsClipboard(LockReason.INACTIVITY))
        assertFalse(lockClearsClipboard(LockReason.STARTUP))
    }
}
