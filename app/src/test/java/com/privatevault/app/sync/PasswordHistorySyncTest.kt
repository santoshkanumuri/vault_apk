package com.privatevault.app.sync

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.data.SyncOperationEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Protocol `password-history-v1`. The vector file (scripts/sync-vectors/password_history.py) is byte-identical in the Windows repository. */
class PasswordHistorySyncTest {
    private val vectors: JsonObject = JsonParser.parseString(
        requireNotNull(javaClass.classLoader?.getResource("sync-vectors/password-history-v1.json")).readText()).asJsonObject
    private val contentKey = vectors.get("contentKeyHex").asString.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val vaultId = vectors.get("vaultId").asString
    private val mutationId = vectors.get("mutationId").asString

    private fun history(json: JsonObject) = PasswordHistorySyncRules.History(json.get("clearedAt").asLong,
        json.getAsJsonArray("passwords").map { it.asJsonObject }.map {
            PasswordHistorySyncRules.Previous(it.get("password").asString, it.get("replacedAt").asLong)
        })

    private fun previous(vararg items: Pair<String, Long>) = items.map { PasswordHistorySyncRules.Previous(it.first, it.second) }

    @Test fun theVectorFileDescribesThisProtocol() {
        assertEquals(SyncFeatures.PASSWORD_HISTORY, vectors.get("feature").asString)
        assertEquals(PasswordHistorySyncRules.ENTITY_TYPE, vectors.get("entityType").asString)
        assertEquals(PasswordHistorySyncRules.ID_PREFIX, vectors.get("idPrefix").asString)
        assertEquals(PasswordHistorySyncRules.LIMIT, vectors.get("limit").asInt)
        assertEquals(PasswordHistorySyncRules.MAX_PASSWORD_CHARS, vectors.get("maxPasswordCodePoints").asInt)
        assertEquals(PasswordHistorySyncRules.MAX_ENTRY_ID_CHARS, vectors.get("maxEntryIdChars").asInt)
        assertEquals(PasswordHistorySyncRules.MAX_TIME, vectors.get("maxTime").asLong)
        assertTrue(SyncFeatures.PASSWORD_HISTORY in SyncFeatures.ANNOUNCED)
        assertTrue(PasswordHistorySyncRules.ENTITY_TYPE in SUPPORTED_ENTITY_TYPES)
        assertTrue(PasswordHistorySyncRules.ENTITY_TYPE in KeepSet.MERGED)
    }

    @Test fun entityIdsMatchTheVectors() {
        vectors.getAsJsonArray("entityIds").map { it.asJsonObject }.forEach {
            val entryId = it.get("entryId").asString
            assertEquals(entryId, it.get("entityId").asString, PasswordHistorySyncRules.entityId(contentKey, entryId))
        }
        assertTrue(PasswordHistorySyncRules.entityId(ByteArray(32), "login") != PasswordHistorySyncRules.entityId(contentKey, "login"))
    }

    @Test fun everyPayloadCaseDecryptsAndParsesOrIsRefused() {
        val cases = vectors.getAsJsonArray("cases").map { it.asJsonObject }
        assertEquals(23, cases.size)
        cases.forEach { case ->
            val name = case.get("name").asString
            val entityId = case.get("entityId").asString
            val delete = case.get("kind").asString == "delete"
            val change = SyncChangeRecord(SYNC_FORMAT_VERSION, vaultId, "device-a", 1, GENESIS_HASH, mutationId,
                PasswordHistorySyncRules.ENTITY_TYPE, entityId, if (delete) ChangeKind.DELETE else ChangeKind.UPSERT, 0,
                RecordVersion(mapOf("device-a" to 1L)), "2026-12-16T10:00:00Z", case.get("payloadCiphertext").asString,
                case.get("payloadNonce").asString, "signature", "hash")
            val plaintext = IncomingEntryChangeApplier.decryptBytes(change, contentKey).toString(Charsets.UTF_8)
            assertEquals(name, case.get("plaintext").asString, plaintext)
            val valid = case.get("valid").asBoolean
            if (delete) assertFalse(name, valid)
            else if (valid) {
                val expected = case.getAsJsonObject("expected")
                assertEquals(name, expected.get("entryId").asString to history(expected),
                    PasswordHistorySyncRules.parsePayload(plaintext, entityId, contentKey))
            } else assertThrows(name, IllegalArgumentException::class.java) {
                PasswordHistorySyncRules.parsePayload(plaintext, entityId, contentKey)
            }
        }
    }

