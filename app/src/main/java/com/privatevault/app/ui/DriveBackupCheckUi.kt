package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.backup.BackupCheckFailure
import com.privatevault.app.backup.BackupCheckRules
import com.privatevault.app.backup.BackupCheckState
import com.privatevault.app.backup.BackupCheckSuggestion
import com.privatevault.app.backup.DriveBackupCheck
import com.privatevault.app.backup.DriveBackupStatus
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.sync.CloudError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/*
 * Check a backup (SYNC-3b), in the Google Drive backup card while backups are on: when a backup last
 * opened in a check, a gentle suggestion after a password change or after about 6 months, and the
 * check itself. The rules are in [BackupCheckRules]; [DriveBackupCheck] runs the check.
 */

private val checkDialogModifier = Modifier.imePadding().widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp)
private val checkDialogProperties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)

@Composable
internal fun DriveBackupCheckSection(viewModel: VaultViewModel, status: DriveBackupStatus, now: Long) {
    val context = LocalContext.current
    val facts by DriveBackupCheck.facts.collectAsStateWithLifecycle()
    val state by DriveBackupCheck.state.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { DriveBackupCheck.load(context.applicationContext) } }
    val suggestion = if (!facts.loaded) BackupCheckSuggestion.NONE else BackupCheckRules.suggestion(status.enabled, now,
        status.lastBackupAt, status.enabledAt, facts.lastCheckedAt, facts.checkedBackupMadeAt, facts.passwordChangedAt)
    val start = { viewModel.cancelDriveBackupCheck(); open = true }
    when (suggestion) {
        BackupCheckSuggestion.PASSWORD_CHANGED -> StatusBanner(kind = StatusKind.INFO,
            title = stringResource(R.string.check_backup_after_password_title),
            message = stringResource(R.string.check_backup_after_password),
            actionLabel = if (status.running) null else stringResource(R.string.check_backup_action), onAction = start)
        BackupCheckSuggestion.DUE -> StatusBanner(kind = StatusKind.INFO,
            title = stringResource(R.string.check_backup_due_title), message = stringResource(R.string.check_backup_due),
            actionLabel = if (status.running) null else stringResource(R.string.check_backup_action), onAction = start)
        BackupCheckSuggestion.NONE -> Unit
    }
    // A backup that is being written can't be checked yet; the check takes the newest one once it's there.
    SettingsGroup(null) {
        SettingsRow(stringResource(R.string.check_backup_action), start, icon = NuvoriIcons.Shield, enabled = !status.running,
            end = RowEnd.Action, supporting = if (facts.lastCheckedAt > 0)
                stringResource(R.string.check_backup_last_checked, relativeTime(facts.lastCheckedAt, now))
                else stringResource(R.string.check_backup_never_checked))
    }
    if (open) DriveBackupCheckDialog(state,
        onCheck = viewModel::checkDriveBackup,
        onTryAgain = viewModel::cancelDriveBackupCheck,
        onClose = { open = false; viewModel.cancelDriveBackupCheck() })
}

/** The password, then progress, then what the backup holds or why it didn't open. Closing at any point stops the check. */
@Composable
private fun DriveBackupCheckDialog(state: BackupCheckState, onCheck: (CharArray) -> Unit, onTryAgain: () -> Unit,
    onClose: () -> Unit) {
    var password by remember { mutableStateOf("") }
    val close = { password = ""; onClose() }
    val check = { if (password.isNotEmpty()) { onCheck(password.toCharArray()); password = "" } }
    val failed = state as? BackupCheckState.Failed
    AlertDialog(
        modifier = checkDialogModifier,
        properties = checkDialogProperties,
        onDismissRequest = close,
        title = { Text(when {
            state is BackupCheckState.Opened -> stringResource(R.string.check_backup_opened_title)
            failed?.failure == BackupCheckFailure.WRONG_PASSWORD -> stringResource(R.string.check_backup_wrong_password_title)
            failed?.failure == BackupCheckFailure.KIT_ONLY -> stringResource(R.string.recovery_kit_check_backup_title)
            failed?.failure == BackupCheckFailure.DAMAGED || failed?.failure == BackupCheckFailure.NEWER_FORMAT ->
                stringResource(R.string.check_backup_failed_title)
            failed != null -> stringResource(R.string.check_backup_not_checked_title)
            else -> stringResource(R.string.check_backup_title)
        }) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (state) {
                BackupCheckState.Idle -> {
                    // One line each; what the check does with the download and which password opens an older backup are behind (i).
                    TextWithInfo(stringResource(R.string.p2m_check_intro), SettingsInfo(stringResource(R.string.check_backup_title),
                        stringResource(R.string.check_backup_intro) + "\n\n" + stringResource(R.string.check_backup_password_hint)))
                    SecretField(stringResource(R.string.check_backup_password), password,
                        supporting = stringResource(R.string.p2m_check_password_hint), onDone = check) { password = it }
                }
                BackupCheckState.Downloading, BackupCheckState.Opening -> {
                    Text(stringResource(if (state == BackupCheckState.Downloading) R.string.check_backup_downloading
                        else R.string.check_backup_opening))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                is BackupCheckState.Opened -> Text(openedText(state))
                is BackupCheckState.Failed -> Text(stringResource(when (state.failure) {
                    BackupCheckFailure.WRONG_PASSWORD -> R.string.check_backup_wrong_password
                    BackupCheckFailure.NO_BACKUP -> R.string.check_backup_none
                    BackupCheckFailure.NEWER_FORMAT -> R.string.check_backup_newer
                    BackupCheckFailure.DAMAGED -> R.string.check_backup_damaged
                    BackupCheckFailure.KIT_ONLY -> R.string.recovery_kit_check_backup
                    null -> if (state.driveError == CloudError.AUTH) R.string.check_backup_sign_in else R.string.check_backup_drive_failed
                }))
            }
        } },
        confirmButton = {
            when (state) {
                BackupCheckState.Idle -> Button(enabled = password.isNotEmpty(), onClick = check) {
                    Text(stringResource(R.string.check_backup_start))
                }
                BackupCheckState.Downloading, BackupCheckState.Opening -> Unit
                is BackupCheckState.Opened -> TextButton(onClick = close) { Text(stringResource(R.string.done)) }
                // Another password can't help when there is no backup, or when it opens only with its Recovery Kit.
                is BackupCheckState.Failed -> if (state.failure == BackupCheckFailure.NO_BACKUP || state.failure == BackupCheckFailure.KIT_ONLY)
                    TextButton(onClick = close) { Text(stringResource(R.string.close)) }
                    else TextButton(onClick = onTryAgain) { Text(stringResource(R.string.check_backup_try_again)) }
            }
        },
        dismissButton = {
            when (state) {
                BackupCheckState.Idle, BackupCheckState.Downloading, BackupCheckState.Opening ->
                    TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
                is BackupCheckState.Failed -> if (state.failure != BackupCheckFailure.NO_BACKUP && state.failure != BackupCheckFailure.KIT_ONLY)
                    TextButton(onClick = close) { Text(stringResource(R.string.close)) }
                is BackupCheckState.Opened -> Unit
            }
        }
    )
}

@Composable
private fun openedText(state: BackupCheckState.Opened): String {
    val resources = LocalContext.current.resources
    val made = remember(state.madeAt) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(state.madeAt)) }
    return stringResource(R.string.check_backup_opened_detail,
        resources.getQuantityString(R.plurals.check_backup_items, state.items, state.items),
        resources.getQuantityString(R.plurals.check_backup_photos, state.photos, state.photos), made)
}
