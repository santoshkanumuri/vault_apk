package com.privatevault.app

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.controls.TextButton
import com.privatevault.app.security.PasswordCrypto
import kotlinx.coroutines.flow.first
import javax.crypto.Cipher

/*
 * Forgot it? Set a new one (security review SEC-3a). The lock screen explains the choice and, while fingerprint or
 * face unlock still works, unlocks with it first. In the open vault the dialog takes the new password, then asks for
 * a fresh strong fingerprint or face check that opens this phone's fingerprint session, and only then saves
 * (VaultViewModel.setForgottenPassword). The choice itself is in ForgotPasswordLogic.kt.
 */

private val forgotDialogModifier = Modifier.imePadding().widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp)

// No screenshots or screen recording while a password is on screen, as in the other password dialogs.
private val forgotDialogProperties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)

/**
 * The lock screen's link under the master password field. [canUseBiometric]: a fingerprint or face session is valid.
 * [onUseRecoveryKit]: this device has a Recovery Kit (RecoveryKitLockUi.kt), offered first.
 */
@Composable
internal fun ForgotPasswordLink(canUseBiometric: Boolean, onUseRecoveryKit: (() -> Unit)? = null, onUnlockWithBiometric: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(R.string.forgot_password_link))
    }
    if (!open) return
    val option = forgotPasswordOption(unlocked = false, biometricSession = canUseBiometric, role = null)
    val close = { open = false }
    AlertDialog(
        modifier = forgotDialogModifier,
        properties = forgotDialogProperties,
        onDismissRequest = close,
        title = { Text(stringResource(R.string.forgot_password_title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onUseRecoveryKit != null) {
                Text(stringResource(R.string.recovery_kit_forgot_body))
                OutlinedButton(onClick = { open = false; onUseRecoveryKit() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.recovery_kit_use))
                }
            }
            if (option == ForgotPasswordOption.UNLOCK_WITH_BIOMETRIC) {
                Text(stringResource(R.string.sc_forgot_locked_biometric))
                Text(stringResource(R.string.sc_forgot_locked_sync), style = MaterialTheme.typography.bodySmall)
            } else {
                NoRecoveryText(withKit = onUseRecoveryKit != null)
                // Starting over deletes this vault: the text stays one tap away, under a red heading that says so.
                ExpandableSection(stringResource(R.string.sc_forgot_start_over), danger = true) {
                    Text(stringResource(R.string.sc_forgot_reset), style = MaterialTheme.typography.bodySmall)
                }
            }
        } },
        confirmButton = {
            if (option == ForgotPasswordOption.UNLOCK_WITH_BIOMETRIC) Button(onClick = { open = false; onUnlockWithBiometric() }) {
                Text(stringResource(R.string.forgot_password_unlock_action))
            } else Button(onClick = close) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = if (option == ForgotPasswordOption.UNLOCK_WITH_BIOMETRIC) {
            { TextButton(onClick = close) { Text(stringResource(R.string.cancel)) } }
        } else null,
    )
}

/** In the open vault: opens the new password dialog after an unlock that the lock screen's Forgot it? asked for. */
@Composable
internal fun ForgotMasterPasswordHost(viewModel: VaultViewModel, openDevices: () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (viewModel.takeForgotPasswordRequest()) open = true }
    if (open) ForgotMasterPasswordDialog(viewModel, openDevices = openDevices, onClose = { open = false })
}

/**
 * Set a new master password without the current one, from the open vault (Settings or after the lock screen).
 * [openDevices] opens Devices & sync, for a managing device that is lost.
 */
