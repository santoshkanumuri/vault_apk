package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.ln

/** Same cases and numbers as src/lib/generatorRules.test.mjs in Nuvori for Windows. */
class GeneratorRulesTest {
    private fun count(text: String, set: String) = text.count { it in set }

    @Test fun symbolPresetsAreEveryAsciiSymbolTheSetNuvoriAlwaysUsedAndNone() {
        assertEquals(32, SymbolSets.ALL.length)
        assertEquals(32, SymbolSets.ALL.toSet().size)
        for (code in 0x21..0x7E) {
            val c = code.toChar()
            assertEquals("$c", !c.isLetterOrDigit(), c in SymbolSets.ALL)
        }
        assertEquals("!@#$%^&*-_=+?", SymbolSets.SAFE)
        assertEquals(SymbolSets.SAFE, SymbolSets.DEFAULT)
        assertTrue("the safe set leads, so it shows as before", SymbolSets.ALL.startsWith(SymbolSets.SAFE))
        assertEquals("", SymbolSets.NONE)
        assertEquals(listOf("all", "safe", "none"), SymbolSets.PRESETS.keys.toList())
    }

    @Test fun aTypedSymbolSetKeepsSymbolsOnlyOnceEachInDisplayOrder() {
        assertEquals("!@~", SymbolSets.normalize("a!b!@ 9é~\t"))
        assertEquals("-_", SymbolSets.normalize("_-"))
        assertEquals("", SymbolSets.normalize("abc 123"))
        assertEquals("! @ # $ % ^ & * - _ = + ?", SymbolSets.spaced(SymbolSets.DEFAULT))
        assertEquals("all", SymbolSets.presetOf(SymbolSets.ALL, true))
        assertEquals("safe", SymbolSets.presetOf("?+=_-*&^%$#@!", true))
        assertEquals("none", SymbolSets.presetOf(SymbolSets.DEFAULT, false))
        assertEquals("custom", SymbolSets.presetOf("-_.", true))
    }

    @Test fun minimumsThatDontFitGiveWayTheLargestFirstThenTheLast() {
        assertEquals(listOf(1, 1, 3, 3), GeneratorRules.fitMinimums(listOf(1, 1, 5, 5), 8))
        assertEquals(listOf(1, 1, 4, 2), GeneratorRules.fitMinimums(listOf(1, 1, 6, 2), 8))
        assertEquals(listOf(1, 1, 1, 0), GeneratorRules.fitMinimums(listOf(1, 1, 1, 1), 3))
        assertEquals(listOf(1, 1, 10, 10), GeneratorRules.fitMinimums(listOf(1, 1, 10, 10), 64))
        assertEquals(listOf(0, 0), GeneratorRules.fitMinimums(listOf(2, 1), 0))
    }

    @Test fun builtPasswordsMeetEveryMinimumAndUseOnlyTheirGroupsCharacters() {
        val random = Random(1)
        val groups = listOf(CharacterGroup("abc", 1), CharacterGroup("0123456789", 4), CharacterGroup("-_", 2))
        repeat(2000) {
            val password = GeneratorRules.build(groups, 9, random)
            assertTrue(password, password.matches(Regex("[abc0-9_-]{9}")))
            assertTrue(password, count(password, "abc") >= 1 && count(password, "0123456789") >= 4 && count(password, "-_") >= 2)
        }
        // Too short for every minimum: the fitted ones are still met.
        repeat(200) { assertTrue(count(GeneratorRules.build(groups, 3, random), "0123456789") >= 1) }
        assertThrows(IllegalArgumentException::class.java) { GeneratorRules.build(listOf(CharacterGroup("", 1)), 8, random) }
    }

    @Test fun requiredCharactersLandAnywhereAndEveryCharacterIsAsLikelyAsTheOthers() {
        val random = Random(7)
        val lower = "abcdefghijklmnopqrstuvwxyz"
        val digits = "0123456789"
        val rounds = 20_000
        val length = 12
        val digitAt = IntArray(length)
        val seen = HashMap<Char, Int>()
        repeat(rounds) {
            val password = GeneratorRules.build(listOf(CharacterGroup(lower, 1), CharacterGroup(digits, 3)), length, random)
            password.forEachIndexed { index, c ->
                if (c in digits) digitAt[index]++
                seen[c] = (seen[c] ?: 0) + 1
            }
        }
        // 3 required digits plus 8 free places at 10 in 36: 5.22 of 12 places, 0.435 each. No place is favored.
        digitAt.forEach { assertTrue(digitAt.joinToString(), abs(it.toDouble() / rounds - 0.435) < 0.02) }
        val digitTotal = digits.sumOf { seen.getValue(it) }.toDouble()
        val letterTotal = lower.sumOf { seen.getValue(it) }.toDouble()
        digits.forEach { assertTrue("$it", abs(seen.getValue(it) / digitTotal - 0.1) < 0.01) }
        lower.forEach { assertTrue("$it", abs(seen.getValue(it) / letterTotal - 1.0 / 26) < 0.005) }
    }

    @Test fun settingsMinimumsAndTheSymbolSetShapeEveryPassword() {
        val settings = GeneratorSettings(length = 12, minDigits = 5, minSymbols = 4, symbolSet = "-_.")
        repeat(500) {
            val password = PasswordGenerator.password(settings)
            assertEquals(12, password.length)
            assertTrue(password, count(password, "23456789") >= 5)
            assertTrue(password, count(password, "-_.") >= 4)
            assertFalse(password, password.any { it in "!@#$%^&*=+?01lIO" })
        }
        assertTrue(PasswordGenerator.password(GeneratorSettings(symbols = false, symbolSet = SymbolSets.ALL)).all(Char::isLetterOrDigit))
    }

    @Test fun storedSettingsKeepAValidSymbolSetAndMinimumsThatFitTheLength() {
        val odd = GeneratorSettings(symbolSet = "abc", minDigits = 99, minSymbols = -3).normalized()
        assertEquals(SymbolSets.DEFAULT, odd.symbolSet)
        assertEquals(10, odd.minDigits)
        assertEquals(1, odd.minSymbols)
        val tight = GeneratorSettings(length = 8, minDigits = 6, minSymbols = 6).normalized()
        assertEquals(listOf(3, 3), listOf(tight.minDigits, tight.minSymbols))
        assertEquals(8, tight.requiredCount)
        // A set that's off keeps its minimum for when it's back on.
        assertEquals(9, GeneratorSettings(length = 8, digits = false, minDigits = 9).normalized().minDigits)
    }

    @Test fun strengthCountsThePasswordsThatMeetTheMinimumsTheSameNumbersAsOnWindows() {
        // Brute force: 4 characters from {a,b} and {c,d,e}, at least 1 and 2 of them: 216 + 216 = 432.
        assertEquals(ln(432.0) / ln(2.0), GeneratorRules.countBits(listOf(2, 3), listOf(1, 2), 4), 1e-9)
        fun bits(settings: GeneratorSettings) = PasswordGenerator.entropyBits(settings)
        assertEquals(122, bits(GeneratorSettings()))
        assertEquals(116, bits(GeneratorSettings(minDigits = 5, minSymbols = 5)))
        assertEquals(129, bits(GeneratorSettings(symbolSet = SymbolSets.ALL)))
        assertEquals(39, bits(GeneratorSettings(length = 8, minDigits = 4, minSymbols = 4)))
        assertEquals(92, bits(GeneratorSettings(symbolSet = "-_", length = 16)))
        assertEquals("exactly 5 bits each", 50, bits(GeneratorSettings(length = 10, uppercase = false, lowercase = false, digits = false, symbolSet = SymbolSets.ALL)))
    }
}
