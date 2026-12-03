package com.privatevault.app.security

import com.nulabinc.zxcvbn.Zxcvbn
import com.privatevault.app.security.MasterPasswordStrength.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Security review SEC-4: the rule for a new master password, with zxcvbn (nulab zxcvbn4j). The cases mirror the
 * Windows tests in src-tauri/src/master_password_rule.rs, so both apps give the same verdicts and reasons.
 */
class MasterPasswordStrengthTest {
    private val context = MasterPasswordStrength.APP_WORDS

    private fun refusedBecause(password: String, reason: Reason, inputs: List<String> = emptyList()) {
        val result = MasterPasswordStrength.check(password, inputs)
        assertFalse("$password should be refused", result.acceptable)
        assertEquals(password, reason, result.reason)
        result.score?.let { assertTrue("$password: the hint stays below Strong", it < MasterPasswordStrength.MIN_SCORE) }
    }

    private fun accepted(password: String, inputs: List<String> = emptyList()) {
        val result = MasterPasswordStrength.check(password, inputs)
        assertTrue("$password should pass", result.acceptable)
        assertNull(password, result.reason)
        assertTrue(password, result.score!! >= MasterPasswordStrength.MIN_SCORE)
    }

    @Test fun aCommonWordWithAYearAndSymbolsIsRefused() {
        // zxcvbn alone rates this 3 (just over 10^8 guesses with its per-part allowance); the rule counts the parts.
        assertEquals(3, Zxcvbn().measure("Summer2024!!", context).score)
        refusedBecause("Summer2024!!", Reason.WORD_AND_YEAR)
        refusedBecause("January2025$", Reason.WORD_AND_YEAR)
        refusedBecause("Liverpool1892!", Reason.WORD_AND_YEAR)
        refusedBecause("Chelsea2025!!", Reason.WORD_AND_YEAR)
        refusedBecause("Butterfly2024!!", Reason.WORD_AND_YEAR)
        refusedBecause("Michael1985!!", Reason.WORD_AND_YEAR)
    }

    @Test fun aCommonPasswordWithSmallChangesIsRefused() {
        // Under 12 characters: the length is named first.
        refusedBecause("Password1!", Reason.TOO_SHORT)
        refusedBecause("Password123!", Reason.WORD_AND_NUMBERS)
        refusedBecause("Welcome123456", Reason.WORD_AND_NUMBERS)
        refusedBecause("P@ssw0rd2024!", Reason.WORD_AND_YEAR)
        refusedBecause("qwertyuiop123", Reason.COMMON_PASSWORD)
        refusedBecause("Mustang67GT!", Reason.COMMON_WITH_CHANGES)
        refusedBecause("drowssap1234!", Reason.WORD_AND_NUMBERS)
    }

    @Test fun patternsAreNamed() {
        refusedBecause("abcdefghijklm", Reason.SEQUENCE)
        refusedBecause("aaaaaaaaaaaa", Reason.REPEATS)
        refusedBecause("hunter2hunter2", Reason.REPEATS)
        refusedBecause("qwertyuiop[]", Reason.KEYBOARD)
        refusedBecause("asdfghjkl;lkjhgfdsa", Reason.KEYBOARD)
        refusedBecause("12/25/1990abcd", Reason.DATES)
        refusedBecause("smithjones1985", Reason.NAMES)
        refusedBecause("Nuvori2024!!", Reason.PERSONAL)
        refusedBecause("Short1!", Reason.TOO_SHORT)
        refusedBecause("", Reason.TOO_SHORT)
    }

    @Test fun theAppNameAndTheAccountCountAsKnownWords() {
        val inputs = listOf("Jamie Doe", "jamie.doe@example.com")
        assertEquals(
            listOf("nuvori", "jamie doe", "jamiedoe", "jamie", "doe", "jamie.doe@example.com", "jamie.doe"),
            MasterPasswordStrength.contextWords(inputs),
        )
        // Strong without the context, refused with it: the name is the first thing to try.
        for (password in listOf("jamie.doe.2024!", "Jamiedoe2024!!")) {
            accepted(password)
            refusedBecause(password, Reason.PERSONAL, inputs)
        }
        assertEquals(listOf("nuvori"), MasterPasswordStrength.contextWords(emptyList()))
        assertEquals(listOf("nuvori"), MasterPasswordStrength.contextWords(listOf("", "@", "  jd ")))
        assertEquals(
            listOf("nuvori", "jane.doe1985@example.com", "jane.doe1985", "janedoe1985", "jane", "doe1985"),
            MasterPasswordStrength.contextWords(listOf("  Jane.Doe1985@Example.com ")),
        )
    }

