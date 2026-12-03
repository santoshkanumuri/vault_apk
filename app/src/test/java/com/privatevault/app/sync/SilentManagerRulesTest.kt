package com.privatevault.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a device that doesn't manage the group sees "Mark ‹phone› as lost" on the managing device's card ([SilentManagerRules]). */
class SilentManagerRulesTest {
    private val now = 1_790_000_000_000L
    private val hour = 60 * 60 * 1000L
    private val day = 24 * hour

    private fun offer(deviceId: String = "manager", local: String? = "tablet", manager: String? = "manager",
        markedLost: Boolean = false, contactAgo: Long? = 8 * day, exchangeAgo: Long? = 8 * day) =
        SilentManagerRules.offerMarkLost(deviceId, local, manager, markedLost,
            contactAgo?.let { now - it } ?: 0L, exchangeAgo?.let { now - it } ?: 0L, now)

    @Test fun sevenDaysIsTheLimit() {
        assertEquals(7 * day, SilentManagerRules.SILENT_AFTER_MS)
    }

    @Test fun aManagingDeviceSilentForMoreThanAWeekIsOffered() {
        assertTrue(offer())
        assertTrue(offer(contactAgo = 30 * day, exchangeAgo = 40 * day))
        assertTrue(offer(contactAgo = 7 * day + 1, exchangeAgo = null))
    }

    @Test fun exactlySevenDaysOrLessIsNotSilent() {
        assertFalse(offer(contactAgo = 7 * day, exchangeAgo = 7 * day))
        assertFalse(offer(contactAgo = 6 * day, exchangeAgo = 9 * day))
        assertFalse(offer(contactAgo = hour, exchangeAgo = null))
    }

    @Test fun aRecentGoogleDriveReportCountsAsContact() {
        // A Drive progress report moves the exchange time ([LockedSyncStore.recordPeerSeen]); the later time wins.
        assertFalse(offer(contactAgo = 20 * day, exchangeAgo = day))
        assertFalse(offer(contactAgo = day, exchangeAgo = 20 * day))
    }

    @Test fun aManagingDeviceNeverHeardFromIsNotSilent() {
        // Right after pairing, or before contact times were recorded: Leave the group still offers Mark as lost.
        assertFalse(offer(contactAgo = null, exchangeAgo = null))
        assertFalse(SilentManagerRules.silent(0L, now))
    }

    @Test fun aClockThatWentBackIsNotSilent() {
        assertFalse(offer(contactAgo = -10 * day, exchangeAgo = -10 * day))
        assertFalse(SilentManagerRules.silent(now + day, now))
    }

    @Test fun onlyTheManagingDevicesCardOnADeviceThatDoesNotManage() {
        assertFalse(offer(deviceId = "phone"))
        // The managing device itself keeps Remove on the other cards and never marks itself as lost.
        assertFalse(offer(local = "manager"))
        assertFalse(offer(local = null))
        assertFalse(offer(manager = null))
    }

    @Test fun notOfferedAgainOnceMarkedAsLost() {
        assertFalse(offer(markedLost = true))
    }
}
