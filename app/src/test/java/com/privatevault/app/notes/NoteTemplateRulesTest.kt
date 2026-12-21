package com.privatevault.app.notes

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate

/**
 * The shared rules of note templates (spec note-templates.md). Nuvori for Windows runs the same vectors
 * (src/lib/noteTemplates.test.mjs), so both apps read the same Expires dates and ship the same templates.
 */
class NoteTemplateRulesTest {
    private fun find(path: String): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, path) }.firstOrNull { it.exists() } ?: error("$path not found")

    private val vectors by lazy { JSONObject(find("docs/rich-notes/note-template-vectors.json").readText()) }
    private val templatesText by lazy { find("app/src/main/assets/note-templates.json").readText() }

    private fun asDate(date: NoteExpiry.Date?): Pair<String?, String?> = when {
        date == null -> null to null
        date.day == null -> null to "%04d-%02d".format(date.year, date.month)
        else -> "%04d-%02d-%02d".format(date.year, date.month, date.day) to null
    }

    private fun JSONObject.text(key: String): String? = if (has(key)) getString(key) else null

    @Test fun theTemplatesFileIsTheOneWindowsShips() {
        val sha = MessageDigest.getInstance("SHA-256").digest(templatesText.replace("\r\n", "\n").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(vectors.getString("templatesSha256"), sha)
    }

    @Test fun theTemplatesFileLists11Templates() {
        val templates = NoteTemplateFile.parse(templatesText)
        assertEquals(listOf("trip", "home", "car", "health", "moving", "passport", "driving-licence", "id-card", "insurance", "wifi",
            "licence-key"), templates.map { it.id })
        assertEquals(listOf("plans", "plans", "plans", "plans", "plans", "documents", "documents", "documents", "documents", "documents",
            "documents"), templates.map { it.group })
        templates.forEach { template ->
            assertTrue(template.id, template.plain.startsWith(template.title + "\n"))
            assertFalse(template.id, NoteTicks.hasTicked(template.plain))
            assertTrue(template.id, template.description.isNotBlank() && template.icon.isNotBlank())
        }
    }

    @Test fun anUnknownTemplatesFileGivesNone() {
        assertTrue(NoteTemplateFile.parse("").isEmpty())
        assertTrue(NoteTemplateFile.parse(templatesText.replace("\"version\": 1", "\"version\": 2")).isEmpty())
        assertTrue(NoteTemplateFile.parse(templatesText.replace("nuvori.notetemplates", "other")).isEmpty())
    }

    @Test fun sharedExpiryValues() {
        val list = vectors.getJSONArray("expiryValues")
        assertTrue(list.length() > 0)
        for (i in 0 until list.length()) {
            val v = list.getJSONObject(i)
            assertEquals(v.getString("input"), v.text("date") to v.text("month"), asDate(NoteExpiry.parse(v.getString("input"))))
        }
    }

    @Test fun sharedExpiryRowsInNotes() {
        val list = vectors.getJSONArray("expiryNotes")
        for (i in 0 until list.length()) {
            val v = list.getJSONObject(i)
            assertEquals(v.getString("plain"), v.text("date") to v.text("month"), asDate(NoteExpiry.find(v.getString("plain"))))
        }
    }

    @Test fun sharedExpiryLines() {
        val list = vectors.getJSONArray("expiryLines")
        for (i in 0 until list.length()) {
            val v = list.getJSONObject(i)
            val date = NoteExpiry.parse(v.text("date") ?: v.getString("month"))!!
            val line = NoteExpiry.line(date, LocalDate.parse(v.getString("today")))
            val kind = when (v.getString("kind")) {
                "expired" -> NoteExpiry.Kind.EXPIRED; "today" -> NoteExpiry.Kind.TODAY; "endOfMonth" -> NoteExpiry.Kind.END_OF_MONTH
                "tomorrow" -> NoteExpiry.Kind.TOMORROW; "days" -> NoteExpiry.Kind.DAYS; "months" -> NoteExpiry.Kind.MONTHS
                else -> NoteExpiry.Kind.YEARS
            }
            assertEquals(v.toString(), NoteExpiry.Line(kind, v.getInt("count"), v.getString("label")), line)
        }
    }

    @Test fun aNoteWithoutAReadableExpiresRowHasNoLine() {
        assertNull(NoteExpiry.forNote("Passport\nNumber | X123"))
        assertEquals(NoteExpiry.Kind.MONTHS, NoteExpiry.forNote("Expires | 2027-04-30", LocalDate.of(2026, 12, 21))?.kind)
    }

    @Test fun tickedLinesMatchTheNotesListCount() {
        assertTrue(NoteTicks.hasTicked("List\n  ☑ Milk"))
        assertTrue(NoteTicks.hasTicked("☑"))
        assertFalse(NoteTicks.hasTicked("☑Milk\n• ☑ Spare\n> ☑ Quoted\n☐ Open"))
        assertEquals("  ☐ Milk", NoteTicks.untickStart("  ☑ Milk"))
    }
}
