package com.privatevault.app

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.controls.TextButton
import com.privatevault.app.security.RecoveryKit
import com.privatevault.app.security.RecoveryKitRules
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/*
 * Settings > Security > Recovery Kit (shared spec recovery-kit/SPEC.md, section 6), the one-time offers in the open vault,
 * and the kit parts of the backup screens. The steps are in VaultViewModel; nothing here keeps a key after its screen.
 *
 * Every kit screen blocks screenshots (SPEC 7.3): the activity has FLAG_SECURE, and each dialog's own window gets it
 * too. Key text and passwords live in `remember`, never in saved state, and fields are cleared when an action ends
 * (SPEC 7.4). No copy button, sharing, QR code or file: the key is only shown, typed and printed.
 */

private val kitDialogModifier = Modifier.imePadding().widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp)

// A tap outside doesn't close a kit dialog, so a key on screen isn't lost by accident; Back and Cancel still do.
private val kitDialogProperties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false,
    securePolicy = SecureFlagPolicy.SecureOn)

internal fun recoveryKitDate(time: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(time))

/**
 * Settings > Recovery Kit: this device's kit as a status row, then its actions; Remove kit is last and red, and
 * confirms with the master password (SPEC 7.1). What a kit is, and that it is for this device only, is behind (i).
 */
@Composable
internal fun RecoveryKitSection(viewModel: VaultViewModel) {
    val info by viewModel.recoveryKit.collectAsStateWithLifecycle()
    var flow by remember { mutableStateOf<RecoveryKitFlow?>(null) }
    val current = info ?: return
    val title = stringResource(R.string.recovery_kit_title)
    val about = SettingsInfo(title, infoText(stringResource(R.string.recovery_kit_description),
        stringResource(R.string.recovery_kit_this_device_only)))
    // The page itself now says what a kit is (the status row and its (i)), so the one-time introduction card is not shown.
    when (current) {
        // Made by a newer Nuvori: kept as it is, and nothing is offered over it.
        RecoveryKitInfo.Unsupported -> StatusBanner(kind = StatusKind.WARNING, message = stringResource(R.string.recovery_kit_unsupported_record))
        RecoveryKitInfo.None -> SettingsGroup(null) {
            SettingsRow(title, onClick = null, icon = NuvoriIcons.Shield, supporting = stringResource(R.string.pages_kit_supporting),
                end = RowEnd.Value(stringResource(R.string.settings_value_off), chevron = false), info = about)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.recovery_kit_make), { flow = RecoveryKitFlow.MAKE }, icon = NuvoriIcons.Add,
                end = RowEnd.Action)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.recovery_kit_add_link), { flow = RecoveryKitFlow.ADD }, icon = NuvoriIcons.Import,
                end = RowEnd.Action)
        }
        is RecoveryKitInfo.On -> {
            KitCheckDueLine(current) { flow = RecoveryKitFlow.CHECK }
            SettingsGroup(null) {
                SettingsRow(title, onClick = null, icon = NuvoriIcons.Shield,
                    supporting = stringResource(R.string.recovery_kit_on_detail, current.kitId, recoveryKitDate(current.createdAt)),
                    end = RowEnd.Chip(StatusKind.SUCCESS, stringResource(R.string.recovery_kit_on), chevron = false), info = about)
                SettingsRowDivider()
                SettingsRow(stringResource(R.string.recovery_kit_check), { flow = RecoveryKitFlow.CHECK }, icon = NuvoriIcons.Check,
                    end = RowEnd.Action, supporting = if (current.checkedAt > 0L)
                        stringResource(R.string.check_backup_last_checked, recoveryKitDate(current.checkedAt))
                        else stringResource(R.string.check_backup_never_checked))
                SettingsRowDivider()
                SettingsRow(stringResource(R.string.recovery_kit_make_new), { flow = RecoveryKitFlow.REPLACE }, icon = NuvoriIcons.Add,
                    end = RowEnd.Action)
            }
            SettingsGroup(null) {
                SettingsRow(stringResource(R.string.recovery_kit_remove), { flow = RecoveryKitFlow.REMOVE }, icon = NuvoriIcons.Delete,
                    end = RowEnd.Action, danger = true)
            }
        }
    }
    flow?.let { RecoveryKitFlowDialog(viewModel, it, onClose = { flow = null }) }
}

