package com.privatevault.app.security

import java.util.Locale

/**
 * What a password field accepts: its length limits and the site's `passwordrules` attribute, in Apple's format
 * ("minlength: 8; maxlength: 16; required: lower; required: upper; required: digit; allowed: [-_.]").
 * The browser extension reads the same attribute with the same meaning. Plain Kotlin, so it runs in unit tests.
 *
 * [maxLength] and [minLength]: 0 when the field sets none. [allowed]: the characters the password may use, or null
 * for any. [required]: each set needs at least one character in the password. [maxConsecutive]: the longest run of
 * one character, 0 for no limit.
 */
data class PasswordRules(
    val minLength: Int = 0,
    val maxLength: Int = 0,
    val required: List<String> = emptyList(),
    val allowed: String? = null,
    val maxConsecutive: Int = 0,
) {
    val isEmpty: Boolean get() = this == NONE

    /** Both fields' rules at once: the shorter limit, the longer minimum, the characters both allow, every requirement. */
    fun merge(other: PasswordRules): PasswordRules = PasswordRules(
        minLength = maxOf(minLength, other.minLength),
        maxLength = listOf(maxLength, other.maxLength).filter { it > 0 }.minOrNull() ?: 0,
        required = (required + other.required).distinct(),
        allowed = when {
            allowed == null -> other.allowed
            other.allowed == null -> allowed
            else -> allowed.filter { it in other.allowed }
        },
        maxConsecutive = listOf(maxConsecutive, other.maxConsecutive).filter { it > 0 }.minOrNull() ?: 0,
    )

    /**
     * The length to generate when the user chose [preferred]: no longer than [maxLength] and no shorter than
     * [minLength]. When the two disagree the maximum wins, because the field cuts off anything longer.
     */
    fun lengthFor(preferred: Int): Int {
        var length = preferred
        if (maxLength > 0) length = minOf(length, maxLength)
        if (minLength > length) length = if (maxLength > 0) minOf(minLength, maxLength) else minLength
        return length.coerceIn(1, MAX_GENERATED_LENGTH)
    }

    /** Whether [password] meets every rule. A minimum longer than the maximum counts as the maximum. */
    fun accepts(password: String): Boolean {
        if (maxLength > 0 && password.length > maxLength) return false
        val shortest = if (maxLength > 0) minOf(minLength, maxLength) else minLength
        if (password.length < shortest) return false
        if (allowed != null && password.any { it !in allowed }) return false
        if (required.any { set -> password.none { it in set } }) return false
        if (maxConsecutive > 0) {
            var run = 0
            for (i in password.indices) {
                run = if (i > 0 && password[i] == password[i - 1]) run + 1 else 1
                if (run > maxConsecutive) return false
            }
        }
        return true
    }

    /** Whether a saved [password] fits in the field without being cut off. */
    fun fits(password: String): Boolean = maxLength <= 0 || password.length <= maxLength

    companion object {
        val NONE = PasswordRules()

        /** Longest password generated for a field whose minimum asks for more than the generator's own range. */
        const val MAX_GENERATED_LENGTH = 256

        private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
        private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
        private const val DIGIT = "0123456789"
        /** Apple's "special": every ASCII symbol and the space. */
        private const val SPECIAL = " " + SymbolSets.ALL
        private val ASCII_PRINTABLE = (0x20..0x7E).map { it.toChar() }.joinToString("")

        /**
         * Reads a passwordrules attribute. Unknown properties and classes are ignored, as in Apple's parser; a
         * repeated limit keeps the strictest value. With no `required` or `allowed` rule any character is allowed;
         * otherwise only the classes those rules name (`unicode` allows anything).
         */
        fun parse(text: String?): PasswordRules {
            if (text.isNullOrBlank() || text.length > 2000) return NONE
            var minLength = 0
            var maxLength = 0
            var maxConsecutive = 0
            val required = ArrayList<String>()
            val allowed = StringBuilder()
            var restricted = false
            var anyCharacter = false
            for (rule in splitRules(text)) {
                val colon = rule.indexOf(':')
                if (colon < 0) continue
                val name = rule.substring(0, colon).trim().lowercase(Locale.ROOT)
                val value = rule.substring(colon + 1).trim()
                fun count() = value.toIntOrNull()?.takeIf { it > 0 }
                when (name) {
                    "minlength" -> count()?.let { minLength = maxOf(minLength, it) }
                    "maxlength" -> count()?.let { maxLength = if (maxLength > 0) minOf(maxLength, it) else it }
                    "max-consecutive" -> count()?.let { maxConsecutive = if (maxConsecutive > 0) minOf(maxConsecutive, it) else it }
                    "required", "allowed" -> {
                        val classes = parseClasses(value)
                        if (classes.unicode) anyCharacter = true
                        if (classes.chars.isEmpty()) continue
                        restricted = true
                        allowed.append(classes.chars)
                        if (name == "required") required += classes.chars
                    }
                }
            }
            val allowedSet = if (!restricted || anyCharacter) null else allowed.toString().toList().distinct().joinToString("")
            return PasswordRules(minLength, maxLength, required.distinct(), allowedSet, maxConsecutive)
        }

        /**
         * A field's rules from its HTML attributes (names in lower case, as the autofill structure gives them) and the
         * view's own limit ([maxTextLength], -1 when none): `passwordrules`, `maxlength` and `minlength`.
         */
        fun forField(attributes: Map<String, String>, maxTextLength: Int): PasswordRules {
            fun number(name: String) = attributes[name]?.trim()?.toIntOrNull()?.takeIf { it > 0 }
            val limit = listOfNotNull(number("maxlength"), maxTextLength.takeIf { it > 0 }).minOrNull() ?: 0
            return parse(attributes["passwordrules"]).merge(PasswordRules(minLength = number("minlength") ?: 0, maxLength = limit))
        }

        /** Splits at semicolons outside a custom class, so "[;]" stays one class. */
        private fun splitRules(text: String): List<String> {
            val rules = ArrayList<String>()
            val current = StringBuilder()
            var inClass = false
            var index = 0
            while (index < text.length) {
                val char = text[index]
                when {
                    inClass && char == ']' -> {
                        current.append(char)
                        // "]" is literal when it is the class's last character: "[abc]]".
                        if (index + 1 < text.length && text[index + 1] == ']') { current.append(']'); index++ }
                        inClass = false
                    }
                    inClass -> current.append(char)
                    char == '[' -> { inClass = true; current.append(char) }
                    char == ';' -> { rules += current.toString(); current.clear() }
                    else -> current.append(char)
                }
                index++
            }
            rules += current.toString()
            return rules
        }

        private class Classes(val chars: String, val unicode: Boolean)

        /** "upper, digit, [-_.]": the union of the named and custom classes, ASCII printable only. */
        private fun parseClasses(value: String): Classes {
            val chars = StringBuilder()
            var unicode = false
            var index = 0
            while (index < value.length) {
                val char = value[index]
                if (char == '[') {
                    var end = value.indexOf(']', index + 1)
                    if (end < 0) end = value.length
                    else if (end + 1 < value.length && value[end + 1] == ']') end++
                    value.substring(index + 1, end).filter { it in ASCII_PRINTABLE }.let(chars::append)
                    index = end + 1
                    continue
                }
                if (char == ',' || char.isWhitespace()) { index++; continue }
                var end = index
                while (end < value.length && value[end] != ',' && !value[end].isWhitespace() && value[end] != '[') end++
                when (value.substring(index, end).lowercase(Locale.ROOT)) {
                    "upper" -> chars.append(UPPER)
                    "lower" -> chars.append(LOWER)
                    "digit" -> chars.append(DIGIT)
                    "special" -> chars.append(SPECIAL)
                    "ascii-printable" -> chars.append(ASCII_PRINTABLE)
                    "unicode" -> unicode = true
                }
                index = end
            }
            return Classes(chars.toString().toList().distinct().joinToString(""), unicode)
        }
    }
}