@Composable
internal fun ForgotMasterPasswordDialog(viewModel: VaultViewModel, openDevices: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.fragmentActivity() }
    val strongBiometric = remember(context) {
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }
    var found by remember { mutableStateOf<ForgotPasswordCheck?>(null) }
    LaunchedEffect(Unit) { found = viewModel.forgotPasswordCheck() }
    var replacement by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var prompting by remember { mutableStateOf(false) }
    // Closes once a new password is submitted. After the screen rotates during the fingerprint or face prompt, the
    // prompt still answers the dialog shown before, so the one shown now closes here instead of staying open empty.
    val currentOnClose by rememberUpdatedState(onClose)
    LaunchedEffect(Unit) {
        val shown = viewModel.forgotPasswordSubmissions.value
        viewModel.forgotPasswordSubmissions.first { it != shown }
        prompting = false; replacement = ""; confirm = ""
        currentOnClose()
    }
    val check = found
    val option = check?.let {
        forgotPasswordOption(unlocked = true, biometricSession = it.biometricSession && strongBiometric && activity != null, role = it.role)
    }
    val strength = rememberMasterPasswordCheck(replacement, remember { viewModel.masterPasswordContext() })
    val valid = replacement.length >= PasswordCrypto.MIN_PASSWORD_LENGTH && replacement == confirm && strength.acceptable
    val close = { if (!prompting) { replacement = ""; confirm = ""; onClose() } }
    val promptTitle = stringResource(R.string.forgot_password_prompt_title)
    val promptSubtitle = stringResource(R.string.forgot_password_prompt_subtitle)
    val promptCancel = stringResource(R.string.cancel)
    val promptUnavailable = stringResource(R.string.forgot_password_prompt_unavailable)
    val submit: () -> Unit = submit@{
        if (option != ForgotPasswordOption.SET_NEW_PASSWORD || !valid || prompting) return@submit
        val host = activity
        // A fresh cipher for each try: the session may have ended while the dialog was open.
        val cipher = viewModel.forgotPasswordCipher()
        if (host == null || cipher == null) {
            found = check?.copy(biometricSession = false)
            return@submit
        }
        prompting = true
        confirmForgotPassword(host, cipher, promptTitle, promptSubtitle, promptCancel,
            onSuccess = { authenticated ->
                prompting = false
                viewModel.setForgottenPassword(authenticated, replacement.toCharArray())
                replacement = ""; confirm = ""
                onClose()
            },
            onEnd = { message ->
                // Cancelled or failed: nothing changes, and the typed password stays for another try.
                prompting = false
                message?.let { viewModel.notify(it, StatusKind.WARNING) }
            },
            unavailable = promptUnavailable)
    }
    AlertDialog(
        modifier = forgotDialogModifier,
        properties = forgotDialogProperties,
        onDismissRequest = close,
        title = { Text(stringResource(R.string.forgot_password_title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (check == null || option == null) Text(stringResource(R.string.forgot_password_checking))
            else when (option) {
                ForgotPasswordOption.SET_NEW_PASSWORD -> {
                    TextWithInfo(stringResource(R.string.sc_forgot_set_body), SettingsInfo(
                        stringResource(R.string.sc_forgot_session_info_title), stringResource(R.string.forgot_password_session_note)))
                    if (check.role == ForgotPasswordRole.MANAGING) Text(stringResource(R.string.sc_forgot_set_group))
                    SecretField(stringResource(R.string.forgot_password_new_field), replacement,
                        supporting = strength.hint) { replacement = it }
                    SecretField(stringResource(R.string.forgot_password_confirm_field), confirm,
                        error = if (confirm.isNotEmpty() && confirm != replacement) stringResource(R.string.forgot_password_mismatch) else null,
                        onDone = submit) { confirm = it }
                    StatusBanner(kind = StatusKind.WARNING, message = stringResource(R.string.forgot_password_warning))
                    Text(stringResource(R.string.backup_files_you_saved_yourself_still_op), style = MaterialTheme.typography.bodySmall)
                }
                ForgotPasswordOption.ASK_MANAGING_DEVICE -> {
                    if (!managerMarkedLost(viewModel)) Text(check.detail?.let { stringResource(R.string.sc_forgot_ask_manager, it) }
                        ?: stringResource(R.string.sc_forgot_ask_manager_unnamed))
                    LostManagerNote(viewModel) { close(); openDevices() }
                }
                ForgotPasswordOption.WAIT -> Text(check.detail ?: stringResource(R.string.forgot_password_check_failed))
                ForgotPasswordOption.CANNOT_RECOVER, ForgotPasswordOption.UNLOCK_WITH_BIOMETRIC -> {
                    NoRecoveryText()
                    Text(stringResource(R.string.forgot_password_still_open), style = MaterialTheme.typography.bodySmall)
                }
            }
        } },
        confirmButton = {
            when (option) {
                ForgotPasswordOption.SET_NEW_PASSWORD -> Button(onClick = submit, enabled = valid && !prompting) {
                    Text(stringResource(R.string.forgot_password_set_action))
                }
                null -> TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
                else -> Button(onClick = close) { Text(stringResource(R.string.ok)) }
            }
        },
        dismissButton = if (option == ForgotPasswordOption.SET_NEW_PASSWORD) {
            { TextButton(onClick = close, enabled = !prompting) { Text(stringResource(R.string.cancel)) } }
        } else null,
    )
}

/**
 * Why the master password can't be recovered here (in view), and what may still help (folded under "Other ways back
 * in"). [withKit]: a Recovery Kit is offered above.
 */
@Composable
private fun NoRecoveryText(withKit: Boolean = false) {
    if (!withKit) Text(stringResource(R.string.sc_forgot_cannot_recover))
    ExpandableSection(stringResource(R.string.sc_forgot_other_ways)) {
        Text(stringResource(R.string.sc_forgot_other_device), style = MaterialTheme.typography.bodySmall)
        Text(stringResource(R.string.sc_forgot_backups), style = MaterialTheme.typography.bodySmall)
    }
}

private fun Context.fragmentActivity(): FragmentActivity? {
    var host: Context = this
    while (host is ContextWrapper && host !is FragmentActivity) host = host.baseContext ?: return null
    return host as? FragmentActivity
}

/**
 * A fresh strong fingerprint or face check that unlocks [cipher] (the fingerprint session's, from
 * [VaultViewModel.forgotPasswordCipher]). Strong biometrics only, never the screen lock: the session key accepts
 * nothing else, and this path offers nothing else. [onEnd] gets the system's message, or null when the user cancelled.
 */
private fun confirmForgotPassword(activity: FragmentActivity, cipher: Cipher, title: String, subtitle: String, cancel: String,
    onSuccess: (Cipher) -> Unit, onEnd: (String?) -> Unit, unavailable: String) {
    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                // Only the cipher that Keystore unlocked for this check opens the session; a faked callback has none.
                val authenticated = result.cryptoObject?.cipher
                if (authenticated != null) onSuccess(authenticated) else onEnd(null)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val dismissed = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED || errorCode == BiometricPrompt.ERROR_CANCELED
                onEnd(if (dismissed) null else errString.toString().ifBlank { unavailable })
            }
        })
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .setNegativeButtonText(cancel)
        .build()
    runCatching { prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher)) }.onFailure { onEnd(unavailable) }
}
