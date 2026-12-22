package com.privatevault.app.forms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemFormRulesTest {
    @Test fun aWebsiteBecomesAShortName() {
        assertEquals("github.com", siteName("https://www.GitHub.com/login"))
        assertEquals("example.org", siteName("example.org/path?x=1"))
        assertEquals("mail.example.com", siteName("  mail.example.com "))
        assertEquals("", siteName(" "))
    }

    @Test fun aTypedNameWinsAndAnEmptyOneUsesTheFallback() {
        assertEquals("Work GitHub", nameToSave("  Work GitHub ", "github.com"))
        assertEquals("github.com", nameToSave("", "github.com"))
        assertEquals("", nameToSave(" ", " "))
        assertEquals(120, nameToSave("", "q".repeat(200)).length)
    }

    @Test fun aLongNameIsCutToWhatTheEditorsAllow() {
        assertEquals("Mail", shortName("Mail"))
        val exact = "a".repeat(300)
        assertEquals(exact, shortName(exact))
        assertEquals(exact, shortName(exact + "b"))
        // An emoji takes two characters: one across the limit goes whole.
        val emoji = "\uD83D\uDE00"
        assertEquals("a".repeat(299), shortName("a".repeat(299) + emoji))
        assertEquals("a".repeat(298) + emoji, shortName("a".repeat(298) + emoji + emoji))
        assertEquals("a".repeat(290), shortName("a".repeat(290) + " ".repeat(20) + "b"))
    }

    @Test fun aCopysNameStaysWithinTheLimit() {
        assertEquals("Mail copy", copyName("Mail"))
        assertEquals("a".repeat(295) + " copy", copyName("a".repeat(300)))
        assertEquals("a".repeat(294) + " copy", copyName("a".repeat(294) + "\uD83D\uDE00" + "a".repeat(4)))
    }

    @Test fun codeSettingsOutsideTheirRangeCantBeUsed() {
        assertFalse(digitsUnusable("6")); assertFalse(digitsUnusable("8"))
        assertTrue(digitsUnusable("9")); assertTrue(digitsUnusable("")); assertTrue(digitsUnusable("six"))
        assertFalse(periodUnusable("30")); assertTrue(periodUnusable("0")); assertTrue(periodUnusable("301"))
    }

    @Test fun theUsualSettingsStayFolded() {
        assertTrue(usualCodeSettings("SHA1", "6", "30"))
        assertTrue(usualCodeSettings("sha1", " 6", "30 "))
        assertFalse(usualCodeSettings("SHA256", "6", "30"))
        assertFalse(usualCodeSettings("SHA1", "8", "30"))
    }
}
