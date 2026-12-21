package com.privatevault.app.photos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same rules as Nuvori for Windows' `src/lib/covers.ts` (covers.test.mjs). */
class CoverRulesTest {
    @Test fun notesDetailsAndQuestionsShowCoversOthersKeepTheirOwnLook() {
        listOf("NOTE", "AUTOFILL", "QUESTION").forEach { assertTrue(it, CoverRules.showsCover(it)) }
        listOf("PASSWORD", "CARD", "AUTHENTICATOR").forEach { assertFalse(it, CoverRules.showsCover(it)) }
    }

    @Test fun onlyAChosenCoverCountsNeverTheFirstPhoto() {
        assertNull(CoverRules.cover(listOf("passport" to false, "visa" to false)) { it.second })
        assertEquals("visa", CoverRules.cover(listOf("passport" to false, "visa" to true)) { it.second }?.first)
        assertNull(CoverRules.cover(emptyList<Pair<String, Boolean>>()) { it.second })
    }

    @Test fun aCoverFromBeforeCoversInListsWaitsUntilChosenAgain() {
        val since = 1_766_300_000_000L
        // Older Windows builds made the first photo the cover by themselves: an older cover may be an ID scan.
        assertFalse(CoverRules.listed(addedAt = since - 1, since = since, chosenHere = false))
        assertFalse(CoverRules.listed(addedAt = 0L, since = since, chosenHere = false))
        // Chosen again here (Set as cover, or Show in lists), or a photo added since: it shows.
        assertTrue(CoverRules.listed(addedAt = 0L, since = since, chosenHere = true))
        assertTrue(CoverRules.listed(addedAt = since, since = since, chosenHere = false))
    }

    @Test fun decodedToTheTilesShorterEdge() {
        assertEquals(149 to 112, CoverRules.decodeSize(480, 360))
        assertEquals(112 to 199, CoverRules.decodeSize(270, 480))
        // A small picture stays as it is.
        assertEquals(100 to 80, CoverRules.decodeSize(100, 80))
        assertEquals(0 to 0, CoverRules.decodeSize(0, 0))
    }
}
