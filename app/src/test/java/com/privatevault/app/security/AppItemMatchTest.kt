package com.privatevault.app.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppItemMatchTest {
    private data class Item(val id: String, val title: String, val website: String = "", val signatures: String = "",
        val linkedApps: String = "")

    private fun pick(items: List<Item>, packageName: String?, label: String?) =
        AppItemMatch.pick(items, packageName, label) { AppItemMatch.ItemFields(it.title, it.website, it.signatures, it.linkedApps) }.map { it.id }

    @Test fun theAppsWordsComeFromItsLabelAndItsCompany() {
        assertEquals(setOf("splitwise"), AppItemMatch.appWords("com.splitwise.android", "Splitwise"))
        assertEquals(setOf("steam", "valvesoftware"), AppItemMatch.appWords("com.valvesoftware.android.steam.community", "Steam"))
        // "Bank" alone says nothing: it would match every bank's card.
        assertEquals(setOf("hdfc", "snapwork"), AppItemMatch.appWords("com.snapwork.hdfc", "HDFC Bank"))
        assertFalse("bank" in AppItemMatch.appWords("com.snapwork.hdfc", "HDFC Bank"))
        assertEquals(setOf("bbc", "iplayer"), AppItemMatch.appWords("uk.co.bbc.iplayer", "iPlayer"))
    }

    @Test fun websiteHostsGiveTheirNamesNotTheirEndings() {
        assertEquals(setOf("steampowered"), AppItemMatch.hostWords("https://store.steampowered.com/login"))
        assertEquals(setOf("splitwise"), AppItemMatch.hostWords("splitwise.com"))
        assertEquals(emptySet<String>(), AppItemMatch.hostWords("android://abc@com.splitwise.android/"))
    }

    @Test fun aLoginLinkedToThePackageComesFirst() {
        val items = listOf(
            Item("named", "Splitwise"),
            Item("other", "GitHub", "https://github.com"),
            Item("signed", "My expenses", signatures = "com.splitwise.android=abc123"),
            Item("saved", "Expenses", website = "android://hash@com.splitwise.android/"),
        )
        assertEquals(listOf("signed", "saved", "named"), pick(items, "com.splitwise.android", "Splitwise"))
    }

    @Test fun linkedAppsCount() {
        assertTrue(AppItemMatch.linkedTo("com.discord", "", "", "org.example\ncom.discord"))
        assertFalse(AppItemMatch.linkedTo("com.discord", "", "", "com.discordx"))
        assertFalse(AppItemMatch.linkedTo("com.discord", "android://h@com.discord.beta/", "", ""))
        assertFalse(AppItemMatch.linkedTo("", "", "=x", ""))
    }

    @Test fun cardsAndQuestionsMatchByName() {
        val cards = listOf(Item("visa", "Axis Visa"), Item("hdfc", "HDFC Millennia"), Item("sbi", "SBI Bank card"))
        assertEquals(listOf("hdfc"), pick(cards, "com.snapwork.hdfc", "HDFC Bank"))
    }

    @Test fun nothingMatchesWithoutAnAppOrWhenNamesDiffer() {
        val items = listOf(Item("a", "GitHub", "https://github.com"), Item("b", "Netflix"))
        assertEquals(emptyList<String>(), pick(items, null, null))
        assertEquals(emptyList<String>(), pick(items, "com.splitwise.android", "Splitwise"))
        // Generic words never match on their own.
        assertEquals(emptyList<String>(), pick(listOf(Item("c", "Work account")), "com.example.work", "Work"))
    }

    @Test fun theGroupHoldsAtMostThree() {
        val items = (1..5).map { Item("s$it", "Steam $it") }
        assertEquals(listOf("s1", "s2", "s3"), pick(items, "com.valvesoftware.android.steam.community", "Steam"))
    }
}
