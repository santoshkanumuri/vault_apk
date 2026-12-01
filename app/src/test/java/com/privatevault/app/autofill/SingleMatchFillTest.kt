package com.privatevault.app.autofill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SingleMatchFillTest {
    private val plain = SingleMatchRequest(enabled = true, accountPicker = true, codeRequest = false, newPassword = false,
        unverified = false, embeddedWebView = false, signInReminder = false)

    @Test fun fillsTheOnlyLinkedLogin() {
        assertEquals("a", singleMatchToFill(plain, listOf("a"), emptyList()))
        assertEquals("a", singleMatchToFill(plain, listOf("a", "a"), emptyList()))
    }

    @Test fun showsTheListForNoneOrSeveral() {
        assertNull(singleMatchToFill(plain, emptyList(), emptyList()))
        assertNull(singleMatchToFill(plain, listOf("a", "b"), emptyList()))
        assertNull(singleMatchToFill(plain, emptyList(), listOf("c")))
    }

    @Test fun aSameSiteLoginIsAnotherChoice() {
        assertNull(singleMatchToFill(plain, listOf("a"), listOf("b")))
    }

    @Test fun everyOtherKindOfRequestKeepsTheList() {
        listOf(
            plain.copy(enabled = false),
            plain.copy(accountPicker = false),
            plain.copy(codeRequest = true),
            plain.copy(newPassword = true),
            plain.copy(unverified = true),
            plain.copy(embeddedWebView = true),
            plain.copy(signInReminder = true),
        ).forEach { assertNull(it.toString(), singleMatchToFill(it, listOf("a"), emptyList())) }
    }
}
