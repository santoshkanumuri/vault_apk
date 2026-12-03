package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Test

class PasswordStrengthTest {
    /** Scores from Nuvori for Windows src/lib/strength.ts (passwordStrength(...).score), run on the same inputs. */
    private val windowsScores = listOf(
        "" to 0, "a" to 0, "123456" to 0, "password" to 0, "Password1" to 0, "qwerty123" to 0, "letmein!" to 0,
        "aaaaaaaa" to 0, "abcdefgh" to 0, "abcdefghijkl" to 1, "Summer2024!!" to 3, "January2025$" to 3,
        "Liverpool1892!" to 4, "Tr0ub4dor&3" to 3, "correct horse battery staple" to 4, "aB3\$xY9!" to 2,
        "hunter2" to 1, "iloveyou" to 0, "monkey12" to 0, "dragon99" to 0, "zzzzzzzzzzzz" to 0, "1234567890" to 0,
        "P@ssw0rd" to 2, "Nuvori2026" to 0, "x7Kp2mQ9vL4w" to 3, "kT8#vQ2!" to 2, "abc123abc123" to 0,
        "Abcdefghij12" to 3, "short1!" to 1, "ThisIsALongerPassphrase" to 4, "ÄÖÜäöü1234" to 2,
        "fjord-crisp-lantern-87" to 4,
    )

    @Test fun scoresMatchTheWindowsEstimator() {
        windowsScores.forEach { (password, score) -> assertEquals("score of \"$password\"", score, passwordStrengthScore(password)) }
    }

    @Test fun everyScoreHasALabel() {
        assertEquals(listOf("Weak", "Fair", "Good", "Strong", "Very strong"), PASSWORD_STRENGTH_LABELS)
        windowsScores.forEach { (password, _) -> PASSWORD_STRENGTH_LABELS[passwordStrengthScore(password)] }
    }
}
