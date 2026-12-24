package com.privatevault.app.watch

/** One line of the watch's list of codes. */
sealed interface WatchRow {
    val key: String

    /** The way to the letters, above a long list. */
    data object Find : WatchRow { override val key = "find" }
    /** The first code of a letter follows. */
    data class Letter(val letter: String) : WatchRow { override val key get() = "letter:$letter" }
    /** A code. In a long list Your codes stand at the top and again under their letter, so [top] keeps keys apart. */
    data class Code(val account: WatchAccount, val top: Boolean) : WatchRow {
        override val key get() = (if (top) "top:" else "code:") + account.id
    }
}

/** The order of the watch's one list. Pure, so plain JVM tests cover it. */
object WatchHome {
    /** Up to this many codes need no letters. */
    const val SHORT_LIST = 8

    private val byName = compareBy<WatchAccount>({ it.name.lowercase() }, { it.account.lowercase() }, { it.id })

    /** "A" to "Z", or "#" for a name that starts with anything else. */
    fun letter(account: WatchAccount): String =
        account.name.trim().firstOrNull()?.uppercaseChar()?.takeIf { it in 'A'..'Z' }?.toString() ?: "#"

    /** The codes at the top: Your codes, then the ones opened last on this watch, up to [WatchYourCodes.LIMIT]. */
    fun top(accounts: List<WatchAccount>, recentIds: List<String>): List<WatchAccount> {
        val byId = accounts.associateBy { it.id }
        return (WatchYourCodes.pick(accounts) + recentIds.mapNotNull(byId::get)).distinctBy { it.id }.take(WatchYourCodes.LIMIT)
    }

    /** The start of the list A to Z, for the Tile of a vault with no Your codes and nothing opened yet. */
    fun first(accounts: List<WatchAccount>): List<WatchAccount> = accounts.sortedWith(byName)

    /**
     * A short list is Your codes and then the rest A to Z, each code once. It leaves out the last opened ones, so rows
     * don't move after every use. A long list has the top codes, then every code under its letter, "#" last.
     */
    fun rows(accounts: List<WatchAccount>, recentIds: List<String>): List<WatchRow> {
        if (accounts.size <= SHORT_LIST) {
            val yours = WatchYourCodes.pick(accounts)
            val ids = yours.map { it.id }.toSet()
            return (yours + accounts.filter { it.id !in ids }.sortedWith(byName)).map { WatchRow.Code(it, top = false) }
        }
        val rows = mutableListOf<WatchRow>(WatchRow.Find)
        top(accounts, recentIds).mapTo(rows) { WatchRow.Code(it, top = true) }
        for (letter in letters(accounts)) {
            rows += WatchRow.Letter(letter)
            accounts.filter { letter(it) == letter }.sortedWith(byName).mapTo(rows) { WatchRow.Code(it, top = false) }
        }
        return rows
    }

    /** The letters that have codes, in the list's order. */
    fun letters(accounts: List<WatchAccount>): List<String> =
        accounts.map(::letter).distinct().sortedWith(compareBy({ it == "#" }, { it }))

    /** Where a tapped letter leads: its first code, which the list then centers with the letter just above it. */
    fun indexOf(rows: List<WatchRow>, letter: String): Int? =
        rows.indexOf(WatchRow.Letter(letter)).takeIf { it >= 0 }?.let { it + 1 }

    /** The letter the row at [index] stands under, or null above the first letter. */
    fun letterAt(rows: List<WatchRow>, index: Int): String? =
        rows.take(index + 1).lastOrNull { it is WatchRow.Letter }?.let { (it as WatchRow.Letter).letter }
}
