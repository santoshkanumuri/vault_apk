package com.privatevault.app.autofill

import android.view.View
import android.view.autofill.AutofillId
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.mock
import java.util.Locale

class BirthDateTest {
    private fun fieldOf(vararg attrs: Pair<String, String>, hints: List<String> = emptyList()): ProfileField? =
        profileField(hints.toSet(), attrs.toMap(), TEXT_INPUT)

    private fun select(id: Int, name: String, options: List<String>) = FormNode(id, htmlTag = "select",
        htmlAttributes = mapOf("name" to name), autofillType = View.AUTOFILL_TYPE_LIST, options = options)

    private val months = listOf("Month", "January", "February", "March", "April", "May", "June", "July", "August", "September",
        "October", "November", "December")
    private val days = listOf("Day") + (1..31).map(Int::toString)
    private val years = listOf("Year") + (2010 downTo 1920).map(Int::toString)

    @Test fun theStoredFormIsARealDayBetween1900And2100() {
        listOf("1990-07-04", "2000-02-29", "1900-01-01", "2024-12-31").forEach { assertEquals(it, validBirthDate(it)) }
        listOf("", "1990-7-4", "1990-02-30", "1900-02-29", "1899-12-31", "1990-13-01", "1990/07/04", "July 4, 1990")
            .forEach { assertNull(it, validBirthDate(it)) }
        assertEquals(647_049_600_000L, birthDateMillis("1990-07-04"))
        assertEquals("Jul 4, 1990", birthDateLabel("1990-07-04", Locale.US))
        assertEquals("", birthDateLabel("soon", Locale.US))
    }

    @Test fun aProfileKeepsItsBirthDateAndKeysThisVersionDoesNotKnow() {
        val stored = """{"name":"Alex","birthDate":"1990-07-04","company":"Acme","tags":["a"]}"""
        val profile = AutofillProfile.decode(stored)!!
        assertEquals("1990-07-04", profile.birthDate)
        val saved = JSONObject(profile.copy(city = "Austin").encode())
        assertEquals("Austin", saved.getString("city"))
        assertEquals("1990-07-04", saved.getString("birthDate"))
        assertEquals("Acme", saved.getString("company"))
        assertEquals("a", saved.getJSONArray("tags").getString(0))
        // Clearing the date removes the key, so an older device sees nothing it can't show.
        assertFalse(JSONObject(profile.copy(birthDate = "").encode()).has("birthDate"))
        assertTrue(AutofillProfile(birthDate = "1990-07-04").hasValue)
        assertEquals(Triple("1990", "07", "04"), profile.birthParts())
        assertEquals("", AutofillProfile(birthDate = "1990-02-30").value(ProfileField.BIRTH_DATE))
    }

    @Test fun aTextFieldGetsTheDateInItsOwnPatternOrTheLanguagesOrder() {
        val iso = "1990-07-04"
        assertEquals("07-04-1990", birthDateText(iso, "MM-DD-YYYY", Locale.UK))
        assertEquals("04/07/1990", birthDateText(iso, "dd/mm/yyyy", Locale.US))
        assertEquals("1990.07.04", birthDateText(iso, "YYYY.MM.DD", Locale.US))
        assertEquals("07041990", birthDateText(iso, "MMDDYYYY", Locale.US))
        assertEquals("7/4/90", birthDateText(iso, "Birthday M/D/YY", Locale.UK))
        assertEquals("an HTML date input", "1990-07-04", birthDateText(iso, "yyyy-mm-dd", Locale.US))
        assertEquals("07/04/1990", birthDateText(iso, null, Locale.US))
        assertEquals("04/07/1990", birthDateText(iso, "Date of birth", Locale.UK))
        assertEquals("1990-07-04", birthDateText(iso, "", Locale.JAPAN))
        assertEquals("a broken pattern is ignored", "07/04/1990", birthDateText(iso, "mm/mm/yyyy", Locale.US))
        assertEquals("", birthDateText("1990-02-30", "MM-DD-YYYY", Locale.US))
    }

