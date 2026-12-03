package com.privatevault.app.security

import com.nulabinc.zxcvbn.Pattern
import com.nulabinc.zxcvbn.Strength
import com.nulabinc.zxcvbn.WipeableString
import com.nulabinc.zxcvbn.Zxcvbn
import com.nulabinc.zxcvbn.matchers.Match
import java.lang.ref.SoftReference
import java.util.Locale

/**
 * The rule for a new master password (security review SEC-4), the one entry point for every screen that sets one.
 * Nuvori for Windows has the same rule with the zxcvbn crate (src-tauri/src/master_password_rule.rs): keep the two
 * in step. Every Drive backup and export opens with the master password alone, so anyone with a copy can guess at
 * it offline for as long as they like.
 *
 * A password passes when it has at least [MIN_LENGTH] characters and either:
 * - zxcvbn rates it [MIN_SCORE] or more on its 0 to 4 scale, counting only the guesses for the parts it found
 *   ([partsScore]). zxcvbn itself adds 10,000 guesses for each part after the first, for an attacker who doesn't
 *   know how many parts there are. Cracking rules do: "Summer2024!!" (a common word, a recent year, a repeated
 *   symbol) gets just over 10^8 guesses that way, score 3, though each part is among the first an attacker tries.
 *   Without that allowance it needs about 2 million, score 2; or
 * - it is a passphrase of [MIN_PASSPHRASE_WORDS] or more words ([isPassphrase]).
 * A password longer than [MAX_SCORED_LENGTH] characters passes without scoring: zxcvbn's work grows with the length.
 * Lengths count characters (code points), as on Windows.
 *
 * [check] runs zxcvbn, which takes a moment on long input and loads its word lists on first use: call it off the
 * main thread. Nothing here logs or keeps the password; zxcvbn's own copies are wiped after each check.
 */
object MasterPasswordStrength {
    /** The same minimum as PasswordCrypto.MIN_PASSWORD_LENGTH (kept here too so the rule compiles on its own). */
    const val MIN_LENGTH = 12
    /** zxcvbn's guidance: any score below 3 should be considered too weak. */
    const val MIN_SCORE = 3
    const val MIN_PASSPHRASE_WORDS = 4
    /** A passphrase word is a run of at least this many letters. */
    const val MIN_WORD_LETTERS = 3
    const val MAX_SCORED_LENGTH = 100
    /** Always tried as the user's own words. */
    val APP_WORDS = listOf("nuvori")
    private const val MAX_INPUTS = 20
    private const val MAX_CONTEXT_WORDS = 60
    private const val MAX_CONTEXT_WORD_LENGTH = 64

    /** Why a password doesn't pass, for the plain-words hint under the field. The same reasons as on Windows. */
    enum class Reason {
        TOO_SHORT, PERSONAL, COMMON_PASSWORD, COMMON_WITH_CHANGES, WORD_AND_YEAR, WORD_AND_NUMBERS, SINGLE_WORD,
        NAMES, KEYBOARD, REPEATS, SEQUENCE, DATES, TOO_SIMPLE,
    }

    /**
     * [score] is on zxcvbn's 0 to 4 scale, as the Windows strength bar shows it: at least [MIN_SCORE] when the password
     * passes, below it when it doesn't, and null when it wasn't scored (too short, or zxcvbn couldn't run).
     * [reason] is set when it doesn't pass.
     */
    data class Result(val acceptable: Boolean, val score: Int?, val reason: Reason?)

    /** Fewer than [MIN_LENGTH] characters. */
    fun isTooShort(password: CharSequence): Boolean = characters(password) < MIN_LENGTH

    /**
     * Checks a new master password. [userInputs] are the user's own words (account emails, names; see [contextWords]);
     * "nuvori" is always added. If zxcvbn can't load its word lists, only the length counts, as before this check,
     * so that no one is locked out of setting a password.
     */
    fun check(password: CharSequence, userInputs: Collection<String> = emptyList()): Result {
        val length = characters(password)
        if (length < MIN_LENGTH) return Result(false, null, Reason.TOO_SHORT)
        if (length > MAX_SCORED_LENGTH) return Result(true, 4, null)
        val context = contextWords(userInputs)
        val text = WipeableString(password)
        var strength: Strength? = null
        try {
            strength = engine().measure(text, context)
            val score = partsScore(strength)
            if (score >= MIN_SCORE) return Result(true, score, null)
            if (isPassphrase(password, context)) return Result(true, MIN_SCORE, null)
            return Result(false, score, reason(strength.sequence, context))
        } catch (_: Exception) {
            return Result(true, null, null)
        } finally {
            strength?.wipe()
            text.wipe()
        }
    }

