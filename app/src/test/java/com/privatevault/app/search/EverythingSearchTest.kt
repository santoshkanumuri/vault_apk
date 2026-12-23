package com.privatevault.app.search

import org.junit.Assert.*
import org.junit.Test

class EverythingSearchTest {
    private fun doc(kind: SearchKind, id: String, title: String, subtitle: String = "", account: String = "",
        website: String = "", favorite: Boolean = false, changedAt: Long = 0L, openedAt: Long = 0L) =
        SearchDoc(kind, id, title, subtitle, listOfNotNull(
            WordSearch.field(title, SearchWeights.TITLE),
            WordSearch.field(account, SearchWeights.ACCOUNT),
            WordSearch.field(website, SearchWeights.WEBSITE),
        ), favorite, changedAt, openedAt)

    private val docs = listOf(
        doc(SearchKind.PASSWORDS, "p1", "Tidewater Bank", account = "asha.verma", website = "tidewater.example", changedAt = 5),
        doc(SearchKind.PASSWORDS, "p2", "Larkspur Mail", account = "asha@larkspur.example", changedAt = 9, openedAt = 300),
        doc(SearchKind.CARDS, "c1", "Everyday", account = "4242", openedAt = 200),
        doc(SearchKind.CODES, "k1", "Tidewater Bank", account = "asha.verma", openedAt = 100),
        doc(SearchKind.PASSKEYS, "x1", "tidewater.example", account = "asha.verma"),
        doc(SearchKind.SETTINGS, "Security", "Security", "Lock now, auto-lock and master password"),
        doc(SearchKind.HELP, "3", "How do I search my vault?"),
    )

    private fun ids(results: SearchResults) = results.groups.map { group -> group.kind to group.docs.map { it.id } }

    @Test fun equalMatchesPutTheFlameThenAPasskeyBeforeTheMoreRecentlyChanged() {
        fun login(id: String, changedAt: Long, mostUsed: Boolean = false, passkey: Boolean = false, title: String = "Shop") =
            SearchDoc(SearchKind.PASSWORDS, id, title, "", listOfNotNull(WordSearch.field(title, SearchWeights.TITLE)),
                changedAt = changedAt, mostUsed = mostUsed, passkey = passkey)
        val logins = listOf(login("recent", 9), login("passkey", 1, passkey = true), login("flame", 1, mostUsed = true),
            login("both", 1, mostUsed = true, passkey = true), login("longer", 99, mostUsed = true, title = "Shop Two"))
        // The match decides first: an exact title beats a longer one even with the flame.
        val order = EverythingSearch.search(logins, "shop", null).groups.single().docs.map { it.id }
        assertEquals(listOf("both", "flame", "passkey", "recent", "longer"), order)
    }

    @Test fun aBlankQueryFindsNothingAndListsNoGroups() {
        val results = EverythingSearch.search(docs, "   ", SearchKind.PASSWORDS)
        assertTrue(results.blank)
        assertEquals(0, results.total)
        assertTrue(results.groups.isEmpty())
        assertNull(results.first(null))
    }

    @Test fun resultsAreGroupedByKindWithTheScreenYouCameFromFirst() {
        val fromPasswords = EverythingSearch.search(docs, "tide", SearchKind.PASSWORDS)
        assertEquals(listOf(SearchKind.PASSWORDS to listOf("p1"), SearchKind.CODES to listOf("k1"),
            SearchKind.PASSKEYS to listOf("x1")), ids(fromPasswords))
        val fromCodes = EverythingSearch.search(docs, "tide", SearchKind.CODES)
        assertEquals(listOf(SearchKind.CODES, SearchKind.PASSWORDS, SearchKind.PASSKEYS), fromCodes.groups.map { it.kind })
        val fromPasskeys = EverythingSearch.search(docs, "tide", SearchKind.PASSKEYS)
        assertEquals(SearchKind.PASSKEYS, fromPasskeys.groups.first().kind)
        assertEquals(3, fromPasswords.total)
        assertEquals(1, fromPasswords.count(SearchKind.CODES))
        assertEquals(0, fromPasswords.count(SearchKind.CARDS))
    }

    @Test fun `the user's groups come after the kinds of items and before folders and passkeys`() {
        val order = EverythingSearch.order(null)
        assertEquals(listOf(SearchKind.AUTOFILL, SearchKind.GROUPS, SearchKind.FOLDERS, SearchKind.PASSKEYS),
            order.subList(order.indexOf(SearchKind.AUTOFILL), order.indexOf(SearchKind.PASSKEYS) + 1))
        val bank = doc(SearchKind.GROUPS, "g", "Tidewater")
        assertEquals(listOf(SearchKind.PASSWORDS, SearchKind.CODES, SearchKind.GROUPS, SearchKind.PASSKEYS),
            EverythingSearch.search(docs + bank, "tidewater", null).groups.map { it.kind })
    }

    @Test fun withNoScreenTheGroupsKeepTheirFixedOrder() {
        assertEquals(SearchKind.entries, EverythingSearch.order(null))
        val order = EverythingSearch.order(SearchKind.HELP)
        assertEquals(SearchKind.HELP, order.first())
        assertEquals(SearchKind.entries.size, order.size)
        assertEquals(SearchKind.entries.filter { it != SearchKind.HELP }, order.drop(1))
    }

    @Test fun everyWordHasToMatchSomething() {
        assertEquals(listOf("p1", "k1", "x1"), EverythingSearch.search(docs, "asha tide", null).groups.flatMap { g -> g.docs.map { it.id } })
        assertEquals(0, EverythingSearch.search(docs, "tide nothing", null).total)
        // Settings pages match their title and help answers their question.
        assertEquals(listOf("Security"), EverythingSearch.search(docs, "secur", null).groups.flatMap { g -> g.docs.map { it.id } })
        assertEquals(listOf("3"), EverythingSearch.search(docs, "search vault", null).groups.flatMap { g -> g.docs.map { it.id } })
    }

