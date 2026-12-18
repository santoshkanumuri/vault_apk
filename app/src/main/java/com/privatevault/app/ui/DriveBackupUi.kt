package com.privatevault.app

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.backup.DriveBackupFile
import com.privatevault.app.backup.DriveBackupPlan
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private val backupDialogModifier = Modifier.imePadding().widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp)
private val backupDialogProperties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)

@Composable
private fun intervalChoices(): List<SettingsChoice<Long>> = DriveBackupPlan.INTERVALS.map { interval ->
    SettingsChoice(interval, stringResource(when (interval) {
        DriveBackupPlan.HOUR -> R.string.pages_interval_hour
        DriveBackupPlan.DAY -> R.string.pages_interval_day
        DriveBackupPlan.WEEK -> R.string.pages_interval_week
        else -> R.string.pages_interval_month
    }))
}

/**
 * Runs Google sign-in for Drive backup. [start] shows Google's screen only when Google asks for
 * one, then runs [onSignedIn] once the account is ready.
 */
@Composable
private fun rememberDriveSignIn(viewModel: VaultViewModel, onSignedIn: suspend () -> Unit): Pair<Boolean, () -> Unit> {
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(onSignedIn)
    val googleScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        viewModel.externalFlowActive = false
        // Google also closes its screen with RESULT_CANCELED when sign-in fails, with the reason in the answer.
        if (!viewModel.externalScreenReturned()) waiting = false
        else scope.launch {
            try { viewModel.signInForDriveBackup(result.data, fromGoogle = true) { latest() } } finally { waiting = false }
        }
    }
    val start: () -> Unit = {
        waiting = true
        scope.launch {
            var opened = false
            try {
                viewModel.signInForDriveBackup { latest() }?.let { screen ->
                    viewModel.externalFlowActive = true
                    googleScreen.launch(IntentSenderRequest.Builder(screen).build())
                    opened = true
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) {
                viewModel.externalFlowActive = false
                viewModel.notify("Couldn't open Google sign-in. Try again.", StatusKind.ERROR)
            } finally { if (!opened) waiting = false }
        }
    }
    return waiting to start
}

/**
 * Scheduled `.pvault` backups to the hidden Nuvori folder in the user's Google Drive: a status row, Back up now (the
 * page's main button while backups are on; [primary] false makes it and Turn on outlined, when another action leads
 * the page), how often, and Check a backup. Turn off is [DriveBackupTurnOffRow], last on the page.
 */
