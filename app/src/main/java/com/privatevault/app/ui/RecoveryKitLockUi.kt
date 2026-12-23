package com.privatevault.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.security.PasswordCrypto
import com.privatevault.app.security.RecoveryKitRules
import kotlinx.coroutines.launch

/*
 * The lock screen's Use your Recovery Kit (SPEC 5.1) and the new master password screen after it (SPEC 5.2). While
 * that screen shows, the vault stays Locked for everything else; the steps are in VaultViewModel.
 */

/**
 * For the lock screen's Forgot it?: the action that opens Use your Recovery Kit, or null when this device has no kit
 * record (SPEC 5.1). Also shows that dialog while it's open.
 */
@Composable
internal fun rememberRecoveryKitUnlock(viewModel: VaultViewModel): (() -> Unit)? {
    val available = remember { viewModel.lockScreenHasRecoveryKit() }
    var open by remember { mutableStateOf(false) }
    if (open) RecoveryKitUnlockDialog(viewModel, onClose = { open = false })
    return if (available) ({ open = true }) else null
}

/** One field and Open (SPEC 5.1). Kit tries have no throttle and don't count as wrong passwords. */
@Composable
private fun RecoveryKitUnlockDialog(viewModel: VaultViewModel, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val checking by viewModel.checkingPassword.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val ready = remember(text) { RecoveryKitRules.typing(text).ready }
    val close = { if (!checking) { text = ""; error = null; onClose() } }
    val submit = {
        if (ready && !checking) {
            val typed = text.toCharArray()
            text = ""
            scope.launch {
                val message = viewModel.unlockWithRecoveryKit(typed)
                if (message == null) onClose() else error = message
            }
        }
    }
    AlertDialog(
        modifier = Modifier.imePadding().widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = close,
        title = { Text(stringResource(R.string.recovery_kit_use)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.sc_kit_unlock_body))
            RecoveryKitKeyField(text, { text = it; error = null }, error = error, onDone = submit)
        } },
        confirmButton = { Button(onClick = submit, enabled = ready && !checking) {
            if (checking) PasswordCheckProgress(stringResource(R.string.recovery_kit_opening)) else Text(stringResource(R.string.recovery_kit_open))
        } },
        dismissButton = { TextButton(onClick = close, enabled = !checking) { Text(stringResource(R.string.cancel)) } },
    )
}

/** While the vault is locked: the new master password screen after a kit unlock, otherwise [unlockScreen]. */
@Composable
internal fun RecoveryKitLockGate(viewModel: VaultViewModel, unlockScreen: @Composable () -> Unit) {
    val reset by viewModel.kitReset.collectAsStateWithLifecycle()
    val view = reset
    if (view == null) unlockScreen() else RecoveryKitNewPasswordScreen(viewModel, view)
}

/**
 * "Set a new master password" (SPEC 5.2), by this device's role: alone or managing, the new password; not managing,
 * the switch to the managing device's new password when it's here, otherwise the wait text with Try again; waiting,
 * its reason. Where the new password can't be set here, a third choice is the way out when the managing device is gone
 * ([KitWayOutChoice]). Lock (or Back) wipes the key and changes nothing, so the kit can be used again.
 */
