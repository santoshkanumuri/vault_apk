package com.privatevault.app.forms

import com.privatevault.app.security.TotpSetup
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupLinkRulesTest {
    private val link = TotpSetup("GitHub", "octocat", "JBSWY3DPEHPK3PXP", "SHA1", 6, 30)
    private fun replaces(service: String = "", account: String = "", key: String = "", algorithm: String = "SHA1",
        digits: String = "6", period: String = "30", link: TotpSetup = this.link) =
        replacesTypedCode(link, service, account, key, algorithm, digits, period)

    @Test fun anEmptyAddCodeIsFilledWithoutAsking() {
        assertFalse(replaces())
        assertFalse(replaces(service = "  "))
    }

    @Test fun anythingTypedThatTheLinkWouldReplaceAsks() {
        assertTrue(replaces(service = "GitLab"))
        assertTrue(replaces(account = "someone"))
        assertTrue(replaces(key = "JBSWY3DP"))
        assertTrue(replaces(digits = "8"))
        assertTrue(replaces(algorithm = "SHA256"))
        assertTrue(replaces(period = ""))
    }

    @Test fun theSameLinkAgainDoesNotAsk() {
        assertFalse(replaces("GitHub", "octocat", "JBSWY3DPEHPK3PXP"))
        assertFalse(replaces("GitHub ", "octocat", "jbsw y3dp ehpk 3pxp"))
        val unusual = TotpSetup("", "octocat", "JBSWY3DPEHPK3PXP", "SHA256", 8, 60)
        assertFalse(replaces("octocat", "octocat", "JBSWY3DPEHPK3PXP", "SHA256", "8", "60", unusual))
        // Usual settings weren't typed, so an unusual link may change them.
        assertFalse(replaces("octocat", "octocat", "JBSWY3DPEHPK3PXP", link = unusual))
    }
}
