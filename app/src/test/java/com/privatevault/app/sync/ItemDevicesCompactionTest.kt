package com.privatevault.app.sync

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.privatevault.app.data.SyncConflictEntity
import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.data.SyncOperationEntity
import com.privatevault.app.data.SyncRecordStateEntity
import com.privatevault.app.data.SyncTombstoneEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RC: "On your devices" after history cleanup. On the shared compaction history (checkpoint-v1 and
 * compaction-v1), each scenario's real cleanup ([KeepSet], [HistoryCompaction.deletable]) never removes an
 * item's witness, so every item reads the same before and after, and no device is ever said to have a
 * change its verified progress doesn't cover.
 */
class ItemDevicesCompactionTest {
    private fun resource(name: String): JsonObject = JsonParser.parseString(
        requireNotNull(javaClass.classLoader?.getResource("sync-vectors/$name")).readText()).asJsonObject
    private val vectors = resource("compaction-v1.json")
    private val history = resource("checkpoint-v1.json").getAsJsonObject("keepSetInput")
    private val gson = Gson()
    private inline fun <reified T> list(name: String): List<T> = history.getAsJsonArray(name).map { gson.fromJson(it, T::class.java) }
    private fun longs(json: JsonObject?): Map<String, Long> = json?.entrySet()?.associate { it.key to it.value.asLong }.orEmpty()

    @Test fun cleanupNeverChangesWhatTheLineSays() {
        val operations = list<SyncOperationEntity>("operations")
        val records = list<SyncRecordStateEntity>("records")
        val changes = operations.map(KeepSet::of)
        val keep = KeepSet.compute(changes, records, list<SyncTombstoneEntity>("tombstones"), list<SyncConflictEntity>("conflicts"))
        val memberEntities = vectors.getAsJsonArray("members").map {
            val member = it.asJsonObject
            SyncMembershipEntity("v", member.get("deviceId").asString, member.get("deviceId").asString, "k",
                member.get("status").asString, "dev-phone", 1, 1)
        }
        val members = memberEntities.map { ItemDevicesRules.Member(it.deviceId, it.displayName, it.status == MemberStatus.ACTIVE.name) }
        val active = members.filter { it.active }.mapTo(hashSetOf()) { it.deviceId }
        val local = vectors.get("localDeviceId").asString
        val localApplied = longs(vectors.getAsJsonObject("localApplied"))
        val entries = records.filter { it.entityType == "entry" }
        assertTrue(entries.isNotEmpty())
        var witnessesSeen = 0
        var deletedEntryChanges = 0
        vectors.getAsJsonArray("scenarios").forEach { item ->
            val scenario = item.asJsonObject
            val name = scenario.get("name").asString
            val reported = scenario.getAsJsonObject("applied").entrySet().associate { it.key to longs(it.value.asJsonObject) }
            val drive = scenario.get("driveCovered").takeIf { !it.isJsonNull }?.asJsonObject?.let(::longs)
            val floors = HistoryCompaction.floors(local, memberEntities, localApplied, reported, drive)
            val deleted = HistoryCompaction.deletable(changes, keep, floors, localApplied).toSet()
            val remaining = operations.filter { it.hash !in deleted }
            deletedEntryChanges += operations.count { it.hash in deleted && it.entityType == "entry" }
            val applied = reported.filterKeys { it in active }
            entries.forEach { record ->
                val state = RecordVersion.parse(record.recordVersionJson).counters
                fun held(from: List<SyncOperationEntity>) = from
                    .filter { it.entityType == "entry" && it.entityId == record.entityId }.mapNotNull(ItemDevicesReader::held)
                val before = ItemDevicesRules.result(local, members, state, held(operations), applied)
                val after = ItemDevicesRules.result(local, members, state, held(remaining), applied)
                assertEquals("$name / ${record.entityId}", before, after)
                val witness = ItemDevicesRules.witness(state, held(remaining))
                if (witness != null) {
                    witnessesSeen++
                    after?.devices?.filter { it.has == ItemDevicesRules.Has.YES }?.forEach { device ->
                        assertTrue("$name / ${record.entityId} / ${device.deviceId}",
                            (applied[device.deviceId]?.get(witness.deviceId) ?: 0L) >= witness.sequence)
                    }
                    after?.devices?.filter { it.deviceId !in applied }?.forEach {
                        assertEquals(ItemDevicesRules.Has.NOT_CHECKED, it.has)
                    }
                }
            }
        }
        assertTrue("the vectors must exercise items with a witness", witnessesSeen > 0)
        assertTrue("the vectors must delete some item history", deletedEntryChanges > 0)
    }
}
