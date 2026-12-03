package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nuvori's own password import reads the logins CSV back. */
class PlainExportRoundTripTest {
    private val key = "JBSWY3DPEHPK3PXP"

    private fun roundTrip(logins: List<ExportedLogin>, includeCodes: Boolean) =
        readBrowserPasswords(StringBuilder().also { writeLoginsCsv(logins, includeCodes, it) }.toString().reader())

    @Test fun theLoginsComeBackExactly() {
        val logins = listOf(
            ExportedLogin("Bank, \"main\"", "https://bank.example/login", username = "me@example.com",
                password = "p,a\"s\ns", notes = "line one\nline two, \"quoted\""),
            ExportedLogin("Forum", "forum.example", username = "@me", password = "=SUM(1)", notes = "- first\n- second"),
            ExportedLogin("Ünïcode 名前", "https://例え.example", username = "user", password = "pässwörd ", notes = ""),
        )
        val back = roundTrip(logins, includeCodes = true).logins
        assertEquals(logins.map { listOf(it.title, it.website, it.username, it.password, it.notes) },
            back.map { listOf(it.title, it.website, it.username, it.password, it.notes) })
    }

    @Test fun linkedWebsitesTheCodeTheFavoriteAndTheFolderComeBack() {
        val code = TotpSetup("Mail", "me@example.com", key, "SHA256", 8, 60)
        val login = ExportedLogin("Mail", "https://mail.example/login",
            linkedWebsites = listOf("https://accounts.example", "https://login.example"), username = "me@example.com",
            password = "secret", notes = "personal", favorite = true, folders = listOf("Money", "Family"),
            tags = "finance, home", code = code)

        val back = roundTrip(listOf(login), includeCodes = true).logins.single()
        assertEquals("https://mail.example/login", back.website)
        assertEquals(listOf("https://accounts.example", "https://login.example"), back.linkedOrigins)
        assertTrue(back.favorite)
        assertEquals("Imported: Money", back.tags)
        assertEquals("personal\n\nOther folders: Family\nTags: finance, home", back.notes)
        val read = requireNotNull(back.code)
        assertEquals(listOf("Mail", "me@example.com", key, "SHA256", 8, 60),
            listOf(read.issuer, read.account, read.secret, read.algorithm, read.digits, read.period))

        assertNull(roundTrip(listOf(login), includeCodes = false).logins.single().code)
    }
}
