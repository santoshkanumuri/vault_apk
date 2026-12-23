package com.privatevault.app

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.withResumed
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.lock.LockPass
import com.privatevault.app.pins.PinItem
import com.privatevault.app.pins.PinPasswordReason
import com.privatevault.app.pins.PinPasswordResult
import com.privatevault.app.pins.PinProof
import com.privatevault.app.pins.PinPromptResult
import com.privatevault.app.pins.PinRules
import com.privatevault.app.pins.ShownPin
import com.privatevault.app.pins.askPinFingerprint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * The one way every screen reaches PINs: the page, a card's or login's page, search and Home open the PIN sheet, copy a
 * PIN or add one through [PinDesk], and [PinDeskWindows] draws what that opens. A shown PIN lives only here, only while it
 * is on screen: nothing of it is saved with the screen's state, and a lock drops all of it with the vault's screens.
 */

internal enum class PinStep { HIDDEN, ASKING, SHOWN }

/** How long a PIN that was just read waits for the app to be in front again. */
private const val FRONT_WAIT_MILLIS = 1_500L

/**
 * The master password is asked for: for one PIN, or, with [turnOn], only to let the fingerprint or face show PINs. [code]:
 * the lock code's pass for a locked PIN, which goes on to reading it.
 */
internal class PinPasswordAsk(val pinId: String, val copy: Boolean, val reason: PinPasswordReason, val turn: Int, val turnOn: Boolean = false,
    val code: LockPass? = null)

/** What the editor starts with: [id] null adds a PIN. The saved PIN is never part of it. */
internal class PinEditing(val id: String?, val name: String, val linkedId: String)

