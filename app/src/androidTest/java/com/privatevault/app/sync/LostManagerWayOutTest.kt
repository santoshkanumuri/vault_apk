package com.privatevault.app.sync

import android.content.Context
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.SyncConflictEntity
import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.data.SyncMembershipEventEntity
import com.privatevault.app.data.SyncVaultStateEntity
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64
import java.util.UUID

/**
 * The managing device is lost: the group a Recovery Kit unlock starts ([startOwnGroupAfterRecoveryKit]) in each case,
 * stopped halfway and run again, and the background check schedule across a takeover and a handover
 * ([SyncScheduleSync.refreshAndConfirm]).
 */
class LostManagerWayOutTest {
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val key = ByteArray(32) { 9 }
    private val otherSeed = ByteArray(32) { 21 }
    private val signOther: (ByteArray) -> ByteArray = { DeviceIdentityCrypto.sign(otherSeed, it) }
    private val otherKey = encoder.encodeToString(DeviceIdentityCrypto.publicKey(otherSeed))

    private class Phone(val context: Context, val database: VaultDatabase, val identities: AndroidDeviceIdentityStore,
        val store: LockedSyncStore)

    private fun onPhone(test: suspend (Phone) -> Unit) = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val identities = AndroidDeviceIdentityStore(context)
        identities.clear()
        val database = Room.inMemoryDatabaseBuilder(context, VaultDatabase::class.java).build()
        val root = File(context.cacheDir, "lost-way-out-${UUID.randomUUID()}")
        val seen = SyncWindowScheduler.seen(context)
        try { test(Phone(context, database, identities, LockedSyncStore(context, root))) }
        finally {
            database.close()
            identities.clear()
            root.deleteRecursively()
            seen?.let { SyncWindowScheduler.rememberEvery(context, it.vaultId, it.every, it.setAtMs) }
        }
    }

    /** A group of the device "other" and this phone, managed by "other" or by this phone, with one note. */
    private suspend fun Phone.pair(otherManages: Boolean, offered: Boolean = false, removed: Boolean = false) {
        val local = identities.getOrCreate()
        val events = if (otherManages) mutableListOf(
            SyncMembershipEvent.sign("old-vault", 1, GENESIS_HASH, MembershipAction.GENESIS, "other", "other", otherKey, 1, signOther))
        else mutableListOf(SyncMembershipEvent.sign("old-vault", 1, GENESIS_HASH, MembershipAction.GENESIS, local.deviceId,
            local.deviceId, local.publicKeyBase64Url, 1, identities::sign))
        fun next(action: MembershipAction, subject: String, subjectKey: String, epoch: Long = 1) {
            events += SyncMembershipEvent.sign("old-vault", events.size + 1L, events.last().hash, action,
                if (otherManages) "other" else local.deviceId, subject, subjectKey, epoch, if (otherManages) signOther else identities::sign)
        }
        if (otherManages) next(MembershipAction.ADD, local.deviceId, local.publicKeyBase64Url)
        else next(MembershipAction.ADD, "other", otherKey)
        if (offered) next(MembershipAction.OFFER_TRANSFER, if (otherManages) local.deviceId else "other", "")
        if (removed) {
            next(MembershipAction.ADD, "third", encoder.encodeToString(DeviceIdentityCrypto.publicKey(ByteArray(32) { 22 })))
            next(MembershipAction.REMOVE, local.deviceId, "", 2)
        }
        database.dao().saveSettings(VaultSettings(vaultId = "old-vault"))
        database.syncDao().saveVaultState(SyncVaultStateEntity(vaultId = "old-vault",
            contentKey = encoder.encodeToString(ByteArray(32) { 3 }), transportSecret = encoder.encodeToString(ByteArray(32) { 4 })))
        events.forEach { database.syncDao().insertMembershipEvent(SyncMembershipEventEntity.from(it)) }
        SyncMembershipManager.verify(events).members.forEach { database.syncDao().upsertMembership(it) }
        if (removed) database.dao().insertEntry(VaultEntry(id = "kept", type = EntryType.NOTE, title = "Keep me"))
        else LocalEntryChangeWriter(database, identities).save(VaultEntry(id = "kept", type = EntryType.NOTE, title = "Keep me"),
            emptySet(), key)
        store.publish(database)
    }

    private suspend fun Phone.assertAloneWithItsItems(vaultId: String) {
        assertNotEquals("old-vault", vaultId)
        assertEquals(vaultId, database.dao().settings()?.vaultId)
        assertEquals(1, database.syncDao().activeMembershipCount(vaultId))
        val self = identities.getOrCreate().deviceId
        assertEquals(self, SyncMembershipManager.verify(database.syncDao().membershipEvents(vaultId).map { it.toEvent() }).managerDeviceId)
        assertNull(identities.next())
        assertTrue(database.syncDao().membershipEvents("old-vault").isEmpty())
        assertEquals("Keep me", database.dao().entry("kept")?.entry?.title)
    }

    @Test fun aKitUnlockGoesOnAloneWhenAnotherDeviceManagedTheGroup() = onPhone { phone ->
        phone.pair(otherManages = true)
        // An open conflict can't be reviewed while the vault is closed: it doesn't hold the way out back.
        phone.database.syncDao().insertConflict(SyncConflictEntity("c", "entry", "kept", "a", "b",
            "{\"counters\":{\"x\":1}}", "{\"counters\":{\"y\":1}}", "2026-12-23T00:00:00Z"))
        val started = phone.database.startOwnGroupAfterRecoveryKit(phone.identities)
        phone.assertAloneWithItsItems(started)
        assertTrue(phone.database.syncDao().conflicts().isEmpty())
        assertNull(phone.database.syncDao().lostManager("old-vault"))
        assertEquals("the items can be matched when a device joins later", "old-vault", phone.database.syncDao().lineageVaultId())
        // A second answer, or the next kit unlock after a stop, starts nothing new.
        assertEquals(started, phone.database.startOwnGroupAfterRecoveryKit(phone.identities))
        phone.assertAloneWithItsItems(started)
    }

    @Test fun aKitUnlockGoesOnAloneWhenThisPhoneManagesAndWaits() = onPhone { phone ->
        phone.pair(otherManages = false, offered = true)
        phone.assertAloneWithItsItems(phone.database.startOwnGroupAfterRecoveryKit(phone.identities))
    }

    @Test fun aKitUnlockFinishesLeavingAGroupThatRemovedThisPhone() = onPhone { phone ->
        phone.pair(otherManages = true, removed = true)
        phone.assertAloneWithItsItems(phone.database.startOwnGroupAfterRecoveryKit(phone.identities))
    }

    @Test fun aStopBeforeTheSyncStoreFollowedLeavesNothingOfTheOldGroupInTheVault() = onPhone { phone ->
        phone.pair(otherManages = true)
        assertFalse(phone.store.holdsAnotherGroup(phone.database))
        val started = phone.database.startOwnGroupAfterRecoveryKit(phone.identities)
        // The app ended here, before LockedSyncStore.clear: the store still holds the old group.
        assertTrue(phone.store.holdsAnotherGroup(phone.database))
        assertEquals(0, phone.store.applyQueued(phone.database, key))
        assertTrue(phone.database.syncDao().membershipEvents("old-vault").isEmpty())
        assertTrue(phone.database.syncDao().memberships("old-vault").isEmpty())
        // The next unlock publishes: the store follows the vault, with the new identity.
        phone.store.publish(phone.database)
        assertFalse(phone.store.holdsAnotherGroup(phone.database))
        assertEquals(started, phone.store.snapshot()?.vaultId)
        assertEquals(phone.identities.getOrCreate().deviceId, phone.store.snapshot()?.localDeviceId)
        phone.assertAloneWithItsItems(started)
    }

    @Test fun aStopBeforeTheNewIdentityWasInUseIsFinishedAndKeepsTheSchedule() = onPhone { phone ->
        phone.pair(otherManages = true)
        SyncWindowScheduler.rememberEvery(phone.context, "old-vault", 4, 100)
        val started = phone.database.startOwnGroupAfterRecoveryKit(phone.identities)
        // As after a stop between the vault's commit and promoteNext: the vault's group names the prepared identity.
        val prepared = phone.identities.prepareNext()
        val genesis = SyncMembershipEvent.sign("newer-vault", 1, GENESIS_HASH, MembershipAction.GENESIS, prepared.deviceId,
            prepared.deviceId, prepared.publicKeyBase64Url, 1, phone.identities::signWithNext)
        val state = requireNotNull(phone.database.syncDao().vaultState())
        phone.database.dao().saveSettings(requireNotNull(phone.database.dao().settings()).copy(vaultId = "newer-vault"))
        phone.database.dao().clearSyncVaultState()
        phone.database.syncDao().saveVaultState(state.copy(vaultId = "newer-vault"))
        phone.database.syncDao().insertMembershipEvent(SyncMembershipEventEntity.from(genesis))
        phone.database.syncDao().upsertMembership(SyncMembershipEntity.from(DeviceMembership("newer-vault", prepared.deviceId,
            "This device", prepared.publicKeyBase64Url, MemberStatus.ACTIVE, prepared.deviceId, 1, 1)))
        // Read with the old identity, the schedule is left as it was, not replaced by the default.
        assertNull(SyncScheduleSync.refresh(phone.context, phone.database, key))
        assertEquals(4, SyncWindowScheduler.seen(phone.context)?.every)
        assertNotEquals("newer-vault", started)
        // Run again: the identity is finished first, and the group stays.
        assertEquals("newer-vault", phone.database.startOwnGroupAfterRecoveryKit(phone.identities))
        assertEquals(prepared.deviceId, phone.identities.getOrCreate().deviceId)
        assertNull(phone.identities.next())
        assertEquals(1, phone.database.syncDao().activeMembershipCount("newer-vault"))
    }

    /** Adds "other" to this phone's group; [features] are what it announces, null before it was ever reached. */
    private suspend fun Phone.addOther(vaultId: String, features: Set<String>?) {
        val self = identities.getOrCreate().deviceId
        val events = database.syncDao().membershipEvents(vaultId).map { it.toEvent() }
        val added = SyncMembershipEvent.sign(vaultId, events.size + 1L, events.last().hash, MembershipAction.ADD, self, "other",
            otherKey, 1, identities::sign)
        database.syncDao().insertMembershipEvent(SyncMembershipEventEntity.from(added))
        database.syncDao().upsertMembership(SyncMembershipManager.verify(events + added).members.single { it.deviceId == "other" })
        store.publish(database)
        features?.let { store.recordPeerFeatures("other", it) }
    }

    private suspend fun Phone.confirm() = SyncScheduleSync.refreshAndConfirm(context, database, identities, store, key)

    private suspend fun Phone.schedulesWritten(vaultId: String) =
        database.syncDao().operationsForEntity(SyncScheduleRules.ENTITY_TYPE, vaultId).size

    @Test fun theScheduleSurvivesATakeoverAndIsSignedOnceTheOtherDeviceReadsIt() = onPhone { phone ->
        phone.pair(otherManages = true)
        SyncWindowScheduler.rememberEvery(phone.context, "old-vault", 4, 100)
        phone.database.markManagerLost(phone.identities)
        val vault = phone.database.startGroupAfterLostManager(phone.identities)
        phone.store.clear()
        phone.store.publish(phone.database)

        // Alone: kept, nothing written. (SyncWindowScheduler.carryOver was missed: the vault itself knows where it came from.)
        assertEquals(4, phone.confirm()?.every)
        assertEquals(4, SyncWindowScheduler.lastSeenEvery(phone.context, vault))
        assertEquals(0, phone.schedulesWritten(vault))
        // Paired, but never reached, then on a version that doesn't read it: still kept, still nothing written.
        phone.addOther(vault, null)
        assertEquals(4, phone.confirm()?.every)
        phone.store.recordPeerFeatures("other", setOf(SyncFeatures.MASTER_PASSWORD))
        assertNull(phone.confirm()?.setAtMs)
        assertEquals(0, phone.schedulesWritten(vault))
        // It updated: signed once, unchanged, and not again.
        phone.store.recordPeerFeatures("other", setOf(SyncScheduleRules.FEATURE))
        val signed = requireNotNull(phone.confirm())
        assertEquals(4, signed.every)
        assertTrue(requireNotNull(signed.setAtMs) > 100)
        phone.confirm()
        assertEquals(1, phone.schedulesWritten(vault))
    }

    @Test fun carryOverKeepsTheScheduleOfAVaultWithoutItems() = onPhone { phone ->
        SyncWindowScheduler.rememberEvery(phone.context, "old-vault", 2, 100)
        SyncWindowScheduler.carryOver(phone.context, "another-vault", "new-vault")
        assertEquals("old-vault", SyncWindowScheduler.seen(phone.context)?.vaultId)
        SyncWindowScheduler.carryOver(phone.context, "old-vault", "new-vault")
        assertEquals(SyncScheduleInherit.Seen("new-vault", 2, 100), SyncWindowScheduler.seen(phone.context))
    }

    @Test fun theNewManagingDeviceSignsTheScheduleAfterAHandoverNotBefore() = onPhone { phone ->
        phone.pair(otherManages = true, offered = true)
        phone.store.recordPeerFeatures("other", setOf(SyncScheduleRules.FEATURE))
        SyncWindowScheduler.rememberEvery(phone.context, "old-vault", 2, 100)
        phone.confirm()
        assertEquals("the other device still manages", 0, phone.schedulesWritten("old-vault"))
        val acceptance = phone.database.acceptAuthorityTransfer(phone.identities)
        phone.confirm()
        assertEquals("the handover is pending", 0, phone.schedulesWritten("old-vault"))
        val self = phone.identities.getOrCreate().deviceId
        val transfer = SyncMembershipEvent.sign("old-vault", acceptance.sequence + 1, acceptance.hash, MembershipAction.TRANSFER,
            "other", self, "", 1, signOther)
        phone.database.syncDao().insertMembershipEvent(SyncMembershipEventEntity.from(transfer))
        phone.store.publish(phone.database)
        assertEquals(2, phone.confirm()?.every)
        assertEquals(1, phone.schedulesWritten("old-vault"))
    }
}
