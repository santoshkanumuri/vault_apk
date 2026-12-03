package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Password health's "different sites" key ([healthSiteKey]): the scheme and the "www." twin don't make a new site. */
class PasswordHealthSitesTest {
    @Test fun httpHttpsBareAndWwwAreOneSite() {
        val websites = listOf("http://example.com", "https://example.com", "HTTPS://Example.com/login", "https://www.example.com",
            "http://www.example.com:80/", "www.example.com", "example.com/login", "https://accounts.example.com")
        websites.forEach { assertEquals(it, "example.com", healthSiteKey(it, "Example")) }
    }

    @Test fun otherSitesStayApart() {
        assertEquals("example.org", healthSiteKey("http://example.org", "Example"))
        // Private-section suffixes: two github.io sites are different sites.
        assertTrue(healthSiteKey("https://a.github.io", "A") != healthSiteKey("https://b.github.io", "B"))
    }

    @Test fun noUsableWebsiteGoesByName() {
        listOf("", "   ", "ftp://example.com", "android://com.example.app", "https://user@example.com", "localhost")
            .forEach { assertEquals(it, "name:mail", healthSiteKey(it, "  Mail ")) }
    }

    @Test fun oneLoginOnHttpAndHttpsIsNotReused() {
        val password = "shared-Pass-123!"
        val logins = listOf(
            HealthLogin("old", "Example", password, healthSiteKey("http://example.com", "Example"), 1L, null),
            HealthLogin("new", "Example", password, healthSiteKey("https://www.example.com", "Example"), 1L, null),
        )
        assertTrue(PasswordHealth.reusedGroups(logins).isEmpty())
        assertEquals(0, PasswordHealth.alsoUsedBy(password, healthSiteKey("example.com", "Example"), logins))
        val elsewhere = logins + HealthLogin("shop", "Shop", password, healthSiteKey("http://shop.example.org", "Shop"), 1L, null)
        assertEquals(listOf("new", "old", "shop"), PasswordHealth.reusedGroups(elsewhere).single().map { it.id }.sorted())
        assertEquals(3, PasswordHealth.alsoUsedBy(password, healthSiteKey("https://example.com", "Example"), elsewhere))
    }
}