/** The one-time prompts in the open vault (SPEC 3.5, 5.2, 5.3), each shown once; its action opens the matching flow. */
@Composable
internal fun RecoveryKitOffers(viewModel: VaultViewModel) {
    val offer by viewModel.recoveryKitOffer.collectAsStateWithLifecycle()
    var flow by remember { mutableStateOf<RecoveryKitFlow?>(null) }
    flow?.let { RecoveryKitFlowDialog(viewModel, it, onClose = { flow = null }) }
    val shown = offer ?: return
    val (title, body, action) = when (shown) {
        RecoveryKitOffer.REMOVED -> Triple(R.string.recovery_kit_removed_title, R.string.recovery_kit_removed_body, R.string.recovery_kit_make)
        RecoveryKitOffer.MAKE_NEW -> Triple(R.string.recovery_kit_new_offer_title, R.string.recovery_kit_new_offer_body, R.string.recovery_kit_make_new)
        RecoveryKitOffer.ADD -> Triple(R.string.recovery_kit_add_offer_title, R.string.recovery_kit_add_offer_body, R.string.recovery_kit_add_action)
    }
    val next = when (shown) {
        RecoveryKitOffer.REMOVED -> RecoveryKitFlow.MAKE
        RecoveryKitOffer.MAKE_NEW -> RecoveryKitFlow.REPLACE
        RecoveryKitOffer.ADD -> RecoveryKitFlow.ADD
    }
    AlertDialog(
        modifier = kitDialogModifier,
        properties = kitDialogProperties,
        onDismissRequest = viewModel::dismissRecoveryKitOffer,
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(body)) },
        confirmButton = { Button(onClick = { viewModel.dismissRecoveryKitOffer(); flow = next }) { Text(stringResource(action)) } },
        dismissButton = { TextButton(onClick = viewModel::dismissRecoveryKitOffer) { Text(stringResource(R.string.recovery_kit_not_now)) } },
    )
}

private enum class KitStep { INTRO, PASSWORD, SHOW, TYPE_BACK, KEY, REMOVE, DONE }

/**
 * One kit flow (SPEC 6.2 to 6.6) in one dialog: Make and Make a new kit go intro, master password, the key with Print
 * and "I've written it down", then the key typed back; Add takes the key and the master password; Check takes the key;
 * Remove confirms with the master password. Closing it forgets the key on screen ([VaultViewModel.cancelNewRecoveryKit]).
 */
