package com.privatevault.app.autofill

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import org.json.JSONObject
import java.text.DateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Ordinary contact details. The vault entry is the source of truth; the local Autofill copy is optional. */
internal data class AutofillProfile(
    val name: String = "",
    val email: String = "",
    val phone: String = "",
    val address1: String = "",
    val address2: String = "",
    val unit: String = "",
    val city: String = "",
    val state: String = "",
    val postalCode: String = "",
    val country: String = "",
    /** "YYYY-MM-DD", or empty. The same form on every device and in the browser extension. */
    val birthDate: String = "",
    /** Keys a newer version wrote that this one doesn't know, as JSON: kept so an edit here never drops them. */
    val extras: String = "",
) {
    fun encode(): String = (runCatching { JSONObject(extras) }.getOrNull() ?: JSONObject()).apply {
        put("name", name); put("email", email); put("phone", phone)
        put("address1", address1); put("address2", address2); put("unit", unit)
        put("city", city); put("state", state); put("postalCode", postalCode); put("country", country)
        if (birthDate.isNotBlank()) put("birthDate", birthDate) else remove("birthDate")
    }.toString()

    /** The birth date's year, month and day ("1990", "07", "04"), or null when there is no well-formed one. */
    fun birthParts(): Triple<String, String, String>? = validBirthDate(birthDate)?.let { Triple(it.substring(0, 4), it.substring(5, 7), it.substring(8, 10)) }

    /** The vault stores one name. Given is everything before the last word (or the whole name if it is one word). */
    private fun nameWords(): List<String> = name.trim().split(Regex("\\s+")).filter(String::isNotEmpty)

    /** The stored name keeps its own format (it syncs); only what is filled is trimmed and single-spaced. */
    fun value(field: ProfileField): String = when (field) {
        ProfileField.NAME -> nameWords().joinToString(" ")
        ProfileField.GIVEN_NAME -> nameWords().let { if (it.size < 2) it.firstOrNull().orEmpty() else it.dropLast(1).joinToString(" ") }
        ProfileField.FAMILY_NAME -> nameWords().let { if (it.size < 2) "" else it.last() }
        ProfileField.EMAIL -> email
        ProfileField.PHONE -> phone
        ProfileField.ADDRESS1 -> address1
        ProfileField.ADDRESS2 -> address2.ifBlank { unit }
        ProfileField.UNIT -> unit
        ProfileField.FULL_ADDRESS -> listOf(address1, address2, unit, city, state, postalCode, country)
            .filter(String::isNotBlank).joinToString(", ")
        ProfileField.CITY -> city
        ProfileField.STATE -> state
        ProfileField.POSTAL_CODE -> postalCode
        ProfileField.COUNTRY -> country
        ProfileField.BIRTH_DATE -> validBirthDate(birthDate).orEmpty()
        ProfileField.BIRTH_DAY -> birthParts()?.third.orEmpty()
        ProfileField.BIRTH_MONTH -> birthParts()?.second.orEmpty()
        ProfileField.BIRTH_YEAR -> birthParts()?.first.orEmpty()
    }

    val hasValue: Boolean get() = ProfileField.entries.any { value(it).isNotBlank() }

    companion object {
        private val KNOWN = setOf("name", "email", "phone", "address1", "address2", "unit", "city", "state", "postalCode", "country", "birthDate")

        fun decode(value: String): AutofillProfile? = runCatching {
            val json = JSONObject(value)
            val extras = JSONObject()
            json.keys().forEach { key -> if (key !in KNOWN) extras.put(key, json.get(key)) }
            AutofillProfile(json.optString("name"), json.optString("email"), json.optString("phone"),
                json.optString("address1"), json.optString("address2"), json.optString("unit"),
                json.optString("city"), json.optString("state"), json.optString("postalCode"),
                json.optString("country"), json.optString("birthDate"), if (extras.length() == 0) "" else extras.toString())
        }.getOrNull()
    }
}

internal enum class ProfileField {
    NAME, GIVEN_NAME, FAMILY_NAME, EMAIL, PHONE, ADDRESS1, ADDRESS2, UNIT, FULL_ADDRESS, CITY, STATE, POSTAL_CODE, COUNTRY,
    BIRTH_DATE, BIRTH_DAY, BIRTH_MONTH, BIRTH_YEAR;

    val birth: Boolean get() = this == BIRTH_DATE || this == BIRTH_DAY || this == BIRTH_MONTH || this == BIRTH_YEAR
}

/** [value] when it is "YYYY-MM-DD" of a real day between 1900 and 2100 (as Windows checks it), else null. */
internal fun validBirthDate(value: String): String? {
    val match = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").matchEntire(value.trim()) ?: return null
    val (year, month, day) = match.destructured.toList().map(String::toInt)
    if (year !in 1900..2100 || month !in 1..12) return null
    val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(year, month - 1, 1) }
    return value.trim().takeIf { day in 1..calendar.getActualMaximum(Calendar.DAY_OF_MONTH) }
}

