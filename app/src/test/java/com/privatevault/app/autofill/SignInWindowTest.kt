package com.privatevault.app.autofill

import org.junit.Assert.*
import org.junit.Test

class SignInWindowTest {
    private val chrome = "f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83"
    private val firefox = "a78b62a5165b4494b2fead9e76a280d22d937fee6251aece599446b2ea319b04"
    private val unlocked = 100_000L
    private val closed = 105_000L

    private fun web(origin: String? = "https://login.example.com", packageName: String = "com.android.chrome", identity: String = chrome,
        unverified: Boolean = false, embedded: Boolean = false, codeOrNew: Boolean = false) =
        signInScope(packageName, identity, origin, unverified, embedded, codeOrNew)
    private fun app(packageName: String = "com.example.bank", identity: String = "certificate", unverified: Boolean = false,
        embedded: Boolean = false, codeOrNew: Boolean = false) = signInScope(packageName, identity, null, unverified, embedded, codeOrNew)
    private fun opened(scope: SignInScope? = web()) = SignInWindowStore<String>().apply {
        assertNotNull(open(requireNotNull(scope), "key", unlocked, closed))
    }

    @Test fun aWebsiteIsItsRegistrableDomainInOneVerifiedBrowser() {
        assertEquals(web(), web("https://www.example.com"))
        assertEquals(web("https://a.example.co.uk"), web("https://example.co.uk"))
        assertNotEquals(web(), web("https://example.net"))
        assertNotEquals(web(), web("https://example.com.attacker.test"))
        assertNotEquals(web("https://a.example.co.uk"), web("https://other.co.uk"))
        // Customers of shared hosting are separate sites.
        assertNotEquals(web("https://a.github.io"), web("https://b.github.io"))
        assertNotEquals(web(), web(packageName = "org.mozilla.firefox", identity = firefox))
    }

    @Test fun anAppIsItsPackageAndSigningIdentity() {
        assertEquals(app(), app())
        assertNotEquals(app(), app(identity = "other-certificate"))
        assertNotEquals(app(), app(packageName = "com.example.bank.fake"))
    }

    @Test fun whatNuvoriCantConfirmAlwaysAsks() {
        assertNull(web(unverified = true))
        assertNull(app(unverified = true))
        assertNull(app(embedded = true))
        assertNull(web(identity = "fake-certificate"))
        assertNull(web(packageName = "com.unknown.browser"))
        assertNull(web(origin = null))
        assertNull(web("http://login.example.com"))
        assertNull(web("https://login.example.com/path"))
        assertNull(web("https://192.168.1.2"))
        assertNull(app(identity = ""))
        assertNull(app(packageName = ""))
    }

    @Test fun codesAndNewPasswordsAlwaysAsk() {
        assertNull(web(codeOrNew = true))
        assertNull(app(codeOrNew = true))
    }

    @Test fun onlyTheSameScopeGetsTheWindow() {
        val store = opened()
        assertEquals("key", store.peek(requireNotNull(web("https://accounts.example.com")), closed + 1)?.value)
        assertNull(store.peek(requireNotNull(web("https://example.net")), closed + 1))
        assertNull(store.peek(requireNotNull(app()), closed + 1))
        assertNull(store.peek(requireNotNull(web(packageName = "org.mozilla.firefox", identity = firefox)), closed + 1))
        val native = opened(app())
        assertNull(native.peek(requireNotNull(app(packageName = "com.other")), closed + 1))
        assertNull(native.peek(requireNotNull(web()), closed + 1))
        assertNotNull(native.peek(requireNotNull(app()), closed + 1))
    }

    @Test fun itEndsAfterThirtySecondsAndUsingItNeverExtendsIt() {
        val store = opened()
        val scope = requireNotNull(web())
        assertNotNull(store.peek(scope, closed + 15_000))
        assertNotNull(store.peek(scope, closed + SIGN_IN_WINDOW_MS - 1))
        assertNull(store.peek(scope, closed + SIGN_IN_WINDOW_MS))
        // A late look drops it for good.
        assertNull(store.peek(scope, closed + 1))
        assertFalse(store.isOpen)
    }

    @Test fun aPickerLeftOpenShortensTheWindow() {
        val scope = requireNotNull(web())
        val store = SignInWindowStore<String>()
        assertEquals(unlocked + SIGN_IN_WINDOW_MAX_MS, store.open(scope, "key", unlocked, unlocked + SIGN_IN_WINDOW_MAX_MS - 5_000)?.endsAt)
        assertNull(store.open(scope, "key", unlocked, unlocked + SIGN_IN_WINDOW_MAX_MS))
        assertFalse(store.isOpen)
        // No unlock on record, or one from the future, opens nothing.
        assertNull(store.open(scope, "key", 0L, closed))
        assertNull(store.open(scope, "key", closed + 1, closed))
    }

    @Test fun autofillElsewhereEndsIt() {
        assertTrue(opened().leave("com.other", "certificate", null))
        assertTrue(opened().leave("com.android.chrome", "fake", "https://login.example.com"))
        assertTrue(opened().leave("com.android.chrome", chrome, "https://example.net"))
        assertTrue(opened(app()).leave("com.android.chrome", chrome, "https://example.com"))
        // An http page, or one whose scheme the browser leaves out, is never the sign-in's own site.
        assertTrue(opened().leave("com.android.chrome", chrome, "http://login.example.com"))
        assertTrue(opened().leave("com.android.chrome", chrome, "unknown://login.example.com"))
        val store = opened()
        assertTrue(store.leave("com.other", "certificate", null))
        // Going back does not bring it back.
        assertNull(store.peek(requireNotNull(web()), closed + 1))
        assertFalse(store.leave("com.other", "certificate", null))
    }

    @Test fun theSameSignInKeepsIt() {
        val store = opened()
        assertFalse(store.leave("com.android.chrome", chrome, "https://accounts.example.com"))
        // The next page before its password box shows: nothing to place yet, and the window still opens only for its site.
        assertFalse(store.leave("com.android.chrome", chrome, null))
        assertNotNull(store.peek(requireNotNull(web()), closed + 1))
    }

    @Test fun endingAndReplacingDropTheOldOne() {
        val store = opened()
        store.end()
        assertNull(store.peek(requireNotNull(web()), closed + 1))
        store.open(requireNotNull(web()), "first", unlocked, closed)
        store.open(requireNotNull(app()), "second", unlocked, closed)
        assertNull(store.peek(requireNotNull(web()), closed + 1))
        assertEquals("second", store.peek(requireNotNull(app()), closed + 1)?.value)
    }
}
