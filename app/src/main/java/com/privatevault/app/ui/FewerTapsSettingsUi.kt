package com.privatevault.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.privatevault.app.autofill.SingleMatchFill
import com.privatevault.app.passkeys.PasskeySiteIndexStore
import kotlinx.coroutines.launch

/** AF-4's switch, under "How logins appear" while the account picker is chosen. */
@Composable
internal fun SingleMatchFillSwitch() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(SingleMatchFill.enabled(context)) }
    SettingsSwitchRow(stringResource(R.string.fewer_taps_fill_single_match), enabled, { on ->
        enabled = on
        SingleMatchFill.setEnabled(context, on)
    }, description = stringResource(R.string.fewer_taps_fill_single_match_description))
}

/**
 * PK-1's switch on the Passkeys page (Android 14 or newer). Off deletes the site index and its key at once.
 * [onTurnedOn] writes a new index from the unlocked vault.
 */
@Composable
internal fun PasskeySheetSection(onTurnedOn: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(PasskeySiteIndexStore.enabled(context)) }
    SettingsSection(stringResource(R.string.fewer_taps_passkey_sheet)) {
        SettingsSwitchRow(stringResource(R.string.fewer_taps_offer_only_with_passkey), enabled, { on ->
            enabled = on
            scope.launch {
                PasskeySiteIndexStore.setEnabled(context, on)
                if (on) onTurnedOn()
            }
        }, description = stringResource(R.string.fewer_taps_offer_only_with_passkey_description))
    }
}