    @Test fun withinAGroupTheBestMatchComesFirstThenTheMostRecentlyChanged() {
        val logins = listOf(
            doc(SearchKind.PASSWORDS, "a", "Mail archive", account = "bank", changedAt = 50),
            doc(SearchKind.PASSWORDS, "b", "Bank of Juniper", changedAt = 1),
            doc(SearchKind.PASSWORDS, "c", "Old bank", changedAt = 10),
            doc(SearchKind.PASSWORDS, "d", "Second bank", changedAt = 20),
        )
        // The title that starts with the word wins; titles holding it beat an account holding it; ties go to newer.
        assertEquals(listOf("b", "d", "c", "a"), EverythingSearch.search(logins, "bank", null).groups.single().docs.map { it.id })
    }

    @Test fun allShowsFourRowsPerGroupAndATypeShowsEveryRow() {
        val many = (1..6).map { doc(SearchKind.NOTES, "n$it", "Recipe $it", changedAt = it.toLong()) } +
            doc(SearchKind.HELP, "h", "Recipe help")
        val results = EverythingSearch.search(many, "recipe", SearchKind.NOTES)
        assertEquals(7, results.total)
        assertEquals(listOf(SearchKind.NOTES to 4, SearchKind.HELP to 1), results.shown(null).map { it.first.kind to it.second })
        assertEquals(listOf(SearchKind.NOTES to 6), results.shown(SearchKind.NOTES).map { it.first.kind to it.second })
        assertEquals(listOf(SearchKind.HELP to 1), results.shown(SearchKind.HELP).map { it.first.kind to it.second })
        assertTrue(results.shown(SearchKind.CARDS).isEmpty())
        assertEquals("n6", results.first(null)?.id)
        assertEquals("h", results.first(SearchKind.HELP)?.id)
        assertNull(results.first(SearchKind.CARDS))
    }

    @Test fun recentlyOpenedListsOpenedItemsNewestFirst() {
        assertEquals(listOf("p2", "c1", "k1"), EverythingSearch.recentlyOpened(docs).map { it.id })
        assertEquals(listOf("p2"), EverythingSearch.recentlyOpened(docs, 1).map { it.id })
        val opened = (1..9).map { doc(SearchKind.NOTES, "n$it", "Note $it", openedAt = it.toLong()) }
        assertEquals(EverythingSearch.RECENT_LIMIT, EverythingSearch.recentlyOpened(opened).size)
        assertEquals("n9", EverythingSearch.recentlyOpened(opened).first().id)
    }

    @Test fun keysStayApartAcrossKinds() {
        val login = doc(SearchKind.PASSWORDS, "same", "A")
        val passkey = doc(SearchKind.PASSKEYS, "same", "A")
        assertNotEquals(login.key, passkey.key)
    }

    @Test fun highlightsMarkWhereEachWordStartsAWord() {
        assertEquals(listOf(0..3), EverythingSearch.highlights("Tidewater Bank", "tide"))
        assertEquals(listOf(0..3, 10..13), EverythingSearch.highlights("Tidewater Bank", "bank tide"))
        // Every place the word starts a word, after a space or a mark such as "." or "@".
        assertEquals(listOf(0..2, 8..10), EverythingSearch.highlights("Ash and ash.verma", "ash"))
        assertEquals(listOf(5..9, 11..18), EverythingSearch.highlights("asha.verma@larkspur.example", "larkspur verma"))
    }

    @Test fun aWordFoundOnlyInsideAWordHighlightsItsFirstPlace() {
        assertEquals(listOf(4..6), EverythingSearch.highlights("Fernhill Library", "hil"))
        assertEquals(listOf(7..10), EverythingSearch.highlights("Ending 4242", "4242"))
        // "42" starts the number at 7; its place inside the number at 9 is not marked.
        assertEquals(listOf(7..8), EverythingSearch.highlights("Ending 4242", "42"))
    }

    @Test fun highlightsIgnoreCaseAndAccentsAndKeepTheTextsOwnIndices() {
        assertEquals(listOf(0..3), EverythingSearch.highlights("Café Lumière", "cafe"))
        assertEquals(listOf(5..11), EverythingSearch.highlights("Café Lumière", "LUMIERE"))
        // A decomposed accent (e + combining mark) stays with its letter.
        val decomposed = "Café Bar"
        assertEquals(listOf(0..4), EverythingSearch.highlights(decomposed, "cafe"))
        assertEquals(listOf(6..8), EverythingSearch.highlights(decomposed, "bar"))
        // Greek final sigma matches either form.
        assertEquals(listOf(0..3), EverythingSearch.highlights("Οδός", "ΟΔΟΣ"))
    }

    @Test fun highlightsAreSortedAndMerged() {
        assertEquals(listOf(0..8), EverythingSearch.highlights("Tidewater", "tide tidewater"))
        assertEquals(emptyList<IntRange>(), EverythingSearch.highlights("Tidewater", "bank"))
        assertEquals(emptyList<IntRange>(), EverythingSearch.highlights("Tidewater", " "))
        assertEquals(emptyList<IntRange>(), EverythingSearch.highlights("", "tide"))
    }

    @Test fun foldedTextMapsBackToTheOriginal() {
        val folded = FoldedText.of("Ünïcödé")
        assertEquals("unicode", folded.text)
        assertEquals(0..6, folded.original(0, 7))
        assertEquals(2..3, folded.original(2, 4))
        // A character outside the basic plane counts as one.
        val emoji = FoldedText.of("a😀b")
        assertEquals(1..2, emoji.original(1, 3))
    }
}
