package com.privatevault.app.sync

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.data.SyncOperationEntity
import com.privatevault.app.security.ItemUsage
import com.privatevault.app.security.ItemUse
import com.privatevault.app.security.UsageSnapshot
import com.privatevault.app.security.mostUsedLogins
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Protocol `item-usage-v1`. The vector file is byte-identical in the Windows repository (`src-tauri/fixtures`). */
class ItemUsageSyncTest {
    private val vectors: JsonObject = JsonParser.parseString(
        requireNotNull(javaClass.classLoader?.getResource("sync-vectors/item-usage-v1.json")).readText()).asJsonObject

    private fun reset(json: JsonObject) = ItemUsageSyncRules.Reset(json.get("id").asString, json.get("at").asLong)
    private fun items(json: JsonObject) = json.entrySet().associate { (id, value) ->
        val array = value.asJsonArray
        id to ItemUse(array[0].asDouble, array[1].asInt, array[2].asLong)
    }
    private fun record(json: JsonObject) = ItemUsageSyncRules.Record(reset(json.getAsJsonObject("reset")), items(json.getAsJsonObject("items")))

    @Test fun constantsMatchTheVectors() {
        assertEquals(vectors.get("feature").asString, ItemUsageSyncRules.FEATURE)
        assertEquals(vectors.get("entityType").asString, ItemUsageSyncRules.ENTITY_TYPE)
        assertEquals(vectors.get("halfLifeMs").asLong, ItemUsage.HALF_LIFE_MS)
        assertEquals(vectors.get("minPublishMs").asLong, ItemUsageSyncRules.MIN_PUBLISH_MS)
        assertEquals(vectors.get("maxItems").asInt, ItemUsageSyncRules.MAX_ITEMS)
        assertTrue(SyncFeatures.ITEM_USAGE in SyncFeatures.ANNOUNCED)
        assertTrue(ItemUsageSyncRules.ENTITY_TYPE in SUPPORTED_ENTITY_TYPES)
    }

    @Test fun parsesTheVectorPayloads() {
        vectors.getAsJsonArray("parse").map { it.asJsonObject }.forEach { case ->
            val name = case.get("name").asString
            val plaintext = case.get("plaintext").asString
            if (case.get("valid").asBoolean) {
                val parsed = ItemUsageSyncRules.parsePayload(plaintext)
                assertEquals(name, record(case.getAsJsonObject("expected")), parsed)
                // What this build writes reads back the same.
                assertEquals(name, parsed, ItemUsageSyncRules.parsePayload(ItemUsageSyncRules.encodePayload(parsed).toString(Charsets.UTF_8)))
            } else assertThrows(name, IllegalArgumentException::class.java) { ItemUsageSyncRules.parsePayload(plaintext) }
        }
    }

    @Test fun picksTheLatestReset() {
        vectors.getAsJsonArray("newer").map { it.asJsonObject }.forEach { case ->
            assertEquals(case.get("name").asString, case.get("expected").asBoolean,
                ItemUsageSyncRules.newer(reset(case.getAsJsonObject("a")), reset(case.getAsJsonObject("b"))))
        }
    }

    @Test fun addsUpTheDevicesThatShareTheCurrentReset() {
        vectors.getAsJsonArray("combine").map { it.asJsonObject }.forEach { case ->
            val name = case.get("name").asString
            val peers = case.getAsJsonObject("peers").entrySet().associate { (device, value) -> device to record(value.asJsonObject) }
            val active = case.getAsJsonArray("active").map { it.asString }.toSet()
            val total = ItemUsageSyncRules.combine(record(case.getAsJsonObject("local")), peers, active, case.get("localDeviceId").asString)
            val expected = items(case.getAsJsonObject("expected"))
            assertEquals(name, expected.keys, total.keys)
            expected.forEach { (id, use) ->
                val got = requireNotNull(total[id])
                assertEquals("$name $id score", use.score, got.score, 1e-9)
                assertEquals("$name $id count", use.count, got.count)
                assertEquals("$name $id last", use.lastUsedAt, got.lastUsedAt)
            }
        }
    }

