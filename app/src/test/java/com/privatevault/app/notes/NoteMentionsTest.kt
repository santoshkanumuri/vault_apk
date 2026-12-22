package com.privatevault.app.notes

import com.google.gson.JsonParser
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mentions of vault items in a note (nuvori-build spec note-mentions.md); the same rules run in the Windows app's noteMentions.test.mjs. */
class NoteMentionsTest {
    private val a = "5d0c3a52-6c1e-4a8e-9a39-0f1f0b7f2d11"
    private val b = "8b1f2c3d-0000-4000-8000-000000000001"
    private fun mention(id: String = a, text: String = "Airline login") = RichSpan(text, RichMarks(item = id))
    private fun line(vararg spans: RichSpan) = TextBlock(spans = spans.toList())
    private fun doc(vararg blocks: RichBlock) = RichNoteDocument(blocks.toList())

    @Test fun aMentionIsWrittenAsTextThenItemWithNoOtherMarks() {
        val json = RichNotes.encode(doc(line(RichSpan("Use "),
            RichSpan("Airline login", RichMarks(item = a, bold = true, color = NoteColor.RED, link = "https://example.com/")))))
        assertTrue(json, json.contains("""{"text":"Airline login","item":"$a"}"""))
        assertEquals(mention(), (RichNotes.decode(json)!!.document.blocks[0] as TextBlock).spans[1])
    }

    @Test fun twoMentionsSideBySideStayTwoWhilePlainNeighboursMerge() {
        val spans = (RichNotes.normalize(doc(line(RichSpan("a"), RichSpan("b"), mention(), mention()))).blocks[0] as TextBlock).spans
        assertEquals(listOf(RichSpan("ab"), mention(), mention()), spans)
    }

    @Test fun anInvalidItemIdIsDroppedAndTheTextStays() {
        listOf("", "../x", "a b", "x".repeat(65), "<b>").forEach { bad ->
            val json = """{"format":"nuvori.richnote","version":1,"plainHash":"","blocks":[{"type":"paragraph","spans":[{"text":"Bank","item":${com.google.gson.Gson().toJson(bad)},"bold":true}]}]}"""
            assertEquals(bad, listOf(RichSpan("Bank", RichMarks(bold = true))), (RichNotes.decode(json)!!.document.blocks[0] as TextBlock).spans)
        }
    }

    @Test fun thePlainTextIsTheNameAndTheNoteIsStoredAsJson() {
        val (plain, json) = RichNotes.storageFields(doc(line(RichSpan("Check in with "), mention(), RichSpan(" first"))))
        assertEquals("Check in with Airline login first", plain)
        assertNotEquals("", json)
        assertEquals(RichNoteSource.RICH, RichNotes.load(plain, json).source)
    }

    @Test fun anOlderAppThatDropsTheKeyKeepsTheNameAndTheRest() {
        val (plain, json) = RichNotes.storageFields(doc(TextBlock(BlockKind.HEADING, listOf(RichSpan("Trip"))),
            line(RichSpan("Use "), mention(), RichSpan(" here", RichMarks(bold = true)))))
        val root = JsonParser.parseString(json).asJsonObject
        root["blocks"].asJsonArray.forEach { block -> block.asJsonObject["spans"]?.asJsonArray?.forEach { it.asJsonObject.remove("item") } }
        val old = RichNotes.load(plain, root.toString())
        assertEquals(RichNoteSource.RICH, old.source)
        assertEquals(plain, RichNotes.plainText(old.document))
        assertEquals(plain, RichNotes.storageFields(old.document).first)
    }

    @Test fun theNameRule() {
        assertEquals("Air line login", RichNotes.mentionText("  Air\tline\n  login  "))
        assertEquals("safe", RichNotes.mentionText("\u202Esafe"))
        assertEquals("Untitled", RichNotes.mentionText("   "))
        assertEquals(200, RichNotes.mentionText("x".repeat(250)).length)
        // Never half an emoji.
        assertEquals(199, RichNotes.mentionText("x".repeat(199) + "\uD83D\uDE00\uD83D\uDE00").length)
    }

