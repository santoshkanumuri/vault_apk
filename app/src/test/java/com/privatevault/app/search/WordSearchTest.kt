package com.privatevault.app.search

import org.junit.Assert.*
import org.junit.Test

/** The first two tests are Nuvori for Windows' `src/lib/text.test.mjs` cases, so both apps fold and split alike. */
class WordSearchTest {
    @Test fun foldingIgnoresCaseAndAccents() {
        assertEquals("cafe", WordSearch.fold("Café"))
        assertEquals("ecole", WordSearch.fold("ÉCOLE"))
        assertEquals("unicode", WordSearch.fold("Ünïcödé"))
        assertEquals("", WordSearch.fold(""))
        // Characters that are not accents are left as they are.
        assertEquals("straße", WordSearch.fold("Straße"))
        assertEquals("p@ssw0rd!", WordSearch.fold("P@ssw0rd!"))
        // A capital that lowercases into a letter and a mark loses the mark too.
        assertEquals("istanbul", WordSearch.fold("İstanbul"))
    }

    @Test fun aQueryBecomesTheWordsThatHaveToMatch() {
        assertEquals(listOf("bank", "card"), WordSearch.tokenize("  bank  card "))
        assertEquals(listOf("cafe", "munchen"), WordSearch.tokenize("Café Münchén"))
        assertEquals(emptyList<String>(), WordSearch.tokenize(""))
        assertEquals(emptyList<String>(), WordSearch.tokenize("   \t "))
        assertEquals(listOf("one"), WordSearch.tokenize("one"))
        // A no-break space from a paste splits words too.
        assertEquals(listOf("amazon", "john"), WordSearch.tokenize("amazon john"))
    }

    private fun item(title: String, account: String = "", website: String = "", notes: String = "") = listOfNotNull(
        WordSearch.field(title, SearchWeights.TITLE),
        WordSearch.field(account, SearchWeights.ACCOUNT),
        WordSearch.field(WordSearch.hostOf(website), SearchWeights.WEBSITE),
        WordSearch.field(notes, SearchWeights.NOTES),
    )

    private fun score(title: String, query: String, account: String = "", website: String = "", notes: String = "",
        favorite: Boolean = false) =
        WordSearch.score(item(title, account, website, notes), title, favorite, WordSearch.tokenize(query))

    @Test fun everyWordHasToMatchSomeFieldInAnyOrder() {
        // The words are in different fields, so a search for the whole text as one piece found nothing.
        assertTrue(score("Amazon", "amazon john", account = "john@example.com") > 0)
        assertTrue(score("Amazon", "john amazon", account = "john@example.com") > 0)
        assertTrue(score("Amazon", "AMAZON John", account = "john@example.com") > 0)
        assertEquals(0, score("Amazon", "amazon jane", account = "john@example.com"))
        assertEquals(0, score("Amazon", "", account = "john@example.com"))
        assertEquals(0, score("Amazon", "   ", account = "john@example.com"))
        // Accents are ignored both ways.
        assertTrue(score("Café Rio", "cafe") > 0)
        assertTrue(score("Cafe Rio", "café") > 0)
    }

    @Test fun titleRanksAboveWebsiteAboveUsernameAboveNotes() {
        assertTrue(SearchWeights.TITLE > SearchWeights.WEBSITE)
        assertTrue(SearchWeights.WEBSITE > SearchWeights.ACCOUNT)
        assertTrue(SearchWeights.ACCOUNT > SearchWeights.NOTES)
        // The same word at the start of each field.
        val inTitle = score("Google", "google")
        val inWebsite = score("Work mail", "google", website = "https://www.google.com")
        val inUsername = score("Work mail", "google", account = "google.fan@example.com")
        val inNotes = score("Work mail", "google", notes = "google sign-in")
        assertTrue("$inTitle $inWebsite $inUsername $inNotes", inTitle > inWebsite && inWebsite > inUsername && inUsername > inNotes)
        // A note that mentions the word no longer ties with the login named after it.
        assertTrue(score("Google", "google") > score("Bank", "google", notes = "google"))
    }

    @Test fun startOfFieldBeatsStartOfWordBeatsInsideAWord() {
        val start = score("Bank", "bank")
        val word = score("My bank", "bank")
        val inside = score("Superbank", "bank")
        assertTrue("$start $word $inside", start > word && word > inside && inside > 0)
        // Dots, dashes, @ and slashes start a word too.
        assertEquals(score("x", "mail", account = "a.mail"), score("x", "mail", account = "a@mail"))
        assertTrue(score("x", "mail", account = "a-mail") > score("x", "mail", account = "amail"))
    }

    @Test fun aTitleThatIsTheQueryComesFirstAndAFavoriteBreaksATie() {
        assertTrue(score("Mail", "mail") > score("Mailbox", "mail"))
        assertTrue(score("Mail box", "mail box") > score("Mail box set", "mail box"))
        assertTrue(score("Mail box set", "mail box") > score("Box mail", "mail box"))
        assertEquals(score("Mail", "mail") + 2, score("Mail", "mail", favorite = true))
    }

    @Test fun websiteHostIsReadLikeWindows() {
        assertEquals("mail.example.com", WordSearch.hostOf("https://www.mail.example.com/login?next=1"))
        assertEquals("mail.example.com", WordSearch.hostOf("mail.example.com/inbox"))
        assertEquals("example.com", WordSearch.hostOf("HTTPS://user@Example.COM:8443/a"))
        assertEquals("example.com", WordSearch.hostOf("  example.com  "))
        assertEquals("", WordSearch.hostOf(""))
        // The path isn't searched, so "login" doesn't match every sign-in page.
        assertEquals(0, score("Mail", "login", website = "https://mail.example.com/login"))
    }

    @Test fun cardsShowOnlyTheirLastFourDigits() {
        assertEquals("1234", WordSearch.cardLast4("4111 1111 1111 1234"))
        assertEquals("", WordSearch.cardLast4("123"))
        assertEquals("", WordSearch.cardLast4(""))
    }

    @Test fun blankFieldsAreLeftOut() {
        assertNull(WordSearch.field("", SearchWeights.TITLE))
        assertNull(WordSearch.field("   ", SearchWeights.NOTES))
        assertEquals("cafe", WordSearch.field("Café", SearchWeights.TITLE)?.text)
    }
}
