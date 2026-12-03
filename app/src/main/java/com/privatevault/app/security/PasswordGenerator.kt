package com.privatevault.app.security

import android.content.Context
import java.security.SecureRandom
import java.util.Random
import kotlin.math.floor
import kotlin.math.ln

/*
 * Password and passphrase generator. Nuvori for Windows has the same rules and limits
 * (src/lib/generator.ts): keep the two in step. The word list is the EFF large word list,
 * 7,776 words (assets/eff_large_wordlist.txt, see THIRD_PARTY_NOTICES.md). Symbol sets, minimum counts and the
 * password builder are in GeneratorRules.kt; a form field's limits are in PasswordRules.kt.
 */

enum class GeneratorMode { PASSWORD, PASSPHRASE }

data class GeneratorSettings(
    val mode: GeneratorMode = GeneratorMode.PASSWORD,
    /** Password mode. */
    val length: Int = 20,
    val uppercase: Boolean = true,
    val lowercase: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    /** Leaves out characters that are easy to confuse: l, I, O, 0 and 1. */
    val avoidSimilar: Boolean = true,
    /** Passphrase mode. */
    val words: Int = 5,
    val separator: String = "-",
    val capitalize: Boolean = true,
    /** Adds one digit to the end of one random word. */
    val includeNumber: Boolean = true,
    /** Password mode: the symbols used when [symbols] is on ([SymbolSets]). Never empty: "none" is [symbols] off. */
    val symbolSet: String = SymbolSets.DEFAULT,
    /** Password mode: at least this many digits and symbols, when those sets are on. */
    val minDigits: Int = 1,
    val minSymbols: Int = 1,
) {
    /**
     * Every value inside its limits, and at least one character set on. The minimums fit in the length with the
     * other chosen sets: the larger one gives way first ([GeneratorRules.fitMinimums]).
     */
    fun normalized(): GeneratorSettings {
        val clamped = copy(
            length = length.coerceIn(PasswordGenerator.LENGTH_RANGE),
            words = words.coerceIn(PasswordGenerator.WORDS_RANGE),
            separator = separator.takeIf { it in PasswordGenerator.SEPARATORS } ?: "-",
            symbolSet = SymbolSets.normalize(symbolSet).ifEmpty { SymbolSets.DEFAULT },
            minDigits = minDigits.coerceIn(GeneratorRules.MINIMUM_RANGE),
            minSymbols = minSymbols.coerceIn(GeneratorRules.MINIMUM_RANGE),
        )
        val sets = if (!uppercase && !lowercase && !digits && !symbols) clamped.copy(lowercase = true) else clamped
        val fitted = GeneratorRules.fitMinimums(listOf(if (sets.lowercase) 1 else 0, if (sets.uppercase) 1 else 0,
            if (sets.digits) sets.minDigits else 0, if (sets.symbols) sets.minSymbols else 0), sets.length)
        return sets.copy(
            minDigits = if (sets.digits) fitted[2].coerceAtLeast(1) else sets.minDigits,
            minSymbols = if (sets.symbols) fitted[3].coerceAtLeast(1) else sets.minSymbols,
        )
    }

    /** Characters the chosen sets and minimums ask for: what the "at least" counts can grow to is the length. */
    val requiredCount: Int get() = (if (lowercase) 1 else 0) + (if (uppercase) 1 else 0) +
        (if (digits) minDigits else 0) + (if (symbols) minSymbols else 0)
}

object PasswordGenerator {
    val LENGTH_RANGE = 8..64
    val WORDS_RANGE = 3..10
    val SEPARATORS = listOf("-", ".", "_", " ")
    const val WORD_COUNT = 7776

    private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val DIGITS = "0123456789"
    private const val SIMILAR = "lIO01"

    /** The chosen sets with their minimums: one of each letter case, and the chosen number of digits and symbols. */
    private fun characterGroups(settings: GeneratorSettings): List<CharacterGroup> {
        fun strip(set: String) = if (settings.avoidSimilar) set.filterNot { it in SIMILAR } else set
        return listOfNotNull(
            CharacterGroup(strip(LOWER), 1).takeIf { settings.lowercase },
            CharacterGroup(strip(UPPER), 1).takeIf { settings.uppercase },
            CharacterGroup(strip(DIGITS), settings.minDigits).takeIf { settings.digits },
            CharacterGroup(settings.symbolSet, settings.minSymbols).takeIf { settings.symbols },
        )
    }

