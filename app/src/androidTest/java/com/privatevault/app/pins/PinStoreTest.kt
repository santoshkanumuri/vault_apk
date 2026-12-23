package com.privatevault.app.pins

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.data.SyncVaultStateEntity
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultSettings
import com.privatevault.app.sync.AndroidDeviceIdentityStore
import com.privatevault.app.sync.LocalEntryChangeWriter
import com.privatevault.app.sync.MemberStatus
import com.privatevault.app.sync.SyncEntryCodec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

/** PINs in a real database: what the screens' queries read, and what replacing, deleting and moving links leaves. */
class PinStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val database = Room.inMemoryDatabaseBuilder(context, VaultDatabase::class.java).build()
    private val dao = database.dao()
    private val identity = AndroidDeviceIdentityStore(context)
    private val key = ByteArray(32) { 9 }
    private val store by lazy { PinStore(database, identity, key) }

    @Before fun openVault() = runBlocking {
        identity.clear()
        val device = identity.getOrCreate()
        fun secret(fill: Int) = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { fill.toByte() })
        dao.saveSettings(VaultSettings(vaultId = "vault"))
        database.syncDao().saveVaultState(SyncVaultStateEntity(vaultId = "vault", contentKey = secret(3), transportSecret = secret(4)))
        database.syncDao().upsertMembership(SyncMembershipEntity("vault", device.deviceId, "Phone", device.publicKeyBase64Url,
            MemberStatus.ACTIVE.name, device.deviceId, 1L, 1))
        val writer = LocalEntryChangeWriter(database, identity)
        writer.save(VaultEntry(id = "card", type = EntryType.CARD, title = "Visa"), emptySet(), key)
        writer.save(VaultEntry(id = "pin", type = EntryType.PIN, title = "Visa PIN", secondaryValue = "4821", tertiaryValue = "card"), emptySet(), key)
    }

    @After fun close() { database.close(); identity.clear() }

    @Test fun theScreensQueriesLeavePinsOut() = runBlocking {
        assertEquals(listOf("card"), dao.screenEntries().map { it.entry.id })
        assertEquals(listOf(Triple("pin", "Visa PIN", "card")), dao.pinItems().map { Triple(it.id, it.title, it.linkedId) })
        val picked = dao.quickCopyEntries() + dao.loginAndCodeEntries() + dao.authenticatorEntries() + dao.autofillProfileEntries() + dao.cardEntries()
        assertFalse(picked.any { it.type == EntryType.PIN })
        // A backup and sync hold it.
        assertTrue(dao.backupSnapshot().entries.any { it.id == "pin" && it.secondaryValue == "4821" })
    }

    @Test fun aReplacedPinIsKeptHereAsTheOldOne() = runBlocking {
        store.update("pin", "Visa PIN", "card", null)
        store.update("pin", "Visa ATM PIN", "card", null)
        assertTrue("nothing replaced yet", dao.trash().isEmpty())
        assertEquals("4821", dao.entryRow("pin")?.secondaryValue)
        store.update("pin", "Visa ATM PIN", "card", "9075")
        assertEquals("9075", dao.entryRow("pin")?.secondaryValue)
        val old = dao.trash().single()
        assertEquals("Visa ATM PIN (old)" to EntryType.PIN, old.title to old.type)
        assertEquals("4821" to "card", SyncEntryCodec.parseTrash(old.entryJson).let { it.secondaryValue to it.tertiaryValue })
        // It isn't the saved PIN's own copy: that one is still here.
        assertFalse(old.entryId == "pin")
    }

    @Test fun aLongNameFromAnotherDeviceStaysAndANewOneIsRefused() = runBlocking {
        val long = "a".repeat(126)
        LocalEntryChangeWriter(database, identity).save(requireNotNull(dao.entryRow("pin")).copy(title = long), emptySet(), key)
        store.update("pin", long, "", "9075")
        assertEquals("9075" to "", requireNotNull(dao.entryRow("pin")).let { it.secondaryValue to it.tertiaryValue })
        assertEquals("a".repeat(114) + " (old)", dao.trash().single().title)
        assertTrue(runCatching { store.update("pin", long + "b", "", null) }.isFailure)
        assertEquals(long, dao.entryRow("pin")?.title)
    }

    @Test fun linksMoveWithTheirCardInTheListAndInRecentlyDeleted() = runBlocking {
        store.update("pin", "Visa PIN", "card", "9075")
        store.moveLinks("card", "card-again")
        assertEquals("card-again", dao.entryRow("pin")?.tertiaryValue)
        assertEquals("card-again", SyncEntryCodec.parseTrash(dao.trash().single().entryJson).tertiaryValue)
        // Two saves and the move, each a signed change of its own.
        assertEquals(3, database.syncDao().operations().count { it.entityId == "pin" })
        store.moveLinks("", "card")
        assertEquals("card-again", dao.entryRow("pin")?.tertiaryValue)
    }

    @Test fun aDeletedCardLeavesItsPin() = runBlocking {
        val card = requireNotNull(dao.entryRow("card"))
        LocalEntryChangeWriter(database, identity).delete(card, key)
        assertEquals(listOf("card"), dao.pinItems().map { it.linkedId })
        store.delete("pin")
        assertTrue(dao.pinItems().isEmpty())
        assertEquals(setOf("card", "pin"), dao.trash().map { it.entryId }.toSet())
    }
}
