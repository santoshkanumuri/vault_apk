package com.privatevault.app.search

/*
 * Search everything (search design A): one search over items of every type, groups, folders, passkeys, sign-in
 * methods, Settings pages and help answers, grouped by kind with the kind of the screen it was opened from first. Pure Kotlin,
 * so plain JVM tests run it; the app builds the documents in ui/SearchEverythingIndex.kt.
 */

/** What Search everything finds. Groups show in this order, except that the screen search came from goes first. */
internal enum class SearchKind { PASSWORDS, CARDS, CODES, PINS, NOTES, QUESTIONS, AUTOFILL, GROUPS, FOLDERS, PASSKEYS, SIGN_INS, SETTINGS, HELP }

/**
 * One thing search can find. [fields] are what it matches on, and [title] and [subtitle] are what its row shows. Build
 * all three only from what a list row may already show: never a password, answer, setup key, code, security code,
 * full card number or more of a note than its first line. [openedAt] is when it was last opened here (0: never).
 * [mostUsed] (the flame) and [passkey] (a passkey for the same account) are for logins only.
 */
internal class SearchDoc(
    val kind: SearchKind,
    val id: String,
    val title: String,
    val subtitle: String,
    val fields: List<SearchField>,
    val favorite: Boolean = false,
    val changedAt: Long = 0L,
    val openedAt: Long = 0L,
    val mostUsed: Boolean = false,
    val passkey: Boolean = false,
) {
    /** Unique across kinds: a passkey and a login can share an id. */
    val key: String get() = "${kind.name}:$id"
}

/** One kind's matches, best first. */
internal class SearchGroup(val kind: SearchKind, val docs: List<SearchDoc>)

/** What a query found: the groups in the order they show. No groups for a blank query or no match. */
internal class SearchResults(val tokens: List<String>, val groups: List<SearchGroup>) {
    val total: Int = groups.sumOf { it.docs.size }
    val blank: Boolean get() = tokens.isEmpty()
    fun count(kind: SearchKind): Int = groups.firstOrNull { it.kind == kind }?.docs?.size ?: 0

    /**
     * The groups to show with a type chosen ([only]; null for All) and how many rows each shows before its "All N"
     * button. With All, each group shows up to [EverythingSearch.GROUP_PREVIEW] rows; one chosen type shows them all.
     */
    fun shown(only: SearchKind?): List<Pair<SearchGroup, Int>> =
        if (only == null) groups.map { it to minOf(it.docs.size, EverythingSearch.GROUP_PREVIEW) }
        else groups.filter { it.kind == only }.map { it to it.docs.size }

    /** The first row on screen, which the keyboard's Search key opens. */
    fun first(only: SearchKind?): SearchDoc? = shown(only).firstOrNull()?.first?.docs?.firstOrNull()
}

internal object EverythingSearch {
    /** Rows a group shows under All before its "All N" button. */
    const val GROUP_PREVIEW = 4

    /** Rows "Recently opened" shows before anything is typed. */
    const val RECENT_LIMIT = 4

    /** The group order: [from] first, then the rest in [SearchKind] order. */
    fun order(from: SearchKind?): List<SearchKind> =
        if (from == null) SearchKind.entries else listOf(from) + SearchKind.entries.filter { it != from }