/** Midnight UTC of a stored birth date, for a date picker or a date-type field; null when there is none. */
internal fun birthDateMillis(value: String): Long? = validBirthDate(value)?.let {
    Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(it.substring(0, 4).toInt(), it.substring(5, 7).toInt() - 1, it.substring(8, 10).toInt()) }.timeInMillis
}

/** A stored birth date for a person to read ("Jul 4, 1990" in [locale]); empty when there is none. */
internal fun birthDateLabel(value: String, locale: Locale = Locale.getDefault()): String = birthDateMillis(value)?.let { millis ->
    DateFormat.getDateInstance(DateFormat.MEDIUM, locale).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(millis))
}.orEmpty()

private val DATE_PATTERN = Regex("""(?:^|[^a-z])(d{1,2}|m{1,2}|y{2,4})([./\- ]?)(d{1,2}|m{1,2}|y{2,4})\2(d{1,2}|m{1,2}|y{2,4})(?:$|[^a-z])""", RegexOption.IGNORE_CASE)
private val YEAR_FIRST_LANGUAGES = setOf("ja", "zh", "ko", "hu", "lt", "sv", "mn", "fa")
private val MONTH_FIRST_COUNTRIES = setOf("US", "PH", "FM", "MH", "PW", "AS", "GU", "MP", "VI", "UM")

/**
 * A birth date written the way one text field asks for it, the same rule as the browser extension: a pattern in the
 * field's [hint] ("MM-DD-YYYY" as a placeholder or hint) is followed; otherwise [locale] decides (07/04/1990 in the US,
 * 1990-07-04 in Japan, 04/07/1990 elsewhere). Empty when there is no well-formed date.
 */
internal fun birthDateText(value: String, hint: String?, locale: Locale = Locale.getDefault()): String {
    val date = validBirthDate(value) ?: return ""
    val (year, month, day) = Triple(date.substring(0, 4), date.substring(5, 7), date.substring(8, 10))
    DATE_PATTERN.find(hint.orEmpty())?.let { match ->
        val tokens = listOf(match.groupValues[1], match.groupValues[3], match.groupValues[4]).map { it.lowercase(Locale.ROOT) }
        if (tokens.map { it[0] }.toSet().size == 3) return tokens.joinToString(match.groupValues[2]) { token ->
            when (token[0]) {
                'y' -> if (token.length == 2) year.substring(2) else year
                'm' -> if (token.length == 1) month.toInt().toString() else month
                else -> if (token.length == 1) day.toInt().toString() else day
            }
        }
    }
    return when {
        locale.language in YEAR_FIRST_LANGUAGES -> "$year-$month-$day"
        locale.country in MONTH_FIRST_COUNTRIES -> "$month/$day/$year"
        else -> "$day/$month/$year"
    }
}

/** What a field kind is called in the picker. Labels only, never the stored values. */
internal fun ProfileField.summaryLabel(): String = when (this) {
    ProfileField.NAME, ProfileField.GIVEN_NAME, ProfileField.FAMILY_NAME -> "Name"
    ProfileField.EMAIL -> "Email"
    ProfileField.PHONE -> "Phone"
    ProfileField.ADDRESS1, ProfileField.ADDRESS2, ProfileField.UNIT, ProfileField.FULL_ADDRESS -> "Address"
    ProfileField.CITY -> "City"
    ProfileField.STATE -> "State"
    ProfileField.POSTAL_CODE -> "Postal code"
    ProfileField.COUNTRY -> "Country"
    ProfileField.BIRTH_DATE, ProfileField.BIRTH_DAY, ProfileField.BIRTH_MONTH, ProfileField.BIRTH_YEAR -> "Birth date"
}

/** "Name · Email · Phone +2": the kinds a profile will fill, in a fixed order, at most [shown] of them. */
internal fun profileFillSummary(kinds: Collection<ProfileField>, shown: Int = 3): String {
    val labels = kinds.sortedBy { it.ordinal }.map { it.summaryLabel() }.distinct()
    if (labels.isEmpty()) return "Autofill details"
    return labels.take(shown).joinToString(" · ") + if (labels.size > shown) " +${labels.size - shown}" else ""
}

/** What the user sees for [field]: the value it fills, except that a name part shows the whole name. */
private fun AutofillProfile.shownValue(field: ProfileField): String = when {
    field == ProfileField.GIVEN_NAME || field == ProfileField.FAMILY_NAME -> value(ProfileField.NAME)
    field.birth -> birthDateLabel(birthDate)
    else -> value(field)
}.trim()

/**
 * "Alice Smith · alice@example.com · 12 Main St +2": the values a profile fills for [kinds], in a fixed order, at most
 * [shown] of them. A value equal to [except] (the one already shown as the suggestion's main line) is left out.
 */
