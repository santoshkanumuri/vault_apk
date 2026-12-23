package com.privatevault.app.sync

import com.privatevault.app.sync.SyncScheduleInherit.Following
import com.privatevault.app.sync.SyncScheduleInherit.Seen
import com.privatevault.app.sync.SyncScheduleRules.Schedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The schedule stays the same when another device manages, by handover or after the managing device was lost. */
class SyncScheduleInheritTest {
    private val reads = listOf(SyncScheduleRules.FEATURE)

    @Test fun theNewManagingDeviceOwesTheScheduleItInherited() {
        val seen = Seen("vault", 4, 100)
        assertEquals(Following(4, 100, owed = true), SyncScheduleInherit.follow(true, null, seen))
        // Any other device only follows what it last saw.
        assertEquals(Following(4, 100, owed = false), SyncScheduleInherit.follow(false, null, seen))
    }

    @Test fun aChosenDefaultIsInheritedButOneNobodyChoseIsNot() {
        assertTrue(SyncScheduleInherit.follow(true, null, Seen("vault", 1, 100)).owed)
        assertEquals(Following(1, null, owed = false), SyncScheduleInherit.follow(true, null, Seen("vault", 1, null)))
        assertEquals(Following(1, null, owed = false), SyncScheduleInherit.follow(true, null, null))
    }

    @Test fun onceSignedNothingIsOwed() {
        // As SyncScheduleSync writes it: later than the inherited choice, also with a clock far behind.
        val seen = Seen("vault", 2, 5_000)
        val written = Schedule(2, SyncScheduleRules.nextSetAt(10, seen.setAtMs))
        assertEquals(Following(2, written.setAtMs, owed = false), SyncScheduleInherit.follow(true, written, seen))
        // Also at the latest time there is.
        val last = Seen("vault", 2, SyncScheduleRules.MAX_SET_AT_MS)
        assertFalse(SyncScheduleInherit.follow(true, Schedule(2, SyncScheduleRules.nextSetAt(10, last.setAtMs)), last).owed)
    }

    @Test fun thePersonsNewerChoiceIsNotUndoneWhenTheLastSeenValueIsStillTheOldOne() {
        val seen = Seen("vault", 4, 100)
        assertEquals(Following(2, 101, owed = false), SyncScheduleInherit.follow(true, Schedule(2, 101), seen))
    }

    @Test fun aRoleThatCameBackKeepsTheChoiceMadeInBetween() {
        // This phone chose 60 minutes, handed the role over, the other device chose 15, and handed it back.
        val between = Seen("vault", 1, 200)
        assertEquals(Following(1, 200, owed = true), SyncScheduleInherit.follow(true, Schedule(4, 100), between))
        assertEquals(Following(4, 100, owed = false), SyncScheduleInherit.follow(false, Schedule(4, 100), between))
    }

    @Test fun aMadeUpTimeInTheFutureLeavesRoomForLaterChoices() {
        val future = Following(4, SyncScheduleRules.MAX_SET_AT_MS, owed = false)
        val stored = SyncScheduleInherit.toStore("vault", future, null, 1_000)
        assertEquals(Seen("vault", 4, 1_000), stored)
        assertEquals("reading again changes nothing", stored, SyncScheduleInherit.toStore("vault", future, stored, 2_000))
        // This phone manages now: it signs the value, and the person's next choice still counts over it.
        val signed = Schedule(4, SyncScheduleRules.nextSetAt(3_000, SyncScheduleInherit.follow(true, null, stored).setAtMs))
        val next = Schedule(1, SyncScheduleRules.nextSetAt(4_000, SyncScheduleInherit.follow(true, signed, stored).setAtMs))
        assertEquals(Following(1, 4_000, owed = false), SyncScheduleInherit.follow(true, next, stored))
        // Ordinary times are kept as they are, and nobody's choice stays nobody's.
        assertEquals(Seen("vault", 2, 900), SyncScheduleInherit.toStore("vault", Following(2, 900, false), stored, 1_000))
        assertEquals(Seen("vault", 1, null), SyncScheduleInherit.toStore("vault", Following(1, null, false), stored, 1_000))
    }

    @Test fun onlyTheFounderBringsTheScheduleIntoItsNewGroup() {
        val seen = Seen("old", 4, 100)
        assertEquals(seen, SyncScheduleInherit.keptFor("new", manages = true, cameFrom = "old", seen = seen))
        // A device that joins takes the group's schedule, also when its items came from the same old group.
        assertNull(SyncScheduleInherit.keptFor("new", manages = false, cameFrom = "old", seen = seen))
        assertNull(SyncScheduleInherit.keptFor("new", manages = true, cameFrom = "other", seen = seen))
        assertNull(SyncScheduleInherit.keptFor("new", manages = true, cameFrom = null, seen = seen))
        assertEquals(seen, SyncScheduleInherit.keptFor("old", manages = false, cameFrom = null, seen = seen))
        assertNull(SyncScheduleInherit.keptFor("old", manages = true, cameFrom = null, seen = null))
    }

    @Test fun writesOnceEveryOtherDeviceReadsItAndNoHandoverIsPending() {
        assertTrue(SyncScheduleInherit.mayWrite(true, false, listOf("a", "b"), mapOf("a" to reads, "b" to reads)))
        assertFalse("nothing owed", SyncScheduleInherit.mayWrite(false, false, listOf("a"), mapOf("a" to reads)))
        assertFalse("handover pending", SyncScheduleInherit.mayWrite(true, true, listOf("a"), mapOf("a" to reads)))
        assertFalse("alone", SyncScheduleInherit.mayWrite(true, false, emptyList(), emptyMap()))
        assertFalse("an older device", SyncScheduleInherit.mayWrite(true, false, listOf("a", "b"), mapOf("a" to reads, "b" to emptyList())))
        assertFalse("a device just paired", SyncScheduleInherit.mayWrite(true, false, listOf("a", "b"), mapOf("a" to reads)))
        assertFalse("features unknown", SyncScheduleInherit.mayWrite(true, false, listOf("a"), null))
    }

    @Test fun readsWhatEarlierVersionsStored() {
        // No time was kept: another value than the default was chosen by someone, the default may be nobody's choice.
        assertEquals(Seen("vault", 4, 0), SyncScheduleInherit.stored("vault", 4, null))
        assertEquals(Seen("vault", 1, null), SyncScheduleInherit.stored("vault", 1, null))
        assertEquals(Seen("vault", 1, 7), SyncScheduleInherit.stored("vault", 1, 7))
        assertEquals(Seen("vault", 2, 0), SyncScheduleInherit.stored("vault", 2, -1))
        assertNull(SyncScheduleInherit.stored("vault", 3, 7))
        assertNull(SyncScheduleInherit.stored(null, 1, null))
        assertNull(SyncScheduleInherit.stored("", 1, null))
    }

    /** The rule against the shared current-change rule: a former or lost device's change never counts, however new. */
    @Test fun aLostDevicesNewerChangeNeverCounts() {
        val candidates = listOf(SyncScheduleRules.Candidate("lost", "aa", Schedule(1, 9_000)),
            SyncScheduleRules.Candidate("me", "bb", Schedule(4, 200)))
        assertEquals(4, SyncScheduleRules.currentEvery(candidates, "me", 2))
    }
}
