package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeToCopyTest {
    /** RFC 6238 appendix B's keys. */
    private val sha1 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    private val sha256 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQGEZA"

    @Test fun aCopyTakesTheNextCodeOnlyUnderOneAndAHalfSecondsWhateverThePeriod() {
        for (period in listOf(15, 30, 60, 90, 300)) {
            val change = (1_111_111_200L / period + 1) * period
            val current = Totp.code(sha1, "SHA1", 6, period, change - 1)
            val next = Totp.code(sha1, "SHA1", 6, period, change)
            assertNotEquals(current, next)
            for (left in listOf(period * 1000L, 5_000L, 1_501L, 1_500L)) {
                val copied = CodeToCopy.at(sha1, "SHA1", 6, period, change * 1000 - left)
                assertEquals("$period s period, $left ms left", current, copied.value)
                assertFalse(copied.isNext)
            }
            for (left in listOf(1_499L, 1_000L, 1L)) {
                val copied = CodeToCopy.at(sha1, "SHA1", 6, period, change * 1000 - left)
                assertEquals("$period s period, $left ms left", next, copied.value)
                assertTrue(copied.isNext)
            }
            // At the change, the next code is the current one: nothing special to say.
            val after = CodeToCopy.at(sha1, "SHA1", 6, period, change * 1000)
            assertEquals(next, after.value)
            assertFalse(after.isNext)
        }
    }

    @Test fun aCopyKeepsTheItemsOwnDigitsAndAlgorithm() {
        assertEquals("94287082", CodeToCopy.at(sha1, "SHA1", 8, 30, 29_000).value)
        assertEquals("46119246", CodeToCopy.at(sha256, "SHA256", 8, 30, 28_501).value)
        assertEquals("46119246", CodeToCopy.at(sha256, "SHA256", 8, 30, 57_000).value)
    }

    @Test fun aFillWaitsForTheNextCodeOnlyWhenACopyWouldTakeIt() {
        for (period in listOf(15, 30, 60, 90, 300)) {
            val change = (1_111_111_200L / period + 1) * period * 1000
            for (left in listOf(period * 1000L, 5_000L, 1_501L, 1_500L))
                assertEquals("$period s period, $left ms left", 0L, CodeToCopy.waitBeforeFillMs(change - left, period))
            for (left in listOf(1_499L, 700L, 1L)) {
                val filledAt = change - left + CodeToCopy.waitBeforeFillMs(change - left, period)
                assertTrue("$left ms left: just past the change", filledAt in change until change + 100)
                // Then it is an ordinary current code, with nearly its whole period left.
                assertEquals(0L, CodeToCopy.waitBeforeFillMs(filledAt, period))
                assertEquals(Totp.code(sha1, "SHA1", 6, period, change / 1000), Totp.code(sha1, "SHA1", 6, period, filledAt / 1000))
            }
        }
        assertEquals(0L, CodeToCopy.waitBeforeFillMs(29_000, 0))
        assertEquals("a one second code waits once, at most a second", 1_020L, CodeToCopy.waitBeforeFillMs(29_000, 1))
    }

    @Test fun badSettingsThrowAndTheCodeIsNeverPrinted() {
        assertThrows(IllegalArgumentException::class.java) { CodeToCopy.at(sha1, "SHA1", 6, 0, 29_000) }
        assertThrows(IllegalArgumentException::class.java) { CodeToCopy.at("not base32!", "SHA1", 6, 30, 29_000) }
        assertEquals("CodeToCopy(redacted)", CodeToCopy.at(sha1, "SHA1", 6, 30, 29_000).toString())
    }
}
