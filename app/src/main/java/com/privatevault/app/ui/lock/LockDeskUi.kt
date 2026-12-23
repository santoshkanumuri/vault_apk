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
import androidx.compose.ui.res.stringResource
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
import com.privatevault.app.pins.PinItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/*
 * The one way the screens ask for the lock code and lock items: item pages, editors, PINs, the lists and the settings go
 * through [LockDesk], and [LockDeskWindows] draws what it opens. What is typed lives only in the open sheet.
 */

/** What the code, or the master password, is asked for: exactly [ids]. */
internal class LockAsk(val ids: Set<String>, val title: String, val onPass: (LockPass) -> Unit, val onCancel: () -> Unit)

/** What the lock code's settings are about to change. Each asks for the master password first. */
internal enum class LockChange { TURN_ON, CHANGE, TURN_OFF }

@Stable
internal class LockDesk(val viewModel: VaultViewModel, private val scope: CoroutineScope) {
    var ask by mutableStateOf<LockAsk?>(null); private set
    /** The change of the settings whose sheet is open. */
    var change by mutableStateOf<LockChange?>(null)
    /** "Choose items", over the settings. */
    var choosing by mutableStateOf(false)
    /** A question that is called by its question: locking it offers a name first. */
    var naming by mutableStateOf<VaultEntry?>(null)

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

    /** Locks one item. A question without a name of its own gets the chance to have one, as its list can't show it anymore. */
    fun lock(entry: VaultEntry) {
        if (entry.type == EntryType.QUESTION && LockRules.namedByItself(entry.title, entry.primaryValue)) naming = entry
        else viewModel.lockItems(setOf(entry.id))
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
    desk.naming?.let { question ->
        NameLockedQuestion(onDismiss = { desk.naming = null }) { name ->
            desk.naming = null
            viewModel.lockItems(setOf(question.id), if (name.isBlank()) emptyMap() else mapOf(question.id to name))
        }
    }
    desk.ask?.let { asked -> LockAskSheet(asked, desk, viewModel) }
}

/** A list shows a locked item's name only. A question that is its own name gets one here, or shows as "Security question". */
@Composable
private fun NameLockedQuestion(onDismiss: () -> Unit, lock: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(modifier = pinDialogModifier, properties = pinDialogProperties, onDismissRequest = onDismiss,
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

/** Runs [leave] each time the app leaves the screen. */
@Composable
internal fun OnAppLeft(leave: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val now by rememberUpdatedState(leave)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) now() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

/** Whether [pin] asks for the lock code before its own check. */
internal fun VaultViewModel.pinNeedsCode(pin: PinItem?): Boolean = pin != null && locks.needForPin(pin.locked) != LockNeed.NOTHING
