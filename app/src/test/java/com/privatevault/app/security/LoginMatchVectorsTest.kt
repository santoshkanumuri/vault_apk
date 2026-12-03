package com.privatevault.app.security

import com.google.gson.JsonParser
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shared login-matching vectors (`autofill-vectors/match-vectors.json`, the same file as Nuvori for Windows'
 * `src-tauri/src/login_match.rs` tests; change it in both repositories together). Each case is a page origin, a
 * login's website and linked websites, and where the login should show: `exact`, `same-site` or `none`.
 *
 * This runs them through what autofill and the picker call for a verified browser: [loginAuthorizedForDestination]
 * (exact) and [sameSiteSavedOrigin] (same site). [LoginMatchTest] runs them through the rule itself ([loginMatch]).
 * Every case must pass.
 */
class LoginMatchVectorsTest {
    private val chrome = "com.android.chrome"
    private val chromeIdentity = "f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83"

    private data class Case(val page: String, val website: String, val linked: String, val expected: String, val note: String) {
        val key get() = "$page | $website | ${linked.replace("\r", "\\r").replace("\n", "\\n")}"
    }

    private fun cases(): List<Case> {
        val text = requireNotNull(javaClass.classLoader?.getResource("autofill-vectors/match-vectors.json")).readText()
        return JsonParser.parseString(text).asJsonArray.map { element ->
            val case = element.asJsonObject
            val login = case.getAsJsonObject("login")
            Case(case.get("page").asString, login.get("tertiaryValue").asString, login.get("autofillOrigins").asString,
                case.get("expected").asString, case.get("note").asString)
        }
    }

    private fun androidAnswer(case: Case): String {
        val entry = VaultEntry(type = EntryType.PASSWORD, title = "Login", primaryValue = "me@example.com",
            secondaryValue = "secret", tertiaryValue = case.website, autofillOrigins = case.linked)
        return when {
            loginAuthorizedForDestination(entry, chrome, chromeIdentity, case.page) -> "exact"
            sameSiteSavedOrigin(entry, chrome, chromeIdentity, case.page, embeddedWebView = false) != null -> "same-site"
            else -> "none"
        }
    }

    @Test fun androidAnswersEveryCaseAsTheSharedVectorsSay() {
        val cases = cases()
        assertTrue(cases.size >= 53)
        assertTrue(setOf("exact", "same-site", "none").containsAll(cases.map { it.expected }))
        val wrong = cases.mapNotNull { case ->
            val got = androidAnswer(case)
            if (got == case.expected) null else "${case.key}: vectors ${case.expected}, Android $got (${case.note})"
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    @Test fun anUntrustedBrowserOrAnEmbeddedViewGetsNoWebsiteMatch() {
        cases().forEach { case ->
            val entry = VaultEntry(type = EntryType.PASSWORD, title = "Login", primaryValue = "me@example.com",
                secondaryValue = "secret", tertiaryValue = case.website, autofillOrigins = case.linked)
            assertFalse(case.key, loginAuthorizedForDestination(entry, "com.fake.browser", chromeIdentity, case.page))
            assertFalse(case.key, loginAuthorizedForDestination(entry, chrome, "fake-certificate", case.page))
            assertNull(case.key, sameSiteSavedOrigin(entry, chrome, chromeIdentity, case.page, embeddedWebView = true))
        }
    }
}
