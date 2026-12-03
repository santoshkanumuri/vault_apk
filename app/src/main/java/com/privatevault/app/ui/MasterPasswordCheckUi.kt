package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.security.MasterPasswordStrength
import com.privatevault.app.security.MasterPasswordStrength.Reason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * Master password strength (security review SEC-4): the hint and the check under every new master password field
 * (setup, Change master password, Forgot it?), and the prompt after an unlock with a password that doesn't pass.
 * The rule itself is MasterPasswordStrength.
 */

/** [acceptable] is true only once the check of the password now in the field has passed; [hint] goes under the field. */
internal class MasterPasswordStrengthState(val acceptable: Boolean, val hint: String?)

/** Waits for a pause in typing before running zxcvbn, which takes a moment on long passwords. */
private const val CHECK_DELAY_MS = 150L

/**
 * Checks [password] off the main thread as it changes. Until the check of the current text is done,
 * [MasterPasswordStrengthState.acceptable] is false and the hint of the previous text stays, so it doesn't flicker.
 */
@Composable
internal fun rememberMasterPasswordCheck(password: String, userInputs: List<String>): MasterPasswordStrengthState {
    LaunchedEffect(Unit) { withContext(Dispatchers.Default) { MasterPasswordStrength.warmUp() } }
    // Keyed by the text, so a new keystroke drops the last verdict at once.
    val current = remember(password) { mutableStateOf<MasterPasswordStrength.Result?>(null) }
    var shown by remember { mutableStateOf<MasterPasswordStrength.Result?>(null) }
    val short = MasterPasswordStrength.isTooShort(password)
    LaunchedEffect(password, userInputs) {
        if (short) { shown = null; return@LaunchedEffect }
        delay(CHECK_DELAY_MS)
        val result = withContext(Dispatchers.Default) { MasterPasswordStrength.check(password, userInputs) }
        current.value = result
        shown = result
    }
    val hint = when {
        password.isEmpty() -> null
        short -> stringResource(R.string.master_password_check_too_short, MasterPasswordStrength.MIN_LENGTH)
        else -> shown?.let { masterPasswordHint(it) }
    }
    return MasterPasswordStrengthState(!short && current.value?.acceptable == true, hint)
}

@Composable
private fun masterPasswordHint(result: MasterPasswordStrength.Result): String? = when {
    !result.acceptable -> stringResource(R.string.master_password_check_weak, stringResource(reasonText(result.reason)))
    result.score == null -> null
    result.score >= 4 -> stringResource(R.string.master_password_check_very_strong)
    else -> stringResource(R.string.master_password_check_strong)
}

private fun reasonText(reason: Reason?): Int = when (reason) {
    Reason.TOO_SHORT, Reason.TOO_SIMPLE, null -> R.string.master_password_check_reason_too_simple
    Reason.PERSONAL -> R.string.master_password_check_reason_personal
    Reason.COMMON_PASSWORD -> R.string.master_password_check_reason_common_password
    Reason.COMMON_WITH_CHANGES -> R.string.master_password_check_reason_common_with_changes
    Reason.WORD_AND_YEAR -> R.string.master_password_check_reason_word_and_year
    Reason.WORD_AND_NUMBERS -> R.string.master_password_check_reason_word_and_numbers
    Reason.SINGLE_WORD -> R.string.master_password_check_reason_single_word
    Reason.NAMES -> R.string.master_password_check_reason_names
    Reason.KEYBOARD -> R.string.master_password_check_reason_keyboard
    Reason.REPEATS -> R.string.master_password_check_reason_repeats
    Reason.SEQUENCE -> R.string.master_password_check_reason_sequence
    Reason.DATES -> R.string.master_password_check_reason_dates
}

/**
 * After an unlock with a master password that doesn't pass ([VaultViewModel.weakMasterPasswordPrompt]), on the managing
 * device or one that isn't paired: one dialog with Change password and Not now. It records when it showed, and
 * doesn't show again for 30 days. Change password opens Settings > Security.
 */
@Composable
internal fun WeakMasterPasswordPrompt(viewModel: VaultViewModel, openSecurity: () -> Unit) {
    val due by viewModel.weakMasterPasswordPrompt.collectAsStateWithLifecycle()
    if (!due) return
    LaunchedEffect(Unit) { viewModel.weakMasterPasswordPromptShown() }
    AlertDialog(
        modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onDismissRequest = viewModel::dismissWeakMasterPasswordPrompt,
        title = { Text(stringResource(R.string.master_password_check_prompt_title)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.master_password_check_prompt_body))
            Text(stringResource(R.string.master_password_check_prompt_note), style = MaterialTheme.typography.bodySmall)
        } },
        confirmButton = { Button(onClick = { viewModel.dismissWeakMasterPasswordPrompt(); openSecurity() }) {
            Text(stringResource(R.string.master_password_check_prompt_change))
        } },
        dismissButton = { TextButton(onClick = viewModel::dismissWeakMasterPasswordPrompt) {
            Text(stringResource(R.string.master_password_check_prompt_later))
        } },
    )
}
