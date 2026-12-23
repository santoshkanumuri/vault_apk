package com.privatevault.app.notes

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry

/*
 * Mentions of vault items in notes (nuvori-build spec note-mentions.md): the `item` span key holds an item's id and
 * the span's text is the item's name. "Mentioned in" is worked out here from the notes this device already holds;
 * nothing of it is stored or synced. Nuvori for Windows follows the same rules (src/lib/noteMentions.ts).
 */
object NoteMentions {
    /** The ids mentioned in [document], in order, each once. */
    fun mentionedIds(document: RichNoteDocument): List<String> {
        val ids = LinkedHashSet<String>()
        fun scan(spans: List<RichSpan>) = spans.forEach { span -> span.marks.item?.let(ids::add) }
        document.blocks.forEach { block ->
            when (block) {
                is TextBlock -> scan(block.spans)
                is TableBlock -> block.rows.forEach { row -> row.forEach(::scan) }
                else -> Unit
            }
        }
        return ids.toList()
    }

    /**
     * The document with each mention's name written again from its item's current title ([titleOf] returns null for
     * an item not on this device, whose mention keeps its name). Used when a note is saved from its editor.
     */
    fun withCurrentNames(document: RichNoteDocument, titleOf: (String) -> String?): RichNoteDocument {
        fun rename(spans: List<RichSpan>): List<RichSpan> = spans.map { span ->
            val id = span.marks.item ?: return@map span
            val title = titleOf(id) ?: return@map span
            span.copy(text = RichNotes.mentionText(title))
        }
        return RichNoteDocument(document.blocks.map { block ->
            when (block) {
                is TextBlock -> block.copy(spans = rename(block.spans))
                is TableBlock -> block.copy(rows = block.rows.map { row -> row.map(::rename) })
                else -> block
            }
        })
    }

    /** The kinds of item a note can mention. */
    fun canMention(entry: VaultEntry): Boolean = when (entry.type) {
        EntryType.PASSWORD, EntryType.CARD, EntryType.AUTHENTICATOR, EntryType.NOTE, EntryType.QUESTION, EntryType.AUTOFILL -> true
        // Other cards are not offered yet, as on Windows (MENTION_TYPES).
        EntryType.PASS -> false
        // PINs stay on their own page and their item's page.
        EntryType.PIN -> false
    }

    /**
     * Item id to the ids of the notes that mention it, each note once, in the order of [notes]. A note counts only when
     * its document reads as rich (what its view shows), and never for itself. Notes whose formatting has no "item"
     * text are skipped without being read.
     */
    fun index(notes: List<VaultEntry>): Map<String, List<String>> {
        val out = HashMap<String, MutableList<String>>()
        notes.forEach { note ->
            if (note.type != EntryType.NOTE || !note.fourthValue.contains("\"item\"")) return@forEach
            val loaded = RichNotes.load(note.notes, note.fourthValue)
            if (loaded.source != RichNoteSource.RICH) return@forEach
            mentionedIds(loaded.document).forEach { id ->
                if (id != note.id) out.getOrPut(id) { mutableListOf() } += note.id
            }
        }
        return out
    }

    /** The list the cached index was built from: held weakly, so no decrypted item outlives the list. */
    private var cachedFor: java.lang.ref.WeakReference<Any>? = null
    private var cached: Map<String, List<String>> = emptyMap()

    /**
     * [index] of the notes in [source], built once per list (the view model hands out a new list when anything
     * changes) and kept, as ids only, for the next item opened. Newest note first.
     */
    @Synchronized
    fun <T> indexOf(source: List<T>, entryOf: (T) -> VaultEntry): Map<String, List<String>> {
        if (cachedFor?.get() !== source) {
            cached = index(source.map(entryOf).filter { it.type == EntryType.NOTE }.sortedByDescending { it.updatedAt })
            cachedFor = java.lang.ref.WeakReference<Any>(source)
        }
        return cached
    }
}
