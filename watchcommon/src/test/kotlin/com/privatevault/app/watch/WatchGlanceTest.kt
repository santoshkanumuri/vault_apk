package com.privatevault.app.watch

import com.google.gson.Gson
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** WatchAccount and WatchSnapshot as released watches (2.1.3) know them. */
private data class OldAccount(val id: String, val name: String, val account: String, val secret: String,
    val algorithm: String, val digits: Int, val period: Int)
private data class OldSnapshot(val vaultId: String, val accounts: List<OldAccount>)

class WatchGlanceTest {
    private val secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    private fun code(id: String, name: String, favorite: Boolean? = null, rank: Int? = null, mark: WatchMark? = null) =
        WatchAccount(id, name, "me@example.com", secret, "SHA1", 6, 30, favorite, rank, mark)
    private val github = "M12 .297c-6.63 0-12 5.373-12 12 0 5.303 3.438 9.8 8.205 11.385z"
    private val google = "M12.48 10.92v3.28h7.84c-.24 1.84-.853 3.187-1.787 4.133z"

    @Test fun yourCodesAreFavoritesThenTheMostUsedUpToSix() {
        val accounts = listOf(
            code("a", "Zeta", favorite = true),
            code("b", "Alpha", favorite = true, rank = 3),
            code("c", "Bank", rank = 1),
            code("d", "Mail", rank = 2),
            code("e", "Plain"),
            code("f", "Shop", rank = 4), code("g", "Cloud", rank = 5), code("h", "Games", rank = 6),
        )
        assertEquals(listOf("b", "a", "c", "d", "f", "g"), WatchYourCodes.pick(accounts).map { it.id })
        assertTrue(WatchYourCodes.mostUsed(accounts[2]))
        assertFalse("a favorite carries the star, not the flame", WatchYourCodes.mostUsed(accounts[1]))
        assertFalse(WatchYourCodes.mostUsed(accounts[4]))
    }

    @Test fun anOlderPhoneSendsNoOrderSoTheGroupIsEmpty() {
        assertTrue(WatchYourCodes.pick(listOf(code("a", "Alpha"), code("b", "Beta"))).isEmpty())
    }

    @Test fun ranksNeedTwoRecentUsesAndStopAtSix() {
        val uses = listOf(
            WatchCodeUse("once", 1.0, 1),
            WatchCodeUse("old", 0.1, 40),
            WatchCodeUse("top", 9.0, 12),
            WatchCodeUse("second", 4.0, 5),
        ) + (1..8).map { WatchCodeUse("n$it", 2.0, 3) }
        val ranks = WatchYourCodes.ranks(uses)
        assertEquals(6, ranks.size)
        assertEquals(1, ranks["top"])
        assertEquals(2, ranks["second"])
        assertNull("one use never earns a place", ranks["once"])
        assertNull("not used for months", ranks["old"])
        // Ties break by id, so every publish gives the same order.
        assertEquals(listOf("n1", "n2", "n3", "n4"), ranks.filterKeys { it.startsWith("n") }.entries.sortedBy { it.value }.map { it.key })
    }

    @Test fun glyphsAcceptPlainPathDataOnly() {
        assertEquals(WatchMark(github, 0x181717), WatchMarks.glyph(github, 0x181717))
        assertNull(WatchMarks.glyph("M0 0<script>", 0x181717))
        assertNull(WatchMarks.glyph("M0 0" + " L1 1".repeat(1_000), 0x181717))
        assertNull(WatchMarks.glyph(github, 0x1000000))
        assertNull(WatchMarks.glyph("", 0))
    }

    @Test fun sharedGlyphsAreSentOnceAndFollowedOnTheWatch() {
        val mark = WatchMarks.glyph(google, 0x4285F4)
        val snapshot = WatchSnapshot("vault-1", listOf(
            code("w", "Google", mark = mark), code("p", "Google", rank = 1, mark = mark), code("g", "GitHub", mark = WatchMarks.glyph(github, 0x181717)),
        ))
        val fitted = WatchMarks.fit(snapshot)
        // "p" is in Your codes, so it carries the glyph and "w" points to it.
        assertEquals(mark, fitted.accounts.single { it.id == "p" }.mark)
        assertEquals(WatchMark(same = "p"), fitted.accounts.single { it.id == "w" }.mark)
        val decoded = WatchSync.decode(WatchSync.encode(fitted))
        val resolved = WatchMarks.resolve(decoded.accounts)
        assertEquals(mark, resolved["w"])
        assertEquals(mark, resolved["p"])
        assertEquals(0x181717, resolved["g"]?.rgb)
    }

