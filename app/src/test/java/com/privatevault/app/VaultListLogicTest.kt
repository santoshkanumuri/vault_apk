package com.privatevault.app

import com.privatevault.app.autofill.AutofillProfile
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.search.ListSort
import com.privatevault.app.security.LoginSource
import org.junit.Assert.*
import org.junit.Test

class VaultListLogicTest {
    private val work = VaultGroup(id = "work", name = "Work", folderType = EntryType.PASSWORD)
    private val home = VaultGroup(id = "home", name = "Home stuff", folderType = EntryType.PASSWORD)

    private fun login(title: String, user: String = "", site: String = "", notes: String = "", updatedAt: Long = 0,
        favorite: Boolean = false, origins: String = "", folders: List<VaultGroup> = emptyList()) =
        EntryWithDetails(VaultEntry(id = title, type = EntryType.PASSWORD, title = title, primaryValue = user,
            secondaryValue = "secret-password", tertiaryValue = site, notes = notes, autofillOrigins = origins,
            favorite = favorite, updatedAt = updatedAt), emptyList(), folders)

    private fun titles(items: List<EntryWithDetails>) = items.map { it.entry.title }

    @Test fun listsShowEveryItemOfTheTypeNotOnlyUnfiledOnes() {
        val items = listOf(login("Unfiled", updatedAt = 3), login("Mail", updatedAt = 2, folders = listOf(work)),
            login("Bank", updatedAt = 1, folders = listOf(home)))
        val index = VaultSearchIndex(items)
        assertEquals(listOf("Unfiled", "Mail", "Bank"), titles(typeList(index, null, "", ListSort.RECENT)))
        // A folder is a filter on the same list.
        assertEquals(listOf("Mail"), titles(typeList(index, "work", "", ListSort.RECENT)))
        assertEquals(emptyList<String>(), titles(typeList(index, "missing", "", ListSort.RECENT)))
        assertEquals(mapOf("work" to 1, "home" to 1), folderCounts(items))
    }

    @Test fun titleCountFollowsTheFolderAndTheLoginSource() {
        val app = login("Hulu", site = "android://com.hulu.plus", folders = listOf(work))
        val items = listOf(login("Mail", site = "mail.example.com", folders = listOf(work)), login("Bank", site = "bank.example"), app,
            EntryWithDetails(VaultEntry(id = "note", type = EntryType.NOTE, title = "Note"), emptyList(), listOf(work)))
        assertEquals(3 to 3, typeListCount(items, EntryType.PASSWORD, null, LoginSource.ALL))
        assertEquals(2 to 3, typeListCount(items, EntryType.PASSWORD, "work", LoginSource.ALL))
        assertEquals(2 to 3, typeListCount(items, EntryType.PASSWORD, null, LoginSource.WEBSITES))
        assertEquals(1 to 3, typeListCount(items, EntryType.PASSWORD, "work", LoginSource.APPS))
        assertEquals(1 to 1, typeListCount(items, EntryType.NOTE, "work", LoginSource.ALL))
        // Without an app login the list offers no Websites / Apps choice, so a remembered choice doesn't hide anything.
        val websitesOnly = items - app
        assertFalse(hasAppLogins(EntryType.PASSWORD, websitesOnly))
        assertEquals(2 to 2, typeListCount(websitesOnly, EntryType.PASSWORD, null, LoginSource.APPS))
        assertTrue(hasAppLogins(EntryType.PASSWORD, items))
        assertFalse(hasAppLogins(EntryType.NOTE, items))
    }

    @Test fun amazonJohnFindsTheLoginWithBothWords() {
        val items = listOf(login("Amazon", user = "john@example.com"), login("Amazon", user = "jane@example.com").let {
            it.copy(entry = it.entry.copy(id = "Amazon jane")) }, login("Mail", user = "john@example.com"))
        val index = VaultSearchIndex(items)
        assertEquals(listOf("Amazon"), typeList(index, null, "amazon john", ListSort.NAME).map { it.entry.id })
        assertEquals(listOf("Amazon"), searchVault(index, "john amazon").map { it.entry.id })
    }

    @Test fun searchRanksTitleThenWebsiteThenUsernameThenNotesWhateverTheSort() {
        val items = listOf(
            login("Notes only", notes = "google sign-in", updatedAt = 4),
            login("User only", user = "google.fan@example.com", updatedAt = 3),
            login("Site only", site = "https://www.google.com/accounts", updatedAt = 2),
            login("Google", updatedAt = 1),
            login("Unrelated", updatedAt = 5),
        )
        val index = VaultSearchIndex(items)
        val expected = listOf("Google", "Site only", "User only", "Notes only")
        ListSort.entries.forEach { sort -> assertEquals(sort.name, expected, titles(typeList(index, null, "google", sort))) }
        assertEquals(expected, titles(searchVault(index, "google")))
        // Inside a folder, only that folder's matches.
        val filed = items + login("Google work", folders = listOf(work))
        assertEquals(listOf("Google work"), titles(typeList(VaultSearchIndex(filed), "work", "google", ListSort.NAME)))
    }

