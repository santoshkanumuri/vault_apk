package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.backup.BackupHealthRules
import com.privatevault.app.backup.BackupNudgeStore
import com.privatevault.app.backup.BackupWarning
import com.privatevault.app.backup.DriveBackupRunner
import com.privatevault.app.backup.DriveBackupStatus
import com.privatevault.app.controls.TextButton
import com.privatevault.app.sync.MemberStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/*
 * Home's backup notices (SYNC-1): a warning while Google Drive backups are stale or failing, and
 * otherwise one dismissible "Protect against a lost phone" nudge. The rules are in
 * [BackupHealthRules]; this file only shows them.
 */

/** The settings pages these notices open (see SettingsDialog). */
private const val BACKUP_PAGE = "Backup and import"
private const val DEVICES_PAGE = "Android devices"

/** A tap on the stale-backup notification, waiting until the unlocked vault can open Backup and import. */
internal object BackupSettingsRequest {
    private val pending = MutableStateFlow(false)
    val requested: StateFlow<Boolean> = pending.asStateFlow()
    fun request() { pending.value = true }
    fun consume() { pending.value = false }
}

/** Opens Backup and import with [open] once the notification asked for it. Call it once in the unlocked vault. */
@Composable
internal fun BackupSettingsRequestEffect(open: () -> Unit) {
    val requested by BackupSettingsRequest.requested.collectAsStateWithLifecycle()
    val latest by rememberUpdatedState(open)
    LaunchedEffect(requested) {
        if (requested) { BackupSettingsRequest.consume(); latest() }
    }
}

/**
 * Home's slot for backup notices: the stale or failing warning when there is one, and otherwise the
 * "Protect against a lost phone" nudge. Tapping the warning opens Backup and import. A screen that
 * shows [ProtectNudgeCard] itself (Finish setting up, ranked item 3) passes [showProtectNudge] false,
 * so the nudge shows once.
 */
@Composable
internal fun BackupHealthHome(viewModel: VaultViewModel, itemCount: Int, openSettings: (String?) -> Unit,
    showProtectNudge: Boolean = true) {
    val status by viewModel.driveBackupStatus.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = System.currentTimeMillis() } }
    val warning = BackupHealthRules.warning(status.enabled, now, status.lastBackupAt, status.enabledAt, status.interval,
        status.failedInARow)
    if (warning != null) {
        BackupWarningBanner(warning, status, onOpen = { openSettings(BACKUP_PAGE) }, onBackUpNow = viewModel::backUpToDriveNow)
        return
    }
    if (!showProtectNudge) return
    val due = rememberProtectNudgeDue(viewModel, itemCount)
    if (!due) return
    val context = LocalContext.current
    ProtectNudgeCard(itemCount, onTurnOnBackup = { openSettings(BACKUP_PAGE) }, onPairComputer = { openSettings(DEVICES_PAGE) },
        onDismiss = { BackupNudgeStore.dismiss(context.applicationContext) })
}

/**
 * Whether the "Protect against a lost phone" nudge is due ([BackupHealthRules.protectNudge]). False
 * until the paired devices and the saved facts are known, so it never flashes for a paired phone.
 */
@Composable
internal fun rememberProtectNudgeDue(viewModel: VaultViewModel, itemCount: Int): Boolean {
    val context = LocalContext.current
    val status by viewModel.driveBackupStatus.collectAsStateWithLifecycle()
    val facts by BackupNudgeStore.facts.collectAsStateWithLifecycle()
    val members by viewModel.pairedDevices.collectAsStateWithLifecycle()
    // Set by the same refresh that reads the paired devices, so it tells that they are known.
    val local by viewModel.localSyncDevice.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { runCatching { BackupNudgeStore.load(context.applicationContext) } } }
    if (!facts.loaded || local == null) return false
    return BackupHealthRules.protectNudge(itemCount, members.count { it.status == MemberStatus.ACTIVE.name },
        status.enabled, status.lastBackupAt, facts.lastExportAt, facts.dismissed, System.currentTimeMillis())
}

/** The nudge's one look, for Home and for the "Keep a backup" step of Finish setting up. */
@Composable
internal fun ProtectNudgeCard(itemCount: Int, onTurnOnBackup: () -> Unit, onPairComputer: () -> Unit, onDismiss: () -> Unit,
    modifier: Modifier = Modifier) {
    val resources = LocalContext.current.resources
    HairlineCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsIconBadge(NuvoriIcons.Shield)
                Text(stringResource(R.string.backup_health_nudge_title), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.backup_health_nudge_dismiss),
                        modifier = Modifier.size(20.dp))
                }
            }
            Text(resources.getQuantityString(R.plurals.backup_health_nudge_body, itemCount, itemCount),
                style = MaterialTheme.typography.bodyMedium)
            SettingsPrimaryButton(stringResource(R.string.backup_health_nudge_turn_on), onClick = onTurnOnBackup, icon = NuvoriIcons.Cloud)
            SettingsSecondaryButton(stringResource(R.string.backup_health_nudge_pair), onClick = onPairComputer, icon = NuvoriIcons.Monitor)
        }
    }
}

/** The warning row: what is wrong, the fix in one sentence, and the one action that helps. */
@Composable
private fun BackupWarningBanner(warning: BackupWarning, status: DriveBackupStatus, onOpen: () -> Unit, onBackUpNow: () -> Unit) {
    val resources = LocalContext.current.resources
    val title = when (warning) {
        is BackupWarning.Failing -> resources.getQuantityString(R.plurals.backup_health_failed_in_a_row, warning.attempts, warning.attempts)
        is BackupWarning.Stale -> if (warning.never) stringResource(R.string.backup_health_never_title)
            else resources.getQuantityString(R.plurals.backup_health_last_backup_days, warning.days, warning.days)
    }
    // The saved error already names the fix ("Your Google Drive is full. Free some space, then back up again.").
    val detail = status.lastError ?: stringResource(
        if (warning is BackupWarning.Failing) R.string.backup_health_failing_detail else R.string.backup_health_stale_detail)
    val colors = statusColors(StatusKind.WARNING)
    Surface(Modifier.fillMaxWidth().clip(NuvoriShapes.Card)
        .tappable(onClickLabel = stringResource(R.string.backup_health_open_settings), onClick = onOpen)
        .semantics { liveRegion = LiveRegionMode.Polite },
        color = colors.container, contentColor = colors.content, shape = NuvoriShapes.Card) {
        Row(Modifier.heightIn(min = 52.dp).padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatusIcon(StatusKind.WARNING, colors.accent, Modifier.padding(top = 2.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                when {
                    status.running -> Text(stringResource(R.string.backup_health_backing_up), Modifier.padding(vertical = 12.dp),
                        style = MaterialTheme.typography.labelLarge, color = colors.accent)
                    status.needsSignIn -> TextButton(onClick = onOpen) {
                        Text(stringResource(R.string.backup_health_sign_in_again), color = colors.accent)
                    }
                    // A key this vault can't open needs backups turned off and on, in settings.
                    status.lastError == DriveBackupRunner.KEY_MISSING -> TextButton(onClick = onOpen) {
                        Text(stringResource(R.string.backup_health_open_settings), color = colors.accent)
                    }
                    else -> TextButton(onClick = onBackUpNow) {
                        Text(stringResource(R.string.backup_health_back_up_now), color = colors.accent)
                    }
                }
            }
        }
    }
}
