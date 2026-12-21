package com.privatevault.app.watch

import com.google.gson.Gson
import kotlin.math.abs
import kotlin.math.pow

/**
 * A code's logo on the watch, carried inside its [WatchAccount] (`mark`). Either a built-in brand glyph, [d] an SVG path
 * in a 24x24 box drawn on the brand color [rgb] (0xRRGGBB), the same glyph the phone's code avatar shows; or [same],
 * the id of an earlier account in the snapshot whose glyph this code shares (three Google accounts send it once).
 * A code without a mark shows its letter tile, worked out on the watch from the name ([WatchMarks.tintIndex]).
 * Captured website pictures are never sent: they would not fit the snapshot.
 */
data class WatchMark(val d: String? = null, val rgb: Int? = null, val same: String? = null)

/** One code's uses on every synced device, as the phone counts them: [score] fades over time, [count] is the plain total. */
data class WatchCodeUse(val id: String, val score: Double, val count: Int)

/**
 * "Your codes" at the top of the watch: favorites, then the most used, as the phone orders them. Pure, so the phone
 * and the watch share it and plain JVM tests cover it.
 */
object WatchYourCodes {
    /** At most this many codes in the group. */
    const val LIMIT = 6
    /** Uses before a code counts as most used, so one tap never earns it. */
    const val MIN_USES = 2
    /** A code not used for about two months drops out (the score halves every 30 days). */
    const val MIN_SCORE = 0.25

    /**
     * Phone side: the place of each most used code, 1 for the most used, for at most [LIMIT] codes. That is always
     * enough: favorites come first, so a code ranked lower could never reach the group.
     */
    fun ranks(uses: Collection<WatchCodeUse>): Map<String, Int> =
        uses.distinctBy { it.id }.filter { it.count >= MIN_USES && it.score >= MIN_SCORE }
            .sortedWith(compareByDescending<WatchCodeUse> { it.score }.thenBy { it.id })
            .take(LIMIT).mapIndexed { index, use -> use.id to index + 1 }.toMap()

    private val byName = compareBy<WatchAccount>({ it.name.lowercase() }, { it.account.lowercase() }, { it.id })

    /**
     * Watch side: favorites (the most used first, then by name), then the other most used codes, up to [LIMIT].
     * Empty from a phone that sends neither, so an older phone's watch looks as it did.
     */
    fun pick(accounts: List<WatchAccount>): List<WatchAccount> {
        val favorites = accounts.filter { it.favorite == true }
            .sortedWith(compareBy<WatchAccount> { it.rank ?: Int.MAX_VALUE }.then(byName))
        val used = accounts.filter { it.favorite != true && it.rank != null }
            .sortedWith(compareBy<WatchAccount> { it.rank }.then(byName))
        return (favorites + used).take(LIMIT)
    }

    /** True for a most used code that is not a favorite: it carries the flame. A favorite carries the star instead. */
    fun mostUsed(account: WatchAccount): Boolean = account.favorite != true && account.rank != null
}

/** Building, fitting and reading [WatchMark]s. */
object WatchMarks {
    /** A longer glyph is left out (the code shows its letter): about one built-in glyph in ten. */
    const val MAX_PATH = 3_000
    private val pathData = Regex("[0-9MmLlHhVvCcSsQqTtAaZzEe ,.+\\-]+")
    private val gson = Gson()

    /** The glyph mark for a built-in icon, or null when the path is too long or not plain path data. */
    fun glyph(d: String, rgb: Int): WatchMark? = WatchMark(d.trim(), rgb).takeIf(::isGlyph)

    fun isGlyph(mark: WatchMark): Boolean {
        val d = mark.d ?: return false
        val rgb = mark.rgb ?: return false
        return mark.same == null && d.length in 1..MAX_PATH && pathData.matches(d) && rgb in 0..0xFFFFFF
    }

