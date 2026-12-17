package com.privatevault.app.autofill

import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/**
 * Comparing captured contact details with the saved profiles (the shared rule, nuvori-build/shared/profile-merge
 * SPEC.md version 1). The Windows app, its browser extension and Android run the same rule and test against one file,
 * `autofill-vectors/profile-merge-vectors.json` in this repository's unit-test resources. Change it in both repositories
 * together.
 *
 * It decides whether submitted details are already saved (no save), can update one saved profile (adding only what it
 * lacks, or replacing the parts the user is shown), or are new; and how the fill suggestions list each value once.
 * Pure functions over a profile's eleven parts (an AUTOFILL entry's `primaryValue` JSON): no Android, no vault, no Room,
 * so this file compiles and is tested on a plain JVM. Nothing here changes the saved data format.
 */
internal object ProfileMerge {
    /**
     * The eleven stored parts of a profile, in their fixed order (the keys of [AutofillProfile.encode]). A birth date
     * is only filled, never captured from a form: it counts for listing each value once and for "most complete".
     */
    val PARTS = listOf("name", "email", "phone", "address1", "address2", "unit", "city", "state", "postalCode", "country", "birthDate")
    private val IDENTITY = setOf("name", "email", "phone", "address1")

    // --- Tables (SPEC "tables"; a unit test checks them against the shared vectors file) -------------------------

    val US_STATES: Map<String, String> = linkedMapOf(
        "al" to "alabama", "ak" to "alaska", "az" to "arizona", "ar" to "arkansas", "ca" to "california", "co" to "colorado",
        "ct" to "connecticut", "de" to "delaware", "dc" to "district of columbia", "fl" to "florida", "ga" to "georgia",
        "hi" to "hawaii", "id" to "idaho", "il" to "illinois", "in" to "indiana", "ia" to "iowa", "ks" to "kansas",
        "ky" to "kentucky", "la" to "louisiana", "me" to "maine", "md" to "maryland", "ma" to "massachusetts",
        "mi" to "michigan", "mn" to "minnesota", "ms" to "mississippi", "mo" to "missouri", "mt" to "montana",
        "ne" to "nebraska", "nv" to "nevada", "nh" to "new hampshire", "nj" to "new jersey", "nm" to "new mexico",
        "ny" to "new york", "nc" to "north carolina", "nd" to "north dakota", "oh" to "ohio", "ok" to "oklahoma",
        "or" to "oregon", "pa" to "pennsylvania", "ri" to "rhode island", "sc" to "south carolina", "sd" to "south dakota",
        "tn" to "tennessee", "tx" to "texas", "ut" to "utah", "vt" to "vermont", "va" to "virginia", "wa" to "washington",
        "wv" to "west virginia", "wi" to "wisconsin", "wy" to "wyoming", "pr" to "puerto rico", "gu" to "guam",
        "vi" to "virgin islands",
    )

    class Country(val callingCode: String, val names: List<String>)

    val COUNTRIES: Map<String, Country> = linkedMapOf(
        "us" to Country("1", listOf("united states", "united states of america", "usa", "america")),
        "ca" to Country("1", listOf("canada")),
        "gb" to Country("44", listOf("united kingdom", "uk", "great britain", "britain", "england", "scotland", "wales", "northern ireland")),
        "in" to Country("91", listOf("india", "bharat")),
        "au" to Country("61", listOf("australia")),
        "nz" to Country("64", listOf("new zealand")),
        "ie" to Country("353", listOf("ireland")),
        "de" to Country("49", listOf("germany", "deutschland")),
        "fr" to Country("33", listOf("france")),
        "es" to Country("34", listOf("spain", "espana")),
        "it" to Country("39", listOf("italy", "italia")),
        "nl" to Country("31", listOf("netherlands", "the netherlands", "holland")),
        "be" to Country("32", listOf("belgium")),
        "ch" to Country("41", listOf("switzerland")),
        "at" to Country("43", listOf("austria")),
        "se" to Country("46", listOf("sweden")),
        "no" to Country("47", listOf("norway")),
        "dk" to Country("45", listOf("denmark")),
        "fi" to Country("358", listOf("finland")),
        "pt" to Country("351", listOf("portugal")),
        "pl" to Country("48", listOf("poland")),
        "mx" to Country("52", listOf("mexico")),
        "br" to Country("55", listOf("brazil", "brasil")),
        "ar" to Country("54", listOf("argentina")),
        "jp" to Country("81", listOf("japan")),
        "kr" to Country("82", listOf("south korea", "korea", "republic of korea")),
        "cn" to Country("86", listOf("china")),
        "sg" to Country("65", listOf("singapore")),
        "hk" to Country("852", listOf("hong kong")),
        "ae" to Country("971", listOf("united arab emirates", "uae")),
        "za" to Country("27", listOf("south africa")),
        "ph" to Country("63", listOf("philippines")),
        "my" to Country("60", listOf("malaysia")),
        "id" to Country("62", listOf("indonesia")),
        "th" to Country("66", listOf("thailand")),
        "vn" to Country("84", listOf("vietnam", "viet nam")),
        "pk" to Country("92", listOf("pakistan")),
        "bd" to Country("880", listOf("bangladesh")),
        "lk" to Country("94", listOf("sri lanka")),
        "np" to Country("977", listOf("nepal")),
        "ng" to Country("234", listOf("nigeria")),
        "ke" to Country("254", listOf("kenya")),
        "eg" to Country("20", listOf("egypt")),
        "il" to Country("972", listOf("israel")),
        "tr" to Country("90", listOf("turkey", "turkiye")),
        "sa" to Country("966", listOf("saudi arabia")),
    )

