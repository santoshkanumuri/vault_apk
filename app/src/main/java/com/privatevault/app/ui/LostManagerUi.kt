package com.privatevault.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.TextButton
import com.privatevault.app.sync.MemberStatus

/*
 * The managing device is lost: one shared line, with an action that opens Devices & sync, for every place whose text
 * says that only the managing device can do something. Which line is in LostManagerRules.kt. The line only leads there:
 * marking a device as lost and taking over keep their own questions.
 */

/** The way out to tell now, or null when this device manages or isn't paired. */
@Composable
internal fun lostManagerLine(viewModel: VaultViewModel): String? {
    val paired by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val self by viewModel.localSyncDevice.collectAsStateWithLifecycle()
    val managerId by viewModel.syncManagerDeviceId.collectAsStateWithLifecycle()
    val lost by viewModel.lostManager.collectAsStateWithLifecycle()
    val hint = lostManagerHint(paired.any { it.status == MemberStatus.ACTIVE.name }, self?.deviceId, managerId, lost?.deviceId)
    val name = paired.firstOrNull { it.deviceId == managerId }?.displayName?.trim().orEmpty()
    return when (hint) {
        LostManagerHint.NONE -> null
        LostManagerHint.MARK_AS_LOST -> if (name.isEmpty()) stringResource(R.string.lost_hint_mark_unnamed)
            else stringResource(R.string.lost_hint_mark, name)
        LostManagerHint.TAKE_OVER -> if (name.isEmpty()) stringResource(R.string.lost_hint_take_over_unnamed)
            else stringResource(R.string.lost_hint_take_over, name)
    }
}

/** True once the managing device is marked as lost here: texts that send people to it are then left out. */
@Composable
internal fun managerMarkedLost(viewModel: VaultViewModel): Boolean {
    val managerId by viewModel.syncManagerDeviceId.collectAsStateWithLifecycle()
    val lost by viewModel.lostManager.collectAsStateWithLifecycle()
    return lost != null && lost?.deviceId == managerId
}

/** [lostManagerLine] in small text with "Open Devices & sync" under it. Shows nothing when there is nothing to tell. */
@Composable
internal fun LostManagerNote(viewModel: VaultViewModel, modifier: Modifier = Modifier, openDevices: () -> Unit) {
    val line = lostManagerLine(viewModel) ?: return
    Column(modifier) {
        Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = openDevices, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.lost_open_devices))
        }
    }
}

/** Where to change this device's password before it joins, or null when the join dialog itself does ([joinPasswordHelp]). */
@Composable
internal fun joinPasswordText(help: JoinPasswordHelp): String? = when (help) {
    JoinPasswordHelp.CHANGE_HERE -> null
    JoinPasswordHelp.CHANGE_IN_SETTINGS -> stringResource(R.string.lost_join_password_change)
    JoinPasswordHelp.TAKE_OVER_FIRST -> stringResource(R.string.lost_join_password_take_over)
}
