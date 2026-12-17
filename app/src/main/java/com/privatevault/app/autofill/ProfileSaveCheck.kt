package com.privatevault.app.autofill

import java.util.regex.Pattern

/**
 * What one contact-form field captures for a save. [ProfileField.FULL_ADDRESS] captures nothing: one box cannot be
 * split into parts reliably.
 */
internal enum class CaptureSlot(val part: String) {
    NAME("name"), GIVEN_NAME("name"), FAMILY_NAME("name"), EMAIL("email"), PHONE("phone"), ADDRESS1("address1"),
    ADDRESS2("address2"), UNIT("unit"), CITY("city"), STATE("state"), POSTAL_CODE("postalCode"), COUNTRY("country")
}

/**
 * The ten parts a submitted form gives, from each field's slot and text, in the form's order: each part takes its first
 * non-blank field. The name is the full-name field, or else the given and family names joined by a space when the form
 * has both boxes. A lone given or family box captures no name: it holds only part of one.
 */
internal fun capturedProfile(fields: List<Pair<CaptureSlot, String>>): Map<String, String> {
    fun first(slot: CaptureSlot) = fields.firstOrNull { it.first == slot && ProfileMerge.trim(it.second).isNotEmpty() }
        ?.second?.let(ProfileMerge::trim).orEmpty()
    val split = fields.any { it.first == CaptureSlot.GIVEN_NAME } && fields.any { it.first == CaptureSlot.FAMILY_NAME }
    val name = first(CaptureSlot.NAME).ifEmpty {
        if (!split) "" else listOf(first(CaptureSlot.GIVEN_NAME), first(CaptureSlot.FAMILY_NAME)).filter(String::isNotEmpty).joinToString(" ")
    }
    return ProfileMerge.PARTS.associateWith { part ->
        if (part == "name") name else CaptureSlot.entries.firstOrNull { it.part == part }?.let(::first).orEmpty()
    }
}

/**
 * A condition on a form's field texts, the shape of Android's save validators (regex per field, and/or/not), kept
 * free of Android types so it can be tested here. [ALWAYS] and [NEVER] are folded away when built with [all]/[any].
 */
internal sealed class SaveCheck<out F> {
    object ALWAYS : SaveCheck<Nothing>()
    object NEVER : SaveCheck<Nothing>()
    data class Matches<F>(val field: F, val pattern: String) : SaveCheck<F>()
    data class All<F>(val checks: List<SaveCheck<F>>) : SaveCheck<F>()
    data class AnyOf<F>(val checks: List<SaveCheck<F>>) : SaveCheck<F>()
    data class Not<F>(val check: SaveCheck<F>) : SaveCheck<F>()

    companion object {
        fun <F> all(checks: List<SaveCheck<F>>): SaveCheck<F> {
            if (checks.any { it === NEVER }) return NEVER
            val kept = checks.filter { it !== ALWAYS }
            return when (kept.size) { 0 -> ALWAYS; 1 -> kept.single(); else -> All(kept) }
        }

        fun <F> any(checks: List<SaveCheck<F>>): SaveCheck<F> {
            if (checks.any { it === ALWAYS }) return ALWAYS
            val kept = checks.filter { it !== NEVER }
            return when (kept.size) { 0 -> NEVER; 1 -> kept.single(); else -> AnyOf(kept) }
        }

        fun <F> not(check: SaveCheck<F>): SaveCheck<F> = when (check) {
            ALWAYS -> NEVER
            NEVER -> ALWAYS
            is Not -> check.check
            else -> Not(check)
        }

        fun <F> matches(field: F, pattern: String?): SaveCheck<F> = if (pattern == null) NEVER else Matches(field, pattern)
    }

    /** Evaluates the condition as Android does: a field without text never matches. */
    fun evaluate(text: (Any?) -> String?): Boolean = when (this) {
        ALWAYS -> true
        NEVER -> false
        is Matches -> text(field)?.let { Pattern.compile(pattern).matcher(it).matches() } ?: false
        is All -> checks.all { it.evaluate(text) }
        is AnyOf -> checks.any { it.evaluate(text) }
        is Not -> !check.evaluate(text)
    }
}

/**
 * The save prompt's pre-check. Android asks "Save to Nuvori?" before Nuvori sees the submitted values, so whether the
 * details are already saved (SPEC 3 steps 1 and 2: every captured part is in some saved profile) has to be decided by
 * the system from field regexes built at fill time from the device copy of the profiles.
 *
 * [alreadySavedCheck] is conservative: it holds only for texts whose keys are certainly the same as a saved value's
 * (case, outer spaces, punctuation, street words, state and country names, phone formats with the country rule), and
 * never for a value that [ProfileMerge.classify] would count as new. A form it doesn't recognise still gets the prompt,
 * and the review screen then decides with the full rule and says "Already saved" when nothing is new.
 */
