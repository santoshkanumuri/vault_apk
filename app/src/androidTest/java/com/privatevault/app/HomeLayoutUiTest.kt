package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.EntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Home & bottom bar: the first run's question, the Settings page, and what Home and More then show. */
class HomeLayoutUiTest {
    @get:Rule val compose = createComposeRule()

    private fun tile(name: String) = compose.onNode(hasText(name) and isToggleable())

    private fun firstRun(saved: HomeLayout = HomeLayout()): () -> HomeLayout? {
        var chosen: HomeLayout? = null
        compose.setContent { MaterialTheme { HomeLayoutSetupScreen(saved, onBack = {}) { chosen = it } } }
        return { compose.runOnIdle { chosen } }
    }

    private fun settings(start: HomeLayout): () -> HomeLayout {
        val layout = mutableStateOf(start)
        compose.setContent {
            MaterialTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    HomeLayoutPage(layout.value, onReset = { layout.value = HomeLayout() }) { layout.value = it }
                }
            }
        }
        return { compose.runOnIdle { layout.value } }
    }

    @Test fun continueAloneKeepsTheStandardLayout() {
        val chosen = firstRun()
        compose.onNodeWithText("Continue").performClick()
        assertTrue(chosen()!!.isStandard)
    }

    @Test fun onlyPasswordsAndNotes() {
        val chosen = firstRun()
        compose.onNodeWithText("Only what I use").performScrollTo().performClick()
        compose.onNodeWithText("Continue").assertIsNotEnabled()
        tile("Passwords").performScrollTo().performClick()
        tile("Notes").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Bottom bar: Home, Passwords, Notes, More").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Continue").assertIsEnabled().performClick()
        assertEquals(HomeLayoutRules.only(setOf(HomePlace.PASSWORDS, HomePlace.NOTES)), chosen())
    }

    @Test fun theBarCanBeArrangedOnTheFirstRun() {
        val chosen = firstRun()
        compose.onNodeWithText("Only what I use").performScrollTo().performClick()
        listOf("Cards", "PINs").forEach { tile(it).performScrollTo().performClick() }
        compose.onNodeWithText("Change the bottom bar").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Move PINs up").performScrollTo().performClick()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(listOf(HomePlace.PINS, HomePlace.CARDS), chosen()!!.bar)
    }

    @Test fun settingsHidesASectionAndPutsItBack() {
        val layout = settings(HomeLayout())
        tile("Cards").assertIsOn().performClick()
        assertEquals(setOf(HomePlace.CARDS), layout().hidden)
        tile("Cards").assertIsOff()
        compose.onNodeWithText("Use the standard layout").performScrollTo().performClick()
        assertTrue(layout().isStandard)
    }

    @Test fun aFullBarAsksToRemoveOneFirst() {
        val layout = settings(HomeLayout())
        compose.onNodeWithText("Add a section").performScrollTo().performClick()
        assertEquals(HomeLayoutRules.STANDARD_BAR, layout().bar)
        compose.onNodeWithText("3 at most. Remove one first.").assertExists()
        compose.onNodeWithContentDescription("Remove Codes from the bar").performScrollTo().performClick()
        compose.onNodeWithText("Add a section").performScrollTo().performClick()
        compose.onNode(hasText("Autofill") and !isToggleable()).performClick()
        assertEquals(listOf(HomePlace.CARDS, HomePlace.PASSWORDS, HomePlace.AUTOFILL), layout().bar)
    }

    @Test fun moveButtonsWithoutDragging() {
        val layout = settings(HomeLayout())
        compose.onNodeWithContentDescription("Move Cards up").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithContentDescription("Move Codes down").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Move Cards down").performClick().performClick()
        assertEquals(listOf(HomePlace.PASSWORDS, HomePlace.CODES, HomePlace.CARDS), layout().bar)
    }

    @Test fun continueStaysInViewOnAShortScreenWithLargeText() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.8f)) {
                MaterialTheme {
                    androidx.compose.foundation.layout.Box(Modifier.requiredSize(320.dp, 480.dp)) {
                        HomeLayoutSetupScreen(HomeLayoutRules.only(setOf(HomePlace.PASSWORDS)), onBack = {}) {}
                    }
                }
            }
        }
        compose.onNodeWithText("Continue").assertIsDisplayed()
        tile("Autofill").performScrollTo().assertIsDisplayed()
    }

    /** Hiding a section with items: Home says where they are, and More has the section. */
    @Test fun hiddenItemsAreStillFound() {
        var openedMore = false
        val layout = HomeLayoutRules.only(setOf(HomePlace.PASSWORDS, HomePlace.NOTES))
        // Home's clock ticks for as long as it shows, so time only moves when told to.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme {
                HomeScreen(emptyList(), {}, {}, Modifier.fillMaxSize(), pinCount = 2, passkeyCount = 1, layout = layout,
                    openMore = { openedMore = true })
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("Cards").assertDoesNotExist()
        compose.onNodeWithText("3 saved items are under More").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(openedMore) }
    }

    @Test fun moreListsWhatTheBarDoesNot() {
        var opened: HomePlace? = null
        compose.setContent {
            MaterialTheme {
                MoreScreen(0, emptyList(), {}, {}, {}, {}, {}, bar = listOf(HomePlace.PASSWORDS, HomePlace.NOTES), openPlace = { opened = it })
            }
        }
        compose.onNodeWithText(EntryType.PASSWORD.sectionLabel).assertDoesNotExist()
        compose.onNodeWithText("Settings").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Cards").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(HomePlace.CARDS, opened) }
    }

    private fun home(layout: HomeLayout, mostUsed: HomePlace?, open: (EntryType) -> Unit = {}) {
        // Home's clock ticks forever, which would keep the test waiting.
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { HomeScreen(emptyList(), {}, open, Modifier.fillMaxSize(), layout = layout, mostUsed = mostUsed) } }
        compose.mainClock.advanceTimeBy(500)
    }

    @Test fun aMostUsedSectionOnHomeOnlyGetsTheBadge() {
        home(HomeLayoutRules.only(setOf(HomePlace.PASSWORDS, HomePlace.NOTES)), HomePlace.PASSWORDS)
        compose.onNodeWithContentDescription("Passwords, 0, most used").assertIsDisplayed()
        compose.onNodeWithContentDescription("Passwords, 0").assertDoesNotExist()
        compose.onNodeWithContentDescription("Notes, 0").assertIsDisplayed()
    }

    @Test fun aMostUsedSectionThatIsHiddenGetsATile() {
        var opened: EntryType? = null
        home(HomeLayoutRules.only(setOf(HomePlace.PASSWORDS, HomePlace.NOTES)), HomePlace.CARDS) { opened = it }
        compose.onNodeWithContentDescription("Passwords, 0").assertIsDisplayed()
        compose.onNodeWithContentDescription("Cards, 0, most used").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(EntryType.CARD, opened) }
    }

    @Test fun mostUsedCanBeTurnedOff() {
        val layout = settings(HomeLayout())
        compose.onNode(hasText("Most used") and isToggleable()).performScrollTo().assertIsOn().performClick()
        assertEquals(HomeLayout(mostUsed = false), layout())
    }
}
