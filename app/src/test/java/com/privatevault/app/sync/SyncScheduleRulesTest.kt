package com.privatevault.app.sync

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Protocol `sync-schedule-v1`. The vector file is byte-identical in the Windows repository (`src-tauri/fixtures`). */
class SyncScheduleRulesTest {
    private val vectors: JsonObject = JsonParser.parseString(
        requireNotNull(javaClass.classLoader?.getResource("sync-vectors/sync-schedule-v1.json")).readText()).asJsonObject

    private fun cases(name: String) = vectors.getAsJsonArray(name).map { it.asJsonObject }

    private fun candidate(json: JsonObject) = SyncScheduleRules.Candidate(json.get("author").asString,
        json.get("hash").asString, SyncScheduleRules.Schedule(json.get("everyWindows").asInt, json.get("setAtMs").asLong))

    @Test fun constantsMatchTheVectors() {
        assertEquals(vectors.get("feature").asString, SyncScheduleRules.FEATURE)
        assertEquals(vectors.get("entityType").asString, SyncScheduleRules.ENTITY_TYPE)
        assertEquals(vectors.getAsJsonArray("everyChoices").map { it.asInt }, SyncWindows.EVERY_CHOICES)
        assertEquals(vectors.get("defaultEveryWindows").asInt, SyncScheduleRules.DEFAULT_EVERY)
        assertEquals(vectors.get("maxSetAtMs").asLong, SyncScheduleRules.MAX_SET_AT_MS)
    }

    @Test fun parsesTheVectorPayloads() {
        val parsed = cases("parse")
        assertTrue(parsed.count { it.get("valid").asBoolean } >= 5 && parsed.count { !it.get("valid").asBoolean } >= 20)
        parsed.forEach { case ->
            val name = case.get("name").asString
            val plaintext = case.get("plaintext").asString
            if (case.get("valid").asBoolean) {
                val schedule = SyncScheduleRules.parsePayload(plaintext)
                assertEquals(name, SyncScheduleRules.Schedule(case.get("everyWindows").asInt, case.get("setAtMs").asLong), schedule)
                // The decrypted bytes read the same as the text.
                assertEquals(name, schedule, SyncScheduleRules.parsePayload(plaintext.toByteArray(Charsets.UTF_8)))
                // What this build writes reads back the same.
                assertEquals(name, schedule,
                    SyncScheduleRules.parsePayload(SyncScheduleRules.encodePayload(schedule).toString(Charsets.UTF_8)))
                assertEquals(name, schedule, SyncScheduleRules.parsePayload(SyncScheduleRules.encodePayload(schedule)))
            } else {
                assertThrows(name, IllegalArgumentException::class.java) { SyncScheduleRules.parsePayload(plaintext) }
                assertThrows(name, IllegalArgumentException::class.java) {
                    SyncScheduleRules.parsePayload(plaintext.toByteArray(Charsets.UTF_8))
                }
            }
        }
    }

    @Test fun parsesTheVectorBytes() {
        val parsed = cases("parseBytes")
        assertTrue(parsed.any { it.get("valid").asBoolean } && parsed.count { !it.get("valid").asBoolean } >= 5)
        parsed.forEach { case ->
            val name = case.get("name").asString
            val hex = case.get("plaintextHex").asString
            val bytes = ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
            if (case.get("valid").asBoolean) assertEquals(name,
                SyncScheduleRules.Schedule(case.get("everyWindows").asInt, case.get("setAtMs").asLong),
                SyncScheduleRules.parsePayload(bytes))
            else assertThrows(name, IllegalArgumentException::class.java) { SyncScheduleRules.parsePayload(bytes) }
        }
    }

    @Test fun refusesWhatWindowsRefusesInTextThatIsAlreadyDecoded() {
        // A lone surrogate written as a character (not an escape) can't come from UTF-8 bytes, but text may hold one.
        assertThrows(IllegalArgumentException::class.java) {
            SyncScheduleRules.parsePayload("{\"syncSchedule\":{\"everyWindows\":1,\"setAtMs\":1},\"x\":\"\uD800\"}")
        }
        assertNull(SyncScheduleRules.read("v", "v", true, "{\"syncSchedule\":{\"everyWindows\":1,\"setAtMs\":1},\"x\":1e400}"))
    }

