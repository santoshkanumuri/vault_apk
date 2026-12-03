package com.privatevault.app.security

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginWebsiteRulesTest {
    private fun login(website: String, origins: String = "", username: String = "me@example.com", id: String = website + origins) =
        VaultEntry(id = id, type = EntryType.PASSWORD, title = "Login", primaryValue = username, secondaryValue = "old-secret",
            tertiaryValue = website, autofillOrigins = origins, notes = "keep", tags = "work", linkedAuthenticatorId = "code",
            createdAt = 1L, updatedAt = 2L, sortOrder = 3L)

    @Test fun aLoginsOwnWebsiteIsHttpsOrABareHost() {
        assertEquals("https://github.com", websiteOrigin("https://github.com/login"))
        assertEquals("https://github.com", websiteOrigin(" github.com/login "))
        assertEquals("https://github.com", websiteOrigin("https://GitHub.com:443/"))
        assertEquals("https://github.com:8443", websiteOrigin("github.com:8443"))
        assertNull(websiteOrigin("http://github.com"))
        assertNull(websiteOrigin("ftp://github.com"))
        assertNull(websiteOrigin("Home router"))
        assertNull(websiteOrigin(""))
    }

    @Test fun theEditorAddsOnlyNewHttpsWebsites() {
        val main = "https://example.com/login"
        val linked = "https://id.example.com"
        assertNull(newLinkedWebsite("  ", main, linked))
        assertEquals(NewLinkedWebsite.Ready("https://accounts.example.com"), newLinkedWebsite("accounts.example.com", main, linked))
        assertEquals(NewLinkedWebsite.Ready("https://accounts.example.com"), newLinkedWebsite("https://Accounts.Example.com/sign-in?x=1", main, linked))
        assertEquals(NewLinkedWebsite.Ready("https://other.example.net"), newLinkedWebsite("other.example.net", "", ""))
        assertEquals(NewLinkedWebsite.NotHttps, newLinkedWebsite("http://accounts.example.com", main, linked))
        assertEquals(NewLinkedWebsite.NotHttps, newLinkedWebsite("javascript:alert(1)", main, linked))
        assertEquals(NewLinkedWebsite.NotHttps, newLinkedWebsite("my bank", main, linked))
        assertEquals(NewLinkedWebsite.MainWebsite, newLinkedWebsite("example.com", main, linked))
        assertEquals(NewLinkedWebsite.MainWebsite, newLinkedWebsite("https://example.com/other", "example.com", ""))
        assertEquals(NewLinkedWebsite.AlreadyLinked, newLinkedWebsite("id.example.com/x", main, linked))
        assertEquals(NewLinkedWebsite.AlreadyLinked, newLinkedWebsite("id.example.com", main, " https://id.example.com \n"))
    }

    @Test fun saveMatchesTheWebsiteLinkedWebsitesAndSameSitePages() {
        val origin = "https://accounts.example.com"
        assertEquals(SaveMatch.EXACT, browserSaveMatch(login("https://accounts.example.com/signin"), origin))
        assertEquals(SaveMatch.EXACT, browserSaveMatch(login("accounts.example.com"), origin))
        assertEquals(SaveMatch.EXACT, browserSaveMatch(login("https://example.com", "https://accounts.example.com"), origin))
        assertEquals(SaveMatch.EXACT, browserSaveMatch(login("", "https://accounts.example.com"), origin))
        // A sign-in subdomain, and the other way round.
        assertEquals(SaveMatch.SAME_SITE, browserSaveMatch(login("https://example.com/login"), origin))
        assertEquals(SaveMatch.SAME_SITE, browserSaveMatch(login("example.com"), origin))
        assertEquals(SaveMatch.SAME_SITE, browserSaveMatch(login("https://accounts.example.com"), "https://example.com"))
        assertEquals(SaveMatch.SAME_SITE, browserSaveMatch(login("https://www.example.co.uk"), "https://login.example.co.uk"))
        assertEquals(SaveMatch.SAME_SITE, browserSaveMatch(login("", "https://id.example.com"), origin))
        // The www. twin fills without asking, so saving there finds the login as exact; an http website counts as https.
        assertEquals(SaveMatch.EXACT, browserSaveMatch(login("https://example.com"), "https://www.example.com"))
        assertEquals(SaveMatch.EXACT, browserSaveMatch(login("http://accounts.example.com"), origin))
        assertEquals(SaveMatch.SAME_SITE, browserSaveMatch(login("http://example.com"), origin))
        assertEquals("https://example.com", sameSiteSavedWebsite(login("http://example.com"), origin))
    }

    @Test fun saveNeverMatchesOtherSitesHttpOrNonLogins() {
        val origin = "https://accounts.example.com"
        assertNull(browserSaveMatch(login("https://example.net"), origin))
        assertNull(browserSaveMatch(login("https://example.com.attacker.test"), origin))
        assertNull(browserSaveMatch(login(""), origin))
        // The Public Suffix List's private section keeps customers of shared hosting apart.
        assertNull(browserSaveMatch(login("https://a.github.io"), "https://b.github.io"))
        assertNull(browserSaveMatch(login("https://shop.vercel.app"), "https://phish.vercel.app"))
        assertNull(browserSaveMatch(login("https://192.168.1.2"), "https://192.168.1.3"))
        assertNull(browserSaveMatch(login("https://accounts.example.com").copy(type = EntryType.CARD), origin))
        // Only an exact https origin asks.
        assertNull(browserSaveMatch(login("https://accounts.example.com"), "http://accounts.example.com"))
        assertNull(browserSaveMatch(login("https://accounts.example.com"), "https://accounts.example.com/"))
        assertNull(browserSaveMatch(login("https://accounts.example.com"), "https://Accounts.example.com"))
    }

    @Test fun sameSiteSavedWebsiteNamesTheSavedPage() {
        assertEquals("https://example.com", sameSiteSavedWebsite(login("https://example.com/login"), "https://accounts.example.com"))
        assertEquals("https://id.example.com", sameSiteSavedWebsite(login("https://example.net", "https://id.example.com"), "https://accounts.example.com"))
        assertNull(sameSiteSavedWebsite(login("https://accounts.example.com"), "https://accounts.example.com"))
        assertNull(sameSiteSavedWebsite(login("https://example.net"), "https://accounts.example.com"))
    }

    @Test fun candidatesListTheSameAccountExactFirst() {
        val sameSite = login("https://example.com", id = "same-site")
        val linked = login("https://example.net", "https://accounts.example.com", id = "linked")
        val exact = login("https://accounts.example.com", id = "exact")
        val otherAccount = login("https://accounts.example.com", username = "someone@example.com", id = "other-account")
        val otherSite = login("https://example.org", id = "other-site")
        val noUsername = login("https://accounts.example.com", username = "", id = "no-username")
        val code = login("https://accounts.example.com", id = "code").copy(type = EntryType.AUTHENTICATOR)
        val entries = listOf(sameSite, otherSite, linked, otherAccount, exact, noUsername, code)
        fun ids(username: String, anyAccount: Boolean = false) = loginSaveCandidates(entries, "https://accounts.example.com",
            "com.android.chrome", "identity", username, anyAccount).map { it.id }

        assertEquals(listOf("linked", "exact", "same-site"), ids("me@example.com"))
        // An e-mail address in another case is the same account; other names keep their case.
        assertEquals(listOf("linked", "exact", "same-site"), ids("Me@Example.com"))
        assertEquals(listOf("other-account"), ids("someone@example.com"))
        assertEquals(emptyList<String>(), ids("me"))
        // No username for certain: every named account at this site.
        assertEquals(listOf("linked", "other-account", "exact", "same-site"), ids("", anyAccount = true))
    }

    @Test fun appCandidatesNeedTheLinkedAppIdentity() {
        val app = login("https://accounts.example.com", id = "app").copy(autofillSignatures = "com.example.app=certificate")
        val website = login("https://accounts.example.com", id = "website")
        assertEquals(listOf("app"), loginSaveCandidates(listOf(website, app), null, "com.example.app", "certificate",
            "me@example.com", anyAccount = false).map { it.id })
        assertEquals(emptyList<String>(), loginSaveCandidates(listOf(website, app), null, "com.example.app", "other-certificate",
            "me@example.com", anyAccount = false))
    }

    @Test fun anUpdateKeepsTheLoginAndLinksOnlyWhereItDidNotFillYet() {
        val origin = "https://accounts.example.com"
        val exact = login("https://accounts.example.com/signin", "https://id.example.com")
        val updated = updatedForBrowserSave(exact, origin, "new-secret", 99L)
        assertEquals(exact.copy(secondaryValue = "new-secret", updatedAt = 99L), updated)
        assertFalse(browserUpdateLinks(exact, origin))

        val linked = login("https://example.net", "https://accounts.example.com")
        assertEquals(linked.autofillOrigins, updatedForBrowserSave(linked, origin, "new-secret", 99L).autofillOrigins)
        assertFalse(browserUpdateLinks(linked, origin))

        // Another page of the same site: the update also links this one, after the existing links.
        val sameSite = login("https://example.com/login", "https://id.example.com")
        assertTrue(browserUpdateLinks(sameSite, origin))
        val linkedHere = updatedForBrowserSave(sameSite, origin, "new-secret", 99L)
        assertEquals("https://id.example.com\nhttps://accounts.example.com", linkedHere.autofillOrigins)
        assertEquals(sameSite.copy(secondaryValue = "new-secret", updatedAt = 99L, autofillOrigins = linkedHere.autofillOrigins), linkedHere)

        // A bare host, an http website and the www. twin already fill here, so the update links nothing.
        for (filling in listOf(login("accounts.example.com"), login("http://accounts.example.com"))) {
            assertFalse(browserUpdateLinks(filling, origin))
            assertEquals("", updatedForBrowserSave(filling, origin, "new-secret", 99L).autofillOrigins)
        }
        assertFalse(browserUpdateLinks(login("https://example.com"), "https://www.example.com"))
    }

    @Test fun anUpdateRefusesOtherSitesAndEmptyPasswords() {
        assertFalse(browserUpdateLinks(login("https://example.net"), "https://accounts.example.com"))
        assertThrows(IllegalArgumentException::class.java) {
            updatedForBrowserSave(login("https://example.net"), "https://accounts.example.com", "new-secret", 99L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            updatedForBrowserSave(login("https://accounts.example.com"), "https://accounts.example.com", "", 99L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            updatedForBrowserSave(login("https://a.github.io"), "https://b.github.io", "new-secret", 99L)
        }
    }
}