    val KEEP_TRUNK_ZERO = listOf("it")

    val STREET_WORDS: Map<String, String> = linkedMapOf(
        "street" to "st", "avenue" to "ave", "road" to "rd", "drive" to "dr", "lane" to "ln", "boulevard" to "blvd",
        "court" to "ct", "place" to "pl",
    )

    val UNIT_WORDS = listOf("apartment", "apt", "unit", "suite", "flat")

    // --- Keys (SPEC 2) ----------------------------------------------------------------------------------------------

    private fun isSpace(c: Int): Boolean = c in 0x09..0x0D || c == 0x20 || c == 0x85 || c == 0xA0 || c == 0x1680 ||
        c in 0x2000..0x200A || c == 0x2028 || c == 0x2029 || c == 0x202F || c == 0x205F || c == 0x3000 || c == 0xFEFF

    private fun isSeparator(c: Int): Boolean = isSpace(c) || c in 0x21..0x2F || c in 0x3A..0x40 || c in 0x5B..0x60 ||
        c in 0x7B..0x7E || c == 0xB7 || c in 0x2010..0x2015 || c in 0x201C..0x201F || c == 0x2026 || c == 0x3001 || c == 0x3002

    private fun isDeleted(c: Int): Boolean = c == 0x27 || c == 0x2018 || c == 0x2019 || c == 0x02BC || c == 0x2E

    /** SPEC 2.1 Trim: only the listed whitespace, by code point. */
    fun trim(value: String): String {
        var start = 0
        var end = value.length
        while (start < end) { val c = value.codePointAt(start); if (!isSpace(c)) break; start += Character.charCount(c) }
        while (end > start) { val c = value.codePointBefore(end); if (!isSpace(c)) break; end -= Character.charCount(c) }
        return value.substring(start, end)
    }

    private fun nfkd(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)

    private fun fold(value: String): String {
        val decomposed = nfkd(value)
        val kept = StringBuilder(decomposed.length)
        decomposed.codePoints().forEach { if (it !in 0x300..0x36F) kept.appendCodePoint(it) }
        return kept.toString().lowercase(Locale.ROOT)
    }

    fun tokens(value: String): List<String> {
        val text = StringBuilder()
        fold(value).codePoints().forEach { c ->
            when {
                isDeleted(c) -> Unit
                isSeparator(c) -> text.append(' ')
                else -> text.appendCodePoint(c)
            }
        }
        return text.split(' ').filter(String::isNotEmpty)
    }

    private fun compact(value: String): String = tokens(value).joinToString("")

    fun countryKey(value: String): String {
        val text = compact(trim(value))
        if (text.isEmpty()) return ""
        for ((code, country) in COUNTRIES) if (text == code || country.names.any { compact(it) == text }) return code
        return text
    }

    /** SPEC 2.3. [country] is a country as typed (or its key); "" when there is none. */
    fun phoneKey(value: String, country: String): String {
        val typed = nfkd(trim(value)).replace("(0)", "")
        var digits = typed.filter { it in '0'..'9' }
        if (digits.isEmpty()) return ""
        if (typed.startsWith("+")) return "+$digits"
        if (digits.startsWith("00")) return "+" + digits.substring(2)
        val code = countryKey(country)
        val calling = COUNTRIES[code]?.callingCode ?: return "#$digits"
        if (calling == "1") { if (digits.length == 11 && digits.startsWith("1")) digits = digits.substring(1) }
        else if (digits.startsWith("0") && code !in KEEP_TRUNK_ZERO) digits = digits.substring(1)
        return "+$calling$digits"
    }

    private fun streetTokens(value: String): List<String> {
        val words = tokens(value).map { STREET_WORDS[it] ?: it }
        val kept = words.filter { it !in UNIT_WORDS }
        return kept.ifEmpty { words }
    }