internal object ProfileSaveCheck {
    private const val GAP = "[\\s\\x21-\\x2F\\x3A-\\x40\\x5B-\\x60\\x7B-\\x7E]"
    private const val SEP = "[\\s\\x21-\\x26\\x28-\\x2D\\x2F\\x3A-\\x40\\x5B-\\x60\\x7B-\\x7E]"
    private const val DEL = "[\\x27\\x2E]"
    private const val BETWEEN = "$DEL*$SEP$GAP*"
    private const val PHONE_GAP = "[\\s().\\-/]"
    private const val NO_ZERO_PAREN = "(?!.*\\(0\\))"
    const val EMPTY = "^\\s*$"

    private val asciiToken = Regex("[a-z0-9]+")

    /** [text] is letters a-z and digits only, so it needs no quoting. */
    private fun token(text: String) = text.toList().joinToString("$DEL*")

    /** Texts whose tokens are exactly [words] (each one of its alternatives), with unit words allowed around them. */
    private fun wordsPattern(words: List<List<String>>, unitWords: Boolean): String? {
        if (words.isEmpty() || words.any { alternatives -> alternatives.any { !asciiToken.matches(it) } }) return null
        val unit = if (unitWords) "(?:" + ProfileMerge.UNIT_WORDS.joinToString("|") { token(it) } + ")" else null
        val tokens = words.map { alternatives -> "(?:" + alternatives.joinToString("|") { token(it) } + ")" }
        val before = unit?.let { "(?:$it$BETWEEN)*" }.orEmpty()
        val after = unit?.let { "(?:$BETWEEN$it)*" }.orEmpty()
        return "(?i)^$GAP*$before" + tokens.joinToString("$BETWEEN$before") + "$after$GAP*$"
    }

    /** Texts whose letters and digits, read without separators, are exactly [key]. */
    private fun compactPattern(key: String): String? =
        if (!asciiToken.matches(key)) null else "(?i)^$GAP*" + key.toList().joinToString("$GAP*") + "$GAP*$"

    private fun literal(value: String): String? =
        ProfileMerge.trim(value).takeIf { it.isNotEmpty() }?.let { "(?i)^\\s*" + Pattern.quote(it) + "\\s*$" }

    private fun anyOf(patterns: Collection<String?>): String? =
        patterns.filterNotNull().distinct().takeIf { it.isNotEmpty() }?.joinToString("|") { "(?:$it)" }

    /** Every text this pattern matches has the same key for [part] as [value] (not for phone: see [phoneChecks]). */
    fun partPattern(part: String, value: String): String? {
        val key = ProfileMerge.key(part, value)
        if (key.isEmpty()) return null
        val general = when (part) {
            "name", "city" -> wordsPattern(key.split(' ').map { listOf(it) }, unitWords = false)
            "address1", "address2", "unit" -> {
                val words = key.split(' ')
                wordsPattern(words.map { word -> listOf(word) + ProfileMerge.STREET_WORDS.filterValues { it == word }.keys },
                    unitWords = words.none(ProfileMerge.UNIT_WORDS::contains))
            }
            "postalCode" -> when {
                key.length == 5 && key.all { it in '0'..'9' } -> "^\\s*" + key + "(?:-?[0-9]{4})?\\s*$"
                key.all { it in '0'..'9' } && key.length == 9 -> null
                else -> compactPattern(key)
            }
            "state" -> anyOf(listOf(compactPattern(key)) + ProfileMerge.US_STATES[key]?.let { name -> compactPattern(name.replace(" ", "")) })
            "country" -> countryPattern(key)
            else -> null
        }
        return anyOf(listOf(literal(value), general))
    }

    private fun countryPattern(key: String): String? =
        anyOf(listOf(compactPattern(key)) + ProfileMerge.COUNTRIES[key]?.names.orEmpty().map { compactPattern(ProfileMerge.tokens(it).joinToString("")) })

    private fun digits(value: String) = value.toList().joinToString("$PHONE_GAP*")

    private fun international(number: String) =
        "^$NO_ZERO_PAREN\\s*(?:\\+$PHONE_GAP*|${PHONE_GAP}*0${PHONE_GAP}*0$PHONE_GAP*)" + digits(number) + "$PHONE_GAP*$"

    private fun national(variants: List<String>): String? = variants.filter { it.isNotEmpty() && !it.startsWith("00") }.distinct()
        .takeIf { it.isNotEmpty() }?.let { "^$NO_ZERO_PAREN$PHONE_GAP*(?:" + it.joinToString("|") { v -> digits(v) } + ")$PHONE_GAP*$" }