@Composable
private fun RecoveryKitFlowDialog(viewModel: VaultViewModel, flow: RecoveryKitFlow, onClose: () -> Unit) {
    val info by viewModel.recoveryKit.collectAsStateWithLifecycle()
    val oldKitId = (info as? RecoveryKitInfo.On)?.kitId
    var step by remember {
        mutableStateOf(when (flow) {
            RecoveryKitFlow.MAKE, RecoveryKitFlow.REPLACE -> KitStep.INTRO
            RecoveryKitFlow.ADD, RecoveryKitFlow.CHECK -> KitStep.KEY
            RecoveryKitFlow.REMOVE -> KitStep.REMOVE
        })
    }
    var password by remember { mutableStateOf("") }
    var keyText by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf<RecoveryKitShown?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var printing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Whatever closes the dialog (Cancel, Back, a lock), the key on screen is forgotten. After a save there is none.
    DisposableEffect(Unit) { onDispose { viewModel.cancelNewRecoveryKit() } }
    val close = { if (!busy) { password = ""; keyText = ""; shown = null; onClose() } }
    val finish: (KitAnswer<String>) -> Unit = { answer ->
        when (answer) {
            is KitAnswer.Ok -> { result = answer.value; step = KitStep.DONE; shown = null }
            is KitAnswer.Error -> error = answer.message
        }
    }
    // Each action takes copies of the fields, which the view model wipes; the fields clear as soon as it ends.
    val perform: (suspend () -> Unit) -> Unit = { action ->
        if (!busy) {
            busy = true; error = null
            scope.launch { try { action() } finally { busy = false } }
        }
    }
    val submitPassword = {
        if (password.isNotEmpty()) perform {
            val typed = password.toCharArray()
            if (flow == RecoveryKitFlow.REMOVE) finish(viewModel.removeRecoveryKit(typed))
            else when (val answer = viewModel.startNewRecoveryKit(typed)) {
                is KitAnswer.Ok -> { shown = answer.value; step = KitStep.SHOW }
                is KitAnswer.Error -> error = answer.message
            }
            password = ""
        }
    }
    val typing = remember(keyText) { RecoveryKitRules.typing(keyText) }
    val submitKey = {
        val ready = typing.ready && (flow != RecoveryKitFlow.ADD || password.isNotEmpty())
        if (ready) perform {
            val typed = keyText.toCharArray()
            when (step) {
                KitStep.TYPE_BACK -> finish(viewModel.saveNewRecoveryKit(typed))
                else -> if (flow == RecoveryKitFlow.CHECK) {
                    when (val answer = viewModel.checkRecoveryKit(typed)) {
                        is KitAnswer.Ok -> { result = answer.value; step = KitStep.DONE }
                        is KitAnswer.Error -> error = answer.message
                    }
                } else {
                    val typedPassword = password.toCharArray()
                    password = ""
                    finish(viewModel.addRecoveryKit(typed, typedPassword))
                }
            }
            keyText = ""
        }
    }
    val title = when {
        step == KitStep.DONE -> stringResource(R.string.recovery_kit_title)
        step == KitStep.TYPE_BACK -> stringResource(R.string.recovery_kit_type_back_title)
        flow == RecoveryKitFlow.MAKE -> stringResource(R.string.recovery_kit_make)
        flow == RecoveryKitFlow.REPLACE -> stringResource(R.string.recovery_kit_make_new_title)
        flow == RecoveryKitFlow.ADD -> stringResource(R.string.recovery_kit_add_link)
        flow == RecoveryKitFlow.CHECK -> stringResource(R.string.recovery_kit_check)
        else -> stringResource(R.string.recovery_kit_remove_title)
    }
    AlertDialog(
        modifier = kitDialogModifier,
        properties = kitDialogProperties,
        onDismissRequest = close,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                KitStep.INTRO -> {
                    if (flow == RecoveryKitFlow.REPLACE && oldKitId != null) Text(stringResource(R.string.recovery_kit_replaces, oldKitId))
                    Text(stringResource(R.string.recovery_kit_intro))
                    StatusBanner(kind = StatusKind.WARNING, message = stringResource(R.string.recovery_kit_warning))
                    Text(stringResource(R.string.recovery_kit_this_device_only), style = MaterialTheme.typography.bodySmall)
                }
                KitStep.PASSWORD -> {
                    Text(stringResource(R.string.recovery_kit_password_body))
                    SecretField(stringResource(R.string.master_password), password, error = error, onDone = submitPassword) {
                        password = it; error = null
                    }
                }
                KitStep.SHOW -> shown?.let { key ->
                    Text(stringResource(R.string.recovery_kit_show_body))
                    RecoveryKitKeyGroups(key)
                    Text(stringResource(R.string.recovery_kit_on_detail, key.kitId, recoveryKitDate(key.createdAt)),
                        style = MaterialTheme.typography.bodyMedium)
                    key.replaces?.let { old -> Text(stringResource(R.string.recovery_kit_replaces, old), style = MaterialTheme.typography.bodySmall) }
                    OutlinedButton(onClick = { printing = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.recovery_kit_print))
                    }
                    error?.let { StatusBanner(kind = StatusKind.WARNING, message = it) }
                }
                KitStep.TYPE_BACK -> {
                    Text(stringResource(R.string.recovery_kit_type_back_body))
                    RecoveryKitKeyField(keyText, { keyText = it; error = null }, error = error, onDone = submitKey)
                }
                KitStep.KEY -> {
                    if (flow == RecoveryKitFlow.ADD) {
                        if (oldKitId != null) Text(stringResource(R.string.recovery_kit_replaces, oldKitId))
                        Text(stringResource(R.string.recovery_kit_add_body))
                        RecoveryKitKeyField(keyText, { keyText = it; error = null })
                        SecretField(stringResource(R.string.master_password), password, error = error, onDone = submitKey) {
                            password = it; error = null
                        }
                    } else {
                        Text(stringResource(R.string.recovery_kit_check_body))
                        RecoveryKitKeyField(keyText, { keyText = it; error = null }, error = error, onDone = submitKey)
                    }
                }
                KitStep.REMOVE -> {
                    Text(stringResource(R.string.recovery_kit_remove_body))
                    SecretField(stringResource(R.string.master_password), password, error = error, onDone = submitPassword) {
                        password = it; error = null
                    }
                }
                KitStep.DONE -> result?.let {
                    if (flow == RecoveryKitFlow.CHECK) StatusBanner(kind = StatusKind.SUCCESS, message = it)
                    else Text(it)
                }
            }
        } },
        confirmButton = {
            when (step) {
                KitStep.INTRO -> Button(onClick = { step = KitStep.PASSWORD }) {
                    Text(stringResource(if (flow == RecoveryKitFlow.REPLACE) R.string.recovery_kit_make_new else R.string.recovery_kit_make))
                }
                // Removing the kit is destructive, so that confirm is red like every other destructive confirm.
                KitStep.PASSWORD, KitStep.REMOVE -> Button(onClick = submitPassword, enabled = password.isNotEmpty() && !busy,
                    colors = if (flow == RecoveryKitFlow.REMOVE) dangerButtonColors() else ButtonDefaults.buttonColors()) {
                    if (busy) PasswordCheckProgress(stringResource(R.string.recovery_kit_checking))
                    else Text(stringResource(if (flow == RecoveryKitFlow.REMOVE) R.string.recovery_kit_remove else R.string.continue_action))
                }
                KitStep.SHOW -> Button(onClick = { error = null; step = KitStep.TYPE_BACK }) { Text(stringResource(R.string.recovery_kit_written_down)) }
                KitStep.TYPE_BACK, KitStep.KEY -> Button(onClick = submitKey,
                    enabled = typing.ready && (flow != RecoveryKitFlow.ADD || password.isNotEmpty()) && !busy) {
                    when {
                        busy && flow == RecoveryKitFlow.CHECK -> PasswordCheckProgress(stringResource(R.string.recovery_kit_checking))
                        busy -> PasswordCheckProgress(stringResource(R.string.recovery_kit_saving))
                        step == KitStep.TYPE_BACK -> Text(stringResource(R.string.recovery_kit_save))
                        flow == RecoveryKitFlow.ADD -> Text(stringResource(R.string.recovery_kit_add_action))
                        else -> Text(stringResource(R.string.recovery_kit_check_action))
                    }
                }
                KitStep.DONE -> Button(onClick = close) { Text(stringResource(R.string.done)) }
            }
        },
        dismissButton = when (step) {
            KitStep.DONE -> null
            // Back to the key on screen; Cancel stays on Back and the system back gesture.
            KitStep.TYPE_BACK -> { { TextButton(onClick = { keyText = ""; error = null; step = KitStep.SHOW }, enabled = !busy) {
                Text(stringResource(R.string.recovery_kit_show_again))
            } } }
            else -> { { TextButton(onClick = close, enabled = !busy) { Text(stringResource(R.string.cancel)) } } }
        },
    )
    val printKey = shown
    if (printing && printKey != null) RecoveryKitPrintWarning(
        onPrint = {
            printing = false
            if (!printRecoveryKit(context, recoveryKitPrintPage(context, printKey), viewModel)) {
                error = context.getString(R.string.recovery_kit_print_failed)
            }
        },
        onCancel = { printing = false },
    )
}

