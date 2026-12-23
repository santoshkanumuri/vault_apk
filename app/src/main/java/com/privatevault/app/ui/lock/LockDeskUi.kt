package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.lock.LockNeed
import com.privatevault.app.lock.LockPass
import com.privatevault.app.lock.LockRules
import com.privatevault.app.lock.LockState
import com.privatevault.app.lock.VaultLocks
import com.privatevault.app.lock.isCovered
import com.privatevault.app.pins.PinItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/*
 * The one way the screens ask for the lock code and lock items: item pages, editors, PINs, the lists and the settings go
 * through [LockDesk], and [LockDeskWindows] draws what it opens. What is typed lives only in the open sheet.
 */

/** What the code, or the master password, is asked for: exactly [ids]. */
internal class LockAsk(val ids: Set<String>, val title: String, val onPass: (LockPass) -> Unit, val onCancel: () -> Unit)

/**
 * [ids] are about to be locked, and [unnamed] questions among them have no name of their own. One alone, [question], is
 * offered a name first; for several, the person is told how they will show.
 */
internal class LockNaming(val ids: Set<String>, val question: VaultEntry?, val unnamed: Int, val done: () -> Unit)

/** What the lock code's settings are about to change. Each asks for the master password first. */
internal enum class LockChange { TURN_ON, CHANGE, TURN_OFF }

@Stable
internal class LockDesk(val viewModel: VaultViewModel, private val scope: CoroutineScope) {
    var ask by mutableStateOf<LockAsk?>(null); private set
    /** The change of the settings whose sheet is open. */
    var change by mutableStateOf<LockChange?>(null)
    /** "Choose items", over the settings. */
    var choosing by mutableStateOf(false)
    var naming by mutableStateOf<LockNaming?>(null)

    /** Asks for the code for exactly [ids]. The pass it gives is good for one use. */
    fun ask(ids: Set<String>, title: String, onCancel: () -> Unit = {}, onPass: (LockPass) -> Unit) {
        // One question at a time: a new one takes the place of an open one, which is never answered then.
        ask = LockAsk(ids, title, onPass, onCancel)
    }

    fun passed(asked: LockAsk, pass: LockPass) {
        if (ask !== asked) { viewModel.locks.done(pass); return }
        ask = null
        asked.onPass(pass)
    }

    fun cancel(asked: LockAsk) {
        if (ask !== asked) return
        ask = null
        asked.onCancel()
    }

    /** Opens a locked note, question or PIN editor for [id] after the code. */
    fun open(id: String, title: String, onCancel: () -> Unit = {}, opened: () -> Unit = {}) = ask(setOf(id), title, onCancel) { pass ->
        scope.launch { if (viewModel.locks.open(id, pass)) opened() }
    }

    /** Opens a new item's editor again, whose text comes from a locked one. */
    fun openDraft(title: String, onCancel: () -> Unit = {}, opened: () -> Unit = {}) =
        ask(setOf(VaultLocks.NEW_ITEM), title, onCancel) { pass -> if (viewModel.locks.openDraft(pass)) opened() }

    /**
     * Locks [ids]. A question that is called by its question gets the chance to have a name, as the lists can't show the
     * question anymore. [done] runs once they are locked.
     */
    fun lock(ids: Set<String>, done: () -> Unit = {}) {
        if (ids.isEmpty()) return
        val unnamed = viewModel.entries.value.map { it.entry }.filter { it.id in ids && it.type == EntryType.QUESTION && !it.isCovered &&
            LockRules.namedByItself(it.title, it.primaryValue) }
        if (unnamed.isEmpty()) viewModel.lockItems(ids) { done() }
        else naming = LockNaming(ids, unnamed.singleOrNull()?.takeIf { ids.size == 1 }, unnamed.size, done)
    }

    /** Takes the lock off [ids]. [title] names what is asked. */
    fun unlock(ids: Set<String>, title: String, done: () -> Unit = {}) {
        if (ids.isEmpty()) return
        if (viewModel.locks.view.value.state == LockState.OFF) viewModel.unlockItems(ids, null) { done() }
        else ask(ids, title) { pass -> viewModel.unlockItems(ids, pass) { done() } }
    }

