package com.privatevault.app

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.backup.BackupHealthNotice
import com.privatevault.app.backup.BackupHealthRules
import com.privatevault.app.backup.BackupNoticePermission
import com.privatevault.app.backup.BackupNudgeStore
import com.privatevault.app.backup.BackupWarning
import com.privatevault.app.backup.DriveBackupRunner
import com.privatevault.app.backup.DriveBackupStatus
import com.privatevault.app.controls.TextButton
import com.privatevault.app.sync.CloudSignInAlert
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

/**
 * Call once in the unlocked vault. Opens Backup and import with [openBackupSettings] once the
 * notification asked for it, and asks for Android's notification permission once Google Drive
 * backup was turned on ([BackupNoticePermission]).
 */
@Composable
internal fun BackupHealthEffects(openBackupSettings: () -> Unit) {
    val requested by BackupSettingsRequest.requested.collectAsStateWithLifecycle()
    val latest by rememberUpdatedState(openBackupSettings)
    LaunchedEffect(requested) {
        if (requested) { BackupSettingsRequest.consume(); latest() }
    }
    val context = LocalContext.current
    val askPermission by BackupNoticePermission.pending.collectAsStateWithLifecycle()
    // Nothing to do with the answer: a later warning posts the notification only if it was allowed.
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(askPermission) {
        if (!askPermission) return@LaunchedEffect
        BackupNoticePermission.consume()
        if (Build.VERSION.SDK_INT >= 33 && !notificationPermissionGranted(context))
            runCatching { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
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
 * until the paired devices, Drive backup's state and the saved facts are known, so it never flashes
 * for a phone that is paired or already backs up.
 */
@Composable
internal fun rememberProtectNudgeDue(viewModel: VaultViewModel, itemCount: Int): Boolean {
    val context = LocalContext.current
    val status by viewModel.driveBackupStatus.collectAsStateWithLifecycle()
    val facts by BackupNudgeStore.facts.collectAsStateWithLifecycle()
    val members by viewModel.pairedDevices.collectAsStateWithLifecycle()
    // Set by the same refresh that reads the paired devices, so it tells that they are known.
    val local by viewModel.localSyncDevice.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching {
                // Whether Drive backup is on comes first, so the nudge never shows for a moment before it is known.
                DriveBackupRunner.load(context.applicationContext)
                BackupNudgeStore.load(context.applicationContext)
            }
        }
    }
    if (!facts.loaded || local == null) return false
    return BackupHealthRules.protectNudge(itemCount, members.count { it.status == MemberStatus.ACTIVE.name },
        status.enabled, status.lastBackupAt, facts.lastExportAt, facts.dismissed, System.currentTimeMillis())
}

/** The nudge's one look, for Home and for the "Keep a backup" step of Finish setting up. */
@Composable
internal fun ProtectNudgeCard(itemCount: Int, onTurnOnBackup: () -> Unit, onPairComputer: () -> Unit, onDismiss: () -> Unit,
    modifier: Modifier = Modifier) {
    val resources = LocalContext.current.resources
    // The data-loss line stays in view, short; the two ways to fix it are rows, not two full-width buttons on Home.
    HairlineCard(modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsIconBadge(NuvoriIcons.Shield)
                Text(stringResource(R.string.backup_health_nudge_title), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.backup_health_nudge_dismiss),
                        modifier = Modifier.size(20.dp))
                }
            }
            Text(resources.getQuantityString(R.plurals.p2s_nudge_body, itemCount, itemCount),
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyMedium)
            SettingsRowDivider(inset = false)
            SettingsRow(stringResource(R.string.backup_health_nudge_turn_on), onTurnOnBackup, icon = NuvoriIcons.Cloud)
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.backup_health_nudge_pair), onPairComputer, icon = NuvoriIcons.Monitor)
        }
    }
}

/**
 * The warning row: what is wrong, the fix in one sentence, and the one action that helps. While
 * Android blocks the backup notification it also offers to allow it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupWarningBanner(warning: BackupWarning, status: DriveBackupStatus, onOpen: () -> Unit, onBackUpNow: () -> Unit) {
    val resources = LocalContext.current.resources
    val noticesAllowed = rememberBackupNoticesAllowed()
    val allowNotices = rememberAllowBackupNotices()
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
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
                    if (!noticesAllowed) TextButton(onClick = allowNotices) {
                        Text(stringResource(R.string.backup_health_allow_notifications), color = colors.accent)
                    }
                }
            }
        }
    }
}

/** True while Android lets the backup notification show. Checked again each time the screen resumes. */
@Composable
private fun rememberBackupNoticesAllowed(): Boolean {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(BackupHealthNotice.allowed(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = BackupHealthNotice.allowed(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return allowed
}

/**
 * A way back for someone who said no: Android's own question while it still asks (Android 13 and
 * later), and otherwise Nuvori's notification settings.
 */
@Composable
private fun rememberAllowBackupNotices(): () -> Unit {
    val context = LocalContext.current
    var askedBefore by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // No answer and no question shown: Android no longer asks, so only settings can allow it.
        val activity = context.findActivity()
        if (!granted && !askedBefore && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS))
            openNotificationSettings(context)
    }
    return {
        val activity = context.findActivity()
        if (Build.VERSION.SDK_INT >= 33 && activity != null && !notificationPermissionGranted(context)) {
            askedBefore = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS)
            runCatching { ask.launch(Manifest.permission.POST_NOTIFICATIONS) }.onFailure { openNotificationSettings(context) }
        } else openNotificationSettings(context)
    }
}

private fun notificationPermissionGranted(context: Context) =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/** Nuvori's notification settings, or the "Sync needs you" channel's when only that channel is blocked. */
private fun openNotificationSettings(context: Context) {
    val appAllowed = context.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true
    val intent = if (appAllowed) Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, CloudSignInAlert.CHANNEL)
        else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
    runCatching { context.startActivity(intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