@Stable
internal class PinDesk(val viewModel: VaultViewModel, private val scope: CoroutineScope, private val activity: FragmentActivity?,
    private val locks: LockDesk) {
    /** The PIN whose sheet is open. */
    var openId by mutableStateOf<String?>(null); private set
    var step by mutableStateOf(PinStep.HIDDEN); private set
    /** The check that runs is for copying, not for showing. */
    var asksToCopy by mutableStateOf(false); private set
    var shown by mutableStateOf<ShownPin?>(null); private set
    /** Counts the reveals, so each one gets its own countdown. */
    var shows by mutableIntStateOf(0); private set
    /** What the sheet says under a hidden PIN (a string resource), besides "Hidden". */
    var note by mutableStateOf<Int?>(null); private set
    /** Counts the copies of the PIN on screen, so the button can say so each time. */
    var copies by mutableIntStateOf(0); private set
    var password by mutableStateOf<PinPasswordAsk?>(null); private set
    var editing by mutableStateOf<PinEditing?>(null)
    var deleting by mutableStateOf<PinItem?>(null)
    /** Devices that must update before a PIN can be added; a short explanation is open while this isn't empty. */
    var waiting by mutableStateOf<List<String>>(emptyList())

    /** Counts the asks: the answer to an earlier one is never used. */
    private var turn = 0
    private var prompt: BiometricPrompt? = null

    /** Opens a PIN's sheet and asks at once. */
    fun open(id: String) {
        openId = id
        ask(id, copy = false)
    }

    /** The PIN and its check go at once; the sheet itself may still slide away. */
    fun conceal() {
        stopAsking()
        shown = null
        step = PinStep.HIDDEN
        note = null
    }

    fun close() {
        conceal()
        openId = null
    }

    /** Hides a shown PIN now. A check that is running goes on. */
    fun hide() {
        if (step != PinStep.SHOWN) return
        shown = null
        step = PinStep.HIDDEN
        note = null
    }

    private fun current(id: String): PinItem? = viewModel.pins.value.firstOrNull { it.id == id }

    /**
     * Asks for the check, then shows the PIN in its sheet, or copies it without showing it. A locked PIN asks for the lock
     * code first, and then for its own check all the same.
     */
    fun ask(id: String, copy: Boolean) {
        stopAsking()
        shown = null
        note = null
        val mine = turn
        val item = current(id)
        if (item == null || !viewModel.pinNeedsCode(item)) { check(id, copy, null, mine); return }
        step = PinStep.HIDDEN
        locks.ask(setOf(id), item.title) { code -> if (mine == turn) check(id, copy, code, mine) }
    }

    /** The PIN's own check. [code]: what opened its lock. */
    private fun check(id: String, copy: Boolean, code: LockPass?, mine: Int) {
        val start = viewModel.startPinCheck(id)
        if (start == null) { step = PinStep.HIDDEN; return }
        step = PinStep.ASKING
        asksToCopy = copy
        val fingerprint = start.fingerprint
        val host = activity
        if (fingerprint == null || host == null) {
            password = PinPasswordAsk(id, copy, start.reason, mine, code = code)
            return
        }
        prompt = runCatching {
            askPinFingerprint(host, fingerprint, copy) { result ->
                if (mine != turn) return@askPinFingerprint
                prompt = null
                when (result) {
                    is PinPromptResult.Passed -> finish(id, copy, result.proof, mine, code)
                    PinPromptResult.UsePassword -> password = PinPasswordAsk(id, copy, PinPasswordReason.CHOSEN, mine, code = code)
                    PinPromptResult.NotRead -> password = PinPasswordAsk(id, copy, PinPasswordReason.NOT_READ, mine, code = code)
                    PinPromptResult.Cancelled -> step = PinStep.HIDDEN
                }
            }
        }.getOrElse {
            password = PinPasswordAsk(id, copy, PinPasswordReason.NOT_READ, mine, code = code)
            null
        }
    }

    /** Copies the PIN on screen: no second check while it is shown. */
    fun copyShown() {
        val value = shown ?: return
        if (viewModel.copyPin(value)) { note = null; copies++ } else note = R.string.pins_copy_failed
    }

    fun passwordPassed(ask: PinPasswordAsk, proof: PinProof) {
        if (password !== ask) return
        password = null
        if (!ask.turnOn) finish(ask.pinId, ask.copy, proof, ask.turn, ask.code)
    }

    /**
     * After a new PIN is saved: the fingerprint or face is made ready now, with the master password, so that isn't asked
     * for the first time at a cash machine. Cancelling keeps the PIN.
     */
    fun offerFingerprint() {
        scope.launch {
            val reason = viewModel.pinFingerprintWaits() ?: return@launch
            if (openId == null && password == null && editing == null && step == PinStep.HIDDEN)
                password = PinPasswordAsk("", copy = false, reason, turn, turnOn = true)
        }
    }

    fun passwordClosed() {
        password = null
        if (step == PinStep.ASKING) step = PinStep.HIDDEN
    }

    private fun finish(id: String, copy: Boolean, proof: PinProof, mine: Int, code: LockPass?) {
        scope.launch {
            val value = viewModel.readPin(id, proof, code)
            if (mine != turn) return@launch
            when {
                // The app left the screen while the check ran: nothing is shown or copied behind the person's back.
                activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == false -> step = PinStep.HIDDEN
                value == null || value.text.isEmpty() -> {
                    step = PinStep.HIDDEN
                    val why = if (value == null) R.string.pins_not_read else R.string.pins_empty_value
                    note = why
                    if (openId == null) viewModel.notifyPinNotRead(why)
                }
                copy -> {
                    step = PinStep.HIDDEN
                    note = if (viewModel.copyPin(value)) R.string.pins_copied else R.string.pins_copy_failed
                }
                else -> show(id, value, mine)
            }
        }
    }

    /**
     * Shows [value] only while Nuvori is in front. The system's own prompt can leave the app paused for a moment, so this
     * waits a little for it; if something else came in front, the PIN stays hidden.
     */
    private suspend fun show(id: String, value: ShownPin, mine: Int) {
        val reveal = {
            // Not when the sheet closed, or shows another PIN: there is nowhere to show it.
            if (mine == turn && openId == id) { shown = value; step = PinStep.SHOWN; shows++ }
        }
        val lifecycle = activity?.lifecycle
        if (lifecycle == null) reveal()
        else withTimeoutOrNull(FRONT_WAIT_MILLIS) { lifecycle.withResumed { reveal() } }
        if (mine == turn && step == PinStep.ASKING) step = PinStep.HIDDEN
    }

    private fun stopAsking() {
        turn++
        prompt?.let { runCatching { it.cancelAuthentication() } }
        prompt = null
        password = null
    }

    /** Opens the editor for a new PIN, linked to [item] when it is added from a card or login. */
    fun add(itemId: String = "", itemTitle: String = "") {
        val devices = viewModel.devicesWithoutPins()
        if (devices.isNotEmpty()) waiting = devices
        else editing = PinEditing(null, PinRules.nameFor(itemTitle), itemId)
    }

    /** Opens the editor of a saved PIN. A locked one asks for the code, and stays open until its editor closes. */
    fun edit(pin: PinItem) = withLock(pin) {
        close()
        editing = PinEditing(pin.id, pin.title, pin.linkedId)
    }

    /** Asks before deleting [pin], after the code when it is locked. */
    fun delete(pin: PinItem) = withLock(pin) {
        hide()
        deleting = pin
    }

    private fun withLock(pin: PinItem, go: () -> Unit) {
        // As it is now: a menu can stay open while another device locks the PIN.
        if (!viewModel.pinNeedsCode(current(pin.id) ?: pin)) go() else locks.open(pin.id, pin.title, opened = go)
    }

    /** The vault's screens are going away (a lock): nothing stays. */
    fun clear() {
        close()
        editing = null
        deleting = null
        waiting = emptyList()
    }
}

