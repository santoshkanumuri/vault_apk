package com.privatevault.app.autofill

import android.app.assist.AssistStructure
import android.text.InputType
import android.view.autofill.AutofillId
import java.util.Locale

private val EMAIL_TOKENS = setOf("emailaddress", "email", "emailid")
private val GIVEN_NAME_TOKENS = setOf("givenname", "firstname", "fname")
private val FAMILY_NAME_TOKENS = setOf("familyname", "lastname", "lname", "surname")
private val PHONE_TOKENS = setOf("phone", "tel", "mobile", "mobilenumber", "phonenumber", "telephone", "telnational",
    "mobilephone", "cellphone")
private val POSTAL_CODE_TOKENS = setOf("postalcode", "zipcode", "zip", "pincode")
private val ADDRESS1_TOKENS = setOf("addressline1", "streetaddress", "street", "address1", "addresslineone")
private val ADDRESS2_TOKENS = setOf("addressline2", "address2", "addresslinetwo")
private val UNIT_TOKENS = setOf("addressline3", "apartment", "apartmentnumber", "apartmentno", "flat", "flatnumber", "flatno",
    "suite", "unit", "unitnumber", "unitno")
private val CITY_TOKENS = setOf("addresslevel2", "city", "town", "locality")
private val STATE_TOKENS = setOf("addresslevel1", "state", "province", "region")
private val COUNTRY_TOKENS = setOf("country", "countryname")
private val NAME_TOKENS = setOf("name", "fullname")
// HTML autocomplete (bday, bday-day…), Android hints (birthDateFull…) and exact field names. "birthday" is a whole
// date by name; a drop-down named so is told by its entries ([birthPartOfList]).
private val BIRTH_DATE_TOKENS = setOf("bday", "birthdatefull", "birthdate", "dateofbirth", "dob", "birthday")
private val BIRTH_DAY_TOKENS = setOf("bdayday", "birthdateday", "dobday", "birthdayday")
private val BIRTH_MONTH_TOKENS = setOf("bdaymonth", "birthdatemonth", "dobmonth", "birthmonth", "birthdaymonth")
private val BIRTH_YEAR_TOKENS = setOf("bdayyear", "birthdateyear", "dobyear", "birthyear", "birthdayyear")

// Purposes that are not stored contact details. Card data, credentials, codes and partial phone numbers must never be
// filled from a profile, whatever the field is called.
private val OTHER_PURPOSES = setOf("additionalname", "middlename", "honorificprefix", "honorificsuffix", "nickname", "username",
    "newusername", "password", "newpassword", "currentpassword", "onetimecode", "2faappotpcode", "smsotpcode", "emailotpcode",
    "organization", "organizationtitle", "addresslevel3", "addresslevel4", "countrycode", "phonecountrycode",
    "sex", "gender", "url", "photo", "impp", "language")

private fun otherPurpose(token: String): Boolean = token in OTHER_PURPOSES || token.startsWith("cc") || token.startsWith("creditcard") ||
    token.startsWith("transaction") || (token.startsWith("tel") && token !in PHONE_TOKENS)

/** Exact matches only: "name" is a full name, "firstname" is a given name, "username" is neither. */
private fun matchProfile(values: Set<String>, native: Boolean = false): ProfileField? {
    fun has(candidates: Set<String>) = candidates.any { it in values }
    return when {
        has(EMAIL_TOKENS) -> ProfileField.EMAIL
        has(PHONE_TOKENS) -> ProfileField.PHONE
        has(POSTAL_CODE_TOKENS) -> ProfileField.POSTAL_CODE
        "postaladdress" in values -> ProfileField.FULL_ADDRESS
        has(ADDRESS1_TOKENS) || (native && "address" in values) -> ProfileField.ADDRESS1
        has(ADDRESS2_TOKENS) -> ProfileField.ADDRESS2
        has(UNIT_TOKENS) -> ProfileField.UNIT
        has(CITY_TOKENS) -> ProfileField.CITY
        has(STATE_TOKENS) -> ProfileField.STATE
        has(COUNTRY_TOKENS) -> ProfileField.COUNTRY
        has(BIRTH_DAY_TOKENS) -> ProfileField.BIRTH_DAY
        has(BIRTH_MONTH_TOKENS) -> ProfileField.BIRTH_MONTH
        has(BIRTH_YEAR_TOKENS) -> ProfileField.BIRTH_YEAR
        has(BIRTH_DATE_TOKENS) -> ProfileField.BIRTH_DATE
        // Given and family names are checked before the full name, which only the single stored name can answer.
        has(GIVEN_NAME_TOKENS) -> ProfileField.GIVEN_NAME
        has(FAMILY_NAME_TOKENS) -> ProfileField.FAMILY_NAME
        has(NAME_TOKENS) -> ProfileField.NAME
        else -> null
    }
}