    @Test fun readsOnlyUpsertsOfTheVault() {
        cases("read").forEach { case ->
            val schedule = SyncScheduleRules.read(case.get("vaultId").asString, case.get("entityId").asString,
                case.get("upsert").asBoolean, case.get("plaintext").asString)
            assertEquals(case.get("name").asString, case.get("valid").asBoolean, schedule != null)
            val fromBytes = SyncScheduleRules.read(case.get("vaultId").asString, case.get("entityId").asString,
                case.get("upsert").asBoolean, case.get("plaintext").asString.toByteArray(Charsets.UTF_8))
            assertEquals(case.get("name").asString, schedule, fromBytes)
        }
    }

    @Test fun aLoneManagingDeviceWritesNothing() {
        // As on Windows (gate_open_for): at least one other active member, besides the feature gate.
        assertTrue(!SyncScheduleRules.hasOtherActive(emptyList(), "me"))
        assertTrue(!SyncScheduleRules.hasOtherActive(listOf("me"), "me"))
        assertTrue(SyncScheduleRules.hasOtherActive(listOf("me", "pc"), "me"))
    }

    @Test fun picksTheManagingDevicesNewestChange() {
        cases("current").forEach { case ->
            val name = case.get("name").asString
            val candidates = case.getAsJsonArray("candidates").map { candidate(it.asJsonObject) }
            val manager = case.get("manager").takeUnless { it.isJsonNull }?.asString
            val lastSeen = case.get("lastSeen").takeUnless { it.isJsonNull }?.asInt
            val expected = case.get("expectedHash").takeUnless { it.isJsonNull }?.asString
            assertEquals(name, expected, SyncScheduleRules.current(candidates, manager)?.hash)
            assertEquals(name, expected, SyncScheduleRules.current(candidates.reversed(), manager)?.hash)
            assertEquals(name, case.get("expectedEveryWindows").asInt, SyncScheduleRules.currentEvery(candidates, manager, lastSeen))
        }
    }

    @Test fun writesOnlyWhenEveryOtherDeviceAnnouncedIt() {
        cases("gate").forEach { case ->
            val others = case.getAsJsonArray("otherActive").map { it.asString }
            val announced = case.getAsJsonObject("announced").entrySet().associate { (device, list) ->
                device to list.asJsonArray.map { it.asString }
            }
            assertEquals(case.get("name").asString, case.getAsJsonArray("withoutFeature").map { it.asString },
                SyncScheduleRules.devicesWithoutFeature(others, announced))
        }
    }

    @Test fun encodesTheWireShape() {
        assertArrayEquals("{\"syncSchedule\":{\"everyWindows\":2,\"setAtMs\":1797456000000}}".toByteArray(Charsets.UTF_8),
            SyncScheduleRules.encodePayload(SyncScheduleRules.Schedule(2, 1_797_456_000_000L)))
    }

    @Test fun refusesOutOfRangeSchedules() {
        assertThrows(IllegalArgumentException::class.java) { SyncScheduleRules.Schedule(3, 1) }
        assertThrows(IllegalArgumentException::class.java) { SyncScheduleRules.Schedule(1, -1) }
        assertThrows(IllegalArgumentException::class.java) { SyncScheduleRules.Schedule(1, SyncScheduleRules.MAX_SET_AT_MS + 1) }
    }

    @Test fun aNewChoiceIsAlwaysLaterThanTheCurrentOne() {
        assertEquals(1_000L, SyncScheduleRules.nextSetAt(1_000L, null))
        assertEquals(1_000L, SyncScheduleRules.nextSetAt(1_000L, 500L))
        // This device's clock went back: the new choice still counts.
        assertEquals(5_001L, SyncScheduleRules.nextSetAt(1_000L, 5_000L))
        assertEquals(SyncScheduleRules.MAX_SET_AT_MS, SyncScheduleRules.nextSetAt(1_000L, SyncScheduleRules.MAX_SET_AT_MS))
        assertEquals(0L, SyncScheduleRules.nextSetAt(-7L, null))
    }

    @Test fun namesTheMinutes() {
        assertEquals(listOf(15L, 30L, 60L), SyncWindows.EVERY_CHOICES.map(SyncScheduleRules::minutes))
    }

    @Test fun aChoiceSharesItsWindowsWithEveryFasterDevice() {
        // A phone on any value wakes only at windows a phone on every faster value keeps too (SyncWindows.shouldJoin).
        for (index in -16L..16L) for (slow in SyncWindows.EVERY_CHOICES) {
            if (!SyncWindows.shouldJoin(index, 0, slow)) continue
            SyncWindows.EVERY_CHOICES.filter { it <= slow }.forEach { fast -> assertTrue(SyncWindows.shouldJoin(index, 0, fast)) }
        }
        assertNull(SyncScheduleRules.current(emptyList(), "x"))
    }
}