    @Test fun mergesMatchTheVectorsInEitherOrderAndAgain() {
        vectors.getAsJsonArray("merges").map { it.asJsonObject }.forEach { case ->
            val name = case.get("name").asString
            val current = history(case.getAsJsonObject("current"))
            val incoming = history(case.getAsJsonObject("incoming"))
            val merged = history(case.getAsJsonObject("merged"))
            assertEquals(name, merged, PasswordHistorySyncRules.merge(current, incoming))
            assertEquals(name, merged, PasswordHistorySyncRules.merge(incoming, current))
            assertEquals(name, merged, PasswordHistorySyncRules.merge(merged, incoming))
        }
    }

    /** Every order in which a device can receive the story's changes ends at the same value. */
    @Test fun theStoryConvergesInEveryOrder() {
        val story = vectors.getAsJsonObject("story")
        val changes = story.getAsJsonArray("changes").map { it.asJsonObject }
        val after = changes.associate { it.get("id").asString to it.getAsJsonArray("after").map { a -> a.asString }.toSet() }
        val values = changes.associate { it.get("id").asString to history(it.getAsJsonObject("value")) }
        val converged = history(story.getAsJsonObject("converged"))
        var orders = 0
        fun walk(done: List<String>, value: PasswordHistorySyncRules.History) {
            if (done.size == changes.size) { orders++; assertEquals(done.toString(), converged, value); return }
            after.filter { (id, needs) -> id !in done && done.containsAll(needs) }.keys.forEach { id ->
                walk(done + id, PasswordHistorySyncRules.merge(value, values.getValue(id)))
            }
        }
        walk(emptyList(), PasswordHistorySyncRules.History())
        assertTrue(orders > 1)
    }

    @Test fun aPayloadReadsBackAsWritten() {
        val value = PasswordHistorySyncRules.normalize(1L, previous("a\"b\\c\n" to 3L, "zürich ✓" to 2L, "gone" to 1L))
        assertEquals(listOf("a\"b\\c\n", "zürich ✓"), value.passwords.map { it.password })
        val json = PasswordHistorySyncRules.payload("login-1", value).toString(Charsets.UTF_8)
        assertEquals("login-1" to value, PasswordHistorySyncRules.parseHistory(json))
        val entityId = PasswordHistorySyncRules.entityId(contentKey, "login-1")
        assertEquals("login-1" to value, PasswordHistorySyncRules.parsePayload(json, entityId, contentKey))
        assertThrows(IllegalArgumentException::class.java) {
            PasswordHistorySyncRules.parsePayload(json, PasswordHistorySyncRules.entityId(contentKey, "login-2"), contentKey)
        }
    }

    @Test fun normalizeKeepsTheTenNewestOncePerPassword() {
        val many = (1..12).map { PasswordHistorySyncRules.Previous("p$it", it.toLong()) } +
            PasswordHistorySyncRules.Previous("p12", 5L)
        val value = PasswordHistorySyncRules.normalize(0L, many)
        assertEquals((12 downTo 3).map { "p$it" }, value.passwords.map { it.password })
        assertEquals(12L, value.passwords.first().replacedAt)
        // A clear drops what was replaced at or before it, on every device.
        assertEquals(listOf("p12", "p11"), PasswordHistorySyncRules.normalize(10L, many).passwords.map { it.password })
    }

    @Test fun aSnapshotSettlesOnTheMergeOfEveryChangeAndItsLatestWriter() {
        fun op(hash: String, device: String, version: Map<String, Long>, at: String, kind: String = "upsert", entity: String = "e1") =
            SyncOperationEntity("m-$hash", SYNC_FORMAT_VERSION, vaultId, device, 1, GENESIS_HASH, PasswordHistorySyncRules.ENTITY_TYPE,
                entity, kind, 0, RecordVersion(version).toJson(), at, "c", "n", "s", hash)
        val values = mapOf(
            "a" to PasswordHistorySyncRules.History(0L, previous("p1" to 1000L)),
            "b" to PasswordHistorySyncRules.History(2500L, emptyList()),
            "c" to PasswordHistorySyncRules.History(0L, previous("p3" to 3000L, "p1" to 1000L)),
            "x" to PasswordHistorySyncRules.History(0L, previous("other" to 5L)))
        val operations = listOf(
            op("a", "phone", mapOf("phone" to 1L), "2026-12-16T10:00:00Z"),
            op("b", "phone", mapOf("phone" to 2L), "2026-12-16T10:05:00Z"),
            op("c", "pc", mapOf("phone" to 1L, "pc" to 1L), "2026-12-16T10:03:00Z"),
            op("bad", "pc", mapOf("pc" to 2L), "2026-12-16T10:09:00Z"),
            op("d", "pc", mapOf("pc" to 3L), "2026-12-16T10:10:00Z", kind = "delete"),
            op("x", "pc", mapOf("pc" to 1L), "2026-12-16T10:00:00Z", entity = "e2"))
        val choices = PasswordHistorySyncRules.current(operations) { operation ->
            values[operation.hash]?.let { "login-${operation.entityId}" to it } ?: throw IllegalArgumentException("unreadable")
        }.associateBy { it.entityId }
        val first = choices.getValue("e1")
        assertEquals("login-e1", first.entryId)
        assertEquals(PasswordHistorySyncRules.History(2500L, previous("p3" to 3000L)), first.history)
        // Of the changes nothing else includes (b and c), the later one.
        assertEquals("b", first.operation.hash)
        assertEquals(values.getValue("x"), choices.getValue("e2").history)
    }

