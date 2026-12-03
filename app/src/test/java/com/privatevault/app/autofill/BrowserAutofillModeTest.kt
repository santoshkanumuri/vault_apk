package com.privatevault.app.autofill

import com.privatevault.app.autofill.AutofillReadiness.MAIN_BROWSER_OFF
import com.privatevault.app.autofill.AutofillReadiness.READY
import com.privatevault.app.autofill.AutofillReadiness.SERVICE_OFF
import com.privatevault.app.autofill.BrowserAutofillMode.ANDROID_AUTOFILL
import com.privatevault.app.autofill.BrowserAutofillMode.BROWSER_OWN
import com.privatevault.app.autofill.BrowserAutofillMode.UNKNOWN
import com.privatevault.app.security.trustedBrowserCertificates
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAutofillModeTest {
    private val column = listOf("autofill_third_party_state")

    @Test fun documentedNamesAndAuthority() {
        assertEquals("autofill_third_party_state", THIRD_PARTY_MODE_COLUMN)
        assertEquals("autofill_third_party_mode", THIRD_PARTY_MODE_PATH)
        assertEquals("com.android.chrome.AutofillThirdPartyModeContentProvider", thirdPartyModeAuthority("com.android.chrome"))
        assertEquals("com.chrome.beta.AutofillThirdPartyModeContentProvider", thirdPartyModeAuthority("com.chrome.beta"))
        assertEquals(listOf("com.android.chrome", "com.chrome.beta", "com.brave.browser", "com.microsoft.emmx"),
            thirdPartyModeBrowsers.map { it.packageName })
    }

    @Test fun oneMeansAndroidAutofillAndZeroMeansTheBrowsersOwn() {
        assertEquals(ANDROID_AUTOFILL, browserAutofillMode(column, listOf(1L)))
        assertEquals(BROWSER_OWN, browserAutofillMode(column, listOf(0L)))
        assertEquals(ANDROID_AUTOFILL, browserAutofillMode(column, listOf(1)))
        assertEquals(BROWSER_OWN, browserAutofillMode(column, listOf(0)))
        assertEquals(ANDROID_AUTOFILL, browserAutofillMode(column, listOf(" 1 ")))
        assertEquals(BROWSER_OWN, browserAutofillMode(column, listOf("0")))
    }

    @Test fun noCursorNoRowOrMissingColumnIsCantTellNeverOff() {
        assertEquals(UNKNOWN, browserAutofillMode(null, null))
        assertEquals(UNKNOWN, browserAutofillMode(column, null))
        assertEquals(UNKNOWN, browserAutofillMode(emptyList(), emptyList()))
        assertEquals(UNKNOWN, browserAutofillMode(listOf("something_else"), listOf(0L)))
        assertEquals(UNKNOWN, browserAutofillMode(column, emptyList()))
    }

    @Test fun unexpectedValuesAreCantTell() {
        listOf<Any?>(null, 2L, -1L, "", "on", "true", 1.0, 0.0, byteArrayOf(1), true, false).forEach {
            assertEquals(it.toString(), UNKNOWN, browserAutofillMode(column, listOf(it)))
        }
    }

    @Test fun columnIsFoundByNameAnyCaseAndAnyPosition() {
        assertEquals(BROWSER_OWN, browserAutofillMode(listOf("_id", "AUTOFILL_THIRD_PARTY_STATE"), listOf(1L, 0L)))
        assertEquals(ANDROID_AUTOFILL, browserAutofillMode(listOf("_id", "autofill_third_party_state"), listOf(0L, 1L)))
    }

    @Test fun aBrowserThatDoesNotAnswerInTimeIsCantTell() {
        val never = CountDownLatch(1)
        val started = System.nanoTime()
        val modes = readModesWithTimeout(listOf("hung", "on", "off", "broken"), timeoutMs = 300) { key ->
            when (key) {
                "hung" -> { never.await(); ANDROID_AUTOFILL }
                "on" -> ANDROID_AUTOFILL
                "off" -> BROWSER_OWN
                else -> error("provider failed")
            }
        }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        assertEquals(listOf(UNKNOWN, ANDROID_AUTOFILL, BROWSER_OWN, UNKNOWN), modes)
        assertTrue("waited $elapsedMs ms", elapsedMs in 250..2_000)
    }

    @Test fun theTimeoutCoversAllBrowsersTogetherNotEachInTurn() {
        val never = CountDownLatch(1)
        val started = System.nanoTime()
        val modes = readModesWithTimeout(List(4) { it }, timeoutMs = 300) { never.await(); BROWSER_OWN }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        assertEquals(List(4) { UNKNOWN }, modes)
        assertTrue("waited $elapsedMs ms", elapsedMs < 1_000)
        assertEquals(emptyList<BrowserAutofillMode>(), readModesWithTimeout(emptyList<String>()) { ANDROID_AUTOFILL })
        assertEquals(3_000L, THIRD_PARTY_MODE_TIMEOUT_MS)
    }

    @Test fun aBrowserNuvoriCantVerifyNeverReadsAsUsesNuvori() {
        assertEquals(BrowserLine.USES_NUVORI, browserLine(ANDROID_AUTOFILL, verified = true, googleAutofill = true))
        assertEquals(BrowserLine.USES_NUVORI_UNVERIFIED, browserLine(ANDROID_AUTOFILL, verified = false, googleAutofill = true))
        assertEquals(BrowserLine.USES_GOOGLE, browserLine(BROWSER_OWN, verified = false, googleAutofill = true))
        assertEquals(BrowserLine.USES_OWN, browserLine(BROWSER_OWN, verified = true, googleAutofill = false))
        assertEquals(BrowserLine.CANT_TELL, browserLine(UNKNOWN, verified = true, googleAutofill = true))
        // Chrome Beta is checked but isn't a trusted browser, so its line can only say "asks Nuvori, but can't verify".
        assertTrue("com.chrome.beta" !in trustedBrowserCertificates)
        listOf("com.android.chrome", "com.brave.browser", "com.microsoft.emmx").forEach { assertTrue(it, it in trustedBrowserCertificates) }
    }

    @Test fun defaultBrowserIsOnlyARealHandler() {
        val handlers = setOf("com.android.chrome", "org.mozilla.firefox")
        assertEquals("org.mozilla.firefox", defaultBrowserPackage("org.mozilla.firefox", handlers))
        // No default chosen: Android resolves to its own chooser.
        assertNull(defaultBrowserPackage("android", handlers))
        assertNull(defaultBrowserPackage(null, handlers))
    }

    private fun report(pkg: String, mode: BrowserAutofillMode) = BrowserModeReport(pkg, mode)
    private val chromeOff = report("com.android.chrome", BROWSER_OWN)
    private val chromeOn = report("com.android.chrome", ANDROID_AUTOFILL)
    private val chromeUnknown = report("com.android.chrome", UNKNOWN)
    private val braveOff = report("com.brave.browser", BROWSER_OWN)
    private val braveOn = report("com.brave.browser", ANDROID_AUTOFILL)

    @Test fun neverReadyWhileNuvoriIsNotTheService() {
        assertEquals(SERVICE_OFF, autofillReadiness(false, emptyList(), null))
        assertEquals(SERVICE_OFF, autofillReadiness(false, listOf(chromeOn), "com.android.chrome"))
    }

    @Test fun readyWhenNoCheckedBrowserIsInstalled() {
        assertEquals(READY, autofillReadiness(true, emptyList(), null))
        assertEquals(READY, autofillReadiness(true, emptyList(), "org.mozilla.firefox"))
    }

    @Test fun mainBrowserDecides() {
        assertEquals(READY, autofillReadiness(true, listOf(chromeOn), "com.android.chrome"))
        assertEquals(MAIN_BROWSER_OFF, autofillReadiness(true, listOf(chromeOff), "com.android.chrome"))
        assertEquals(READY, autofillReadiness(true, listOf(chromeUnknown), "com.android.chrome"))
        // Brave is the default and uses Nuvori: ready, though Chrome (also installed) doesn't. Chrome's own line says so.
        assertEquals(READY, autofillReadiness(true, listOf(chromeOff, braveOn), "com.brave.browser"))
        assertEquals(MAIN_BROWSER_OFF, autofillReadiness(true, listOf(chromeOn, braveOff), "com.brave.browser"))
    }

    @Test fun anotherDefaultBrowserNeedsNoSwitch() {
        // Firefox or Samsung Internet ask Android Autofill directly.
        assertEquals(READY, autofillReadiness(true, listOf(chromeOff), "org.mozilla.firefox"))
        assertNull(mainCheckedBrowser(listOf(chromeOff), "org.mozilla.firefox"))
    }

    @Test fun withoutADefaultTheFirstInstalledCheckedBrowserIsMain() {
        assertEquals(MAIN_BROWSER_OFF, autofillReadiness(true, listOf(chromeOff, braveOn), null))
        assertEquals(READY, autofillReadiness(true, listOf(chromeOn, braveOff), null))
        assertEquals(braveOff, mainCheckedBrowser(listOf(braveOff), null))
    }
}