    private fun isZip(squeezed: String): Boolean {
        fun digits(range: IntRange) = range.all { squeezed[it] in '0'..'9' }
        return when (squeezed.length) {
            5 -> digits(0..4)
            9 -> digits(0..8)
            10 -> digits(0..4) && squeezed[5] == '-' && digits(6..9)
            else -> false
        }
    }

    /** One part as a person reads it, "" when empty. [country] is the same profile's country part (phone only). */
    fun key(part: String, value: String, country: String = ""): String {
        val typed = trim(value)
        if (typed.isEmpty()) return ""
        return when (part) {
            "email" -> typed.lowercase(Locale.ROOT)
            "phone" -> phoneKey(typed, country)
            "postalCode" -> {
                val squeezed = buildString { typed.codePoints().forEach { if (!isSpace(it)) appendCodePoint(it) } }
                if (isZip(squeezed)) squeezed.substring(0, 5) else compact(typed)
            }
            "state" -> compact(typed).let { text -> US_STATES.entries.firstOrNull { it.key == text || compact(it.value) == text }?.key ?: text }
            "country" -> countryKey(typed)
            "address1", "address2", "unit" -> streetTokens(typed).joinToString(" ")
            // A real day, "YYYY-MM-DD" in 1900-2100, as stored; anything else counts as empty.
            "birthDate" -> validBirthDate(typed).orEmpty()
            else -> tokens(typed).joinToString(" ")
        }
    }

    /** A part's text as stored: a string, or "" for anything else (a number, null, a missing key). */
    fun valuesOf(json: JSONObject): Map<String, String> =
        PARTS.associateWith { part -> (json.opt(part) as? String).orEmpty() }

    /** A saved profile as the rule reads it: its entry [id] and its `primaryValue` JSON, or null when that isn't JSON. */
    fun savedOf(id: String, primaryValue: String): Saved? =
        runCatching { JSONObject(primaryValue) }.getOrNull()?.let { Saved(id, valuesOf(it)) }

    private fun Map<String, String>.text(part: String) = this[part].orEmpty()

    fun ownKey(values: Map<String, String>, part: String): String = key(part, values.text(part), values.text("country"))

    /** Whether two profiles hold the same [part]. A phone is read in its own profile's country, or the other's when its own has none. */
    fun same(part: String, left: Map<String, String>, right: Map<String, String>): Boolean {
        val leftKey: String
        val rightKey: String
        if (part == "phone") {
            val leftCountry = countryKey(left.text("country"))
            val rightCountry = countryKey(right.text("country"))
            leftKey = key(part, left.text(part), leftCountry.ifEmpty { rightCountry })
            rightKey = key(part, right.text(part), rightCountry.ifEmpty { leftCountry })
        } else {
            leftKey = key(part, left.text(part))
            rightKey = key(part, right.text(part))
        }
        return leftKey.isNotEmpty() && leftKey == rightKey
    }

    /** How many of the ten parts are non-empty (a phone in its own country). */
    fun filled(values: Map<String, String>): Int = PARTS.count { ownKey(values, it).isNotEmpty() }

    // --- Classifying a capture (SPEC 3) -----------------------------------------------------------------------------

    enum class Result(val wire: String) { ALREADY_SAVED("already_saved"), UPDATE("update"), CONFLICT_UPDATE("conflict_update"), NEW("new") }

    /** [add] and [replace] are parts, in the order of [PARTS]. [target] is a saved profile's id for an update. */
    data class Classification(val result: Result, val target: String? = null, val add: List<String> = emptyList(),
        val replace: List<String> = emptyList())

    class Saved(val id: String, val values: Map<String, String>)

    private class Scored(val id: String, val agree: List<String>, val missing: List<String>, val differ: List<String>, val filled: Int)

    fun classify(capture: Map<String, String>, saved: List<Saved>): Classification {
        val parts = PARTS.filter { ownKey(capture, it).isNotEmpty() }
        if (parts.isEmpty() || parts.all { part -> saved.any { same(part, capture, it.values) } })
            return Classification(Result.ALREADY_SAVED)
        val scored = saved.map { profile ->
            val agree = ArrayList<String>(); val missing = ArrayList<String>(); val differ = ArrayList<String>()
            for (part in parts) when {
                same(part, capture, profile.values) -> agree += part
                ownKey(profile.values, part).isEmpty() -> missing += part
                else -> differ += part
            }
            Scored(profile.id, agree, missing, differ, filled(profile.values))
        }
        scored.filter { it.differ.isEmpty() && it.agree.any(IDENTITY::contains) }
            .sortedWith(compareByDescending<Scored> { it.agree.size }.thenByDescending { it.filled }.thenBy { it.id })
            .firstOrNull()?.let { return Classification(Result.UPDATE, it.id, it.missing) }
        scored.filter { it.differ.isNotEmpty() && ("email" in it.agree || ("name" in it.agree && ("address1" in it.agree || "phone" in it.agree))) }
            .sortedWith(compareByDescending<Scored> { it.agree.size }.thenBy { it.differ.size }.thenByDescending { it.filled }.thenBy { it.id })
            .firstOrNull()?.let { return Classification(Result.CONFLICT_UPDATE, it.id, it.missing, it.differ) }
        return Classification(Result.NEW)
    }

