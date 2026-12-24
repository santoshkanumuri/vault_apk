package com.privatevault.wear

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.privatevault.app.watch.WatchAccount
import com.privatevault.app.watch.WatchFreshness
import com.privatevault.app.watch.WatchSnapshot
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class WatchScreensTest {
    @get:Rule val compose = createComposeRule()

    private val short = listOf(account("a", "Amazon"), account("g", "Google"), account("h", "GitHub").copy(rank = 1))
    // More than WatchHome.SHORT_LIST, so Find and the letters are there.
    private val long = short + (1..7).map { account("z$it", "Zoom $it") }

    @Test fun aShortListShowsEveryCodeWithTheMostUsedFirstAndNoFind() {
        show(open(short))
        val top = listOf("GitHub", "Amazon", "Google").map { compose.onNodeWithText(it).fetchSemanticsNode().positionInRoot.y }
        assertEquals(top.sorted(), top)
        compose.onAllNodesWithText("Find").assertCountEquals(0)
    }

    @Test fun aShortListStaysPutAfterACodeWasOpened() {
        show(open(short.map { it.copy(rank = null) }).copy(recentIds = listOf("g")))
        val top = listOf("Amazon", "GitHub", "Google").map { compose.onNodeWithText(it).fetchSemanticsNode().positionInRoot.y }
        assertEquals(top.sorted(), top)
    }

    @Test fun findJumpsToALetterInTheSameList() {
        show(open(long))
        compose.onNodeWithText("Find").performClick()
        compose.onNodeWithTag("letters").assertExists()
        compose.onNodeWithContentDescription("B").assertDoesNotExist()
        swipeUp("letters")
        compose.onNodeWithContentDescription("Z").performClick()
        compose.onNodeWithTag("letters").assertDoesNotExist()
        compose.onNodeWithText("Zoom 1").assertIsDisplayed()
    }

    // The code page counts down for as long as it is open, so the clock is moved by hand.
    @Test fun aTapOpensOneCodeAndATapOnItCopies() {
        compose.mainClock.autoAdvance = false
        var opened: String? = null
        var copied: String? = null
        show(open(short), WatchActions(opened = { opened = it.id }, copy = { copied = it.id; false }))
        compose.onNodeWithText("Amazon").performClick()
        compose.mainClock.advanceTimeBy(500)
        assertEquals("a", opened)
        compose.onNodeWithTag("codeDetail").assertHasClickAction().performClick()
        compose.mainClock.advanceTimeBy(500)
        assertEquals("a", copied)
        compose.onNodeWithText("Copied").assertExists()
    }

    @Test fun aCodeAboutToChangeSaysThatTheNextOneWasCopied() {
        compose.mainClock.autoAdvance = false
        show(open(short), WatchActions(copy = { true }), startId = "a")
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("codeDetail").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Next code copied").assertExists()
    }

    @Test fun aCopyThatFailedSaysNothing() {
        compose.mainClock.autoAdvance = false
        show(open(short), WatchActions(copy = { null }), startId = "a")
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("codeDetail").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("copied").assertDoesNotExist()
    }

    @Test fun theTileOpensItsCode() {
        compose.mainClock.autoAdvance = false
        show(open(short), startId = "g")
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("codeDetail").assertExists()
        compose.onNodeWithText("Google").assertExists()
    }

    @Test fun anUnknownCodeFromTheTileOpensTheList() {
        show(open(short), startId = "gone")
        compose.onNodeWithTag("codeDetail").assertDoesNotExist()
        compose.onNodeWithTag("codeList").assertExists()
    }

    @Test fun aLockedWatchShowsNoNamesEvenFromTheTile() {
        var asked = false
        show(WatchUi(WatchLock.LOCKED), WatchActions(unlock = { asked = true }), startId = "a")
        compose.onNodeWithText("Watch is locked").assertIsDisplayed()
        compose.onNodeWithTag("codeDetail").assertDoesNotExist()
        compose.onNodeWithText("Unlock").performClick()
        assertEquals(true, asked)
    }

    @Test fun aWatchWithoutAScreenLockSaysWhatToAdd() {
        show(WatchUi(WatchLock.NO_SCREEN_LOCK))
        compose.onNodeWithText("Add a screen lock").assertIsDisplayed()
    }

    @Test fun setupOpensThePhoneAndSaysWhenItDidNotAnswer() {
        var toConnect: Boolean? = null
        show(WatchUi(WatchLock.OPEN), WatchActions(openPhone = { toConnect = it; false }))
        swipeUp("message")
        compose.onNodeWithText("Open on phone").performClick()
        compose.waitForIdle()
        assertEquals(true, toConnect)
        compose.onNodeWithText("Your phone didn't answer", substring = true).assertExists()
    }

    @Test fun waitingChangesAreSaidAboveTheListAndOpenThePhone() {
        var toConnect: Boolean? = null
        show(open(short).copy(freshness = WatchFreshness.WAITING, made = "9:12 AM"), WatchActions(openPhone = { toConnect = it; true }))
        compose.onNodeWithText("Unlock Nuvori on your phone to update").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(false, toConnect)
    }

    @Test fun anOldCopyIsSaidWithoutAButton() {
        show(open(short).copy(freshness = WatchFreshness.OLD, made = "Dec 12"))
        compose.onNodeWithText("These codes are from Dec 12").assertIsDisplayed().assertHasNoClickAction()
    }

    @Test fun anEmptyVaultAndRemovedCodesReadDifferently() {
        var ui by mutableStateOf(open(emptyList()))
        compose.setContent { WatchTheme { WatchApp(ui, WatchActions()) } }
        compose.onNodeWithText("No codes yet").assertExists()
        ui = ui.copy(connected = false)
        compose.onNodeWithText("Connect your phone").assertExists()
    }

    @Test fun aSecondTapTakesCopiedAwayAndCopiesOnce() {
        compose.mainClock.autoAdvance = false
        var copies = 0
        show(open(short), WatchActions(copy = { copies++; false }), startId = "a")
        compose.mainClock.advanceTimeBy(500)
        repeat(2) { compose.onNodeWithTag("codeDetail").performClick(); compose.mainClock.advanceTimeBy(100) }
        compose.onNodeWithTag("copied").assertDoesNotExist()
        assertEquals(1, copies)
    }

    @Test fun theEndOfTheListSaysHowNewTheCodesAre() {
        show(open(short).copy(freshness = WatchFreshness.DATED, made = "9:12 AM"))
        swipeUp("codeList")
        compose.onNodeWithText("Codes from 9:12 AM").assertIsDisplayed()
    }

    /** To the end of a list, as a finger does. The Wear list doesn't support performScrollToNode. */
    private fun swipeUp(tag: String) = repeat(3) {
        compose.onNodeWithTag(tag).performTouchInput { swipeUp() }
        compose.waitForIdle()
    }

    private fun open(accounts: List<WatchAccount>) = WatchUi(WatchLock.OPEN, WatchSnapshot("sample", accounts), freshness = WatchFreshness.CURRENT, connected = true)

    private fun show(ui: WatchUi, actions: WatchActions = WatchActions(), startId: String? = null) =
        compose.setContent { WatchTheme { WatchApp(ui, actions, startId) } }

    private fun account(id: String, name: String) = WatchAccount(id, name, "$id@example.com", "JBSWY3DPEHPK3PXP", "SHA1", 6, 30)
}
