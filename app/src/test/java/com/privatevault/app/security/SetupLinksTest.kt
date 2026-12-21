package com.privatevault.app.security

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        assertTrue(SetupLinks.requested.value)
        assertEquals(link, SetupLinks.take(2_000))
        assertFalse(SetupLinks.requested.value)
        assertNull(SetupLinks.take(2_000))
    }

    @Test fun aStaleLinkIsDropped() {
        SetupLinks.offer(link, 0)
        assertTrue(SetupLinks.waiting(SetupLinks.MAX_AGE_MS))
        assertFalse(SetupLinks.waiting(SetupLinks.MAX_AGE_MS + 1))
        assertFalse(SetupLinks.requested.value)
        SetupLinks.offer(link, 0)
        assertNull(SetupLinks.take(SetupLinks.MAX_AGE_MS + 1))
        assertFalse(SetupLinks.requested.value)
    }

    @Test fun otherTextIsIgnoredAndANewerLinkWins() {
        SetupLinks.offer("https://example.com", 0)
        assertFalse(SetupLinks.requested.value)
        SetupLinks.offer(link, 0)
        SetupLinks.offer("otpauth://totp/Other:me?secret=JBSWY3DPEHPK3PXP", 10)
        assertEquals("otpauth://totp/Other:me?secret=JBSWY3DPEHPK3PXP", SetupLinks.take(20))
    }
}
