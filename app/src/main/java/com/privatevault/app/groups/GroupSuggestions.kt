package com.privatevault.app.groups

import com.privatevault.app.search.WordSearch

/** What the suggestions rule reads of an item: never a secret. [host] is the login's website, blank for other items. */
internal class SuggestionItem(val id: String, val title: String, val host: String = "", val linkedCodeId: String = "")

/**
 * The items Add items suggests for a group (DESIGN.md section 7), the same rule as Nuvori for Windows: both apps run
 * the vectors in suggestions-v1.json. Worked out on this device from what the vault holds, and only items are suggested.
 */
internal object GroupSuggestions {
    const val LIMIT = 8

    private val STOP = ("the and for new old my our your bank card cards credit debit account accounts login logins password " +
        "passwords code codes note notes group groups app www com").split(' ').toSet()

    /** [text] folded and split on anything that is not a letter or a digit. */
    fun words(text: String): List<String> {
        val folded = WordSearch.fold(text)
        val words = mutableListOf<String>()
        val word = StringBuilder()
        var index = 0
        while (index < folded.length) {
            val code = folded.codePointAt(index)
            if (Character.isLetterOrDigit(code)) word.appendCodePoint(code)
            else if (word.isNotEmpty()) { words += word.toString(); word.setLength(0) }
            index += Character.charCount(code)
        }
        if (word.isNotEmpty()) words += word.toString()
        return words
    }

    /** The words of a name that say what it's about; a name such as "BT" keeps its one two-letter word. */
    fun keys(name: String): List<String> {
        val telling = words(name).filter { it !in STOP }
        return telling.filter { it.length >= 3 }.ifEmpty { telling.filter { it.length == 2 }.takeIf { it.size == 1 }.orEmpty() }
    }

    /** "online.northbank.example" is [online, northbank]: no "www", no last label. */
    fun hostLabels(host: String): List<String> =
        WordSearch.fold(host).split('.').filter { it.isNotEmpty() && it != "www" }.dropLast(1)

    private fun hit(key: String, word: String): Boolean = word == key || (key.length >= 4 && word.startsWith(key))

    /**
     * Ids to suggest for a group named [name] that holds [members], best first, at most [LIMIT]. [candidates] come most
     * recently opened or changed first; members among them are skipped.
     */
    fun suggest(name: String, members: List<SuggestionItem>, candidates: List<SuggestionItem>): List<String> {
        val nameKeys = keys(name)
        val memberIds = members.mapTo(HashSet()) { it.id }
        val hosts = members.mapNotNullTo(HashSet()) { member -> WordSearch.fold(member.host).takeIf { it.isNotEmpty() } }
        val linked = members.mapNotNullTo(HashSet()) { member -> member.linkedCodeId.takeIf { it.isNotEmpty() } }
        val firstWords = members.mapNotNullTo(HashSet()) { firstWord(it.title) }
        val byName = mutableListOf<String>()
        val byMembers = mutableListOf<String>()
        for (item in candidates) {
            if (item.id in memberIds) continue
            if (nameKeys.isNotEmpty() && (words(item.title) + hostLabels(item.host)).any { word -> nameKeys.any { hit(it, word) } }) {
                byName += item.id
                if (byName.size == LIMIT) break
            } else if (byMembers.size < LIMIT && (WordSearch.fold(item.host).let { it.isNotEmpty() && it in hosts } || item.id in linked ||
                    (item.linkedCodeId.isNotEmpty() && item.linkedCodeId in memberIds) || firstWord(item.title)?.let { it in firstWords } == true))
                byMembers += item.id
        }
        return (byName + byMembers).take(LIMIT)
    }

    private fun firstWord(title: String): String? = keys(title).firstOrNull()?.takeIf { it.length >= 4 }
}
