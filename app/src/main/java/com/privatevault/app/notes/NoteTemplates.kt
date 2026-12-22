package com.privatevault.app.notes

import android.content.Context

/*
 * Built-in note templates (assets/note-templates.json, the same bytes as Nuvori for Windows'
 * src/lib/note-templates.json), Untick all and Use as template. Spec: nuvori-build/top15/spec/note-templates.md.
 * A template is an ordinary rich note, format v1; a note made from one is a normal note and syncs like any other.
 */

/** A template with its body, read through the normal rich-note reader. */
internal data class NoteTemplate(val stored: StoredNoteTemplate, val document: RichNoteDocument) {
    val id: String get() = stored.id
    val title: String get() = stored.title
}

internal object NoteTemplates {
    const val ASSET = "note-templates.json"
    @Volatile private var cached: List<NoteTemplate>? = null

    /** The templates whose body reads as a rich note, in file order. A file that can't be read gives none. */
    fun read(json: String): List<NoteTemplate> = NoteTemplateFile.parse(json).mapNotNull { stored ->
        val loaded = RichNotes.load(stored.plain, stored.encoded)
        if (loaded.source == RichNoteSource.RICH) NoteTemplate(stored, loaded.document) else null
    }

    /** The app's templates, read once from its assets. */
    fun all(context: Context): List<NoteTemplate> = cached ?: runCatching {
        context.applicationContext.assets.open(ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
    }.map(::read).getOrDefault(emptyList()).also { cached = it }
}

/**
 * Every check item unticked. A paragraph, heading or code line, or a table row's first cell, that starts with ☑ (as a
 * note from an app without rich notes writes a ticked line) gets ☐ instead. Afterwards no line of the plain text
 * counts as ticked in the Notes list's "4 of 12".
 */
internal fun RichNoteDocument.untickAll(): RichNoteDocument = RichNotes.normalize(RichNoteDocument(blocks.map { block ->
    when (block) {
        is TextBlock -> when (block.kind) {
            BlockKind.CHECK -> block.copy(checked = false)
            BlockKind.PARAGRAPH, BlockKind.HEADING, BlockKind.CODE -> untickSpans(block.spans)?.let { block.copy(spans = it) } ?: block
            else -> block
        }
        is TableBlock -> block.copy(rows = block.rows.map { row ->
            val first = row.firstOrNull()?.let(::untickSpans)
            if (first == null) row else listOf(first) + row.drop(1)
        })
        else -> block
    }
}))

/** "Use as template": the note unticked and without its photos, which belong to the original note. */
internal fun RichNoteDocument.asTemplate(): RichNoteDocument = RichNoteDocument(blocks.filterNot { it is PhotoBlock }).untickAll()

/** Spans whose text starts with ☑ (after spaces), with ☐ in its place; null when they don't. */
private fun untickSpans(spans: List<RichSpan>): List<RichSpan>? {
    if (!NoteTicks.isTicked(spans.joinToString("") { it.text })) return null
    // The ☑ is the first character after spaces, so it is in the first span that isn't only spaces.
    val index = spans.indexOfFirst { it.text.isNotBlank() }
    return spans.mapIndexed { i, span -> if (i == index) span.copy(text = NoteTicks.untickStart(span.text)) else span }
}
