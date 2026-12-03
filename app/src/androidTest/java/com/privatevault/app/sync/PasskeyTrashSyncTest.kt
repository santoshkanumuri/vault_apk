package com.privatevault.app.sync

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.data.SyncVaultStateEntity
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.data.VaultPasskey
import com.privatevault.app.data.VaultSettings
import com.privatevault.app.passkeys.PasskeyCrypto
import com.privatevault.app.passkeys.PasskeyLedger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Recently deleted for passkeys with the real writer and applier, on three devices of one group: a delete keeps a
 * copy on every device that held the passkey, and a restore with the same credential ID wins over the delete
 * everywhere, in either order. [PasskeyTrashRulesTest] proves the version rule on its own.
 */
class PasskeyTrashSyncTest {
    private class Device(val db: VaultDatabase, val identity: AndroidDeviceIdentityStore) {
        val writer = LocalPasskeyChangeWriter(db, identity)
        val id: String get() = identity.getOrCreate().deviceId
    }

    private val base: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = ByteArray(32) { 9 }
    private lateinit var phone: Device
    private lateinit var pc: Device
    private lateinit var tablet: Device
    private lateinit var passkey: VaultPasskey

    private fun device(label: String): Device {
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                base.getSharedPreferences("passkey-trash-$label-$name", mode)
        }
        val identity = AndroidDeviceIdentityStore(context).also { it.clear() }
        return Device(Room.inMemoryDatabaseBuilder(context, VaultDatabase::class.java).build(), identity)
    }

    @Before
    fun group() = runBlocking {
        phone = device("phone"); pc = device("pc"); tablet = device("tablet")
        val encoder = java.util.Base64.getUrlEncoder().withoutPadding()
        val members = listOf(phone, pc, tablet).map { it.identity.getOrCreate() }
        listOf(phone, pc, tablet).forEach { device ->
            device.db.dao().saveSettings(VaultSettings(vaultId = "vault"))
            device.db.syncDao().saveVaultState(SyncVaultStateEntity(vaultId = "vault",
                contentKey = encoder.encodeToString(ByteArray(32) { 3 }), transportSecret = encoder.encodeToString(ByteArray(32) { 4 })))
            members.forEachIndexed { index, member ->
                device.db.syncDao().upsertMembership(SyncMembershipEntity("vault", member.deviceId, "Device ${index + 1}",
                    member.publicKeyBase64Url, MemberStatus.ACTIVE.name, members[0].deviceId, index + 1L, 1))
            }
        }
        val pair = java.security.KeyPairGenerator.getInstance("EC").apply {
            initialize(java.security.spec.ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        passkey = VaultPasskey(PasskeyCrypto.encode(ByteArray(32) { 1 }), "example.com", PasskeyCrypto.encode(ByteArray(32) { 2 }),
            "user", "User", PasskeyCrypto.encode(pair.private.encoded), PasskeyCrypto.encode(pair.public.encoded), 1_700_000_000_000)
    }

    @After
    fun close() = listOf(phone, pc, tablet).forEach { it.db.close(); it.identity.clear() }

    /** [author]'s changes that [to] hasn't applied, in chain order. */
    private suspend fun send(author: Device, to: Device): List<IncomingResult> =
        author.db.syncDao().operations().filter { it.deviceId == author.id && to.db.syncDao().operation(it.mutationId) == null }
            .sortedBy { it.sequence }.map { IncomingEntryChangeApplier(to.db).apply(it, key) }

    private suspend fun Device.has() = db.dao().allPasskeys().singleOrNull() == passkey
    private suspend fun Device.openConflicts() = db.syncDao().conflicts().count { it.resolvedAtUtc.isEmpty() }

    @Test
    fun deleteKeepsACopyAndARestoreElsewhereBringsItBackInEitherOrder() = runBlocking {
        phone.writer.save(passkey, key)
        send(phone, pc); send(phone, tablet)
        assertTrue(pc.has() && tablet.has())

        phone.writer.delete(passkey, key)
        assertFalse(phone.has())
        assertEquals(passkey, phone.db.passkeyTrash().kept(passkey.id)?.toPasskey())
        assertEquals(listOf(false), phone.db.passkeyTrash().summaries().map { it.deletedElsewhere })
        assertEquals(listOf(IncomingResult.APPLIED), send(phone, pc))
        assertFalse(pc.has())
        assertEquals(listOf(true), pc.db.passkeyTrash().summaries().map { it.deletedElsewhere })
        assertEquals(listOf("example.com"), pc.db.passkeyTrash().summaries().map { it.rpId })
        // The copy holds the key only inside the encrypted vault: never in the list or the ledger.
        assertFalse(passkey.privateKey in pc.db.passkeyTrash().summaries().toString())
        assertFalse(passkey.privateKey in pc.db.passkeyTrash().kept(passkey.id).toString())

        assertEquals(PasskeyTrashRules.Restore.SAVE, pc.writer.restore(passkey.id, key))
        assertTrue(pc.has())
        assertTrue(pc.db.passkeyTrash().summaries().isEmpty())
        assertNull(pc.db.syncDao().tombstone("passkey", passkey.id))
        assertEquals(listOf("RESTORED", PasskeyLedger.FROM_RECENTLY_DELETED),
            pc.db.passkeyHistory().recent(1).single().let { listOf(it.kind, it.detail) })

        // The phone deleted it and gets it back; its own kept copy and tombstone go.
        assertEquals(listOf(IncomingResult.APPLIED), send(pc, phone))
        assertTrue(phone.has())
        assertNull(phone.db.passkeyTrash().kept(passkey.id))
        assertNull(phone.db.syncDao().tombstone("passkey", passkey.id))

        // The tablet hears the restore before the delete: the delete is outdated and changes nothing.
        assertEquals(listOf(IncomingResult.APPLIED), send(pc, tablet))
        assertEquals(listOf(IncomingResult.OBSOLETE), send(phone, tablet))
        assertTrue(tablet.has())
        assertNull(tablet.db.passkeyTrash().kept(passkey.id))
        listOf(phone, pc, tablet).forEach { assertEquals(0, it.openConflicts()) }
    }

    @Test
    fun deleteThenRestoreOnOneDeviceReachesTheOthersInOrder() = runBlocking {
        phone.writer.save(passkey, key)
        send(phone, pc)
        phone.writer.delete(passkey, key)
        assertEquals(PasskeyTrashRules.Restore.SAVE, phone.writer.restore(passkey.id, key))
        assertEquals(listOf(IncomingResult.APPLIED, IncomingResult.APPLIED), send(phone, pc))
        assertTrue(pc.has())
        // The PC kept a copy when the delete arrived and dropped it when the restore did.
        assertNull(pc.db.passkeyTrash().kept(passkey.id))
        // On the PC it reads as synced in again from the phone.
        assertEquals(listOf("SYNCED_IN", "DELETED_ON_OTHER_DEVICE"), pc.db.passkeyHistory().recent(10).take(2).map { it.kind })
    }

    @Test
    fun deletedOnTwoDevicesAtOnceThenRestoredSettlesTheConflictEverywhere() = runBlocking {
        phone.writer.save(passkey, key)
        send(phone, pc); send(phone, tablet)
        phone.writer.delete(passkey, key)
        pc.writer.delete(passkey, key)
        assertEquals(listOf(IncomingResult.CONFLICT), send(pc, phone))
        assertEquals(listOf(IncomingResult.CONFLICT), send(phone, pc))
        assertEquals(listOf(IncomingResult.APPLIED), send(pc, tablet))
        assertEquals(listOf(IncomingResult.CONFLICT), send(phone, tablet))

        assertEquals(PasskeyTrashRules.Restore.SAVE, phone.writer.restore(passkey.id, key))
        assertEquals(0, phone.openConflicts())
        assertEquals(listOf(IncomingResult.APPLIED), send(phone, pc))
        assertEquals(listOf(IncomingResult.APPLIED), send(phone, tablet))
        listOf(phone, pc, tablet).forEach {
            assertTrue(it.has())
            assertEquals(0, it.openConflicts())
            assertNull(it.db.passkeyTrash().kept(passkey.id))
        }
    }

    @Test
    fun aPasskeyTheVaultHoldsAgainIsNotSavedTwice() = runBlocking {
        phone.writer.save(passkey, key)
        phone.writer.delete(passkey, key)
        // A backup restore put it back: the copy hides, and a restore only drops it.
        phone.db.dao().insertPasskeys(listOf(passkey))
        assertTrue(phone.db.passkeyTrash().summaries().isEmpty())
        val operations = phone.db.syncDao().operations().size
        assertEquals(PasskeyTrashRules.Restore.ALREADY_SAVED, phone.writer.restore(passkey.id, key))
        assertNull(phone.db.passkeyTrash().kept(passkey.id))
        assertEquals(operations, phone.db.syncDao().operations().size)

        // Another passkey under the same credential ID: nothing is restored and the copy stays.
        phone.db.dao().deletePasskey(passkey.id)
        phone.db.passkeyTrash().keep(com.privatevault.app.data.TrashedPasskey.of(passkey, 1, false))
        phone.db.dao().insertPasskeys(listOf(passkey.copy(username = "someone else")))
        assertEquals(PasskeyTrashRules.Restore.DIFFERENT_PASSKEY, phone.writer.restore(passkey.id, key))
        assertNotNull(phone.db.passkeyTrash().kept(passkey.id))
        assertEquals(operations, phone.db.syncDao().operations().size)
    }

    @Test
    fun emptyAndThePurgeForgetKeptPasskeys() = runBlocking {
        phone.writer.save(passkey, key)
        phone.writer.delete(passkey, key)
        val deletedAt = requireNotNull(phone.db.passkeyTrash().kept(passkey.id)).deletedAt
        phone.db.dao().purgeTrash(now = deletedAt + 30 * 86_400_000L)
        assertNotNull(phone.db.passkeyTrash().kept(passkey.id))
        phone.db.dao().purgeTrash(now = deletedAt + 30 * 86_400_000L + 1)
        assertNull(phone.db.passkeyTrash().kept(passkey.id))

        phone.db.passkeyTrash().keep(com.privatevault.app.data.TrashedPasskey.of(passkey, System.currentTimeMillis(), false))
        phone.db.dao().emptyTrash()
        assertNull(phone.db.passkeyTrash().kept(passkey.id))
        assertTrue(runCatching { phone.writer.restore(passkey.id, key) }.exceptionOrNull() is IllegalArgumentException)
    }
}
