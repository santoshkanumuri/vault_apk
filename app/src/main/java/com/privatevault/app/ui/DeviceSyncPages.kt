package com.privatevault.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.sync.CloudSyncRunner
import com.privatevault.app.sync.CloudSyncStatus
import com.privatevault.app.sync.DriveAccountChip
import com.privatevault.app.sync.DriveAccountRules
import com.privatevault.app.sync.DriveAccountState
import com.privatevault.app.sync.DrivePick
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Devices & sync, split into sub-pages (plan: Devices & sync › Add a device, Sync options, Google Drive sync,
 * Replace this phone, Managing role). [DeviceSyncSettings] keeps which sub-page is open; this file holds the
 * header every sub-page shares and the Google Drive sync page.
 */

/** The sub-pages of Devices & sync, kept in [DeviceSyncSettings]'s saved state. */
internal object DevicesSubPage {
    const val ADD = "add"
    const val OPTIONS = "options"
    const val DRIVE = "drive"
    const val REPLACE = "replace"
    const val ROLE = "role"
}

/** The top of a Devices & sync sub-page: back to Devices & sync, the title and an optional (i). */
@Composable
internal fun DevicesSubPageHeader(title: String, onBack: () -> Unit, modifier: Modifier = Modifier, info: SettingsInfo? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Back, contentDescription = stringResource(R.string.devices_layout_back), modifier = Modifier.size(20.dp))
        }
        Text(title, modifier = Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold)
        if (info != null) InfoButton(info)
    }
}

/** The status chip of Google Drive sync, for its row on Devices & sync and its page. Null while it is off. */
@Composable
internal fun driveSyncChip(status: CloudSyncStatus, differs: Boolean): Pair<StatusKind, String>? {
    if (!status.connected) return null
    return when (DriveAccountRules.chip(status.syncing, differs, status.needsSignIn, status.lastError != null)) {
        DriveAccountChip.SYNCING -> StatusKind.PROGRESS to stringResource(R.string.devices_layout_chip_syncing)
        DriveAccountChip.DIFFERENT -> StatusKind.WARNING to stringResource(R.string.drive_account_chip_different)
        DriveAccountChip.SIGN_IN -> StatusKind.WARNING to stringResource(R.string.devices_layout_sign_in_again)
        DriveAccountChip.ATTENTION -> StatusKind.WARNING to stringResource(R.string.devices_layout_chip_attention)
        DriveAccountChip.ON -> StatusKind.SUCCESS to stringResource(R.string.settings_value_on)
    }
}

/**
 * Sync through the user's own Google Drive, for devices that are not on the same Wi-Fi. Shown only while this
 * device is in a sync group. The four points of the off state and the encrypted-changes note are behind (i).
 * [DriveAccountUpdates] runs in [DeviceSyncSettings] for the whole page.
 */
