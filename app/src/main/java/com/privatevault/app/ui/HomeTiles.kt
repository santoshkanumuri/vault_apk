package com.privatevault.app

import com.privatevault.app.data.EntryType

/**
 * The item types in Home's summary, in the order shown. Every saved type counts under one of them ([homeTile]), so the
 * tiles add up to the "items in your vault" above them. PINs come from their own list, which holds names only.
 */
internal val HOME_TYPES = listOf(EntryType.PASSWORD, EntryType.CARD, EntryType.AUTHENTICATOR, EntryType.NOTE,
    EntryType.PIN, EntryType.QUESTION, EntryType.AUTOFILL)

/** The tile an item counts under: other cards are in the wallet that Cards opens. */
internal val EntryType.homeTile: EntryType get() = if (this == EntryType.PASS) EntryType.CARD else this

/** How many items each tile shows. [listed] are the types of the items the screens hold, which never include a PIN. */
internal fun homeCounts(listed: List<EntryType>, pins: Int): Map<EntryType, Int> {
    val counts = listed.groupingBy { it.homeTile }.eachCount()
    return HOME_TYPES.associateWith { type -> (counts[type] ?: 0) + if (type == EntryType.PIN) pins else 0 }
}