    @Test fun hintsAutocompleteAndExactNamesFindTheDateAndItsParts() {
        assertEquals(ProfileField.BIRTH_DATE, fieldOf(hints = listOf("birthDateFull")))
        assertEquals(ProfileField.BIRTH_DAY, fieldOf(hints = listOf("birthDateDay")))
        assertEquals(ProfileField.BIRTH_MONTH, fieldOf(hints = listOf("birthDateMonth")))
        assertEquals(ProfileField.BIRTH_YEAR, fieldOf(hints = listOf("birthDateYear")))
        assertEquals(ProfileField.BIRTH_DATE, fieldOf("autocomplete" to "bday"))
        assertEquals(ProfileField.BIRTH_MONTH, fieldOf("autocomplete" to "bday-month"))
        assertEquals(ProfileField.BIRTH_DATE, fieldOf("name" to "date_of_birth"))
        assertEquals(ProfileField.BIRTH_DATE, fieldOf("id" to "dob"))
        assertEquals(ProfileField.BIRTH_YEAR, fieldOf("name" to "birth_year"))
        // An explicit other purpose still wins; a card expiry is never a birth date.
        assertNull(fieldOf("name" to "dob", "autocomplete" to "cc-exp"))
        assertNull(fieldOf("name" to "expiry_month"))
    }

    @Test fun dropDownsJoinAsDayMonthOrYearByTheirEntries() {
        val form = classifyProfileForm(listOf(webPage(htmlForm(htmlInput(0, name = "first_name"), htmlInput(1, name = "last_name"),
            select(2, "birthday", days), select(3, "birthMonth", months), select(4, "dob", years),
            select(5, "birthday", listOf("Yes", "No"))))), browser = true)!!
        assertEquals(ProfileField.BIRTH_DAY, form[2])
        assertEquals(ProfileField.BIRTH_MONTH, form[3])
        assertEquals(ProfileField.BIRTH_YEAR, form[4])
        assertNull("entries that are no part of a date", form[5])
        assertEquals(ProfileField.BIRTH_MONTH, birthPartOfList(listOf("Mo") + (1..12).map { "%02d".format(it) }))
        assertNull(birthPartOfList(listOf("Mr", "Ms")))
    }

    @Test fun aDateTypeFieldJoinsOnlyAsAWholeBirthDate() {
        val date = FormNode(7, hints = listOf("birthDateFull"), autofillType = View.AUTOFILL_TYPE_DATE, className = "android.widget.DatePicker")
        val other = FormNode(8, idEntry = "arrival", autofillType = View.AUTOFILL_TYPE_DATE, className = "android.widget.DatePicker")
        val form = classifyProfileForm(listOf(appScreen(appInput(6, idEntry = "full_name"), date, other)), browser = false)!!
        assertEquals(ProfileField.BIRTH_DATE, form[7])
        assertNull(form[8])
    }

    @Test fun dropDownEntriesMatchAMonthOrADayAnyWayTheyAreWritten() {
        assertEquals(7, profileOption(ProfileField.BIRTH_MONTH, "07", months))
        assertEquals(7, profileOption(ProfileField.BIRTH_MONTH, "07", listOf("Mon") + listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")))
        assertEquals(7, profileOption(ProfileField.BIRTH_MONTH, "07", listOf("MM") + (1..12).map(Int::toString)))
        assertEquals(4, profileOption(ProfileField.BIRTH_DAY, "04", days))
        assertEquals(4, profileOption(ProfileField.BIRTH_DAY, "04", listOf("DD") + (1..31).map { "%02d".format(it) }))
        assertEquals(21, profileOption(ProfileField.BIRTH_YEAR, "1990", years))
    }

    @Test fun eachWholeDateFieldRecordsHowItTakesADate() {
        val ids = List(4) { mock(AutofillId::class.java) }
        val text = htmlInput(0, name = "dob", placeholder = "MM-DD-YYYY")
        val html = htmlInput(1, type = "date", name = "birthdate")
        val native = FormNode(2, hints = listOf("birthDateFull"), autofillType = View.AUTOFILL_TYPE_DATE)
        val tree = FormTree(listOf(webPage(htmlForm(text, html)), appScreen(native)), ids)
        val formats = tree.dateFormats(mapOf(ids[0] to ProfileField.BIRTH_DATE, ids[1] to ProfileField.BIRTH_DATE,
            ids[2] to ProfileField.BIRTH_DATE, ids[3] to ProfileField.EMAIL))
        assertEquals("MM-DD-YYYY", formats[ids[0]]?.trim())
        assertEquals("yyyy-mm-dd", formats[ids[1]])
        assertEquals(DATE_FIELD, formats[ids[2]])
        assertNull(formats[ids[3]])
    }
}
