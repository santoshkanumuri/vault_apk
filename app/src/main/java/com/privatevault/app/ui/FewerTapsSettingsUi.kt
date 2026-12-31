package com.privatevault.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.privatevault.app.autofill.AutofillPreferences
import com.privatevault.app.autofill.SingleMatchFill
import com.privatevault.app.passkeys.PasskeySiteIndexStore
import kotlinx.coroutines.launch

/** AF-4's switch, a row under "How logins appear" while the account picker is chosen. */
@Composable
internal fun SingleMatchFillSwitch() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(SingleMatchFill.enabled(context)) }
    val title = stringResource(R.string.fewer_taps_fill_single_match)
    SettingsToggleRow(title, enabled, { on ->
        enabled = on
        SingleMatchFill.setEnabled(context, on)
    }, icon = NuvoriIcons.Check, supporting = stringResource(R.string.pages_single_match_supporting),
        info = SettingsInfo(title, stringResource(R.string.pages_single_match_info)))
}

/** The 30-second sign-in window's switch, for both ways logins appear. Off also ends an open window. */
@Composable
internal fun SignInWindowSwitch() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(AutofillPreferences.signInWindow(context)) }
    val title = stringResource(R.string.sign_in_window_title)
    SettingsToggleRow(title, enabled, { on ->
        enabled = on
        AutofillPreferences.setSignInWindow(context, on)
    }, icon = NuvoriIcons.Lock, supporting = stringResource(R.string.sign_in_window_supporting),
        info = SettingsInfo(title, stringResource(R.string.sign_in_window_info)))
}

/**
 * PK-1's switch on the Passkeys page (Android 14 or newer), as a row. Off deletes the site index and its key at once.
 * [onTurnedOn] writes a new index from the unlocked vault.
 */
@Composable
internal fun PasskeySheetSection(onTurnedOn: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(PasskeySiteIndexStore.enabled(context)) }
    val title = stringResource(R.string.fewer_taps_offer_only_with_passkey)
    SettingsToggleRow(title, enabled, { on ->
        enabled = on
        scope.launch {
            PasskeySiteIndexStore.setEnabled(context, on)
            if (on) onTurnedOn()
        }
    }, icon = NuvoriIcons.Passkey, supporting = stringResource(R.string.pages_passkeys_only_supporting),
        info = SettingsInfo(title, stringResource(R.string.pages_passkeys_only_info)))
}
