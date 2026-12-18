package com.privatevault.app

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.updates.InstallSource
import com.privatevault.app.updates.PlayUpdates
import com.privatevault.app.updates.UpdateCheckState
import com.privatevault.app.updates.UpdateRules
import com.privatevault.app.updates.UpdateStage
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/*
 * Update reminders for a copy installed from Google Play: a screen after unlock once per new version, a card at the
 * top of Settings until the user updates or skips that version, and Settings > About > Check for updates. The rules
 * are in UpdateRules; Google Play's library is behind PlayUpdates. A copy from anywhere else shows none of this
 * except one sentence on the Check for updates page, and asks nothing.
 */

/** The Settings page that Check for updates opens (see SettingsDialog). */
internal const val CHECK_FOR_UPDATES_PAGE = SettingsPages.CHECK_FOR_UPDATES

/**
 * Call once in [PrivateVaultApp]: asks Google Play each time Nuvori comes to the front when [UpdateRules.checkOnOpen]
 * allows, and offers Restart once a flexible update finished downloading.
 */
@Composable
internal fun UpdateCheckEffects(viewModel: VaultViewModel) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { PlayUpdates.check(context, manual = false) }
    }
    val downloaded by PlayUpdates.downloaded.collectAsStateWithLifecycle()
    LaunchedEffect(downloaded) {
        if (!downloaded) return@LaunchedEffect
        PlayUpdates.downloadedNoticeShown()
        val app = context.applicationContext
        viewModel.notify(context.getString(R.string.update_reminders_downloaded_notice), StatusKind.INFO,
            context.getString(R.string.update_reminders_restart_action)) { PlayUpdates.completeUpdate(app) }
    }
}

/** The reminder that follows an unlock. [code] is the version code on screen, 0 when there is none. */
@Stable
internal class UpdateReminder(private val shown: MutableLongState) {
    val code: Long get() = shown.longValue
    fun dismiss() { shown.longValue = 0L }
}

/**
 * Decides once per unlock whether the reminder screen comes before Home: only after the lock screen that follows
 * opening or leaving Nuvori ([UpdateRules.reminderMayFollowLock]), only when [UpdateRules.showReminder] says so, and
 * never when the unlock continues something ([taskWaiting], a file chosen while locked, Forgot it?, a notification
 * that opens Backup and import, or the fingerprint prompt that follows a master password unlock). The decision is
 * made in the same frame as the unlock, so Home never shows first and the reminder never appears over Home later.
 */
@Composable
internal fun rememberUpdateReminder(viewModel: VaultViewModel, status: VaultStatus, taskWaiting: Boolean): UpdateReminder {
    val context = LocalContext.current
    val updates by PlayUpdates.state.collectAsStateWithLifecycle()
    // Set while the lock screen shows after Nuvori was opened or left; cleared by the unlock that follows.
    var armed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(status) {
        armed = status is VaultStatus.Locked && UpdateRules.reminderMayFollowLock(status.reason.name)
    }
    val unlocked = status is VaultStatus.Unlocked
    val shown = rememberSaveable(unlocked) {
        val due = unlocked && armed && UpdateRules.showReminder(updates) && !taskWaiting &&
            viewModel.pendingPick.value == null && !viewModel.forgotPasswordRequestWaiting() &&
            !BackupSettingsRequest.requested.value && !viewModel.requestDailyBiometric.value
        mutableLongStateOf(if (due) updates.availableCode else 0L)
    }
    LaunchedEffect(shown.longValue) {
        if (shown.longValue != 0L) PlayUpdates.reminded(context, shown.longValue)
    }
    return remember(shown) { UpdateReminder(shown) }
}

/** After unlock, before Home: a new version is on Google Play. Update starts Play's full-screen update. */
@Composable
internal fun UpdateReminderScreen(viewModel: VaultViewModel, reminder: UpdateReminder) {
    val starter = rememberUpdateStarter(viewModel, immediate = true, onFinished = reminder::dismiss)
    BackHandler(onBack = reminder::dismiss)
    CenteredAuthCard(stringResource(R.string.update_reminders_screen_title), stringResource(R.string.update_reminders_screen_body)) {
        Text(stringResource(R.string.update_reminders_screen_how), style = MaterialTheme.typography.bodyMedium)
        Button(onClick = starter.start, enabled = !starter.busy.value, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(stringResource(R.string.update_reminders_update))
        }
        OutlinedButton(onClick = reminder::dismiss, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(stringResource(R.string.update_reminders_not_now))
        }
        Text(stringResource(R.string.update_reminders_screen_later), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

/** The card at the top of Settings while an update waits and the user hasn't skipped that version. */
@Composable
internal fun UpdateSettingsCard(viewModel: VaultViewModel) {
    val context = LocalContext.current
    val updates by PlayUpdates.state.collectAsStateWithLifecycle()
    // Before the early return, so Play's answer reaches this card even if the card changes meanwhile.
    val starter = rememberUpdateStarter(viewModel, immediate = false)
    LaunchedEffect(Unit) { PlayUpdates.load(context) }
    if (!UpdateRules.showSettingsCard(updates)) return
    HairlineCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsIconBadge(NuvoriIcons.Download)
                Text(stringResource(R.string.update_reminders_card_title), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium)
            }
            if (updates.stage == UpdateStage.AVAILABLE || updates.stage == UpdateStage.NONE)
                Text(stringResource(R.string.update_reminders_card_body), style = MaterialTheme.typography.bodyMedium)
            else UpdateStageStatus(updates)
            UpdateActions(updates, starter, onSkip = { PlayUpdates.skip(context) })
        }
    }
}

