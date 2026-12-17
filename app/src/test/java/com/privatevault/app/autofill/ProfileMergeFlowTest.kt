package com.privatevault.app.autofill

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The Android flow around the shared rule: the review's re-check, the form capture, and the save prompt's pre-check. */
class ProfileMergeFlowTest {
    private val home = mapOf("name" to "Test Person", "email" to "test@example.com", "phone" to "(512) 555-0100",
        "address1" to "12 Main Street", "city" to "Austin", "state" to "Texas", "postalCode" to "78701", "country" to "United States")

    private fun json(values: Map<String, String>) = JSONObject(values).toString()

    private fun full(values: Map<String, String>) = ProfileMerge.PARTS.associateWith { values[it].orEmpty() }

    // --- Applying an update ---------------------------------------------------------------------------------------

    @Test fun anUpdateAddsOnlyTheNewPartsAndKeepsUnknownKeys() {
        val stored = JSONObject(home).put("note", "kept").put("unit", "").toString()
        val capture = full(home + mapOf("email" to "TEST@example.com", "unit" to "Apt 4"))
        val shown = ProfileMerge.classify(capture, listOf(ProfileMerge.Saved("a", ProfileMerge.valuesOf(JSONObject(stored)))))
        assertEquals(ProfileMerge.Classification(ProfileMerge.Result.UPDATE, "a", listOf("unit")), shown)
        val merged = JSONObject(requireNotNull(ProfileMerge.mergedValue(capture, listOf("a" to stored), shown)))
        assertEquals("Apt 4", merged.getString("unit"))
        assertEquals("kept", merged.getString("note"))
        // The saved email keeps its own spelling: only listed parts change.
        assertEquals("test@example.com", merged.getString("email"))
    }

    @Test fun aConflictUpdateReplacesOnlyTheShownParts() {
        val capture = full(home + mapOf("phone" to "+1 512 555 0199", "address2" to "Floor 2"))
        val shown = ProfileMerge.classify(capture, listOf(ProfileMerge.Saved("a", home)))
        assertEquals(ProfileMerge.Result.CONFLICT_UPDATE, shown.result)
        assertEquals(listOf("address2"), shown.add)
        assertEquals(listOf("phone"), shown.replace)
        val merged = JSONObject(requireNotNull(ProfileMerge.mergedValue(capture, listOf("a" to json(home)), shown)))
        assertEquals("+1 512 555 0199", merged.getString("phone"))
        assertEquals("Floor 2", merged.getString("address2"))
        assertEquals("12 Main Street", merged.getString("address1"))
    }

    @Test fun nothingIsWrittenWhenTheVaultChangedSinceTheReview() {
        val capture = full(home + mapOf("unit" to "Apt 4"))
        val shown = ProfileMerge.classify(capture, listOf(ProfileMerge.Saved("a", home)))
        assertEquals(ProfileMerge.Result.UPDATE, shown.result)
        // Another device added the unit meanwhile: now already saved, nothing to write.
        assertNull(ProfileMerge.mergedValue(capture, listOf("a" to json(home + ("unit" to "#4"))), shown))
        // A more complete match appeared: the update would go to it instead, so ask again.
        assertNull(ProfileMerge.mergedValue(capture, listOf("a" to json(home), "b" to json(home + ("address2" to "Floor 9"))), shown))
        assertNull(ProfileMerge.mergedValue(capture, emptyList(), shown))
        // Already saved and new never write.
        assertNull(ProfileMerge.mergedValue(capture, listOf("a" to json(home)), ProfileMerge.Classification(ProfileMerge.Result.NEW)))
    }

    @Test fun savedProfilesAreReadFromTheirStoredJson() {
        val saved = requireNotNull(ProfileMerge.savedOf("a", JSONObject(home).put("phone", 5125550100L).put("extra", "x").toString()))
        assertEquals("a", saved.id)
        assertEquals(ProfileMerge.PARTS.toSet(), saved.values.keys)
        assertEquals("", saved.values["phone"])
        assertEquals("Test Person", saved.values["name"])
        assertNull(ProfileMerge.savedOf("b", "not json"))
    }

    @Test fun mergeNeverClears() {
        val saved = JSONObject(home)
        assertFalse(ProfileMerge.merge(saved, full(mapOf("name" to "", "email" to "  ")), ProfileMerge.PARTS, ProfileMerge.PARTS))
        assertEquals(JSONObject(home).toString(), saved.toString())
        assertFalse("add never overwrites", ProfileMerge.merge(saved, full(mapOf("phone" to "+44 20 7946 0000")), listOf("phone"), emptyList()))
    }

    // --- Reading the form -----------------------------------------------------------------------------------------