    /** Loads zxcvbn's word lists ahead of the first [check]. Call it off the main thread. */
    fun warmUp() { runCatching { engine() } }

    /**
     * The words zxcvbn should try first as the user's own, as on Windows: "nuvori", then each input whole, an email's
     * name part, that part with only its letters and digits, and its pieces ("jane.doe@example.com" gives
     * jane.doe@example.com, jane.doe, janedoe, jane and doe). Lower case, 3 to 64 characters, no repeats.
     */
    fun contextWords(userInputs: Collection<String>): List<String> {
        val words = LinkedHashSet<String>(APP_WORDS)
        fun add(word: String) {
            val value = word.trim().lowercase(Locale.ROOT)
            if (characters(value) in MIN_WORD_LETTERS..MAX_CONTEXT_WORD_LENGTH) words += value
        }
        for (input in userInputs.take(MAX_INPUTS)) {
            add(input)
            val name = input.trim().substringBefore('@')
            add(name)
            add(name.filter { it.isLetterOrDigit() })
            name.split(NOT_LETTER_OR_DIGIT).forEach(::add)
        }
        return words.take(MAX_CONTEXT_WORDS)
    }

    /**
     * The passphrase test, the same on Windows: four or more random words, as the passphrase generator makes them.
     * The password is split at every character that isn't a letter (spaces, hyphens, dots, digits, symbols).
     * Pieces of at least [MIN_WORD_LETTERS] letters are words; shorter pieces are ignored. It is a passphrase when
     * it has at least [MIN_PASSPHRASE_WORDS] words and no word twice, ignoring case. A word that is one letter
     * repeated (aaa) or one of the user's own words ([contextWords]) doesn't count, and a repeated word disqualifies it.
     */
    fun isPassphrase(password: CharSequence, context: Collection<String> = APP_WORDS): Boolean {
        val seen = HashSet<String>()
        var counted = 0
        for (word in passphraseWords(password)) {
            if (!seen.add(word)) return false
            val oneLetter = word.codePoints().distinct().count() == 1L
            if (!oneLetter && context.none { it.lowercase(Locale.ROOT) == word }) counted++
        }
        return counted >= MIN_PASSPHRASE_WORDS
    }

    /** The words of [isPassphrase], in lower case and in order, repeats included. */
    internal fun passphraseWords(password: CharSequence): List<String> {
        val words = mutableListOf<String>()
        val current = StringBuilder()
        fun end() {
            if (characters(current) >= MIN_WORD_LETTERS) words += current.toString().lowercase(Locale.ROOT)
            current.setLength(0)
        }
        var index = 0
        while (index < password.length) {
            val codePoint = Character.codePointAt(password, index)
            if (Character.isAlphabetic(codePoint)) current.appendCodePoint(codePoint) else end()
            index += Character.charCount(codePoint)
        }
        end()
        return words
    }

    /**
     * zxcvbn's score for the parts it found, without its allowance for each extra part (see the notes above): n! times
     * the product of each part's guesses, with zxcvbn's own thresholds. Never above zxcvbn's own score.
     */
    internal fun partsScore(strength: Strength): Int {
        val sequence = strength.sequence
        var guesses = (1..sequence.size).fold(1.0) { factorial, n -> factorial * n }
        for (part in sequence) {
            val partGuesses = part.guesses ?: return minOf(scoreFor(strength.guesses), strength.score)
            guesses *= maxOf(partGuesses, 1.0)
        }
        return minOf(scoreFor(guesses), strength.score)
    }

    /** zxcvbn's thresholds (Scoring in zxcvbn4j, calculate_score in the zxcvbn crate). */
    internal fun scoreFor(guesses: Double): Int = when {
        guesses < 1e3 + DELTA -> 0
        guesses < 1e6 + DELTA -> 1
        guesses < 1e8 + DELTA -> 2
        guesses < 1e10 + DELTA -> 3
        else -> 4
    }

