package com.privatevault.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Recently deleted for passkeys ([PasskeyTrashRules]). The sync part runs a small model of each device with the real
 * [RecordVersion.relationTo] and the rule of `IncomingEntryChangeApplier` (and Windows `incoming_apply.rs`): no
 * record yet or an AFTER version applies; CONCURRENT makes a conflict; BEFORE and EQUAL are outdated. An applied
 * change settles every open conflict whose two versions it includes.
 */
class PasskeyTrashRulesTest {
    private val day = 86_400_000L

    @Test fun keptThirtyDaysLikeEntries() {
        assertEquals(30, PasskeyTrashRules.DAYS)
        assertEquals(30 * day, PasskeyTrashRules.expiresAt(0))
        // The purge deletes rows with deletedAt < purgeBefore(now): a copy of exactly 30 days goes at the next unlock.
        assertEquals(0L, PasskeyTrashRules.purgeBefore(30 * day))
        assertTrue(-1L < PasskeyTrashRules.purgeBefore(30 * day))
        assertFalse(1L < PasskeyTrashRules.purgeBefore(30 * day))
    }

    @Test fun daysLeftCountsAsTheEntriesPageDoes() {
        assertEquals(30, PasskeyTrashRules.daysLeft(0, 0))
        assertEquals(30, PasskeyTrashRules.daysLeft(0, 1))
        assertEquals(29, PasskeyTrashRules.daysLeft(0, day))
        assertEquals(1, PasskeyTrashRules.daysLeft(0, 29 * day + 1))
        assertEquals(0, PasskeyTrashRules.daysLeft(0, 30 * day))
        assertEquals(0, PasskeyTrashRules.daysLeft(0, 40 * day))
        // Same formula as RecentlyDeletedPage uses for entries.
        for (now in listOf(0L, 5L, day - 1, day, 12 * day + 7, 29 * day + 1, 31 * day)) {
            val entries = ((0L + 30 * day - now + 86_399_999L) / 86_400_000L).coerceAtLeast(0)
            assertEquals(entries, PasskeyTrashRules.daysLeft(0, now))
        }
    }

    @Test fun restoreSavesOnlyWhenTheCredentialIdIsFree() {
        assertEquals(PasskeyTrashRules.Restore.SAVE, PasskeyTrashRules.restore("key", null))
        assertEquals(PasskeyTrashRules.Restore.ALREADY_SAVED, PasskeyTrashRules.restore("key", "key"))
        assertEquals(PasskeyTrashRules.Restore.DIFFERENT_PASSKEY, PasskeyTrashRules.restore("key", "other key"))
    }

    @Test fun nextVersionIsTheWritersFormula() {
        assertEquals(RecordVersion(mapOf("me" to 1L)), PasskeyTrashRules.nextVersion(null, "me"))
        assertEquals(RecordVersion(mapOf("me" to 1L)), PasskeyTrashRules.nextVersion(RecordVersion(emptyMap()), "me"))
        assertEquals(RecordVersion(mapOf("me" to 3L, "pc" to 4L)),
            PasskeyTrashRules.nextVersion(RecordVersion(mapOf("me" to 2L, "pc" to 4L)), "me"))
    }

    @Test fun restoreVersionIncludesTheRecordAndEveryOpenDelete() {
        val stored = RecordVersion(mapOf("a" to 2L, "b" to 1L))
        val otherDelete = RecordVersion(mapOf("a" to 1L, "b" to 1L, "c" to 1L))
        val restored = PasskeyTrashRules.restoreVersion(stored, listOf(otherDelete), "a")
        assertEquals(RecordVersion(mapOf("a" to 3L, "b" to 1L, "c" to 1L)), restored)
        assertEquals(VersionRelation.AFTER, restored.relationTo(stored))
        assertEquals(VersionRelation.AFTER, restored.relationTo(otherDelete))
        assertEquals(PasskeyTrashRules.nextVersion(stored, "a"), PasskeyTrashRules.restoreVersion(stored, emptyList(), "a"))
        assertEquals(RecordVersion(mapOf("z" to 1L)), PasskeyTrashRules.restoreVersion(null, emptyList(), "z"))
    }

