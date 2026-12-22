package com.privatevault.app.notes

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

/** A mention in the phone's note editor is one piece (nuvori-build spec note-mentions.md, section 4). */
class NoteMentionEditorTest {
    private val a = "5d0c3a52-6c1e-4a8e-9a39-0f1f0b7f2d11"
    private fun mention(text: String = "Airline login") = RichSpan(text, RichMarks(item = a))
    private fun segment(vararg spans: RichSpan) = RichTextSegment.fromBlocks(listOf(TextBlock(spans = spans.toList())))
    private fun RichTextSegment.spans() = toBlocks().single().spans
    private fun RichTextSegment.select(start: Int, end: Int = start) = onValueChange(value.copy(selection = TextRange(start, end)))
    private fun RichTextSegment.type(text: String) {
        val caret = value.selection.start
        onValueChange(TextFieldValue(this.text.substring(0, caret) + text + this.text.substring(value.selection.end), TextRange(caret + text.length)))
    }
    private fun RichTextSegment.backspace() {
        val caret = value.selection.start
        onValueChange(TextFieldValue(text.substring(0, caret - 1) + text.substring(caret), TextRange(caret - 1)))
    }

    @Test fun typingAfterAMentionNeverExtendsIt() {
        val s = segment(RichSpan("Use "), mention())
        s.select(17)
        s.type("!")
        assertEquals(listOf(RichSpan("Use "), mention(), RichSpan("!")), s.spans())
    }

    @Test fun backspaceAtTheEndOfAMentionRemovesAllOfIt() {
        val s = segment(RichSpan("Use "), mention(), RichSpan(" now"))
        s.select(17)
        s.backspace()
        assertEquals(listOf(RichSpan("Use  now")), s.spans())
        assertEquals(TextRange(4), s.value.selection)
    }

    @Test fun typingInsideAMentionMakesItPlainText() {
        val s = segment(mention())
        s.select(7)
        s.type("X")
        assertEquals(listOf(RichSpan("AirlineX login")), s.spans())
    }

    @Test fun insertingAMentionAddsASpaceUnlessOneFollows() {
        val s = segment(RichSpan("Use"))
        s.select(3)
        s.insertMention(a, "Airline\nlogin")
        assertEquals(listOf(RichSpan("Use"), mention(), RichSpan(" ")), s.spans())
        assertEquals(TextRange(17), s.value.selection)
        val t = segment(RichSpan("Use  now"))
        t.select(4)
        t.insertMention(a, "Airline login")
        assertEquals(listOf(RichSpan("Use "), mention(), RichSpan(" now")), t.spans())
        assertEquals(TextRange(18), t.value.selection)
    }

    @Test fun boldAndClearFormattingLeaveAMentionAsItIs() {
        val s = segment(RichSpan("a "), mention())
        s.select(0, 15)
        s.toggleMark(Mark(MarkKind.BOLD))
        assertEquals(listOf(RichSpan("a ", RichMarks(bold = true)), mention()), s.spans())
        s.clearFormatting()
        assertEquals(listOf(RichSpan("a "), mention()), s.spans())
    }

    @Test fun deletingASelectionThatCoversPartOfAMentionTakesAllOfIt() {
        val s = segment(RichSpan("Use "), mention(), RichSpan(" now"))
        s.select(2, 9)
        s.onValueChange(TextFieldValue("Us" + s.text.substring(9), TextRange(2)))
        assertEquals(listOf(RichSpan("Us now")), s.spans())
        assertEquals(TextRange(2), s.value.selection)
    }

    @Test fun aKeyboardComposingTheWordBeforeTheCaretKeepsTheMentionWhole() {
        // Gboard composes "login" (the end of the mention) once the caret is right after it, then adds a letter.
        val s = segment(RichSpan("Use "), mention())
        s.select(17)
        s.onValueChange(s.value.copy(composition = TextRange(12, 17)))
        s.onValueChange(TextFieldValue("Use Airline logins", TextRange(18), TextRange(12, 18)))
        assertEquals(listOf(RichSpan("Use "), mention(), RichSpan("s")), s.spans())
        // Backspace while composing: the letter goes, then the whole mention.
        s.onValueChange(TextFieldValue("Use Airline login", TextRange(17), TextRange(12, 17)))
        assertEquals(listOf(RichSpan("Use "), mention()), s.spans())
        s.onValueChange(TextFieldValue("Use Airline logi", TextRange(16), TextRange(12, 16)))
        assertEquals(listOf(RichSpan("Use ")), s.spans())
        assertEquals(TextFieldValue("Use ", TextRange(4)), s.value)
    }

    @Test fun undoTakesAWholeMentionAwayInOneStep() {
        val state = RichNoteEditorState(RichNoteDocument(listOf(TextBlock(spans = listOf(RichSpan("Use"))))))
        val item = state.items.first() as TextItem
        state.focusedKey = item.key
        item.segment.select(3)
        state.insertMention(a, "Airline login")
        assertEquals(listOf(RichSpan("Use"), mention(), RichSpan(" ")), (state.items.first() as TextItem).segment.spans())
        state.undo()
        assertEquals(listOf(RichSpan("Use")), (state.items.first() as TextItem).segment.spans())
        state.redo()
        assertEquals(listOf(RichSpan("Use"), mention(), RichSpan(" ")), (state.items.first() as TextItem).segment.spans())
    }
}
