package com.privatevault.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.sync.MemberStatus
import com.privatevault.app.sync.ReplaceDevice
import com.privatevault.app.sync.ReplaceFacts
import com.privatevault.app.sync.ReplaceHandoff
import com.privatevault.app.sync.ReplacePhoneRules
import com.privatevault.app.sync.ReplacePlan
import com.privatevault.app.sync.ReplaceRole
import com.privatevault.app.sync.ReplaceStep
import com.privatevault.app.sync.ReplaceStepState
import com.privatevault.app.sync.ReplaceStepStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/*
 * SYNC-2 part 4: the "Replace this phone" checklist, a sub-page of Devices & sync. The rules are in
 * [ReplacePhoneRules]; this file reads the state the phone already has and draws the row and the steps.
 */

/** [key] is the handoff whose checklist was hidden on this phone ([ReplacePhoneRules.hideKey]); [loaded] stays false until read. */
private data class ReplaceHiddenState(val loaded: Boolean = false, val key: String? = null)

/** The one local value behind Hide, in its own preferences file. It holds two device IDs and never syncs. */
private object ReplacePhoneHidden {
    private const val PREFERENCES = "replace_phone"
    private const val HIDDEN = "hidden"
    private val mutableState = MutableStateFlow(ReplaceHiddenState())
    val state: StateFlow<ReplaceHiddenState> = mutableState.asStateFlow()

    private fun preferences(context: Context) = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    /** Disk work on first use; call it off the main thread. */
    fun load(context: Context) {
        mutableState.value = ReplaceHiddenState(true, preferences(context).getString(HIDDEN, null))
    }

    fun hide(context: Context, key: String) {
        preferences(context).edit().putString(HIDDEN, key).apply()
        mutableState.value = ReplaceHiddenState(true, key)
    }
}

/** What the "Replace this phone" row and sub-page of Devices & sync show ([rememberReplacePhone]). */
internal class ReplacePhoneView(val plan: ReplacePlan, val otherName: String, val title: String)

/**
 * The checklist this phone shows, or null for none: on the managing device (or a phone not paired yet) a checklist to
 * open, and during and after a handoff the steps on both phones ([ReplacePlan.automatic]).
 */
@Composable
internal fun rememberReplacePhone(viewModel: VaultViewModel): ReplacePhoneView? {
    val context = LocalContext.current
    val memberships by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val localDevice by viewModel.localSyncDevice.collectAsStateWithLifecycle()
    val managerId by viewModel.syncManagerDeviceId.collectAsStateWithLifecycle()
    val transfer by viewModel.authorityTransfer.collectAsStateWithLifecycle()
    val lastTransfer by viewModel.lastAuthorityTransfer.collectAsStateWithLifecycle()
    val driveSync by viewModel.cloudSyncStatus.collectAsStateWithLifecycle()
    val driveBackup by viewModel.driveBackupStatus.collectAsStateWithLifecycle()
    val security by viewModel.securitySettings.collectAsStateWithLifecycle()
    val hidden by ReplacePhoneHidden.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { ReplacePhoneHidden.load(context.applicationContext) } }
    if (!hidden.loaded) return null
    val candidates = viewModel.managingRoleCandidates(memberships).map { it.deviceId }.toSet()
    val facts = ReplaceFacts(
        localId = localDevice?.deviceId,
        localActive = localDevice?.status == MemberStatus.ACTIVE.name,
        managerId = managerId,
        devices = memberships.map {
            ReplaceDevice(it.deviceId, it.displayName, it.deviceId in candidates, it.status == MemberStatus.ACTIVE.name,
                it.membershipSequence)
        },
        pendingTargetId = transfer?.targetDeviceId,
        transferAccepted = transfer?.accepted == true,
        lastTransfer = lastTransfer,
        driveSyncOn = driveSync.connected,
        driveBackupOn = driveBackup.enabled,
        watchOn = security.watchSyncEnabled,
    )
    val plan = ReplacePhoneRules.plan(facts, hidden.key) ?: return null
    val other = plan.otherPhone?.name?.ifBlank { null }
    val newPhone = plan.role == ReplaceRole.NEW_PHONE
    val otherName = other ?: stringResource(if (newPhone) R.string.replace_phone_the_old_phone else R.string.replace_phone_the_new_phone)
    val title = if (newPhone) stringResource(R.string.replace_phone_new_title, otherName) else stringResource(R.string.replace_phone_title)
    return ReplacePhoneView(plan, otherName, title)
}

/** The row on Devices & sync that opens the checklist; "In progress" while a handoff is under way. */
@Composable
internal fun ReplacePhoneRow(view: ReplacePhoneView, onOpen: () -> Unit) {
    SettingsRow(view.title, onOpen, icon = NuvoriIcons.Phone,
        end = if (view.plan.automatic) RowEnd.Chip(StatusKind.INFO, stringResource(R.string.devices_layout_in_progress)) else RowEnd.Chevron)
}

/** The checklist sub-page: each step shows when it's done. */
@Composable
internal fun ReplacePhonePage(view: ReplacePhoneView) {
    val context = LocalContext.current
    val plan = view.plan
    val newPhone = plan.role == ReplaceRole.NEW_PHONE
    SettingsNote(if (newPhone) stringResource(R.string.replace_phone_new_intro, view.otherName)
        else stringResource(R.string.devices_layout_replace_intro))
    HairlineCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            plan.steps.forEachIndexed { index, status -> ReplaceStepRow(index + 1, status, plan, view.otherName) }
        }
    }
    // Kept in view: the old phone's emptied items stay in Recently deleted until it is reset.
    if (!newPhone) SettingsNote(stringResource(R.string.replace_phone_give_away))
    val key = plan.hideKey
    if (plan.automatic && key != null) SettingsGroup(null) {
        SettingsRow(stringResource(R.string.replace_phone_hide), { ReplacePhoneHidden.hide(context.applicationContext, key) },
            icon = NuvoriIcons.EyeOff, end = RowEnd.Action)
    }
}

