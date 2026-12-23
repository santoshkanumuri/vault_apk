package com.privatevault.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A join keeps the photos only this device has, also on an item where the group's copy stays. */
class JoinPhotoRulesTest {
    private fun photo(id: String, entry: String, cover: Boolean = false) = JoinPhotoRules.Photo(id, entry, cover)

    @Test fun aPhotoAddedHereFollowsTheItemWhicheverCopyStayed() {
        val mine = listOf(photo("a", "kept-here"), photo("b", "kept-group", cover = true), photo("c", "to-trash"))
        assertEquals(mapOf("a" to false, "b" to true),
            JoinPhotoRules.follow(mine, setOf("kept-here", "kept-group"), emptyList(), emptySet()))
    }

    @Test fun whatTheGroupHasOrDeletedStaysTheGroups() {
        val mine = listOf(photo("both", "item", cover = true), photo("gone", "item"), photo("new", "item"))
        assertEquals(mapOf("new" to false),
            JoinPhotoRules.follow(mine, setOf("item"), listOf(photo("both", "item")), setOf("gone")))
    }

    @Test fun theGroupsCoverStaysTheOnlyOne() {
        val group = listOf(photo("theirs", "item", cover = true))
        val mine = listOf(photo("mine", "item", cover = true), photo("other", "second", cover = true))
        assertEquals(mapOf("mine" to false, "other" to true), JoinPhotoRules.follow(mine, setOf("item", "second"), group, emptySet()))
    }

    /** The places that must use the rules: they need Room, so these tests can only read them. */
    @Test fun theJoinUsesTheRuleForEveryItemThatStays() {
        val join = source("sync/MergeJoin.kt")
        assertTrue(join.contains("Outcome.SAME, MergeJoinRules.Outcome.KEEP_HOST -> {}"))
        assertTrue(join.contains("JoinPhotoRules.follow("))
        assertTrue("the group's own copy stays when no conflict can be made", join.contains("if (previous == null) continue"))
    }

    @Test fun aJoinFromALostGroupKeepsWhatWaitsBeforeTheSnapshotReplacesIt() {
        val join = source("sync/AndroidPairing.kt")
        val keep = join.indexOf("if (frozen) MergeJoin.keepUnappliedBeforeJoin(")
        assertTrue(keep > 0 && keep < join.indexOf("snapshot.commit(prepared, merge)"))
    }

    private fun source(path: String) = java.io.File("src/main/java/com/privatevault/app/$path").readText()
}
