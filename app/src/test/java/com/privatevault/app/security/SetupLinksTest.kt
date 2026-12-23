package com.privatevault.app.security

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupLinksTest {
    private val link = "otpauth://totp/GitHub:octocat?secret=JBSWY3DPEHPK3PXP&issuer=GitHub"

    @After fun reset() = SetupLinks.clear()

    @Test fun onlyTotpSetupLinksCount() {
        assertTrue(SetupLinks.isSetupLink(link))
        assertTrue(SetupLinks.isSetupLink("  OTPAUTH://TOTP/x?secret=A  "))
        assertFalse(SetupLinks.isSetupLink("otpauth://hotp/x?secret=A&counter=1"))
        assertFalse(SetupLinks.isSetupLink("otpauth-migration://offline?data=abc"))
        assertFalse(SetupLinks.isSetupLink("https://example.com/otpauth://totp/"))
        assertFalse(SetupLinks.isSetupLink("JBSWY3DPEHPK3PXP"))
        assertFalse(SetupLinks.isSetupLink("otpauth://totp/" + "a".repeat(5000)))
    }

    @Test fun aLinkIsHandedOverOnce() {
        SetupLinks.offer(link, 1_000)
        assertNotEquals(SetupLinks.NONE, SetupLinks.requested.value)
        assertEquals(link, SetupLinks.take(2_000))
        assertEquals(SetupLinks.NONE, SetupLinks.requested.value)
        assertNull(SetupLinks.take(2_000))
    }

    @Test fun aStaleLinkIsDropped() {
        SetupLinks.offer(link, 0)
        assertTrue(SetupLinks.waiting(SetupLinks.MAX_AGE_MS))
        assertFalse(SetupLinks.waiting(SetupLinks.MAX_AGE_MS + 1))
        assertEquals(SetupLinks.NONE, SetupLinks.requested.value)
        SetupLinks.offer(link, 0)
        assertNull(SetupLinks.take(SetupLinks.MAX_AGE_MS + 1))
        assertEquals(SetupLinks.NONE, SetupLinks.requested.value)
    }

    @Test fun otherTextIsIgnoredAndANewerLinkWins() {
        SetupLinks.offer("https://example.com", 0)
        assertEquals(SetupLinks.NONE, SetupLinks.requested.value)
        SetupLinks.offer(link, 0)
        SetupLinks.offer("otpauth://totp/Other:me?secret=JBSWY3DPEHPK3PXP", 10)
        assertEquals("otpauth://totp/Other:me?secret=JBSWY3DPEHPK3PXP", SetupLinks.take(20))
    }

    @Test fun tappingTheSameLinkAgainIsANewSignal() {
        SetupLinks.offer(link, 0)
        val first = SetupLinks.requested.value
        SetupLinks.offer(link, 10)
        assertNotEquals(first, SetupLinks.requested.value)
        // Keep editing drops it; the next tap is news again.
        SetupLinks.clear()
        assertNull(SetupLinks.take(20))
        SetupLinks.offer(link, 30)
        assertNotEquals(SetupLinks.NONE, SetupLinks.requested.value)
        assertNotEquals(first, SetupLinks.requested.value)
    }

    @Test fun aLinkStaysWhileItsQuestionIsOpen() {
        SetupLinks.offer(link, 0)
        val id = SetupLinks.requested.value
        assertEquals(link, SetupLinks.pickUp(10))
        assertEquals(id, SetupLinks.requested.value)
        assertEquals(link, SetupLinks.take(20))
        assertNull(SetupLinks.pickUp(30))
        SetupLinks.offer(link, 0)
        assertNull(SetupLinks.pickUp(SetupLinks.MAX_AGE_MS + 1))
        assertEquals(SetupLinks.NONE, SetupLinks.requested.value)
    }

    @Test fun aLockDropsOnlyALinkTheVaultHadTakenUp() {
        // Arrived as the vault locks (coming back from the browser too late): kept for the unlock.
        SetupLinks.offer(link, 0)
        SetupLinks.vaultLocked()
        assertEquals(link, SetupLinks.pickUp(10))
        SetupLinks.vaultLocked()
        assertNull(SetupLinks.pickUp(20))
        // A newer link after the question is not the one that was taken up.
        SetupLinks.offer(link, 30); SetupLinks.pickUp(40); SetupLinks.offer(link, 50)
        SetupLinks.vaultLocked()
        assertEquals(link, SetupLinks.take(60))
    }
}
