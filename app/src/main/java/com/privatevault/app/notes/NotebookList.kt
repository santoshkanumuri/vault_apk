package com.privatevault.app.notes

import java.text.Collator
import java.util.Locale

/**
 * The Notes list as a notebook (NOTE-4): pinned notes first, a two-line preview, "4 of 12" on checklists and a tag
 * filter. Worked out on this device from fields every note already has (`notes`, `favorite`, `tags`), so nothing new
 * syncs. Nuvori for Windows follows the same rules (`src/lib/notebook.ts`); keep the two in step.
 */
internal object NotebookList {
    /** The longest preview kept, in characters; two lines never need more. */
    const val PREVIEW_CHARS = 240

    /** How far a checklist has got: [done] ticked of [total]. */
    data class Progress(val done: Int, val total: Int)

    /** One tag for the filter, with how many notes carry it. */
    data class TagCount(val tag: String, val count: Int)

    private const val RICH_DIVIDER = "———"
    /** The photo line of the plain text (`(photo)`), the divider and blank lines say nothing in a preview. */
    private val SKIPPED = setOf(RICH_DIVIDER, "(photo)")
    private val CHECK_LINE = Regex("^\\s*([☐☑])(\\s|$)")
    private val SPACES = Regex("\\s+")

    /**
     * The checklist progress of a note's plain text: every line that starts with ☐ or ☑ (how every app writes check
     * items into the plain text) counts, ☑ as done. Null when the note has no check items.
     */
    fun checklistProgress(plain: String): Progress? {
        var done = 0
        var total = 0
        for (line in plain.lineSequence()) {
            val match = CHECK_LINE.find(line) ?: continue
            total++
            if (match.groupValues[1] == "☑") done++
        }
        return if (total == 0) null else Progress(done, total)
    }

    /**
     * Up to two lines of a note's plain text for its row: its lines in order, each trimmed with runs of spaces made
     * one, without blank lines, dividers or photo lines, cut at [PREVIEW_CHARS].
     */
    fun preview(plain: String): String {
        val out = StringBuilder()
        for (raw in plain.lineSequence()) {
            val line = raw.trim().replace(SPACES, " ")
            if (line.isEmpty() || line in SKIPPED) continue
            if (out.isNotEmpty()) out.append('\n')
            out.append(line)
            if (out.length >= PREVIEW_CHARS) break
        }
        if (out.length <= PREVIEW_CHARS) return out.toString()
        var end = PREVIEW_CHARS
        // Never cut a character made of two chars (an emoji) in half.
        if (Character.isHighSurrogate(out[end - 1])) end--
        return out.substring(0, end).trimEnd()
    }

    /** An item's tags as written ("Travel, work"): trimmed, without empty ones, each once ignoring case. */
    fun tags(raw: String): List<String> {
        val seen = HashSet<String>()
        return raw.split(',').map { it.trim() }.filter { it.isNotEmpty() && seen.add(key(it)) }
    }

    /** True when [raw] holds [tag], ignoring case. */
    fun hasTag(raw: String, tag: String): Boolean {
        val wanted = key(tag.trim())
        return wanted.isNotEmpty() && tags(raw).any { key(it) == wanted }
    }

    /**
     * Every tag of [raws] (one item's tags each) with the number of items that carry it, by name as the lists sort
     * names. Tags that differ only in case are one tag, shown as first written.
     */
    fun tagCounts(raws: List<String>, locale: Locale = Locale.getDefault()): List<TagCount> {
        val names = LinkedHashMap<String, String>()
        val counts = HashMap<String, Int>()
        raws.forEach { raw ->
            tags(raw).forEach { tag ->
                val k = key(tag)
                names.putIfAbsent(k, tag)
                counts[k] = (counts[k] ?: 0) + 1
            }
        }
        val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
        return names.map { (k, name) -> TagCount(name, counts[k] ?: 0) }
            .sortedWith { a, b -> collator.compare(a.tag, b.tag).takeIf { it != 0 } ?: a.tag.compareTo(b.tag) }
    }

    /**
     * [items] split into the pinned group and the rest, each keeping the order it came in (the list's sort).
     */
    fun <T> pinnedFirst(items: List<T>, pinned: (T) -> Boolean): Pair<List<T>, List<T>> = items.partition(pinned)

    private fun key(tag: String) = tag.lowercase(Locale.ROOT)
}
