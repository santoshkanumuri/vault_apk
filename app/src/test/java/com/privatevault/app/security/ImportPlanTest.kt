package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportPlanTest {
    private val key = "JBSWY3DPEHPK3PXP"
    private val other = "KRSXG5CTMVRXEZLU"

    private fun setup(issuer: String, account: String, secret: String = key) = TotpSetup(issuer, account, secret, "SHA1", 6, 30)
    private fun saved(id: String, title: String, account: String, secret: String = key) =
        SavedCode(id, title, account, secret, "SHA1", 6, 30)

    @Test fun linksToASavedCodeSavesNewOnesOnceAndSkipsNameClashes() {
        var next = 0
        val matches = matchImportedCodes(
            listOf(saved("c1", "Mail", "me")),
            listOf(
                setup("Other name", "x"),            // same key as c1: link to it
                setup("Bank", "me", other),          // new
                setup("Shop", "me", other),          // same key as the new Bank code: saved once
                setup("mail", "ME", "MFRGGZDFMZTWQ2LK"), // c1's name with another key: skipped
            ),
        ) { "n${++next}" }
        assertEquals("c1", (matches[0] as CodeMatch.Saved).id)
        assertEquals("n1", (matches[1] as CodeMatch.New).id)
        assertEquals("n1", (matches[2] as CodeMatch.Saved).id)
        assertEquals(CodeMatch.Conflict, matches[3])
        assertEquals(listOf("c1", "n1", "n1", null), matches.map { it.linkId })
    }

    @Test fun aKeyWithOtherSettingsIsAnotherCode() {
        val matches = matchImportedCodes(listOf(saved("c1", "Mail", "me")),
            listOf(TotpSetup("Mail2", "me", key, "SHA1", 8, 30))) { "n" }
        assertTrue(matches.single() is CodeMatch.New)
    }

    @Test fun cardsMatchByNumberAndExpiry() {
        assertEquals(cardImportKey("4111 1111 1111 1111", "08/29"), cardImportKey("4111111111111111", "8/2029"))
        assertTrue(cardImportKey("4111111111111111", "08/29") != cardImportKey("4111111111111111", "08/30"))
        assertNull(cardImportKey("", "08/29"))
        val incoming = listOfNotNull(
            importedCard("A", "", "4111111111111111", "8", "2029", "", "", "", "", false),
            importedCard("B", "", "4111 1111 1111 1111", "08", "29", "", "", "", "", false),
            importedCard("C", "", "5555555555554444", "1", "30", "", "", "", "", false),
            importedCard("D", "", "4111111111111111", "9", "2031", "", "", "", "", false),
        )
        assertEquals(listOf(false, false, true, true),
            newImportedCards(listOf(SavedCard("4111111111111111", "08/29")), incoming))
    }

    @Test fun cardFieldsAreTidied() {
        assertEquals("01/30", importedCardExpiry("1", "2030"))
        assertEquals("12/27", importedCardExpiry("12", "27"))
        assertNull(importedCardExpiry("13", "27"))
        assertNull(importedCardExpiry("", "27"))
        assertNull(importedCardExpiry("Aug", "27"))
        assertEquals("American Express", importedCardNetwork("Amex", "378282246310005"))
        assertEquals("Mastercard", importedCardNetwork("Other", "5555555555554444"))
        assertEquals("Mastercard", importedCardNetwork("", "5555555555554444"))
        assertEquals("Diners Club", importedCardNetwork("Diners Club", "30569309025904"))
        assertEquals("4111111111111111", importedCardNumber(" 4111-1111 1111-1111 "))
        assertEquals("ABC 123", importedCardNumber(" ABC 123 "))
        assertNull(importedCard("A", "", "  ", "1", "30", "", "", "", "", false))
    }

    @Test fun theReviewCountsEachKind() {
        val file = PasswordImportFile(
            logins = listOf(
                ImportedLogin("Mail", "me", "pw", "https://mail.example", listOf("https://a.example", "https://b.example"),
                    favorite = true, code = setup("Mail", "me")),
                ImportedLogin("Bank", "me", "pw", "https://bank.example", code = setup("Bank", "me", other)),
            ),
            cards = listOfNotNull(
                importedCard("Saved", "", "4111111111111111", "8", "2029", "", "", "", "", true),
                importedCard("New", "", "5555555555554444", "1", "2030", "", "", "", "", false),
            ),
            separateCodes = listOf(setup("Solo", "me", "MFRGGZDFMZTWQ2LK")),
            leftOut = ImportLeftOut(secureNotes = 2),
            folders = 3,
            codesKeptInNotes = listOf(CodeSkipReason.STEAM, CodeSkipReason.HOTP, CodeSkipReason.STEAM),
            hiddenFieldsInNotes = 1,
        )
        val matches = listOf(CodeMatch.Saved("c1"), CodeMatch.Conflict, CodeMatch.New("n1", setup("Solo", "me", "MFRGGZDFMZTWQ2LK")))
        val review = importExtrasReview(file, matches, listOf(SavedCard("4111 1111 1111 1111", "08/29")))
        assertEquals(2, review.codes)
        assertEquals(1, review.newCodes)
        assertEquals(1, review.codeConflicts)
        assertEquals(1, review.separateCodes)
        assertEquals(3, review.folders)
        assertEquals(2, review.favorites)
        assertEquals(2, review.linkedWebsites)
        assertEquals(listOf(true, false), review.cards.map { it.alreadySaved })
        assertEquals(listOf(false, true), review.cards.map { it.selected })
        assertEquals(listOf("1111", "4444"), review.cards.map { it.lastDigits })
        assertEquals(1, review.selectedCards)
        assertEquals(mapOf(CodeSkipReason.STEAM to 2, CodeSkipReason.HOTP to 1), review.codesKeptInNotes)
        assertEquals(1, review.hiddenFieldsInNotes)
        assertEquals(2, review.leftOut.secureNotes)
        assertFalse(review.toString().contains("4111111111111111"))
    }
}
