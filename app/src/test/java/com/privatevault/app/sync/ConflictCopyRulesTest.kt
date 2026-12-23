package com.privatevault.app.sync

import org.junit.Assert.assertEquals
import org.junit.Test

/** The version of an item in conflict that this device doesn't show outlives the group in Recently deleted. */
class ConflictCopyRulesTest {
    private fun version(vararg counters: Pair<String, Long>) = RecordVersion(mapOf(*counters))

    @Test fun theOtherVersionIsKeptAndThisDevicesIsNot() {
        val mine = version("phone" to 2L)
        val theirs = version("phone" to 1L, "pc" to 1L)
        assertEquals(setOf("theirs"), ConflictCopyRules.unchosen(mapOf("mine" to mine, "theirs" to theirs), mine))
    }

    @Test fun anEditHereAfterTheConflictDoesNotKeepItsOwnOlderVersion() {
        val sides = mapOf("mine" to version("phone" to 2L), "theirs" to version("pc" to 1L))
        assertEquals(setOf("theirs"), ConflictCopyRules.unchosen(sides, version("phone" to 3L)))
    }

    @Test fun aVersionThatIsPartOfThisDevicesCopyIsNotKeptAgain() {
        val sides = mapOf("mine" to version("phone" to 2L), "theirs" to version("pc" to 1L))
        assertEquals(emptySet<String>(), ConflictCopyRules.unchosen(sides, version("phone" to 3L, "pc" to 1L)))
    }

    @Test fun withoutARecordedVersionBothAreKept() {
        val sides = mapOf("a" to version("phone" to 1L), "b" to version("pc" to 1L))
        assertEquals(setOf("a", "b"), ConflictCopyRules.unchosen(sides, null))
    }
}