    /**
     * When a phone field's text is certainly the same phone as saved [profile]'s (SPEC 2.3), given the form's country
     * fields: written internationally with the same number; written nationally with the same digits when the profile
     * has no country (both are then read in the form's country); or written nationally in the profile's own country,
     * when every country field of the form is empty or names that country.
     */
    fun <F> phoneChecks(field: F, profile: Map<String, String>, countryFields: List<F>): SaveCheck<F> {
        val text = profile["phone"].orEmpty()
        val country = ProfileMerge.countryKey(profile["country"].orEmpty())
        val key = ProfileMerge.phoneKey(text, country)
        if (key.isEmpty()) return SaveCheck.NEVER
        val checks = ArrayList<SaveCheck<F>>()
        if (key.startsWith("+")) checks += SaveCheck.matches(field, international(key.substring(1)))
        if (country.isEmpty() && key.startsWith("#")) checks += SaveCheck.matches(field, national(listOf(key.substring(1))))
        val calling = ProfileMerge.COUNTRIES[country]?.callingCode
        if (calling != null && key.startsWith("+$calling")) {
            val number = key.substring(1 + calling.length)
            val variants = when {
                calling == "1" -> listOfNotNull(number.takeUnless { it.length == 11 && it.startsWith("1") }, if (number.length == 10) "1$number" else null)
                country in ProfileMerge.KEEP_TRUNK_ZERO -> listOf(number)
                else -> listOfNotNull(number.takeUnless { it.startsWith("0") }, "0$number")
            }
            val sameCountry = SaveCheck.all(countryFields.map { SaveCheck.any(listOf(SaveCheck.matches(it, EMPTY), SaveCheck.matches(it, countryPattern(country)))) })
            checks += SaveCheck.all(listOf(SaveCheck.matches(field, national(variants)), sameCountry))
        }
        return SaveCheck.any(checks)
    }

    /**
     * Holds when the form's details are certainly all saved already (no prompt). [fields] are the form's capturing
     * fields in form order; [saved] the device copy's profiles. [SaveCheck.ALWAYS] when the form captures nothing.
     */
    fun <F> alreadySavedCheck(fields: List<Pair<F, CaptureSlot>>, saved: List<Map<String, String>>): SaveCheck<F> {
        fun of(slot: CaptureSlot) = fields.filter { it.second == slot }.map { it.first }
        fun emptyOr(field: F, check: SaveCheck<F>) = SaveCheck.any(listOf(SaveCheck.matches(field, EMPTY), check))
        val checks = ArrayList<SaveCheck<F>>()
        val countries = of(CaptureSlot.COUNTRY)
        for (slot in CaptureSlot.entries) when (slot) {
            CaptureSlot.GIVEN_NAME, CaptureSlot.FAMILY_NAME -> Unit
            CaptureSlot.PHONE -> of(slot).forEach { field ->
                checks += emptyOr(field, SaveCheck.any(saved.map { phoneChecks(field, it, countries) }))
            }
            else -> of(slot).forEach { field ->
                checks += emptyOr(field, SaveCheck.matches(field, anyOf(saved.map { partPattern(slot.part, it[slot.part].orEmpty()) })))
            }
        }
        checks += splitNameCheck(of(CaptureSlot.GIVEN_NAME), of(CaptureSlot.FAMILY_NAME), saved)
        return SaveCheck.all(checks)
    }

    /** Given and family name boxes: both empty, or both from the same saved profile's name. */
    private fun <F> splitNameCheck(given: List<F>, family: List<F>, saved: List<Map<String, String>>): SaveCheck<F> {
        // A lone given or family box captures no name ([capturedProfile]).
        if (given.isEmpty() || family.isEmpty()) return SaveCheck.ALWAYS
        val empty = SaveCheck.all((given + family).map { SaveCheck.matches(it, EMPTY) })
        val fromProfile = saved.map { profile ->
            val words = profile["name"].orEmpty().trim().split(Regex("\\s+")).filter(String::isNotEmpty)
            val (first, last) = when {
                words.size < 2 -> words.joinToString(" ") to ""
                else -> words.dropLast(1).joinToString(" ") to words.last()
            }
            SaveCheck.all(given.map { SaveCheck.matches(it, partPattern("name", first) ?: if (first.isEmpty()) EMPTY else null) } +
                family.map { SaveCheck.matches(it, partPattern("name", last) ?: if (last.isEmpty()) EMPTY else null) })
        }
        return SaveCheck.any(listOf(empty) + fromProfile)
    }
}
