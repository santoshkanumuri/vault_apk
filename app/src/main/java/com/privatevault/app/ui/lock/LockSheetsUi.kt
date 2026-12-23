package com.privatevault.app

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.lock.LockAnswer
import com.privatevault.app.lock.LockNeed
import com.privatevault.app.lock.LockPass
import com.privatevault.app.lock.LockPasswordAnswer
import com.privatevault.app.lock.LockRules
import com.privatevault.app.lock.LockState
import com.privatevault.app.lock.LockView
import com.privatevault.app.lock.MasterPasswordCheck
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The sheets of the lock code: the keypad that opens locked items, with the master password in its place when the code
 * can't be used, and the steps that turn the code on, change it or turn it off. What is typed is wiped when a sheet closes
 * and when the app leaves the screen.
 */

/** Asks for the code for [ask], or for the master password: chosen, after five wrong codes, or when no code is known here. */
@Composable
internal fun LockAskSheet(ask: LockAsk, desk: LockDesk, viewModel: VaultViewModel) {
    val view by viewModel.locks.view.collectAsStateWithLifecycle()
    val reduceMotion = rememberReduceMotion()
    var byPassword by remember(ask) { mutableStateOf(false) }
    // The sheet is sliding away: an answer that still comes is not used.
    var leaving by remember(ask) { mutableStateOf(false) }
    // Turned off meanwhile, here or on the managing device: there is nothing left to ask.
    LaunchedEffect(view.state) { if (view.state == LockState.OFF) desk.cancel(ask) }
    // Once the master password is asked for, it stays until it was checked. The right one lets codes count again before
    // its check ends: the keypad must not take the step's place then, because that would end the check without an answer.
    val onlyPassword = view.need == LockNeed.MASTER_PASSWORD
    SideEffect { if (onlyPassword) byPassword = true }
    val passed: (LockPass) -> Unit = { pass -> if (leaving) viewModel.locks.done(pass) else desk.passed(ask, pass) }
    PinSheetWindow({ leaving = true }, { desk.cancel(ask) }, viewModel, reduceMotion) { dismiss ->
        LockSheetClose(dismiss)
        if (byPassword || onlyPassword) LockPasswordStep(ask.title, stringResource(when {
            view.state == LockState.UNKNOWN -> R.string.lock_password_unknown
            view.masterPasswordOnly -> R.string.lock_password_five
            else -> R.string.lock_password_chosen
        }), stringResource(R.string.lock_password_go), viewModel, ask.ids, back = if (view.need == LockNeed.CODE) {{ byPassword = false }} else null,
            passed = passed)
        else LockCodeStep(ask, view, viewModel, reduceMotion, { byPassword = true }, passed)
    }
}

@Composable
private fun LockCodeStep(ask: LockAsk, view: LockView, viewModel: VaultViewModel, reduceMotion: Boolean, password: () -> Unit,
    passed: (LockPass) -> Unit) {
    val scope = rememberCoroutineScope()
    val typed = remember(ask, view.digits) { LockTyped(view.digits) }
    var order by remember(ask, view.scramble) { mutableStateOf(newLockOrder(view.scramble)) }
    var checking by remember(ask) { mutableStateOf(false) }
    var misses by remember(ask) { mutableIntStateOf(0) }
    var bad by remember(ask) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    DisposableEffect(typed) { onDispose { typed.clear() } }
    OnAppLeft(paused = true) { typed.clear() }
    val check = {
        checking = true
        val code = typed.take()
        scope.launch {
            val answer = viewModel.locks.checkCode(ask.ids, code)
            checking = false
            when (answer) {
                is LockAnswer.Passed -> passed(answer.pass)
                is LockAnswer.Wrong -> {
                    bad = context.resources.getQuantityString(R.plurals.lock_wrong, answer.left, answer.left)
                    order = newLockOrder(view.scramble)
                    misses++
                }
                // The view follows, and the master password takes this step's place.
                LockAnswer.MasterPasswordOnly -> Unit
                LockAnswer.NotChecked -> bad = context.getString(R.string.lock_not_checked)
            }
        }
        Unit
    }
    LockPadBody(ask.title, stringResource(if (checking) R.string.lock_checking else R.string.lock_enter), bad,
        if (checking) typed.size else typed.count, typed.size, order, misses, enabled = !checking, reduceMotion,
        way = LockPadWay(stringResource(R.string.lock_use_password_short), stringResource(R.string.lock_use_password)) { typed.clear(); password() },
        press = { digit -> if (!checking) { bad = null; if (typed.add(digit)) check() } }, erase = typed::erase)
}