    @Test fun captureTakesTheFirstFilledBoxAndJoinsASplitName() {
        val capture = capturedProfile(listOf(CaptureSlot.EMAIL to "  ", CaptureSlot.EMAIL to " a@example.com ",
            CaptureSlot.GIVEN_NAME to "Test", CaptureSlot.FAMILY_NAME to "Person", CaptureSlot.STATE to "TX"))
        assertEquals("a@example.com", capture["email"])
        assertEquals("Test Person", capture["name"])
        assertEquals("TX", capture["state"])
        assertEquals(ProfileMerge.PARTS.toSet(), capture.keys)
        // A lone first-name box holds part of a name: it is not captured.
        assertEquals("", capturedProfile(listOf(CaptureSlot.GIVEN_NAME to "Test", CaptureSlot.EMAIL to "a@example.com"))["name"])
        assertEquals("Full Name", capturedProfile(listOf(CaptureSlot.NAME to "Full Name", CaptureSlot.GIVEN_NAME to "Test",
            CaptureSlot.FAMILY_NAME to "Person"))["name"])
    }

    @Test fun lineTwoIsReadAsTheUnitItFilled() {
        val saved = listOf(ProfileMerge.Saved("a", full(home + ("unit" to "Apt 4"))))
        val capture = full(home + ("address2" to "Apt 4"))
        val read = ProfileMerge.readLine2(capture, saved, formHasUnit = false)
        assertEquals("Apt 4", read["unit"]); assertEquals("", read["address2"])
        assertEquals(ProfileMerge.Result.ALREADY_SAVED, ProfileMerge.classify(read, saved).result)
        assertEquals(capture, ProfileMerge.readLine2(capture, saved, formHasUnit = true))
        val other = full(home + ("address2" to "Apt 5"))
        assertEquals(other, ProfileMerge.readLine2(other, saved, formHasUnit = false))
    }

    // --- The save prompt's pre-check ------------------------------------------------------------------------------

    private val layout = listOf("name" to CaptureSlot.NAME, "email" to CaptureSlot.EMAIL, "phone" to CaptureSlot.PHONE,
        "address1" to CaptureSlot.ADDRESS1, "address2" to CaptureSlot.ADDRESS2, "unit" to CaptureSlot.UNIT, "city" to CaptureSlot.CITY,
        "state" to CaptureSlot.STATE, "postalCode" to CaptureSlot.POSTAL_CODE, "country" to CaptureSlot.COUNTRY)

    /** Whether the prompt is skipped for [capture] typed into a form with one box per part (or none for [missing] parts). */
    private fun skipped(capture: Map<String, String>, saved: List<Map<String, String>>, missing: Set<String> = emptySet()): Boolean {
        val fields = layout.filter { it.first !in missing }
        val check = ProfileSaveCheck.alreadySavedCheck(fields, saved.map(::full))
        return check.evaluate { field -> capture[field as String].orEmpty() }
    }

    private fun classified(capture: Map<String, String>, saved: List<Map<String, String>>, missing: Set<String> = emptySet()) =
        ProfileMerge.classify(full(capture.filterKeys { it !in missing }), saved.mapIndexed { index, it -> ProfileMerge.Saved("$index", full(it)) }).result

    @Test fun thePromptIsSkippedForDetailsWrittenAnotherWay() {
        val typed = mapOf("name" to "TEST  PERSON", "email" to "Test@Example.com ", "phone" to "512.555.0100",
            "address1" to "12 Main St.", "city" to "austin", "state" to "TX", "postalCode" to "78701-1234", "country" to "USA")
        assertTrue(skipped(typed, listOf(home)))
        assertTrue(skipped(typed + ("phone" to "+1 (512) 555-0100"), listOf(home)))
        assertTrue(skipped(typed + ("phone" to "1-512-555-0100"), listOf(home)))
        // Without a country box, the saved profile's country reads the national number.
        assertTrue(skipped(typed, listOf(home), missing = setOf("country")))
        assertTrue(skipped(mapOf("email" to "test@example.com", "unit" to "#4", "address2" to "Apartment 4B"),
            listOf(home + ("unit" to "Apt 4"), mapOf("address2" to "Unit 4b"))))
        assertTrue(skipped(emptyMap(), listOf(home)))
    }

    @Test fun thePromptShowsForAnythingNew() {
        assertFalse(skipped(home + ("unit" to "Apt 4"), listOf(home)))
        assertFalse(skipped(home + ("phone" to "+91 512 555 0100"), listOf(home)))
        assertFalse(skipped(home + ("country" to "India"), listOf(home)))
        assertFalse(skipped(home + ("email" to "test.person@example.com"), listOf(home)))
        assertFalse(skipped(home, emptyList()))
        // A national number read in another country is another number.
        assertFalse(skipped(home + ("country" to "GB"), listOf(home)))
        // "(0)" is deleted before reading: not this number.
        assertFalse(skipped(home + ("phone" to "+1 (0)512 555 0100"), listOf(home + ("phone" to "+1 0512 555 0100"))))
    }