    /** The vault's screens are going away (a lock): nothing stays. */
    fun clear() {
        ask = null
        change = null
        naming = null
        choosing = false
    }
}

/** The vault's lock desk; null outside the vault's own screens, which then offer no locks. */
internal val LocalLockDesk = staticCompositionLocalOf<LockDesk?> { null }

@Composable
internal fun rememberLockDesk(viewModel: VaultViewModel): LockDesk {
    val scope = rememberCoroutineScope()
    val desk = remember(viewModel, scope) { LockDesk(viewModel, scope) }
    DisposableEffect(desk) { onDispose { desk.clear() } }
    return desk
}

/** What [desk] has open, over everything else. */
@Composable
internal fun LockDeskWindows(desk: LockDesk, viewModel: VaultViewModel) {
    if (desk.choosing) LockItemsPage(desk, viewModel) { desk.choosing = false }
    desk.change?.let { change -> LockChangeSheet(change, viewModel) { desk.change = null } }
    desk.naming?.let { naming ->
        val lock: (Map<String, String>) -> Unit = { names ->
            desk.naming = null
            viewModel.lockItems(naming.ids, names) { naming.done() }
        }
        if (naming.question != null) NameLockedQuestion(viewModel, onDismiss = { desk.naming = null }) { name ->
            lock(if (name.isBlank()) emptyMap() else mapOf(naming.question.id to name))
        }
        else AlertDialog(modifier = pinDialogModifier, properties = pinDialogProperties, onDismissRequest = { desk.naming = null },
            title = { Text(quantityText(R.plurals.lock_unnamed_title, naming.unnamed, naming.unnamed)) },
            text = { Text(quantityText(R.plurals.lock_unnamed_text, naming.unnamed, naming.unnamed)) },
            confirmButton = { Button(onClick = { lock(emptyMap()) }) { Text(stringResource(R.string.lock_unnamed_go)) } },
            dismissButton = { TextButton(onClick = { desk.naming = null }) { Text(stringResource(R.string.cancel)) } })
    }
    desk.ask?.let { asked -> LockAskSheet(asked, desk, viewModel) }
}

/** A list shows a locked item's name only. A question that is its own name gets one here, or shows as "Security question". */
@Composable
private fun NameLockedQuestion(viewModel: VaultViewModel, onDismiss: () -> Unit, lock: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(modifier = pinDialogModifier.countsAsUse(viewModel), properties = pinDialogProperties, onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lock_name_title)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.lock_name_text))
            OutlinedTextField(name, { name = it.take(300) }, Modifier.fillMaxWidth(), singleLine = true, shape = NuvoriShapes.Control,
                label = { Text(stringResource(R.string.lock_name_label)) }, placeholder = { Text(stringResource(R.string.lock_name_placeholder)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
        } },
        confirmButton = { Button(onClick = { lock(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.lock_action)) } },
        dismissButton = { TextButton(onClick = { lock("") }) { Text(stringResource(R.string.lock_name_skip)) } })
}

/** Runs [leave] each time the app leaves the screen, or, with [paused], already as something else comes in front of it. */
@Composable
internal fun OnAppLeft(paused: Boolean = false, leave: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now by rememberUpdatedState(leave)
    val on = if (paused) Lifecycle.Event.ON_PAUSE else Lifecycle.Event.ON_STOP
    DisposableEffect(lifecycle, on) {
        val observer = LifecycleEventObserver { _, event -> if (event == on) now() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

/** True while Nuvori is in front: not while it is paused under something else. */
@Composable
internal fun rememberAppInFront(): Boolean {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var front by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) front = true
            else if (event == Lifecycle.Event.ON_PAUSE) front = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return front
}

/** Keeps its place, but draws and says nothing unless [shown]. */
internal fun Modifier.drawnWhile(shown: Boolean): Modifier =
    if (shown) this else drawWithContent { }.clearAndSetSemantics { }

/** The Settings under "Choose items", which covers them: hidden from screen readers while it is open. */
internal fun Modifier.underLockItems(desk: LockDesk): Modifier = if (desk.choosing) clearAndSetSemantics { } else this

/** Whether [pin] asks for the lock code before its own check. */
internal fun VaultViewModel.pinNeedsCode(pin: PinItem?): Boolean = pin != null && locks.needForPin(pin.locked) != LockNeed.NOTHING
