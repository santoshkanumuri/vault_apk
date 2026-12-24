package com.privatevault.app

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.privatevault.app.data.*
import com.privatevault.app.autofill.AutofillProfile
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class DetailLayoutTest {
    @get:Rule val compose = createComposeRule()

    /** Scrolls Home to a tile. The test clock is paused (see below); the lazy list animates its scroll, so it runs one second. */
    private fun scrolledTo(description: String): SemanticsNodeInteraction {
        compose.onNodeWithContentDescription(description).performScrollTo()
        compose.mainClock.advanceTimeBy(1_000)
        return compose.onNodeWithContentDescription(description)
    }

    @Test fun dashboardSummaryUsesCompactTargetsAndOpensCategories() {
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        val opened = mutableStateOf<EntryType?>(null)
        val passkeysOpened = mutableStateOf(false)
        val groupsOpened = mutableStateOf(false)
        val entries = listOf(
            EntryWithDetails(VaultEntry(type = EntryType.CARD, title = "Card"), emptyList(), emptyList()),
            EntryWithDetails(VaultEntry(type = EntryType.PASSWORD, title = "Login"), emptyList(), emptyList()),
            EntryWithDetails(VaultEntry(type = EntryType.AUTHENTICATOR, title = "Code"), emptyList(), emptyList()),
            EntryWithDetails(VaultEntry(type = EntryType.QUESTION, title = "Question"), emptyList(), emptyList()),
            EntryWithDetails(VaultEntry(type = EntryType.AUTOFILL, title = "Profile"), emptyList(), emptyList())
        )
        // Home shows live codes that tick every 250 ms. With the test clock running on its own, every idle wait
        // advances it and the codes recompose forever, so this test moves the clock only when it needs to.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(320.dp, 420.dp)) {
                    Dashboard(entries, {}, { opened.value = it }, Modifier.fillMaxSize(), 2,
                        { passkeysOpened.value = true }, 3, { groupsOpened.value = true })
                }
            }
        }
        // Home scrolls: the status line sits above "Your vault", so in this short box the grid starts near
        // the bottom edge. Scroll to each tile, as a person would, before checking its size.
        val cards = scrolledTo("Cards, 1").assertIsDisplayed()
        val bounds = cards.fetchSemanticsNode().boundsInRoot
        // A tile holds an icon, the count and a label (about 90 dp at font scale 1): at least a 48 dp touch target,
        // and still compact, at most 96 dp. The old 80 dp limit dated from the count-only summary.
        assertTrue("Summary target must remain compact and touchable: $bounds", bounds.height in (48f * density)..(96f * density))
        cards.performClick()
        compose.runOnIdle { assertEquals(EntryType.CARD, opened.value) }
        scrolledTo("Codes, 1").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(EntryType.AUTHENTICATOR, opened.value) }
        scrolledTo("Questions, 1").assertIsDisplayed()
        // PINs have a tile before there is one, as every type of item.
        scrolledTo("PINs, 0").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(EntryType.PIN, opened.value) }
        scrolledTo("Autofill, 1").assertIsDisplayed()
        scrolledTo("Passkeys, 2").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(passkeysOpened.value) }
        scrolledTo("Groups, 3").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(groupsOpened.value) }
        compose.onNodeWithText("Quick add").assertDoesNotExist()
    }

    @Test fun autofillEntryShowsSavedDetailsInsteadOfEmptyNote() {
        val application = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val model = VaultViewModel(application)
        val entry = VaultEntry(type = EntryType.AUTOFILL, title = "Home details",
            primaryValue = AutofillProfile(name = "Alex", email = "alex@example.invalid").encode())
        compose.setContent {
            MaterialTheme(colorScheme = VaultLightColors) {
                Box(Modifier.requiredSize(320.dp, 700.dp)) {
                    EntryDetail(EntryWithDetails(entry, emptyList(), emptyList()), model,
                        { _, _ -> }, { it() }, {}, {}, Modifier.fillMaxSize(), widePane = true)
                }
            }
        }
        compose.onNodeWithText("CONTACT DETAILS").assertExists()
        compose.onNodeWithText("Full name").assertExists()
        compose.onNodeWithText("Alex").assertExists()
        compose.onNodeWithText("Contents").assertDoesNotExist()
    }

    @Test fun moreScreenUsesReadableWidthOnTablets() {
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        val width = mutableIntStateOf(320)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(width.intValue.dp, 600.dp).testTag("moreViewport")) {
                    MoreScreen(0, emptyList(), {}, {}, {}, {}, {})
                }
            }
        }
        val compact = compose.onNodeWithText("Settings").fetchSemanticsNode().boundsInRoot
        assertTrue(compact.right <= 320f * density)
        compose.runOnIdle { width.intValue = 1000 }
        val viewport = compose.onNodeWithTag("moreViewport").fetchSemanticsNode().boundsInRoot
        val tablet = compose.onNodeWithText("Settings").fetchSemanticsNode().boundsInRoot
        assertTrue("Settings text should remain in a centered reading column: $tablet",
            tablet.width <= 720f * density && kotlin.math.abs(tablet.center.x - viewport.center.x) <= 1f * density)
    }

    @Test fun wideDetailStaysInItsPaneAndUsesActionsMenu() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as android.app.Application
        val model = VaultViewModel(app)
        compose.setContent {
            MaterialTheme {
                Row(Modifier.requiredSize(1000.dp, 600.dp)) {
                    Box(Modifier.weight(.9f).fillMaxHeight().testTag("listPane")) {}
                    Box(Modifier.weight(1.1f).fillMaxHeight().testTag("entryDetailPane")) {
                        EntryDetail(EntryWithDetails(VaultEntry(type = EntryType.CARD, title = "Example card"), emptyList(), emptyList()),
                            model, { _, _ -> }, { it() }, {}, {}, Modifier.fillMaxSize(), widePane = true)
                    }
                }
            }
        }
        val list = compose.onNodeWithTag("listPane").fetchSemanticsNode().boundsInRoot
        val pane = compose.onNodeWithTag("entryDetailPane").fetchSemanticsNode().boundsInRoot
        val title = compose.onAllNodesWithText("Example card").onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("Detail must begin beside the list", pane.left >= list.right && title.left >= pane.left)
        assertTrue("Detail must stay inside its pane", title.right <= pane.right)
        compose.onNodeWithText("Pull up to edit").assertDoesNotExist()
        // Edit sits in the top bar; the other actions are in its menu (UI review H2).
        // The test lays the screen out wider than the phone, so check the pane bounds rather than on-screen.
        val edit = compose.onNodeWithContentDescription("Edit").assertExists().fetchSemanticsNode().boundsInRoot
        assertTrue("Edit must stay inside the detail pane", edit.left >= pane.left && edit.right <= pane.right)
        compose.onNodeWithContentDescription("Open entry actions").performClick()
        compose.onNodeWithText("Delete").assertExists()
    }

    @Test fun folderAndEntryRowsAreCompactAndNeverShowPasswords() {
        val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density
        val folder = VaultGroup(name = "Work", folderType = EntryType.PASSWORD)
        val login = EntryWithDetails(VaultEntry(type = EntryType.PASSWORD, title = "Mail", primaryValue = "user@example.com",
            secondaryValue = "supersecret"), emptyList(), emptyList())
        compose.setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(320.dp, 500.dp)) {
                    CategoryCollection(VaultTab.PASSWORDS, listOf(login), listOf(folder), null, "", "Default",
                        {}, {}, {}, {}, null, {}, { _, _ -> }, { it() }, Modifier.fillMaxSize())
                }
            }
        }
        val folderBounds = compose.onNodeWithContentDescription("Open folder Work, 0 items").assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertTrue("Folder row must remain compact and touchable: $folderBounds", folderBounds.height in (48f * density)..(72f * density))
        assertTrue("Folder row must leave room for another folder: $folderBounds", folderBounds.width <= 184f * density)
        val entryBounds = compose.onNodeWithContentDescription("Open password: Mail").assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertTrue("Entry row must remain compact and touchable: $entryBounds", entryBounds.height in (48f * density)..(80f * density))
        compose.onNodeWithText("supersecret").assertDoesNotExist()
        compose.onNodeWithText("user@example.com").assertIsDisplayed()
    }

    @Test fun cardsShowAllEntriesWithoutFolderControls() {
        val folder = VaultGroup(name = "Travel cards", folderType = EntryType.CARD)
        val card = EntryWithDetails(VaultEntry(type = EntryType.CARD, title = "Travel card"), emptyList(), listOf(folder))
        compose.setContent {
            MaterialTheme {
                CategoryCollection(VaultTab.CARDS, listOf(card), listOf(folder), null, "", "Default",
                    {}, {}, {}, {}, null, {}, { _, _ -> }, { it() }, Modifier.fillMaxSize())
            }
        }
        compose.onNodeWithText("Travel card").assertIsDisplayed()
        compose.onNodeWithText("Folders").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add folder").assertDoesNotExist()
    }

    @Test fun topBarActionsAreVisibleAtCompactHeights() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as android.app.Application
        val model = VaultViewModel(app)
        val height = mutableIntStateOf(420)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, 1.8f)) {
                MaterialTheme {
                    Box(Modifier.requiredSize(320.dp, height.intValue.dp).testTag("dockViewport")) {
                        EntryDetail(EntryWithDetails(VaultEntry(type = EntryType.NOTE, title = "Visible dock", notes = "Contents"), emptyList(), emptyList()),
                            model, { _, _ -> }, { it() }, {}, {}, Modifier.fillMaxSize())
                    }
                }
            }
        }
        for (screenHeight in listOf(320, 420)) {
            compose.runOnIdle { height.intValue = screenHeight }
            val viewport = compose.onNodeWithTag("dockViewport").fetchSemanticsNode().boundsInRoot
            for (action in listOf("Edit", "Open entry actions")) {
                val bounds = compose.onNodeWithContentDescription(action).fetchSemanticsNode().boundsInRoot
                assertTrue("$action $bounds must be displayed inside a $screenHeight dp detail screen $viewport",
                    compose.onNodeWithContentDescription(action).isDisplayed() && bounds.top >= viewport.top &&
                        bounds.bottom <= viewport.bottom && bounds.right <= viewport.right)
            }
        }
        compose.onNodeWithContentDescription("Open entry actions").performClick()
        compose.onNodeWithText("Delete").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close entry actions").assertExists()
    }

    @Test fun detailActionsFitCompactHeightAndEnlargedText() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as android.app.Application
        val model = VaultViewModel(app)
        val type = mutableStateOf(EntryType.NOTE)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, 1.8f)) {
                MaterialTheme {
                    Box(Modifier.requiredSize(320.dp, 420.dp).testTag("viewport")) {
                        EntryDetail(EntryWithDetails(VaultEntry(type = type.value, title = "A longer entry title that must not push actions off screen", secondaryValue = "JBSWY3DPEHPK3PXP", notes = "Contents"), emptyList(), emptyList()),
                            model, { _, _ -> }, { it() }, {}, {}, Modifier.fillMaxSize())
                    }
                }
            }
        }
        for (entryType in listOf(EntryType.NOTE, EntryType.PASSWORD, EntryType.AUTHENTICATOR)) {
            compose.runOnIdle { type.value = entryType }
            // A long title and 1.8x text must not push the top-bar actions out of the detail screen.
            val viewport = compose.onNodeWithTag("viewport").fetchSemanticsNode().boundsInWindow
            for (action in listOf("Edit", "Open entry actions")) {
                compose.onNodeWithContentDescription(action).assertIsDisplayed()
                val bounds = compose.onNodeWithContentDescription(action).fetchSemanticsNode().boundsInWindow
                assertTrue("$entryType $action must be reachable inside the detail viewport", bounds.top >= viewport.top && bounds.bottom <= viewport.bottom && bounds.left >= viewport.left && bounds.right <= viewport.right)
            }
        }
        // The menu is a popup window, so its items are measured in window coordinates.
        compose.onNodeWithContentDescription("Open entry actions").performClick()
        val window = compose.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInWindow
        for (label in listOf("Delete", "Camera")) {
            compose.onNodeWithText(label).assertIsDisplayed()
            val bounds = compose.onNodeWithText(label).fetchSemanticsNode().boundsInWindow
            assertTrue("$label must open on screen", bounds.top >= window.top && bounds.right <= window.right + 1f)
        }
    }

    @Test fun entryActionsStayInsideTheActualSafeWindow() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as android.app.Application
        val model = VaultViewModel(app)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().safeDrawingPadding().testTag("safeDetail")) {
                    EntryDetail(EntryWithDetails(VaultEntry(type = EntryType.NOTE, title = "Visible dock"), emptyList(), emptyList()),
                        model, { _, _ -> }, { it() }, {}, {}, Modifier.fillMaxSize())
                }
            }
        }
        val safeWindow = compose.onNodeWithTag("safeDetail").fetchSemanticsNode().boundsInWindow
        // Edge to edge (UI review H1): the top-bar actions must stay below the status bar and on screen.
        for (action in listOf("Edit", "Open entry actions")) {
            val bounds = compose.onNodeWithContentDescription(action).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            assertTrue("$action $bounds must stay inside the safe window $safeWindow",
                bounds.top >= safeWindow.top && bounds.bottom <= safeWindow.bottom && bounds.right <= safeWindow.right)
        }
    }

    @Test fun photoActionsStayAboveSystemNavigation() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as android.app.Application
        val model = VaultViewModel(app)
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().safeDrawingPadding().testTag("safePhotoWindow")) {
                    PhotoViewer(VaultPhoto(entryId = "example", encryptedFileName = "missing"), model) {}
                }
            }
        }
        val safeWindow = compose.onNodeWithTag("safePhotoWindow").fetchSemanticsNode().boundsInWindow
        val delete = compose.onNodeWithText("Delete").fetchSemanticsNode().boundsInWindow
        assertTrue("Photo Delete $delete must display inside $safeWindow",
            compose.onNodeWithText("Delete").isDisplayed() && delete.bottom <= safeWindow.bottom)
    }

    @Test fun deletingAPhotoAsksFirst() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as android.app.Application
        val model = VaultViewModel(app)
        val closed = mutableStateOf(false)
        compose.setContent {
            MaterialTheme { PhotoViewer(VaultPhoto(entryId = "example", encryptedFileName = "missing"), model) { closed.value = true } }
        }
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete this photo?").assertIsDisplayed()
        compose.runOnIdle { assertTrue("Delete must wait for the answer", !closed.value) }
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Delete this photo?").assertDoesNotExist()
        compose.runOnIdle { assertTrue("Cancel must keep the photo open", !closed.value) }
        compose.onNodeWithText("Delete").performClick()
        // The question's own Delete: the viewer behind it is a window of its own, in no fixed order.
        compose.onNode(hasText("Delete") and hasAnyAncestor(hasAnyDescendant(hasText("Delete this photo?")))).performClick()
        compose.runOnIdle { assertTrue(closed.value) }
    }

    @Test fun groupPageKeepsItsActionsOnScreenWithALargeFont() {
        val group = VaultGroup(name = "Example group")
        val login = EntryWithDetails(VaultEntry(type = EntryType.PASSWORD, title = "Example login", primaryValue = "someone",
            secondaryValue = "example"), emptyList(), listOf(group))
        val adding = mutableStateOf(false)
        val deleted = mutableStateOf(false)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, 1.8f)) {
                MaterialTheme {
                    Box(Modifier.requiredSize(320.dp, 420.dp).testTag("groupViewport")) {
                        GroupPageScreen(group, listOf(login), { _, _ -> }, { it() }, back = {}, openItem = {},
                            addItems = { adding.value = true }, remove = {}, edit = { _, _ -> }, delete = { deleted.value = true })
                    }
                }
            }
        }
        val viewport = compose.onNodeWithTag("groupViewport").fetchSemanticsNode().boundsInRoot
        val add = compose.onNodeWithText("Add items").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Add items $add must stay inside the group's page $viewport",
            add.left >= viewport.left && add.right <= viewport.right && add.bottom <= viewport.bottom)
        compose.onNodeWithText("Add items").performClick()
        compose.runOnIdle { assertTrue(adding.value) }
        // Delete group is in the page's menu, and asks first.
        compose.onNodeWithContentDescription("Group actions").assertIsDisplayed().performClick()
        compose.onNodeWithText("Delete group").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(!deleted.value) }
        compose.onNodeWithText("Delete Example group?").assertIsDisplayed()
        compose.onNodeWithText("Delete group").performClick()
        compose.runOnIdle { assertTrue(deleted.value) }
    }

    @Test fun settingsCanScrollToItsLastTileAndPrivacyPolicy() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as android.app.Application
        val model = VaultViewModel(app)
        compose.setContent { MaterialTheme { SettingsDialog(model) {} } }
        compose.onNodeWithText("About").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Privacy policy").performScrollTo()
        val policy = compose.onNodeWithText("Privacy policy").fetchSemanticsNode().boundsInWindow
        val root = compose.onAllNodes(isRoot()).fetchSemanticsNodes()
            .maxBy { it.boundsInWindow.width * it.boundsInWindow.height }.boundsInWindow
        assertTrue("Privacy policy $policy must display within Settings $root after scrolling",
            compose.onNodeWithText("Privacy policy").isDisplayed())
    }

    @Test fun editorActionsStayVisibleAtLargeTextSize() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as android.app.Application
        val model = VaultViewModel(app)
        val type = mutableStateOf(EntryType.NOTE)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, 1.8f)) {
                MaterialTheme {
                    Box(Modifier.requiredSize(320.dp, 420.dp).testTag("editorViewport")) {
                        if (type.value == EntryType.AUTHENTICATOR)
                            AuthenticatorEditor(null, emptyList(), emptySet(), model, {}, { _, _, _ -> })
                        else EntryEditor(null, type.value, emptyList(), emptySet(), model, {}, { _, _, _ -> })
                    }
                }
            }
        }
        for (entryType in listOf(EntryType.NOTE, EntryType.PASSWORD, EntryType.QUESTION, EntryType.CARD, EntryType.AUTHENTICATOR)) {
            compose.runOnIdle { type.value = entryType }
            val viewport = compose.onNodeWithTag("editorViewport").fetchSemanticsNode().boundsInRoot
            // Save in the top bar reads as what it saves (EntryEditor, AuthenticatorEditor); a new card in EntryEditor
            // falls back to the note's label.
            val save = when (entryType) {
                EntryType.PASSWORD -> "Save password"
                EntryType.QUESTION -> "Save question"
                EntryType.AUTHENTICATOR -> "Save code"
                else -> "Save note"
            }
            for (label in listOf("Back", save)) {
                compose.onNodeWithContentDescription(label).assertIsDisplayed()
                val bounds = compose.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
                assertTrue("$entryType $label must stay inside the editor viewport", bounds.top >= viewport.top && bounds.bottom <= viewport.bottom && bounds.left >= viewport.left && bounds.right <= viewport.right)
            }
        }
        compose.runOnIdle { type.value = EntryType.NOTE }
        compose.onNodeWithText("Note title").performClick()
        compose.onNodeWithContentDescription("Save note").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
    }

    @Test fun editorSaveStaysVisibleWhenKeyboardOpens() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as android.app.Application
        val model = VaultViewModel(app)
        val keyboardHeight = mutableIntStateOf(0)
        var keyboard: androidx.compose.ui.platform.SoftwareKeyboardController? = null
        var view: android.view.View? = null
        compose.setContent {
            view = androidx.compose.ui.platform.LocalView.current
            // The test window must resize for the keyboard like MainActivity (adjustResize in the manifest);
            // the test host activity has no such setting, so its window would only pan and report no IME inset.
            val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
            androidx.compose.runtime.DisposableEffect(activity) {
                @Suppress("DEPRECATION")
                activity?.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                onDispose {}
            }
            val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
            SideEffect { keyboardHeight.intValue = imeBottom }
            keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
            MaterialTheme { EntryEditor(null, EntryType.NOTE, emptyList(), emptySet(), model, {}, { _, _, _ -> }) }
        }
        // A system dialog (an "isn't responding" prompt on a busy emulator) takes the window focus, and Android
        // shows no keyboard for a window without focus. Wait until this window has it.
        compose.waitUntil(60_000) { view?.hasWindowFocus() == true }
        compose.onNodeWithText("Note title").performClick().assertIsFocused()
        // The keyboard app can take many seconds to start on a busy emulator, and a tap that lands before the
        // window has focus does not open it. Ask for it once more, then wait for the real inset.
        compose.runOnIdle { keyboard?.show() }
        compose.waitUntil(30_000) { keyboardHeight.intValue > 0 }
        compose.waitForIdle()
        val viewport = compose.onRoot().fetchSemanticsNode().boundsInWindow
        val save = compose.onNodeWithContentDescription("Save note").assertIsDisplayed().fetchSemanticsNode().boundsInWindow
        assertTrue("Save must stay in the resized window above the keyboard", save.top >= viewport.top && save.bottom <= viewport.bottom)
    }

    @Test fun editorKeepsReadableWidthOnLargeDisplay() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as android.app.Application
        val model = VaultViewModel(app)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                MaterialTheme {
                    Box(Modifier.fillMaxSize().testTag("wideViewport")) {
                        EntryEditor(null, EntryType.NOTE, emptyList(), emptySet(), model, {}, { _, _, _ -> })
                    }
                }
            }
        }
        val viewport = compose.onNodeWithTag("wideViewport").fetchSemanticsNode().boundsInRoot
        val field = compose.onNodeWithText("Note title").fetchSemanticsNode().boundsInRoot
        assertTrue("Editor field must remain readable on a wide display", field.width <= 680f && kotlin.math.abs(field.center.x - viewport.center.x) < 2f)
    }
}
