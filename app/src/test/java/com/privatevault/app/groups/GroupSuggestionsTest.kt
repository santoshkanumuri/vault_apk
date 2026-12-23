package com.privatevault.app.groups

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The suggestions of Add items. The vector file is byte-identical in the Windows repository. */
class GroupSuggestionsTest {
    private val vectors = JSONObject(requireNotNull(javaClass.classLoader?.getResource("groups/suggestions-v1.json")).readText())

    private fun items(array: JSONArray) = (0 until array.length()).map(array::getJSONObject).map {
        SuggestionItem(it.getString("id"), it.getString("title"), it.getString("host"), it.getString("linkedCodeId"))
    }

    @Test fun `shared vectors`() {
        assertEquals("nuvori-group-suggestions-v1", vectors.getString("format"))
        val cases = vectors.getJSONArray("cases")
        assertTrue(cases.length() >= 12)
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val expected = case.getJSONArray("suggested").let { ids -> (0 until ids.length()).map(ids::getString) }
            assertEquals(case.getString("name"), expected,
                GroupSuggestions.suggest(case.getString("group"), items(case.getJSONArray("members")), items(case.getJSONArray("candidates"))))
        }
    }

    @Test fun `words split on everything but letters and digits`() {
        assertEquals(listOf("a1", "b", "muller", "co"), GroupSuggestions.words(" A1_b/Müller & Co. "))
        assertEquals(emptyList<String>(), GroupSuggestions.words(" -- "))
    }

    @Test fun `a two-letter name needs to be the only one`() {
        assertEquals(listOf("bt"), GroupSuggestions.keys("My BT account"))
        assertEquals(emptyList<String>(), GroupSuggestions.keys("BT TV"))
    }

    @Test fun `eight name matches leave no room for the others`() {
        val members = listOf(SuggestionItem("m", "Portal", "acme.example"))
        val many = listOf(SuggestionItem("other", "Side", "acme.example")) + (1..9).map { SuggestionItem("$it", "Zebra $it") }
        assertEquals((1..8).map { "$it" }, GroupSuggestions.suggest("Zebra", members, many))
        assertEquals(listOf("1", "2", "other"), GroupSuggestions.suggest("Zebra", members, many.take(3)))
    }
}