@Composable
private fun RecoveryKitNewPasswordScreen(viewModel: VaultViewModel, view: KitResetView) {
    var replacement by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var switchPassword by remember { mutableStateOf("") }
    val lock = { if (!view.busy) { replacement = ""; confirm = ""; switchPassword = ""; viewModel.cancelRecoveryKitReset() } }
    BackHandler(onBack = lock)
    val title = stringResource(if (view.stage == KitResetStage.SWITCH) R.string.master_password_switch_title else R.string.recovery_kit_reset_title)
    CenteredAuthCard(title, stringResource(R.string.recovery_kit_reset_subtitle)) {
        when (view.stage) {
            KitResetStage.CHECKING -> PasswordCheckProgress(stringResource(R.string.forgot_password_checking))
            KitResetStage.NEW_PASSWORD -> {
                val strength = rememberMasterPasswordCheck(replacement, view.words)
                val valid = replacement.length >= PasswordCrypto.MIN_PASSWORD_LENGTH && replacement == confirm && strength.acceptable
                val save = { if (valid && !view.busy) viewModel.saveRecoveryKitPassword(replacement.toCharArray()) }
                if (view.ownGroup) Text(stringResource(R.string.lost_kit_done))
                if (view.inGroup) Text(stringResource(R.string.forgot_password_set_group))
                SecretField(stringResource(R.string.forgot_password_new_field), replacement, supporting = strength.hint) { replacement = it }
                SecretField(stringResource(R.string.forgot_password_confirm_field), confirm,
                    error = if (confirm.isNotEmpty() && confirm != replacement) stringResource(R.string.forgot_password_mismatch) else null,
                    onDone = { save() }) { confirm = it }
                StatusBanner(kind = StatusKind.WARNING, message = stringResource(R.string.forgot_password_warning))
                view.error?.let { StatusBanner(kind = StatusKind.ERROR, message = it) }
                Button(onClick = { save() }, enabled = valid && !view.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    if (view.busy) PasswordCheckProgress(stringResource(R.string.recovery_kit_saving))
                    else Text(stringResource(R.string.forgot_password_set_action))
                }
            }
            KitResetStage.SWITCH -> {
                val manager = view.name.ifBlank { stringResource(R.string.master_password_switch_manager_fallback) }
                val use = {
                    if (switchPassword.isNotEmpty() && !view.busy) {
                        viewModel.switchWithRecoveryKit(switchPassword.toCharArray())
                        switchPassword = ""
                    }
                }
                Text(stringResource(R.string.sc_switch_body, manager))
                SecretField(stringResource(R.string.master_password_switch_field), switchPassword, error = view.error, onDone = use) {
                    switchPassword = it
                }
                Button(onClick = use, enabled = switchPassword.isNotEmpty() && !view.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    if (view.busy) PasswordCheckProgress(stringResource(R.string.master_password_switch_checking))
                    else Text(stringResource(R.string.master_password_switch_confirm))
                }
                KitWayOutChoice(viewModel, view)
            }
            KitResetStage.NOT_MANAGING -> {
                Text(if (view.name.isNotBlank()) stringResource(R.string.sc_kit_not_managing, view.name)
                    else stringResource(R.string.sc_kit_not_managing_unnamed))
                // Where to set it on the managing device, one tap away.
                TextWithInfo(stringResource(R.string.recovery_kit_reset_not_managing_note), SettingsInfo(
                    stringResource(R.string.sc_kit_where_title), stringResource(R.string.sc_kit_where_text)))
                KitTryAgain(viewModel, view)
                KitWayOutChoice(viewModel, view)
            }
            KitResetStage.WAITING -> {
                Text(view.reason)
                KitTryAgain(viewModel, view)
                KitWayOutChoice(viewModel, view)
            }
        }
        TextButton(onClick = lock, enabled = !view.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.recovery_kit_reset_lock))
        }
    }
}

/** Try again on the wait screens; while [KitWayOutChoice] works it shows that instead, with what went wrong before above it. */
@Composable
private fun KitTryAgain(viewModel: VaultViewModel, view: KitResetView) {
    view.error?.let { StatusBanner(kind = StatusKind.ERROR, message = it) }
    Button(onClick = viewModel::retryKitResetRole, enabled = !view.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        if (view.busy) PasswordCheckProgress(stringResource(R.string.lost_kit_working))
        else Text(stringResource(R.string.recovery_kit_reset_try_again))
    }
}

/**
 * "I no longer have [name]" or "Use only this phone" ([kitWayOut]) with its question. Continue starts this device's own
 * group ([VaultViewModel.useOnlyThisDeviceAfterKit]); the new master password comes next.
 */
@Composable
private fun KitWayOutChoice(viewModel: VaultViewModel, view: KitResetView) {
    val wayOut = kitWayOut(view.stage)
    if (wayOut == KitWayOut.NONE) return
    // Asked again when the group turns out to be another one meanwhile.
    var asking by remember(view.stage, view.name) { mutableStateOf(false) }
    val name = view.name.trim()
    TextButton(onClick = { asking = true }, enabled = !view.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(when {
            wayOut == KitWayOut.ONLY_THIS_PHONE -> stringResource(R.string.lost_kit_only_this)
            name.isEmpty() -> stringResource(R.string.lost_kit_no_longer_unnamed)
            else -> stringResource(R.string.lost_kit_no_longer, name)
        })
    }
    if (asking && !view.busy) AlertDialog(onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.lost_kit_title)) },
        text = { Text(listOfNotNull(when {
            wayOut == KitWayOut.ONLY_THIS_PHONE -> stringResource(R.string.lost_kit_body_only_this)
            name.isEmpty() -> stringResource(R.string.lost_kit_body_unnamed)
            else -> stringResource(R.string.lost_kit_body, name)
        }, if (view.openConflicts) stringResource(R.string.lost_conflicts_open) else null).joinToString("\n\n"), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { Button(onClick = { asking = false; viewModel.useOnlyThisDeviceAfterKit() }) {
            Text(stringResource(R.string.lost_kit_continue))
        } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } })
}
