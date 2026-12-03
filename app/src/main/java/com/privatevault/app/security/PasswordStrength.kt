package com.privatevault.app.security

import java.util.Locale

/*
 * The rough, offline strength estimate that both apps share: ported from Nuvori for Windows src/lib/strength.ts so
 * the master-password hint and Password health say the same thing on both. Change it only together with that file.
 */

/** The labels for [passwordStrengthScore], weakest first. */
internal val PASSWORD_STRENGTH_LABELS = listOf("Weak", "Fair", "Good", "Strong", "Very strong")

/**
 * 0 (weak) to 4 (very strong). It counts character types and length, and takes points off for a few common words,
 * a character repeated three times and letters only or digits only. It only advises; it never blocks.
 */
internal fun passwordStrengthScore(password: String): Int {
    if (password.isEmpty()) return 0
    val lower = password.lowercase(Locale.ROOT)
    var pool = 0
    if (password.any { it in 'a'..'z' }) pool += 26
    if (password.any { it in 'A'..'Z' }) pool += 26
    if (password.any { it in '0'..'9' }) pool += 10
    if (password.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' }) pool += 33
    val unique = password.toSet().size.toDouble()
    var bits = kotlin.math.log2(maxOf(pool, 1).toDouble()) * password.length *
        minOf(1.0, unique / maxOf(4.0, password.length * 0.6))
    if (COMMON_PASSWORD_PARTS.any { lower.contains(it) }) bits -= 25
    if (REPEATED_CHARACTER.containsMatchIn(password)) bits -= 10
    if (ONE_CHARACTER_TYPE.matches(password)) bits -= 8
    return when { bits < 35 -> 0; bits < 50 -> 1; bits < 65 -> 2; bits < 85 -> 3; else -> 4 }
}

private val COMMON_PASSWORD_PARTS = listOf("password", "123456", "qwerty", "letmein", "welcome", "admin", "iloveyou",
    "monkey", "dragon", "abc123", "nuvori")
private val REPEATED_CHARACTER = Regex("(.)\\1{2,}")
private val ONE_CHARACTER_TYPE = Regex("^(?:[a-zA-Z]+|\\d+)$")
