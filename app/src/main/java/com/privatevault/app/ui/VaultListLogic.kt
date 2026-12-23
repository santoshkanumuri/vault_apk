package com.privatevault.app

import com.privatevault.app.autofill.autofillProfile
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.search.ListOrder
import com.privatevault.app.search.ListSort
import com.privatevault.app.search.OrderKeys
import com.privatevault.app.search.SearchField
import com.privatevault.app.search.SearchWeights
import com.privatevault.app.search.WordSearch
import com.privatevault.app.security.LoginSource
import com.privatevault.app.security.isAndroidAppLogin
import com.privatevault.app.security.matchesLoginSource

// What the vault's lists and search show, and in which order. No Compose here, so unit tests run it.

/**
 * The searchable fields of an item, the same set as Nuvori for Windows (`buildIndex` in `src/lib/search.ts`) plus
 * linked websites, a card's expiry and folder names. Never a password, answer, CVV, setup key or full card number.
 */
internal fun searchFields(item: EntryWithDetails): List<SearchField> {
    val entry = item.entry
    val fields = mutableListOf(
        WordSearch.field(entry.title, SearchWeights.TITLE),
        WordSearch.field(entry.tags.replace(',', ' '), SearchWeights.TAGS),
        WordSearch.field(entry.notes, SearchWeights.NOTES),
    )
    when (entry.type) {
        EntryType.PASSWORD -> {
            val host = WordSearch.hostOf(entry.tertiaryValue)
            fields += WordSearch.field(entry.primaryValue, SearchWeights.ACCOUNT)
            fields += WordSearch.field(host, SearchWeights.WEBSITE)
            entry.autofillOrigins.lineSequence().map(String::trim)
                .filter { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
                .map(WordSearch::hostOf).filter { it.isNotEmpty() && it != host }.distinct()
                .forEach { fields += WordSearch.field(it, SearchWeights.LINKED_WEBSITE) }
        }
        EntryType.CARD -> {
            fields += WordSearch.field(WordSearch.cardLast4(entry.primaryValue), SearchWeights.CARD_ENDING)
            fields += WordSearch.field(entry.network.ifBlank { com.privatevault.app.nfc.cardNetwork(entry.primaryValue) },
                SearchWeights.CARD_NETWORK)
            fields += WordSearch.field(entry.secondaryValue, SearchWeights.CARD_NAME)
            fields += WordSearch.field(entry.tertiaryValue, SearchWeights.CARD_EXPIRY)
        }
        EntryType.AUTHENTICATOR -> fields += WordSearch.field(entry.primaryValue, SearchWeights.ACCOUNT)
        EntryType.QUESTION -> fields += WordSearch.field(entry.primaryValue, SearchWeights.QUESTION)
        EntryType.NOTE -> Unit
        EntryType.AUTOFILL -> entry.autofillProfile()?.let { profile ->
            fields += WordSearch.field(profile.name, SearchWeights.PROFILE)
            fields += WordSearch.field(profile.email, SearchWeights.PROFILE)
            fields += WordSearch.field(profile.phone, SearchWeights.PHONE)
            fields += WordSearch.field(profile.city, SearchWeights.CITY)
        }
        // Other cards: the name (above) and the issuer, never the number.
        EntryType.PASS -> fields += WordSearch.field(entry.network, SearchWeights.CARD_NETWORK)
        // PINs aren't in this list (search has its own rows for them): the name only, whatever is asked.
        EntryType.PIN -> Unit
    }
    item.groups.forEach { fields += WordSearch.field(it.name, SearchWeights.FOLDER) }
    return fields.filterNotNull()
}

/**
 * Search over one list of items. Each item's fields are folded the first time a query reaches it and then kept,
 * so typing stays quick in a large vault. Make a new index when the list changes.
 */
internal class VaultSearchIndex(val items: List<EntryWithDetails>) {
    private val fields = HashMap<String, List<SearchField>>()

    /** 0 when some word of [tokens] matches nothing in [item]. */
    fun score(item: EntryWithDetails, tokens: List<String>): Int =
        WordSearch.score(fields.getOrPut(item.entry.id) { searchFields(item) }, item.entry.title, item.entry.favorite, tokens)

    /** The items of [subset] (from this index) that match every word of [query], with their scores. */
    fun matches(subset: List<EntryWithDetails>, query: String): List<Pair<EntryWithDetails, Int>> {
        val tokens = WordSearch.tokenize(query)
        if (tokens.isEmpty()) return emptyList()
        return subset.mapNotNull { item -> score(item, tokens).takeIf { it > 0 }?.let { item to it } }
    }
}

/** Search across the whole vault, as on Home: best match first, then the most recently changed. */
internal fun searchVault(index: VaultSearchIndex, query: String): List<EntryWithDetails> =
    index.matches(index.items, query)
        .sortedWith(compareByDescending<Pair<EntryWithDetails, Int>> { it.second }.thenByDescending { it.first.entry.updatedAt })
        .map { it.first }

/** A folder whose name or notes hold every word of [query]. */
internal fun folderMatches(folder: VaultGroup, query: String): Boolean {
    val tokens = WordSearch.tokenize(query)
    if (tokens.isEmpty()) return false
    val fields = listOfNotNull(WordSearch.field(folder.name, SearchWeights.TITLE), WordSearch.field(folder.notes, SearchWeights.NOTES))
    return WordSearch.score(fields, folder.name, false, tokens) > 0
}

/**
 * One type's list: every item of the type in [index], not only unfiled ones, narrowed to [folderId] when a folder
 * filter is on. With a [query], only matches, best first, the chosen [sort] breaking ties. [uses] is this phone's
 * use score for an id ([ListSort.MOST_USED]).
 */
internal fun typeList(index: VaultSearchIndex, folderId: String?, query: String, sort: ListSort,
    uses: (String) -> Double = { 0.0 }, mostUsed: (String) -> Boolean = { false },
    passkey: (String) -> Boolean = { false }): List<EntryWithDetails> {
    val inFolder = if (folderId == null) index.items else index.items.filter { item -> item.groups.any { it.id == folderId } }
    val keys = { item: EntryWithDetails ->
        OrderKeys(item.entry.title, item.entry.updatedAt, item.entry.favorite, uses(item.entry.id), mostUsed(item.entry.id), passkey(item.entry.id))
    }
    if (WordSearch.tokenize(query).isEmpty()) return ListOrder.sorted(inFolder, sort, keys = keys)
    val matches = index.matches(inFolder, query)
    val score = matches.associate { it.first.entry.id to it.second }
    return ListOrder.sorted(matches.map { it.first }, sort, keys = keys).sortedByDescending { score[it.entry.id] ?: 0 }
}

/** Passwords offer Websites / Android apps only when some login is for an Android app. */
internal fun hasAppLogins(type: EntryType?, items: List<EntryWithDetails>): Boolean =
    type == EntryType.PASSWORD && items.any { isAndroidAppLogin(it.entry) }

/**
 * The count beside a list's title: how many items of [type] the list shows with [folderId], [source] and, on Notes,
 * [tag], and how many there are. [source] counts only where the list offers it ([hasAppLogins]), as [typeList]'s
 * caller filters.
 */
internal fun typeListCount(all: List<EntryWithDetails>, type: EntryType, folderId: String?, source: LoginSource,
    tag: String? = null): Pair<Int, Int> {
    val ofType = all.filter { it.entry.type == type }
    val bySource = if (hasAppLogins(type, ofType)) source else LoginSource.ALL
    val byTag = tag?.takeIf { type == EntryType.NOTE && ofType.any { item -> com.privatevault.app.notes.NotebookList.hasTag(item.entry.tags, it) } }
    val shown = ofType.count { item ->
        (folderId == null || item.groups.any { it.id == folderId }) && matchesLoginSource(item.entry, bySource) &&
            (byTag == null || com.privatevault.app.notes.NotebookList.hasTag(item.entry.tags, byTag))
    }
    return shown to ofType.size
}

/** How many items of [items] each folder holds, by folder id. */
internal fun folderCounts(items: List<EntryWithDetails>): Map<String, Int> {
    val counts = HashMap<String, Int>()
    items.forEach { item -> item.groups.forEach { group -> counts[group.id] = (counts[group.id] ?: 0) + 1 } }
    return counts
}
