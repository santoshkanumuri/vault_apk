package com.privatevault.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `sync-schedule-v1` is announced, its changes are applied (not deferred) and checkpoints and compaction keep them. */
class SyncScheduleWiringTest {
    @Test fun announcesAndAppliesTheSchedule() {
        assertTrue(SyncScheduleRules.FEATURE in SyncFeatures.ANNOUNCED)
        assertTrue(SyncScheduleRules.ENTITY_TYPE in SUPPORTED_ENTITY_TYPES)
    }

    @Test fun theKeepSetKeepsEveryScheduleChange() {
        // The type is in no list of KeepSet, so every change of it stays, the newest of each author included.
        fun change(device: String, sequence: Long, type: String, entity: String, version: Map<String, Long>) =
            KeepSet.Change(device, sequence, "$device-$sequence", type, entity, "upsert",
                RecordVersion(version).toJson(), "2026-12-16T10:00:00Z")
        val changes = listOf(
            change("phone", 1, SyncScheduleRules.ENTITY_TYPE, "vault", mapOf("phone" to 1L)),
            change("phone", 2, SyncScheduleRules.ENTITY_TYPE, "vault", mapOf("phone" to 2L)),
            change("pc", 1, SyncScheduleRules.ENTITY_TYPE, "vault", mapOf("pc" to 1L)),
            change("phone", 3, KeepSet.DEVICE_NAME, "phone", mapOf("phone" to 1L)),
            change("pc", 2, KeepSet.DEVICE_NAME, "pc", mapOf("pc" to 1L)),
        )
        assertEquals(setOf("phone-1", "phone-2", "phone-3", "pc-1", "pc-2"),
            KeepSet.compute(changes, emptyList(), emptyList(), emptyList()))
    }
}