/** The About page's way into Check for updates: what's installed, or that a new version is ready. */
@Composable
internal fun CheckForUpdatesRow(open: () -> Unit) {
    val context = LocalContext.current
    val updates by PlayUpdates.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { PlayUpdates.load(context) }
    val detail = when {
        UpdateRules.updateWaiting(updates) -> stringResource(R.string.update_reminders_row_ready)
        updates.installedName.isNotBlank() -> stringResource(R.string.update_reminders_row_version, updates.installedName)
        else -> null
    }
    HairlineCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).tappable(pressedScale = .985f, onClick = open)
            .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SettingsIconBadge(NuvoriIcons.Download)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.update_reminders_row_title), style = MaterialTheme.typography.titleMedium)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * Settings > About > Check for updates: the installed version, what Google Play last said and when, Check now, the
 * update itself, and the automatic check. A copy not installed from Google Play gets one sentence instead.
 */
@Composable
internal fun CheckForUpdatesPage(viewModel: VaultViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val updates by PlayUpdates.state.collectAsStateWithLifecycle()
    val starter = rememberUpdateStarter(viewModel, immediate = false)
    LaunchedEffect(Unit) { PlayUpdates.load(context) }
    if (!updates.loaded) return
    val installed = stringResource(R.string.update_reminders_installed_value, updates.installedName, updates.installedCode)
    if (updates.source != InstallSource.GOOGLE_PLAY) {
        SettingsSection(stringResource(R.string.update_reminders_version_section)) {
            if (updates.installedCode > 0) VersionRow(stringResource(R.string.update_reminders_installed_label), installed)
            Text(stringResource(R.string.update_reminders_not_play), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    val waiting = UpdateRules.updateWaiting(updates)
    SettingsSection(stringResource(R.string.update_reminders_version_section)) {
        VersionRow(stringResource(R.string.update_reminders_installed_label), installed)
        VersionRow(stringResource(R.string.update_reminders_latest_label), when {
            waiting -> stringResource(R.string.update_reminders_latest_newer, updates.availableCode)
            updates.checkedAt > 0 -> stringResource(R.string.update_reminders_latest_same)
            else -> stringResource(R.string.update_reminders_latest_unknown)
        })
        val checked = remember(updates.checkedAt) {
            if (updates.checkedAt > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(updates.checkedAt))
            else null
        }
        VersionRow(stringResource(R.string.update_reminders_checked_label), checked ?: stringResource(R.string.update_reminders_checked_never))
        when {
            updates.problem -> StatusBanner(kind = StatusKind.WARNING, message = stringResource(R.string.update_reminders_problem))
            waiting && (updates.stage == UpdateStage.AVAILABLE || updates.stage == UpdateStage.NONE) ->
                Text(stringResource(R.string.update_reminders_ready), style = MaterialTheme.typography.bodyMedium)
            waiting -> UpdateStageStatus(updates)
            updates.checkedAt > 0 -> Text(stringResource(R.string.update_reminders_up_to_date), style = MaterialTheme.typography.bodyMedium)
        }
        if (waiting && updates.skipped >= updates.availableCode)
            Text(stringResource(R.string.update_reminders_skipped_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (waiting) UpdateActions(updates, starter, onSkip = null)
        SettingsSecondaryButton(
            stringResource(if (updates.checking) R.string.update_reminders_checking else R.string.update_reminders_check_now),
            onClick = { scope.launch { PlayUpdates.check(context, manual = true) } },
            icon = NuvoriIcons.Sync, enabled = !updates.checking)
    }
    SettingsSection(stringResource(R.string.update_reminders_auto_section)) {
        SettingsSwitchRow(stringResource(R.string.update_reminders_auto_title), updates.autoCheck,
            { on -> PlayUpdates.setAutoCheck(context, on) }, description = stringResource(R.string.update_reminders_auto_body))
    }
}

/** A label and its value on one line, read as one by screen readers. */
@Composable
private fun VersionRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
    }
}

/** What a started update is doing: downloading (with progress when Play knows it), downloaded, installing, or left unfinished. */
@Composable
private fun UpdateStageStatus(updates: UpdateCheckState) {
    when (updates.stage) {
        UpdateStage.DOWNLOADING -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val progress = updates.progress
            Text(if (progress == null) stringResource(R.string.update_reminders_downloading)
                else stringResource(R.string.update_reminders_downloading_percent, (progress * 100).toInt()),
                style = MaterialTheme.typography.bodyMedium)
            if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
        UpdateStage.DOWNLOADED -> Text(stringResource(R.string.update_reminders_downloaded), style = MaterialTheme.typography.bodyMedium)
        UpdateStage.INSTALLING -> Text(stringResource(R.string.update_reminders_installing), style = MaterialTheme.typography.bodyMedium)
        UpdateStage.IN_PROGRESS -> Text(stringResource(R.string.update_reminders_in_progress), style = MaterialTheme.typography.bodyMedium)
        UpdateStage.AVAILABLE, UpdateStage.NONE -> Unit
    }
}

/**
 * The buttons for the update's stage: Update, Restart to update (installs a downloaded update; Nuvori restarts and
 * locks) or Continue update, and Skip this version when [onSkip] is given. None while Play downloads or installs.
 */
@Composable
private fun UpdateActions(updates: UpdateCheckState, starter: UpdateStarter, onSkip: (() -> Unit)?) {
    val context = LocalContext.current
    when (updates.stage) {
        UpdateStage.DOWNLOADING, UpdateStage.INSTALLING -> return
        UpdateStage.DOWNLOADED -> SettingsPrimaryButton(stringResource(R.string.update_reminders_restart),
            onClick = { PlayUpdates.completeUpdate(context) }, icon = NuvoriIcons.Sync)
        UpdateStage.IN_PROGRESS -> SettingsPrimaryButton(stringResource(R.string.update_reminders_continue),
            onClick = starter.start, icon = NuvoriIcons.Download, enabled = !starter.busy.value)
        UpdateStage.AVAILABLE, UpdateStage.NONE -> SettingsPrimaryButton(stringResource(R.string.update_reminders_update),
            onClick = starter.start, icon = NuvoriIcons.Download, enabled = !starter.busy.value)
    }
    if (onSkip != null) SettingsSecondaryButton(stringResource(R.string.update_reminders_skip), onClick = onSkip)
}

/** Starts Google Play's update from a screen; [busy] is true from the tap until Play's screen answers. */
private class UpdateStarter(val busy: MutableState<Boolean>, val start: () -> Unit)

/**
 * Registers for Play's update screen and returns how to start it. While Play's screen is open the vault treats it as
 * a screen Nuvori opened (like a file picker), so leaving for it follows the same lock timing. When Play can't start
 * the update, Nuvori's page in the Play Store opens instead. [onFinished] runs once Play's screen closed or nothing
 * could start.
 */
@Composable
private fun rememberUpdateStarter(viewModel: VaultViewModel, immediate: Boolean, onFinished: () -> Unit = {}): UpdateStarter {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val busy = remember { mutableStateOf(false) }
    val finished by rememberUpdatedState(onFinished)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        viewModel.externalFlowActive = false
        busy.value = false
        if (PlayUpdates.flowResult(context, result.resultCode) == PlayUpdates.FlowResult.FAILED)
            viewModel.notify(context.getString(R.string.update_reminders_failed), StatusKind.WARNING)
        finished()
    }
    return remember(launcher) {
        UpdateStarter(busy) {
            if (!busy.value) {
                busy.value = true
                scope.launch {
                    var outcome = PlayUpdates.StartResult.NOT_STARTED
                    try {
                        outcome = PlayUpdates.startUpdate(context, launcher, immediate, onLaunch = { viewModel.externalFlowActive = true })
                    } finally {
                        if (outcome != PlayUpdates.StartResult.STARTED) { viewModel.externalFlowActive = false; busy.value = false }
                    }
                    when (outcome) {
                        PlayUpdates.StartResult.STARTED -> Unit
                        PlayUpdates.StartResult.UP_TO_DATE -> {
                            viewModel.notify(context.getString(R.string.update_reminders_up_to_date), StatusKind.SUCCESS)
                            finished()
                        }
                        PlayUpdates.StartResult.NOT_STARTED -> {
                            if (!PlayUpdates.openPlayStore(context))
                                viewModel.notify(context.getString(R.string.update_reminders_no_store), StatusKind.WARNING)
                            finished()
                        }
                    }
                }
            }
        }
    }
}
