package com.privatevault.app.security

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import org.junit.Assert.*
import org.junit.Test

class CodeAppLinksTest {
    @Test fun matchesExactPackagesAndKeepsMultipleAccounts() {
        val first = VaultEntry(type = EntryType.AUTHENTICATOR, title = "Personal", linkedApps = "com.example.bank\ncom.example.other")
        val second = first.copy(id = "second", title = "Work", linkedApps = "com.example.bank")
        val unrelated = first.copy(id = "third", linkedApps = "com.example.bank.fake")
        assertEquals(listOf(first, second), matchingCodeEntries(listOf(first, second, unrelated), "com.example.bank"))
        assertTrue(matchingCodeEntries(listOf(first), null).isEmpty())
        assertTrue(matchingCodeEntries(listOf(first), "com.android.chrome").isEmpty())
    }

    @Test fun linkedCodesComeFirstAndEachCodeShowsOnce() {
        val appCode = VaultEntry(id = "app-code", type = EntryType.AUTHENTICATOR, title = "Bank app", linkedApps = "com.example.bank")
        val bankCode = VaultEntry(id = "bank-code", type = EntryType.AUTHENTICATOR, title = "Bank", linkedApps = "com.example.bank")
        val mailCode = VaultEntry(id = "mail-code", type = EntryType.AUTHENTICATOR, title = "Mail")
        val other = VaultEntry(id = "other-code", type = EntryType.AUTHENTICATOR, title = "Other")
        val bankLogin = VaultEntry(id = "bank-login", type = EntryType.PASSWORD, title = "Bank", linkedApps = "com.example.bank",
            linkedAuthenticatorId = "bank-code")
        val mailLogin = VaultEntry(id = "mail-login", type = EntryType.PASSWORD, title = "Mail", tertiaryValue = "https://mail.example",
            linkedAuthenticatorId = "mail-code")
        val missing = VaultEntry(id = "gone-login", type = EntryType.PASSWORD, title = "Gone", linkedApps = "com.example.bank",
            linkedAuthenticatorId = "deleted-code")
        val all = listOf(appCode, bankCode, mailCode, other, bankLogin, mailLogin, missing)
        // A login's code before an app's own codes; bankCode, linked both ways, shows once.
        assertEquals(listOf(bankCode, appCode), suggestedCodeEntries(all, "com.example.bank", null))
        // The website login just filled leads, even with no app known.
        assertEquals(listOf(mailCode, bankCode, appCode), suggestedCodeEntries(all, "com.example.bank", "mail-login"))
        assertEquals(listOf(mailCode), suggestedCodeEntries(all, null, "mail-login"))
        assertTrue(suggestedCodeEntries(all, null, null).isEmpty())
        assertTrue(suggestedCodeEntries(all, null, "gone-login").isEmpty())
    }

    @Test fun emptyAndDuplicateLinksAreHandled() {
        assertEquals(emptySet<String>(), linkedAppPackages(""))
        assertEquals(setOf("com.example.bank"), linkedAppPackages("com.example.bank\n\ncom.example.bank"))
    }
}
