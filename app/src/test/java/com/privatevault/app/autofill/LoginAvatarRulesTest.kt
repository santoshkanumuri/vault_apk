package com.privatevault.app.autofill

import org.junit.Assert.assertEquals
import org.junit.Test

class LoginAvatarRulesTest {
    @Test fun theSiteIconComesFirstThenTheBrandThenTheLetter() {
        assertEquals(LoginAvatarRules.Source.SYNCED, LoginAvatarRules.source(websiteIcons = true, synced = true, builtIn = true))
        assertEquals(LoginAvatarRules.Source.BUILT_IN, LoginAvatarRules.source(websiteIcons = true, synced = false, builtIn = true))
        assertEquals(LoginAvatarRules.Source.LETTER, LoginAvatarRules.source(websiteIcons = true, synced = false, builtIn = false))
    }

    @Test fun websiteIconsOffMeansTheLetter() {
        assertEquals(LoginAvatarRules.Source.LETTER, LoginAvatarRules.source(websiteIcons = false, synced = true, builtIn = true))
    }

    /** The values Windows (`hashIndex`, `monogram`) and the extension (avatar.js) give for the same titles. */
    @Test fun letterAndTintMatchWindowsAndTheExtension() {
        val expected = listOf("GitHub" to (3 to "G"), "Work mail" to (2 to "W"), "https://example.com" to (4 to "E"),
            "Bank of America" to (5 to "B"), "Netflix" to (4 to "N"), "a".repeat(400) to (0 to "A"), "Ünïcode" to (4 to "Ü"))
        for ((title, value) in expected) {
            assertEquals(title, value.first, LoginAvatarRules.tintIndex(title))
            assertEquals(title, value.second, LoginAvatarRules.monogram(title))
        }
        assertEquals(LoginAvatarRules.tintIndex("GitHub"), LoginAvatarRules.tintIndex("github"))
        assertEquals("?", LoginAvatarRules.monogram("  "))
    }

    @Test fun tintsFollowTheDropdownsTheme() {
        assertEquals(0xFFDCEBFF.toInt() to 0xFF0F2F4F.toInt(), LoginAvatarRules.tint(1, night = false))
        assertEquals(0xFF152D43.toInt() to 0xFFBFE0FF.toInt(), LoginAvatarRules.tint(1, night = true))
        assertEquals(LoginAvatarRules.tint(0, night = false), LoginAvatarRules.tint(6, night = false))
    }

    @Test fun logosStaySmallEnoughForOneFillAnswer() {
        assertEquals(true, LoginAvatarRules.logoFits(4_000, used = 0))
        assertEquals(false, LoginAvatarRules.logoFits(LoginAvatarRules.MAX_LOGO_BYTES + 1, used = 0))
        assertEquals(false, LoginAvatarRules.logoFits(0, used = 0))
        assertEquals(true, LoginAvatarRules.logoFits(4_000, used = LoginAvatarRules.MAX_STRIP_BYTES - 4_000))
        assertEquals(false, LoginAvatarRules.logoFits(4_000, used = LoginAvatarRules.MAX_STRIP_BYTES - 3_999))
    }

    @Test fun theAvatarIsThirtyTwoDpAndAtMostNinetySixPixels() {
        assertEquals(32, LoginAvatarRules.sidePx(1f))
        assertEquals(84, LoginAvatarRules.sidePx(2.625f))
        assertEquals(96, LoginAvatarRules.sidePx(4f))
        assertEquals(32, LoginAvatarRules.sidePx(0f))
    }
}
