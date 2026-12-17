package com.privatevault.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.privatevault.app.sync.KnownSyncNetworks.WindowRun
import java.time.ZoneId

class SyncWindowStatusTextTest {
    private val text = SyncWindowStatusText

    @Test fun theNextCheckSaysAboutWhenAlarmsCanComeLate() {
        assertEquals("Next background check at 3:47 PM, on Wi-Fi.", text.nextCheck("3:47 PM", exact = true))
        assertEquals("Next background check about 3:47 PM, on Wi-Fi.", text.nextCheck("3:47 PM", exact = false))
        assertEquals("Next background check at 15:47, on Wi-Fi.", text.nextCheck("15:47", exact = true))
    }

    @Test fun anUnknownWifiSaysWhenChecksStartInsteadOfATime() {
        assertEquals("Next background check at 3:47 PM, on Wi-Fi.", text.nextLine("3:47 PM", true, WindowRun.RUN))
        assertEquals("Next background check about 3:47 PM, on Wi-Fi.", text.nextLine("3:47 PM", false, WindowRun.NO_LOCAL_NETWORK))
        assertEquals("Background checks start on this Wi-Fi after your devices sync here once. " +
            "Open Nuvori near your other device or tap Sync now.", text.nextLine("3:47 PM", true, WindowRun.UNKNOWN_NETWORK))
        // No check set (checks off, nothing paired): no line at all, on any network.
        assertEquals(null, text.nextLine(null, true, WindowRun.UNKNOWN_NETWORK))
        assertEquals(null, text.nextLine(null, true, WindowRun.RUN))
    }

    @Test fun theLastCheckNamesWhatItReached() {
        assertEquals("Last background check 3:32 PM, reached Office PC.", text.lastCheck("3:32 PM", listOf("Office PC")))
        assertEquals("Last background check 3:32 PM, no device answered.", text.lastCheck("3:32 PM", emptyList()))
        assertEquals("Last background check 3:32 PM, reached Office PC and Pixel.",
            text.lastCheck("3:32 PM", listOf("Office PC", "Pixel")))
        assertEquals("Last background check 3:32 PM, reached Office PC and 2 other devices.",
            text.lastCheck("3:32 PM", listOf("Office PC", "Pixel", "Tablet")))
    }

    @Test fun devicesNoLongerKnownAreADeviceOnce() {
        val names = mapOf("a" to "Office PC", "b" to "Pixel", "blank" to "  ")
        assertEquals(listOf("Office PC", "Pixel"), text.reachedNames(listOf("a", "b")) { names[it] })
        assertEquals(listOf("Office PC", "a device"), text.reachedNames(listOf("gone", "a", "other", "blank")) { names[it] })
        assertEquals(listOf("a device"), text.reachedNames(listOf("gone")) { names[it] })
        assertEquals(emptyList<String>(), text.reachedNames(emptyList()) { names[it] })
    }

    @Test fun reachedDevicesRoundTripThroughPreferences() {
        val ids = listOf("8c1e-1", "4f2a-2", "8c1e-1", " ", "bad\nid")
        assertEquals(listOf("8c1e-1", "4f2a-2"), text.decodeReached(text.encodeReached(ids)))
        assertEquals("", text.encodeReached(emptyList()))
        assertEquals(emptyList<String>(), text.decodeReached(""))
        assertEquals(emptyList<String>(), text.decodeReached(null))
    }

    @Test fun aCheckEarlierTodayShowsTheTimeAlone() {
        val zone = ZoneId.of("America/New_York")
        val now = 1_797_456_347_000L // 4:25 PM in New York
        assertTrue(text.sameDay(now - 60 * 60 * 1000, now, zone))
        assertFalse(text.sameDay(now - 24 * 60 * 60 * 1000, now, zone))
        // Midnight local time divides the days, not UTC.
        val utc = ZoneId.of("UTC")
        val beforeMidnight = java.time.ZonedDateTime.of(2026, 12, 16, 23, 59, 0, 0, zone).toInstant().toEpochMilli()
        val afterMidnight = beforeMidnight + 2 * 60 * 1000
        assertFalse(text.sameDay(beforeMidnight, afterMidnight, zone))
        assertTrue(text.sameDay(beforeMidnight, afterMidnight, utc))
    }

    @Test fun theClockWarningMatchesWindows() {
        assertEquals("Turn on Set time automatically in Android settings so background checks line up with your other devices.",
            text.CLOCK_WARNING)
    }
}