/** The vault's PIN desk; null outside the vault's own screens, which then offer no PINs. */
internal val LocalPinDesk = staticCompositionLocalOf<PinDesk?> { null }

@Composable
internal fun rememberPinDesk(viewModel: VaultViewModel, locks: LockDesk): PinDesk {
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current.findFragmentActivity()
    val desk = remember(viewModel, scope, activity, locks) { PinDesk(viewModel, scope, activity, locks) }
    DisposableEffect(desk) { onDispose { desk.clear() } }
    return desk
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

internal val pinDialogProperties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)
internal val pinDialogModifier = Modifier.imePadding().widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 16.dp)

/** A dialog's touches don't reach the activity: report them, so the inactivity lock keeps its timer. */
internal fun Modifier.countsAsUse(viewModel: VaultViewModel): Modifier = pointerInput(viewModel) {
    awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); viewModel.touchFromUser() } }
}

/** The screens under the PIN editor, which covers them: hidden from screen readers while it is open. */
internal fun Modifier.underPinEditor(desk: PinDesk): Modifier = if (desk.editing == null) this else clearAndSetSemantics { }

/**
 * What [desk] has open, over everything else: the PIN sheet, the editor and their questions. [openItem] shows a linked
 * card or login on its own page.
 */
@Composable
internal fun PinDeskWindows(desk: PinDesk, viewModel: VaultViewModel, openItem: (String, EntryType) -> Unit) {
    val pins by viewModel.pins.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()

    // Leaving the app hides a shown PIN at once.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, desk) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) desk.hide()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val open = desk.openId?.let { id -> pins.firstOrNull { it.id == id } }
    // Deleted here or on another device while its sheet was open.
    LaunchedEffect(desk.openId, open == null) { if (desk.openId != null && open == null) desk.close() }

    // A locked PIN is open for its editor, or for the question whether to delete it, and no longer.
    val openFor = desk.editing?.id ?: desk.deleting?.id
    DisposableEffect(openFor) { onDispose { if (openFor != null) viewModel.locks.close(openFor) } }

    desk.editing?.let { editing -> PinEditor(editing, entries, viewModel, desk) }
    if (open != null) PinSheet(open, linkedItem(open, entries), desk, viewModel, openItem)
    desk.password?.let { ask -> PinPasswordDialog(ask, viewModel, desk) }
    desk.deleting?.let { pin ->
        AlertDialog(modifier = pinDialogModifier, properties = pinDialogProperties, onDismissRequest = { desk.deleting = null },
            title = { Text(stringResource(R.string.delete_2, pin.title)) },
            text = { Text(stringResource(R.string.pins_delete_text)) },
            confirmButton = { DangerConfirmButton(stringResource(R.string.pins_delete),
                onClick = { desk.deleting = null; desk.close(); viewModel.deletePin(pin.id) }) },
            dismissButton = { TextButton(onClick = { desk.deleting = null }) { Text(stringResource(R.string.cancel)) } })
    }
    val waitingLine = PinRules.waitingLine(desk.waiting)
    if (waitingLine != null) AlertDialog(modifier = pinDialogModifier, properties = pinDialogProperties,
        onDismissRequest = { desk.waiting = emptyList() },
        title = { Text(stringResource(R.string.pins_wait_title)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(waitingLine)
            Text(stringResource(R.string.pins_wait_info))
        } },
        confirmButton = { TextButton(onClick = { desk.waiting = emptyList() }) { Text(stringResource(R.string.pins_ok)) } })
}