    @Test fun aSplitNameBelongsToOneProfile() {
        val fields = listOf("given" to CaptureSlot.GIVEN_NAME, "family" to CaptureSlot.FAMILY_NAME)
        val saved = listOf(full(mapOf("name" to "Ann Marie Lee")), full(mapOf("name" to "Bo Test")))
        val check = ProfileSaveCheck.alreadySavedCheck(fields, saved)
        assertTrue(check.evaluate { mapOf("given" to "ann marie", "family" to "LEE")[it] })
        assertTrue(check.evaluate { mapOf("given" to "", "family" to "")[it] })
        assertFalse(check.evaluate { mapOf("given" to "Ann Marie", "family" to "Test")[it] })
        assertFalse(check.evaluate { mapOf("given" to "Ann", "family" to "")[it] })
    }

    /** The pre-check never hides the prompt for details the rule counts as new: every vector, then many variants. */
    @Test fun thePreCheckIsConservativeOnTheSharedVectors() {
        val vectors = JSONObject(requireNotNull(javaClass.classLoader?.getResource("autofill-vectors/profile-merge-vectors.json")).readText())
        val cases = vectors.getJSONArray("classify")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val savedArray = case.getJSONArray("saved")
            val saved = (0 until savedArray.length()).map { ProfileMerge.valuesOf(savedArray.getJSONObject(it).optJSONObject("values") ?: JSONObject()) }
            // What a form on Android can capture: no field captures a birth date.
            val capturable = CaptureSlot.entries.map { it.part }.toSet()
            val capture = ProfileMerge.valuesOf(case.optJSONObject("capture") ?: JSONObject())
                .mapValues { (part, value) -> if (part in capturable) value else "" }
            for (missing in listOf(emptySet(), setOf("country"))) {
                if (skipped(capture, saved, missing))
                    assertEquals(case.getString("note"), ProfileMerge.Result.ALREADY_SAVED, classified(capture, saved, missing))
            }
        }
    }

    @Test fun thePreCheckIsConservativeOnVariants() {
        val random = Random(20261217)
        val profiles = listOf(home,
            mapOf("name" to "José Núñez", "email" to "jose@example.com", "phone" to "098765 43210", "address1" to "4 Long Road",
                "address2" to "Flat 2", "city" to "Pune", "state" to "Maharashtra", "postalCode" to "411001", "country" to "India"),
            mapOf("name" to "Tess Unit", "phone" to "020 7946 0000", "address1" to "1 Court Place", "postalCode" to "SW1A 1AA", "country" to "UK"),
            mapOf("name" to "No Country", "phone" to "5125550100", "unit" to "Suite 9", "state" to "CA"),
            mapOf("name" to "Rome Test", "phone" to "06 1234 5678", "country" to "Italy", "postalCode" to "12345.6789"))
        val edits = listOf<(String) -> String>(
            { it }, { it.uppercase() }, { it.lowercase() }, { " $it " }, { it.replace(" ", "-") }, { it.replace(" ", "") },
            { "$it 1" }, { "1$it" }, { it.dropLast(1) }, { it.replace("0", "9") }, { "+$it" }, { "+1 $it" }, { "00$it" },
            { "0$it" }, { it.replace("Street", "St") }, { it.replace("Road", "Rd.") }, { "Apt $it" }, { "$it, Unit" },
            { it.replace("(", "").replace(")", "") }, { it.replace("1", "(0)1") }, { "" }, { "Unit" }, { it.replace(".", "") },
            { it.replace("é", "e") }, { "$it'" }, { "+44 $it" }, { "+91$it" },
        )
        var skips = 0
        repeat(4000) {
            val saved = profiles.shuffled(random).take(random.nextInt(1, profiles.size + 1))
            val base = profiles[random.nextInt(profiles.size)]
            val capture = ProfileMerge.PARTS.associateWith { part ->
                val source = if (random.nextInt(4) == 0) profiles[random.nextInt(profiles.size)] else base
                val value = source[part].orEmpty()
                if (random.nextInt(3) == 0) edits[random.nextInt(edits.size)](value) else value
            }
            val missing = if (random.nextBoolean()) emptySet() else setOf("country")
            if (skipped(capture, saved, missing)) {
                skips++
                assertEquals("$capture against $saved without $missing", ProfileMerge.Result.ALREADY_SAVED, classified(capture, saved, missing))
            }
        }
        assertTrue("the pre-check should skip some saved variants: $skips", skips > 100)
    }
}
