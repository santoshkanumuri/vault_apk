package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ImportedCodesTest {
    private val key = "JBSWY3DPEHPK3PXP"

    @Test fun namesUnsupportedKindsOfCode() {
        assertEquals(CodeSkipReason.HOTP, unsupportedCodeType("otpauth://hotp/Bank:me?secret=$key&counter=1"))
        assertEquals(CodeSkipReason.STEAM, unsupportedCodeType("steam://$key"))
        assertEquals(CodeSkipReason.STEAM, unsupportedCodeType("otpauth://totp/Steam:me?secret=$key&encoder=steam"))
        assertEquals(CodeSkipReason.OTHER_TYPE, unsupportedCodeType("otpauth://motp/Bank:me?secret=$key"))
        assertNull(unsupportedCodeType("otpauth://totp/Bank:me?secret=$key"))
        assertNull(unsupportedCodeType(key))
    }

    @Test fun readsLinksAndBareKeysAndNamesThemAfterTheLogin() {
        val link = readLoginCode("otpauth://totp/Mail:me@example.com?secret=$key&issuer=Mail&digits=8&period=60", "Mail login", "other")
        val linkSetup = (link as LoginCode.Ready).setup
        assertEquals("Mail", linkSetup.issuer)
        assertEquals("me@example.com", linkSetup.account)
        assertEquals(8, linkSetup.digits)
        assertEquals(60, linkSetup.period)

        val bare = (readLoginCode(" jbsw y3dp ehpk 3pxp ", "Bank", "me") as LoginCode.Ready).setup
        assertEquals("Bank", bare.issuer)
        assertEquals("me", bare.account)
        assertEquals(key, bare.secret)
        assertEquals("SHA1", bare.algorithm)
        assertEquals(6, bare.digits)
        assertEquals(30, bare.period)

        // No username: the login's name stands in for the account.
        assertEquals("Bank", (readLoginCode(key, "Bank", "") as LoginCode.Ready).setup.account)
        assertNull(readLoginCode("  ", "Bank", "me"))
    }

    @Test fun linksWithoutAnAccountOrWithAnotherLabelIssuerTakeTheLoginsNames() {
        val noAccount = (readLoginCode("otpauth://totp/?secret=$key&issuer=Shop", "Shop login", "me") as LoginCode.Ready).setup
        assertEquals("Shop", noAccount.issuer)
        assertEquals("me", noAccount.account)

        val otherIssuer = (readLoginCode("otpauth://totp/Google:me?secret=$key&issuer=Gmail", "Mail", "me") as LoginCode.Ready).setup
        assertEquals("Gmail", otherIssuer.issuer)
        assertEquals("me", otherIssuer.account)

        // A link with no issuer at all takes the login's name.
        val noIssuer = (readLoginCode("otpauth://totp/me?secret=$key", "Forum", "me") as LoginCode.Ready).setup
        assertEquals("Forum", noIssuer.issuer)
    }

    @Test fun skipsWhatCannotBecomeACodeWithAReason() {
        assertEquals(CodeSkipReason.HOTP, (readLoginCode("otpauth://hotp/A:b?secret=$key&counter=0", "A", "b") as LoginCode.Skipped).reason)
        assertEquals(CodeSkipReason.STEAM, (readLoginCode("steam://ABCDEFGH", "A", "b") as LoginCode.Skipped).reason)
        assertEquals(CodeSkipReason.UNREADABLE, (readLoginCode("not a key", "A", "b") as LoginCode.Skipped).reason)
        assertEquals(CodeSkipReason.UNREADABLE, (readLoginCode("otpauth://totp/A:b?secret=$key&algorithm=MD5", "A", "b") as LoginCode.Skipped).reason)
        assertEquals(CodeSkipReason.UNREADABLE, (readLoginCode("ABC", "A", "b") as LoginCode.Skipped).reason)
    }

    @Test fun neverShowsTheSetupKey() {
        val values = listOf(readLoginCode(key, "A", "b"), readLoginCode("otpauth://hotp/A:b?secret=$key", "A", "b"))
        assertFalse(values.toString().contains(key))
        assertEquals("A:b", codeLineLabel("otpauth://hotp/A:b?secret=$key"))
        assertEquals("", codeLineLabel(key))
    }
}
