package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WebsiteLinksTest {
    @Test fun linkedWebsitesSkipsBlankLinesAndRepeats() {
        assertEquals(emptyList<String>(), linkedWebsites(""))
        assertEquals(emptyList<String>(), linkedWebsites("\n \n"))
        assertEquals(listOf("https://a.example", "https://b.example"),
            linkedWebsites("https://a.example\n\n https://b.example \nhttps://a.example\n"))
    }

    @Test fun addingAppendsOnceAndKeepsTheOtherLinesAsStored() {
        assertEquals("https://a.example", withLinkedWebsite("", "https://a.example"))
        assertEquals("https://a.example", withLinkedWebsite("https://a.example", "https://a.example"))
        // Same text as linkLoginToDestination writes: newline-separated, blank lines dropped.
        assertEquals("https://a.example\nhttps://B.example:8443\nhttps://c.example",
            withLinkedWebsite("https://a.example\n\nhttps://B.example:8443\n", "https://c.example"))
        assertThrows(IllegalArgumentException::class.java) { withLinkedWebsite("", "https://a.example\nhttps://b.example") }
        assertThrows(IllegalArgumentException::class.java) { withLinkedWebsite("", " https://a.example") }
        assertThrows(IllegalArgumentException::class.java) { withLinkedWebsite("", "") }
    }

    @Test fun removingDropsOnlyThatWebsite() {
        val stored = "https://a.example\nhttps://B.example:8443\n https://c.example"
        assertEquals("https://a.example\n https://c.example", withoutLinkedWebsite(stored, "https://B.example:8443"))
        assertEquals("https://a.example\nhttps://B.example:8443", withoutLinkedWebsite(stored, "https://c.example"))
        assertEquals(stored, withoutLinkedWebsite(stored, "https://elsewhere.example"))
        assertEquals("", withoutLinkedWebsite("https://a.example\nhttps://a.example", "https://a.example"))
    }

    @Test fun anUntouchedListRoundTrips() {
        val stored = "https://a.example\nhttps://b.example"
        assertEquals(stored, withoutLinkedWebsite(stored, "https://missing.example"))
        assertEquals(stored, withLinkedWebsite(withoutLinkedWebsite(stored, "https://b.example"), "https://b.example"))
    }

    @Test fun labelsDropOnlyTheHttpsScheme() {
        assertEquals("accounts.example.com", websiteLabel("https://accounts.example.com"))
        assertEquals("example.com:8443", websiteLabel(" https://example.com:8443 "))
        assertEquals("http://old.example", websiteLabel("http://old.example"))
    }

    @Test fun opensHttpAndHttpsAddressesAndBareHosts() {
        assertEquals("https://github.com/login", websiteToOpen("https://github.com/login"))
        assertEquals("https://github.com/login", websiteToOpen("  https://github.com/login "))
        assertEquals("https://Example.com/a?b=c#d", websiteToOpen("HTTPS://Example.com/a?b=c#d"))
        assertEquals("http://192.168.1.1", websiteToOpen("http://192.168.1.1"))
        assertEquals("https://github.com/login", websiteToOpen("github.com/login"))
        assertEquals("https://example.com:8443", websiteToOpen("example.com:8443"))
        assertEquals("https://intranet/", websiteToOpen("https://intranet/"))
    }

    @Test fun neverOpensOtherSchemesOrHiddenHosts() {
        listOf(
            "", "   ", "bank", "Home router", "javascript:alert(1)", "javascript://example.com/%0Aalert(1)",
            "intent://scan/#Intent;scheme=zxing;end", "file:///sdcard/secret.txt", "content://com.example.provider/x",
            "android-app://com.example.app", "data:text/html,<b>x</b>", "mailto:me@example.com", "ftp://example.com",
            "https://bank.example@evil.example", "user@evil.example", "https://exa mple.com", "https://example.com\\@evil.example",
            "https://", "https:///path", "https://example.com/\u0000", "https://" + "a".repeat(2050) + ".example",
        ).forEach { assertNull(it, websiteToOpen(it)) }
    }
}
