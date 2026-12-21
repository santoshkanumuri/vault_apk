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

    @Test fun decodedToTheTilesShorterEdge() {
        assertEquals(149 to 112, CoverRules.decodeSize(480, 360))
        assertEquals(112 to 199, CoverRules.decodeSize(270, 480))
        // A small picture stays as it is.
        assertEquals(100 to 80, CoverRules.decodeSize(100, 80))
        assertEquals(0 to 0, CoverRules.decodeSize(0, 0))
    }
}
