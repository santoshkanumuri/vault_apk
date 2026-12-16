package com.privatevault.app.cards

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardFormRulesTest {
    private val today = LocalDate.of(2026, 12, 16)

    @Test fun fullLengthFollowsTheNetwork() {
        assertEquals(15, fullNumberLength("American Express"))
        assertEquals(14, fullNumberLength("Diners Club"))
        assertEquals(16, fullNumberLength("RuPay"))
        assertEquals(16, fullNumberLength(""))
    }

    @Test fun suggestedNameUsesTheShortWordAndLastFour() {
        val amex = suggestedName("American Express", "378282246310005")!!
        assertEquals("Amex", amex.network)
        assertEquals("0005", amex.lastFour)
        assertEquals("", suggestedName("", "1234 5678")!!.network)
        assertNull(suggestedName("Visa", "424"))
    }

    @Test fun savedNetworkFollowsTheNumberOnlyWhenTheyAgree() {
        assertEquals("", initialTypedNetwork("Visa", "4242424242424242"))
        assertEquals("", initialTypedNetwork("VISA", "4242424242424242"))
        assertEquals("Elo", initialTypedNetwork("Elo", "6362970000457013"))
        assertEquals("Mastercard", initialTypedNetwork("Mastercard", "4242424242424242"))
        assertEquals("Elo", initialTypedNetwork("Elo", ""))
    }

    @Test fun saveWritesTypedThenDetectedAndKeepsSavedSpelling() {
        assertEquals("Elo", networkToSave(" Elo ", "4242424242424242", ""))
        assertEquals("Visa", networkToSave("", "4242424242424242", ""))
        assertEquals("VISA", networkToSave("", "4242424242424242", "VISA"))
        assertEquals("Mastercard", networkToSave("", "5555555555554444", "Visa"))
    }

    @Test fun networkFieldOpensWhenNeeded() {
        assertFalse(networkFieldOpen(false, "", "4242"))
        assertFalse(networkFieldOpen(false, "", "424242"))
        assertTrue(networkFieldOpen(true, "", "4242"))
        assertTrue(networkFieldOpen(false, "Elo", ""))
        assertTrue(networkFieldOpen(false, "", "999999"))
    }

    @Test fun typingMovesOnOnlyWhenAFieldIsComplete() {
        assertTrue(numberComplete("4242424242424242"))
        assertFalse(numberComplete("424242424242424"))
        assertFalse(numberComplete("4242424242424241"))
        assertTrue(numberComplete("378282246310005"))
        assertTrue(expiryComplete("08/29", today))
        assertTrue(expiryComplete("01/24", today))
        assertFalse(expiryComplete("13/29", today))
        assertFalse(expiryComplete("08/2", today))
    }

    @Test fun onlyNumberAndExpiryStopSave() {
        assertEquals(CardFormField.NUMBER, firstProblem("", ExpiryCheck.BAD_MONTH))
        assertEquals(CardFormField.EXPIRY, firstProblem("4242", ExpiryCheck.INCOMPLETE))
        assertNull(firstProblem("4242", ExpiryCheck.PASSED))
        assertNull(firstProblem("4242", ExpiryCheck.EMPTY))
    }

    @Test fun expiryFieldShowsSavedDigitsUntilEdited() {
        assertEquals("0829", expiryFieldDigits("8/2029", "8/2029"))
        assertEquals("082", expiryFieldDigits("08/2", "8/2029"))
        assertEquals("", expiryFieldDigits("", "8/2029"))
        assertEquals("0829", expiryFieldDigits("08/29", ""))
        assertEquals("0829", expiryDigitsOf("08/29"))
    }
}
