package com.privatevault.app.photos

import kotlin.math.min

/**
 * Show it (top-15 #7): a photo full screen and bright, for a desk or a gate. Plain rules, kept apart from the
 * screen so they can be tested on their own.
 */
object ShowRules {
    /** Show puts everything back after this long without a touch. */
    const val IDLE_STOP_MILLIS = 2 * 60 * 1000L

    /** Milliseconds left before the idle stop, never below zero. */
    fun idleLeft(lastTouchMillis: Long, nowMillis: Long): Long =
        (lastTouchMillis + IDLE_STOP_MILLIS - nowMillis).coerceAtLeast(0L)

    /** The order Show pages through: the cover first, then the rest as the item lists them. */
    fun <T> coverFirst(photos: List<T>, isCover: (T) -> Boolean): List<T> = photos.sortedByDescending(isCover)

    /**
     * How much larger a picture drawn to fit a [width] x [height] screen gets when it is turned a quarter turn
     * and fitted again (tap to turn a landscape ticket sideways). 1 when anything is empty.
     */
    fun quarterTurnScale(width: Float, height: Float, imageWidth: Float, imageHeight: Float): Float {
        if (width <= 0f || height <= 0f || imageWidth <= 0f || imageHeight <= 0f) return 1f
        val upright = min(width / imageWidth, height / imageHeight)
        val turned = min(width / imageHeight, height / imageWidth)
        return turned / upright
    }
}