/** The master password in place of the fingerprint. It says why it is asked, and what a wrong one means. */
@Composable
private fun PinPasswordDialog(ask: PinPasswordAsk, viewModel: VaultViewModel, desk: PinDesk) {
    val scope = rememberCoroutineScope()
    var typed by remember(ask) { mutableStateOf("") }
    var checking by remember(ask) { mutableStateOf(false) }
    var error by remember(ask) { mutableStateOf<String?>(null) }
    var tries by remember(ask) { mutableIntStateOf(0) }
    val failed = stringResource(R.string.pins_password_failed)
    val context = LocalContext.current
    val field = remember { FocusRequester() }
    val confirm = {
        if (typed.isNotEmpty() && !checking) {
            checking = true
            error = null
            val password = typed.toCharArray()
            typed = ""
            scope.launch {
                val result = viewModel.checkPinPassword(ask.pinId, password)
                checking = false
                when (result) {
                    is PinPasswordResult.Passed -> desk.passwordPassed(ask, result.proof)
                    is PinPasswordResult.Wrong -> {
                        error = context.resources.getQuantityString(R.plurals.pins_password_wrong, result.left, result.left)
                        tries++
                    }
                    is PinPasswordResult.Wait -> error = context.getString(R.string.pins_password_wait, result.time)
                    PinPasswordResult.NotChecked -> error = failed
                    PinPasswordResult.Locked -> Unit
                }
            }
        }
    }
    AlertDialog(modifier = pinDialogModifier.countsAsUse(viewModel), properties = pinDialogProperties,
        onDismissRequest = { typed = ""; desk.passwordClosed() },
        title = { Text(stringResource(R.string.pins_check_title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(when (ask.reason) {
                PinPasswordReason.NO_BIOMETRIC -> R.string.pins_password_no_biometric
                PinPasswordReason.FIRST_TIME -> R.string.pins_password_first
                PinPasswordReason.BIOMETRICS_CHANGED -> R.string.pins_password_changed
                PinPasswordReason.NOT_READ -> R.string.pins_password_not_read
                PinPasswordReason.CHOSEN -> R.string.pins_password_chosen
            }))
            SecretField(stringResource(R.string.master_password), typed, error = error, onDone = confirm,
                modifier = Modifier.focusRequester(field)) { typed = it; error = null }
            // Ready to type at once, and again after a wrong password. The dialog's window needs a moment to take the keyboard.
            val keyboard = LocalSoftwareKeyboardController.current
            LaunchedEffect(ask, tries) {
                delay(150)
                runCatching { field.requestFocus() }
                keyboard?.show()
            }
        } },
        confirmButton = { Button(onClick = confirm, enabled = typed.isNotEmpty() && !checking) {
            Text(stringResource(when {
                checking -> R.string.pins_password_checking
                ask.turnOn -> R.string.pins_turn_on
                ask.copy -> R.string.pins_copy
                else -> R.string.pins_show
            }))
        } },
        dismissButton = { TextButton(onClick = { typed = ""; desk.passwordClosed() }) { Text(stringResource(R.string.cancel)) } })
}
