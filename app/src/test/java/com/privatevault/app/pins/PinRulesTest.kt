package com.privatevault.app.pins

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.privatevault.app.sync.ItemTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** PINs: names, values, icons and the gate, checked against the vectors Windows uses too. */
class PinRulesTest {
    private val vectors: JsonObject by lazy {
        listOf(File("."), File(".."), File("../.."))
            .map { File(it, "docs/pins/pins.json") }.firstOrNull { it.exists() }
            ?.let { JsonParser.parseString(it.readText(Charsets.UTF_8)).asJsonObject } ?: error("pins.json not found")
    }

    private fun cases(name: String): List<JsonObject> = vectors.getAsJsonArray(name).map { it.asJsonObject }
        .also { assertTrue(name, it.isNotEmpty()) }

    private fun JsonObject.text(name: String): String? = get(name)?.takeUnless { it.isJsonNull }?.asString

    @Test fun theTypeFeatureAndLimitsAreTheSharedOnes() {
        assertEquals(PinRules.TYPE, vectors.text("type"))
        assertEquals(vectors.text("feature"), ItemTypes.FEATURES[PinRules.TYPE])
        val limits = vectors.getAsJsonObject("limits")
        fun limit(name: String) = limits.get(name).asLong
        assertEquals(limit("nameMax"), PinRules.NAME_MAX.toLong())
        assertEquals(limit("pinMin"), PinRules.PIN_MIN.toLong())
        assertEquals(limit("pinMax"), PinRules.PIN_MAX.toLong())
        assertEquals(limit("shownSeconds") * 1000, PinRules.SHOWN_MILLIS)
        assertEquals(limit("grantSeconds") * 1000, PinCheckRules.PROOF_MILLIS)
        assertEquals(limit("clipboardMaxSeconds") * 1000, PinRules.CLIPBOARD_MAX_MILLIS)
        assertEquals(limit("wrongPasswords"), PinCheckRules.WRONG_PASSWORDS.toLong())
        assertEquals(limit("maskedSlots"), PinRules.MASKED_SLOTS.toLong())
    }

    @Test fun aTypedPinIsSavedOrRefusedAsTheVectorsSay() = cases("normalize").forEach { case ->
        val typed = requireNotNull(case.text("typed"))
        assertEquals(typed, case.text("pin"), PinRules.normalize(typed))
        assertEquals(typed, case.text("reason"), PinRules.problem(typed)?.key)
    }

    @Test fun aLinkedItemsPageNamesItsPinsShortly() = cases("label").forEach { case ->
        assertEquals(case.toString(), case.text("label"), PinRules.label(case.text("title").orEmpty(), case.text("linked").orEmpty()))
    }

    @Test fun theIconComesFromTheNamesWords() {
        assertEquals(vectors.getAsJsonArray("iconOrder").map { it.asString }, PinRules.ICON_WORDS.keys.map { it.key })
        val words = vectors.getAsJsonObject("iconWords")
        assertEquals(words.keySet(), PinIcon.entries.map { it.key }.toSet())
        PinRules.ICON_WORDS.forEach { (icon, own) -> assertEquals(words.getAsJsonArray(icon.key).map { it.asString }.toSet(), own) }
        cases("icon").forEach { case ->
            val title = requireNotNull(case.text("title"))
            assertEquals(title, case.text("icon"), PinRules.icon(title)?.key.orEmpty())
        }
    }

    @Test fun addingWaitsForDevicesThatNeedTheUpdate() {
        assertNull(PinRules.waitingLine(emptyList()))
        cases("waiting").forEach { case ->
            assertEquals(case.text("line"), PinRules.waitingLine(case.getAsJsonArray("devices").map { it.asString }))
        }
        val feature = listOf(requireNotNull(ItemTypes.FEATURES[PinRules.TYPE]))
        assertEquals(listOf("old"), ItemTypes.devicesWithout(PinRules.TYPE, listOf("pc", "old"), mapOf("pc" to feature, "old" to listOf("wallet-passes-v1"))))
        assertTrue(ItemTypes.allDevicesSupport(PinRules.TYPE, listOf("pc"), mapOf("pc" to feature)))
        assertFalse(ItemTypes.allDevicesSupport(PinRules.TYPE, listOf("pc"), emptyMap()))
    }

    @Test fun namesStartFromTheItemAndNeverPassTheLimit() {
        assertEquals("HDFC Regalia PIN", PinRules.nameFor(" HDFC Regalia "))
        assertEquals("", PinRules.nameFor("  "))
        assertEquals("Bank app (old)", PinRules.oldName("Bank app"))
        val long = "a".repeat(300)
        listOf(PinRules.nameFor(long), PinRules.oldName(long), PinRules.clipName(long)).forEach {
            assertEquals(PinRules.NAME_MAX, it.length)
            assertTrue(PinRules.nameFits(it))
        }
        assertFalse(PinRules.nameFits(" "))
        assertFalse(PinRules.nameFits(long))
        // A character outside the basic plane isn't cut in half.
        assertEquals("a".repeat(119), PinRules.clipName("a".repeat(119) + "\uD83D\uDD11"))
    }

    @Test fun anItemsPageListsItsPlainPinFirst() {
        val pins = listOf(PinItem("1", "Northbank Visa Mobile PIN", "card", 1), PinItem("2", "Northbank Visa ATM", "card", 2),
            PinItem("3", "Northbank Visa PIN", "card", 3), PinItem("4", "Streamly PIN", "login", 4))
        assertEquals(listOf("3", "2", "1"), PinRules.linkedTo(pins, "card", "Northbank Visa").map { it.id })
        assertEquals(listOf("4"), PinRules.linkedTo(pins, "login", "Streamly").map { it.id })
        assertTrue(PinRules.linkedTo(pins, "", "").isEmpty())
    }

    @Test fun anotherPinIsKeptAndTheSameOneIsNot() {
        assertTrue(PinRules.keepsOther("9075", "4821"))
        assertTrue(PinRules.keepsOther("", "4821"))
        assertFalse(PinRules.keepsOther("4821", "4821"))
        assertFalse(PinRules.keepsOther("4821", ""))
    }

    @Test fun slotsFitEveryLengthAndAHiddenPinDoesNotGiveItsLengthAway() {
        assertEquals(4, PinRules.columns(4))
        assertEquals(8, PinRules.columns(8))
        assertEquals(5, PinRules.columns(9))
        assertEquals(8, PinRules.columns(16))
        assertEquals(8, PinRules.columns(40))
        assertEquals(1, PinRules.columns(0))
        assertEquals(listOf("4", "\uD83D\uDD11", "#"), PinRules.characters("4\uD83D\uDD11#"))
        assertEquals("4, capital B, star, hash, b", PinRules.spoken("4B*#b"))
    }

    @Test fun aReadPinNeverPrintsItself() {
        assertFalse(ShownPin("4821").toString().contains("4821"))
        assertFalse(PinItem("id", "Bank app", "", 1L).toString().contains("4821"))
        // The list a screen holds has no field for the PIN, nor for its length.
        assertEquals(setOf("id", "title", "linkedId", "updatedAt", "locked"),
            PinItem::class.java.declaredFields.map { it.name }.filterNot { it.startsWith("$") }.toSet())
    }
}
