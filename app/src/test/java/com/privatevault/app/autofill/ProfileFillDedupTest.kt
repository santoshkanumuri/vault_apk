package com.privatevault.app.autofill

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Each field lists each value once (shared rule, SPEC 5), as Android's fields fill a profile. */
class ProfileFillDedupTest {
    private val home = AutofillProfile(name = "Test Person", email = "test@example.com", phone = "(512) 555-0100",
        address1 = "12 Main Street", city = "Austin", state = "TX", postalCode = "78701", country = "US")
    private val work = AutofillProfile(name = "Test Person", email = "TEST@work.example", phone = "512.555.0100",
        address1 = "1 Office Road", unit = "Suite 4", city = "Austin", state = "Texas", postalCode = "78702", country = "United States")
    private val short = AutofillProfile(name = "test  person", email = "test@example.com")

    private fun rows(field: ProfileField, vararg profiles: Pair<String, AutofillProfile>) =
        uniqueForField(profiles.toList(), field) { it.second }.map { it.first }

    @Test fun eachFieldShowsEachValueOnceFromTheMostCompleteProfile() {
        val all = arrayOf("short" to short, "home" to home, "work" to work)
        // One name in three spellings: shown once, from the profile with the most details (work has a unit too).
        assertEquals(listOf("work"), rows(ProfileField.NAME, *all))
        assertEquals(listOf("work"), rows(ProfileField.GIVEN_NAME, *all))
        assertEquals(listOf("home", "work"), rows(ProfileField.EMAIL, *all))
        // The same phone written two ways, both read in the US.
        assertEquals(listOf("work"), rows(ProfileField.PHONE, *all))
        assertEquals(listOf("home", "work"), rows(ProfileField.ADDRESS1, *all))
        assertEquals(listOf("work"), rows(ProfileField.CITY, *all))
        assertEquals(listOf("work"), rows(ProfileField.STATE, *all))
        assertEquals(listOf("home", "work"), rows(ProfileField.POSTAL_CODE, *all))
        assertEquals(listOf("home", "work"), rows(ProfileField.FULL_ADDRESS, *all))
    }

    @Test fun lineTwoComparesTheAddressLineOrUnitItFills() {
        val a = AutofillProfile(name = "A", address2 = "Apt 4")
        val b = AutofillProfile(name = "B", unit = "#4", city = "Austin")
        assertEquals(listOf("b"), rows(ProfileField.ADDRESS2, "a" to a, "b" to b))
        assertEquals(a.fillKey(ProfileField.ADDRESS2), b.fillKey(ProfileField.ADDRESS2))
    }

    @Test fun formFieldsCaptureTheirParts() {
        assertNull(ProfileField.FULL_ADDRESS.captureSlot())
        // A birth date is only filled, never saved from a form.
        ProfileField.entries.filter { it.birth }.forEach { assertNull(it.name, it.captureSlot()) }
        ProfileField.entries.filter { it != ProfileField.FULL_ADDRESS && !it.birth }.forEach { field ->
            val slot = requireNotNull(field.captureSlot())
            assertEquals(field.name, field.name.replace("_", "").lowercase().let { name ->
                when (name) { "givenname", "familyname" -> "name"; else -> ProfileMerge.PARTS.first { it.lowercase() == name } }
            }, slot.part)
        }
        assertEquals(ProfileMerge.PARTS, work.mergeParts().keys.toList())
        assertEquals(work.mergeParts(), ProfileMerge.valuesOf(org.json.JSONObject(work.encode())))
    }
}