    /**
     * [snapshot] with as many logos as fit under [limit] bytes of JSON, the codes in "Your codes" first, then by name.
     * A glyph already sent for an earlier code is sent as a pointer ([WatchMark.same]). Codes that don't fit, and
     * marks that are not glyphs, go without, so a large vault still gets every code, as before.
     */
    fun fit(snapshot: WatchSnapshot, limit: Int = WatchSync.MAX_SNAPSHOT_BYTES): WatchSnapshot {
        val bare = snapshot.copy(accounts = snapshot.accounts.map { it.copy(mark = null) })
        val wanted = snapshot.accounts.filter { it.mark?.let(::isGlyph) == true }
        if (wanted.isEmpty()) return bare
        var size = gson.toJson(bare).toByteArray(Charsets.UTF_8).size
        if (size > limit) return bare
        val yours = WatchYourCodes.pick(snapshot.accounts).map { it.id }.toSet()
        val order = wanted.sortedWith(compareBy<WatchAccount> { it.id !in yours }
            .thenBy { it.name.lowercase() }.thenBy { it.account.lowercase() }.thenBy { it.id })
        val sentBy = HashMap<Pair<String, Int>, String>()
        val placed = HashMap<String, WatchMark>()
        for (account in order) {
            val mark = account.mark ?: continue
            val glyph = mark.d!! to mark.rgb!!
            val send = sentBy[glyph]?.let { WatchMark(same = it) } ?: mark
            val cost = gson.toJson(account.copy(mark = send)).toByteArray(Charsets.UTF_8).size -
                gson.toJson(account.copy(mark = null)).toByteArray(Charsets.UTF_8).size
            if (size + cost > limit) continue
            size += cost
            placed[account.id] = send
            if (send.same == null) sentBy[glyph] = account.id
        }
        val fitted = bare.copy(accounts = bare.accounts.map { it.copy(mark = placed[it.id]) })
        return if (gson.toJson(fitted).toByteArray(Charsets.UTF_8).size <= limit) fitted else bare
    }

    /** Watch side: each account's glyph, with pointers followed. Accounts without a usable glyph are left out. */
    fun resolve(accounts: List<WatchAccount>): Map<String, WatchMark> {
        val glyphs = accounts.mapNotNull { account -> account.mark?.takeIf(::isGlyph)?.let { account.id to it } }.toMap()
        return accounts.mapNotNull { account ->
            val mark = account.mark ?: return@mapNotNull null
            (if (mark.same != null) glyphs[mark.same] else mark.takeIf(::isGlyph))?.let { account.id to it }
        }.toMap()
    }

    /** The letter tile's color: the same index as the phone's avatar and the Windows `hashIndex(title, 6)`. */
    fun tintIndex(title: String): Int {
        var hash = 0
        title.lowercase().forEach { hash = hash * 31 + it.code }
        return (abs(hash.toLong()) % 6).toInt()
    }

    /** The letter tile's letter: the first letter of the first word, ignoring a leading scheme, as on the phone. */
    fun monogram(title: String): String {
        val words = title.trim().replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")
            .split(Regex("[\\s._@-]+")).filter { it.isNotEmpty() }
        val first = words.firstOrNull() ?: return "?"
        return String(Character.toChars(first.codePointAt(0))).uppercase()
    }

    private fun channel(v: Int): Double {
        val c = v / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    /** WCAG relative luminance of 0xRRGGBB. */
    fun luminance(rgb: Int): Double =
        0.2126 * channel((rgb shr 16) and 0xFF) + 0.7152 * channel((rgb shr 8) and 0xFF) + 0.0722 * channel(rgb and 0xFF)

    /** White glyph on dark brand colors, near-black on light ones (the phone's rule). */
    fun glyphIsWhite(rgb: Int): Boolean = luminance(rgb) < 0.4

    /** The watch is always dark: a near-black tile gets a faint outline so it doesn't vanish into the card. */
    fun needsOutline(rgb: Int): Boolean = luminance(rgb) < 0.02
}
