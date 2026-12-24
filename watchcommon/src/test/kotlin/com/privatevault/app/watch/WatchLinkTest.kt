package com.privatevault.app.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchLinkTest {
    private val a = "0123456789abcdef"
    private val b = "fedcba9876543210"
    private val day = 24L * 60 * 60 * 1000
    private val now = 1_000L * day

    @Test fun digestNamesOneCopy() {
        assertEquals("ba7816bf8f01cfea", WatchLink.digest("abc".toByteArray()))
        val key = ByteArray(32)
        assertNotEquals(WatchLink.digest(WatchSync.encrypt(key, ByteArray(9))), WatchLink.digest(WatchSync.encrypt(key, ByteArray(9))))
    }

    @Test fun itemsRoundTripAndHoldNothingElse() {
        val status = WatchStatus(5, a, true)
        assertEquals("""{"made":5,"of":"$a","waiting":true}""", status.encode().toString(Charsets.UTF_8))
        assertEquals(status, WatchStatus.parse(status.encode()))
        for (ack in listOf(WatchAck(a, 7, true), WatchAck("", 0, false))) assertEquals(ack, WatchAck.parse(ack.encode()))
        // A later version may add a field.
        assertEquals(status, WatchStatus.parse("""{"made":5,"of":"$a","waiting":true,"more":1}""".toByteArray()))
    }

    @Test fun badItemsAreNoWordAtAll() {
        for (bad in listOf("", "null", "[]", "{}", """{"made":-1,"of":"$a","waiting":true}""", """{"made":1,"of":"x","waiting":true}""",
            """{"made":1,"of":"$a"}""", """{"made":"soon","of":"$a","waiting":true}""", " ".repeat(300)))
            assertEquals(bad, null, WatchStatus.parse(bad.toByteArray()))
        for (bad in listOf("", """{"has":"ABCDEF0123456789","at":1,"lock":true}""", """{"has":"$a","at":-1,"lock":true}""", """{"has":"$a","at":1}"""))
            assertEquals(bad, null, WatchAck.parse(bad.toByteArray()))
    }

    @Test fun theWatchSaysOnlyWhatItKnows() {
        fun of(status: WatchStatus?, has: String?, near: Boolean?) = WatchFreshness.of(now, status, has, near)
        val fresh = WatchStatus(now - day, a, false)
        assertEquals(WatchFreshness.CURRENT, of(fresh, a, true))
        assertEquals(WatchFreshness.DATED, of(fresh, a, false))
        assertEquals(WatchFreshness.DATED, of(fresh, a, null))
        val old = fresh.copy(made = now - 7 * day)
        assertEquals(WatchFreshness.OLD, of(old, a, false))
        assertEquals("near and nothing waiting: a quiet week isn't an old copy", WatchFreshness.CURRENT, of(old, a, true))
        assertEquals(WatchFreshness.WAITING, of(old.copy(waiting = true), a, true))
        assertEquals(WatchFreshness.WAITING, of(fresh.copy(waiting = true), a, false))
        assertEquals("a status about another copy says nothing", WatchFreshness.ARRIVED, of(fresh.copy(waiting = true), b, true))
        assertEquals("no warning before the phone was asked", WatchFreshness.DATED, of(old, a, null))
        assertEquals("an older phone", WatchFreshness.ARRIVED, of(null, a, true))
        assertEquals("about another copy", WatchFreshness.ARRIVED, of(fresh, b, true))
        assertEquals("the phone's clock is ahead", WatchFreshness.DATED, of(fresh.copy(made = now + day), a, false))
    }

    @Test fun thePhoneNeverClaimsMoreThanTheWatchConfirmed() {
        assertEquals(WatchDelivery.CURRENT, WatchDelivery.of(a, WatchAck(a, 1, true)))
        assertEquals(WatchDelivery.ON_ITS_WAY, WatchDelivery.of(b, WatchAck(a, 1, true)))
        assertEquals(WatchDelivery.UNCONFIRMED, WatchDelivery.of(a, null))
        assertEquals(WatchDelivery.UNCONFIRMED, WatchDelivery.of(null, WatchAck(a, 1, true)))
        assertEquals("erased, then a lock was added", WatchDelivery.RECONNECT, WatchDelivery.of(a, WatchAck("", 0, true)))
        assertEquals(WatchDelivery.ERASED, WatchDelivery.of(a, WatchAck("", 0, false)))
        assertEquals("erased with the next copy", WatchDelivery.ERASED, WatchDelivery.of(a, WatchAck(a, 1, false)))
    }

    @Test fun codesCountAsErasedOnlyOnceTheWatchSaysSo() {
        assertTrue(WatchDelivery.erasing(b, listOf(WatchAck(a, 1, true))))
        assertTrue(!WatchDelivery.erasing(b, listOf(WatchAck(b, 2, true))))
        assertTrue("it erased them itself", !WatchDelivery.erasing(b, listOf(WatchAck("", 0, false))))
        assertTrue("an older watch app never says", !WatchDelivery.erasing(b, emptyList()))
    }

    @Test fun anAnswerLeftByAnotherWatchDoesNotHideTheOneAboutTheLastCopy() {
        val left = WatchAck(b, 9, true)
        assertEquals(WatchAck(a, 1, true), WatchDelivery.pick(a, listOf(left, WatchAck(a, 1, true))))
        assertEquals(left, WatchDelivery.pick("0".repeat(16), listOf(WatchAck(a, 1, true), left)))
        assertEquals(null, WatchDelivery.pick(a, emptyList()))
    }

    @Test fun onlyThePairedPhonesWordCounts() {
        val mine = WatchItem("new", WatchLink.STATUS_PATH, WatchStatus(1, a, false).encode())
        val other = WatchItem("old", WatchLink.STATUS_PATH, WatchStatus(2, b, true).encode())
        assertEquals(a, WatchItems.status(listOf(other, mine), "new")?.of)
        assertEquals(null, WatchItems.status(listOf(other), "new"))
        assertEquals(b, WatchItems.status(listOf(other), null)?.of)
    }

    @Test fun theBackgroundTravelsWithTheAccentAndOlderWatchesSkipIt() {
        val both = encodeWatchAppearance("rose", "midnight")
        assertEquals("rose", parseWatchAppearance(both))
        assertEquals("midnight", parseWatchSurface(both))
        assertEquals(null, parseWatchSurface(encodeWatchAppearance("rose")))
        assertTrue(runCatching { encodeWatchAppearance("rose", "Mid\"night") }.isFailure)
        val items = listOf(WatchItem("old", WatchSync.APPEARANCE_PATH, encodeWatchAppearance("rose", "plum")),
            WatchItem("new", WatchSync.APPEARANCE_PATH, encodeWatchAppearance("blue")))
        // Never one phone's accent with another's background.
        assertEquals("blue" to null, WatchItems.accent(items, "new") to WatchItems.surface(items, "new"))
        assertEquals("rose" to "plum", WatchItems.accent(items, "old") to WatchItems.surface(items, "old"))
    }
}