@Composable
internal fun DriveBackupCard(viewModel: VaultViewModel, primary: Boolean = true) {
    val status by viewModel.driveBackupStatus.collectAsStateWithLifecycle()
    var chosenInterval by remember { mutableLongStateOf(DriveBackupPlan.DEFAULT_INTERVAL) }
    var askPassword by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status.lastBackupAt) { while (true) { now = System.currentTimeMillis(); delay(30_000) } }
    // Turning on asks for the master password next; signing in again only retries the backup.
    val (waiting, signIn) = rememberDriveSignIn(viewModel) {
        if (status.enabled) viewModel.backUpToDriveNow() else askPassword = true
    }
    val title = stringResource(R.string.google_drive_backup)
    val about = SettingsInfo(title, infoText(stringResource(R.string.nuvori_saves_an_encrypted_backup_in_a_hi),
        stringResource(R.string.backups_run_while_nuvori_is_unlocked_if)))
    val everyTitle = stringResource(R.string.back_up_every)
    val button: @Composable (String, androidx.compose.ui.graphics.vector.ImageVector, Boolean, () -> Unit) -> Unit = { label, icon, enabled, onClick ->
        if (primary) SettingsPrimaryButton(label, onClick = onClick, icon = icon, enabled = enabled)
        else SettingsSecondaryButton(label, onClick = onClick, icon = icon, enabled = enabled)
    }
    if (!status.enabled) {
        SettingsGroup(null) {
            SettingsRow(title, onClick = null, icon = NuvoriIcons.Cloud, supporting = stringResource(R.string.pages_backup_drive_off_supporting),
                end = RowEnd.Value(stringResource(R.string.settings_value_off), chevron = false), info = about)
            SettingsRowDivider()
            SettingsChoiceRow(everyTitle, chosenInterval, intervalChoices(), onSelect = { chosenInterval = it }, icon = NuvoriIcons.History)
        }
        button(stringResource(if (waiting) R.string.pages_backup_waiting_google else R.string.pages_backup_turn_on),
            NuvoriIcons.Cloud, !waiting, signIn)
    } else {
        val (chipKind, chipLabel) = when {
            status.running -> StatusKind.PROGRESS to stringResource(R.string.pages_backup_chip_running)
            status.needsSignIn -> StatusKind.WARNING to stringResource(R.string.pages_backup_chip_sign_in)
            status.lastError != null -> StatusKind.WARNING to stringResource(R.string.pages_backup_chip_attention)
            else -> StatusKind.SUCCESS to stringResource(R.string.settings_value_on)
        }
        button(stringResource(if (status.running) R.string.pages_backup_running else R.string.pages_backup_now),
            NuvoriIcons.Upload, !status.running) { viewModel.backUpToDriveNow() }
        // Problems are live status: kept in view above the rows.
        if (status.needsSignIn) StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.google_needs_you_to_sign_in_again),
            message = stringResource(R.string.access_was_removed_or_expired_your_vault),
            actionLabel = if (waiting) null else stringResource(R.string.pages_backup_chip_sign_in), onAction = signIn)
        else status.lastError?.let { StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.last_backup_didn_t_finish), message = it) }
        RecoveryKitDriveNote(viewModel)
        SettingsGroup(null) {
            SettingsRow(title, onClick = null, icon = NuvoriIcons.Cloud, supporting = status.account.ifEmpty { null },
                end = RowEnd.Chip(chipKind, chipLabel, chevron = false), info = about)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.pages_backup_last), onClick = null, icon = NuvoriIcons.Upload,
                end = RowEnd.Value(if (status.lastBackupAt > 0) relativeTime(status.lastBackupAt, now)
                    else stringResource(R.string.pages_backup_not_yet), chevron = false))
            SettingsRowDivider()
            SettingsChoiceRow(everyTitle, status.interval, intervalChoices(), onSelect = { viewModel.setDriveBackupInterval(it) },
                icon = NuvoriIcons.History)
        }
        DriveBackupCheckSection(viewModel, status, now)
    }
    if (askPassword) AlertDialog(
        modifier = backupDialogModifier,
        properties = backupDialogProperties,
        onDismissRequest = { askPassword = false; password = "" },
        title = { Text(stringResource(R.string.protect_drive_backups)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.backups_open_with_your_current_master_pa))
            SecretField(stringResource(R.string.current_master_password), password) { password = it }
        } },
        confirmButton = { Button(enabled = password.isNotEmpty(), onClick = {
            viewModel.turnOnDriveBackup(password.toCharArray(), chosenInterval)
            password = ""; askPassword = false
        }) { Text(stringResource(R.string.turn_on)) } },
        dismissButton = { TextButton(onClick = { askPassword = false; password = "" }) { Text(stringResource(R.string.cancel)) } }
    )
}