    @Test fun mentionedIdsInTablesTooEachOnce() {
        val table = TableBlock(false, listOf(listOf(listOf(mention(b, "Card")), listOf(RichSpan("x")))))
        assertEquals(listOf(a, b), NoteMentions.mentionedIds(doc(line(mention(), mention()), table)))
    }

    @Test fun savingWritesCurrentNamesAndKeepsOnesNotOnThisDevice() {
        val renamed = NoteMentions.withCurrentNames(doc(line(mention(a, "Old name"), RichSpan(" and "), mention(b, "Gone card")))) { id ->
            if (id == a) "  New\nname " else null
        }
        assertEquals(listOf(mention(a, "New name"), RichSpan(" and "), mention(b, "Gone card")), (renamed.blocks[0] as TextBlock).spans)
    }

    private fun note(id: String, document: RichNoteDocument, updatedAt: Long = 1) =
        RichNotes.applyTo(VaultEntry(id = id, type = EntryType.NOTE, title = id, updatedAt = updatedAt), document)

    @Test fun mentionedInCountsRichNotesOnlyNeverItselfNewestFirst() {
        val older = note("n1", doc(line(RichSpan("See "), mention())), 1)
        val newer = note("n2", doc(line(mention(), RichSpan(" and "), mention(b, "Card"))), 5)
        val self = note(b, doc(line(mention(b, "Me"))), 9)
        // Edited by an older app: its text no longer matches, so it shows as plain text and doesn't count.
        val diverged = note("n3", doc(line(mention()))).copy(notes = "Airline login, changed")
        val plain = VaultEntry(id = "n4", type = EntryType.NOTE, title = "n4", notes = "Airline login")
        val login = VaultEntry(id = a, type = EntryType.PASSWORD, title = "Airline login")
        val index = NoteMentions.indexOf(listOf(older, newer, self, diverged, plain, login)) { it }
        assertEquals(listOf("n2", "n1"), index[a])
        assertEquals(listOf("n2"), index[b])
        assertEquals(2, index.size)
    }

    @Test fun mentionedInIsBuiltOncePerList() {
        val list = listOf(note("n1", doc(line(mention()))))
        assertSame(NoteMentions.indexOf(list) { it }, NoteMentions.indexOf(list) { it })
    }

    @Test fun keepBothKeepsALineOnceWhenAnOlderAppDroppedItsMention() {
        // The phone's edit holds the mention; an app without mentions saved the same line as plain text.
        val mine = doc(line(RichSpan("Check in with "), mention(), RichSpan(" today", RichMarks(italic = true))), line(RichSpan("Mine")))
        val theirs = doc(line(RichSpan("Check in with Airline login"), RichSpan(" today", RichMarks(italic = true))), line(RichSpan("Theirs")))
        val both = RichNoteMerge.combine(theirs, mine)
        assertEquals(listOf(mine.blocks[0], theirs.blocks[1], mine.blocks[1]), both.blocks)
        // Lines that really differ are still both kept.
        val other = doc(line(RichSpan("Check in with Hotel"), RichSpan(" today", RichMarks(italic = true))))
        assertEquals(2, RichNoteMerge.combine(mine, other).blocks.count { RichNotes.plainText(RichNoteDocument(listOf(it))).startsWith("Check") })
    }

    @Test fun sharedFixtureHasTheMention() {
        val fixtures = generateSequence(java.io.File("").absoluteFile) { it.parentFile }
            .map { java.io.File(it, "docs/rich-notes/fixtures.json") }.first { it.exists() }
        val fixture = JsonParser.parseString(fixtures.readText()).asJsonObject["fixtures"].asJsonArray
            .map { it.asJsonObject }.first { it["name"].asString == "item mention" }
        val document = RichNotes.decode(fixture["encoded"].asString)!!.document
        assertEquals(listOf(a, b), NoteMentions.mentionedIds(document))
        // The two mentions of one item side by side stay two spans.
        assertEquals(3, (document.blocks[1] as TextBlock).spans.size)
    }
}