/** The master password in place of the code ([ids]), or, with null, for the lock code's settings. */
@Composable
private fun LockPasswordStep(title: String, why: String, action: String, viewModel: VaultViewModel, ids: Set<String>?, back: (() -> Unit)?,
    passed: (LockPass) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var typed by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(tries) { delay(150); runCatching { field.requestFocus() }; keyboard?.show() }
    val confirm: () -> Unit = {
        if (typed.isNotEmpty() && !checking) {
            checking = true
            error = null
            val password = typed.toCharArray()
            typed = ""
            scope.launch {
                val answer = viewModel.locks.checkPassword(ids, password)
                checking = false
                when (answer) {
                    is LockPasswordAnswer.Passed -> passed(answer.pass)
                    is LockPasswordAnswer.Refused -> { error = passwordRefusal(context, answer.check); tries++ }
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LockHeading(title, why)
        SecretField(stringResource(R.string.master_password), typed, error = error, onDone = confirm,
            modifier = Modifier.focusRequester(field)) { typed = it; error = null }
        Button(onClick = confirm, enabled = typed.isNotEmpty() && !checking, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (checking) stringResource(R.string.lock_checking) else action)
        }
        if (back != null) TextButton(onClick = { typed = ""; back() }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.lock_use_code))
        }
    }
}

/** What to say after a master password that didn't pass; null when the vault locked, which says so itself. */
private fun passwordRefusal(context: Context, check: MasterPasswordCheck): String? = when (check) {
    is MasterPasswordCheck.Wrong -> context.resources.getQuantityString(R.plurals.pins_password_wrong, check.left, check.left)
    is MasterPasswordCheck.Wait -> context.getString(R.string.pins_password_wait, check.time)
    MasterPasswordCheck.NotChecked, is MasterPasswordCheck.Right -> context.getString(R.string.pins_password_failed)
    MasterPasswordCheck.Locked -> null
}

private enum class ChangeStep { PASSWORD, LENGTH, CHOOSE, AGAIN, SAVING }