    @Test fun passphrasesOfFourRandomWordsPass() {
        val passphrases = listOf(
            "correct horse battery staple", "Abacus-Zoom7-Unit-Dad", "rainy.tuesday.vibes.lantern",
            "oyster_velvet_cactus_harbor",
            // The app's own generator: EFF words, capitals, a digit and any of its separators.
            "abacus-dwelling-tadpole-quarry", "Abacus.Dwelling.Tadpole7.Quarry",
        )
        for (password in passphrases) {
            accepted(password)
            assertTrue(password, MasterPasswordStrength.isPassphrase(password, context))
        }
    }

    @Test fun thePassphraseTestIsExact() {
        val passphrase = MasterPasswordStrength::isPassphrase
        assertTrue(passphrase("Correct-Horse-Battery7-Staple", emptyList()))
        assertTrue(passphrase("one two three four", emptyList()))
        assertTrue("pieces under three letters are ignored", passphrase("a big red dog ran far", emptyList()))
        assertTrue(passphrase("Über-Straße-Café-Piano", emptyList()))
        assertFalse("a context word doesn't count", passphrase("big red dog ran", listOf("ran")))
        assertFalse("three words", passphrase("correct horse battery", emptyList()))
        assertFalse("a word twice", passphrase("love love love you", emptyList()))
        assertFalse("a word twice in another case", passphrase("Love-LOVE-hate-you", emptyList()))
        assertFalse("one letter repeated isn't a word", passphrase("aaa bbb ccc ddd", emptyList()))
        assertFalse("no separators: one word", passphrase("CorrectHorseBatteryStaple", emptyList()))
        assertFalse(passphrase("nuvori nuvori dog cat", context))
        assertFalse(passphrase("", emptyList()))
        assertEquals(listOf("abacus", "shirt", "dwelling"), MasterPasswordStrength.passphraseWords("abacus t-shirt dwelling 42"))
    }

    @Test fun longRandomPasswordsPass() {
        for (password in listOf("x7#Kq9!vLm2@pZ4wR8", "Tq4\$wY8!zR2#mN6&", "k3J9pX2vQ8wL5zR1", "tR7#kL9\$wQ2!xZ4&vB8^")) {
            accepted(password)
            assertEquals(password, 4, MasterPasswordStrength.check(password).score)
        }
        // Random-looking but under 12 characters still fails the length.
        refusedBecause("x7#Kq9!vLm2", Reason.TOO_SHORT)
    }

    @Test fun onlyTheFirstHundredCharactersAreScored() {
        val limit = MasterPasswordStrength.MAX_SCORED_LENGTH
        assertFalse("100 characters are scored", MasterPasswordStrength.check("a".repeat(limit)).acceptable)
        assertEquals(MasterPasswordStrength.Result(true, 4, null), MasterPasswordStrength.check("a".repeat(limit + 1)))
        // Characters, not UTF-16 units: 100 emoji are still scored, and 6 emoji are too short.
        assertTrue(MasterPasswordStrength.check("😀".repeat(limit)).score!! <= 4)
        refusedBecause("😀".repeat(6), Reason.TOO_SHORT)
        assertTrue(MasterPasswordStrength.isTooShort("😀".repeat(11)))
        assertFalse(MasterPasswordStrength.isTooShort("abcdefghijkl"))
    }

    @Test fun yearsAreFourDigitsFrom1800To2099() {
        assertTrue(MasterPasswordStrength.hasYear("2024!!"))
        assertTrue(MasterPasswordStrength.hasYear("#1892"))
        assertFalse(MasterPasswordStrength.hasYear("123456"))
        assertFalse(MasterPasswordStrength.hasYear("1799"))
        assertFalse(MasterPasswordStrength.hasYear("2100"))
        assertFalse(MasterPasswordStrength.hasYear("20245"))
    }

    @Test fun scoresUseZxcvbnThresholds() {
        assertEquals(0, MasterPasswordStrength.scoreFor(1_004.0))
        assertEquals(1, MasterPasswordStrength.scoreFor(1_005.0))
        assertEquals(2, MasterPasswordStrength.scoreFor(100_000_004.0))
        assertEquals(3, MasterPasswordStrength.scoreFor(100_000_005.0))
        assertEquals(4, MasterPasswordStrength.scoreFor(10_000_000_005.0))
        assertEquals(4, MasterPasswordStrength.scoreFor(Double.POSITIVE_INFINITY))
    }

    @Test fun promptWaitsThirtyDaysAfterItShows() {
        val day = 24L * 60 * 60 * 1000
        val shown = 1_000L * day
        assertTrue(WeakMasterPasswordPromptTiming.due(0L, shown))
        assertFalse(WeakMasterPasswordPromptTiming.due(shown, shown))
        assertFalse(WeakMasterPasswordPromptTiming.due(shown, shown + 30 * day - 1))
        assertTrue(WeakMasterPasswordPromptTiming.due(shown, shown + 30 * day))
        // A clock moved back doesn't hide it for good.
        assertTrue(WeakMasterPasswordPromptTiming.due(shown, shown - day))
    }
}
