package com.privatevault.app

import android.accounts.AccountManager
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.privatevault.app.controls.TextButton
import com.privatevault.app.sync.CloudSyncStatus
import com.privatevault.app.sync.DriveAccountNote
import com.privatevault.app.sync.DriveAccountRules
import com.privatevault.app.sync.DriveAccountState
import com.privatevault.app.sync.DriveAccountView
import com.privatevault.app.sync.GoogleDriveSignIn
import kotlinx.coroutines.delay

/*
 * One Google account for Drive sync (shared spec drive-account): what Devices & sync shows when this
 * device or another uses a different Google account than the group's. Home doesn't change.
 */

/**
 * Keeps [VaultViewModel.driveAccount] current while Devices & sync is on screen: at once, after each
 * Drive pass, and every 10 s, since other devices' claims arrive with Wi-Fi and Drive changes in between.
 */
@Composable
internal fun DriveAccountUpdates(viewModel: VaultViewModel, status: CloudSyncStatus) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, status.connected, status.account, status.syncing, status.needsSignIn) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.refreshDriveAccount()
                delay(10_000)
            }
        }
    }
}

/** The quiet line for the Devices & sync status card, or null (spec 5.2, 5.4). */
@Composable
internal fun driveAccountStatusNote(viewModel: VaultViewModel): String? {
    val view by viewModel.driveAccount.collectAsStateWithLifecycle()
    val resources = LocalContext.current.resources
    val current = view
    return when (DriveAccountRules.note(current)) {
        DriveAccountNote.NONE -> null
        DriveAccountNote.THIS_DEVICE_DIFFERS -> stringResource(R.string.drive_account_note_this_device)
        DriveAccountNote.PEERS_DIFFER -> {
            val names = current?.differing.orEmpty()
            if (names.size == 1) stringResource(R.string.drive_account_note_peer, names[0])
            else resources.getQuantityString(R.plurals.drive_account_note_peers, names.size, names.size)
        }
    }
}

/** S4: this device uses another account than the group's, with the switch (spec 5.2, 6.3). */
@Composable
internal fun DriveDiffersBanner(view: DriveAccountView, waiting: Boolean, onSwitch: () -> Unit) {
    val group = view.group?.email.orEmpty()
    val target = view.expected?.email ?: group
    StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.drive_account_differs_title),
        message = stringResource(R.string.drive_account_differs_body, group),
        actionLabel = if (waiting || target.isEmpty()) null else stringResource(R.string.drive_account_switch, target),
        onAction = onSwitch)
    view.own?.email?.let { own ->
        Text(view.managerName?.let { stringResource(R.string.drive_account_differs_change_on, own, it) }
            ?: stringResource(R.string.drive_account_differs_change_on_unnamed, own),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** S6: other devices use another account than the group's (spec 5.4). */
@Composable
internal fun DrivePeersDifferBanner(view: DriveAccountView) {
    val names = view.differing
    val group = view.group?.email ?: return
    if (names.isEmpty()) return
    val resources = LocalContext.current.resources
    if (names.size == 1) StatusBanner(kind = StatusKind.WARNING,
        title = stringResource(R.string.drive_account_peer_title, names[0]),
        message = stringResource(R.string.drive_account_peer_body, group, names[0]))
    else StatusBanner(kind = StatusKind.WARNING,
        title = resources.getQuantityString(R.plurals.drive_account_peers_title, names.size, names.size),
        message = stringResource(R.string.drive_account_peers_body, group))
}

/** The managing device's confirm before moving the whole group to another account (spec 6.4). */
@Composable
internal fun DriveMoveConfirm(from: String, to: String, onMove: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.drive_account_move_title, to)) },
        text = { Text(stringResource(R.string.drive_account_move_body, from, to)) },
        confirmButton = { TextButton(onClick = onMove) { Text(stringResource(R.string.drive_account_move)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/**
 * Opens Android's list of Google accounts on this device ([AccountManager.newChooseAccountIntent], no
 * permission needed) and hands the picked address to [onPicked]. A closed list changes nothing.
 */
@Composable
internal fun rememberGoogleAccountPicker(onPicked: (String) -> Unit, onFailed: () -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode != Activity.RESULT_OK || data == null) return@rememberLauncherForActivityResult
        val type = data.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE)
        val name = data.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (type == GoogleDriveSignIn.GOOGLE_ACCOUNT_TYPE && !name.isNullOrBlank()) onPicked(name)
    }
    return remember(launcher) {
        {
            try {
                launcher.launch(AccountManager.newChooseAccountIntent(null, null,
                    arrayOf(GoogleDriveSignIn.GOOGLE_ACCOUNT_TYPE), null, null, null, null))
            } catch (_: android.content.ActivityNotFoundException) { onFailed() }
        }
    }
}

/** S2: the card's subtitle, the "one account" point and the Connect button name the group's account. */
internal fun DriveAccountView?.offeredEmail(): String? =
    this?.takeIf { it.state == DriveAccountState.OFFER }?.expected?.email