@Composable
internal fun CloudSyncPage(viewModel: VaultViewModel, openDevices: () -> Unit) {
    val status by viewModel.cloudSyncStatus.collectAsStateWithLifecycle()
    val checkInterval by CloudSyncRunner.checkInterval.collectAsStateWithLifecycle()
    // One Google account for the whole group (drive-account spec 5).
    val driveView by viewModel.driveAccount.collectAsStateWithLifecycle()
    val differs = driveView?.state == DriveAccountState.DIFFERS
    val offered = driveView.offeredEmail()
    var moveTo by remember { mutableStateOf<DrivePick.Confirm?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status.lastSyncAt) {
        while (true) { now = System.currentTimeMillis(); delay(30_000) }
    }
    val googleScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        // Google also closes its screen with RESULT_CANCELED when the sign-in fails (for example an
        // unregistered app or account), and puts the reason in the answer. Read it in every case.
        scope.launch {
            try { viewModel.connectGoogleDrive(result.data, fromGoogle = true) } finally { waiting = false }
        }
    }
    val connectWith: (String?) -> Unit = { picked ->
        waiting = true
        scope.launch {
            var opened = false
            try {
                viewModel.connectGoogleDrive(picked = picked)?.let { screen ->
                    googleScreen.launch(androidx.activity.result.IntentSenderRequest.Builder(screen).build())
                    opened = true
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { viewModel.notify("Couldn't open Google sign-in. Try again.", StatusKind.ERROR) }
            finally { if (!opened) waiting = false }
        }
    }
    val connect: () -> Unit = { connectWith(null) }
    // "Use another Google account": the move on the managing device, or a plain choice (spec 5.1, 6.4).
    val pickAccount = rememberGoogleAccountPicker(onPicked = { email ->
        when (val pick = viewModel.pickDriveAccount(email)) {
            is DrivePick.Confirm -> { moveTo = pick }
            is DrivePick.Connect -> connectWith(pick.email)
            else -> {}
        }
    }, onFailed = { viewModel.notify(context.getString(R.string.drive_account_picker_failed), StatusKind.ERROR) })
    val chip = driveSyncChip(status, differs)
    val info = SettingsInfo(stringResource(R.string.devices_layout_drive_info_title), listOf(
        stringResource(R.string.devices_layout_drive_point, stringResource(R.string.works_anywhere),
            stringResource(R.string.your_devices_sync_through_your_drive_whe)),
        stringResource(R.string.devices_layout_drive_point, stringResource(R.string.google_can_t_read_it),
            stringResource(R.string.every_change_is_encrypted_on_this_device)),
        stringResource(R.string.devices_layout_drive_point, stringResource(R.string.only_a_hidden_nuvori_folder),
            stringResource(R.string.nuvori_can_t_see_or_change_your_other_dr)),
        stringResource(R.string.devices_layout_drive_point, stringResource(R.string.one_account_for_all_devices),
            offered?.let { stringResource(R.string.drive_account_offer_point, it) }
                ?: stringResource(R.string.use_the_same_google_account_on_every_dev)),
        stringResource(R.string.your_drive_stores_encrypted_changes_only),
    ).joinToString("\n\n"))
    val useAnother = DriveAccountRules.offersOtherAccount(driveView)

    // Who and how it is: the account and its state, or what it is for while it is off.
    HairlineCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp).animateContentSize(),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsIconBadge(NuvoriIcons.Cloud)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (status.connected) "Google Drive" else stringResource(R.string.devices_layout_drive_apart),
                    style = MaterialTheme.typography.titleMedium)
                Text(if (status.connected) status.account
                    else offered?.let { stringResource(R.string.drive_account_offer_subtitle, it) }
                        ?: stringResource(R.string.devices_layout_drive_optional),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            chip?.let { (kind, label) -> StatusChip(kind, label) }
            InfoButton(info)
        }
    }
    if (!status.connected) {
        driveView?.let { DrivePeersDifferBanner(it) }
        SettingsPrimaryButton(if (waiting) stringResource(R.string.devices_layout_waiting_google)
            else offered?.let { stringResource(R.string.drive_account_connect, it) } ?: stringResource(R.string.devices_layout_connect_drive),
            onClick = connect, icon = NuvoriIcons.Cloud, enabled = !waiting)
        if (useAnother) SettingsGroup(null) {
            SettingsRow(stringResource(R.string.drive_account_use_another), pickAccount, icon = NuvoriIcons.LogIn,
                end = RowEnd.Action, enabled = !waiting)
        }
    } else {
        // This device on another account than the group's: switching also answers a needed sign-in.
        driveView?.takeIf { differs }?.let {
            DriveDiffersBanner(it, waiting, onSwitch = connect)
            LostManagerNote(viewModel, openDevices = openDevices)
        }
        if (status.needsSignIn) { if (!differs) StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.google_needs_you_to_sign_in_again),
            message = stringResource(R.string.access_was_removed_or_expired_nothing_is),
            actionLabel = if (waiting) null else stringResource(R.string.devices_layout_sign_in_again), onAction = connect) }
        else status.lastError?.let { StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.last_drive_sync_didn_t_finish), message = it) }
        driveView?.let { DrivePeersDifferBanner(it) }
        Text(stringResource(R.string.devices_layout_last_drive_sync,
            if (status.lastSyncAt > 0) relativeTime(status.lastSyncAt, now) else stringResource(R.string.devices_layout_not_yet)),
            modifier = Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium)
        val manual = stringResource(R.string.devices_layout_drive_manual)
        val automatic = stringResource(R.string.devices_layout_drive_auto)
        SettingsGroup(null) {
            SettingsChoiceRow(stringResource(R.string.check_google_drive_every), checkInterval,
                CloudSyncRunner.CHECK_INTERVALS.map { option ->
                    when (option) {
                        15_000L -> SettingsChoice(option, stringResource(R.string.devices_layout_15_s), automatic)
                        60_000L -> SettingsChoice(option, stringResource(R.string.devices_layout_1_min), automatic)
                        300_000L -> SettingsChoice(option, stringResource(R.string.devices_layout_5_min), automatic)
                        else -> SettingsChoice(option, stringResource(R.string.devices_layout_sync_now_only), manual)
                    }
                }, onSelect = { viewModel.setCloudCheckInterval(it) }, icon = NuvoriIcons.History,
                note = stringResource(R.string.devices_layout_drive_interval_note))
            if (useAnother) {
                SettingsRowDivider()
                SettingsRow(stringResource(R.string.drive_account_use_another), pickAccount, icon = NuvoriIcons.LogIn,
                    end = RowEnd.Action, enabled = !waiting)
            }
            SettingsRowDivider()
            SettingsRow(stringResource(R.string.disconnect), { confirmDisconnect = true }, icon = NuvoriIcons.LogOut,
                end = RowEnd.Action, danger = true)
        }
    }
    moveTo?.let { move ->
        DriveMoveConfirm(move.from, move.to, onMove = { moveTo = null; connectWith(move.to) }, onDismiss = { moveTo = null })
    }
    if (confirmDisconnect) AlertDialog(onDismissRequest = { confirmDisconnect = false },
        title = { Text(stringResource(R.string.disconnect_google_drive_on_this_device)) },
        text = { Text(stringResource(R.string.this_device_stops_syncing_through_google)) },
        confirmButton = { DangerConfirmButton(stringResource(R.string.disconnect), onClick = {
            confirmDisconnect = false
            viewModel.disconnectGoogleDrive()
        }) },
        dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(R.string.cancel)) } })
}