    @Test fun mergeJoinKeepsWhatTheGroupDeletedOrRefused() {
        assertTrue(PasskeyTrashRules.keepAfterJoin(dropped = true, refused = false, groupHasIt = false))
        assertTrue(PasskeyTrashRules.keepAfterJoin(dropped = false, refused = true, groupHasIt = false))
        assertFalse(PasskeyTrashRules.keepAfterJoin(dropped = false, refused = true, groupHasIt = true))
        assertFalse(PasskeyTrashRules.keepAfterJoin(dropped = false, refused = false, groupHasIt = false))
    }

    // ---- The sync model ----

    private data class Change(val author: String, val kind: String, val version: RecordVersion)
    private class Conflict(val local: RecordVersion, val remote: RecordVersion, val remoteKind: String) {
        var open = true
    }

    /** One device's view of one passkey: present or not, its record version, a kept copy, open conflicts. */
    private class Device(val id: String) {
        var present = false
        var version: RecordVersion? = null
        var kept = false
        val conflicts = mutableListOf<Conflict>()
        val log = mutableListOf<String>()

        private fun write(kind: String, version: RecordVersion): Change {
            this.version = version
            return Change(id, kind, version)
        }

        fun create(): Change { present = true; return write("upsert", PasskeyTrashRules.nextVersion(version, id)) }
        fun delete(): Change {
            check(present); present = false; kept = true
            return write("delete", PasskeyTrashRules.nextVersion(version, id))
        }
        fun restore(): Change {
            check(kept && !present); present = true; kept = false
            val deletes = conflicts.filter { it.open && it.remoteKind == "delete" }.map { it.remote }
            return write("upsert", PasskeyTrashRules.restoreVersion(version, deletes, id)).also { settle(it.version) }
        }
        /** The restore written as an ordinary save would be: no open deletes joined. */
        fun restoreWithoutJoin(): Change {
            check(kept && !present); present = true; kept = false
            return write("upsert", PasskeyTrashRules.nextVersion(version, id))
        }

        fun apply(change: Change): String {
            val result = when (version?.let { change.version.relationTo(it) } ?: VersionRelation.AFTER) {
                VersionRelation.AFTER -> {
                    if (change.kind == "delete") { if (present) kept = true; present = false }
                    else { present = true; kept = false }
                    version = change.version
                    settle(change.version)
                    "applied"
                }
                VersionRelation.CONCURRENT -> {
                    conflicts += Conflict(requireNotNull(version), change.version, change.kind)
                    "conflict"
                }
                else -> "outdated"
            }
            log += "${change.author} ${change.kind}: $result"
            return result
        }

        private fun settle(by: RecordVersion) = conflicts.filter { it.open }.forEach { conflict ->
            if (listOf(conflict.local, conflict.remote).all { by.relationTo(it) in setOf(VersionRelation.AFTER, VersionRelation.EQUAL) })
                conflict.open = false
        }
        val openConflicts: Int get() = conflicts.count { it.open }
    }

    private fun assertRestored(device: Device) {
        assertTrue("${device.id} has the passkey (${device.log})", device.present)
        assertEquals("${device.id} conflicts (${device.log})", 0, device.openConflicts)
    }

    @Test fun deleteThenRestoreFromTheSameDeviceReinsertsItElsewhereInEitherOrder() {
        for (reversed in listOf(false, true)) {
            val phone = Device("phone"); val pc = Device("pc")
            pc.apply(phone.create())
            val delete = phone.delete()
            val restore = phone.restore()
            // A device reads one author's changes in its chain order; the reverse order is checked too.
            if (!reversed) {
                assertEquals("applied", pc.apply(delete))
                assertFalse(pc.present)
                assertTrue("the other device keeps its own copy", pc.kept)
                assertEquals("applied", pc.apply(restore))
            } else {
                assertEquals("applied", pc.apply(restore))
                assertEquals("outdated", pc.apply(delete))
            }
            assertRestored(phone); assertRestored(pc)
            assertEquals(phone.version, pc.version)
        }
    }

