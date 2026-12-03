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
 * Logins saved for an Android app ([androidPackage], [appSiteGuess]) against the shared vectors
 * (`autofill-vectors/app-login-vectors.json`, the same file as Nuvori for Windows' `src/lib/app-login-vectors.json`;
 * change it in both repositories together), and the asset links check that decides when Link is offered.
 */
class AppLoginsTest {
    private fun login(website: String, linked: String = "", type: EntryType = EntryType.PASSWORD) =
        VaultEntry(id = website, type = type, title = "t", primaryValue = "me", secondaryValue = "pw", tertiaryValue = website,
            autofillOrigins = linked)

    @Test fun everySharedVectorReadsTheSamePackageAndGuessesTheSameSite() {
        val text = requireNotNull(javaClass.classLoader?.getResource("autofill-vectors/app-login-vectors.json")).readText()
        val cases = JsonParser.parseString(text).asJsonObject.getAsJsonArray("cases")
        assertTrue(cases.size() >= 20)
        for (case in cases) {
            val o = case.asJsonObject
            val website = o.get("website").asString
            val expectedPackage = o.get("package").takeUnless { it.isJsonNull }?.asString
            val expectedSite = o.get("site").takeUnless { it.isJsonNull }?.asString
            val packageName = androidPackage(website)
            assertEquals(website, expectedPackage, packageName)
            assertEquals(website, expectedSite, packageName?.let(::appSiteGuess))
        }
    }

    @Test fun onlyALoginSavedForAnAppCountsAsAnAppLogin() {
        val app = login("android://hash@com.hulu.plus/")
        val site = login("https://www.hulu.com/login")
        assertTrue(isAndroidAppLogin(app))
        assertFalse(isAndroidAppLogin(site))
        assertFalse(isAndroidAppLogin(login("")))
        assertFalse(isAndroidAppLogin(login("android://hash@com.hulu.plus/", type = EntryType.NOTE)))
        assertEquals(listOf(app), listOf(app, site).filter { matchesLoginSource(it, LoginSource.APPS) })
        assertEquals(listOf(site), listOf(app, site).filter { matchesLoginSource(it, LoginSource.WEBSITES) })
        assertEquals(listOf(app, site), listOf(app, site).filter { matchesLoginSource(it, LoginSource.ALL) })
    }

    @Test fun anAppLoginsLogoComesFromTheWebsiteItAlsoFillsOnElseTheGuessedSite() {
        assertEquals("hulu.com", appLoginIconSite(login("android://hash@com.hulu.plus/")))
        assertEquals("https://www.hulu.com", appLoginIconSite(login("android://hash@com.hulu.plus/", "https://www.hulu.com\nhttps://auth.hulu.com")))
        assertEquals("hulu.com", appLoginIconSite(login("android://hash@com.hulu.plus/", "not a site\n")))
        assertNull(appLoginIconSite(login("android://hash@air.com.example.game/")))
        assertNull("a website login keeps its own logo", appLoginIconSite(login("https://hulu.com")))
        assertEquals("https://hulu.com", loginIconSite(login("https://hulu.com")))
    }

    // The shape hulu.com publishes, trimmed.
    private val hulu = """[
        {"relation": ["delegate_permission/common.handle_all_urls"],
         "target": {"namespace": "android_app", "package_name": "com.hulu.plus", "sha256_cert_fingerprints": ["CF:BD"]}},
        {"relation": ["delegate_permission/common.handle_all_urls"],
         "target": {"namespace": "android_app", "package_name": "com.hulu.beta", "sha256_cert_fingerprints": ["6F:88"]}}
    ]"""

    @Test fun onlyASiteThatNamesTheExactAppConfirmsIt() {
        assertTrue(assetLinksNameApp(hulu, "com.hulu.plus"))
        assertTrue(assetLinksNameApp(hulu, "com.hulu.beta"))
        assertFalse("a package must match whole", assetLinksNameApp(hulu, "com.hulu"))
        assertFalse("package names are case-sensitive", assetLinksNameApp(hulu, "COM.HULU.PLUS"))
        assertTrue(assetLinksNameApp("""[{"relation":["delegate_permission/common.get_login_creds"],"target":{"namespace":"android_app","package_name":"com.example.app"}}]""", "com.example.app"))
        assertFalse(assetLinksNameApp("""[{"relation":["delegate_permission/common.use_as_origin"],"target":{"namespace":"android_app","package_name":"com.example.app"}}]""", "com.example.app"))
        assertFalse(assetLinksNameApp("""[{"relation":["delegate_permission/common.handle_all_urls"],"target":{"namespace":"web","package_name":"com.example.app"}}]""", "com.example.app"))
        for (broken in listOf("{}", "\"text\"", """[{"relation":"delegate_permission/common.handle_all_urls"}]""", "[null]", "not json"))
            assertFalse(broken, assetLinksNameApp(broken, "com.example.app"))
    }

    @Test fun asksTheGuessedSiteThenItsWwwNameAndNothingElse() {
        val asked = mutableListOf<String>()
        fun answering(at: String?) = { host: String -> asked += host; hulu.takeIf { host == at } }
        assertEquals("https://hulu.com", confirmedAppOrigin("com.hulu.plus", answering("hulu.com")))
        assertEquals(listOf("hulu.com"), asked.toList()); asked.clear()
        assertEquals("https://www.hulu.com", confirmedAppOrigin("com.hulu.plus", answering("www.hulu.com")))
        assertEquals(listOf("hulu.com", "www.hulu.com"), asked.toList()); asked.clear()
        assertNull("the site doesn't name this app", confirmedAppOrigin("com.hulu.other", answering("hulu.com"))); asked.clear()
        assertNull("offline or no file", confirmedAppOrigin("com.hulu.plus", answering(null))); asked.clear()
        assertNull(confirmedAppOrigin("air.com.example.game", answering(null)))
        assertTrue("no guess, no request", asked.isEmpty())
    }
}
