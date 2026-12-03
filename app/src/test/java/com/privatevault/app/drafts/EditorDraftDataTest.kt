package com.privatevault.app.drafts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review AND-3: what a kept draft holds, and which fields go back into the editor. */
class EditorDraftDataTest {
    private val saved = EditorDraftData.of("entry-1", "PASSWORD", listOf(
        DraftField("title", "Bank", "Bank"),
        DraftField("secondary", "new password", "old password"),
        DraftField("notes", "", ""),
        DraftField("note.plain", "Line one\nLine two ☃", true),
    ), photos = 2)

    @Test fun aDraftRoundTrips() {
        val back = requireNotNull(EditorDraftData.decode(saved.encode()))
        assertEquals("entry-1", back.entryId)
        assertEquals("PASSWORD", back.type)
        assertEquals(saved.fields, back.fields)
        assertEquals(setOf("secondary", "note.plain"), back.changed)
        assertEquals(2, back.photos)
    }

    @Test fun aNewItemRoundTripsWithoutAnId() {
        val draft = EditorDraftData.of(null, "NOTE", listOf(DraftField("title", "Ideas", "")))
        val back = requireNotNull(EditorDraftData.decode(draft.encode()))
        assertNull(back.entryId)
        assertEquals(mapOf("title" to "Ideas"), back.fields)
        assertEquals(setOf("title"), back.changed)
    }

    @Test fun aSavedItemGetsBackOnlyWhatWasChanged() {
        assertEquals(mapOf("secondary" to "new password", "note.plain" to "Line one\nLine two ☃"),
            saved.fieldsToRestore(itemStillExists = true))
    }

    @Test fun aDeletedItemGetsBackEveryFieldAsANewItem() {
        assertEquals(saved.fields, saved.fieldsToRestore(itemStillExists = false))
    }

    @Test fun aNewItemGetsBackEveryField() {
        val draft = EditorDraftData.of(null, "CARD", listOf(DraftField("title", "Visa", ""), DraftField("fourth", "", "")))
        assertEquals(draft.fields, draft.fieldsToRestore(itemStillExists = false))
        assertEquals(draft.fields, draft.fieldsToRestore(itemStillExists = true))
    }

    @Test fun malformedBytesAreNotADraft() {
        val bytes = saved.encode()
        assertNull(EditorDraftData.decode(ByteArray(0)))
        assertNull(EditorDraftData.decode(bytes.copyOf(bytes.size - 1)))
        assertNull(EditorDraftData.decode(bytes + 0.toByte()))
        assertNull(EditorDraftData.decode(bytes.copyOf().also { it[0] = 2 }))
        assertNull(EditorDraftData.decode(bytes.copyOf().also { it[1] = 7 }))
        // A field length past the end.
        assertNull(EditorDraftData.decode(bytes.copyOf().also { it[2] = 0x7f }))
    }

    @Test fun repeatedFieldsAreNotADraft() {
        val twice = EditorDraftData.of(null, "NOTE", listOf(DraftField("title", "a", true))).encode()
        // Raise the field count to 2 and append the same field again.
        val countAt = 1 + 1 + 4 + 4 + 4
        val field = twice.copyOfRange(countAt + 4, twice.size)
        val bytes = twice.copyOf().also { it[countAt + 3] = 2 } + field
        assertNull(EditorDraftData.decode(bytes))
    }

    @Test fun printingADraftNeverShowsItsValues() {
        val text = saved.toString()
        assertFalse(text.contains("new password"))
        assertFalse(text.contains("Bank"))
        assertTrue(text.contains("PASSWORD"))
    }

    @Test fun linkedAppsAndTheirSignaturesComeBackTogether() {
        val fields = listOf(
            DraftField("title", "Bank", "Bank"),
            DraftField("linkedApps", "com.bank.app", ""),
            DraftField("autofillSignatures", "", ""),
            DraftField("autofillOrigins", "https://bank.example", "https://bank.example"),
        )
        val pair = listOf(setOf("linkedApps", "autofillSignatures"))
        val draft = EditorDraftData.of("entry-1", "PASSWORD", fields, together = pair)
        assertEquals(setOf("linkedApps", "autofillSignatures"), draft.changed)
        assertEquals(mapOf("linkedApps" to "com.bank.app", "autofillSignatures" to ""),
            draft.fieldsToRestore(itemStillExists = true))
        // Nothing in the pair changed: neither comes back.
        val untouched = EditorDraftData.of("entry-1", "PASSWORD", listOf(fields[0], DraftField("linkedApps", "a", "a"),
            DraftField("autofillSignatures", "s", "s")), together = pair)
        assertTrue(untouched.changed.isEmpty())
        // A key of the pair the editor doesn't have isn't invented.
        val one = EditorDraftData.of(null, "PASSWORD", listOf(DraftField("linkedApps", "a", "")), together = pair)
        assertEquals(setOf("linkedApps"), one.changed)
    }

    @Test fun aFieldIsChangedWhenItDiffersFromWhatTheEditorFirstShowed() {
        assertFalse(DraftField("title", "Bank", "Bank").changed)
        assertTrue(DraftField("title", "Bank ", "Bank").changed)
    }
}