/** Turns the lock code on, changes it or turns it off: the master password every time, then the new code, twice. */
@Composable
internal fun LockChangeSheet(change: LockChange, viewModel: VaultViewModel, close: () -> Unit) {
    val view by viewModel.locks.view.collectAsStateWithLifecycle()
    val reduceMotion = rememberReduceMotion()
    var step by remember(change) { mutableStateOf(ChangeStep.PASSWORD) }
    var digits by remember(change) { mutableIntStateOf(view.digits) }
    var pass by remember(change) { mutableStateOf<LockPass?>(null) }
    // The new code as it was first typed, until it is typed again.
    val first = remember(change) { FirstCode() }
    var mismatch by remember(change) { mutableStateOf(false) }
    var misses by remember(change) { mutableIntStateOf(0) }
    DisposableEffect(change) { onDispose { first.wipe(); pass?.let(viewModel.locks::done) } }
    // The master password counts for this one sitting.
    OnAppLeft(leave = close)
    PinSheetWindow({ first.wipe() }, close, viewModel, reduceMotion) { dismiss ->
        LockSheetClose(dismiss)
        when (step) {
            ChangeStep.PASSWORD -> LockPasswordStep(stringResource(R.string.lock_confirm_title), stringResource(when (change) {
                LockChange.TURN_ON -> R.string.lock_confirm_on
                LockChange.CHANGE -> R.string.lock_confirm_change
                LockChange.TURN_OFF -> R.string.lock_confirm_off
            }), stringResource(if (change == LockChange.TURN_OFF) R.string.lock_turn_off else R.string.lock_password_go), viewModel, ids = null,
                back = null) { got ->
                pass = got
                if (change != LockChange.TURN_OFF) step = ChangeStep.LENGTH
                else {
                    step = ChangeStep.SAVING
                    viewModel.turnOffLockCode(got) { close() }
                }
            }
            ChangeStep.LENGTH -> LengthStep { chosen -> digits = chosen; step = ChangeStep.CHOOSE }
            ChangeStep.CHOOSE, ChangeStep.AGAIN -> {
                val again = step == ChangeStep.AGAIN
                NewCodeStep(again, digits, view.scramble, misses, reduceMotion,
                    bad = if (mismatch && !again) stringResource(R.string.lock_new_mismatch) else null,
                    easy = again && first.easy, startOver = { first.wipe(); mismatch = false; step = ChangeStep.CHOOSE }) { code ->
                    val got = pass
                    when {
                        !again -> { first.keep(code); mismatch = false; step = ChangeStep.AGAIN }
                        !first.matches(code) || got == null -> {
                            code.fill('\u0000')
                            first.wipe()
                            mismatch = true
                            misses++
                            step = ChangeStep.CHOOSE
                        }
                        else -> {
                            first.wipe()
                            step = ChangeStep.SAVING
                            viewModel.setLockCode(got, code) { close() }
                        }
                    }
                }
            }
            ChangeStep.SAVING -> Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 40.dp)) {
                LockHeading(stringResource(R.string.lock_settings_title), stringResource(R.string.lock_saving))
            }
        }
    }
}

/** 4 or 6 digits. */
@Composable
private fun LengthStep(choose: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LockHeading(stringResource(R.string.lock_length_title), stringResource(R.string.lock_length_text))
        SettingsGroup(null) {
            SettingsRow(stringResource(R.string.lock_length_four), { choose(4) }, supporting = stringResource(R.string.lock_length_four_text))
            SettingsRowDivider(inset = false)
            SettingsRow(stringResource(R.string.lock_length_six), { choose(6) }, supporting = stringResource(R.string.lock_length_six_text))
        }
    }
}

/** The new code, or, with [again], the same once more. [entered] gets it and wipes it. */
@Composable
private fun NewCodeStep(again: Boolean, digits: Int, scramble: Boolean, misses: Int, reduceMotion: Boolean, bad: String?, easy: Boolean,
    startOver: () -> Unit, entered: (CharArray) -> Unit) {
    val typed = remember(again, digits) { LockTyped(digits) }
    val order = remember(again, digits, misses, scramble) { newLockOrder(scramble) }
    DisposableEffect(typed) { onDispose { typed.clear() } }
    LockPadBody(stringResource(if (again) R.string.lock_new_again else R.string.lock_new_choose),
        if (again) stringResource(R.string.lock_new_again_text) else quantityText(R.plurals.lock_digits, digits, digits),
        bad, typed.count, typed.size, order, misses, enabled = true, reduceMotion,
        way = if (again) LockPadWay(stringResource(R.string.lock_start_over), stringResource(R.string.lock_start_over)) { typed.clear(); startOver() } else null,
        press = { digit -> if (typed.add(digit)) entered(typed.take()) }, erase = typed::erase,
        hint = if (easy) stringResource(R.string.lock_new_easy) else null)
}

/** The first entry of a new code. Never printed, wiped as soon as the second one was compared. */
private class FirstCode {
    private var code: CharArray? = null
    val easy: Boolean get() = code?.let { digits -> LockRules.isEasy(object : CharSequence {
        override val length get() = digits.size
        override fun get(index: Int) = digits[index]
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = throw UnsupportedOperationException()
        override fun toString() = "code"
    }) } == true

    fun keep(typed: CharArray) { wipe(); code = typed }
    fun matches(typed: CharArray): Boolean = code?.contentEquals(typed) == true
    fun wipe() { code?.fill('\u0000'); code = null }
}