/** The key in 7 numbered groups of 4, two to a row (SPEC 1.4). A screen reader spells each group ("Group 1: 7, H, K, W"). */
@Composable
private fun RecoveryKitKeyGroups(key: RecoveryKitShown) {
    val groups = key.groups
    Surface(shape = NuvoriShapes.Card, color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            groups.chunked(2).forEachIndexed { row, pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    pair.forEachIndexed { column, group ->
                        val number = row * 2 + column + 1
                        val spoken = stringResource(R.string.recovery_kit_group_spoken, number, group.toList().joinToString(", "))
                        Row(Modifier.weight(1f).clearAndSetSemantics { contentDescription = spoken },
                            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(number.toString(), style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(16.dp))
                            Text(group, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 24.sp,
                                letterSpacing = 3.sp)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * A field for a Recovery Kit key (SPEC 7.3): visible text with a password keyboard, capitals and no autocorrect or
 * suggestions. It shows "n of 28 characters" while short, and a problem only once there is one (SPEC 1.5): a character
 * keys don't use (named only when it can be seen), too many characters, or a typo once all 28 are there. [error]
 * comes from the last action and replaces it.
 */
@Composable
internal fun RecoveryKitKeyField(value: String, onValue: (String) -> Unit, modifier: Modifier = Modifier,
    error: String? = null, onDone: (() -> Unit)? = null) {
    val typing = remember(value) { RecoveryKitRules.typing(value) }
    val problem = error ?: recoveryKitTypingProblem(typing)
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        modifier = modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.recovery_kit_key_field)) },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace),
        isError = problem != null,
        supportingText = { Text(problem ?: stringResource(R.string.recovery_kit_symbol_count, typing.symbols)) },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrect = false,
            keyboardType = KeyboardType.Password, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
    )
}