    @Test fun receivedValuesFollowTheClockRuleOfTheVectors() {
        assertEquals(PasswordHistorySyncRules.MAX_AHEAD, vectors.get("maxAheadMillis").asLong)
        vectors.getAsJsonArray("received").map { it.asJsonObject }.forEach { case ->
            assertEquals(case.get("name").asString, history(case.getAsJsonObject("result")),
                PasswordHistorySyncRules.received(history(case.getAsJsonObject("value")), case.get("now").asLong))
        }
    }

    @Test fun stampsMatchTheVectors() {
        val stamps = vectors.getAsJsonObject("stamps")
        stamps.getAsJsonArray("replaced").map { it.asJsonObject }.forEach { case ->
            assertEquals(case.get("name").asString, case.get("result").asLong,
                PasswordHistorySyncRules.stampReplaced(case.get("now").asLong, case.get("clearedAt").asLong))
        }
        stamps.getAsJsonArray("clear").map { it.asJsonObject }.forEach { case ->
            assertEquals(case.get("name").asString, case.get("result").asLong, PasswordHistorySyncRules.stampClear(
                case.get("clearedAt").asLong, case.getAsJsonArray("replacedAt").map { PasswordHistorySyncRules.Previous("p", it.asLong) }))
        }
    }

    /** What a device writes is always readable everywhere, so no receiver ever has to set it aside. */
    @Test fun theWriterLeavesOutWhatReceiversRefuse() {
        vectors.getAsJsonArray("writable").map { it.asJsonObject }.forEach { case ->
            val name = case.get("name").asString
            val written = PasswordHistorySyncRules.writable(history(case.getAsJsonObject("value")))
            assertEquals(name, history(case.getAsJsonObject("result")), written)
            val json = PasswordHistorySyncRules.payload("login-1", written).toString(Charsets.UTF_8)
            assertEquals(name, "login-1" to written, PasswordHistorySyncRules.parseHistory(json))
        }
    }

    @Test fun aPasswordFromAPairedDeviceIsKeptOnlyAfterTheClearAndNotTooFarAhead() {
        val now = 1_700_000_000_000L
        assertTrue(PasswordHistorySyncRules.keepsReceived(now, now - 1, now))
        assertFalse("replaced at the clear", PasswordHistorySyncRules.keepsReceived(now - 1, now - 1, now))
        assertTrue(PasswordHistorySyncRules.keepsReceived(now + PasswordHistorySyncRules.MAX_AHEAD, 0L, now))
        assertFalse("more than a day ahead", PasswordHistorySyncRules.keepsReceived(now + PasswordHistorySyncRules.MAX_AHEAD + 1, 0L, now))
        assertEquals(PasswordHistorySyncRules.MAX_TIME, PasswordHistorySyncRules.limit(Long.MAX_VALUE))
    }

    @Test fun theGateNeedsEveryOtherActiveMember() {
        fun member(id: String, status: MemberStatus = MemberStatus.ACTIVE) =
            SyncMembershipEntity("v", id, id, "key", status.name, "me", 1, 1)
        val members = listOf(member("me"), member("pc"), member("old", MemberStatus.REVOKED))
        val all = listOf(SyncFeatures.APPEARANCE, SyncFeatures.PASSWORD_HISTORY)
        assertTrue(PasswordHistorySyncRules.gateOpen("me", members, mapOf("pc" to all)))
        assertFalse("an older PC", PasswordHistorySyncRules.gateOpen("me", members, mapOf("pc" to listOf(SyncFeatures.APPEARANCE))))
        assertFalse("a lone device never writes", PasswordHistorySyncRules.gateOpen("me", listOf(member("me")), emptyMap()))
        assertFalse("not a member", PasswordHistorySyncRules.gateOpen("gone", members, mapOf("pc" to all)))
    }
}
