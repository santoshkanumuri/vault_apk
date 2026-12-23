package com.privatevault.app.lock

import com.privatevault.app.sync.LockCodeRecord
import com.privatevault.app.sync.LockCodeRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Random

/** The mark, the names of covered copies, the keypad's order, and which record counts across a change of managing device. */
class LockRulesTest {
    private fun on(at: Long, fill: Int = 0) = LockCodeRecord.on(4, true, at, ByteArray(16) { fill.toByte() }, 3, ByteArray(32))

    @Test fun aSaveNeverChangesTheMark() {
        LockRules.TYPES.forEach { type ->
            listOf("", LockRules.MARK, LockRules.COVERED, "x").forEach { given ->
                assertEquals("LOCKED", LockRules.markToSave(type, LockRules.MARK, given))
                assertEquals("", LockRules.markToSave(type, "", given))
            }
            // A new item keeps the mark of what it was copied from, and never the covered one.
            assertEquals("LOCKED", LockRules.markToSave(type, null, LockRules.MARK))
            assertEquals("", LockRules.markToSave(type, null, LockRules.COVERED))
            assertEquals("", LockRules.markToSave(type, LockRules.COVERED, LockRules.COVERED))
        }
        // A card's network, or another card's shop, is what was typed.
        assertEquals("Visa", LockRules.markToSave("CARD", "Mastercard", "Visa"))
    }

    @Test fun anUnknownStateNeverOpens() {
        LockRules.TYPES.forEach { type ->
            (-1..9).forEach { wrong -> assertEquals(LockNeed.MASTER_PASSWORD, LockRules.opens(type, "LOCKED", LockState.UNKNOWN, wrong)) }
            assertEquals(LockNeed.MASTER_PASSWORD, LockRules.opens(type, "LOCKED", LockState.ON, -1))
            assertTrue(LockRules.isShut(type, "LOCKED", LockState.UNKNOWN))
            assertTrue(LockRules.isShut(type, "LOCKED", LockState.ON))
            assertFalse(LockRules.isShut(type, "LOCKED", LockState.OFF))
        }
    }

    @Test fun aCoveredNameNeverTellsTheQuestion() {
        assertEquals("Security question", LockRules.coveredName("QUESTION", "First street?", " first street? ", ""))
        assertEquals("Security question", LockRules.coveredName("QUESTION", "", "First street?", ""))
        assertEquals("Security question", LockRules.coveredName("QUESTION", "First street? copy", "First street?", ""))
        assertEquals("Northbank", LockRules.coveredName("QUESTION", "Northbank", "", ""))
        assertEquals("Northbank", LockRules.coveredName("QUESTION", "Northbank", "First street?", ""))
        assertEquals("Note", LockRules.coveredName("NOTE", " ", "", ""))
        assertEquals("House", LockRules.coveredName("NOTE", "House", "", "Key under the pot"))
        assertEquals("Door", LockRules.coveredName("PIN", "Door", "", ""))
    }