    // --- Applying an update (SPEC 4) --------------------------------------------------------------------------------

    /**
     * Sets the listed parts of [saved] (a profile's JSON, changed in place) from [capture]: a part in [add] only while it
     * is still empty, a part in [replace] always. Nothing is cleared and keys this app does not know stay as they are.
     * The stored value is the captured text, trimmed. True when anything changed.
     */
    fun merge(saved: JSONObject, capture: Map<String, String>, add: List<String>, replace: List<String>): Boolean {
        var changed = false
        for (part in PARTS) {
            val value = trim(capture.text(part))
            if (value.isEmpty()) continue
            val current = (saved.opt(part) as? String).orEmpty()
            val set = (part in add && trim(current).isEmpty()) || part in replace
            if (set && current != value) { saved.put(part, value); changed = true }
        }
        return changed
    }

    /**
     * SPEC 4: the merged `primaryValue` for [target], or null when the vault's current profiles no longer give the
     * classification the user saw ([shown]); then nothing is written and the user is asked again.
     */
    fun mergedValue(capture: Map<String, String>, saved: List<Pair<String, String>>, shown: Classification): String? {
        if (shown.result != Result.UPDATE && shown.result != Result.CONFLICT_UPDATE) return null
        val profiles = saved.mapNotNull { (id, json) -> runCatching { JSONObject(json) }.getOrNull()?.let { id to it } }
        if (classify(capture, profiles.map { (id, json) -> Saved(id, valuesOf(json)) }) != shown) return null
        val target = profiles.first { it.first == shown.target }.second
        return if (merge(target, capture, shown.add, shown.replace)) target.toString() else null
    }

    // --- Fill suggestions: each value once (SPEC 5) -----------------------------------------------------------------

    /**
     * The rows to show for one field, in order: [items] grouped by [keyOf] (a list of part keys; all empty means the item
     * has none), one row per group from its most complete item ([filledOf], the earliest on a tie), each row where its
     * group first appears. Items without a key are left out unless no item has one; then all are grouped by [allKeysOf].
     */
    fun <T> uniqueRows(items: List<T>, keyOf: (T) -> List<String>, filledOf: (T) -> Int, allKeysOf: (T) -> List<String>): List<T> {
        val valued = items.filter { item -> keyOf(item).any(String::isNotEmpty) }
        val pool = valued.ifEmpty { items }
        val group: (T) -> List<String> = if (valued.isEmpty()) allKeysOf else keyOf
        val rows = LinkedHashMap<List<String>, T>()
        for (item in pool) {
            val key = group(item)
            val kept = rows[key]
            if (kept == null || filledOf(item) > filledOf(kept)) rows[key] = item
        }
        return rows.values.toList()
    }

    /** SPEC 5 for a field that fills [parts] (one part, or several for a field such as a full address). */
    fun menu(profiles: List<Saved>, parts: List<String>): List<Saved> = uniqueRows(profiles,
        { profile -> parts.map { ownKey(profile.values, it) } }, { filled(it.values) },
        { profile -> PARTS.map { ownKey(profile.values, it) } })

    // --- Android's form reading -------------------------------------------------------------------------------------

    /**
     * Android's "address line 2" field fills a profile's address2, or its unit when address2 is blank. So a captured
     * line 2 on a form without a unit field is read as the unit when a saved profile has no address2 and the same unit:
     * the form showed that profile's unit there. Otherwise the capture is unchanged.
     */
    fun readLine2(capture: Map<String, String>, saved: List<Saved>, formHasUnit: Boolean): Map<String, String> {
        val line2 = key("address2", capture.text("address2"))
        if (formHasUnit || line2.isEmpty() || key("unit", capture.text("unit")).isNotEmpty()) return capture
        val asUnit = saved.any { key("address2", it.values.text("address2")).isEmpty() && key("unit", it.values.text("unit")) == line2 }
        return if (!asUnit) capture else capture + mapOf("unit" to capture.text("address2"), "address2" to "")
    }
}
