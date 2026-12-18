package com.privatevault.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsPagesTest {
    @Test fun oldPageNamesOpenThePageThatHoldsTheirSettings() {
        assertEquals(SettingsPages.AUTOFILL, SettingsPages.canonical("Cards and NFC"))
        // The 1 week confirmation is a dialog on Lock & unlock now; its old page name opens that page.
        assertEquals(SettingsPages.SECURITY, SettingsPages.canonical(SettingsPages.CONFIRM_INTERVAL))
        assertEquals(SettingsPages.SECURITY, SettingsPages.canonical("Security"))
        assertEquals("Something new", SettingsPages.canonical("Something new"))
        assertNull(SettingsPages.canonical(null))
    }

    @Test fun backGoesOneLevelUp() {
        assertEquals(SettingsPages.IMPORT, SettingsPages.parent(SettingsPages.IMPORT_CODES))
        assertEquals(SettingsPages.ABOUT, SettingsPages.parent(SettingsPages.CHECK_FOR_UPDATES))
        // Recovery Kit and the Data pages are rows on the Settings list itself.
        assertNull(SettingsPages.parent(SettingsPages.RECOVERY_KIT))
        assertNull(SettingsPages.parent(SettingsPages.BACKUP))
        assertNull(SettingsPages.parent(null))
    }

    @Test fun pageNamesThatOtherScreensUseStayTheSame() {
        // Help, search, the Home banners, the picker resume and the Quick Settings tile open pages by these names.
        assertEquals("Security", SettingsPages.SECURITY)
        assertEquals("Autofill and codes", SettingsPages.AUTOFILL)
        assertEquals("Android devices", SettingsPages.DEVICES)
        assertEquals("Backup and import", SettingsPages.BACKUP)
        assertEquals("Import authenticator codes", SettingsPages.IMPORT_CODES)
        assertEquals("Check for updates", SettingsPages.CHECK_FOR_UPDATES)
    }
}
