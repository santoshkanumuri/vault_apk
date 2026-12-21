package com.privatevault.app.notes

import androidx.compose.ui.text.TextRange
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Photos placed in a note (nuvori-build spec note-photo-block.md); the same rules run in the Windows app's notePhotos.test.mjs. */
class RichNotePhotoTest {
    private val id = "3f0c6a52-6c1e-4a8e-9a39-0f1f0b7f2d11"
    private fun text(value: String, kind: BlockKind = BlockKind.PARAGRAPH) = TextBlock(kind, listOf(RichSpan(value)))
    private fun RichTextSegment.select(start: Int, end: Int = start) = onValueChange(value.copy(selection = TextRange(start, end)))

    @Test fun photoBlockIsWrittenAsTypeThenIdAndReadsBack() {
        val json = RichNotes.encode(RichNoteDocument(listOf(text("Passport"), PhotoBlock(id))))
        assertTrue(json.contains("""{"type":"photo","id":"$id"}"""))
        assertEquals(PhotoBlock(id), RichNotes.decode(json)!!.document.blocks[1])
    }

    @Test fun plainTextIsPhotoAndNumberingRestarts() {
        val document = RichNoteDocument(listOf(text("A", BlockKind.NUMBERED), PhotoBlock(id), text("B", BlockKind.NUMBERED)))
        assertEquals("1. A\n(photo)\n1. B", RichNotes.plainText(document))
    }

    @Test fun aNoteWithOnlyAPhotoIsStoredAsRichJson() {
        val (plain, json) = RichNotes.storageFields(RichNoteDocument(listOf(PhotoBlock(id))))
        assertEquals("(photo)", plain)
        assertNotEquals("", json)
        assertEquals(RichNoteSource.RICH, RichNotes.load(plain, json).source)
    }

    @Test fun invalidIdsAreSkippedOnReadAndDroppedOnSave() {
        listOf("", "../x", "a b", "x".repeat(65), "<img>").forEach { bad ->
            assertFalse(bad, RichNotes.isPhotoId(bad))
            val json = """{"format":"nuvori.richnote","version":1,"plainHash":"x","blocks":[{"type":"photo","id":${com.google.gson.Gson().toJson(bad)}},{"type":"paragraph","spans":[{"text":"a"}]}]}"""
            assertEquals(listOf(text("a")), RichNotes.decode(json)!!.document.blocks)
        }
        assertFalse(RichNotes.encode(RichNoteDocument(listOf(PhotoBlock("bad id"), text("a")))).contains("photo"))
    }

    @Test fun anOlderReaderThatSkipsTheBlockKeepsTheRest() {
        val (plain, json) = RichNotes.storageFields(RichNoteDocument(listOf(
            TextBlock(BlockKind.HEADING, listOf(RichSpan("Trip"))), PhotoBlock(id),
            TextBlock(spans = listOf(RichSpan("Booking", RichMarks(bold = true)))))))
        // What an app without photo blocks does: drop the unknown block, keep the stored hash.
        val root = JsonParser.parseString(json).asJsonObject
        val kept = com.google.gson.JsonArray().apply { root["blocks"].asJsonArray.filter { it.asJsonObject["type"].asString != "photo" }.forEach(::add) }
        root.add("blocks", kept)
        val old = RichNotes.load(plain, root.toString())
        assertEquals(RichNoteSource.RICH, old.source)
        assertEquals(2, old.document.blocks.size)
    }

    @Test fun placedIdsAndRemovingADeletedPhotosBlocks() {
        val other = "8b1f2c3d-0000-4000-8000-000000000001"
        val document = RichNoteDocument(listOf(PhotoBlock(id), text("x"), PhotoBlock(other), PhotoBlock(id)))
        assertEquals(listOf(id, other), RichNotes.placedPhotoIds(document))
        assertEquals(listOf(other), RichNotes.placedPhotoIds(RichNotes.withoutPhotos(document, listOf(id))))
    }

    @Test fun theEditorPlacesAPhotoAfterTheCaretLineAndTakesItOutAgain() {
        val state = RichNoteEditorState(RichNoteDocument(listOf(text("before"), text("after"))))
        state.focusedKey = state.items.first().key
        (state.items.first() as TextItem).segment.select(2)
        state.insertPhoto(id)
        assertEquals(listOf(text("before"), PhotoBlock(id), text("after")), state.document().blocks)
        state.insertPhoto("not an id")
        assertEquals(3, state.document().blocks.size)
        state.removePhoto(id)
        assertEquals(RichNotes.normalize(RichNoteDocument(listOf(text("before"), text("after")))), state.document())
        assertTrue(state.canUndo)
    }
}
