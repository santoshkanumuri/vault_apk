package com.privatevault.app.security

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The login-matching rule itself ([loginMatch]), without the vault's data model. [LoginMatchVectorsTest] runs the same vectors through autofill's checks. */
class LoginMatchTest {
    private data class Case(val page: String, val website: String, val linked: String, val expected: String, val note: String)

    private fun cases(): List<Case> {
        val text = requireNotNull(javaClass.classLoader?.getResource("autofill-vectors/match-vectors.json")).readText()
        return JsonParser.parseString(text).asJsonArray.map { element ->
            val case = element.asJsonObject
            val login = case.getAsJsonObject("login")
            Case(case.get("page").asString, login.get("tertiaryValue").asString, login.get("autofillOrigins").asString,
                case.get("expected").asString, case.get("note").asString)
        }
    }

    private fun answer(match: LoginMatch) = when (match) {
        LoginMatch.EXACT -> "exact"
        LoginMatch.SAME_SITE -> "same-site"
        LoginMatch.NONE -> "none"
    }

    @Test fun everySharedVectorPasses() {
        val cases = cases()
        assertEquals(53, cases.size)
        val wrong = cases.mapNotNull { case ->
            val got = answer(loginMatch(case.website, case.linked, case.page))
            if (got == case.expected) null else "${case.page} | ${case.website} | ${case.linked}: expected ${case.expected}, got $got (${case.note})"
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    @Test fun aMatchNeverCrossesRegistrableDomainsOrReachesAnHttpPage() {
        val pages = cases().map { it.page }.distinct() + listOf("https://example.org", "https://www.example.net", "http://www.example.com")
        cases().forEach { case ->
            val saved = loginSiteOrigins(case.website, case.linked)
            pages.forEach { page ->
                val match = loginMatch(case.website, case.linked, page)
                if (match == LoginMatch.NONE) return@forEach
                val label = "${case.website} | ${case.linked} on $page"
                assertTrue(label, page.startsWith("https://") && httpsOrigin(page) == page)
                val site = registrableDomain(page)
                assertTrue(label, page in saved || (site != null && saved.any { registrableDomain(it) == site }))
                if (match == LoginMatch.SAME_SITE) assertEquals(label, site, registrableDomain(sameSiteLoginOrigin(case.website, case.linked, page)!!))
            }
        }
    }

    @Test fun savedWebsitesAreReadAsHttpsOriginsAndNeverDowngraded() {
        assertEquals("https://github.com", loginSiteOrigin("github.com"))
        assertEquals("https://github.com", loginSiteOrigin(" GitHub.com/login "))
        assertEquals("https://example.com:8443", loginSiteOrigin("example.com:8443/x"))
        assertEquals("https://example.com", loginSiteOrigin("http://example.com/x"))
        assertEquals("https://example.com", loginSiteOrigin("HTTP://Example.com:80"))
        assertEquals("https://example.com:8080", loginSiteOrigin("http://example.com:8080"))
        assertEquals("https://example.com:8443", loginSiteOrigin("http://example.com:8443/"))
        assertEquals("https://example.com", loginSiteOrigin("http://example.com:443"))
        assertEquals("https://example.com", loginSiteOrigin("https://example.com:443/a"))
        assertEquals("https://192.168.1.2", loginSiteOrigin("192.168.1.2"))
        for (refused in listOf("", "  ", "netflix", "My bank", "ftp://example.com", "android://hash@com.example.app/",
            "user@example.com", "https://user@example.com", "http://user:secret@example.com", "https://example.com\\@evil.test",
            "exa\tmple.com", "https://example.com.", "http://", "https://", "javascript:alert(1)", "mailto:me@example.com",
            "http://[::1]", "https://example.com:0", "https://example.com:70000")) {
            assertNull(refused, loginSiteOrigin(refused))
        }
    }

    @Test fun aUnicodeHostCountsAsItsPunycodeForm() {
        assertEquals("https://xn--bcher-kva.example", loginSiteOrigin("https://bücher.example"))
        assertEquals("https://xn--bcher-kva.example", loginSiteOrigin("https://Bücher.example/anmelden?x=ä"))
        assertEquals("https://xn--bcher-kva.example", loginSiteOrigin("BÜCHER.example"))
        assertEquals("https://xn--bcher-kva.example:8443", loginSiteOrigin("http://bücher.example:8443"))
        assertEquals("https://xn--bcher-kva.example", loginSiteOrigin("https://xn--bcher-kva.example"))
        assertEquals("https://example.com", loginSiteOrigin("https://example.com/über"))
        assertEquals(LoginMatch.EXACT, loginMatch("", "bücher.example", "https://xn--bcher-kva.example"))
        assertEquals(LoginMatch.EXACT, loginMatch("https://bücher.example", "", "https://www.xn--bcher-kva.example"))
        assertEquals(LoginMatch.SAME_SITE, loginMatch("https://bücher.example", "", "https://login.xn--bcher-kva.example"))
        // The page must already be in the ASCII form a browser reports.
        assertEquals(LoginMatch.NONE, loginMatch("https://xn--bcher-kva.example", "", "https://bücher.example"))
        // A look-alike letter is another host: Cyrillic "а" in "аpple.com" never matches apple.com.
        assertEquals(LoginMatch.NONE, loginMatch("https://аpple.com", "", "https://apple.com"))
        assertEquals(LoginMatch.NONE, loginMatch("https://apple.com", "", "https://xn--pple-43d.com"))
    }

    @Test fun aUnicodeHostThatBrowsersReadDifferentlyOrCannotConvertNeverMatches() {
        // Java converts "ß" to "ss", a browser to "xn--strae-oqa": refused instead of matching strasse.example.
        assertNull(loginSiteOrigin("https://straße.example"))
        assertEquals(LoginMatch.NONE, loginMatch("https://straße.example", "", "https://strasse.example"))
        assertNull(loginSiteOrigin("https://οδος.example"))
        assertNull(loginSiteOrigin("https://a‍b.example"))
        assertNull(loginSiteOrigin("https://a‌b.example"))
        // Characters that become "/", "@" or ":" are refused, not read as another address.
        assertNull(loginSiteOrigin("https://bank.example／.evil.example"))
        assertNull(loginSiteOrigin("https://bank.example＠evil.example"))
        assertNull(loginSiteOrigin("https://bücher.example。"))
        assertNull(loginSiteOrigin("https://ü" + "a".repeat(70) + ".example"))
        assertNull(loginSiteOrigin("https://user@bücher.example"))
        assertNull(loginSiteOrigin("https://bücher.example　/login"))
    }

    @Test fun theWwwTwinIsOnlyARegistrableDomainAndWwwOfItOnTheSamePort() {
        assertTrue(wwwTwins("https://example.com", "https://www.example.com"))
        assertTrue(wwwTwins("https://www.example.co.uk", "https://example.co.uk"))
        assertTrue(wwwTwins("https://example.com:8443", "https://www.example.com:8443"))
        assertFalse(wwwTwins("https://example.com", "https://example.com"))
        assertFalse(wwwTwins("https://example.com:8443", "https://www.example.com"))
        assertFalse(wwwTwins("https://accounts.example.com", "https://www.accounts.example.com"))
        assertFalse(wwwTwins("https://example.com", "https://www.www.example.com"))
        assertFalse(wwwTwins("https://example.com", "https://wwwexample.com"))
        assertFalse(wwwTwins("https://github.io", "https://www.github.io"))
        assertFalse(wwwTwins("https://co.uk", "https://www.co.uk"))
        assertFalse(wwwTwins("https://1.2.3.4", "https://www.1.2.3.4"))
        assertFalse(wwwTwins("http://example.com", "http://www.example.com"))
    }

    @Test fun linkedWebsitesAreReadOnePerLineLikeTheWebsite() {
        assertEquals(listOf("https://example.com", "https://id.example.net", "https://login.example.org"),
            loginSiteOrigins("example.com", " https://example.com \r\n\nhttps://id.example.net/x\nnot a site\nhttp://login.example.org\r"))
        assertTrue(loginSiteOrigins("", "").isEmpty())
        assertEquals(LoginMatch.EXACT, loginMatch("", "  https://accounts.example.net  ", "https://accounts.example.net"))
        assertEquals(LoginMatch.EXACT, loginMatch("", "http://accounts.example.net", "https://accounts.example.net"))
    }

    @Test fun sameSiteNamesTheSavedOriginAndExactWins() {
        assertEquals("https://example.com", sameSiteLoginOrigin("https://example.com/login", "https://accounts.example.net", "https://id.example.com"))
        assertEquals("https://accounts.example.net", sameSiteLoginOrigin("https://example.com/login", "https://accounts.example.net", "https://example.net"))
        assertEquals("https://www.example.com", sameSiteLoginOrigin("http://www.example.com", "", "https://login.example.com"))
        assertNull(sameSiteLoginOrigin("https://example.com", "", "https://www.example.com"))
        assertNull(sameSiteLoginOrigin("https://example.com", "", "https://example.com"))
        assertNull(sameSiteLoginOrigin("https://example.com", "", "http://login.example.com"))
        assertNull(sameSiteLoginOrigin("https://example.com", "", "https://Login.example.com"))
        assertNull(sameSiteLoginOrigin("https://192.168.1.2", "", "https://192.168.1.3"))
    }
}