    @Test fun aRestoreOnAnotherDeviceThanTheDeleteWinsInEveryOrder() {
        for (restoreFirst in listOf(false, true)) {
            val phone = Device("phone"); val pc = Device("pc"); val tablet = Device("tablet")
            val create = phone.create()
            pc.apply(create); tablet.apply(create)
            val delete = phone.delete()
            assertEquals("applied", pc.apply(delete))
            assertTrue(pc.kept)
            val restore = pc.restore()
            assertEquals(VersionRelation.AFTER, restore.version.relationTo(delete.version))
            assertEquals("applied", phone.apply(restore))
            if (restoreFirst) {
                // The tablet hears from the PC before the phone: the passkey is still there and the delete is outdated.
                assertEquals("applied", tablet.apply(restore))
                assertEquals("outdated", tablet.apply(delete))
            } else {
                assertEquals("applied", tablet.apply(delete))
                assertEquals("applied", tablet.apply(restore))
            }
            assertRestored(phone); assertRestored(pc); assertRestored(tablet)
            assertFalse("the phone's kept copy goes when the passkey is back", phone.kept)
        }
    }

    @Test fun deletedOnTwoDevicesAtOnceThenRestoredReachesEveryDeviceInEveryOrder() {
        val orders = listOf(listOf(0, 1, 2), listOf(0, 2, 1), listOf(1, 0, 2), listOf(1, 2, 0), listOf(2, 0, 1), listOf(2, 1, 0))
        for (order in orders) {
            val phone = Device("phone"); val pc = Device("pc"); val tablet = Device("tablet")
            val create = phone.create()
            pc.apply(create); tablet.apply(create)
            val phoneDelete = phone.delete()
            val pcDelete = pc.delete()
            assertEquals("conflict", phone.apply(pcDelete))
            assertEquals("conflict", pc.apply(phoneDelete))
            val restore = phone.restore()
            assertEquals("the restore settles the phone's own conflict", 0, phone.openConflicts)
            assertEquals("applied", pc.apply(restore))
            val changes = listOf(phoneDelete, pcDelete, restore)
            order.forEach { tablet.apply(changes[it]) }
            assertRestored(phone); assertRestored(pc); assertRestored(tablet)
        }
    }

    @Test fun withoutTheJoinTheOtherDeletingDeviceWouldOnlySeeAConflict() {
        val phone = Device("phone"); val pc = Device("pc")
        pc.apply(phone.create())
        val phoneDelete = phone.delete()
        val pcDelete = pc.delete()
        phone.apply(pcDelete); pc.apply(phoneDelete)
        assertEquals("conflict", pc.apply(phone.restoreWithoutJoin()))
        assertFalse(pc.present)
    }

    @Test fun aDeleteAfterTheRestoreStillDeletes() {
        val phone = Device("phone"); val pc = Device("pc")
        pc.apply(phone.create())
        pc.apply(phone.delete())
        phone.apply(pc.restore())
        // Deleted again later, on either device: an ordinary delete, kept again for 30 days.
        val again = phone.delete()
        assertEquals("applied", pc.apply(again))
        assertFalse(pc.present)
        assertTrue(pc.kept && phone.kept)
    }

    @Test fun restoringTwiceIsOneMoreOrdinaryChange() {
        val phone = Device("phone"); val pc = Device("pc")
        pc.apply(phone.create())
        val firstDelete = phone.delete(); val firstRestore = phone.restore()
        val secondDelete = phone.delete(); val secondRestore = phone.restore()
        listOf(firstDelete, firstRestore, secondDelete, secondRestore).forEach { assertEquals("applied", pc.apply(it)) }
        assertRestored(pc)
        assertEquals(RecordVersion(mapOf("phone" to 5L)), pc.version)
    }
}
