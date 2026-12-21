package com.privatevault.app.autofill

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What a login's avatar in the keyboard chips and the autofill dropdown shows (FILL-2), in the order the app's own
 * lists use (NuvoriAvatar): the site's icon that sync brought from Nuvori for Windows, then the built-in brand icon,
 * then the tinted letter. "Website icons" off means the letter. Pure, so the JVM tests run it; [LoginAvatarIcons]
 * draws it.
 *
 * Only unlocked suggestions get an avatar. The locked "Unlock to fill" chip and the account picker row keep the
 * Nuvori mark: they hold no vault data.
 */
internal object LoginAvatarRules {
    enum class Source { SYNCED, BUILT_IN, LETTER }

    fun source(websiteIcons: Boolean, synced: Boolean, builtIn: Boolean): Source = when {
        !websiteIcons -> Source.LETTER
        synced -> Source.SYNCED
        builtIn -> Source.BUILT_IN
        else -> Source.LETTER
    }

    /** Largest PNG of one logo. A logo that compresses worse (a photo-like icon) shows the letter instead. */
    const val MAX_LOGO_BYTES = 12 * 1024

    /**
     * Logos of one strip together. The fill answer crosses to the system in one Binder call (about 1 MB for the whole
     * transaction), and each avatar rides in the dropdown row and the keyboard chip of both fields, so a strip keeps its
     * logos small; past this, rows show their letters.
     */
    const val MAX_STRIP_BYTES = 64 * 1024

    /** Whether a drawn logo of [bytes] fits after [used] bytes of earlier logos in the strip. Letters always fit. */
    fun logoFits(bytes: Int, used: Int): Boolean = bytes in 1..MAX_LOGO_BYTES && used + bytes <= MAX_STRIP_BYTES

    /** The avatar's side in pixels: 32dp, as in the row's layout, at most 96 px so the fill answer stays small. */
    fun sidePx(density: Float): Int = (32 * density.coerceAtLeast(1f)).roundToInt().coerceIn(32, 96)

    /** The same index as Windows `hashIndex(title.toLocaleLowerCase(), 6)` and NuvoriDesign's `avatarTintIndex`. */
    fun tintIndex(title: String): Int {
        var hash = 0
        title.lowercase().forEach { hash = hash * 31 + it.code }
        return (abs(hash.toLong()) % 6).toInt()
    }

    /** First letter of the first word, ignoring a leading scheme: NuvoriDesign's `monogram`. */
    fun monogram(title: String): String {
        val words = title.trim().replace(Regex("^https?://", RegexOption.IGNORE_CASE), "")
            .split(Regex("[\\s._@-]+")).filter { it.isNotEmpty() }
        val first = words.firstOrNull() ?: return "?"
        return String(Character.toChars(first.codePointAt(0))).uppercase()
    }

    /** Container and letter colors (ARGB) of tint [index]: NuvoriDesign's tints, light or dark like the dropdown. */
    fun tint(index: Int, night: Boolean): Pair<Int, Int> {
        val list = if (night) DARK else LIGHT
        return list[((index % list.size) + list.size) % list.size]
    }

    /** The hairline around a site's icon tile (and a very light brand color), as on Windows. */
    fun hairline(night: Boolean): Int = if (night) 0xFF2A332A.toInt() else 0xFFD3DBD0.toInt()

    private val DARK = listOf(
        0xFF173B1B to 0xFFB9F3B9, 0xFF152D43 to 0xFFBFE0FF, 0xFF3A2A00 to 0xFFFFDF99,
        0xFF2E2440 to 0xFFDCCBFF, 0xFF3B1E2C to 0xFFFFC4DD, 0xFF13332F to 0xFFA8EEE0,
    ).map { (container, content) -> container.toInt() to content.toInt() }
    private val LIGHT = listOf(
        0xFFD7F5DB to 0xFF0B3D16, 0xFFDCEBFF to 0xFF0F2F4F, 0xFFFFF0CC to 0xFF4A3000,
        0xFFECE3FF to 0xFF2C1A55, 0xFFFFE1EC to 0xFF4F1530, 0xFFD3F3EC to 0xFF0D3A32,
    ).map { (container, content) -> container.toInt() to content.toInt() }
}
