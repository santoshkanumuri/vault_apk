package com.privatevault.app.security

/**
 * The code a copy puts on the clipboard: the current one, or the next one just before the current one expires
 * ([isNext]), so it still works when it is pasted. Every copy on the phone and the watch uses this rule, and Nuvori
 * for Windows follows the same one. What a screen shows, and a code Nuvori fills, stay the current one.
 */
class CodeToCopy private constructor(val value: String, val isNext: Boolean) {
    override fun toString() = "CodeToCopy(redacted)"

    companion object {
        /** With less than this left, a copy takes the next code. */
        const val NEXT_UNDER_MS = 1_500L

        /** Whether a copy at [nowMs] takes the next code of a [periodSeconds] code. */
        fun takesNext(nowMs: Long, periodSeconds: Int): Boolean {
            val periodMs = periodSeconds * 1000L
            return periodMs - Math.floorMod(nowMs, periodMs) < NEXT_UNDER_MS
        }

        /**
         * The code to copy at [nowMs]. One reading of the clock both picks and makes the code, so it can't change in
         * between. Throws, as [Totp.code] does, when the settings can't make a code.
         */
        fun at(secret: String, algorithm: String, digits: Int, period: Int, nowMs: Long = System.currentTimeMillis()): CodeToCopy {
            Totp.validate(secret, algorithm, digits, period)
            val next = takesNext(nowMs, period)
            val seconds = Math.floorDiv(nowMs, 1000L) + if (next) period else 0
            return CodeToCopy(Totp.code(secret, algorithm, digits, period, seconds), next)
        }
    }
}
