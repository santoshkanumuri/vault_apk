package com.privatevault.app.widget

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetRequestTest {
    @After fun reset() = WidgetRequest.clear()

    @Test fun waitsForTheUnlockAndIsHandedOverOnce() {
        WidgetRequest.offer(WidgetButton.NOTE, 1_000)
        assertEquals(WidgetButton.NOTE, WidgetRequest.waiting.value)
        WidgetRequest.shown()
        assertEquals(WidgetButton.NOTE, WidgetRequest.take(20_000))
        assertNull(WidgetRequest.waiting.value)
        assertNull(WidgetRequest.take(20_000))
    }

    @Test fun leavingWithoutTheUnlockDropsIt() {
        WidgetRequest.offer(WidgetButton.NOTE, 0)
        WidgetRequest.shown()
        WidgetRequest.left()
        assertNull(WidgetRequest.take(10))
    }

    @Test fun theStopOfAnEarlierVisitDoesNotDropANewTap() {
        WidgetRequest.shown()
        WidgetRequest.offer(WidgetButton.SEARCH, 0)
        WidgetRequest.left()
        assertEquals(WidgetButton.SEARCH, WidgetRequest.take(10))
    }

    @Test fun anOldTapIsNotUsed() {
        WidgetRequest.offer(WidgetButton.ADD, 0)
        assertEquals(WidgetButton.ADD, WidgetRequest.take(WidgetRequest.MAX_AGE_MS))
        WidgetRequest.offer(WidgetButton.ADD, 0)
        assertNull(WidgetRequest.take(WidgetRequest.MAX_AGE_MS + 1))
        assertNull(WidgetRequest.waiting.value)
    }

    @Test fun theNewestTapCounts() {
        WidgetRequest.offer(WidgetButton.NOTE, 0)
        WidgetRequest.offer(WidgetButton.SEARCH, 5)
        assertEquals(WidgetButton.SEARCH, WidgetRequest.take(10))
    }

    @Test fun quickCopyAndLockNeverWait() {
        WidgetRequest.offer(WidgetButton.QUICK_COPY, 0)
        WidgetRequest.offer(WidgetButton.LOCK, 0)
        assertNull(WidgetRequest.waiting.value)
    }
}
