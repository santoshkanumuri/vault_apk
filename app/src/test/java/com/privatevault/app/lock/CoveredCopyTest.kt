package com.privatevault.app.lock

import com.privatevault.app.data.CardKind
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.data.VaultPhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a locked item looks like to every list, search and menu: nothing it holds, whatever field that is in. */
class CoveredCopyTest {
    private val may = setOf("id", "type", "title", "network", "color", "tags", "favorite", "lastOpenedAt", "sortOrder", "createdAt", "updatedAt")

    private fun full(type: EntryType) = VaultEntry(id = "id-$type", type = type, title = "Name", primaryValue = "SECRET", secondaryValue = "SECRET",
        tertiaryValue = "SECRET", fourthValue = "SECRET", cardKind = CardKind.DEBIT, network = LockRules.MARK, totpAlgorithm = "SECRET",
        totpDigits = 7, totpPeriod = 77, linkedApps = "SECRET", autofillSignatures = "SECRET", autofillOrigins = "SECRET",
        linkedAuthenticatorId = "SECRET", notes = "SECRET", color = 5, tags = "tag", favorite = true, lastOpenedAt = 1, sortOrder = 2,
        createdAt = 3, updatedAt = 4)

    private fun item(entry: VaultEntry) = EntryWithDetails(entry, listOf(VaultPhoto("p", entry.id, "file")), listOf(VaultGroup("g", "Group")))

    @Test fun noFieldOfALockedItemSurvivesButItsNameAndPlace() {
        val empty = VaultEntry(id = "x", type = EntryType.NOTE, title = "")
        val fields = VaultEntry::class.java.declaredFields.filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }.onEach { it.isAccessible = true }
        // A field added to items later must be looked at here: it stays out of covered copies by itself.
        assertTrue(fields.map { it.name }.containsAll(may))
        LockRules.TYPES.map(EntryType::valueOf).forEach { type ->
            listOf(LockState.ON, LockState.UNKNOWN).forEach { state ->
                val covered = coverLocked(listOf(item(full(type))), state).single()
                assertTrue(covered.photos.isEmpty())
                assertEquals(1, covered.groups.size)
                assertTrue(covered.entry.isCovered)
                assertFalse("SECRET" in covered.toString())
                fields.filter { it.name !in may }.forEach { assertEquals(it.name, it.get(empty), it.get(covered.entry)) }
                assertEquals(listOf("id-$type", "Name", "tag", true, 1L, 2L, 3L, 4L), covered.entry.let {
                    listOf(it.id, it.title, it.tags, it.favorite, it.lastOpenedAt, it.sortOrder, it.createdAt, it.updatedAt) })
            }
        }
    }

    @Test fun onlyMarkedItemsOfTheThreeKindsAreCoveredAndOnlyWhileItIsntOff() {
        EntryType.entries.forEach { type ->
            val lockable = type.name in LockRules.TYPES
            assertEquals(lockable, coverLocked(listOf(item(full(type))), LockState.ON).single().entry.isCovered)
            assertEquals("SECRET", coverLocked(listOf(item(full(type))), LockState.OFF).single().entry.notes)
            assertEquals("SECRET", coverLocked(listOf(item(full(type).copy(network = ""))), LockState.ON).single().entry.notes)
        }
        // A "covered" item from elsewhere is an ordinary one here, not one that can't be saved.
        assertEquals("", coverLocked(listOf(item(full(EntryType.PIN).copy(network = LockRules.COVERED))), LockState.ON).single().entry.network)
    }

    @Test fun withoutTheCodeOnlyFavoriteAndTagsMayDiffer() {
        val stored = full(EntryType.NOTE)
        assertTrue(onlyOpenFieldsDiffer(stored, stored.copy(favorite = false, tags = "other", updatedAt = 99, lastOpenedAt = 9)))
        listOf(stored.copy(title = "x"), stored.copy(primaryValue = "x"), stored.copy(secondaryValue = "x"), stored.copy(tertiaryValue = "x"),
            stored.copy(fourthValue = "x"), stored.copy(notes = "x"), stored.copy(type = EntryType.QUESTION), stored.copy(color = 9),
            coveredCopy(stored)).forEach { assertFalse(onlyOpenFieldsDiffer(stored, it)) }
    }

    /** Review finding A6: a "covered" mark that another device or a backup sends must not make an item that can't be saved. */
    @Test fun aCoveredMarkFromElsewhereIsReadAsNone() {
        LockRules.TYPES.map(EntryType::valueOf).forEach { type ->
            val stored = full(type).copy(totpAlgorithm = "SHA1", totpDigits = 6, totpPeriod = 30)
            fun read(network: String) = with(com.privatevault.app.sync.SyncEntryCodec) {
                parseEntry(stored.copy(network = network).toTrashJson(), stored.id)
            }
            assertEquals("", read(LockRules.COVERED).network)
            assertEquals("SECRET", read(LockRules.COVERED).notes)
            assertEquals(LockRules.MARK, read(LockRules.MARK).network)
        }
    }

    @Test fun aNoteCalledByItsTextIsCoveredByName() {
        val note = full(EntryType.NOTE).copy(title = "Wifi is swordfish", notes = "\nWifi is swordfish\nmore")
        assertEquals("Note", coverLocked(listOf(item(note)), LockState.ON).single().entry.title)
        assertEquals("Wifi is swordfish", coverLocked(listOf(item(note)), LockState.OFF).single().entry.title)
    }
}
