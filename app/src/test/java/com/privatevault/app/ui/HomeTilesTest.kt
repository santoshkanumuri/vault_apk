package com.privatevault.app

import com.privatevault.app.data.EntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTilesTest {
    /** Fails for a new item type that Home's summary would leave out. */
    @Test fun everyItemTypeCountsUnderATile() {
        for (type in EntryType.entries) assertTrue("Home has no tile for $type", type.homeTile in HOME_TYPES)
        assertEquals("a tile is listed twice", HOME_TYPES.size, HOME_TYPES.toSet().size)
    }

    @Test fun theTilesAddUpToTheItemsInTheVault() {
        // The screens hold every type but PINs, which are counted from their own list.
        val listed = EntryType.entries.filter { it != EntryType.PIN }
        assertEquals(listed.size + 3, homeCounts(listed, pins = 3).values.sum())
    }

    @Test fun pinsAndOtherCardsAreCounted() {
        val counts = homeCounts(listOf(EntryType.CARD, EntryType.PASS, EntryType.PASS, EntryType.NOTE), pins = 2)
        assertEquals(3, counts[EntryType.CARD])
        assertEquals(2, counts[EntryType.PIN])
        assertEquals(1, counts[EntryType.NOTE])
        assertEquals("a type with nothing saved still has its tile", 0, counts[EntryType.PASSWORD])
        assertEquals(0, homeCounts(emptyList(), pins = 0)[EntryType.PIN])
    }
}