    @Test fun publishesWhenDue() {
        vectors.getAsJsonArray("publishDue").map { it.asJsonObject }.forEach { case ->
            assertEquals(case.get("name").asString, case.get("expected").asBoolean, ItemUsageSyncRules.publishDue(
                case.get("changedAt").asLong, case.get("publishedChange").asLong, case.get("resetId").asString,
                case.get("publishedReset").asString, case.get("publishedAt").asLong, case.get("now").asLong))
        }
    }

    @Test fun aRecordCarriesTheHighestScoresOnly() {
        val now = 1_790_000_000_000L
        val uses = (1..ItemUsageSyncRules.MAX_ITEMS + 5).associate { "id-$it" to ItemUse(it.toDouble(), 1, now) }
        val carried = ItemUsageSyncRules.payloadItems(uses, now)
        assertEquals(ItemUsageSyncRules.MAX_ITEMS, carried.size)
        assertFalse("id-1" in carried)
        assertTrue("id-${ItemUsageSyncRules.MAX_ITEMS + 5}" in carried)
    }

    @Test fun theGateNeedsTheFeatureFromEveryOtherActiveMember() {
        fun member(id: String, status: String = MemberStatus.ACTIVE.name) =
            SyncMembershipEntity("vault", id, "Device", "key", status, "phone", 1L, 1L)
        val members = listOf(member("phone"), member("pc"), member("gone", MemberStatus.REVOKED.name))
        assertTrue(ItemUsageSyncRules.gateOpen("phone", members, mapOf("pc" to listOf(ItemUsageSyncRules.FEATURE))))
        assertFalse(ItemUsageSyncRules.gateOpen("phone", members, mapOf("pc" to listOf(SyncFeatures.APPEARANCE))))
        assertFalse(ItemUsageSyncRules.gateOpen("phone", listOf(member("phone")), emptyMap()))
        assertFalse(ItemUsageSyncRules.gateOpen("tablet", members, mapOf("pc" to listOf(ItemUsageSyncRules.FEATURE))))
    }

    @Test fun onlyTheNewestRecordOfEachDeviceIsAdoptedFromASnapshot() {
        fun op(mutation: String, device: String, counter: Long, at: String, entity: String = device) = SyncOperationEntity(
            mutation, SYNC_FORMAT_VERSION, "vault", device, counter, "prev", ItemUsageSyncRules.ENTITY_TYPE, entity, "upsert", 0L,
            RecordVersion(mapOf(device to counter)).toJson(), at, "c", "n", "s", "h$mutation")
        val chosen = ItemUsageSyncRules.currentByDevice(listOf(
            op("1", "pc", 1, "2026-12-01T00:00:00Z"), op("2", "pc", 2, "2026-12-02T00:00:00Z"),
            op("3", "phone", 1, "2026-12-01T00:00:00Z"),
            // Someone else's record under another device's id is never taken.
            op("4", "pc", 3, "2026-12-03T00:00:00Z", entity = "phone")))
        assertEquals(mapOf("pc" to "2", "phone" to "3"), chosen.mapValues { it.value.mutationId })
    }

    @Test fun theFlameAndCountsUseTheTotal() {
        // USPS: 9 uses on the phone, 2 on the PC. The PC alone has fewer than 3 (MostUsedRule.MIN_USES).
        val now = 1_790_000_000_000L
        val usps = VaultEntry(id = "usps", type = EntryType.PASSWORD, title = "USPS", tertiaryValue = "https://reg.usps.com")
        val pcOwn = mapOf("usps" to ItemUse(2.0, 2, now))
        val phone = ItemUsageSyncRules.Record(ItemUsageSyncRules.Reset.NONE, mapOf("usps" to ItemUse(9.0, 9, now)))
        assertEquals(emptySet<String>(), mostUsedLogins(listOf(usps), UsageSnapshot(pcOwn, now)))
        val total = ItemUsageSyncRules.combine(ItemUsageSyncRules.Record(ItemUsageSyncRules.Reset.NONE, pcOwn),
            mapOf("phone" to phone), setOf("phone", "pc"), "pc")
        val snapshot = UsageSnapshot(total, now, pcOwn)
        assertEquals(setOf("usps"), mostUsedLogins(listOf(usps), snapshot))
        assertEquals(11, snapshot.count("usps"))
        assertEquals(2, snapshot.localCount("usps"))
    }
}
