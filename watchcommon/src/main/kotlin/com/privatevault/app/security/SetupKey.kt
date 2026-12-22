package com.privatevault.app.security

/**
 * 2FA setup keys (Base32), by the rules shared with Windows (`authenticator_import.rs`, `totp.rs`, `setupKey.ts`;
 * vectors: `sync-vectors/setup-key-v1.json`, the same file there).
 *
 * A key that is new or changed is checked and saved in one spelling ([toSave]), the only one released phones and
 * watches read. A key that is already saved, or that comes from another device or a backup, is only read ([decode]):
 * refusing it would hold back every later change of the device that sent it.
 */
object SetupKey {
    /** [INCOMPLETE]: the letters are right, but no whole key has this length. [INVALID]: not a setup key. */
    enum class Problem { INVALID, INCOMPLETE }

    private const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

    /** Why [value] can't be saved as a new setup key, or null when it can. */
    fun problem(value: String): Problem? {
        val key = clean(value)
        return when {
            key.isEmpty() || key.length > 1024 || key.any { it !in LETTERS } -> Problem.INVALID
            key.length < 16 || key.length % 8 in listOf(1, 3, 6) -> Problem.INCOMPLETE
            else -> null
        }
    }

    /**
     * The spelling a new setup key is saved in, or null when it can't be: upper case, no spaces, dashes or padding, and
     * the bits after its last whole byte set to zero. The codes stay the same.
     */
    fun toSave(value: String): String? {
        if (problem(value) != null) return null
        val key = clean(value)
        val spare = key.length * 5 % 8
        return key.dropLast(1) + LETTERS[LETTERS.indexOf(key.last()) shr spare shl spare]
    }

    /** What two keys are compared by, so the same key in another spelling is found. Older saved keys may not pass [problem]. */
    fun comparable(value: String): String = toSave(value) ?: clean(value)

    /**
     * The bytes of a saved key, read as Windows reads them: spaces, dashes and padding ignored, any length, bits after
     * the last whole byte dropped. Null when it holds another character or not even one byte.
     */
    fun decode(value: String): ByteArray? {
        val letters = value.filterNot { it == '=' || isSeparator(it) }.map(::upper)
        if (letters.size < 2 || letters.any { it !in LETTERS }) return null
        val bytes = ByteArray(letters.size * 5 / 8)
        var buffer = 0
        var bits = 0
        var next = 0
        letters.forEach { letter ->
            buffer = (buffer shl 5 or LETTERS.indexOf(letter)) and 0xffff
            bits += 5
            if (bits >= 8) {
                bits -= 8
                bytes[next++] = (buffer shr bits).toByte()
            }
        }
        return bytes
    }

    private fun clean(value: String): String =
        String(CharArray(value.length) { upper(value[it]) }).filterNot(::isSeparator).trimEnd('=')

    /** A to Z only: other letters have no place in a key, whatever they become in upper case. */
    private fun upper(char: Char): Char = if (char in 'a'..'z') char - 32 else char

    /** The spaces and dashes sites group a key with. */
    private fun isSeparator(char: Char): Boolean = char == '-' || char == ' ' || char in '\t'..'\r' || char == '\u00A0' ||
        char == '\u1680' || char in '\u2000'..'\u200A' || char in '\u2010'..'\u2015' || char == '\u2028' ||
        char == '\u2029' || char == '\u202F' || char == '\u205F' || char == '\u3000'
}
