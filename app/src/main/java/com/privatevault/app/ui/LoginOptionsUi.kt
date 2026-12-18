package com.privatevault.app

import androidx.compose.ui.res.stringResource
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.controls.TextButton
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Password
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.privatevault.app.autofill.AutofillPreferences
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.*

/**
 * Settings > Autofill: whether Nuvori is Android's Autofill service (one main action while it isn't), the browsers,
 * Passwords & passkeys in apps, then the Filling and Cards & details groups. Each switch keeps its own stored value;
 * the longer explanations are behind (i). [openSignIns] opens the Sign-ins page; [nfc] is the NFC row for cards.
 */
@Composable
internal fun AutofillPreference(refreshCopy: () -> Unit = {}, openSignIns: (() -> Unit)? = null,
    nfc: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("vault_preferences", android.content.Context.MODE_PRIVATE) }
    var keyboardSuggestions by remember { mutableStateOf(AutofillPreferences.keyboardSuggestions(context)) }
    var unlockedProfiles by remember { mutableStateOf(preferences.getBoolean("autofill_unlocked_profiles", false)) }
    var copyLinkedCode by remember { mutableStateOf(AutofillPreferences.copyLinkedCode(context)) }
    var offerLockedProfiles by remember { mutableStateOf(AutofillPreferences.offerLockedProfiles(context)) }
    var offerCards by remember { mutableStateOf(AutofillPreferences.offerCards(context)) }
    var signInReminders by remember { mutableStateOf(AutofillPreferences.signInReminders(context)) }
    val autofillEnabled = rememberAutofillServiceEnabled()
    val browsersInfo = SettingsInfo(stringResource(R.string.browsers_and_in_app_pages), infoText(
        stringResource(R.string.linked_native_apps_and_exact_https_sites),
        stringResource(R.string.in_chrome_or_brave_enable_autofill_using),
        stringResource(R.string.in_app_webviews_require_you_to_choose_a)))
    val browserSettingsRow: @Composable () -> Unit = {
        SettingsRow(stringResource(R.string.pages_autofill_browser_settings), icon = Icons.Outlined.Language, end = RowEnd.External,
            onClick = {
                val intent = Intent(Intent.ACTION_APPLICATION_PREFERENCES).addCategory(Intent.CATEGORY_DEFAULT)
                    .addCategory(Intent.CATEGORY_APP_BROWSER).addCategory(Intent.CATEGORY_PREFERENCE)
                runCatching { context.startActivity(Intent.createChooser(intent, context.getString(R.string.pages_autofill_browser_chooser))) }
            })
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (autofillEnabled) {
            BrowserAutofillStatusSection(browsersInfo, browserSettingsRow)
        } else {
            StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.nuvori_is_not_your_autofill_service),
                message = stringResource(R.string.pages_autofill_off_message))
            SettingsPrimaryButton(stringResource(R.string.choose_nuvori_autofill), icon = NuvoriIcons.Password, onClick = {
                context.startActivity(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:${context.packageName}")))
            })
            SettingsGroup(stringResource(R.string.pages_autofill_browsers), info = browsersInfo) { browserSettingsRow() }
        }
        if (android.os.Build.VERSION.SDK_INT >= 34) SettingsGroup(null) {
            SettingsRow(stringResource(R.string.pages_autofill_in_apps), icon = NuvoriIcons.Passkey, end = RowEnd.External, onClick = {
                runCatching { androidx.credentials.CredentialManager.create(context).createSettingsPendingIntent().send() }
            })
        }
        SettingsGroup(stringResource(R.string.pages_autofill_group_filling)) {
            val howTitle = stringResource(R.string.how_logins_appear)
            SettingsChoiceRow(howTitle, keyboardSuggestions, listOf(
                SettingsChoice(false, stringResource(R.string.pages_autofill_picker), stringResource(R.string.pages_autofill_picker_supporting)),
                SettingsChoice(true, stringResource(R.string.pages_autofill_keyboard), stringResource(R.string.pages_autofill_keyboard_supporting)),
            ), onSelect = { keyboard ->
                keyboardSuggestions = keyboard
                preferences.edit().putBoolean("autofill_keyboard_suggestions", keyboard).apply()
            }, icon = NuvoriIcons.Autofill, info = SettingsInfo(howTitle, stringResource(R.string.pages_autofill_how_info)))
            if (!keyboardSuggestions) {
                SettingsRowDivider()
                SingleMatchFillSwitch()
            }
            SettingsRowDivider()
            val copyTitle = stringResource(R.string.copy_linked_code_after_filling)
            SettingsToggleRow(copyTitle, copyLinkedCode, { enabled ->
                copyLinkedCode = enabled
                AutofillPreferences.setCopyLinkedCode(context, enabled)
            }, icon = NuvoriIcons.Code, supporting = stringResource(R.string.pages_copy_code_supporting),
                info = SettingsInfo(copyTitle, stringResource(R.string.pages_copy_code_info)))
            SettingsRowDivider()
            val remindTitle = stringResource(R.string.remind_me_how_i_signed_in)
            SettingsToggleRow(remindTitle, signInReminders, { enabled ->
                signInReminders = enabled
                AutofillPreferences.setSignInReminders(context, enabled)
            }, icon = NuvoriIcons.LogIn, supporting = stringResource(R.string.pages_reminders_supporting),
                info = SettingsInfo(remindTitle, stringResource(R.string.pages_reminders_info)))
            if (openSignIns != null) {
                SettingsRowDivider()
                SettingsRow(stringResource(R.string.pages_saved_sign_ins), openSignIns, icon = NuvoriIcons.History)
            }
        }
        SettingsGroup(stringResource(R.string.pages_autofill_group_cards)) {
            val cardsTitle = stringResource(R.string.offer_to_fill_cards)
            SettingsToggleRow(cardsTitle, offerCards, { enabled ->
                offerCards = enabled
                AutofillPreferences.setOfferCards(context, enabled)
            }, icon = NuvoriIcons.Card, supporting = stringResource(R.string.pages_cards_supporting),
                info = SettingsInfo(cardsTitle, stringResource(R.string.pages_cards_info)))
            SettingsRowDivider()
            val contactTitle = stringResource(R.string.offer_to_fill_contact_details)
            SettingsToggleRow(contactTitle, offerLockedProfiles, { enabled ->
                offerLockedProfiles = enabled
                AutofillPreferences.setOfferLockedProfiles(context, enabled)
            }, icon = NuvoriIcons.Note, supporting = stringResource(R.string.pages_contact_supporting),
                info = SettingsInfo(contactTitle, stringResource(R.string.pages_contact_info)))
            SettingsRowDivider()
            val unlockTitle = stringResource(R.string.offer_saved_details_without_vault_unlock)
            SettingsToggleRow(unlockTitle, unlockedProfiles, { enabled ->
                unlockedProfiles = enabled
                preferences.edit().putBoolean("autofill_unlocked_profiles", enabled).apply()
                if (enabled) refreshCopy()
                else com.privatevault.app.autofill.UnlockedProfileStore(context).clear()
            }, icon = NuvoriIcons.Lock, info = SettingsInfo(unlockTitle, infoText(stringResource(R.string.pages_without_unlock_info),
                stringResource(R.string.anyone_using_your_unlocked_phone_can_cho))))
            if (nfc != null) {
                SettingsRowDivider()
                nfc()
            }
        }
        // A security warning: kept in view for as long as the details fill without unlock.
        if (unlockedProfiles) StatusBanner(kind = StatusKind.WARNING,
            message = stringResource(R.string.anyone_using_your_unlocked_phone_can_cho))
    }
}

