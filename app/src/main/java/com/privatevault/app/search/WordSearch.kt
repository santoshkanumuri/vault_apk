package com.privatevault.app.search

import java.text.Normalizer
import java.util.Locale

/**
 * One searchable piece of an item, already [WordSearch.fold]ed, and how much a match in it counts.
 * Build fields from what a list may show: never a password, answer, CVV, full card number or setup key.
 */
internal class SearchField(val text: String, val weight: Int)

/**
 * Word-by-word search, the same scorer as Nuvori for Windows (`src/lib/search.ts` and `src/lib/text.ts`):
 * the query is split into words, every word has to match some field, and each word scores by the best field it
 * matches in ([SearchWeights]) and where in it (start of the field, start of a word, or inside a word).
 * Accents and case are ignored, so "cafe" finds "Café". Pure Kotlin, so plain JVM tests run it.
 */
internal object WordSearch {
    private val marks = Regex("\\p{M}+")
    private const val WORD_BREAKS = "-_.@/:,("

    /** Lowercase and strip accents so "Café" matches "cafe". Other characters ("ß", "@", digits) stay as they are. */
    fun fold(value: String): String {
        if (value.isEmpty()) return value
        // Lowercase first, so a capital that lowercases into a letter and a mark ("İ") loses the mark too.
        return marks.replace(Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD), "")
    }

    /** The words of a query, folded: "  Bank  CARD " is ["bank", "card"]. A blank query has none. */
    fun tokenize(query: String): List<String> {
        val words = mutableListOf<String>()
        val word = StringBuilder()
        for (char in fold(query)) {
            if (!char.isWhitespace()) word.append(char)
            else if (word.isNotEmpty()) { words += word.toString(); word.setLength(0) }
        }
        if (word.isNotEmpty()) words += word.toString()
        return words
    }

    /** A field for [score], folded once. Null for blank text, which can never match. */
    fun field(text: String, weight: Int): SearchField? = fold(text).takeIf { it.isNotBlank() }?.let { SearchField(it, weight) }

    /**
     * How well an item matches [tokens], or 0 when some word matches nothing. [title] earns a bonus when it is the
     * whole query (+60) or starts with it (+30), and a favorite gets +2, as on Windows.
     */
    fun score(fields: List<SearchField>, title: String, favorite: Boolean, tokens: List<String>): Int {
        if (tokens.isEmpty()) return 0
        var total = 0
        for (token in tokens) {
            var best = 0
            for (field in fields) {
                val at = field.text.indexOf(token)
                if (at < 0) continue
                val position = when {
                    at == 0 -> 3
                    wordStartsAt(field.text, at) -> 2
                    else -> 1
                }
                best = maxOf(best, position * field.weight)
            }
            if (best == 0) return 0
            total += best
        }
        val folded = fold(title)
        val whole = tokens.joinToString(" ")
        if (folded == whole) total += 60 else if (folded.startsWith(whole)) total += 30
        if (favorite) total += 2
        return total
    }

    private fun wordStartsAt(text: String, index: Int): Boolean {
        if (index == 0) return true
        val before = text[index - 1]
        return before.isWhitespace() || before in WORD_BREAKS
    }

    /** "mail.example.com" from "https://www.mail.example.com/login", as Windows' `hostFromUrl`. Blank for blank. */
    fun hostOf(url: String): String {
        val value = url.trim()
        if (value.isEmpty()) return ""
        val withoutScheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*://").find(value)?.let { value.substring(it.range.last + 1) } ?: value
        val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = authority.substringAfterLast('@').let { hostPort ->
            if (hostPort.startsWith("[")) hostPort.substringBefore(']') + "]" else hostPort.substringBefore(':')
        }
        return host.lowercase(Locale.ROOT).removePrefix("www.")
    }

    /** The last four digits of a card number, or blank when it has fewer than four. Never more of the number. */
    fun cardLast4(number: String): String {
        val digits = number.filter { it in '0'..'9' }
        return if (digits.length >= 4) digits.takeLast(4) else ""
    }
}

/**
 * How much a match counts in each field, as on Windows: the name first, then the website, then the account
 * (username), then tags, then notes. Folder names (Android only) count a little more than notes.
 */
internal object SearchWeights {
    const val TITLE = 10
    const val WEBSITE = 6
    const val CARD_ENDING = 6
    const val ACCOUNT = 5
    const val PROFILE = 5
    const val TAGS = 4
    const val LINKED_WEBSITE = 4
    const val CARD_NETWORK = 4
    const val QUESTION = 4
    const val CARD_NAME = 3
    const val FOLDER = 3
    const val PHONE = 3
    const val NOTES = 2
    const val CITY = 2
    const val CARD_EXPIRY = 2
}
