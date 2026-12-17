package com.privatevault.app.autofill

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import org.json.JSONObject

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
) {
    fun encode(): String = JSONObject().apply {
        put("name", name); put("email", email); put("phone", phone)
        put("address1", address1); put("address2", address2); put("unit", unit)
        put("city", city); put("state", state); put("postalCode", postalCode); put("country", country)
    }.toString()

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
    }

    val hasValue: Boolean get() = ProfileField.entries.any { value(it).isNotBlank() }

    companion object {
        fun decode(value: String): AutofillProfile? = runCatching {
            val json = JSONObject(value)
            AutofillProfile(json.optString("name"), json.optString("email"), json.optString("phone"),
                json.optString("address1"), json.optString("address2"), json.optString("unit"),
                json.optString("city"), json.optString("state"), json.optString("postalCode"),
                json.optString("country"))
        }.getOrNull()
    }
}

internal enum class ProfileField {
    NAME, GIVEN_NAME, FAMILY_NAME, EMAIL, PHONE, ADDRESS1, ADDRESS2, UNIT, FULL_ADDRESS, CITY, STATE, POSTAL_CODE, COUNTRY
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
}

/** "Name · Email · Phone +2": the kinds a profile will fill, in a fixed order, at most [shown] of them. */
internal fun profileFillSummary(kinds: Collection<ProfileField>, shown: Int = 3): String {
    val labels = kinds.sortedBy { it.ordinal }.map { it.summaryLabel() }.distinct()
    if (labels.isEmpty()) return "Autofill details"
    return labels.take(shown).joinToString(" · ") + if (labels.size > shown) " +${labels.size - shown}" else ""
}

/** What the user sees for [field]: the value it fills, except that a name part shows the whole name. */
private fun AutofillProfile.shownValue(field: ProfileField): String = when (field) {
    ProfileField.GIVEN_NAME, ProfileField.FAMILY_NAME -> value(ProfileField.NAME)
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

/** The ten parts as the shared compare-and-merge rule reads them ([ProfileMerge.PARTS]). */
internal fun AutofillProfile.mergeParts(): Map<String, String> = mapOf("name" to name, "email" to email, "phone" to phone,
    "address1" to address1, "address2" to address2, "unit" to unit, "city" to city, "state" to state,
    "postalCode" to postalCode, "country" to country)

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
