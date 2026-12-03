package com.privatevault.app.security

import java.util.Random
import kotlin.math.ln

/*
 * Symbol sets, minimum counts and the password builder behind the generator. Nuvori for Windows has the same
 * presets, limits and fitting rule (src/lib/generatorRules.ts), and the browser extension's sign-up generator
 * uses the same preset names ("all", "safe", "none"): keep them in step.
 *
 * Plain Kotlin with no Android types, so the unit tests run on a plain JVM.
 */

/** The symbols a generated password can use. Names are shared with Windows and the browser extension. */
object SymbolSets {
    /** Every ASCII symbol except space, in display order: the safe set first, then the rest. */
    const val ALL = "!@#$%^&*-_=+?\"'(),./:;<>[\\]`{|}~"

    /** The set Nuvori has always used. It leaves out quotes, brackets, slashes and other symbols many sites refuse. */
    const val SAFE = "!@#$%^&*-_=+?"

    const val NONE = ""

    const val DEFAULT = SAFE

    /** Preset names, in the order the generator shows them. */
    val PRESETS: Map<String, String> = linkedMapOf("all" to ALL, "safe" to SAFE, "none" to NONE)

    /** The symbols in [text] that a password can use, once each, in [ALL] order. Letters, digits, spaces and the rest are dropped. */
    fun normalize(text: String): String = ALL.filter { it in text }

    /** The preset that [set] is exactly ("none" whenever symbols are off), or "custom". */
    fun presetOf(set: String, symbolsOn: Boolean): String {
        if (!symbolsOn) return "none"
        val normalized = normalize(set)
        return PRESETS.entries.firstOrNull { it.value.isNotEmpty() && it.value == normalized }?.key ?: "custom"
    }

    /** For display: the symbols with a space between each. */
    fun spaced(set: String): String = normalize(set).toList().joinToString(" ")
}

/** One requirement of a generated password: at least [min] characters from [chars]. */
data class CharacterGroup(val chars: String, val min: Int)

object GeneratorRules {
    /** "At least N numbers" and "At least N symbols": the same range on Windows. */
    val MINIMUM_RANGE = 1..10

    /** Tries before giving up on a rule such as max-consecutive that a password can miss by chance. */
    const val MAX_TRIES = 200

    /**
     * Minimum counts that fit in [length]. While they add up to more, the largest count above 1 drops by one (of equal
     * counts, the later one); when every count is 1 or 0, the last required group drops out.
     */
    fun fitMinimums(minimums: List<Int>, length: Int): List<Int> {
        val fitted = minimums.map { it.coerceAtLeast(0) }.toMutableList()
        var total = fitted.sum()
        val limit = length.coerceAtLeast(0)
        while (total > limit) {
            var index = -1
            for (i in fitted.indices) if (fitted[i] > 1 && (index < 0 || fitted[i] >= fitted[index])) index = i
            if (index < 0) index = fitted.indexOfLast { it > 0 }
            fitted[index]--
            total--
        }
        return fitted
    }

    /**
     * A random password of [length] characters: each group's minimum drawn from that group, the rest from all groups
     * together (each character once), then a shuffle, so the required characters land at random places. Every draw is
     * uniform: [Random.nextInt] with a bound rejects the values that would favor some results, and SecureRandom is the
     * source outside tests.
     */
    fun build(groups: List<CharacterGroup>, length: Int, random: Random): String {
        val usable = groups.map { CharacterGroup(it.chars.toList().distinct().joinToString(""), it.min) }.filter { it.chars.isNotEmpty() }
        require(usable.isNotEmpty() && length > 0) { "Nothing to build a password from" }
        val pool = usable.flatMap { it.chars.toList() }.distinct()
        val minimums = fitMinimums(usable.map { it.min }, length)
        val chars = ArrayList<Char>(length)
        usable.forEachIndexed { index, group -> repeat(minimums[index]) { chars += group.chars[random.nextInt(group.chars.length)] } }
        while (chars.size < length) chars += pool[random.nextInt(pool.size)]
        // Fisher-Yates.
        for (i in chars.size - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            chars[i] = chars[j].also { chars[j] = chars[i] }
        }
        return String(chars.toCharArray())
    }

    /**
     * log2 of how many strings of [length] characters have at least minimums[i] characters from a set of sizes[i]
     * characters. The sets must not share characters. Counted exactly with exponential generating functions: the
     * coefficient of x^length in the product of (sum over n >= min of size^n x^n / n!), times length!.
     */
    fun countBits(sizes: List<Int>, minimums: List<Int>, length: Int): Double {
        require(sizes.size == minimums.size && length >= 0)
        var product = DoubleArray(length + 1).also { it[0] = 1.0 }
        sizes.forEachIndexed { index, size ->
            val series = DoubleArray(length + 1)
            var term = 1.0
            for (n in 0..length) {
                if (n > 0) term = term * size / n
                if (n >= minimums[index]) series[n] = term
            }
            val next = DoubleArray(length + 1)
            for (a in 0..length) if (product[a] != 0.0) for (b in 0..length - a) next[a + b] += product[a] * series[b]
            product = next
        }
        var factorial = 0.0
        for (n in 2..length) factorial += log2(n.toDouble())
        return log2(product[length]) + factorial
    }

    private fun log2(value: Double) = ln(value) / ln(2.0)
}