internal fun profileFillPreview(profile: AutofillProfile, kinds: Collection<ProfileField>, shown: Int = 3, except: String = ""): String {
    val values = kinds.distinct().sortedBy { it.ordinal }.map { profile.shownValue(it) }
        .filter { it.isNotBlank() && it != except.trim() }.distinct()
    return values.take(shown).joinToString(" · ") + if (values.size > shown) " +${values.size - shown}" else ""
}

/** What a picked profile fills: each requested field that the profile has a non-blank value for. Nothing else. */
internal fun <K> profileFillValues(profile: AutofillProfile, fields: Map<K, ProfileField>): Map<K, String> =
    fields.mapValues { (_, field) -> profile.value(field) }.filterValues { it.isNotBlank() }

/** The eleven parts as the shared compare-and-merge rule reads them ([ProfileMerge.PARTS]). */
internal fun AutofillProfile.mergeParts(): Map<String, String> = mapOf("name" to name, "email" to email, "phone" to phone,
    "address1" to address1, "address2" to address2, "unit" to unit, "city" to city, "state" to state,
    "postalCode" to postalCode, "country" to country, "birthDate" to birthDate)

/** What a field captures when its form is saved; a full-address box captures nothing (it can't be split reliably). */
internal fun ProfileField.captureSlot(): CaptureSlot? = when (this) {
    ProfileField.NAME -> CaptureSlot.NAME
    ProfileField.GIVEN_NAME -> CaptureSlot.GIVEN_NAME
    ProfileField.FAMILY_NAME -> CaptureSlot.FAMILY_NAME
    ProfileField.EMAIL -> CaptureSlot.EMAIL
    ProfileField.PHONE -> CaptureSlot.PHONE
    ProfileField.ADDRESS1 -> CaptureSlot.ADDRESS1
    ProfileField.ADDRESS2 -> CaptureSlot.ADDRESS2
    ProfileField.UNIT -> CaptureSlot.UNIT
    ProfileField.FULL_ADDRESS -> null
    ProfileField.CITY -> CaptureSlot.CITY
    ProfileField.STATE -> CaptureSlot.STATE
    ProfileField.POSTAL_CODE -> CaptureSlot.POSTAL_CODE
    ProfileField.COUNTRY -> CaptureSlot.COUNTRY
    // A birth date is only filled, never saved from a form.
    ProfileField.BIRTH_DATE, ProfileField.BIRTH_DAY, ProfileField.BIRTH_MONTH, ProfileField.BIRTH_YEAR -> null
}

/**
 * What [field] fills from this profile, as the shared rule compares it (SPEC 5): a name box by the whole name, line 2 by
 * the address2 or unit it fills, a full-address box by all its parts. Equal keys mean the same suggestion.
 */
internal fun AutofillProfile.fillKey(field: ProfileField): List<String> {
    val parts = mergeParts()
    fun key(part: String) = ProfileMerge.ownKey(parts, part)
    return when (field) {
        ProfileField.NAME, ProfileField.GIVEN_NAME, ProfileField.FAMILY_NAME -> listOf(key("name"))
        ProfileField.EMAIL -> listOf(key("email"))
        ProfileField.PHONE -> listOf(key("phone"))
        ProfileField.ADDRESS1 -> listOf(key("address1"))
        ProfileField.ADDRESS2 -> listOf(key("address2").ifEmpty { key("unit") })
        ProfileField.UNIT -> listOf(key("unit"))
        ProfileField.FULL_ADDRESS -> listOf("address1", "address2", "unit", "city", "state", "postalCode", "country").map(::key)
        ProfileField.CITY -> listOf(key("city"))
        ProfileField.STATE -> listOf(key("state"))
        ProfileField.POSTAL_CODE -> listOf(key("postalCode"))
        ProfileField.COUNTRY -> listOf(key("country"))
        // Each part of a birth date lists one row per birth date.
        ProfileField.BIRTH_DATE, ProfileField.BIRTH_DAY, ProfileField.BIRTH_MONTH, ProfileField.BIRTH_YEAR -> listOf(key("birthDate"))
    }
}

/**
 * SPEC 5 for one field: of [items] (each with its profile, in the app's order), the ones to list there, so each value
 * shows once, from the most complete profile that has it.
 */
internal fun <T> uniqueForField(items: List<T>, field: ProfileField, profileOf: (T) -> AutofillProfile): List<T> =
    ProfileMerge.uniqueRows(items, { profileOf(it).fillKey(field) }, { ProfileMerge.filled(profileOf(it).mergeParts()) },
        { item -> profileOf(item).mergeParts().let { parts -> ProfileMerge.PARTS.map { ProfileMerge.ownKey(parts, it) } } })

internal fun VaultEntry.autofillProfile(): AutofillProfile? =
    if (type == EntryType.AUTOFILL) AutofillProfile.decode(primaryValue) else null
