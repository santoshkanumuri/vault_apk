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
