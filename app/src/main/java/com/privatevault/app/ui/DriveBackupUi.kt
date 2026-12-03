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

private fun intervalLabel(interval: Long) = when (interval) {
    DriveBackupPlan.HOUR -> "Hour"
    DriveBackupPlan.DAY -> "Day"
    DriveBackupPlan.WEEK -> "Week"
    else -> "Month"
}

private fun intervalSentence(interval: Long) = when (interval) {
    DriveBackupPlan.HOUR -> "every hour"
    DriveBackupPlan.DAY -> "every day"
    DriveBackupPlan.WEEK -> "every week"
    else -> "every month"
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

@Composable
private fun IntervalChips(selected: Long, onSelect: (Long) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DriveBackupPlan.INTERVALS.forEach { option ->
            FilterChip(selected = selected == option, onClick = { if (selected != option) onSelect(option) },
                label = { Text(intervalLabel(option)) }, modifier = Modifier.weight(1f))
        }
    }
}

/** Scheduled `.pvault` backups to the hidden Nuvori folder in the user's Google Drive. */
@Composable
internal fun DriveBackupCard(viewModel: VaultViewModel) {
    val status by viewModel.driveBackupStatus.collectAsStateWithLifecycle()
    var chosenInterval by remember { mutableLongStateOf(DriveBackupPlan.DEFAULT_INTERVAL) }
    var askPassword by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirmOff by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status.lastBackupAt) { while (true) { now = System.currentTimeMillis(); delay(30_000) } }
    // Turning on asks for the master password next; signing in again only retries the backup.
    val (waiting, signIn) = rememberDriveSignIn(viewModel) {
        if (status.enabled) viewModel.backUpToDriveNow() else askPassword = true
    }

    val (chipKind, chipLabel) = when {
        status.running -> StatusKind.PROGRESS to "Backing up"
        status.needsSignIn -> StatusKind.WARNING to "Sign in again"
        status.lastError != null -> StatusKind.WARNING to "Needs attention"
        else -> StatusKind.SUCCESS to "On"
    }
    HairlineCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsIconBadge(NuvoriIcons.Cloud)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.google_drive_backup), modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium)
                    Text(if (status.enabled && status.account.isNotEmpty()) status.account
                        else "Restore your vault on a new phone if this one is lost.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (status.enabled) StatusChip(chipKind, chipLabel)
            }
            if (!status.enabled) {
                Text(stringResource(R.string.nuvori_saves_an_encrypted_backup_in_a_hi),
                    style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.back_up_every), style = MaterialTheme.typography.labelLarge)
                IntervalChips(chosenInterval) { chosenInterval = it }
                Text(stringResource(R.string.backups_run_while_nuvori_is_unlocked_if),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SettingsPrimaryButton(if (waiting) "Waiting for Google…" else "Turn on Google Drive backup",
                    onClick = signIn, icon = NuvoriIcons.Cloud, enabled = !waiting)
            } else {
                if (status.needsSignIn) StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.google_needs_you_to_sign_in_again),
                    message = stringResource(R.string.access_was_removed_or_expired_your_vault),
                    actionLabel = if (waiting) null else "Sign in again", onAction = signIn)
                else status.lastError?.let { StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.last_backup_didn_t_finish), message = it) }
                RecoveryKitDriveNote(viewModel)
                Text("Last backup: " + if (status.lastBackupAt > 0) relativeTime(status.lastBackupAt, now) else "not yet",
                    style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.back_up_every), style = MaterialTheme.typography.labelLarge)
                IntervalChips(status.interval, viewModel::setDriveBackupInterval)
                Text(stringResource(R.string.backs_up_while_nuvori_is_unlocked_a_back, (intervalSentence(status.interval)).toString()),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SettingsPrimaryButton(if (status.running) "Backing up…" else "Back up now", icon = NuvoriIcons.Upload,
                    enabled = !status.running, onClick = viewModel::backUpToDriveNow)
                DriveBackupCheckSection(viewModel, status, now)
                SettingsSecondaryButton(stringResource(R.string.turn_off), icon = NuvoriIcons.LogOut, onClick = { confirmOff = true })
            }
        }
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
    if (confirmOff) AlertDialog(onDismissRequest = { confirmOff = false },
        title = { Text(stringResource(R.string.turn_off_google_drive_backup)) },
        text = { Text(stringResource(R.string.this_phone_stops_making_backups_the_back)) },
        confirmButton = { TextButton(onClick = { confirmOff = false; viewModel.turnOffDriveBackup() }) { Text(stringResource(R.string.turn_off)) } },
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
    SettingsSection(stringResource(R.string.restore_from_google_drive),
        description = stringResource(R.string.use_a_backup_that_nuvori_saved_in_your_g)) {
        val label = if (waiting) "Looking in Google Drive…" else "Find backups in Google Drive"
        if (primary) SettingsPrimaryButton(label, icon = NuvoriIcons.Cloud, enabled = !waiting, onClick = signIn)
        else SettingsSecondaryButton(label, icon = NuvoriIcons.Cloud, enabled = !waiting, onClick = signIn)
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
