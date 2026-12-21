package com.privatevault.app.search

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class ListOrderTest {
    private class Item(val title: String, val updatedAt: Long = 0, val favorite: Boolean = false, val uses: Double = 0.0,
        val mostUsed: Boolean = false, val passkey: Boolean = false)

    private fun order(items: List<Item>, sort: ListSort) =
        ListOrder.sorted(items, sort, Locale.ENGLISH) { OrderKeys(it.title, it.updatedAt, it.favorite, it.uses, it.mostUsed, it.passkey) }.map { it.title }

    @Test fun namesSortLikeAPersonReadsThem() {
        val items = listOf("Zoe", "Émile", "apple", "Banana", "Account 10", "Account 2", "elsa").map { Item(it) }
        // Accents and case are ignored and numbers go in number order, as Windows' localeCompare(numeric, base).
        assertEquals(listOf("Account 2", "Account 10", "apple", "Banana", "elsa", "Émile", "Zoe"), order(items, ListSort.NAME))
    }

    @Test fun equalNamesKeepTheirOrder() {
        val items = listOf(Item("Mail", updatedAt = 1), Item("mail", updatedAt = 2), Item("MAIL", updatedAt = 3))
        assertEquals(listOf("Mail", "mail", "MAIL"), order(items, ListSort.NAME))
    }

    @Test fun recentFirstThenName() {
        val items = listOf(Item("Old", 10), Item("New", 30), Item("Bee", 20), Item("Ant", 20))
        assertEquals(listOf("New", "Ant", "Bee", "Old"), order(items, ListSort.RECENT))
    }

    @Test fun favoritesFirstThenName() {
        val items = listOf(Item("Zed", favorite = true), Item("Bank"), Item("Apple", favorite = true), Item("Card"))
        assertEquals(listOf("Apple", "Zed", "Bank", "Card"), order(items, ListSort.FAVORITES))
    }

    @Test fun mostUsedKeepsFavoritesOnTopThenUseThenName() {
        val items = listOf(Item("Bank", uses = 5.0), Item("Mail", uses = 9.0), Item("Work", favorite = true),
            Item("Cloud"), Item("Apps"), Item("Shop", uses = 5.0))
        assertEquals(listOf("Work", "Mail", "Bank", "Shop", "Apps", "Cloud"), order(items, ListSort.MOST_USED))
        // Without any use yet, it's favorites and then the names.
        assertEquals(listOf("Work", "Apps", "Bank", "Cloud", "Mail", "Shop"),
            order(items.map { Item(it.title, favorite = it.favorite) }, ListSort.MOST_USED))
    }

    @Test fun choicesMatchWindowsAndCodesAddMostUsed() {
        assertEquals(listOf(ListSort.RECENT, ListSort.NAME, ListSort.FAVORITES), ListSort.options(codes = false))
        assertEquals(ListSort.MOST_USED, ListSort.default(codes = true))
        assertTrue(ListSort.options(codes = true).containsAll(ListSort.options(codes = false)))
        assertEquals(ListSort.RECENT, ListSort.default(codes = false))
    }

    @Test fun notesKeepPinnedOnTopSoTheyOfferNoFavoritesSort() {
        assertEquals(listOf(ListSort.RECENT, ListSort.NAME), ListSort.options(codes = false, notes = true))
        // A notes list saved as "Favorites first" before pinned notes had their own group goes back to Recent first.
        assertEquals(ListSort.RECENT, ListSort.fromKey("favorites", codes = false, notes = true))
        assertEquals(ListSort.NAME, ListSort.fromKey("name", codes = false, notes = true))
    }

    @Test fun savedChoicesReadBackAndUnknownOnesFallBack() {
        // The keys are what a choice is saved as; changing one would forget everyone's choice.
        assertEquals(listOf("recent", "name", "favorites", "most_used", "suggested"), ListSort.entries.map { it.key })
        ListSort.entries.forEach { assertEquals(it, ListSort.fromKey(it.key, codes = it != ListSort.SUGGESTED, logins = it == ListSort.SUGGESTED)) }
        assertEquals(ListSort.NAME, ListSort.fromKey("name", codes = false))
        assertEquals(ListSort.RECENT, ListSort.fromKey("most_used", codes = false))
        assertEquals(ListSort.RECENT, ListSort.fromKey(null, codes = false))
        assertEquals(ListSort.MOST_USED, ListSort.fromKey("Default", codes = true))
    }

    @Test fun numbersArePaddedOnlyForComparing() {
        assertEquals("Account 00000000000000000002", ListOrder.nameKey(" Account 2 "))
        assertEquals("Plain", ListOrder.nameKey("Plain"))
        val long = "123456789012345678901234"
        assertEquals("id $long", ListOrder.nameKey("id $long"))
    }

    @Test fun shortListsComeBackAsTheyAre() {
        assertEquals(emptyList<String>(), order(emptyList(), ListSort.NAME))
        assertEquals(listOf("Only"), order(listOf(Item("Only")), ListSort.MOST_USED))
    }

    @Test fun suggestedPutsStarsThenTheFlameThenPasskeysThenNames() {
        val items = listOf(Item("Zed"), Item("Bank", passkey = true), Item("Mail", mostUsed = true, uses = 1.0),
            Item("Work", favorite = true), Item("Apple"), Item("Shop", mostUsed = true, passkey = true, uses = 9.0))
        // The flame comes before a passkey, and a flame with a passkey before a flame alone; then names, not counts.
        assertEquals(listOf("Work", "Shop", "Mail", "Bank", "Apple", "Zed"), order(items, ListSort.SUGGESTED))
    }

    @Test fun loginsOfferSuggestedFirstAndKeepAChoiceMadeBefore() {
        assertEquals(ListSort.SUGGESTED, ListSort.default(codes = false, logins = true))
        assertEquals(listOf(ListSort.SUGGESTED, ListSort.MOST_USED, ListSort.RECENT, ListSort.NAME, ListSort.FAVORITES),
            ListSort.options(codes = false, logins = true))
        assertEquals(ListSort.RECENT, ListSort.fromKey("recent", codes = false, logins = true))
        assertEquals(ListSort.SUGGESTED, ListSort.fromKey(null, codes = false, logins = true))
        // Other lists don't offer it.
        assertEquals(ListSort.RECENT, ListSort.fromKey("suggested", codes = false))
    }
}
