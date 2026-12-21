package com.privatevault.app.search

import java.text.CollationKey
import java.text.Collator
import java.util.Locale

/**
 * How a list of one item type is ordered, as Nuvori for Windows' sort options (`SortMode` in `src/lib/entries.ts`).
 * [MOST_USED] and [SUGGESTED] read the use counts of every synced device ([com.privatevault.app.security.ItemUsageStore]).
 * [key] is what the choice is saved as, so it must never change.
 */
internal enum class ListSort(val key: String) {
    /** Last changed first, then by name. */
    RECENT("recent"),
    /** By name: accents and case ignored, numbers in number order ("Account 2" before "Account 10"). */
    NAME("name"),
    /** Favorites first, then by name. */
    FAVORITES("favorites"),
    /** Favorites first, as on Windows' codes page, then the most used, then by name. */
    MOST_USED("most_used"),
    /** Logins: favorites first, then Most used (the flame), then logins with a passkey, then by name. */
    SUGGESTED("suggested");

    companion object {
        /**
         * The choices a list offers, in the order shown; the first is the default. Codes start with [MOST_USED];
         * logins ([logins]) start with [SUGGESTED] and offer [MOST_USED] too. Notes ([notes]) keep pinned ones in a
         * group of their own at the top, so they don't offer [FAVORITES], as on Windows.
         */
        fun options(codes: Boolean, logins: Boolean = false, notes: Boolean = false): List<ListSort> = when {
            codes -> listOf(MOST_USED, FAVORITES, NAME, RECENT)
            logins -> listOf(SUGGESTED, MOST_USED, RECENT, NAME, FAVORITES)
            notes -> listOf(RECENT, NAME)
            else -> listOf(RECENT, NAME, FAVORITES)
        }

        fun default(codes: Boolean, logins: Boolean = false, notes: Boolean = false): ListSort = options(codes, logins, notes).first()

        /** A saved [key] back to its choice; unknown or not offered for this list gives the default. */
        fun fromKey(key: String?, codes: Boolean, logins: Boolean = false, notes: Boolean = false): ListSort =
            options(codes, logins, notes).firstOrNull { it.key == key } ?: default(codes, logins, notes)
    }
}

/**
 * What ordering needs from an item. [uses] is its use score on every device; [mostUsed] is the flame and [passkey] a
 * passkey for the same account. Only [ListSort.MOST_USED] and [ListSort.SUGGESTED] read them.
 */
internal class OrderKeys(val title: String, val updatedAt: Long, val favorite: Boolean, val uses: Double = 0.0,
    val mostUsed: Boolean = false, val passkey: Boolean = false)

internal object ListOrder {
    /** Digit runs are padded to this width for comparing, so 2 sorts before 10. Longer runs stay as they are. */
    private const val NUMBER_WIDTH = 20

    /**
     * [items] in [sort] order. Stable: items that compare equal keep the order they came in.
     * [locale] picks the alphabet's order for names.
     */
    fun <T> sorted(items: List<T>, sort: ListSort, locale: Locale = Locale.getDefault(), keys: (T) -> OrderKeys): List<T> {
        if (items.size < 2) return items
        val collator = nameCollator(locale)
        val rows = items.map { item -> val k = keys(item); Row(item, k, collator.getCollationKey(nameKey(k.title))) }
        val byName = Comparator<Row<T>> { a, b -> a.name.compareTo(b.name) }
        val order: Comparator<Row<T>> = when (sort) {
            ListSort.RECENT -> compareByDescending<Row<T>> { it.keys.updatedAt }.then(byName)
            ListSort.NAME -> byName
            ListSort.FAVORITES -> compareByDescending<Row<T>> { it.keys.favorite }.then(byName)
            ListSort.MOST_USED -> compareByDescending<Row<T>> { it.keys.favorite }
                .thenByDescending { it.keys.uses }.then(byName)
            ListSort.SUGGESTED -> compareByDescending<Row<T>> { it.keys.favorite }
                .thenByDescending { it.keys.mostUsed }.thenByDescending { it.keys.passkey }.then(byName)
        }
        return rows.sortedWith(order).map { it.item }
    }

    /** A collator that ignores case and accents, as Windows' `localeCompare` with `sensitivity: "base"`. */
    fun nameCollator(locale: Locale = Locale.getDefault()): Collator =
        Collator.getInstance(locale).apply { strength = Collator.PRIMARY }

    /** [title] trimmed, with each run of digits padded with zeros so that numbers compare by value. */
    fun nameKey(title: String): String {
        val text = title.trim()
        if (text.none { it in '0'..'9' }) return text
        val out = StringBuilder(text.length + NUMBER_WIDTH)
        var index = 0
        while (index < text.length) {
            if (text[index] !in '0'..'9') { out.append(text[index]); index++; continue }
            val start = index
            while (index < text.length && text[index] in '0'..'9') index++
            val run = text.substring(start, index)
            if (run.length < NUMBER_WIDTH) repeat(NUMBER_WIDTH - run.length) { out.append('0') }
            out.append(run)
        }
        return out.toString()
    }

    private class Row<T>(val item: T, val keys: OrderKeys, val name: CollationKey)
}
