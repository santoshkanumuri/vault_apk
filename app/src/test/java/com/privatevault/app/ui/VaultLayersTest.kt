package com.privatevault.app.ui

import com.privatevault.app.VaultLayers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultLayersTest {
    private fun layers(wide: Boolean = false, item: Boolean = false, editor: Boolean = false, search: Boolean = false,
        health: Boolean = false) = VaultLayers(wide, item, editor, search, health)

    @Test fun aTagOnAnItemOpensSearchOverTheItemPage() {
        val before = layers(item = true)
        assertTrue(before.itemShown && before.itemTakesBack)
        assertFalse(before.itemCovered)
        val searching = layers(item = true, search = true)
        assertTrue(searching.searchShown)
        // The page stays underneath, silent for screen readers, and leaves Back to search.
        assertTrue(searching.itemShown && searching.itemCovered && searching.listCovered)
        assertFalse(searching.itemTakesBack)
    }

    @Test fun searchFromTheListCoversOnlyTheList() {
        val searching = layers(search = true)
        assertTrue(searching.searchShown && searching.listCovered)
        assertFalse(searching.itemShown || searching.itemCovered || searching.itemTakesBack)
        assertFalse(layers().listCovered)
    }

    @Test fun passwordHealthIsCoveredByAnItemAndBySearchOverIt() {
        assertTrue(layers(health = true).listCovered)
        assertFalse(layers(health = true).healthCovered)
        assertTrue(layers(health = true, item = true).healthCovered)
        // The item can go (deleted on another device) while search is open over it.
        assertTrue(layers(health = true, search = true).healthCovered)
    }

    @Test fun theEditorIsOnTop() {
        val editing = layers(item = true, editor = true, search = true)
        assertTrue(editing.listCovered)
        assertFalse(editing.itemShown || editing.itemTakesBack || editing.searchShown)
    }

    @Test fun aWideLayoutHasNoLayersOverTheList() {
        for (item in listOf(false, true)) for (editor in listOf(false, true)) for (search in listOf(false, true)) {
            val wide = layers(wide = true, item = item, editor = editor, search = search)
            assertEquals(listOf(false, false, false, false, false, false),
                listOf(wide.listCovered, wide.healthCovered, wide.itemShown, wide.itemCovered, wide.itemTakesBack, wide.searchShown))
        }
        assertTrue(layers(wide = true, health = true).listCovered)
    }
}
