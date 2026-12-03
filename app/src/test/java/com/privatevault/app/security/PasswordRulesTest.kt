package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class PasswordRulesTest {
    private val upper = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private val lower = "abcdefghijklmnopqrstuvwxyz"
    private val digits = "0123456789"

    @Test fun readsApplesPasswordRules() {
        val rules = PasswordRules.parse("minlength: 8; maxlength: 16; required: lower; required: upper; required: digit; allowed: [-_.]")
        assertEquals(8, rules.minLength)
        assertEquals(16, rules.maxLength)
        assertEquals(listOf(lower, upper, digits), rules.required)
        assertEquals((lower + upper + digits + "-_.").toSet(), rules.allowed!!.toSet())
        // Only required classes: nothing else is allowed (a site that refuses symbols).
        assertEquals((lower + digits).toSet(), PasswordRules.parse("required: lower; required: digit").allowed!!.toSet())
        // No required or allowed rule: any character.
        assertNull(PasswordRules.parse("minlength: 12; max-consecutive: 2").allowed)
        assertEquals(2, PasswordRules.parse("minlength: 12; max-consecutive: 2").maxConsecutive)
        assertNull(PasswordRules.parse("required: upper; allowed: unicode").allowed)
    }

    @Test fun customClassesKeepTheirPunctuation() {
        // From Apple's examples: a class can hold commas, quotes and semicolons; "]" is literal when last.
        val rules = PasswordRules.parse("required: [-().&@?'#,/\"+]; allowed: [;]]")
        assertEquals("-().&@?'#,/\"+".toSet(), rules.required.single().toSet())
        assertTrue(rules.allowed!!.toSet().containsAll(listOf(';', ']')))
        assertEquals(1, rules.required.size)
        // Several classes in one rule are one requirement: any of them.
        assertEquals((upper + digits).toSet(), PasswordRules.parse("required: upper, digit").required.single().toSet())
        // Special is every ASCII symbol and the space.
        assertEquals((" " + SymbolSets.ALL).toSet(), PasswordRules.parse("required: special").required.single().toSet())
    }

    @Test fun ignoresWhatItDoesntKnowAndKeepsTheStrictestLimit() {
        assertEquals(PasswordRules.NONE, PasswordRules.parse(""))
        assertEquals(PasswordRules.NONE, PasswordRules.parse(null))
        assertEquals(PasswordRules.NONE, PasswordRules.parse("nonsense; colour: blue; maxlength: zero; minlength: -3"))
        val twice = PasswordRules.parse("MaxLength: 20; maxlength: 12; minlength: 6; minlength: 10; required: emoji")
        assertEquals(12, twice.maxLength)
        assertEquals(10, twice.minLength)
        assertTrue(twice.required.isEmpty())
        assertNull(twice.allowed)
    }

    @Test fun aFieldsRulesCombineItsAttributesAndTheViewsLimit() {
        assertEquals(16, PasswordRules.forField(mapOf("maxlength" to "16"), -1).maxLength)
        assertEquals(12, PasswordRules.forField(mapOf("maxlength" to "16"), 12).maxLength)
        assertEquals(10, PasswordRules.forField(mapOf("passwordrules" to "maxlength: 10;", "maxlength" to "16", "minlength" to "8"), -1).maxLength)
        assertEquals(8, PasswordRules.forField(mapOf("minlength" to " 8 "), -1).minLength)
        assertEquals(PasswordRules.NONE, PasswordRules.forField(mapOf("maxlength" to "0", "type" to "password"), -1))
        assertTrue(PasswordRules.forField(emptyMap(), -1).isEmpty)
    }

    @Test fun mergingTwoFieldsKeepsTheStricterOfEach() {
        val first = PasswordRules.parse("maxlength: 20; required: digit; allowed: lower")
        val second = PasswordRules.parse("maxlength: 16; minlength: 10; allowed: lower, upper; max-consecutive: 3")
        val both = first.merge(second)
        assertEquals(16, both.maxLength)
        assertEquals(10, both.minLength)
        assertEquals(3, both.maxConsecutive)
        assertEquals((lower + digits).toSet().intersect((lower + upper).toSet()), both.allowed!!.toSet())
        assertEquals(listOf(digits), both.required)
        assertEquals(first, first.merge(PasswordRules.NONE))
    }

    @Test fun checksAPasswordAgainstEveryRule() {
        val rules = PasswordRules.parse("minlength: 8; maxlength: 12; required: upper; required: digit; allowed: lower; max-consecutive: 2")
        assertTrue(rules.accepts("abcD3fgh"))
        assertFalse("too short", rules.accepts("abD3"))
        assertFalse("too long", rules.accepts("abcD3fghijklm"))
        assertFalse("no digit", rules.accepts("abcDefgh"))
        assertFalse("symbol not allowed", rules.accepts("abcD3fg!"))
        assertFalse("three in a row", rules.accepts("abcD3ggg"))
        assertTrue(rules.fits("123456789012"))
        assertFalse(rules.fits("1234567890123"))
        assertTrue(PasswordRules.NONE.fits("x".repeat(500)))
    }

    @Test fun lengthStaysInsideTheField() {
        assertEquals(16, PasswordRules(maxLength = 16).lengthFor(20))
        assertEquals(20, PasswordRules(maxLength = 32).lengthFor(20))
        assertEquals(24, PasswordRules(minLength = 24).lengthFor(20))
        // A minimum above the maximum: the field cuts off anything longer, so the maximum wins.
        assertEquals(10, PasswordRules(minLength = 12, maxLength = 10).lengthFor(20))
        assertEquals(6, PasswordRules(maxLength = 6).lengthFor(20))
        assertTrue(PasswordRules(minLength = 12, maxLength = 10).accepts("abcdefghij"))
    }

    @Test fun generatedPasswordsMeetTheFieldsRules() {
        val random = Random(3)
        val settings = GeneratorSettings(length = 20, minDigits = 3, minSymbols = 2)
        // Capped length, no symbols allowed: the user's symbols are left out, the rest still applies.
        val alphanumeric = PasswordRules.parse("maxlength: 12; required: lower; required: upper; required: digit")
        repeat(500) {
            val password = PasswordGenerator.passwordFor(settings, alphanumeric, random)
            assertEquals(12, password.length)
            assertTrue(password, password.all(Char::isLetterOrDigit) && password.count(Char::isDigit) >= 3)
            assertTrue(password, alphanumeric.accepts(password))
        }
        // A site that allows only some symbols and requires one: the user's set narrowed to those.
        val fewSymbols = PasswordRules.parse("maxlength: 16; required: [!#]; allowed: upper, lower, digit")
        repeat(500) {
            val password = PasswordGenerator.passwordFor(settings, fewSymbols, random)
            assertTrue(password, password.length == 16 && password.count { it in "!#" } >= 2 && password.none { it in "@$%^&*-_=+?" })
        }
        // Symbols off, but the site requires one: one is added from what it allows (never a space).
        val needsSymbol = PasswordRules.parse("required: special; allowed: upper, lower, digit; maxlength: 10")
        repeat(500) {
            val password = PasswordGenerator.passwordFor(settings.copy(symbols = false), needsSymbol, random)
            assertTrue(password, password.length == 10 && password.count { !it.isLetterOrDigit() } >= 1 && ' ' !in password)
        }
        // Digits only (a numeric PIN field) when the user has digits off: the field's characters win.
        val pin = PasswordRules.parse("allowed: digit; maxlength: 6")
        assertTrue(PasswordGenerator.passwordFor(settings.copy(digits = false), pin, random).matches(Regex("[0-9]{6}")))
        // max-consecutive is met by trying again.
        val noRepeats = PasswordRules.parse("allowed: digit; max-consecutive: 1; maxlength: 8")
        repeat(200) { assertTrue(noRepeats.accepts(PasswordGenerator.passwordFor(settings, noRepeats, random))) }
        // No rules: the user's settings as they are.
        assertEquals(20, PasswordGenerator.passwordFor(settings, PasswordRules.NONE, random).length)
        // Rules nothing can meet give up instead of looping.
        assertThrows(IllegalStateException::class.java) {
            PasswordGenerator.passwordFor(settings, PasswordRules.parse("allowed: [a]; max-consecutive: 1; maxlength: 4"), random)
        }
    }
}