@Composable
private fun ReplaceStepRow(number: Int, status: ReplaceStepStatus, plan: ReplacePlan, otherName: String) {
    val scheme = MaterialTheme.colorScheme
    val newPhone = plan.role == ReplaceRole.NEW_PHONE
    val title = when (status.step) {
        ReplaceStep.PAIR -> stringResource(R.string.replace_step_pair)
        ReplaceStep.MANAGE -> stringResource(R.string.replace_step_manage)
        ReplaceStep.DRIVE_SYNC -> stringResource(R.string.replace_step_drive_sync)
        ReplaceStep.DRIVE_BACKUP -> stringResource(R.string.replace_step_backup)
        ReplaceStep.WATCH -> stringResource(R.string.replace_step_watch)
        ReplaceStep.LEAVE -> if (newPhone) stringResource(R.string.replace_step_leave_other, otherName)
            else stringResource(R.string.replace_step_leave_here)
    }
    val done = status.state == ReplaceStepState.DONE
    // A to-do with several taps to it shows one short line; the full instructions are behind (i).
    val (detail, more) = when {
        !status.onThisPhone && status.step != ReplaceStep.LEAVE -> stringResource(R.string.replace_on_other, otherName) to null
        status.step == ReplaceStep.PAIR -> when {
            newPhone -> stringResource(R.string.replace_pair_done_here) to null
            !done -> stringResource(R.string.p2m_replace_pair_todo) to stringResource(R.string.devices_layout_replace_pair_todo)
            // Before any offer the new phone is a guess: the newest phone or tablet in the group.
            plan.handoff == ReplaceHandoff.NOT_OFFERED -> stringResource(R.string.replace_pair_newest, otherName) to null
            else -> stringResource(R.string.replace_pair_done, otherName) to null
        }
        status.step == ReplaceStep.MANAGE -> when (plan.handoff) {
            ReplaceHandoff.NOT_OFFERED -> if (plan.otherPhone == null) stringResource(R.string.p2m_replace_manage_offer_unpaired) to
                stringResource(R.string.devices_layout_replace_manage_offer_unpaired)
                else stringResource(R.string.devices_layout_replace_manage_offer, otherName) to null
            ReplaceHandoff.OFFERED -> if (newPhone) stringResource(R.string.devices_layout_replace_manage_offered_new) to null
                else stringResource(R.string.p2m_replace_manage_offered_old, otherName) to
                    stringResource(R.string.devices_layout_replace_manage_offered_old, otherName)
            ReplaceHandoff.ACCEPTED -> if (newPhone) stringResource(R.string.replace_manage_accepted_new, otherName) to null
                else stringResource(R.string.devices_layout_replace_manage_accepted_old, otherName) to null
            ReplaceHandoff.DONE -> if (newPhone) stringResource(R.string.replace_manage_done_here) to null
                else stringResource(R.string.replace_manage_done_other, otherName) to null
        }
        status.step == ReplaceStep.DRIVE_SYNC -> if (done) stringResource(R.string.replace_drive_sync_done) to null
            else stringResource(R.string.p2m_replace_drive_sync_todo) to stringResource(R.string.devices_layout_replace_drive_sync_todo)
        status.step == ReplaceStep.DRIVE_BACKUP -> stringResource(if (done) R.string.replace_backup_done else R.string.devices_layout_replace_backup_todo) to null
        status.step == ReplaceStep.WATCH -> stringResource(if (done) R.string.replace_watch_done else R.string.devices_layout_replace_watch_todo) to null
        newPhone -> stringResource(R.string.p2m_replace_leave_old, otherName) to stringResource(R.string.devices_layout_replace_leave_old, otherName)
        plan.handoff == ReplaceHandoff.DONE -> stringResource(R.string.p2m_replace_leave_here) to
            stringResource(R.string.devices_layout_replace_leave_here)
        else -> stringResource(R.string.p2m_replace_leave_here_last) to stringResource(R.string.devices_layout_replace_leave_here_last)
    }
    val stateLabel = when (status.state) {
        ReplaceStepState.DONE -> stringResource(R.string.replace_state_done)
        ReplaceStepState.PENDING -> stringResource(R.string.replace_state_to_do)
        ReplaceStepState.UNKNOWN -> stringResource(R.string.replace_state_other, otherName)
    }
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(28.dp).background(when (status.state) {
            ReplaceStepState.DONE -> scheme.primary
            ReplaceStepState.PENDING -> scheme.primaryContainer
            ReplaceStepState.UNKNOWN -> scheme.surfaceVariant
        }, CircleShape), contentAlignment = Alignment.Center) {
            when (status.state) {
                ReplaceStepState.DONE -> Icon(NuvoriIcons.Check, contentDescription = null, tint = scheme.onPrimary,
                    modifier = Modifier.size(16.dp))
                ReplaceStepState.UNKNOWN -> Icon(NuvoriIcons.Phone, contentDescription = null, tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp))
                ReplaceStepState.PENDING -> Text("$number", style = MaterialTheme.typography.labelLarge,
                    color = scheme.onPrimaryContainer)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(stateLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                color = if (done) scheme.primary else scheme.onSurfaceVariant)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
        if (more != null) InfoButton(SettingsInfo(title, more), Modifier.align(Alignment.Top))
    }
}
