package com.privatevault.app.security

import com.google.gson.JsonParser
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shared login-matching vectors (`autofill-vectors/match-vectors.json`, the same file as Nuvori for Windows'
 * `src-tauri/src/login_match.rs` tests; change it in both repositories together). Each case is a page origin, a
 * login's website and linked websites, and where the login should show: `exact`, `same-site` or `none`.
 *
 * Android's matcher is [loginAuthorizedForDestination] (exact) and [sameSiteSavedOrigin] (same site) for a verified
 * browser. The file describes the shared rule that Windows adopts first (AF-2). Where Android 2.3.6 still answers
 * differently, [ANDROID_DIFFERS] records Android's answer, so this test fails both when Android drifts further and
 * when a later change makes Android agree: then remove that case from the list.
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

    @Test fun androidAnswersAsTheSharedVectorsSayExceptTheListedDifferences() {
        val cases = cases()
        assertTrue(cases.size >= 50)
        assertTrue(setOf("exact", "same-site", "none").containsAll(cases.map { it.expected }))
        val wrong = cases.mapNotNull { case ->
            val want = ANDROID_DIFFERS[case.key] ?: case.expected
            val got = androidAnswer(case)
            if (got == want) null else "${case.key}: vectors ${case.expected}, listed ${ANDROID_DIFFERS[case.key]}, Android $got (${case.note})"
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
        // Every listed difference is still in the file and still differs from it.
        val byKey = cases.associateBy { it.key }
        ANDROID_DIFFERS.forEach { (key, android) ->
            val case = requireNotNull(byKey[key]) { "No vector for listed difference $key" }
            assertTrue("$key no longer differs; remove it from ANDROID_DIFFERS", case.expected != android)
        }
    }

    private companion object {
        /** Vector key ("page | website | linked websites") to Android 2.3.6's answer, where the shared rule differs. */
        val ANDROID_DIFFERS = mapOf(
            // The website field is not trimmed for exact fills (savedLoginOrigins trims it for same-site only).
            "https://example.com |   https://example.com   | " to "none",
            // The www. twin is only same site on Android.
            "https://www.example.com | https://example.com | " to "same-site",
            "https://example.com | https://www.example.com/sign-in | " to "same-site",
            "https://www.example.co.uk | https://example.co.uk | " to "same-site",
            "https://www.example.com:8443 | https://example.com:8443 | " to "same-site",
            "https://www.example.org |  | https://example.org" to "same-site",
            // A bare host or IP address in the website is never exact on Android (a "Possible match" in the picker).
            "https://github.com | github.com | " to "none",
            "https://github.com | github.com/login | " to "none",
            "https://www.github.com | github.com | " to "same-site",
            "https://example.com:8443 | example.com:8443 | " to "none",
            "https://192.168.1.2 | 192.168.1.2 | " to "none",
            // A linked website must already be an exact https origin.
            "https://login.example.net |  | login.example.net" to "none",
            // An http website is ignored, not upgraded.
            "https://example.com | http://example.com | " to "none",
            "https://login.example.com | http://www.example.com | " to "none",
            // A Unicode website: java.net.URI finds no host in "https://bücher.example", so httpsOrigin gives null.
            "https://xn--bcher-kva.example | https://bücher.example | " to "none",
        )
    }
}
