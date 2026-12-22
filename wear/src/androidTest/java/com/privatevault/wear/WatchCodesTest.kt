package com.privatevault.wear

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performRotaryScrollInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.privatevault.app.watch.WatchAccount
import com.privatevault.app.watch.WatchSnapshot
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class WatchCodesTest {
    @get:Rule val compose = createComposeRule()

    private val small = WatchSnapshot("sample", listOf(
        account("a", "Amazon"), account("g", "Google"), account("h", "GitHub"),
    ))
    // More than WatchDisplay.DIRECT_LIST_LIMIT accounts, so the letter index opens first.
    private val snapshot = WatchSnapshot("sample", small.accounts + (1..7).map { account("z$it", "Zoom $it") })

    @Test fun setupMessageUsesVisibleTextOnDarkBackground() {
        compose.setContent { WatchTheme { WatchCodes(null, true) {} } }
        val message = compose.onNodeWithText("On your phone, open Nuvori > Settings > Watch codes to connect.")
        message.assertIsDisplayed()
        val pixels = message.captureToImage().toPixelMap()
        var brightPixels = 0
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val color = pixels[x, y]
            if (color.red > .65f && color.green > .65f && color.blue > .65f) brightPixels++
        }
        assertTrue("Setup text must remain readable on a dark watch screen", brightPixels > 100)
    }

    @Test fun letterCountsOpenOnlyMatchingCodesAndAllOpensEverything() {
        compose.setContent { WatchTheme { WatchCodes(snapshot, true) {} } }
        compose.onNodeWithContentDescription("All, 10 codes").assertExists()
        compose.onNodeWithTag("letterIndex").performScrollToNode(hasContentDescription("A, 1 code"))
        compose.onNodeWithContentDescription("A, 1 code").assertExists()
        compose.onNodeWithTag("letterIndex").performScrollToNode(hasContentDescription("G, 2 codes"))
        compose.onNodeWithContentDescription("G, 2 codes").assertExists().performClick()
        compose.onNodeWithText("G codes").assertExists()
        compose.onNodeWithText("Amazon").assertDoesNotExist()
        // Swiping right goes back one screen, to the letters.
        compose.onRoot().performTouchInput { swipeRight() }
        compose.onNodeWithContentDescription("All, 10 codes").performClick()
        compose.onNodeWithText("All codes").assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun dialScrollsTheLetterIndexWithoutOpeningALetter() {
        compose.setContent { WatchTheme { WatchCodes(snapshot, true) {} } }
        compose.onNodeWithTag("letterIndex").performRotaryScrollInput {
            rotateToScrollVertically(28.dp.toPx() + 1f)
        }
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNodeWithTag("letterIndex").assertExists()
        compose.onNodeWithText("A codes").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun dialScrollsWithinTheCodeList() {
        val many = WatchSnapshot("sample", (1..12).map { account("$it", "Account $it") })
        compose.setContent { WatchTheme { WatchCodes(many, true) {} } }
        compose.onNodeWithContentDescription("All, 12 codes").performClick()
        compose.onNodeWithTag("codeList").performRotaryScrollInput {
            rotateToScrollVertically(5_000f)
        }
        compose.onNodeWithText("Account 9").assertExists()
    }

    @Test fun smallVaultOpensStraightToCodesAndTapShowsOneCode() {
        var copied: WatchAccount? = null
        compose.setContent { WatchTheme { WatchCodes(small, true) { copied = it } } }
        compose.onNodeWithContentDescription("All, 3 codes").assertDoesNotExist()
        compose.onNodeWithText("Amazon").assertExists().performClick()
        compose.onNodeWithTag("codeDetail").assertExists()
        compose.onNodeWithText("Copy code").performClick()
        compose.runOnIdle { assertEquals("a", copied?.id) }
    }

    @Test fun recentCodesAppearFirstInTheIndex() {
        compose.setContent { WatchTheme { WatchCodes(snapshot, true, recentIds = listOf("g", "missing")) {} } }
        compose.onNodeWithContentDescription("Recent, 1 code").assertExists().performClick()
        compose.onNodeWithText("Recent codes").assertExists()
        compose.onNodeWithText("Google").assertExists()
        compose.onNodeWithText("Amazon").assertDoesNotExist()
    }

    @Test fun yourCodesComeFirstInAShortListWithStarAndFlame() {
        val ordered = WatchSnapshot("sample", listOf(
            account("a", "Amazon"), account("g", "Google").copy(favorite = true), account("h", "GitHub").copy(rank = 1),
        ))
        compose.setContent { WatchTheme { WatchCodes(ordered, true) {} } }
        compose.onNodeWithText("Your codes").assertExists()
        compose.onNodeWithText("Other codes").assertExists()
        compose.onNodeWithContentDescription("Favorite", useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Most used", useUnmergedTree = true).assertExists()
    }

    @Test fun yourCodesStayAboveTheLetterIndex() {
        val ordered = snapshot.copy(accounts = snapshot.accounts.map { if (it.id == "h") it.copy(favorite = true) else it })
        compose.setContent { WatchTheme { WatchCodes(ordered, true) {} } }
        compose.onNodeWithTag("letterIndex").assertExists()
        compose.onNodeWithText("Your codes").assertExists()
        compose.onNodeWithText("GitHub").assertExists().performClick()
        compose.onNodeWithTag("codeDetail").assertExists()
    }

    @Test fun anOlderPhoneSnapshotShowsNoYourCodes() {
        compose.setContent { WatchTheme { WatchCodes(small, true) {} } }
        compose.onNodeWithText("Your codes").assertDoesNotExist()
    }

    private fun account(id: String, name: String) = WatchAccount(id, name, "person@example.com",
        "JBSWY3DPEHPK3PXP", "SHA1", 6, 30)
}
