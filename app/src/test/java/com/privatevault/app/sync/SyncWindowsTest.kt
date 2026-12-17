package com.privatevault.app.sync

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncWindowsTest {
    private val vectors = JsonParser.parseString(requireNotNull(
        javaClass.classLoader?.getResource("sync-vectors/sync-windows-v1.json")).readText()).asJsonObject

    @Test fun matchesTheSharedVectors() {
        assertEquals(SyncWindows.PERIOD_MS / 1000, vectors.get("period_seconds").asLong)
        assertEquals(SyncWindows.LISTEN_MS / 1000, vectors.get("listen_seconds").asLong)
        val cases = vectors.getAsJsonArray("cases").map { it.asJsonObject }
        assertEquals(30, cases.size)
        cases.forEach { case ->
            val vault = case.get("vault_id").asString
            val now = case.get("now_ms").asLong
            val name = "$vault at $now"
            assertEquals(name, case.get("offset_seconds").asInt, SyncWindows.offsetSeconds(vault))
            assertEquals(name, case.get("next_start_ms").asLong, SyncWindows.nextStartMs(vault, now))
            val open = case.get("open_window_start_ms")
            assertEquals(name, if (open.isJsonNull) null else open.asLong, SyncWindows.openWindowStartMs(vault, now))
        }
    }

    @Test fun aWindowOpensAtItsStartAndClosesAfterNinetySeconds() {
        val vault = "group"
        val start = SyncWindows.nextStartMs(vault, 1_797_456_000_000)
        assertEquals(start, SyncWindows.openWindowStartMs(vault, start))
        assertEquals(start, SyncWindows.openWindowStartMs(vault, start + SyncWindows.LISTEN_MS - 1))
        assertNull(SyncWindows.openWindowStartMs(vault, start + SyncWindows.LISTEN_MS))
        assertNull(SyncWindows.openWindowStartMs(vault, start - 1))
        // Exactly at a start, the next one is a whole period later.
        assertEquals(start + SyncWindows.PERIOD_MS, SyncWindows.nextStartMs(vault, start))
    }

    @Test fun everyDeviceOfAGroupGetsTheSameTimesAndGroupsSpreadOut() {
        val now = 1_797_456_123_456
        assertEquals(SyncWindows.nextStartMs("a", now), SyncWindows.nextStartMs("a", now))
        val offsets = (1..50).map { SyncWindows.offsetSeconds("vault-$it") }.toSet()
        assertTrue(offsets.size > 40)
        offsets.forEach { assertTrue(it in 0 until 900) }
    }

    @Test fun afterFourEmptyWindowsAPhoneWakesForEveryFourthWindowOnly() {
        (0 until SyncWindows.BACKOFF_AFTER).forEach { missed -> (0L..7L).forEach { assertTrue(SyncWindows.shouldJoin(it, missed)) } }
        assertTrue(SyncWindows.shouldJoin(8, 4))
        assertFalse(SyncWindows.shouldJoin(9, 4))
        assertFalse(SyncWindows.shouldJoin(-3, 10))
        assertTrue(SyncWindows.shouldJoin(-4, 10))
        val vault = "group"
        val now = 1_797_456_123_456
        val joined = SyncWindows.nextJoinedStartMs(vault, now, 9)
        assertEquals(0L, Math.floorMod(SyncWindows.index(vault, joined), SyncWindows.BACKOFF_EVERY))
        assertTrue(joined > now && joined - now <= SyncWindows.PERIOD_MS * SyncWindows.BACKOFF_EVERY)
        assertEquals(SyncWindows.nextStartMs(vault, now), SyncWindows.nextJoinedStartMs(vault, now, 0))
    }

    @Test fun aPhoneSetToThirtyMinutesOrAnHourWakesInWindowsEveryDeviceShares() {
        val vault = "group"
        val now = 1_797_456_123_456
        (0L..15L).forEach { index ->
            // A slower phone's windows are always windows a faster one keeps, so devices on different settings meet.
            if (SyncWindows.shouldJoin(index, 0, 4)) assertTrue(SyncWindows.shouldJoin(index, 0, 2))
            if (SyncWindows.shouldJoin(index, 0, 2)) assertTrue(SyncWindows.shouldJoin(index, 0, 1))
        }
        listOf(1, 2, 4).forEach { every ->
            val next = SyncWindows.nextJoinedStartMs(vault, now, 0, every)
            assertEquals(0L, Math.floorMod(SyncWindows.index(vault, next), every.toLong()))
            assertTrue(next > now && next - now <= SyncWindows.PERIOD_MS * every)
        }
        // Backing off on top of an hour stays hourly; an unknown setting counts as every window.
        assertEquals(SyncWindows.nextJoinedStartMs(vault, now, 0, 4), SyncWindows.nextJoinedStartMs(vault, now, 9, 4))
        assertEquals(SyncWindows.nextStartMs(vault, now), SyncWindows.nextJoinedStartMs(vault, now, 0, 3))
    }

    @Test fun anAlarmIsOnTimeOnlyWhileAWindowItJoinsIsOpen() {
        val vault = "6f1c8a52-3c1e-4b8e-9a51-0d2f7f0c9e11"
        val start = SyncWindows.startOf(vault, 400)
        assertTrue(SyncWindows.alarmOnTime(vault, start, 0))
        assertTrue(SyncWindows.alarmOnTime(vault, start + SyncWindows.LISTEN_MS - 1, 0))
        // Delivered after the window closed (an inexact alarm while the phone slept): no miss toward the backoff.
        assertFalse(SyncWindows.alarmOnTime(vault, start + SyncWindows.LISTEN_MS, 0))
        assertFalse(SyncWindows.alarmOnTime(vault, start + 10 * 60_000L, 0))
        // Open, but a window this phone doesn't join: every 30 minutes skips odd windows, the backoff all but every fourth.
        assertFalse(SyncWindows.alarmOnTime(vault, SyncWindows.startOf(vault, 401), 0, every = 2))
        assertTrue(SyncWindows.alarmOnTime(vault, SyncWindows.startOf(vault, 402), 0, every = 2))
        assertFalse(SyncWindows.alarmOnTime(vault, SyncWindows.startOf(vault, 402), SyncWindows.BACKOFF_AFTER))
    }
}
