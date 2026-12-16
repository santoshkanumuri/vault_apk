package com.privatevault.app

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import org.junit.Assert.*
import org.junit.Test

/** The same cases as Windows' `codeSite` test (src/lib/siteIcons.test.mjs), so a code shows one icon everywhere. */
class CodeIconSitesTest {
    private val code = VaultEntry(id = "c1", type = EntryType.AUTHENTICATOR, title = "GitHub")
    private val linked = VaultEntry(id = "l1", type = EntryType.PASSWORD, title = "Work", tertiaryValue = "https://github.example.org",
        linkedAuthenticatorId = "c1")
    private val sameTitle = VaultEntry(id = "l2", type = EntryType.PASSWORD, title = "github", tertiaryValue = "https://github.com/login")

    @Test fun linkedLoginThenHostIssuerThenOneSameTitleLogin() {
        assertEquals("https://github.example.org", codeIconSite(code, listOf(sameTitle, linked)))
        assertEquals("https://github.com/login", codeIconSite(code, listOf(sameTitle)))
        assertEquals("accounts.example.com", codeIconSite(code.copy(title = "accounts.example.com"), emptyList()))
        // Two logins named "GitHub" on different hosts: no guess.
        assertNull(codeIconSite(code, listOf(sameTitle, sameTitle.copy(id = "l3", tertiaryValue = "https://gitlab.com"))))
        assertNull(codeIconSite(code.copy(title = "My bank"), listOf(sameTitle)))
    }

    @Test fun codeLinkedToAnAndroidAppLoginTakesTheWebsiteItAlsoFillsOn() {
        val appLogin = VaultEntry(id = "l4", type = EntryType.PASSWORD, title = "Letterboxd",
            tertiaryValue = "android://abc@com.letterboxd.letterboxd", autofillOrigins = "https://letterboxd.com", linkedAuthenticatorId = "c2")
        val films = code.copy(id = "c2", title = "Films")
        assertEquals("https://letterboxd.com", codeIconSite(films, listOf(appLogin)))
        assertEquals(mapOf("c2" to "https://letterboxd.com"), codeIconSites(listOf(films, appLogin)))
    }

    @Test fun brandNameFindsItsFirstDomain() {
        val set = SiteIconSet(listOf(SiteIcon("Amazon Web Services", 0x232F3E, "M0 0"), SiteIcon("GitHub", 0x181717, "M0 0")),
            linkedMapOf("aws.amazon.com" to 0, "amazonaws.com" to 0, "github.com" to 1))
        assertEquals("aws.amazon.com", set.brandDomain("amazon-web services"))
        assertEquals("github.com", set.brandDomain("GitHub"))
        assertNull(set.brandDomain("My bank"))
        assertNull(set.brandDomain("  "))
    }
}
