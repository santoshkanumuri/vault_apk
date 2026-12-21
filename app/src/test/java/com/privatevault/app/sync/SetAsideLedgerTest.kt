package com.privatevault.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** unknown-types-v1: the list of changes set aside here, counted while locked and tried again after an update. */
class SetAsideLedgerTest {
    private val known = setOf("CARD", "NOTE")
    private fun item(m: String, d: String) = SetAsideLedger.Item(m, d)

    @Test fun roundTripsAndCountsPerAuthor() {
        val ledger = SetAsideLedger("vault", known, false, listOf(item("m1", "pc"), item("m2", "pc"), item("m3", "tablet")))
        assertEquals(ledger, SetAsideLedger.parse(ledger.encode()))
        assertEquals(mapOf("pc" to 2L, "tablet" to 1L), ledger.counts())
        assertNull(SetAsideLedger.parse("not json"))
    }

    @Test fun addsEachChangeOnceInArrivalOrder() {
        val ledger = SetAsideLedger.empty("vault", known).plus(listOf(item("m1", "pc"), item("m2", "pc")))
            .plus(listOf(item("m1", "pc"), item("m3", "pc")))
        assertEquals(listOf("m1", "m2", "m3"), ledger.items.map { it.mutationId })
    }

    @Test fun triesAgainOnlyWhenThisVersionReadsMoreTypesOrSomethingWaited() {
        val ledger = SetAsideLedger("vault", known, false, listOf(item("m1", "pc")))
        assertFalse("the same version: nothing to try", ledger.dueFor(known))
        assertTrue("an update that reads a new type", ledger.dueFor(known + "PASS"))
        assertTrue("a photo waited for its item", ledger.copy(retry = true).dueFor(known))
        assertFalse("nothing listed", SetAsideLedger.empty("vault", known).dueFor(known + "PASS"))
        // A downgrade reads fewer types: nothing new to try.
        assertFalse(ledger.dueFor(setOf("CARD")))
    }

    @Test fun afterAPassOnlyWhatStillWaitsStaysAndRetryFollowsTheWaits() {
        val ledger = SetAsideLedger("vault", known, true, listOf(item("m1", "pc"), item("m2", "pc"), item("m3", "pc")))
        val wider = known + "PASS"
        val done = ledger.afterPass(wider, listOf(item("m3", "pc")), false, false, 2, ledger)
        assertEquals(listOf("m3"), done.items.map { it.mutationId })
        assertEquals(wider, done.types)
        assertFalse("still unknown: waits for an update", done.dueFor(wider))
        assertTrue("an image waits", ledger.afterPass(wider, listOf(item("m3", "pc")), true, false, 0, ledger).retry)
        assertFalse("a photo waits for an item that didn't apply", ledger.afterPass(wider, listOf(item("m3", "pc")), false, true, 0, ledger).retry)
        assertTrue("a photo waits for an item that may have applied", ledger.afterPass(wider, listOf(item("m3", "pc")), false, true, 1, ledger).retry)
        // A join listed m9 while the pass ran: it stays, and the next pass tries it.
        val joined = ledger.plus(listOf(item("m9", "tablet")))
        val next = ledger.afterPass(wider, emptyList(), false, false, 3, joined)
        assertEquals(listOf("m9"), next.items.map { it.mutationId })
        assertTrue(next.retry)
        assertTrue(ledger.afterPass(wider, emptyList(), false, false, 3, null).items.isEmpty())
    }
}