    /** The plainest true reason for a password that fails, from the parts zxcvbn found. */
    private fun reason(sequence: List<Match>, context: Collection<String>): Reason {
        val personal = sequence.any { part ->
            part.pattern == Pattern.Dictionary &&
                (part.dictionaryName == USER_INPUTS || context.any { known -> known.contentEquals(part.matchedWord) })
        }
        if (personal) return Reason.PERSONAL
        // Words are the dictionary parts with letters; everything else is padding ("2024", "!!", "123").
        val isWord = { part: Match -> part.pattern == Pattern.Dictionary && hasLetter(part.token) }
        val padding = sequence.filterNot(isWord)
        if (sequence.count(isWord) == 1 && sequence.size > 1 && padding.none { hasLetter(it.token) }) {
            return if (padding.any(::isYearOrDate)) Reason.WORD_AND_YEAR else Reason.WORD_AND_NUMBERS
        }
        // The longest part, the last one when several are as long (as Rust's max_by_key picks it).
        var longest: Match? = null
        for (part in sequence) if (longest == null || characters(part.token) >= characters(longest.token)) longest = part
        val main = longest ?: return Reason.TOO_SIMPLE
        val alone = sequence.size == 1
        return when (main.pattern) {
            Pattern.Dictionary -> when (main.dictionaryName) {
                PASSWORDS -> if (alone && !main.l33t && !main.reversed) Reason.COMMON_PASSWORD
                    else Reason.COMMON_WITH_CHANGES
                in NAME_DICTIONARIES -> Reason.NAMES
                USER_INPUTS -> Reason.PERSONAL
                else -> if (alone) Reason.SINGLE_WORD else Reason.TOO_SIMPLE
            }
            Pattern.Spatial -> Reason.KEYBOARD
            Pattern.Repeat -> Reason.REPEATS
            // zxcvbn4j reads "aaaa" as a sequence that doesn't move, where the zxcvbn crate finds a repeat.
            Pattern.Sequence -> if (main.token.all { it == main.token[0] }) Reason.REPEATS else Reason.SEQUENCE
            Pattern.Date -> Reason.DATES
            Pattern.Regex -> if (main.regexName == RECENT_YEAR) Reason.DATES else Reason.TOO_SIMPLE
            else -> Reason.TOO_SIMPLE
        }
    }

    private fun hasLetter(text: CharSequence) = text.codePoints().anyMatch(Character::isAlphabetic)

    /** A year in digits: a run of exactly four digits from 1800 to 2099. */
    internal fun hasYear(text: CharSequence) =
        DIGIT_RUN.findAll(text).any { it.value.length == 4 && it.value.toInt() in 1800..2099 }

    private fun isYearOrDate(part: Match) = when (part.pattern) {
        Pattern.Date -> true
        Pattern.Regex -> part.regexName == RECENT_YEAR
        else -> hasYear(part.token)
    }

    private fun characters(text: CharSequence) = Character.codePointCount(text, 0, text.length)

    private const val DELTA = 5.0
    private const val USER_INPUTS = "user_inputs"
    private const val PASSWORDS = "passwords"
    private const val RECENT_YEAR = "recent_year"
    private val NAME_DICTIONARIES = setOf("surnames", "male_names", "female_names")
    private val NOT_LETTER_OR_DIGIT = Regex("[^\\p{L}\\p{N}]+")
    private val DIGIT_RUN = Regex("[0-9]+")

    // zxcvbn's word lists take memory (a few MB); the system may reclaim them between checks.
    @Volatile private var cached: SoftReference<Zxcvbn>? = null

    private fun engine(): Zxcvbn = cached?.get() ?: synchronized(this) {
        cached?.get() ?: Zxcvbn().also { cached = SoftReference(it) }
    }
}

/**
 * When an existing user whose master password doesn't pass [MasterPasswordStrength] is asked to change it (SEC-4):
 * once, then not again for [QUIET_DAYS] days. Only the time it was last shown is saved.
 */
object WeakMasterPasswordPromptTiming {
    const val QUIET_DAYS = 30
    const val QUIET_MS = QUIET_DAYS * 24L * 60 * 60 * 1000

    /** True when never shown, shown [QUIET_DAYS] or more days ago, or the saved time is ahead of the clock. */
    fun due(lastShownAt: Long, now: Long): Boolean =
        lastShownAt <= 0L || now < lastShownAt || now - lastShownAt >= QUIET_MS
}