    /**
     * A random password: the chosen minimum from each set (one of each letter case), the rest from all chosen sets,
     * then a shuffle so the required characters land at random places.
     */
    fun password(input: GeneratorSettings, random: Random = SecureRandom()): String {
        val settings = input.normalized()
        return GeneratorRules.build(characterGroups(settings), settings.length, random)
    }

    /**
     * A password for a form field with [rules] (its maxlength, minlength and passwordrules). The user's settings come
     * first; the field's limits and allowed characters win where they differ. A set the field doesn't allow is left
     * out; a character class the field requires and no chosen set covers is added. Throws when no password meets the
     * rules after [GeneratorRules.MAX_TRIES] tries (a max-consecutive rule on a tiny set, say).
     */
    fun passwordFor(input: GeneratorSettings, rules: PasswordRules, random: Random = SecureRandom()): String {
        val settings = input.copy(mode = GeneratorMode.PASSWORD).normalized()
        if (rules.isEmpty) return password(settings, random)
        // Spaces are never generated, even where a site allows them.
        val allowed = rules.allowed?.filter { it != ' ' }?.takeIf { it.isNotEmpty() }
        val groups = characterGroups(settings).mapNotNull { group ->
            val chars = if (allowed == null) group.chars else group.chars.filter { it in allowed }
            CharacterGroup(chars, group.min).takeIf { chars.isNotEmpty() }
        }.toMutableList()
        if (groups.isEmpty()) groups += CharacterGroup(requireNotNull(allowed), 1)
        for (requirement in rules.required) {
            val needed = requirement.filter { it != ' ' && (allowed == null || it in allowed) }
            if (needed.isEmpty() || groups.any { group -> group.chars.all { it in needed } }) continue
            val pool = groups.joinToString("") { it.chars }
            groups += CharacterGroup(needed.filter { it in pool }.ifEmpty { needed }, 1)
        }
        val length = rules.lengthFor(settings.length)
        repeat(GeneratorRules.MAX_TRIES) {
            val candidate = GeneratorRules.build(groups, length, random)
            if (rules.accepts(candidate)) return candidate
        }
        error("No password meets this field's rules")
    }

    /** Words picked at random from [wordList], joined by the separator. */
    fun passphrase(input: GeneratorSettings, wordList: List<String>, random: Random = SecureRandom()): String {
        require(wordList.size >= 1024) { "The word list is missing" }
        val settings = input.normalized()
        val words = MutableList(settings.words) {
            val word = wordList[random.nextInt(wordList.size)]
            if (settings.capitalize) word.replaceFirstChar(Char::uppercaseChar) else word
        }
        if (settings.includeNumber) {
            val index = random.nextInt(words.size)
            words[index] = words[index] + random.nextInt(10)
        }
        return words.joinToString(settings.separator)
    }

    fun generate(context: Context, settings: GeneratorSettings): String =
        if (settings.mode == GeneratorMode.PASSPHRASE) passphrase(settings, WordList.load(context)) else password(settings)

    /** One tap: a new password or passphrase with the settings last used on this device. */
    fun generateWithSavedSettings(context: Context): String = generate(context, GeneratorSettingsStore(context).read())

    /**
     * Autofill: a new password or passphrase with the settings last used on this device, within the field's [rules].
     * A passphrase that breaks them (too long for the field, say) gives way to a password with the same options.
     */
    fun generateForField(context: Context, rules: PasswordRules): String {
        val settings = GeneratorSettingsStore(context).read()
        if (settings.mode == GeneratorMode.PASSPHRASE) {
            val phrase = passphrase(settings, WordList.load(context))
            if (rules.accepts(phrase)) return phrase
        }
        return passwordFor(settings, rules)
    }

