package com.privatevault.app.security

/**
 * Where a time-based code is in its period, for the phone's code tiles. Like Nuvori for Windows, a tile shows the
 * next code during the current code's last [NEXT_CODE_SECONDS] seconds, so a slow paste can use the next one.
 * Pure, so plain JVM tests run it.
 */
internal object CodeWindow {
    const val NEXT_CODE_SECONDS = 5L

    /** Milliseconds until the code changes, from [periodSeconds] down to 1. */
    fun remainingMs(nowMs: Long, periodSeconds: Int): Long {
        val periodMs = periodSeconds.coerceAtLeast(1) * 1000L
        return periodMs - Math.floorMod(nowMs, periodMs)
    }

    /** Whole seconds left as a countdown shows them: 30 right after a change, 1 in the last second. */
    fun secondsLeft(remainingMs: Long): Long = (remainingMs + 999) / 1000

    /** The time step the code at [nowMs] belongs to. */
    fun step(nowMs: Long, periodSeconds: Int): Long = Math.floorDiv(Math.floorDiv(nowMs, 1000L), periodSeconds.coerceAtLeast(1).toLong())

    /** The first second of [step], for computing that step's code. */
    fun stepStartSeconds(step: Long, periodSeconds: Int): Long = step * periodSeconds.coerceAtLeast(1)

    /** True in the last [NEXT_CODE_SECONDS] seconds, when the tile shows the next code too. */
    fun showsNext(secondsLeft: Long): Boolean = secondsLeft in 1..NEXT_CODE_SECONDS
}
