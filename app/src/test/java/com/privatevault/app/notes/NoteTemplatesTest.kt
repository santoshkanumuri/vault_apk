package com.privatevault.app.notes

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Templates read through the normal rich-note reader and write the same bytes as Nuvori for Windows; Untick all and
 * Use as template follow the shared vectors (spec note-templates.md).
 */
class NoteTemplatesTest {
    private fun find(path: String): File = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, path) }.firstOrNull { it.exists() } ?: error("$path not found")

    private val templatesText by lazy { find("app/src/main/assets/note-templates.json").readText() }
    private val vectors by lazy { JSONObject(find("docs/rich-notes/note-template-vectors.json").readText()) }

    private fun document(json: JSONObject): RichNoteDocument = RichNotes.decode(json.toString())!!.document

    @Test fun everyTemplateReadsAsARichNoteAndWritesTheSameBytes() {
        val stored = NoteTemplateFile.parse(templatesText)
        val templates = NoteTemplates.read(templatesText)
        assertEquals(stored.size, templates.size)
        assertEquals(11, templates.size)
        templates.forEach { template ->
            val s = template.stored
            assertEquals(s.id, s.plain, RichNotes.plainText(template.document))
            assertEquals(s.id, s.encoded, RichNotes.encode(template.document))
            assertEquals(s.id, s.plain to s.encoded, RichNotes.storageFields(template.document))
            val first = template.document.blocks.first() as TextBlock
            assertEquals(s.id, BlockKind.HEADING, first.kind)
            assertTrue(s.id, template.document.blocks.none { it is PhotoBlock })
        }
    }

    @Test fun aTemplateThatDoesntReadAsRichIsLeftOut() {
        val tampered = templatesText.replaceFirst("\"plain\": \"Trip\\n", "\"plain\": \"Trips\\n")
        assertEquals(10, NoteTemplates.read(tampered).size)
    }

    @Test fun sharedUntickAllAndUseAsTemplate() {
        val list = vectors.getJSONArray("untick")
        assertTrue(list.length() > 0)
        for (i in 0 until list.length()) {
            val v = list.getJSONObject(i)
            val before = document(v.getJSONObject("before"))
            assertEquals(v.getString("name"), document(v.getJSONObject("untick")), before.untickAll())
            assertEquals(v.getString("name"), document(v.getJSONObject("asTemplate")), before.asTemplate())
            assertFalse(v.getString("name"), NoteTicks.hasTicked(RichNotes.plainText(before.untickAll())))
        }
    }
}