    @Test fun logosGiveWayBeforeTheCodesDo() {
        val glyph = WatchMarks.glyph("M0 0" + " L1 1".repeat(590), 0x123456)!!
        val many = (1..80).map { i -> code("id-$i", "Site $i", rank = if (i == 80) 1 else null,
            mark = WatchMark(glyph.d + " L$i $i", glyph.rgb)) }
        val bare = WatchSnapshot("vault-1", many.map { it.copy(mark = null) })
        val fitted = WatchMarks.fit(WatchSnapshot("vault-1", many))
        val size = WatchSync.encode(fitted).size
        assertTrue(size <= WatchSync.MAX_SNAPSHOT_BYTES)
        assertTrue("some logos are left out", fitted.accounts.any { it.mark == null })
        assertTrue("some logos fit", fitted.accounts.count { it.mark != null } > 10)
        assertTrue("Your codes get theirs first", fitted.accounts.single { it.id == "id-80" }.mark != null)
        assertEquals(bare.accounts.map { it.id }, fitted.accounts.map { it.id })
        // Too big without any logo: no logos, and encode refuses as before.
        val tiny = WatchMarks.fit(WatchSnapshot("vault-1", many), limit = 100)
        assertTrue(tiny.accounts.all { it.mark == null })
    }

    @Test fun anOlderWatchStillReadsTheNewSnapshot() {
        // A released watch knows only the seven original members; Gson skips the rest.
        val json = WatchSync.encode(WatchMarks.fit(WatchSnapshot("vault-1", listOf(
            code("a", "GitHub", favorite = true, rank = 2, mark = WatchMarks.glyph(github, 0x181717)), code("b", "Other", mark = WatchMark(same = "a"))))))
        val root = JsonParser.parseString(json.toString(Charsets.UTF_8)).asJsonObject
        assertEquals(setOf("vaultId", "accounts"), root.keySet())
        val old = Gson().fromJson(root, OldSnapshot::class.java)
        assertEquals(listOf("a", "b"), old.accounts.map { it.id })
        assertEquals(secret, old.accounts[0].secret)
    }

    @Test fun aNewWatchReadsAnOlderPhonesSnapshotWithoutExtras() {
        val json = """{"vaultId":"vault-1","accounts":[{"id":"a","name":"Bank","account":"","secret":"$secret","algorithm":"SHA1","digits":6,"period":30}]}"""
        val parsed = WatchSync.decode(json.toByteArray())
        assertNull(parsed.accounts[0].favorite)
        assertNull(parsed.accounts[0].rank)
        assertNull(parsed.accounts[0].mark)
        assertTrue(WatchYourCodes.pick(parsed.accounts).isEmpty())
    }

    @Test fun badExtrasAreDroppedOnTheWatchButNeverTheCodes() {
        val json = """{"vaultId":"vault-1","accounts":[
            {"id":"a","name":"Bank","account":"","secret":"$secret","algorithm":"SHA1","digits":6,"period":30,"favorite":false,"rank":0,"mark":{"d":"M0 0<x>","rgb":1}},
            {"id":"b","name":"Mail","account":"","secret":"$secret","algorithm":"SHA1","digits":6,"period":30,"rank":2,"mark":{"same":"nobody"}}]}"""
        val parsed = WatchSync.decode(json.toByteArray())
        assertEquals(listOf("a", "b"), parsed.accounts.map { it.id })
        assertNull(parsed.accounts[0].favorite)
        assertNull(parsed.accounts[0].rank)
        assertNull(parsed.accounts[0].mark)
        assertEquals(2, parsed.accounts[1].rank)
        assertNull(parsed.accounts[1].mark)
        // The phone never sends them.
        assertTrue(runCatching { WatchSync.encode(WatchSnapshot("v", listOf(code("a", "A", rank = 0)))) }.isFailure)
        assertTrue(runCatching { WatchSync.encode(WatchSnapshot("v", listOf(code("a", "A", mark = WatchMark(same = "x"))))) }.isFailure)
    }

    @Test fun letterTilesMatchThePhone() {
        // The same values as the phone's avatarTintIndex and monogram (NuvoriDesign.kt) and Windows hashIndex.
        assertEquals(3, WatchMarks.tintIndex("GitHub"))
        assertEquals(3, WatchMarks.tintIndex("github"))
        assertEquals(0, WatchMarks.tintIndex("Example"))
        assertEquals("G", WatchMarks.monogram("github.com"))
        assertEquals("E", WatchMarks.monogram("https://example.com"))
        assertEquals("?", WatchMarks.monogram("  "))
        assertTrue(WatchMarks.glyphIsWhite(0x181717))
        assertFalse(WatchMarks.glyphIsWhite(0xFFFFFF))
        assertTrue(WatchMarks.needsOutline(0x181717))
        assertFalse(WatchMarks.needsOutline(0x4285F4))
    }
}
