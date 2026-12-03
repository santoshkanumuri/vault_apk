package com.privatevault.app.drafts

import org.junit.Assert.assertEquals
import org.junit.Test

/** Review AND-3: the warning comes 15 seconds before an inactivity lock, or at once when less time is left. */
class DraftLockWarningTest {
    @Test fun aFullTimerWarnsFifteenSecondsAhead() {
        assertEquals(45_000L to 15_000L, DraftLockWarning.plan(60_000L))
        assertEquals(285_000L to 15_000L, DraftLockWarning.plan(300_000L))
    }

    @Test fun lessTimeLeftWarnsAtOnce() {
        assertEquals(0L to 15_000L, DraftLockWarning.plan(15_000L))
        assertEquals(0L to 4_000L, DraftLockWarning.plan(4_000L))
        assertEquals(0L to 0L, DraftLockWarning.plan(0L))
        assertEquals(0L to 0L, DraftLockWarning.plan(-5L))
    }
}
