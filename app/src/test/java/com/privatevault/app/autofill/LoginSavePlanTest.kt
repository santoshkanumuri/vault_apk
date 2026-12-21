package com.privatevault.app.autofill

import org.junit.Assert.*
import org.junit.Test

/** Which fields a login's SaveInfo watches, and what an answer to a fill request carries for the login. */
class LoginSavePlanTest {
    private fun plan(username: String? = null, previous: String? = null, password: String? = null,
        newPasswords: List<String> = emptyList(), otp: String? = null, pin: Boolean = false) =
        loginSavePlan(username, previous, password, newPasswords, otp, pin)

    @Test fun onlyThePasswordIsRequiredAndTheAccountIsOptional() {
        // An account field left empty (a sign-up by phone number, a guessed box) must not stop "Save to Nuvori?".
        assertEquals(LoginSavePlan(listOf("pw"), listOf("user"), withUsername = true), plan("user", password = "pw"))
        assertEquals(LoginSavePlan(listOf("pw"), emptyList<String>(), withUsername = false), plan(password = "pw"))
    }

    @Test fun theAccountFromAnEarlierPageIsNeverRequired() {
        // After a delayed save, the earlier page's account field is no view of the current screen: as a required field
        // Android would read it as empty and never ask. Its value still reaches the save request.
        assertEquals(LoginSavePlan(listOf("pw"), listOf("earlier"), withUsername = true), plan(previous = "earlier", password = "pw"))
        assertEquals(listOf("user", "earlier"), plan("user", previous = "earlier", password = "pw")!!.optional)
        assertEquals(listOf("user"), plan("user", previous = "user", password = "pw")!!.optional)
    }

    @Test fun aSignUpWatchesTheNewPasswordAndItsRepeat() {
        assertEquals(LoginSavePlan(listOf("new", "again"), listOf("email"), withUsername = true),
            plan("email", newPasswords = listOf("new", "again")))
        assertEquals(LoginSavePlan(listOf("new"), emptyList<String>(), withUsername = false), plan(newPasswords = listOf("new")))
    }

    @Test fun aPasswordChangeSavesTheNewPasswordNotTheCurrentOne() {
        val change = plan(password = "current", newPasswords = listOf("new", "again"))!!
        assertEquals(listOf("new", "again"), change.required)
        assertFalse("current" in change.required || "current" in change.optional)
    }

    @Test fun nothingToSave() {
        assertNull(plan("user"))
        assertNull("a code step never saves", plan("user", password = "pw", otp = "code"))
        assertNull("a lone numeric PIN is not offered", plan(password = "pin", pin = true))
        assertNotNull("a PIN with an account is a login", plan("user", password = "pin", pin = true))
        assertNotNull("so is one after an account page", plan(previous = "earlier", password = "pin", pin = true))
    }

    @Test fun anAppsOwnNewPasswordScreenIsSaveOnly() {
        assertTrue(appNewPasswordForm(null, listOf(1)))
        assertFalse("a website's new password uses the account picker", appNewPasswordForm("https://example.com", listOf(1)))
        assertFalse("a sign-in fills", appNewPasswordForm(null, emptyList<Int>()))
    }

    @Test fun anAnswerInAnotherFieldStillCarriesTheLogin() {
        // The user started in the name field of a sign-up form: Android asks again for no field it was answered for,
        // and none at all after an empty answer, so this answer must already carry the login's save.
        assertEquals(LoginAnswer(offerLogin = true, keyboard = false, watchSave = true),
            loginAnswer(elsewhere = true, unverified = false, saveOnly = false, keyboardSuggestions = true, codeOrNewPassword = false))
        assertEquals(LoginAnswer(offerLogin = false, keyboard = false, watchSave = true),
            loginAnswer(elsewhere = true, unverified = false, saveOnly = true, keyboardSuggestions = false, codeOrNewPassword = true))
        assertNull("a page Nuvori can't confirm never saves",
            loginAnswer(elsewhere = true, unverified = true, saveOnly = false, keyboardSuggestions = false, codeOrNewPassword = false))
    }

    @Test fun anAnswerInALoginField() {
        assertEquals(LoginAnswer(offerLogin = true, keyboard = true, watchSave = true),
            loginAnswer(elsewhere = false, unverified = false, saveOnly = false, keyboardSuggestions = true, codeOrNewPassword = false))
        assertEquals(LoginAnswer(offerLogin = true, keyboard = false, watchSave = true),
            loginAnswer(elsewhere = false, unverified = false, saveOnly = false, keyboardSuggestions = true, codeOrNewPassword = true))
        assertEquals(LoginAnswer(offerLogin = true, keyboard = false, watchSave = false),
            loginAnswer(elsewhere = false, unverified = true, saveOnly = false, keyboardSuggestions = false, codeOrNewPassword = false))
        // An app's sign-up read only by the unverified fallback: nothing to fill and nothing to save.
        assertEquals(LoginAnswer(offerLogin = false, keyboard = false, watchSave = false),
            loginAnswer(elsewhere = false, unverified = true, saveOnly = true, keyboardSuggestions = true, codeOrNewPassword = true))
        // An app's sign-up: nothing to fill, only the save.
        assertEquals(LoginAnswer(offerLogin = false, keyboard = false, watchSave = true),
            loginAnswer(elsewhere = false, unverified = false, saveOnly = true, keyboardSuggestions = true, codeOrNewPassword = true))
    }
}
