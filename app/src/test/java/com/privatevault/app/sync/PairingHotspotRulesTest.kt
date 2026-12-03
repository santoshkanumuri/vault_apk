package com.privatevault.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import javax.crypto.AEADBadTagException

/** SYNC-6a: which pairing failures suggest a phone's hotspot, and where the button goes. */
class PairingHotspotRulesTest {
    @Test fun devicesThatCouldNotReachEachOtherGetTheHint() {
        assertTrue("connect timed out (wrapped)", PairingHotspotRules.suggest(IOException("timeout", SocketTimeoutException()), "connecting"))
        assertTrue(PairingHotspotRules.suggest(NoRouteToHostException(), "connecting"))
        assertTrue("no answer at all", PairingHotspotRules.suggest(ConnectException("failed to connect: ETIMEDOUT"), "connecting"))
        assertTrue(PairingHotspotRules.suggest(ConnectException(), "connecting"))
    }

    @Test fun aQrNobodyReachedGetsTheHint() {
        assertTrue("accept timed out", PairingHotspotRules.suggest(SocketTimeoutException(), "offering"))
        assertTrue(PairingHotspotRules.suggest(IllegalArgumentException("Pairing expired"), "offering"))
    }

    @Test fun failuresAfterTheDevicesConnectedDoNot() {
        assertFalse("the other device answered", PairingHotspotRules.suggest(ConnectException("ECONNREFUSED (Connection refused)"), "connecting"))
        assertFalse("a read stalled after connecting", PairingHotspotRules.suggest(SocketTimeoutException(), "confirm"))
        assertFalse(PairingHotspotRules.suggest(SocketTimeoutException(), "transferring"))
        assertFalse("a wrapped timeout after connecting", PairingHotspotRules.suggest(IOException("send", SocketTimeoutException()), "transferring"))
        assertFalse(PairingHotspotRules.suggest(IllegalArgumentException("Pairing expired"), "confirm"))
        assertFalse("wrong password", PairingHotspotRules.suggest(AEADBadTagException(), "connecting"))
        assertFalse(PairingHotspotRules.suggest(EOFException(), "transferring"))
        assertFalse(PairingHotspotRules.suggest(IllegalArgumentException("Codes did not match"), "confirm"))
        assertFalse(PairingHotspotRules.suggest(IllegalStateException(), "offering"))
    }

    @Test fun theButtonTriesTheHotspotScreenFirstAndWiFiLast() {
        val screens = PairingHotspotRules.hotspotScreens
        assertEquals("android.settings.TETHER_SETTINGS", screens.first().action)
        assertEquals("com.android.settings.TetherSettings", screens[1].className)
        assertEquals("android.settings.WIFI_SETTINGS", screens.last().action)
        assertTrue("an explicit screen names both its package and class",
            screens.all { (it.packageName == null) == (it.className == null) })
    }
}