    @Test fun equalMatchesFollowTheChosenSort() {
        val items = listOf(login("Mail b", updatedAt = 1), login("Mail a", updatedAt = 2))
        val index = VaultSearchIndex(items)
        assertEquals(listOf("Mail a", "Mail b"), titles(typeList(index, null, "mail", ListSort.NAME)))
        assertEquals(listOf("Mail a", "Mail b"), titles(typeList(index, null, "mail", ListSort.RECENT)))
        assertEquals(listOf("Mail b", "Mail a"), titles(typeList(VaultSearchIndex(listOf(items[0].let {
            it.copy(entry = it.entry.copy(updatedAt = 9)) }, items[1])), null, "mail", ListSort.RECENT)))
    }

    @Test fun mostUsedOrdersByThisPhonesUses() {
        val items = listOf(login("Apps"), login("Bank"), login("Cloud", favorite = true))
        val uses = mapOf("Bank" to 3.0, "Apps" to 1.0)
        assertEquals(listOf("Cloud", "Bank", "Apps"),
            titles(typeList(VaultSearchIndex(items), null, "", ListSort.MOST_USED, uses = { uses[it] ?: 0.0 })))
    }

    @Test fun linkedWebsitesAreSearchedButNotAppOrigins() {
        val item = login("Work SSO", site = "https://portal.example.com",
            origins = "https://login.contoso.com\nandroid:apk-key-hash:abc\nhttps://portal.example.com")
        val index = VaultSearchIndex(listOf(item))
        assertEquals(1, searchVault(index, "contoso").size)
        assertEquals(0, searchVault(index, "android").size)
        assertEquals(0, searchVault(index, "apk").size)
    }

    @Test fun indexHoldsNoSecrets() {
        val folder = VaultGroup(name = "Travel", folderType = EntryType.PASSWORD)
        val loginItem = EntryWithDetails(VaultEntry(type = EntryType.PASSWORD, title = "Mail", primaryValue = "reader@example.com",
            secondaryValue = "secret-password", tertiaryValue = "https://mail.example.com", notes = "Personal account"),
            emptyList(), listOf(folder))
        val texts = searchFields(loginItem).map { it.text }
        assertTrue(texts.contains("travel"))
        assertTrue(texts.contains("reader@example.com"))
        assertTrue(texts.contains("personal account"))
        assertTrue(texts.none { "secret" in it })
        val question = EntryWithDetails(VaultEntry(type = EntryType.QUESTION, title = "Bank",
            primaryValue = "First school?", secondaryValue = "secret-answer"), emptyList(), emptyList())
        assertTrue(searchFields(question).any { it.text == "first school?" })
        assertTrue(searchFields(question).none { "secret" in it.text })
        val card = EntryWithDetails(VaultEntry(type = EntryType.CARD, title = "Trip card",
            primaryValue = "4111111111111234", fourthValue = "765", secondaryValue = "Ada Lovelace"), emptyList(), emptyList())
        val cardTexts = searchFields(card).map { it.text }
        assertTrue(cardTexts.contains("1234"))
        assertTrue(cardTexts.contains("visa"))
        assertTrue(cardTexts.none { "4111" in it || "765" in it })
        val code = EntryWithDetails(VaultEntry(type = EntryType.AUTHENTICATOR, title = "GitHub", primaryValue = "octocat",
            secondaryValue = "JBSWY3DPEHPK3PXP"), emptyList(), emptyList())
        assertTrue(searchFields(code).none { "jbswy" in it.text })
        val profile = EntryWithDetails(VaultEntry(type = EntryType.AUTOFILL, title = "Me",
            primaryValue = AutofillProfile(name = "Ada", email = "ada@example.com", city = "London", address1 = "1 Secret Lane").encode()),
            emptyList(), emptyList())
        val profileTexts = searchFields(profile).map { it.text }
        assertTrue(profileTexts.containsAll(listOf("ada", "ada@example.com", "london")))
        assertTrue(profileTexts.none { "lane" in it })
    }

    @Test fun foldersMatchEveryWordOfTheirNameOrNotes() {
        val folder = VaultGroup(name = "Work accounts", notes = "Café team", folderType = EntryType.PASSWORD)
        assertTrue(folderMatches(folder, "work"))
        assertTrue(folderMatches(folder, "accounts work"))
        assertTrue(folderMatches(folder, "cafe"))
        assertFalse(folderMatches(folder, "work home"))
        assertFalse(folderMatches(folder, "  "))
    }
}