/**
 * Match explicit Autofill hints and unambiguous HTML field names, in that order. Never infer from a numeric input alone.
 * A native view's [idEntry] or [hintText] must equal a known name once punctuation is dropped, never merely contain one.
 */
internal fun profileField(hints: Set<String>, attributes: Map<String, String>, inputType: Int,
    idEntry: String? = null, hintText: String? = null): ProfileField? {
    if (attributes["type"]?.trim()?.lowercase(Locale.ROOT) in setOf("password", "hidden") || isPasswordInputType(inputType)) return null
    val tokens = purposeTokens(hints, attributes["autocomplete"]).map(::normalizeToken).filter { it.isNotEmpty() }.toSet()
    if (tokens.any(::otherPurpose)) return null
    matchProfile(tokens)?.let { return it }
    val names = listOf(attributes["name"], attributes["id"]).map(::normalizeToken).filter { it.isNotEmpty() }.toSet()
    val labels = listOf(idEntry, hintText).map(::normalizeToken).filter { it.isNotEmpty() }.toSet()
    // "cardholder" next to id="name" is still a card field.
    if ((names + labels).any { it.startsWith("cc") || it.startsWith("card") || it.startsWith("creditcard") }) return null
    // A web field named exactly "address" is the street line, as the browser extension reads it.
    matchProfile(names, native = true)?.let { return it }
    matchProfile(labels, native = true)?.let { return it }
    return when {
        inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_PHONE -> ProfileField.PHONE
        inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
            inputType and InputType.TYPE_MASK_VARIATION in setOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS) -> ProfileField.EMAIL
        else -> null
    }
}

/**
 * Whether a locked vault should offer "Unlock to fill your details" for a profile form, as the Windows extension decides:
 * two or more different kinds, or one kind other than e-mail or phone. A lone e-mail or phone box (or several boxes of
 * that one kind) is usually a sign-in, newsletter or search box. Every Android match other than e-mail and phone comes
 * from an exact hint or name ([profileField]), so a lone street or postal code field counts as explicit.
 * A form with a password, new-password or code field is a login and never qualifies.
 */
internal fun lockedProfileOfferWorthwhile(kinds: Collection<ProfileField>, loginForm: Boolean): Boolean {
    if (loginForm) return false
    val distinct = kinds.toSet()
    return distinct.size >= 2 || distinct.singleOrNull()?.let { it != ProfileField.EMAIL && it != ProfileField.PHONE } == true
}

internal fun profileFields(structure: AssistStructure, browser: Boolean): Map<AutofillId, ProfileField>? =
    profileForm(structure, browser)?.fields

/** A contact form's fields and, for its state or country drop-downs, their entries. */
/**
 * A contact form's fields and, for its drop-downs, their entries. [formats] holds, for each whole-birth-date field, how it
 * takes a date: [DATE_FIELD] for a date-type field, else the text written on it (placeholder, hint) that may name a pattern.
 */
internal class ProfileForm(val fields: Map<AutofillId, ProfileField>, val options: Map<AutofillId, List<String>>,
    val formats: Map<AutofillId, String> = emptyMap())

internal fun profileForm(structure: AssistStructure, browser: Boolean): ProfileForm? {
    val tree = formTree(structure) ?: return null
    val fields = classifyProfileForm(tree.roots, browser)?.entries?.associate { (index, field) -> tree.ids[index] to field } ?: return null
    return ProfileForm(fields, tree.listOptions(fields.keys), tree.dateFormats(fields))
}

/** What a picked profile puts in each field: text, a date, or the matching drop-down entry. Fields with no fitting entry are left out. */
internal fun profileAutofillValues(profile: AutofillProfile, fields: Map<AutofillId, ProfileField>,
    options: Map<AutofillId, List<String>>, formats: Map<AutofillId, String> = emptyMap()): Map<AutofillId, android.view.autofill.AutofillValue> =
    profileFillValues(profile, fields).mapNotNull { (id, value) ->
        val field = fields.getValue(id)
        when {
            field == ProfileField.BIRTH_DATE && formats[id] == DATE_FIELD -> birthDateMillis(value)?.let(android.view.autofill.AutofillValue::forDate)
            field == ProfileField.BIRTH_DATE && options[id].isNullOrEmpty() -> birthDateText(value, formats[id]).takeIf(String::isNotEmpty)
                ?.let(android.view.autofill.AutofillValue::forText)
            else -> profileAutofillValue(field, value, options[id])
        }?.let { id to it }
    }.toMap()

/** The [ProfileForm.formats] mark of a field that takes a date value (an Android date field or an HTML date input). */
internal const val DATE_FIELD = "\u0000date"
