package com.privatevault.app.cards

/*
 * The stacked wallet's geometry: each group of cards is a stack of real faces, like a wallet held in the hand, and one
 * toggle spreads every stack out into the calm gallery. Each card has its own fraction, 0 while stacked and 1 when
 * spread, and everything here is worked out from those fractions and the measured sizes, in pixels. Plain Kotlin, so
 * the layout is tested without a phone; the Compose layer only measures, reads the fractions and places.
 */

/** The smallest band (the visible top slice of a card behind another), in dp: a 48 dp touch target and some air. */
internal const val STACK_BAND_MIN_DP = 52f

/** A band shows at least this share of the card's height. */
internal const val STACK_BAND_SHARE = .25f

/** Each card further back narrows by this much, so the stack reads as cards seen from slightly above. */
internal const val STACK_DEPTH_STEP = .012f
internal const val STACK_DEPTH_MIN_SCALE = .95f

/** Deal-out stagger: each card starts this much after the one before it, and the whole stagger stays within the cap. */
internal const val STACK_STAGGER_MS = 24L
internal const val STACK_STAGGER_CAP_MS = 160L

/** What exists only when spread (captions under cards behind, hand-offs) fades in over the last 40% of a card's glide. */
internal const val SPREAD_ONLY_FROM = .6f

/** The band label (network logo and last four digits) shows only near the stacked end, over the first 40%. */
internal const val STACK_ONLY_UNTIL = .4f

/** The band: at least [minBand], at least a quarter of the card, and always room for the face's title line. */
internal fun stackBand(cardHeight: Float, titleBand: Float, minBand: Float): Float =
    maxOf(minBand, cardHeight * STACK_BAND_SHARE, titleBand)

/** Card [index] of [count] narrows a little for each card in front of it, never below 95%. The front card is whole. */
internal fun stackScale(index: Int, count: Int): Float =
    (1f - STACK_DEPTH_STEP * (count - 1 - index)).coerceAtLeast(STACK_DEPTH_MIN_SCALE)

/** The time between two cards' starts: 24 ms, less in a big stack so the whole stagger stays within 160 ms. */
internal fun staggerStepMillis(count: Int): Long =
    if (count <= 1) 0L else minOf(STACK_STAGGER_MS, STACK_STAGGER_CAP_MS / (count - 1))

/**
 * How long card [index] waits before it moves. Spreading, the front card leads and each card behind follows it;
 * gathering runs in reverse, from the back card. Either way a card never starts before the one in front of it would
 * overtake it, so no card passes another on screen.
 */
internal fun staggerDelayMillis(index: Int, count: Int, spreading: Boolean): Long {
    if (count <= 1) return 0L
    val order = if (spreading) count - 1 - index else index
    return order * staggerStepMillis(count)
}

/** Opacity of what only the spread layout shows: clear until 60% of the glide, then fades in. */
internal fun spreadOnlyAlpha(fraction: Float): Float = ((fraction - SPREAD_ONLY_FROM) / (1f - SPREAD_ONLY_FROM)).coerceIn(0f, 1f)

/** Opacity of what only the stacked layout shows: fades out over the first 40% of the glide. */
internal fun stackOnlyAlpha(fraction: Float): Float = (1f - fraction / STACK_ONLY_UNTIL).coerceIn(0f, 1f)

/** How much of the room for spread-only parts is open: it grows over the first 60%, before they fade in. */
internal fun spreadRoom(fraction: Float): Float = (fraction / SPREAD_ONLY_FROM).coerceIn(0f, 1f)

/** The right side of a band for a card behind another: "•• 4242", or nothing without a number. Never more than four digits. */
internal fun bandDigits(number: String): String {
    val last = number.filter(Char::isDigit).takeLast(4)
    return if (last.isEmpty()) "" else "•• $last"
}

/** One card's width: a single centred column up to [maxSingle], or [columns] equal columns with [gap] between them. */
internal fun walletCellWidth(width: Float, columns: Int, gap: Float, maxSingle: Float): Float =
    if (columns <= 1) minOf(width, maxSingle) else ((width - gap * (columns - 1)) / columns).coerceAtLeast(0f)

/**
 * One group laid out at the cards' current [fractions]. Stacked, card i's top sits i bands down in one centred column,
 * narrowed by depth; spread, the cards sit in today's gallery: one column, or rows of [columns] with [columnGap]
 * between cells and [rowGap] under each row. Each card's cell is its face, then [captions] (shown in both states by
 * the front card), then [extras] (hand-offs, shown only when spread).
 */
internal class WalletStackLayout(
    width: Float,
    private val cell: Float,
    columns: Int,
    columnGap: Float,
    private val rowGap: Float,
    val band: Float,
    private val faces: FloatArray,
    private val captions: FloatArray,
    private val extras: FloatArray,
    fractions: FloatArray,
) {
    val count = faces.size
    private val fraction = FloatArray(count) { fractions[it].coerceIn(0f, 1f) }
    private val stackX = (width - cell) / 2f
    private val spreadX = FloatArray(count)
    private val spreadY = FloatArray(count)

    /** The group's height spread out, with the gap under the last row. */
    val spreadHeight: Float

    /** The group's height stacked, with the same gap under it. */
    val stackHeight: Float

    init {
        require(captions.size == count && extras.size == count && fractions.size == count) { "one size per card" }
        val perRow = columns.coerceAtLeast(1)
        var top = 0f
        var first = 0
        while (first < count) {
            val end = minOf(count, first + perRow)
            var tallest = 0f
            for (i in first until end) {
                spreadX[i] = if (perRow == 1) stackX else (i - first) * (cell + columnGap)
                spreadY[i] = top
                tallest = maxOf(tallest, faces[i] + captions[i] + extras[i])
            }
            top += tallest + rowGap
            first = end
        }
        spreadHeight = top
        stackHeight = if (count == 0) 0f else (count - 1) * band + faces[count - 1] + captions[count - 1] + rowGap
    }

    fun fraction(index: Int): Float = fraction[index]

    fun x(index: Int): Float = lerp(stackX, spreadX[index], fraction[index])

    fun y(index: Int): Float = lerp(index * band, spreadY[index], fraction[index])

    fun scale(index: Int): Float = lerp(stackScale(index, count), 1f, fraction[index])

    /** The caption follows the face's visible bottom edge. */
    fun captionTop(index: Int): Float = y(index) + faces[index] * scale(index)

    fun extraTop(index: Int): Float = captionTop(index) + captions[index] * scale(index)

    /** The front card's caption shows in both states; the others' only as they spread. */
    fun captionAlpha(index: Int): Float = if (index == count - 1) 1f else spreadOnlyAlpha(fraction[index])

    fun extraAlpha(index: Int): Float = spreadOnlyAlpha(fraction[index])

    /** Tall enough for every visible part, growing and shrinking with the cards so nothing below jumps. */
    fun height(): Float {
        if (count == 0) return 0f
        var bottom = 0f
        for (i in 0 until count) {
            val room = spreadRoom(fraction[i])
            val under = if (i == count - 1) captions[i] + extras[i] * room else (captions[i] + extras[i]) * room
            bottom = maxOf(bottom, y(i) + faces[i] + under)
        }
        return bottom + rowGap
    }

    private fun lerp(from: Float, to: Float, at: Float): Float = from + (to - from) * at
}
