package com.privatevault.app.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** The same cases as Nuvori for Windows' `src/lib/notebook.test.mjs`. */
class NotebookListTest {
    @Test fun checklistProgressCountsTickedItems() {
        val plain = "Packing\n☑ Passport\n☐ Charger\n  ☑ Adapter\n☐\nNotes ☐ not an item"
        assertEquals(NotebookList.Progress(2, 4), NotebookList.checklistProgress(plain))
    }

    @Test fun noChecklistNoProgress() {
        assertNull(NotebookList.checklistProgress("Car insurance\nPolicy 12-34"))
        assertNull(NotebookList.checklistProgress(""))
    }

    @Test fun previewSkipsBlankLinesDividersAndPhotos() {
        val plain = "  First   line \n\n———\n(photo)\nSecond line\n"
        assertEquals("First line\nSecond line", NotebookList.preview(plain))
    }

    @Test fun previewIsCutWithoutSplittingAnEmoji() {
        val long = "a".repeat(NotebookList.PREVIEW_CHARS - 1) + "\uD83D\uDE00 tail"
        val preview = NotebookList.preview(long)
        assertTrue(preview.length <= NotebookList.PREVIEW_CHARS)
        assertFalse(Character.isHighSurrogate(preview.last()))
    }

    @Test fun tagsAreTrimmedAndOnceEach() {
        assertEquals(listOf("Travel", "work"), NotebookList.tags(" Travel, work ,, travel ,"))
        assertEquals(emptyList<String>(), NotebookList.tags(""))
    }

    @Test fun hasTagIgnoresCase() {
        assertTrue(NotebookList.hasTag("Travel, Work", "work"))
        assertFalse(NotebookList.hasTag("Travel, Workshop", "work"))
        assertFalse(NotebookList.hasTag("Travel", " "))
    }

    @Test fun tagCountsByName() {
        val counts = NotebookList.tagCounts(listOf("Travel, work", "travel", "", "Bank"), Locale.ENGLISH)
        assertEquals(listOf(NotebookList.TagCount("Bank", 1), NotebookList.TagCount("Travel", 2), NotebookList.TagCount("work", 1)), counts)
    }

    @Test fun pinnedFirstKeepsTheSortInsideEachGroup() {
        val (pinned, rest) = NotebookList.pinnedFirst(listOf("a" to false, "b" to true, "c" to false, "d" to true)) { it.second }
        assertEquals(listOf("b", "d"), pinned.map { it.first })
        assertEquals(listOf("a", "c"), rest.map { it.first })
    }
}