/** Turn off Google Drive backup: a red row, last on the Backup page, while backups are on. Asks first. */
@Composable
internal fun DriveBackupTurnOffRow(viewModel: VaultViewModel) {
    val status by viewModel.driveBackupStatus.collectAsStateWithLifecycle()
    var confirmOff by remember { mutableStateOf(false) }
    if (!status.enabled) return
    SettingsGroup(null) {
        SettingsRow(stringResource(R.string.pages_backup_turn_off_row), { confirmOff = true }, icon = NuvoriIcons.LogOut,
            end = RowEnd.Action, danger = true)
    }
    if (confirmOff) AlertDialog(onDismissRequest = { confirmOff = false },
        title = { Text(stringResource(R.string.turn_off_google_drive_backup)) },
        text = { Text(stringResource(R.string.this_phone_stops_making_backups_the_back)) },
        confirmButton = { TextButton(onClick = { confirmOff = false; viewModel.turnOffDriveBackup() }) {
            Text(stringResource(R.string.turn_off), color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { TextButton(onClick = { confirmOff = false }) { Text(stringResource(R.string.cancel)) } })
}

/**
 * Finds the backups in the Google Drive of the signed-in account and restores one after the usual
 * review. The restored vault gets a new vault ID, so it is not part of any sync chain.
 */
@Composable
internal fun DriveRestoreSection(viewModel: VaultViewModel, primary: Boolean) {
    val backups by viewModel.driveBackups.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var selected by remember { mutableStateOf<DriveBackupFile?>(null) }
    var password by remember { mutableStateOf("") }
    // Use Recovery Kit instead (SPEC 5.3): the key field replaces the password field.
    var withKit by remember { mutableStateOf(false) }
    val (waiting, signIn) = rememberDriveSignIn(viewModel) { viewModel.findDriveBackups() }
    val label = stringResource(if (waiting) R.string.pages_backup_drive_looking else R.string.pages_backup_drive_find)
    // First run: the page's one main button. Otherwise a row in its own group.
    if (primary) SettingsPrimaryButton(label, icon = NuvoriIcons.Cloud, enabled = !waiting, onClick = signIn)
    else SettingsGroup(stringResource(R.string.restore_from_google_drive)) {
        SettingsRow(label, signIn, icon = NuvoriIcons.Cloud, enabled = !waiting, end = RowEnd.Action,
            supporting = stringResource(R.string.pages_backup_drive_find_supporting))
    }
    val found = backups ?: return
    LaunchedEffect(found) { selected = found.firstOrNull() }
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    AlertDialog(
        modifier = backupDialogModifier,
        properties = backupDialogProperties,
        onDismissRequest = { viewModel.closeDriveBackups(); password = ""; withKit = false },
        title = { Text(if (found.isEmpty()) "No backups found" else "Restore a backup") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (found.isEmpty()) {
                Text(stringResource(R.string.this_google_account_has_no_nuvori_backup))
                return@Column
            }
            Text(stringResource(R.string.choose_a_backup_it_replaces_this_vault_a))
            Column(Modifier.selectableGroup()) {
                // Several phones can each keep two backups; the newest is first.
                val phones = found.map { it.backupId }.distinct()
                found.forEach { backup ->
                    val phone = if (phones.size > 1) " · Phone ${phones.indexOf(backup.backupId) + 1}" else ""
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected == backup, role = Role.RadioButton) { selected = backup },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RadioButton(selected = selected == backup, onClick = null)
                        Column {
                            Text(dateFormat.format(Date(backup.createdAt)), style = MaterialTheme.typography.bodyLarge)
                            Text(Formatter.formatShortFileSize(context, backup.size) + phone,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            RecoveryKitRestoreSwitch(withKit) { withKit = it; password = "" }
            if (withKit) {
                RecoveryKitKeyField(password, { password = it })
                Text(stringResource(R.string.recovery_kit_restore_body), style = MaterialTheme.typography.bodySmall)
            } else {
                SecretField(stringResource(R.string.master_password_of_the_backup), password) { password = it }
                Text(stringResource(R.string.this_is_the_master_password_of_your_old),
                    style = MaterialTheme.typography.bodySmall)
            }
        } },
        confirmButton = {
            if (found.isEmpty()) TextButton(onClick = { viewModel.closeDriveBackups() }) { Text(stringResource(R.string.close)) }
            else Button(enabled = selected != null && (if (withKit) recoveryKitTypingReady(password) else password.isNotEmpty()), onClick = {
                selected?.let { viewModel.restoreFromDrive(it, password.toCharArray(), withKit) }
                password = ""
            }) { Text(stringResource(R.string.check_backup)) }
        },
        dismissButton = {
            if (found.isNotEmpty()) TextButton(onClick = { viewModel.closeDriveBackups(); password = ""; withKit = false }) { Text(stringResource(R.string.cancel)) }
        }
    )
}