    /**
     * Every document that matches every word of [query] ([WordSearch.score]), grouped by kind in [order] ([from]
     * first). Within a group: best match first (a star adds to the match), then the flame, then a passkey, as every
     * list of logins orders them, then the most recently changed, then by title.
     */
    fun search(docs: List<SearchDoc>, query: String, from: SearchKind?): SearchResults {
        val tokens = WordSearch.tokenize(query)
        if (tokens.isEmpty()) return SearchResults(tokens, emptyList())
        val hits = HashMap<SearchKind, MutableList<Pair<SearchDoc, Int>>>()
        docs.forEach { doc ->
            val score = WordSearch.score(doc.fields, doc.title, doc.favorite, tokens)
            if (score > 0) hits.getOrPut(doc.kind) { mutableListOf() } += doc to score
        }
        val ranked = compareByDescending<Pair<SearchDoc, Int>> { it.second }
            .thenByDescending { it.first.mostUsed }
            .thenByDescending { it.first.passkey }
            .thenByDescending { it.first.changedAt }
            .thenBy { WordSearch.fold(it.first.title) }
        val groups = order(from).mapNotNull { kind ->
            hits[kind]?.sortedWith(ranked)?.map { it.first }?.let { SearchGroup(kind, it) }
        }
        return SearchResults(tokens, groups)
    }

    /** What "Recently opened" lists before anything is typed: the items opened here most recently. */
    fun recentlyOpened(docs: List<SearchDoc>, limit: Int = RECENT_LIMIT): List<SearchDoc> =
        docs.filter { it.openedAt > 0L }.sortedByDescending { it.openedAt }.take(limit)

    /**
     * The parts of [text] to highlight for [query]: for each word of the query, every place it starts a word of the
     * text, or, when it starts none, the first place it appears inside one. Accents and case are ignored as in the
     * search. Sorted, merged ranges of [text]'s own indices; empty when nothing matches.
     */
    fun highlights(text: String, query: String): List<IntRange> {
        val tokens = WordSearch.tokenize(query)
        if (tokens.isEmpty() || text.isEmpty()) return emptyList()
        val folded = FoldedText.of(text)
        val ranges = mutableListOf<IntRange>()
        tokens.map { FoldedText.plainSigma(it) }.forEach { token ->
            val starts = mutableListOf<Int>()
            var at = folded.text.indexOf(token)
            var firstAnywhere = -1
            while (at >= 0) {
                if (firstAnywhere < 0) firstAnywhere = at
                if (at == 0 || !folded.text[at - 1].isLetterOrDigit()) starts += at
                at = folded.text.indexOf(token, at + 1)
            }
            if (starts.isEmpty() && firstAnywhere >= 0) starts += firstAnywhere
            starts.forEach { start -> ranges += folded.original(start, start + token.length) }
        }
        return merge(ranges)
    }

    private fun merge(ranges: List<IntRange>): List<IntRange> {
        if (ranges.isEmpty()) return ranges
        val sorted = ranges.sortedBy { it.first }
        val merged = mutableListOf(sorted.first())
        for (range in sorted.drop(1)) {
            val last = merged.last()
            if (range.first <= last.last + 1) merged[merged.size - 1] = last.first..maxOf(last.last, range.last)
            else merged += range
        }
        return merged
    }
}

/**
 * [WordSearch.fold] of a text, with where each folded character came from, so a match in the folded text maps back
 * to the characters on screen even when folding drops a mark ("e" + combining accent becomes "e").
 */
internal class FoldedText private constructor(val text: String, private val from: IntArray, private val length: Int) {
    /** The original range for folded [start] until [end] (exclusive), including marks that folded away after it. */
    fun original(start: Int, end: Int): IntRange {
        val first = from[start]
        val stop = if (end < text.length) from[end] else length
        return first until stop
    }

    companion object {
        fun of(value: String): FoldedText {
            val out = StringBuilder(value.length)
            val from = ArrayList<Int>(value.length)
            var index = 0
            while (index < value.length) {
                val next = index + Character.charCount(value.codePointAt(index))
                val piece = plainSigma(WordSearch.fold(value.substring(index, next)))
                repeat(piece.length) { from += index }
                out.append(piece)
                index = next
            }
            return FoldedText(out.toString(), from.toIntArray(), value.length)
        }

        /** Greek sigma lowercases to "ς" or "σ" depending on its neighbours, so both read as "σ" here. */
        fun plainSigma(text: String): String = text.replace('ς', 'σ')
    }
}
