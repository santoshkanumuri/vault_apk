package com.privatevault.app.lock

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.data.SyncVaultStateEntity
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultPhoto
import com.privatevault.app.data.VaultSettings
import com.privatevault.app.sync.AndroidDeviceIdentityStore
import com.privatevault.app.sync.DeviceMembership
import com.privatevault.app.sync.IncomingEntryChangeApplier
import com.privatevault.app.sync.IncomingResult
import com.privatevault.app.sync.LocalEntryChangeWriter
import com.privatevault.app.sync.MemberStatus
import com.privatevault.app.sync.SyncConflictResolver
import com.privatevault.app.sync.SyncEntryCodec
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

/** Locked items in real databases of two devices: what the screens' queries give out, what saves do to the lock, and conflicts. */
class LockedItemsTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = ByteArray(32) { 9 }

    private inner class Device(name: String) {
        val context: Context = object : ContextWrapper(base) {
            override fun getSharedPreferences(file: String, mode: Int) = base.getSharedPreferences("locked-items-$name-$file", mode)
        }
        val db = Room.inMemoryDatabaseBuilder(context, VaultDatabase::class.java).build()
        val identity = AndroidDeviceIdentityStore(context).apply { clear() }
        val me = identity.getOrCreate()
        val dao = db.dao()
        val writer = LocalEntryChangeWriter(db, identity)
        val locks = ItemLocks(db, identity, key)
        suspend fun receive(from: Device): List<IncomingResult> = from.db.syncDao().operations().filter { it.deviceId == from.me.deviceId }
            .sortedBy { it.sequence }.map { IncomingEntryChangeApplier(db).apply(it, key) }.filter { it != IncomingResult.REPLAY }
    }

    private lateinit var a: Device
    private lateinit var b: Device

    @Before fun pair() = runBlocking {
        a = Device("a"); b = Device("b")
        fun secret(fill: Int) = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { fill.toByte() })
        listOf(a, b).forEach { device ->
            device.dao.saveSettings(VaultSettings(vaultId = "vault"))
            device.db.syncDao().saveVaultState(SyncVaultStateEntity(vaultId = "vault", contentKey = secret(3), transportSecret = secret(4)))
            listOf(a, b).forEachIndexed { index, member ->
                device.db.syncDao().upsertMembership(SyncMembershipEntity.from(DeviceMembership("vault", member.me.deviceId, "Phone",
                    member.me.publicKeyBase64Url, MemberStatus.ACTIVE, a.me.deviceId, index + 1L, 1)))
            }
        }
    }

    @After fun close() { listOf(a, b).forEach { it.db.close(); it.identity.clear() } }

    private val note = VaultEntry(id = "note", type = EntryType.NOTE, title = "Plans", notes = "MARKER text", fourthValue = "MARKER format")
    private val question = VaultEntry(id = "question", type = EntryType.QUESTION, title = "First pet?", primaryValue = "First pet?", secondaryValue = "MARKER pet")
    private val pin = VaultEntry(id = "pin", type = EntryType.PIN, title = "Door", secondaryValue = "4821")

    @Test fun theScreensQueriesGiveOutNothingOfALockedItem() = runBlocking {
        listOf(note, question, pin).forEach { a.writer.save(it, emptySet(), key) }
        a.dao.insertPhoto(VaultPhoto("photo", "note", "MARKER.vaultphoto"))
        assertEquals(setOf("note", "question", "pin"), a.locks.set(setOf("note", "question", "pin", "gone"), locked = true))
        listOf(LockState.ON, LockState.UNKNOWN).forEach { state ->
            val shown = a.dao.screenEntries(state)
            assertFalse(shown.toString(), "MARKER" in shown.toString())
            assertEquals(listOf("Plans", "Security question"), shown.map { it.entry.title }.sorted())
        }
        assertTrue("MARKER" in a.dao.screenEntries(LockState.OFF).toString())
        // The Quick copy tile, which reads the database itself.
        assertFalse(a.dao.quickCopyEntries().any { it.id == "question" })
        assertTrue(a.dao.quickCopyEntries(withLocked = true).any { it.id == "question" })
        assertTrue(a.dao.pinItems().single().locked)
        assertTrue(a.dao.hasLockedItems())
        // A backup and sync hold all of it.
        assertTrue(a.dao.backupSnapshot().entries.any { it.id == "note" && it.notes == note.notes && it.network == LockRules.MARK })
    }

    @Test fun noSaveUnlocksOrEmptiesAnItem() = runBlocking {
        a.writer.save(note, emptySet(), key)
        val open = requireNotNull(a.dao.entryRow("note"))
        a.locks.set(setOf("note"), locked = true)
        val locked = requireNotNull(a.dao.entryRow("note"))
        assertEquals("the date stays", open.updatedAt, locked.updatedAt)
        // An editor that was open as the item was locked.
        a.writer.save(open.copy(notes = "typed"), emptySet(), key)
        assertEquals("typed" to LockRules.MARK, a.dao.entryRow("note")?.let { it.notes to it.network })
        // The covered copy a list holds, in every way there is to save one.
        val covered = a.dao.screenEntries(LockState.ON).single().entry
        listOf<suspend () -> Unit>({ a.writer.save(covered, emptySet(), key) }, { a.writer.saveMembership(covered, emptySet(), key) },
            { a.writer.saveMark(covered, emptySet(), key) }).forEach { assertTrue(runCatching { it() }.isFailure) }
        assertEquals("typed", a.dao.entryRow("note")?.notes)
        a.locks.set(setOf("note"), locked = false)
        assertEquals("typed" to "", a.dao.entryRow("note")?.let { it.notes to it.network })
    }

    @Test fun aLockAndAnEditMadeApartBothStay() = runBlocking {
        a.writer.save(note, emptySet(), key); b.receive(a)
        a.locks.set(setOf("note"), locked = true)
        b.writer.save(note.copy(notes = "edited"), emptySet(), key)
        a.receive(b); b.receive(a)
        // Shut at once on both, also before anything was merged or reviewed.
        assertEquals(LockRules.MARK, a.dao.entryRow("note")?.network)
        assertEquals(LockRules.MARK, b.dao.entryRow("note")?.network)
        assertEquals(1, SyncConflictResolver(b.db, b.identity).autoMerge(key))
        assertEquals("edited" to LockRules.MARK, b.dao.entryRow("note")?.let { it.notes to it.network })
    }

    @Test fun aConflictWithALockedVersionIsShutUntilItsReviewAndAfterIt() = runBlocking {
        listOf(true, false).forEach { useIncoming ->
            val id = "note-$useIncoming"
            a.writer.save(note.copy(id = id), emptySet(), key); b.receive(a)
            // An edit and a lock in one change, so there is one conflict.
            a.writer.saveMark(note.copy(id = id, notes = "MARKER a", network = LockRules.MARK), emptySet(), key)
            b.writer.save(note.copy(id = id, notes = "MARKER b"), emptySet(), key)
            assertTrue(IncomingResult.CONFLICT in b.receive(a))
            val resolver = SyncConflictResolver(b.db, b.identity)
            assertEquals(0, resolver.autoMerge(key))
            assertFalse("MARKER" in b.dao.screenEntries(LockState.ON).toString())
            val review = resolver.reviews(key).single()
            assertEquals(id, review.lockedItem)
            assertEquals(id, resolver.lockedItem(review.id, key))
            assertFalse("MARKER" in review.toString())
            resolver.resolve(review.id, useIncoming, key, review.currentVersion)
            assertEquals((if (useIncoming) "MARKER a" else "MARKER b") to LockRules.MARK, b.dao.entryRow(id)?.let { it.notes to it.network })
        }
    }

    @Test fun thePinThatWasntChosenStaysLockedToo() = runBlocking {
        a.writer.save(pin, emptySet(), key); b.receive(a)
        a.writer.saveMark(pin.copy(secondaryValue = "1111", network = LockRules.MARK), emptySet(), key)
        b.writer.save(pin.copy(secondaryValue = "2222"), emptySet(), key)
        assertTrue(IncomingResult.CONFLICT in b.receive(a))
        val resolver = SyncConflictResolver(b.db, b.identity)
        val review = resolver.reviews(key).single()
        // This device's PIN gives way to the locked one, and waits in Recently deleted, locked as well.
        resolver.resolve(review.id, useIncoming = true, localKey = key, expectedVersion = review.currentVersion)
        val old = SyncEntryCodec.parseTrash(b.dao.trash().single().entryJson)
        assertEquals("2222" to LockRules.MARK, old.secondaryValue to old.network)
    }

    @Test fun aCoveredCopyFromAnotherDeviceIsAnOrdinaryItem() = runBlocking {
        val json = with(SyncEntryCodec) { pin.copy(network = LockRules.COVERED).toTrashJson() }
        val read = SyncEntryCodec.parseEntry(json, "pin")
        assertEquals("", read.network)
        a.writer.save(read, emptySet(), key)
        a.writer.saveMembership(requireNotNull(a.dao.entryRow("pin")), emptySet(), key)
        assertEquals("4821", a.dao.entryRow("pin")?.secondaryValue)
        assertNull(a.dao.pinItems().firstOrNull { it.locked })
    }
}
