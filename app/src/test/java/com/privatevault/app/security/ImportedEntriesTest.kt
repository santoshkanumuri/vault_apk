package com.privatevault.app.security

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.LoginImportAction
import com.privatevault.app.data.LoginImportRequest
import com.privatevault.app.data.importedCodeOwners
import com.privatevault.app.data.VaultEntry
import org.junit.Assert.*
import org.junit.Test

class ImportedEntriesTest {
    @Test fun importedAccountsUseOriginAndUsernameAndKeepTheLastCsvRow() {
        val first = VaultEntry(type = EntryType.PASSWORD, title = "First", primaryValue = "user",
            secondaryValue = "old", tertiaryValue = "https://EXAMPLE.com/login")
        val replacement = first.copy(id = "replacement", title = "Second", secondaryValue = "new",
            tertiaryValue = "https://example.com/account")
        assertTrue(sameImportedAccount(first, replacement))
        assertFalse(sameImportedLogin(first, replacement))
        assertEquals(listOf(replacement), deduplicateImportedLogins(listOf(first, replacement)))
    }

    @Test fun readBrowserPasswordsStillGivesTheLoginsAsEntries() {
        val entries = readBrowserPasswords("name,url,username,password,note\nBank,https://bank.example,me,pw,memo\n".reader())
        assertEquals("Bank", entries.single().title)
        assertEquals("https://bank.example", entries.single().tertiaryValue)
        assertEquals("pw", entries.single().secondaryValue)
    }

    @Test fun importedItemsBecomeEntriesWithTheirLinkedWebsitesTagsAndCardFields() {
        val login = ImportedLogin("Mail", "me", "pw", "https://mail.example.com/login",
            linkedOrigins = listOf("https://accounts.example.com", "https://other.example"), notes = "n",
            tags = "Imported: Work", favorite = true)
        val entry = login.toVaultEntry()
        assertEquals(EntryType.PASSWORD, entry.type)
        assertEquals("https://accounts.example.com\nhttps://other.example", entry.autofillOrigins)
        assertEquals("Imported: Work", entry.tags)
        assertTrue(entry.favorite)
        assertEquals("", entry.linkedAuthenticatorId)

        val code = TotpSetup("Example", "me", "jbswy3dpehpk3pxp", "SHA1", 6, 30).toCodeEntry("code-1")
        assertEquals("code-1", code.id)
        assertEquals(EntryType.AUTHENTICATOR, code.type)
        assertEquals("JBSWY3DPEHPK3PXP", code.secondaryValue)
        assertEquals("Example", code.title)

        val card = requireNotNull(importedCard("Visa", "A Person", "4111 1111 1111 1111", "8", "2029", "123", "Visa", "", "", false))
            .toVaultEntry()
        assertEquals(EntryType.CARD, card.type)
        assertEquals("4111111111111111", card.primaryValue)
        assertEquals("A Person", card.secondaryValue)
        assertEquals("08/29", card.tertiaryValue)
        assertEquals("123", card.fourthValue)
        assertEquals("Visa", card.network)
        assertEquals("08/29", card.toSavedCard().expiry)
    }

    @Test fun aSavedLoginThatLinksACodeKeepsItAndAmbiguousLoginsCodesComeLast() {
        val key = "JBSWY3DPEHPK3PXP"
        val code = VaultEntry(id = "c", type = EntryType.AUTHENTICATOR, title = "Mail", primaryValue = "me", secondaryValue = key)
        val linked = VaultEntry(id = "s1", type = EntryType.PASSWORD, title = "Mail", primaryValue = "me", linkedAuthenticatorId = "c")
        val brokenLink = VaultEntry(id = "s2", type = EntryType.PASSWORD, title = "Bank", primaryValue = "me", linkedAuthenticatorId = "gone")
        fun request(id: String, action: LoginImportAction, saved: String? = null) =
            LoginImportRequest(VaultEntry(id = id, type = EntryType.PASSWORD, title = id), action, emptyList(), saved)
        val setup = TotpSetup("A", "b", key, "SHA1", 6, 30)
        val requests = listOf(
            request("ambiguous", LoginImportAction.SKIP_AMBIGUOUS),
            request("new", LoginImportAction.ADD),
            request("linked", LoginImportAction.SKIP_EXACT, "s1"),
            request("broken", LoginImportAction.KEEP_SAVED, "s2"),
            request("no code", LoginImportAction.ADD),
        )
        val codes = mapOf("ambiguous" to setup, "new" to setup, "linked" to setup, "broken" to setup)
        val (owners, ambiguous) = importedCodeOwners(requests, codes, listOf(code, linked, brokenLink))
        assertEquals(listOf("new", "broken"), owners.map { it.incoming.id })
        assertEquals(listOf("ambiguous"), ambiguous.map { it.incoming.id })
    }
}
