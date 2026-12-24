package com.privatevault.app.watch

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchHomeTest {
    private fun account(name: String, favorite: Boolean? = null, rank: Int? = null) =
        WatchAccount("id-$name", name, "me", "JBSWY3DPEHPK3PXP", "SHA1", 6, 30, favorite, rank)
    private fun List<WatchRow>.show() = joinToString(" ") { row -> when (row) {
        WatchRow.Find -> "?"; is WatchRow.Letter -> row.letter + ":"; is WatchRow.Code -> (if (row.top) "^" else "") + row.account.name
    } }

    @Test fun aShortListHasYourCodesFirstAndEachCodeOnce() {
        val codes = listOf(account("Zed"), account("bolt", rank = 1), account("Ace"), account("Moon", favorite = true))
        assertEquals("Moon bolt Ace Zed", WatchHome.rows(codes, listOf("id-Zed")).show())
        assertEquals("", WatchHome.rows(emptyList(), emptyList()).show())
        assertEquals("eight is still short", 8, WatchHome.rows((1..8).map { account("n$it") }, emptyList()).size)
    }

    private val long = listOf("Zed", "ace", "Apple", "Moon", "9gag", "Bolt", "Éclair", "Mint", "Ink").map { account(it) }

    @Test fun aLongListHasFindThenTheTopThenEveryCodeUnderItsLetter() {
        assertEquals("? ^Mint ^Zed A: ace Apple B: Bolt I: Ink M: Mint Moon Z: Zed #: 9gag Éclair",
            WatchHome.rows(long, listOf("id-Mint", "id-gone", "id-Zed")).show())
        val yours = long.map { if (it.name == "Moon") it.copy(favorite = true) else it }
        assertEquals("? ^Moon ^Mint", WatchHome.rows(yours, listOf("id-Mint", "id-Moon")).take(3).show())
    }

    @Test fun everyRowHasItsOwnKey() {
        val rows = WatchHome.rows(long, long.map { it.id })
        assertEquals(rows.size, rows.map { it.key }.distinct().size)
        assertEquals(WatchYourCodes.LIMIT, rows.count { it is WatchRow.Code && it.top })
    }

    @Test fun aLetterLeadsToItsFirstCode() {
        val rows = WatchHome.rows(long, listOf("id-Zed"))
        assertEquals(listOf("A", "B", "I", "M", "Z", "#"), WatchHome.letters(long))
        for (letter in WatchHome.letters(long)) {
            val index = WatchHome.indexOf(rows, letter)!!
            assertEquals(letter, WatchHome.letter((rows[index] as WatchRow.Code).account))
            assertEquals(letter, WatchHome.letterAt(rows, index))
        }
        assertEquals(null, WatchHome.indexOf(rows, "Q"))
        assertEquals("the top codes stand under no letter", null, WatchHome.letterAt(rows, 1))
    }
}