@Composable
private fun recoveryKitTypingProblem(typing: RecoveryKitRules.Typing): String? = when (typing.failure) {
    RecoveryKit.Failure.INVALID_CHARACTER -> {
        val character = typing.character
        if (character != null) stringResource(R.string.recovery_kit_invalid_character, character)
        else stringResource(R.string.recovery_kit_invalid_character_unnamed)
    }
    RecoveryKit.Failure.TOO_LONG -> stringResource(R.string.recovery_kit_too_long)
    RecoveryKit.Failure.CHECKSUM -> stringResource(R.string.recovery_kit_typo)
    else -> null
}

/** Before printing (SPEC 7.3, open question 5): a PDF of the kit opens the vault too. */
@Composable
private fun RecoveryKitPrintWarning(onPrint: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        modifier = kitDialogModifier,
        properties = kitDialogProperties,
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.recovery_kit_print_title)) },
        text = { Text(stringResource(R.string.recovery_kit_print_warning)) },
        confirmButton = { Button(onClick = onPrint) { Text(stringResource(R.string.recovery_kit_print)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The printed page's text (SPEC 7.3): no vault ID, account, email or QR code. */
private fun recoveryKitPrintPage(context: Context, key: RecoveryKitShown): RecoveryKitPrintPage {
    val device = runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()
        ?.takeIf { it.isNotBlank() } ?: Build.MODEL.orEmpty()
    return RecoveryKitPrintPage(
        title = context.getString(R.string.recovery_kit_print_heading),
        device = context.getString(R.string.recovery_kit_print_device, device),
        made = context.getString(R.string.recovery_kit_print_made, recoveryKitDate(key.createdAt)),
        kitId = context.getString(R.string.recovery_kit_print_kit_id, key.kitId),
        keyHeading = context.getString(R.string.recovery_kit_print_key),
        groups = key.groups,
        warning = context.getString(R.string.recovery_kit_warning),
        howToHeading = context.getString(R.string.recovery_kit_print_how_title),
        howTo = context.getString(R.string.recovery_kit_print_how),
        phishing = context.getString(R.string.recovery_kit_phishing),
    )
}

// ---- Backups (SPEC 4.7, 5.3, 7.1) ------------------------------------------------------------------------------

/** True once [text] is a whole key that parses (SPEC 1.5), for a restore dialog's button. */
internal fun recoveryKitTypingReady(text: String): Boolean = RecoveryKitRules.typing(text).ready

/** "Use Recovery Kit instead" in the Restore and Drive restore dialogs (SPEC 5.3): the key field replaces the password. */
@Composable
internal fun RecoveryKitRestoreSwitch(withKit: Boolean, onWithKit: (Boolean) -> Unit) {
    SettingsSwitchRow(stringResource(R.string.recovery_kit_restore_switch), withKit, onWithKit)
}

/** The Drive backup card's one note about kits, after backup was first turned on without one (SPEC 7.1). */
@Composable
internal fun RecoveryKitDriveNote(viewModel: VaultViewModel) {
    val due by viewModel.recoveryKitDriveNote.collectAsStateWithLifecycle()
    if (!due) return
    StatusBanner(kind = StatusKind.INFO, title = stringResource(R.string.recovery_kit_title),
        message = stringResource(R.string.pages_kit_drive_note),
        actionLabel = stringResource(R.string.recovery_kit_drive_note_dismiss), onAction = viewModel::dismissRecoveryKitDriveNote)
}

/** In the export dialog: the file also opens with this device's kit (SPEC 4.7). */
@Composable
internal fun RecoveryKitExportNote(viewModel: VaultViewModel) {
    val kitId = remember { viewModel.exportKitId() } ?: return
    Text(stringResource(R.string.recovery_kit_export_note, kitId), style = MaterialTheme.typography.bodySmall)
}
