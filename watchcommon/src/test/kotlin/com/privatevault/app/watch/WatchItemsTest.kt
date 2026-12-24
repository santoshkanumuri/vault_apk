package com.privatevault.app.watch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchItemsTest {
    private val account = WatchAccount("id-1", "Example", "me@example.com", "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", "SHA1", 6, 30)
    private val key = ByteArray(32) { 1 }
    private fun sealed(key: ByteArray, name: String) =
        WatchSync.encrypt(key, WatchSync.encode(WatchSnapshot("vault", listOf(account.copy(name = name)))))
    private fun codes(node: String?, data: ByteArray?) = WatchItem(node, WatchSync.SNAPSHOT_PATH, data)
    private fun color(node: String?, json: String) = WatchItem(node, WatchSync.APPEARANCE_PATH, json.toByteArray())

    /** As the watch's store does: throws for a copy sealed with another key. */
    private val shown = mutableListOf<String>()
    private val apply = { data: ByteArray -> shown += WatchSync.decode(WatchSync.decrypt(key, data)).accounts.single().name; true }

    @Test fun aCopyFromAnOldPhoneNeverHidesTheNewOne() {
        val old = codes("old", sealed(ByteArray(32) { 2 }, "Old"))
        val new = codes("new", sealed(key, "New"))
        for (items in listOf(listOf(old, new), listOf(new, old))) {
            shown.clear()
            assertTrue(WatchItems.applySnapshots(items, "new", apply))
            assertEquals(listOf("New"), shown)
        }
    }

    @Test fun thePairedPhonesCopyIsTheOneThatStays() {
        val items = listOf(codes("new", sealed(key, "New")), codes("other", sealed(key, "Other")))
        assertTrue(WatchItems.applySnapshots(items, "new", apply))
        assertEquals("New", shown.last())
        shown.clear()
        // Paired before the watch remembered its phone: the order stays as it came.
        assertTrue(WatchItems.applySnapshots(items, null, apply))
        assertEquals(listOf("New", "Other"), shown)
    }

    @Test fun nothingReadableAppliesNothing() {
        assertFalse(WatchItems.applySnapshots(emptyList(), "new", apply))
        assertFalse(WatchItems.applySnapshots(listOf(codes("new", null), codes("new", ByteArray(3)),
            WatchItem("new", "/nuvori/watch-later/v1", sealed(key, "Later"))), "new", apply))
        assertFalse(WatchItems.applySnapshots(listOf(codes("new", sealed(key, "New"))), "new") { false })
        assertTrue(shown.isEmpty())
    }

    @Test fun theColorComesFromThePairedPhone() {
        val items = listOf(color("old", """{"accent":"rose"}"""), color("new", """{"accent":"blue"}"""))
        assertEquals("blue", WatchItems.accent(items, "new"))
        assertEquals("rose", WatchItems.accent(items, null))
        assertEquals("rose", WatchItems.accent(listOf(color("new", "broken"), items.first()), "new"))
        assertEquals(null, WatchItems.accent(listOf(codes("new", sealed(key, "New"))), "new"))
    }
}
