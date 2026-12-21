package com.privatevault.app.autofill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewBrowserRulesTest {
    private val chrome = "com.android.chrome"
    private val brave = "com.brave.browser"
    private val edge = "com.microsoft.emmx"
    private val beta = "com.chrome.beta"

    @Test fun theFirstCheckRecordsEveryBrowserAlreadyThereWithoutAPrompt() {
        assertTrue(NewBrowserRules.candidates(listOf(chrome, brave), null).isEmpty())
        assertEquals(setOf(chrome, brave), NewBrowserRules.firstRun(listOf(chrome, brave)))
    }

    @Test fun onlyBrowsersInstalledLaterAreAskedAbout() {
        assertEquals(listOf(brave), NewBrowserRules.candidates(listOf(chrome, brave), setOf(chrome)))
        assertTrue(NewBrowserRules.candidates(listOf(chrome), setOf(chrome, brave)).isEmpty())
    }

    @Test fun aNewBrowserWithItsOwnAutofillGetsThePrompt() {
        val decision = NewBrowserRules.decide(listOf(brave to BrowserAutofillMode.BROWSER_OWN), { true }, { true })
        assertEquals(brave, decision.prompt)
        assertTrue("recorded when the prompt shows", decision.record.isEmpty())
    }

    @Test fun aBrowserAlreadyUsingAndroidAutofillIsRecordedQuietly() {
        val decision = NewBrowserRules.decide(listOf(brave to BrowserAutofillMode.ANDROID_AUTOFILL), { true }, { true })
        assertNull(decision.prompt)
        assertEquals(setOf(brave), decision.record)
    }

    @Test fun cantTellAsksAgainNextTime() {
        val decision = NewBrowserRules.decide(listOf(edge to BrowserAutofillMode.UNKNOWN), { true }, { true })
        assertNull(decision.prompt)
        assertTrue(decision.record.isEmpty())
    }

    @Test fun anUnverifiedOrUnopenableBrowserIsRecordedQuietlyAndOnePromptAtATime() {
        val decision = NewBrowserRules.decide(listOf(beta to BrowserAutofillMode.BROWSER_OWN, brave to BrowserAutofillMode.BROWSER_OWN,
            edge to BrowserAutofillMode.BROWSER_OWN), verified = { it != beta }, canOpen = { true })
        assertEquals(brave, decision.prompt)
        assertEquals("Edge waits for the next unlock", setOf(beta), decision.record)
        val closed = NewBrowserRules.decide(listOf(brave to BrowserAutofillMode.BROWSER_OWN), { true }, { false })
        assertNull(closed.prompt)
        assertEquals(setOf(brave), closed.record)
    }
}
