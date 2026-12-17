package com.privatevault.app.autofill

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shared profile compare-and-merge vectors (`autofill-vectors/profile-merge-vectors.json`, an identical copy of
 * nuvori-build/shared/profile-merge/vectors.json, which Nuvori for Windows and its extension test too as
 * `shared/profile-merge-vectors.json`; change it in both repositories together). Every case must pass.
 */
class ProfileMergeVectorsTest {
    private val vectors: JSONObject by lazy {
        JSONObject(requireNotNull(javaClass.classLoader?.getResource("autofill-vectors/profile-merge-vectors.json")).readText())
    }

    private fun strings(array: JSONArray?): List<String> = (0 until (array?.length() ?: 0)).map { array!!.getString(it) }

    private fun keys(json: JSONObject): Set<String> = json.keys().asSequence().toSet()

    private fun values(json: JSONObject?): Map<String, String> = json?.let(ProfileMerge::valuesOf) ?: ProfileMerge.PARTS.associateWith { "" }

    private fun saved(array: JSONArray): List<ProfileMerge.Saved> = (0 until array.length()).map { index ->
        val profile = array.getJSONObject(index)
        ProfileMerge.Saved(profile.getString("id"), values(profile.optJSONObject("values")))
    }

    @Test fun partsAndTablesMatchTheSharedFile() {
        assertEquals(1, vectors.getInt("version"))
        assertEquals(strings(vectors.getJSONArray("parts")), ProfileMerge.PARTS)
        val tables = vectors.getJSONObject("tables")
        val states = tables.getJSONObject("usStates")
        assertEquals(keys(states), ProfileMerge.US_STATES.keys)
        ProfileMerge.US_STATES.forEach { (code, name) -> assertEquals(code, states.getString(code), name) }
        val countries = tables.getJSONObject("countries")
        assertEquals(keys(countries), ProfileMerge.COUNTRIES.keys)
        ProfileMerge.COUNTRIES.forEach { (code, country) ->
            val expected = countries.getJSONObject(code)
            assertEquals(code, expected.getString("callingCode"), country.callingCode)
            assertEquals(code, strings(expected.getJSONArray("names")), country.names)
        }
        assertEquals(strings(tables.getJSONArray("keepTrunkZero")), ProfileMerge.KEEP_TRUNK_ZERO)
        val street = tables.getJSONObject("streetWords")
        assertEquals(keys(street), ProfileMerge.STREET_WORDS.keys)
        ProfileMerge.STREET_WORDS.forEach { (long, short) -> assertEquals(long, street.getString(long), short) }
        assertEquals(strings(tables.getJSONArray("unitWords")), ProfileMerge.UNIT_WORDS)
    }

    @Test fun sameVectors() {
        val cases = vectors.getJSONArray("same")
        assertTrue(cases.length() >= 30)
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val part = case.getString("part")
            // As the profiles hold them: the country part, then the compared part (which wins for a country case).
            fun side(value: String, country: String) = mapOf("country" to country) + (part to value)
            val left = side(case.getString("a"), case.optString("aCountry"))
            val right = side(case.getString("b"), case.optString("bCountry"))
            val expected = case.getBoolean("same")
            assertEquals(case.getString("note"), expected, ProfileMerge.same(part, left, right))
            assertEquals(case.getString("note") + " (swapped)", expected, ProfileMerge.same(part, right, left))
        }
    }

    @Test fun classifyAndMergeVectors() {
        val cases = vectors.getJSONArray("classify")
        assertTrue(cases.length() >= 20)
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val note = case.getString("note")
            val savedArray = case.getJSONArray("saved")
            val saved = saved(savedArray)
            val capture = values(case.optJSONObject("capture"))
            val got = ProfileMerge.classify(capture, saved)
            val expected = case.getJSONObject("expected")
            assertEquals(note, expected.getString("result"), got.result.wire)
            assertEquals(note, if (expected.isNull("target")) null else expected.getString("target"), got.target)
            assertEquals(note, strings(expected.optJSONArray("add")), got.add)
            assertEquals(note, strings(expected.optJSONArray("replace")), got.replace)
            val merged = expected.optJSONObject("merged") ?: continue
            val target = (0 until savedArray.length()).map { savedArray.getJSONObject(it) }.first { it.getString("id") == got.target }
            val json = JSONObject(target.optJSONObject("values")?.toString() ?: "{}")
            ProfileMerge.merge(json, capture, got.add, got.replace)
            val kept = keys(json).filter { (json.opt(it) as? String)?.isNotBlank() == true }.associateWith { json.getString(it) }
            assertEquals(note, keys(merged).associateWith { merged.get(it) }, kept)
            // The same through the path the save review uses: it re-checks the vault and writes the merged JSON.
            val pairs = (0 until savedArray.length()).map { savedArray.getJSONObject(it) }
                .map { it.getString("id") to (it.optJSONObject("values")?.toString() ?: "{}") }
            val written = JSONObject(requireNotNull(ProfileMerge.mergedValue(capture, pairs, got)) { note })
            assertEquals(note, kept, keys(written).filter { (written.opt(it) as? String)?.isNotBlank() == true }.associateWith { written.getString(it) })
        }
    }

    @Test fun menuVectors() {
        val cases = vectors.getJSONArray("menu")
        assertTrue(cases.length() >= 5)
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val shown = ProfileMerge.menu(saved(case.getJSONArray("profiles")), listOf(case.getString("part"))).map { it.id }
            assertEquals(case.getString("note"), strings(case.getJSONArray("expected")), shown)
        }
    }
}
