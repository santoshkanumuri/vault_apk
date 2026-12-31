package com.privatevault.app.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetRulesTest {
    private val all = WidgetButton.entries.toList()

    @Test fun storedIdsStayTheSame() {
        // Widgets on people's home screens keep these ids.
        assertEquals(listOf("note", "search", "copy", "add", "lock"), WidgetButton.entries.map { it.id })
        assertEquals("note,lock", WidgetRules.encode(listOf(WidgetButton.LOCK, WidgetButton.NOTE)))
    }

    @Test fun readsBackWhatWasStored() {
        for (mask in 1 until (1 shl all.size)) {
            val chosen = all.filterIndexed { index, _ -> mask and (1 shl index) != 0 }
            assertEquals(chosen, WidgetRules.decode(WidgetRules.encode(chosen)))
        }
    }

    @Test fun nothingUsableStoredGivesTheStandardButtons() {
        listOf(null, "", ",", "later-version").forEach { assertEquals(WidgetRules.standard, WidgetRules.decode(it)) }
        assertEquals(listOf(WidgetButton.ADD), WidgetRules.decode("later-version,add,add"))
    }

    @Test fun theLastButtonStays() {
        val one = listOf(WidgetButton.NOTE)
        assertEquals(one, WidgetRules.toggle(one, WidgetButton.NOTE, on = false))
        assertEquals(listOf(WidgetButton.NOTE, WidgetButton.LOCK), WidgetRules.toggle(one, WidgetButton.LOCK, on = true))
        assertEquals(one, WidgetRules.toggle(one, WidgetButton.NOTE, on = true))
    }

    @Test fun onlyTheButtonsThatShowTheVaultWaitForTheUnlock() {
        assertEquals(listOf(WidgetButton.NOTE, WidgetButton.SEARCH, WidgetButton.ADD), all.filter { it.opensVault })
    }

    @Test fun usualSizes() {
        // Four cells by one on a common phone, upright and on its side.
        assertEquals(WidgetGrid(4, 4, captions = true), WidgetRules.grid(4, 276, 102))
        assertEquals(WidgetGrid(5, 5, captions = true), WidgetRules.grid(5, 276, 102))
        assertEquals(WidgetGrid(4, 4, captions = false), WidgetRules.grid(4, 553, 51))
        // Two by two: two rows of two.
        assertEquals(WidgetGrid(4, 2, captions = true), WidgetRules.grid(4, 130, 220))
        assertEquals(WidgetGrid(5, 3, captions = true), WidgetRules.grid(5, 200, 220))
    }

    @Test fun oneButtonHasItsNameBesideTheIconWhenThereIsRoom() {
        assertEquals(WidgetGrid(1, 1, captions = true, wide = true), WidgetRules.grid(1, 276, 102))
        assertEquals(WidgetGrid(1, 1, captions = true), WidgetRules.grid(1, 74, 102))
        assertEquals(WidgetGrid(1, 1, captions = false), WidgetRules.grid(1, 57, 51))
    }

    @Test fun aLauncherThatTellsNoSizeGetsOneRow() {
        assertEquals(WidgetGrid(4, 4, captions = true), WidgetRules.grid(4, 0, 0))
        assertTrue(WidgetRules.grid(1, 0, 0).wide)
    }

    @Test fun largeTextDropsNamesBeforeItCutsThem() {
        assertTrue(WidgetRules.grid(4, 276, 102, 1.15f).captions)
        assertFalse(WidgetRules.grid(4, 276, 102, 2f).captions)
    }

    @Test fun everySizeShowsAButtonAndNeverMoreThanFit() {
        for (count in 1..all.size) for (width in 40..700 step 7) for (height in 40..500 step 7) for (scale in listOf(1f, 1.3f, 2f)) {
            val grid = WidgetRules.grid(count, width, height, scale)
            assertTrue("$count $width $height", grid.shown in 1..count && grid.columns in 1..grid.shown)
            // From Android's smallest touch target up, each button gets at least that much room, and all show when they can.
            if (width >= 64 && height >= 64) {
                assertTrue("$count $width $height", (width - 16) / grid.columns >= 48 && (height - 16) / grid.rows >= 48)
                assertEquals("$count $width $height", count.coerceAtMost(((width - 16) / 48) * ((height - 16) / 48)), grid.shown)
            }
        }
    }
}
