package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Test

/** Nuvori's own password import reads the logins CSV back. */
class PlainExportRoundTripTest {
    @Test fun theLoginsComeBackExactly() {
        val logins = listOf(
            ExportedLogin("Bank, \"main\"", "https://bank.example/login", username = "me@example.com",
                password = "p,a\"s\ns", notes = "line one\nline two, \"quoted\""),
            ExportedLogin("Forum", "forum.example", username = "@me", password = "=SUM(1)", notes = "- first\n- second"),
            ExportedLogin("Ünïcode 名前", "https://例え.example", username = "user", password = "pässwörd ", notes = ""),
        )
        val csv = StringBuilder().also { writeLoginsCsv(logins, includeCodes = true, it) }.toString()
        val back = readBrowserPasswords(csv.reader())
        assertEquals(logins.map { listOf(it.title, it.website, it.username, it.password, it.notes) },
            back.map { listOf(it.title, it.tertiaryValue, it.primaryValue, it.secondaryValue, it.notes) })
    }
}
