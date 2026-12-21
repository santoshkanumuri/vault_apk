package com.privatevault.app.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "On your devices", rule `item-devices-v1`. The vector file is byte-identical in the Windows repository. */
class ItemDevicesTest {
    private val vectors = JSONObject(requireNotNull(javaClass.classLoader?.getResource("sync-vectors/item-devices-v1.json")).readText())

    /** The English words of `strings_on_your_devices.xml`. */
    private val words = object : ItemDevicesRules.Words {
        override fun allDevices() = "on all your devices"
        override fun on(names: String) = "on $names"
        override fun notYet(names: String, count: Int) = if (count == 1) "$names hasn't got it yet" else "$names haven't got it yet"
        override fun notChecked(names: String) = "not checked yet on $names"
        override fun two(first: String, second: String) = "$first and $second"
        override fun devices(count: Int) = "$count devices"
    }

    private fun counters(json: JSONObject?): Map<String, Long>? =
        json?.let { value -> value.keys().asSequence().associateWith { value.getLong(it) } }

    private fun strings(array: JSONArray) = (0 until array.length()).map { array.getString(it) }

    @Test fun everyCaseReadsAsTheSharedRuleSays() {
        val cases = vectors.getJSONArray("cases")
        assertTrue(cases.length() >= 15)
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val name = case.getString("name")
            val members = case.getJSONArray("members").let { array ->
                (0 until array.length()).map { array.getJSONObject(it) }.map {
                    ItemDevicesRules.Member(it.getString("deviceId"), it.getString("name"), it.getBoolean("active"))
                }
            }
            val changes = case.getJSONArray("changes").let { array ->
                (0 until array.length()).map { array.getJSONObject(it) }.map {
                    ItemDevicesRules.Held(it.getString("deviceId"), it.getLong("sequence"), it.getBoolean("delete"),
                        counters(it.getJSONObject("version"))!!, it.getLong("at"))
                }
            }
            val applied = case.getJSONObject("applied").let { json ->
                json.keys().asSequence().associateWith { counters(json.getJSONObject(it))!! }
            }
            val result = ItemDevicesRules.result(case.getString("localId"), members, counters(case.optJSONObject("state")),
                changes, applied)
            val expect = case.optJSONObject("expect")
            if (expect == null) { assertNull(name, result); continue }
            requireNotNull(result) { name }
            assertEquals(name, expect.getBoolean("changedHere"), result.changedHere)
            assertEquals(name, if (expect.isNull("changedBy")) null else expect.getString("changedBy"), result.changedBy)
            assertEquals(name, expect.getLong("at"), result.at)
            assertEquals(name, strings(expect.getJSONArray("has")), result.has)
            assertEquals(name, strings(expect.getJSONArray("missing")), result.missing)
            assertEquals(name, strings(expect.getJSONArray("notChecked")), result.notChecked)
            assertEquals(name, expect.getBoolean("all"), result.all)
            assertEquals(name, expect.getBoolean("waiting"), result.waiting)
            assertEquals(name, expect.getString("devices"), ItemDevicesRules.clause(result, words))
        }
    }

    /** RC: an unknown head reads "not checked yet" and never counts towards "on all your devices". */
    @Test fun aDeviceThatNeverReportedIsNeverCountedAsHavingIt() {
        val members = listOf(ItemDevicesRules.Member("phone", "Pixel 8", true), ItemDevicesRules.Member("laptop", "Laptop", true))
        val change = ItemDevicesRules.Held("phone", 5, false, mapOf("phone" to 1L), 0L)
        val result = requireNotNull(ItemDevicesRules.result("phone", members, mapOf("phone" to 1L), listOf(change), emptyMap()))
        assertEquals(ItemDevicesRules.Has.NOT_CHECKED, result.devices.single().has)
        assertEquals(false, result.all)
        assertEquals("not checked yet on Laptop", ItemDevicesRules.clause(result, words))
    }
}
