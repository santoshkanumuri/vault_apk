package com.privatevault.app.photos

import org.junit.Assert.assertEquals
import org.junit.Test

class ShowRulesTest {
    @Test fun idleStopIsTwoMinutesAfterTheLastTouch() {
        assertEquals(120_000L, ShowRules.idleLeft(1_000L, 1_000L))
        assertEquals(1_000L, ShowRules.idleLeft(0L, 119_000L))
        assertEquals(0L, ShowRules.idleLeft(0L, 500_000L))
    }

    @Test fun theCoverComesFirstAndTheRestKeepTheirOrder() {
        val photos = listOf("a" to false, "b" to true, "c" to false)
        assertEquals(listOf("b", "a", "c"), ShowRules.coverFirst(photos) { it.second }.map { it.first })
    }

    @Test fun aWideTicketGrowsWhenTurnedOnATallScreen() {
        // A 1600 x 600 ticket on a 1080 x 2400 phone: width-bound upright, height-bound turned.
        assertEquals(2400f / 1600f / (1080f / 1600f), ShowRules.quarterTurnScale(1080f, 2400f, 1600f, 600f), 0.0001f)
        assertEquals(1f, ShowRules.quarterTurnScale(0f, 2400f, 1600f, 600f), 0f)
    }
}