    /**
     * Bits of randomness in a result, rounded down. A password counts the passwords that meet the chosen sets and
     * minimums ([GeneratorRules.countBits]), so a higher minimum lowers the estimate. A passphrase counts its
     * words, plus the digit and its position.
     */
    fun entropyBits(input: GeneratorSettings, wordCount: Int = WORD_COUNT): Int {
        val settings = input.normalized()
        fun log2(value: Double) = ln(value) / ln(2.0)
        val bits = if (settings.mode == GeneratorMode.PASSPHRASE) {
            settings.words * log2(wordCount.toDouble()) +
                if (settings.includeNumber) log2(10.0) + log2(settings.words.toDouble()) else 0.0
        } else {
            val groups = characterGroups(settings)
            GeneratorRules.countBits(groups.map { it.chars.length }, GeneratorRules.fitMinimums(groups.map { it.min }, settings.length), settings.length)
        }
        // The small margin keeps an exact whole number (5 bits a character from 32 symbols, say) from rounding down.
        return floor(bits + 1e-9).toInt()
    }

    /** Below 50 bits is weak for a website password; 80 and above resists any offline attack. */
    fun strengthLabel(bits: Int): String = when {
        bits < 50 -> "Weak"
        bits < 65 -> "Fair"
        bits < 80 -> "Strong"
        else -> "Very strong"
    }
}

/** The EFF large word list, read once from the app's assets. */
object WordList {
    @Volatile private var words: List<String>? = null

    fun load(context: Context): List<String> = words ?: synchronized(this) {
        words ?: context.applicationContext.assets.open("eff_large_wordlist.txt").bufferedReader().useLines { lines ->
            lines.filter(String::isNotBlank).toList()
        }.also {
            check(it.size == PasswordGenerator.WORD_COUNT) { "The word list is damaged" }
            words = it
        }
    }
}

/** The last generator settings on this device. They are not secret and are not synced. */
class GeneratorSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("password_generator", Context.MODE_PRIVATE)

    fun read(): GeneratorSettings {
        val defaults = GeneratorSettings()
        return GeneratorSettings(
            mode = if (prefs.getString("mode", null) == "passphrase") GeneratorMode.PASSPHRASE else GeneratorMode.PASSWORD,
            length = prefs.getInt("length", defaults.length),
            uppercase = prefs.getBoolean("uppercase", defaults.uppercase),
            lowercase = prefs.getBoolean("lowercase", defaults.lowercase),
            digits = prefs.getBoolean("digits", defaults.digits),
            symbols = prefs.getBoolean("symbols", defaults.symbols),
            avoidSimilar = prefs.getBoolean("avoid_similar", defaults.avoidSimilar),
            words = prefs.getInt("words", defaults.words),
            separator = prefs.getString("separator", defaults.separator) ?: defaults.separator,
            capitalize = prefs.getBoolean("capitalize", defaults.capitalize),
            includeNumber = prefs.getBoolean("include_number", defaults.includeNumber),
            symbolSet = prefs.getString("symbol_set", defaults.symbolSet) ?: defaults.symbolSet,
            minDigits = prefs.getInt("min_digits", defaults.minDigits),
            minSymbols = prefs.getInt("min_symbols", defaults.minSymbols),
        ).normalized()
    }

    fun save(input: GeneratorSettings) {
        val settings = input.normalized()
        prefs.edit()
            .putString("mode", if (settings.mode == GeneratorMode.PASSPHRASE) "passphrase" else "password")
            .putInt("length", settings.length)
            .putBoolean("uppercase", settings.uppercase)
            .putBoolean("lowercase", settings.lowercase)
            .putBoolean("digits", settings.digits)
            .putBoolean("symbols", settings.symbols)
            .putBoolean("avoid_similar", settings.avoidSimilar)
            .putInt("words", settings.words)
            .putString("separator", settings.separator)
            .putBoolean("capitalize", settings.capitalize)
            .putBoolean("include_number", settings.includeNumber)
            .putString("symbol_set", settings.symbolSet)
            .putInt("min_digits", settings.minDigits)
            .putInt("min_symbols", settings.minSymbols)
            .apply()
    }
}