    @Test fun theKeypadHasEveryDigitOnceInAnyOrder() {
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 0), LockPad.order(false) { error("not needed") })
        val random = SecureRandom()
        val seen = HashSet<List<Int>>()
        repeat(200) { seen += LockPad.order(true) { random.nextInt(256) }.also { order -> assertEquals((0..9).toList(), order.sorted()) } }
        assertTrue(seen.size > 190)
    }

    @Test fun noPlaceFavorsADigit() {
        val random = Random(7)
        val rounds = 60_000
        val counts = Array(10) { IntArray(10) }
        repeat(rounds) { LockPad.order(true) { random.nextInt(256) }.forEachIndexed { place, digit -> counts[place][digit]++ } }
        // 6000 each; five standard deviations is about 370.
        counts.forEach { place -> place.forEach { assertTrue("$it", it in 5_600..6_400) } }
        // Bytes that don't divide evenly are drawn again: 250 to 255 for ten places.
        val bytes = ArrayDeque(listOf(255, 250, 9) + List(8) { 0 })
        LockPad.order(true) { bytes.removeFirst() }
        assertTrue(bytes.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { LockPad.order(true) { 256 } }
    }

    @Test fun theSelectionActsOnlyOnWhatChanges() {
        var picked = LockSelection()
        listOf("a", "b", "gone", "c", "c").forEach { picked = picked.toggle(it) }
        val marks = mapOf("a" to false, "b" to true, "c" to false)
        assertEquals(2, picked.count(marks))
        assertEquals(setOf("a"), picked.toLock(marks))
        assertEquals(setOf("b"), picked.toUnlock(marks))
    }

    @Test fun takingOverKeepsTheCodeAndTheLostDevicesLaterOnesNeverCount() {
        val old = on(1000, 1)
        // The phone took over: a new group, no change of its own yet, the kept one counts and is signed once a PC pairs.
        assertEquals(old, LockCodeRules.effective(null, old, manages = true))
        assertFalse(LockCodeRules.inherits(true, false, 0, true, null, old))
        assertTrue(LockCodeRules.inherits(true, false, 1, true, null, old))
        // The lost device set another one meanwhile: it isn't the managing device here, however new its change is.
        val candidates = listOf(LockCodeRules.Candidate("lost", "ff", on(9000, 2)), LockCodeRules.Candidate("phone", "aa", old))
        assertEquals("aa", LockCodeRules.current(candidates, "phone")?.hash)
        assertNull(LockCodeRules.current(candidates, "pc"))
    }

    @Test fun aRoleThatCameBackDoesntBringBackAnOldCode() {
        // This phone managed (its change of 1000), then the tablet did (2000), and now this phone does again.
        val own = on(1000, 1)
        val tablets = on(2000, 2)
        assertEquals(tablets, LockCodeRules.effective(own, tablets, manages = true))
        assertTrue(LockCodeRules.inherits(true, false, 1, true, own, tablets))
        // On another device the managing device's change counts, whatever it kept.
        assertEquals(own, LockCodeRules.effective(own, tablets, manages = false))
        // Signed again, it is the managing device's own and nothing waits.
        assertFalse(LockCodeRules.inherits(true, false, 1, true, tablets, tablets))
    }

    @Test fun aNewChoiceIsAlwaysTheNewest() {
        assertEquals(5000L, LockCodeRules.nextSetAt(5000, null, on(1000)))
        // The clock went back, or the kept record came from a device whose clock is ahead.
        assertEquals(9001L, LockCodeRules.nextSetAt(5000, on(1000), on(9000)))
        assertEquals(0L, LockCodeRules.nextSetAt(-5))
    }

    @Test fun saysWhichDevicesToUpdate() {
        assertNull(LockCodeRules.waitingLine(emptyList()))
        assertEquals("Update Nuvori on Old PC to use the lock code.", LockCodeRules.waitingLine(listOf("Old PC")))
        assertEquals("Update Nuvori on Old PC and Tablet to use the lock code.", LockCodeRules.waitingLine(listOf("Old PC", "Tablet")))
        assertEquals("Update Nuvori on your other 3 devices to use the lock code.", LockCodeRules.waitingLine(listOf("a", "b", "c")))
        assertEquals(listOf("b"), LockCodeRules.devicesWithoutFeature(listOf("a", "b"), mapOf("a" to listOf(LockCodeRules.FEATURE), "b" to listOf("pins-v1"))))
    }

    @Test fun aLongQuestionThatNamedItsItemIsCoveredToo() {
        val question = "In which town did the aunt who taught you to bake bread live before she moved to the lake house with the green door, and why there?"
        // What the editor saves for an empty name, and what Duplicate makes of it.
        val name = com.privatevault.app.forms.nameToSave("", question)
        assertTrue(question.length > 120 && !name.contains(question))
        val copy = com.privatevault.app.forms.copyName(name)
        listOf(name, copy, com.privatevault.app.forms.copyName(copy), name.uppercase(), " $name ").forEach {
            assertTrue(it, LockRules.namedByItself(it, question))
            assertEquals(LockRules.QUESTION_NAME, LockRules.coveredName("QUESTION", it, question, ""))
        }
        // A name of its own stays, also when the question happens to start with it.
        assertEquals("In which town", LockRules.coveredName("QUESTION", "In which town", question, ""))
        assertEquals("Bank", LockRules.coveredName("QUESTION", "Bank", "Bank clerk's name?", ""))
        assertEquals(LockRules.QUESTION_NAME, LockRules.coveredName("QUESTION", "First pet? copy", "First pet?", ""))
    }

    /** The same cases as Windows (`lock_code.rs`, a_name_that_only_repeats_the_content_is_no_name). */
    @Test fun aNameThatOnlyRepeatsTheContentIsNoName() {
        listOf("First pet? copy", "first pet copy copy", "\"First pet?\"", "First p\u2026", "First pe...", " first  pet ", "First pet?", "").forEach {
            assertTrue(it, LockRules.namedByItself(it, "First pet?"))
        }
        listOf("Copy", " copy", "Bank copy", "First", "\u00e9 copy", "?").forEach { assertFalse(it, LockRules.namedByItself(it, "First pet?")) }
        assertFalse(LockRules.namedByItself("Bank", "") || LockRules.namedByItself("***", "***"))
        assertTrue(LockRules.tellsQuestion("Bank: first pet?", " First pet? "))
        assertFalse(LockRules.tellsQuestion("Bank: first pet", "First pet?") || LockRules.tellsQuestion("Bank", " "))
    }

    @Test fun aNoteCalledByItsFirstLineIsCoveredAsANote() {
        val text = "\n  \n- Wifi is swordfish\nsecond line"
        listOf("Wifi is swordfish", "wifi  is swordfish", "- Wifi is swordfish", "Wifi is swordfish copy", "Wifi is\u2026", " ").forEach {
            assertEquals(it, LockRules.NOTE_NAME, LockRules.coveredName("NOTE", it, "", text))
        }
        // Its own name stays, also when the text goes on with it, and so does one from another line.
        listOf("Wifi", "House", "second line").forEach { assertEquals(it, LockRules.coveredName("NOTE", it, "", text)) }
        val long = "The spare key is with Ms. Okafor in the blue house at the end of the road, behind the third flower pot from the left side of the door"
        assertEquals(LockRules.NOTE_NAME, LockRules.coveredName("NOTE", long.take(120), "", long))
        // Only a note's text names a note, and only a question names a question.
        assertEquals("House", LockRules.coveredName("NOTE", "House", "House", ""))
        assertEquals("House", LockRules.coveredName("QUESTION", "House", "First pet?", "House"))
    }

    @Test fun aNameThatWasTheOldQuestionFollowsTheNewOne() {
        val long = "In which town did the aunt who taught you to bake bread live before she moved to the lake house with the green door, and why there?"
        val cut = com.privatevault.app.forms.nameToSave("", long)
        fun saved(typed: String, title: String, question: String, now: String) =
            com.privatevault.app.forms.nameToSave(LockRules.questionName(typed, title, question, now), now)
        assertEquals("First pet?", saved("First street?", "First street?", "First street?", "First pet? "))
        assertEquals("First pet?", saved("First street? copy", "First street? copy", "First street?", "First pet?"))
        assertEquals("First pet?", saved(cut, cut, long, "First pet?"))
        assertEquals(cut, saved("First pet?", "First pet?", "First pet?", long))
        // A name that was typed stays, now or before, and an unchanged question changes nothing.
        assertEquals("Bank", saved("Bank", "First street?", "First street?", "First pet?"))
        assertEquals("Bank", saved("Bank", "Bank", "First street?", "First pet?"))
        assertEquals("Bank: First street?", saved("Bank: First street?", "Bank: First street?", "First street?", "First pet?"))
        assertEquals("First street", saved("First street", "First street", "First street?", "First pet?"))
        assertEquals("First street? copy", saved("First street? copy", "First street? copy", "First street?", " First street?"))
        // Locked afterwards, the list shows neither question.
        assertEquals(LockRules.QUESTION_NAME, LockRules.coveredName("QUESTION", saved(cut, cut, long, "First pet?"), "First pet?", ""))
    }

    @Test fun nobodySendsACoveredCopy() {
        LockRules.TYPES.forEach {
            assertEquals("", LockRules.markToRead(it, LockRules.COVERED))
            assertEquals(LockRules.MARK, LockRules.markToRead(it, LockRules.MARK))
            assertEquals("", LockRules.markToRead(it, ""))
        }
        assertEquals("COVERED", LockRules.markToRead("CARD", "COVERED"))
    }

    @Test fun anOldOffDoesntOpenItemsThatALaterCodeLocked() {
        // The phone turned it off (1000), the tablet managed and set a code (2000), and the role goes back to the phone.
        val off = LockCodeRecord.off(1000)
        val tablets = on(2000, 2)
        assertEquals(tablets, LockCodeRules.effective(off, tablets, manages = false))
        assertEquals(tablets, LockCodeRules.effective(off, tablets, manages = true))
        assertTrue(LockCodeRules.inherits(true, false, 1, true, off, tablets))
        // A later off counts at once, on every device.
        assertEquals(LockState.OFF, LockCodeRules.state(LockCodeRules.effective(LockCodeRecord.off(3000), tablets, manages = false)))
        assertEquals(LockState.OFF, LockCodeRules.state(LockCodeRules.effective(LockCodeRecord.off(3000), tablets, manages = true)))
    }
}