/**
 * Settings > Appearance > Lists: the use counts on the Passwords list, and Reset use counts (red, last on the page,
 * asks first). "Most used" and the counts add up the uses of every synced device (ItemUsageStore, item-usage-v1).
 */
@Composable
internal fun UseCountsSettings(onUsageCleared: () -> Unit = {}) {
    val context = LocalContext.current
    val usageScope = rememberCoroutineScope()
    var showCounts by remember { mutableStateOf(com.privatevault.app.security.UseCountsPreference.show(context)) }
    var confirmReset by remember { mutableStateOf(false) }
    SettingsGroup(stringResource(R.string.pages_lists_group)) {
        val showTitle = stringResource(R.string.pages_show_use_counts)
        SettingsToggleRow(showTitle, showCounts, { show ->
            showCounts = show
            com.privatevault.app.security.UseCountsPreference.setShow(context, show)
        }, icon = NuvoriIcons.Activity, supporting = stringResource(R.string.pages_show_use_counts_supporting),
            info = SettingsInfo(showTitle, stringResource(R.string.logins_you_fill_most_on_this_phone_come)))
        SettingsRowDivider()
        SettingsRow(stringResource(R.string.clear_most_used), { confirmReset = true }, icon = NuvoriIcons.History,
            end = RowEnd.Action, danger = true)
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text(stringResource(R.string.pages_reset_use_counts_title)) },
        text = { Text(stringResource(R.string.pages_reset_use_counts_message)) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                confirmReset = false
                usageScope.launch {
                    val reset = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { com.privatevault.app.security.ItemUsageStore.resetAll(context) }.isSuccess
                    }
                    if (reset) onUsageCleared()
                }
            }) { Text(stringResource(R.string.pages_reset), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
internal fun LoginOptions(apps: String, signatures: String, authenticatorId: String, codes: List<VaultEntry>,
    onApps: (String, String) -> Unit, onCode: (String) -> Unit, onGenerated: (String) -> Unit, showGenerate: Boolean = true) {
    val context = LocalContext.current
    var showApps by remember { mutableStateOf(false) }
    var showCodes by remember { mutableStateOf(false) }
    var showGenerator by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The password editor shows Generate in the password field itself, and asks for it here no more.
        if (showGenerate) OutlinedButton(onClick = { showGenerator = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.generate_password)) }
        // Two rows, each opening its picker: the apps this login fills in, and its linked authenticator code.
        val linkedCode = codes.find { it.id == authenticatorId }
        val appsTitle = stringResource(R.string.linked_apps)
        SettingsGroup(null) {
            // Kept in view: only apps the user trusts should get this login. The rest of the rule is behind (i).
            SettingsRow(appsTitle, { showApps = true }, icon = NuvoriIcons.Phone,
                supporting = stringResource(R.string.p2e_linked_apps_supporting),
                end = RowEnd.Value(linkedAppPackages(apps).size.toString(), chevron = false),
                info = SettingsInfo(appsTitle, stringResource(R.string.only_authorize_apps_you_trust_selecting)))
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.linked_code), { showCodes = true }, icon = NuvoriIcons.Code,
                supporting = linkedCode?.let { "${it.title} · ${it.primaryValue}" },
                end = if (linkedCode == null) RowEnd.Value(stringResource(R.string.none), chevron = false) else RowEnd.Action)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp)) }
    }
    if (showGenerator) PasswordGeneratorDialog(onDismiss = { showGenerator = false }) { onGenerated(it); showGenerator = false }
    if (showApps) CodeAppLinksPicker(apps, { showApps = false }) { selected ->
        val old = signatures.lineSequence().filter { it.contains('=') }.associate { it.substringBefore('=') to it.substringAfter('=') }
        val identities = linkedAppPackages(selected).map { name -> name to (appSigningIdentity(context, name) ?: old[name]) }
        if (identities.any { it.second.isNullOrBlank() }) error = "Couldn't verify one of these apps. Install it before authorizing autofill."
        else { onApps(selected, identities.joinToString("\n") { "${it.first}=${it.second}" }); error = null; showApps = false }
    }
    if (showCodes) AlertDialog(onDismissRequest = { showCodes = false }, title = { Text(stringResource(R.string.link_existing_authenticator)) },
        text = { LazyColumn(Modifier.heightIn(max = 360.dp)) {
            item { Text(stringResource(R.string.the_code_stays_in_codes_and_is_shown_wit)) }
            item { TextButton(onClick = { onCode(""); showCodes = false }) { Text(stringResource(R.string.no_linked_authenticator)) } }
            items(codes, key = { it.id }) { code -> TextButton(onClick = { onCode(code.id); showCodes = false }) { Text("${code.title} · ${code.primaryValue}") } }
            if (codes.isEmpty()) item { Text(stringResource(R.string.add_an_authenticator_in_codes_first)) }
        } }, confirmButton = { TextButton(onClick = { showCodes = false }) { Text(stringResource(R.string.close)) } })
}
