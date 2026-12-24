@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.privatevault.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.InetAddresses
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AppShortcut
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.privatevault.app.lock.LockState
import com.privatevault.app.sync.LanSyncService
import com.privatevault.app.sync.SyncOnOpen
import com.privatevault.app.sync.SyncOverviewRules
import com.privatevault.app.sync.DeviceSyncPhase
import com.privatevault.app.sync.DeviceSyncStatus
import com.privatevault.app.sync.MAX_ACTIVE_SYNC_DEVICES
import com.privatevault.app.sync.MemberStatus
import com.privatevault.app.sync.SyncConflictReview
import com.privatevault.app.sync.SyncConflictSide
import com.privatevault.app.sync.DevicePeerStatus
import com.privatevault.app.sync.PeerSyncCounts
import com.privatevault.app.sync.PairingInvitation
import com.privatevault.app.sync.ReversePairingInvitation
import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.sync.isPrivateAddress
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Maps a sync phase to the shared status meaning. `waitingChanges` marks a finished check that left changes undelivered. */
private fun DeviceSyncPhase.statusKind(waitingChanges: Boolean = false): StatusKind = when (this) {
    DeviceSyncPhase.ATTENTION -> StatusKind.ERROR
    DeviceSyncPhase.TRANSFERRING, DeviceSyncPhase.CONNECTING, DeviceSyncPhase.SEARCHING,
        DeviceSyncPhase.FOUND -> StatusKind.PROGRESS
    DeviceSyncPhase.RECEIVED, DeviceSyncPhase.PAUSED -> StatusKind.WARNING
    DeviceSyncPhase.CHECKED -> if (waitingChanges) StatusKind.WARNING else StatusKind.SUCCESS
    DeviceSyncPhase.OFF, DeviceSyncPhase.WAITING -> StatusKind.NEUTRAL
}

internal fun relativeTime(then: Long, now: Long): String {
    val seconds = ((now - then) / 1000).coerceAtLeast(0)
    return when {
        seconds < 60 -> "just now"
        seconds < 3_600 -> (seconds / 60).let { if (it == 1L) "1 minute ago" else "$it minutes ago" }
        seconds < 86_400 -> (seconds / 3_600).let { if (it == 1L) "1 hour ago" else "$it hours ago" }
        else -> DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(then))
    }
}

@Composable
private fun SyncStageTrail(phase: DeviceSyncPhase, modifier: Modifier = Modifier) {
    val step = when (phase) {
        DeviceSyncPhase.SEARCHING, DeviceSyncPhase.FOUND -> 0
        DeviceSyncPhase.CONNECTING -> 1
        DeviceSyncPhase.TRANSFERRING -> 2
        DeviceSyncPhase.RECEIVED -> 2
        DeviceSyncPhase.CHECKED -> 3
        else -> -1
    }
    if (step < 0) return
    val accent = statusColors(phase.statusKind()).accent
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val labels = listOf("Find", "Verify", "Sync", "Done")
    // Inactive dots use the full muted color (7.7:1 or more) so they pass 3:1; the current step is also bold,
    // and TalkBack reads the step instead of the dot colors.
    Row(modifier.fillMaxWidth().clearAndSetSemantics {
        contentDescription = "Sync progress"
        stateDescription = "Step ${step + 1} of ${labels.size}, ${labels[step].lowercase()}"
    }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.forEachIndexed { index, label ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(8.dp).background(if (index <= step) accent else muted, CircleShape))
                Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    color = if (index == step) MaterialTheme.colorScheme.onSurface else muted,
                    fontWeight = if (index == step) FontWeight.Bold else FontWeight.Normal)
            }
        }
    }
}

/** The words of the sync status, from strings.xml. */
@Composable
internal fun rememberSyncWords(): SyncWords {
    val resources = LocalContext.current.resources
    return remember(resources) { ResourceSyncWords(resources) }
}

/**
 * The state of this vault's sync at a glance, over Wi-Fi and Google Drive together, with the one
 * action people need most. [waiting]: this device's changes not every active device confirmed yet.
 */
@Composable
internal fun DeviceSyncState(text: SyncOverviewText, connected: Int, paired: Int,
    waiting: Long = 0L, busy: Boolean = false, onSyncNow: (() -> Unit)? = null, extraNote: String? = null) {
    val kind = text.kind
    val colors = statusColors(kind)
    Surface(Modifier.fillMaxWidth().animateContentSize(), shape = NuvoriShapes.Card,
        color = colors.container, contentColor = colors.content) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatusIcon(kind, colors.accent, size = 28.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(text.title,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    text.lastSynced?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                }
            }
            if (text.detail.isNotBlank()) Text(text.detail, style = MaterialTheme.typography.bodySmall,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            // A transport that failed while the other one carried the changes: a quiet line, not the headline.
            text.note?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            // A device on another Google account than the group's (drive-account spec 5.2, 5.4).
            extraNote?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.accent,
                trackColor = colors.accent.copy(alpha = .24f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(waiting to "Waiting", connected.toLong() to "Connected", paired.toLong() to "Devices").forEach { (count, label) ->
                    Column(Modifier.weight(1f)) {
                        Text("$count", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(label, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (onSyncNow != null) Button(onClick = onSyncNow, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(ButtonDefaults.IconSize), strokeWidth = 2.dp,
                    color = LocalContentColor.current)
                else Icon(NuvoriIcons.Sync, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.sync_now))
            }
        }
    }
}

@Composable
private fun ConflictInbox(conflicts: List<SyncConflictReview>, onReview: (String) -> Unit) {
    if (conflicts.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.sync_state_conflicts),
            message = "${conflicts.size} ${if (conflicts.size == 1) "record was" else "records were"} changed on two devices. Choose which version to keep.")
        conflicts.forEach { conflict ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(conflict.type.replaceFirstChar { it.uppercase() } + " conflict",
                            style = MaterialTheme.typography.titleSmall)
                        Text(conflict.current.description.lineSequence().firstOrNull().orEmpty(),
                            style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(onClick = { onReview(conflict.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.review))
                    }
                }
            }
        }
    }
}

@Composable
private fun ConflictVersion(label: String, side: SyncConflictSide) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceVariant,
        shape = NuvoriShapes.Card) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (side.deleted) StatusChip(StatusKind.ERROR, stringResource(R.string.deleted))
            }
            Text(side.device, style = MaterialTheme.typography.labelMedium)
            Text(stringResource(R.string.changed, side.reportedAtUtc.toString()), style = MaterialTheme.typography.bodySmall)
            Text(side.description, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConflictReviewSheet(conflict: SyncConflictReview, onDismiss: () -> Unit,
    onChoose: (Boolean) -> Unit, onCombine: (() -> Unit)? = null) {
    var pendingChoice by remember(conflict.id) { mutableStateOf<Boolean?>(null) }
    var pendingCombine by remember(conflict.id) { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.conflict, (conflict.type.replaceFirstChar { it.uppercase() }).toString()),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
            }
            Text(stringResource(R.string.choose_the_version_to_keep_across_paired),
                style = MaterialTheme.typography.bodyMedium)
            ConflictVersion(stringResource(R.string.on_this_device), conflict.current)
            ConflictVersion(stringResource(R.string.incoming_version), conflict.incoming)
            Text(stringResource(R.string.times_may_differ_secret_values_stay_hidd),
                style = MaterialTheme.typography.bodySmall)
            if (conflict.current.deleted || conflict.incoming.deleted)
                StatusBanner(kind = StatusKind.WARNING, message = stringResource(R.string.a_deleted_version_removes_this_record))
            // photo-hold-v1: the item's photos are still on this device while its delete is in conflict.
            conflict.photoNote?.let { StatusBanner(kind = StatusKind.INFO, message = it) }
            if (conflict.type == "passkey")
                StatusBanner(kind = StatusKind.INFO, message = stringResource(R.string.the_incoming_passkey_cannot_replace_anot))
            if (pendingCombine) {
                val panel = statusColors(StatusKind.INFO)
                Surface(color = panel.container, contentColor = panel.content, shape = NuvoriShapes.Card) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.keep_both_edits), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.the_note_keeps_the_lines_and_formatting),
                            style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { pendingCombine = false },
                                modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                                Text(stringResource(R.string.go_back), color = panel.content)
                            }
                            Button(onClick = { onCombine?.invoke() },
                                modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                                Text(stringResource(R.string.keep_both))
                            }
                        }
                    }
                }
            } else if (pendingChoice == null) {
                if (conflict.canCombineNotes && onCombine != null)
                    Button(onClick = { pendingCombine = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(stringResource(R.string.keep_both_edits_2))
                    }
                OutlinedButton(onClick = { pendingChoice = false },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(stringResource(R.string.keep_this_device_s_version))
                }
                if (conflict.type != "passkey")
                    Button(onClick = { pendingChoice = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        colors = if (conflict.incoming.deleted) ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError)
                        else ButtonDefaults.buttonColors()) {
                        Text(stringResource(R.string.use_incoming_version))
                    }
            } else {
                val choosingDeleted = if (pendingChoice == true) conflict.incoming.deleted
                    else conflict.current.deleted
                val panel = statusColors(if (choosingDeleted) StatusKind.ERROR else StatusKind.INFO)
                Surface(color = panel.container, contentColor = panel.content,
                    shape = NuvoriShapes.Card) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (pendingChoice == true) "Use the incoming version?" else "Keep this device's version?",
                            style = MaterialTheme.typography.titleSmall)
                        Text(if (choosingDeleted) "This removes the record on paired devices."
                            else "This replaces the current whole record on paired devices.",
                            style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { pendingChoice = null },
                                modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                                Text(stringResource(R.string.go_back), color = panel.content)
                            }
                            Button(onClick = { onChoose(pendingChoice == true) },
                                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                                colors = if (choosingDeleted) ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError)
                                else ButtonDefaults.buttonColors()) {
                                Text(stringResource(R.string.confirm_choice))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DeviceSyncSelfCard(device: SyncMembershipEntity, isManager: Boolean,
    onRename: (String) -> Unit) {
    var editing by rememberSaveable(device.deviceId) { mutableStateOf(false) }
    var name by rememberSaveable(device.deviceId) { mutableStateOf(device.displayName) }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsIconBadge(devicePlatformIcon(device))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.this_device), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                Text(device.displayName, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (isManager) ManagingBadge()
                Text("${if (isManager) "Adds and removes devices" else "Member"} · ID ${device.deviceId.take(8)}",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { name = device.displayName; editing = true },
                modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.rename)) }
        }
    }
    if (editing) AlertDialog(onDismissRequest = { editing = false },
        title = { Text(stringResource(R.string.name_this_device)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.this_name_appears_on_paired_devices_your),
                    style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(name, { if (it.length <= 40) name = it },
                    label = { Text(stringResource(R.string.device_name)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = { onRename(name.trim()); editing = false },
                enabled = name.trim().isNotEmpty() && name.trim() != device.displayName) {
                Text(stringResource(R.string.save_name))
            }
        },
        dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
internal fun DeviceSyncPeerCard(device: SyncMembershipEntity, isManager: Boolean,
    status: DevicePeerStatus?, lastContact: Long, lastExchange: Long, progress: String,
    savedAddress: String, canRemove: Boolean, showRemove: Boolean,
    onTryAddress: (String) -> Unit, onRemove: () -> Unit,
    counts: PeerSyncCounts = PeerSyncCounts(0, 0, 0, 0), advanced: Boolean = true,
    transferRole: String? = null, removeHint: String? = null,
    /** The device's state by its verified progress over Wi-Fi and Google Drive ([peerAckText]). */
    ack: PeerAckText? = null,
    /** "Mark ‹phone› as lost" for a silent managing device ([com.privatevault.app.sync.SilentManagerRules]); [markedLost] once done. */
    onMarkLost: (() -> Unit)? = null, markedLost: Boolean = false) {
    val needsCheck = counts.toSend > 0 || counts.toReceiveHere > 0 || counts.toApplyHere > 0 ||
        counts.receivedThere > 0
    val wifiFailed = status?.phase == DeviceSyncPhase.ATTENTION
    // With an acknowledgement, a Wi-Fi failure is a quiet line: Google Drive may have delivered everything.
    val wifiNote = if (ack != null && wifiFailed) {
        if (com.privatevault.app.sync.SyncOverviewRules.isReachFailure(status!!.detail))
            stringResource(R.string.sync_peer_wifi_failed) else status.detail
    } else null
    val (peerLabel, peerKind) = when {
        status?.phase == DeviceSyncPhase.TRANSFERRING -> "Syncing" to StatusKind.PROGRESS
        status?.phase == DeviceSyncPhase.CONNECTING -> "Verifying" to StatusKind.PROGRESS
        counts.toApplyHere > 0 -> "Waiting to apply" to StatusKind.WARNING
        ack != null -> ack.label to ack.kind
        wifiFailed -> "Needs attention" to StatusKind.ERROR
        needsCheck -> "Changes waiting" to StatusKind.WARNING
        status?.phase == DeviceSyncPhase.SEARCHING || status?.phase == DeviceSyncPhase.FOUND ->
            "Looking" to StatusKind.PROGRESS
        lastExchange > 0 -> "Active" to StatusKind.SUCCESS
        else -> "Not checked yet" to StatusKind.NEUTRAL
    }
    val now = remember(lastContact, lastExchange, status?.phase) { System.currentTimeMillis() }
    val lastSeen = maxOf(lastContact, lastExchange)
    var address by rememberSaveable(device.deviceId) { mutableStateOf(savedAddress) }
    var showAddress by rememberSaveable(device.deviceId) { mutableStateOf(false) }
    LaunchedEffect(savedAddress) { if (!showAddress) address = savedAddress }
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsIconBadge(devicePlatformIcon(device))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(device.displayName, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (isManager) ManagingBadge()
                    Text(if (lastSeen > 0) "Last seen ${relativeTime(lastSeen, now)}" else "Not seen yet",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusChip(peerKind, peerLabel)
                if (transferRole != null) StatusChip(StatusKind.INFO, transferRole)
            }
            Text(when {
                status?.phase == DeviceSyncPhase.TRANSFERRING -> "Sending and receiving encrypted changes."
                status?.phase == DeviceSyncPhase.CONNECTING -> "Confirming this is your paired device."
                counts.toApplyHere > 0 -> "${counts.toApplyHere} received change${if (counts.toApplyHere == 1L) "" else "s"} still need to apply here."
                ack != null -> ack.detail
                status?.phase == DeviceSyncPhase.ATTENTION -> status.detail
                counts.toSend > 0 -> "${counts.toSend} change${if (counts.toSend == 1L) "" else "s"} from this device still need to reach it."
                counts.toReceiveHere > 0 -> "Changes from this device are waiting to arrive here."
                counts.receivedThere > 0 -> "It received changes and still needs to apply them."
                lastExchange > 0 -> "The last check finished with no known changes waiting."
                else -> "Linked to your vault. Waiting for the first check."
            },
                style = MaterialTheme.typography.bodySmall,
                maxLines = if (status?.phase == DeviceSyncPhase.ATTENTION) 3 else 2,
                overflow = TextOverflow.Ellipsis)
            wifiNote?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            if (status?.phase == DeviceSyncPhase.TRANSFERRING)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            if (advanced) {
                status?.let { SyncStageTrail(it.phase) }
                if (lastContact > 0) Text(stringResource(R.string.last_connected, (dateFormat.format(Date(lastContact))).toString()),
                    style = MaterialTheme.typography.bodySmall)
                if (lastExchange > 0) Text(stringResource(R.string.last_synced, (dateFormat.format(Date(lastExchange))).toString()),
                    style = MaterialTheme.typography.bodySmall)
                if (progress.isNotBlank()) Text(progress, style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.waiting_to_send_waiting_to_apply_here, counts.toSend.toString(), counts.toApplyHere.toString()),
                    style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.waiting_to_apply_there_waiting_to_arrive, counts.receivedThere.toString(), counts.toReceiveHere.toString()),
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { showAddress = !showAddress },
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (showAddress) "Hide connection help" else "Connection help")
                }
                if (showAddress) {
                    val validAddress = runCatching { InetAddresses.parseNumericAddress(address.trim()) }
                        .getOrNull()?.let { isPrivateAddress(it) && !it.isLinkLocalAddress } == true
                    Text(stringResource(R.string.p2m_address_hint), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(address, { address = it },
                        label = { Text(stringResource(R.string.device_wi_fi_ip_address)) },
                        singleLine = true, isError = address.isNotBlank() && !validAddress,
                        supportingText = {
                            if (address.isNotBlank() && !validAddress)
                                Text(stringResource(R.string.enter_a_private_wi_fi_ip_address))
                        }, modifier = Modifier.fillMaxWidth())
                    SettingsSecondaryButton(stringResource(R.string.try_this_address), onClick = { onTryAddress(address) },
                        enabled = validAddress)
                }
            }
            if (showRemove) {
                SettingsDangerButton(stringResource(R.string.remove_2, device.displayName.toString()), onClick = onRemove, enabled = canRemove,
                    icon = NuvoriIcons.Delete)
                if (removeHint != null) Text(removeHint, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // Only the managing device removes devices; the others can mark a silent managing device as lost.
            if (onMarkLost != null) {
                SettingsSecondaryButton(stringResource(R.string.lost_phone_mark_silent_manager, device.displayName),
                    onClick = onMarkLost, icon = NuvoriIcons.Shield)
                // One line; why and what it does are behind (i).
                TextWithInfo(stringResource(R.string.p2m_lost_hint_short), SettingsInfo(stringResource(R.string.mark_as_lost),
                    stringResource(R.string.lost_phone_silent_manager_hint)))
            } else if (markedLost) TextWithInfo(stringResource(R.string.p2m_marked_lost),
                SettingsInfo(stringResource(R.string.p2m_whats_next), stringResource(R.string.devices_layout_lost_marked_next)))
        }
    }
}

@Composable
private fun PairingStep(number: Int, title: String, detail: String) {
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center) {
            Text("$number", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun DeviceSyncSettings(viewModel: VaultViewModel, copyLink: (String) -> Unit,
    joiningExisting: Boolean = false, setBack: ((() -> Unit)?) -> Unit = {}) {
    val state by viewModel.devicePairingState.collectAsStateWithLifecycle()
    // A screen timeout locks the vault, and locking cancels pairing while the other device connects.
    val pairingView = LocalView.current
    val pairingActive = state.stage in setOf("offering", "connecting", "confirm", "transferring")
    DisposableEffect(pairingActive) {
        pairingView.keepScreenOn = pairingActive
        onDispose { pairingView.keepScreenOn = false }
    }
    val memberships by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val localDevice by viewModel.localSyncDevice.collectAsStateWithLifecycle()
    val canRemoveOnlyPeer by viewModel.canRemoveOnlyPeer.collectAsStateWithLifecycle()
    val canHostPairing by viewModel.canHostDevicePairing.collectAsStateWithLifecycle()
    val managerDeviceId by viewModel.syncManagerDeviceId.collectAsStateWithLifecycle()
    val authorityTransfer by viewModel.authorityTransfer.collectAsStateWithLifecycle()
    val syncStatus by viewModel.deviceSyncStatus.collectAsStateWithLifecycle()
    val peerStatuses by viewModel.devicePeerStatus.collectAsStateWithLifecycle()
    val nearbyCount by viewModel.nearbySyncServices.collectAsStateWithLifecycle()
    val conflicts by viewModel.syncConflicts.collectAsStateWithLifecycle()
    val rejected by viewModel.rejectedSyncChanges.collectAsStateWithLifecycle()
    val lostManager by viewModel.lostManager.collectAsStateWithLifecycle()
    val watchOn = viewModel.securitySettings.collectAsStateWithLifecycle().value.watchSyncEnabled
    val context = LocalContext.current
    val devices = memberships.filter { it.status == MemberStatus.ACTIVE.name }
    val roleCandidates = viewModel.managingRoleCandidates(devices)
    val activeDeviceCount = 1 + devices.size
    val connectedCount = devices.count { peerStatuses[it.deviceId]?.phase == DeviceSyncPhase.TRANSFERRING }
    val counts = devices.associate { it.deviceId to viewModel.deviceSyncCounts(it.deviceId) }
    // One status over Wi-Fi and Google Drive: a success on either counts ([SyncOverviewRules]).
    val cloudStatus by viewModel.cloudSyncStatus.collectAsStateWithLifecycle()
    var statusNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); statusNow = System.currentTimeMillis() } }
    val words = rememberSyncWords()
    val syncFacts = viewModel.syncFacts(devices, syncStatus, peerStatuses, cloudStatus, conflicts.size, rejected, statusNow)
    val overview = syncFacts?.let { SyncOverviewRules.overview(it) }
    val overviewText = if (syncFacts != null && overview != null)
        syncOverviewText(syncFacts, overview, words, syncStatus.phase.title, syncStatus.detail)
        else SyncOverviewText(syncStatus.phase.statusKind(), syncStatus.phase.title, syncStatus.detail)
    val waitingCount = overview?.waitingChanges ?: 0L
    var link by remember { mutableStateOf("") }
    var showLink by rememberSaveable { mutableStateOf(false) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    // The pairing link and master passwords stay out of the system's saved state (review AND-1).
    var joinLink by remember { mutableStateOf<String?>(null) }
    var joinPassword by remember { mutableStateOf("") }
    var changeJoinPassword by remember { mutableStateOf(false) }
    var oldJoinPassword by remember { mutableStateOf("") }
    var newJoinPassword by remember { mutableStateOf("") }
    var confirmJoinPassword by remember { mutableStateOf("") }
    var joinError by remember { mutableStateOf<String?>(null) }
    var joining by remember { mutableStateOf(false) }
    var reviewConflictId by rememberSaveable { mutableStateOf<String?>(null) }
    var scanner by remember { mutableStateOf(false) }
    var scanWindowsQr by remember { mutableStateOf(false) }
    var reverseLink by remember { mutableStateOf<String?>(null) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var permissionDenied by remember { mutableStateOf(false) }
    var notificationDenied by remember { mutableStateOf(
        android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) }
    var removeDeviceId by remember { mutableStateOf<String?>(null) }
    var leaveGroup by remember { mutableStateOf(false) }
    var markLost by remember { mutableStateOf(false) }
    var startNewGroup by remember { mutableStateOf(false) }
    var transferTargetId by remember { mutableStateOf<String?>(null) }
    var acceptTransfer by remember { mutableStateOf(false) }
    var verifyPairing by remember { mutableStateOf(false) }
    var pairingPassword by remember { mutableStateOf("") }
    var verifyingPassword by remember { mutableStateOf(false) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var interval by remember { mutableLongStateOf(LanSyncService.syncInterval(context)) }
    var autoOverride by remember { mutableStateOf<Boolean?>(null) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        scanner = allowed
        permissionDenied = !allowed
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        notificationDenied = !allowed
        if (allowed) {
            autoOverride = true
            viewModel.resumeDeviceSync()
        }
    }
    DisposableEffect(Unit) { onDispose { viewModel.cancelDevicePairing() } }
    LaunchedEffect(syncStatus.phase) { autoOverride = null }

    val autoRunning = !LanSyncService.isPaused(context) &&
        syncStatus.phase != DeviceSyncPhase.OFF && syncStatus.phase != DeviceSyncPhase.PAUSED
    val autoOn = autoOverride ?: autoRunning
    val intervalLabels = mapOf(30_000L to stringResource(R.string.devices_layout_30_s),
        60_000L to stringResource(R.string.devices_layout_1_min), 300_000L to stringResource(R.string.devices_layout_5_min),
        900_000L to stringResource(R.string.devices_layout_15_min))
    val intervalLabel = intervalLabels[interval] ?: intervalLabels.getValue(900_000L)
    val setAutomatic: (Boolean) -> Unit = { on ->
        if (!on) {
            autoOverride = false
            viewModel.pauseDeviceSync()
        } else if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            autoOverride = true
            viewModel.resumeDeviceSync()
        }
    }

    val integrityWarning = remember {
        com.privatevault.app.security.DeviceIntegrity.warning(com.privatevault.app.security.DeviceIntegrity.check(context))
    }
    val isManager = localDevice != null && localDevice?.deviceId == managerDeviceId
    val managerName = (memberships + listOfNotNull(localDevice)).firstOrNull { it.deviceId == managerDeviceId }?.displayName
        ?: stringResource(R.string.devices_layout_the_managing_device)
    // The managing device's own name, null when unknown or blank (SyncScheduleRow says "your managing device").
    val managerDisplayName = (memberships + listOfNotNull(localDevice)).firstOrNull { it.deviceId == managerDeviceId }
        ?.displayName?.takeIf { it.isNotBlank() }
    val membershipNotice = rememberMembershipNotice(viewModel)
    val replacePhone = rememberReplacePhone(viewModel)
    val transfer = authorityTransfer
    val roleShown = devices.isNotEmpty() && (isManager || transfer != null)
    val driveView by viewModel.driveAccount.collectAsStateWithLifecycle()
    // One Google account for the whole group (drive-account spec 5): kept current while Devices & sync shows.
    if (devices.isNotEmpty()) DriveAccountUpdates(viewModel, cloudStatus)
    // Wi-Fi sync in the background (SyncWindowScheduler) and sync on open, read here for Sync options and its row.
    var windowsOn by remember { mutableStateOf(com.privatevault.app.sync.SyncWindowScheduler.enabled(context)) }
    var syncOnOpen by remember { mutableStateOf(SyncOnOpen.enabled(context)) }

    // The sub-page open on top of Devices & sync; Back returns to Devices & sync. A sub-page that no longer
    // applies (the device left the group, the handoff ended, the checklist was hidden) closes by itself.
    var sub by rememberSaveable { mutableStateOf<String?>(null) }
    val subShown = when (sub) {
        null -> true
        DevicesSubPage.REPLACE -> replacePhone != null
        DevicesSubPage.ROLE -> roleShown
        else -> devices.isNotEmpty()
    }
    LaunchedEffect(subShown) { if (!subShown) sub = null }
    BackHandler(enabled = sub != null) { sub = null }
    // The Settings top bar's back arrow goes up one level too while a sub-page is open.
    val subOpen = sub != null
    DisposableEffect(subOpen) {
        setBack(if (subOpen) ({ sub = null }) else null)
        onDispose { setBack(null) }
    }
    val page = sub.takeIf { subShown }
    val closeSub: () -> Unit = { sub = null }
    // Settings keeps one scroll for the page: a sub-page starts at its header, and Back shows the row it came from.
    val pageTop = remember { BringIntoViewRequester() }
    var shownPage by remember { mutableStateOf(page) }
    LaunchedEffect(page) {
        if (page != shownPage) {
            shownPage = page
            withFrameNanos { }
            runCatching { pageTop.bringIntoView() }
        }
    }

    val scanPairingQr: () -> Unit = {
        scanWindowsQr = false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED) scanner = true
        else cameraPermission.launch(Manifest.permission.CAMERA)
    }
    val scanWindowsPairingQr: () -> Unit = {
        scanWindowsQr = true
        scanError = null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED) scanner = true
        else cameraPermission.launch(Manifest.permission.CAMERA)
    }
    // Pairing: the steps, the live pairing stages, and the ways to start (rows). On Devices & sync while not paired
    // or while a pairing runs; otherwise in the Add a device sub-page.
    val vaultEntries by viewModel.entries.collectAsStateWithLifecycle()
    val vaultPins by viewModel.pins.collectAsStateWithLifecycle()
    val vaultPasskeys by viewModel.passkeys.collectAsStateWithLifecycle()
    val vaultGroups by viewModel.groups.collectAsStateWithLifecycle()
    // Where this device can change its password when it differs from the managing device's (changePasswordAndJoinDevice).
    val joinHelp = joinPasswordHelp(paired = devices.isNotEmpty(),
        empty = vaultEntries.isEmpty() && vaultPins.isEmpty() && vaultPasskeys.isEmpty() && vaultGroups.isEmpty())
    val addDeviceContent: @Composable () -> Unit = {
        // Security review L-12: a warning only; pairing still works on a rooted phone.
        integrityWarning?.let { StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.check_this_phone), message = it) }
        if (devices.isEmpty() && (state.stage == "idle" || state.stage == "failed")) {
            Text(stringResource(if (joiningExisting) R.string.devices_layout_join_intro else R.string.devices_layout_add_intro),
                modifier = Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium)
            HairlineCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        PairingStep(1, stringResource(R.string.create_a_qr_on_the_managing_device), stringResource(R.string.devices_layout_step_one_detail))
                        PairingStep(2, stringResource(R.string.scan_it_here), stringResource(R.string.p2m_pair_step_two))
                        PairingStep(3, stringResource(R.string.compare_the_codes), stringResource(R.string.p2m_pair_step_three))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.devices_layout_keep_unlocked), Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        InfoButton(SettingsInfo(stringResource(R.string.devices_layout_during_setup),
                            stringResource(R.string.keep_both_devices_unlocked_during_setup)))
                    }
                }
            }
        }
        if (state.message.isNotBlank()) StatusBanner(kind = when (state.stage) {
            "failed" -> StatusKind.ERROR
            "paired", "enrolled_pending" -> StatusKind.SUCCESS
            "connecting", "transferring" -> StatusKind.PROGRESS
            else -> StatusKind.INFO
        }, message = state.message)
        if (state.stage == "failed" && state.hotspotHint) PairingHotspotHint()
        // The passwords differ on a device that can't change its own in the join dialog: where to change it.
        if (state.stage == "failed" && state.message.startsWith("The master passwords do not match"))
            joinPasswordText(joinHelp)?.let { SettingsNote(it) }
        when (state.stage) {
            "offering" -> SettingsSection(stringResource(R.string.t_1_scan_this_qr_on_the_new_device),
                info = SettingsInfo(stringResource(R.string.devices_layout_pairing_help),
                    stringResource(R.string.on_another_android_phone_start_with_an_e))) {
                val bitmap = remember(state.invitation) {
                    val matrix = QRCodeWriter().encode(state.invitation, BarcodeFormat.QR_CODE, 600, 600)
                    Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888).apply {
                        setPixels(IntArray(600 * 600) { index ->
                            if (matrix[index % 600, index / 600]) android.graphics.Color.BLACK
                            else android.graphics.Color.WHITE
                        }, 0, 600, 0, 0, 600, 600)
                    }
                }
                Image(bitmap.asImageBitmap(), stringResource(R.string.temporary_pairing_qr_code),
                    Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f).align(Alignment.CenterHorizontally))
                val phoneAddress = remember(state.invitation) {
                    PairingInvitation.decode(state.invitation).address
                }
                Text(stringResource(R.string.phone_wi_fi_address, phoneAddress.toString()), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsSecondaryButton(stringResource(R.string.copy_link), onClick = { copyLink(state.invitation) },
                        modifier = Modifier.weight(1f), icon = NuvoriIcons.Copy, fill = false)
                    SettingsSecondaryButton(stringResource(R.string.cancel), onClick = viewModel::cancelDevicePairing,
                        modifier = Modifier.weight(1f), fill = false)
                }
            }
            "confirm" -> SettingsSection(stringResource(R.string.t_2_compare_the_code_on_both_devices)) {
                Text(state.confirmation, style = MaterialTheme.typography.headlineLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsPrimaryButton(stringResource(R.string.codes_match), onClick = viewModel::approveDevicePairing,
                        modifier = Modifier.weight(1f), icon = NuvoriIcons.Check, fill = false)
                    SettingsSecondaryButton(stringResource(R.string.cancel), onClick = viewModel::cancelDevicePairing,
                        modifier = Modifier.weight(1f), fill = false)
                }
            }
            "connecting", "transferring" -> SettingsSection(stringResource(
                if (state.stage == "connecting") R.string.devices_layout_connecting else R.string.devices_layout_copying)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                SettingsSecondaryButton(stringResource(R.string.cancel), onClick = viewModel::cancelDevicePairing)
            }
            "paired", "enrolled_pending" -> {
                SettingsPrimaryButton(stringResource(R.string.done), onClick = viewModel::cancelDevicePairing, icon = NuvoriIcons.Check)
            }
            else -> {
                if (state.stage == "failed") TextButton(onClick = viewModel::cancelDevicePairing,
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.dismiss_error))
                }
                // Why this device can't start a pairing: only the managing device creates the QR.
                val lostHint = lostManagerHint(devices.isNotEmpty(), localDevice?.deviceId, managerDeviceId, lostManager?.deviceId)
                when (addDeviceNote(devices.isNotEmpty(), canHostPairing, lostHint)) {
                    AddDeviceNote.NONE -> Unit
                    AddDeviceNote.PLAIN -> SettingsNote(stringResource(R.string.devices_layout_start_from,
                        devices.firstOrNull { it.deviceId == managerDeviceId }?.displayName
                            ?: stringResource(R.string.devices_layout_the_managing_device)))
                    AddDeviceNote.ASK_MANAGER -> {
                        SettingsNote(stringResource(R.string.lost_add_start_from, managerName))
                        SettingsGroup(null) {
                            SettingsRow(stringResource(R.string.mark_as_lost_2, managerName), { markLost = true }, icon = NuvoriIcons.Shield,
                                supporting = stringResource(R.string.p2m_mark_lost_supporting), end = RowEnd.Action)
                        }
                    }
                }
                if (!canHostPairing && devices.isEmpty()) SettingsNote(stringResource(R.string.devices_layout_start_on_manager))
                val canCreate = canHostPairing && !joiningExisting
                // After "Mark as lost", this device can also join the new group.
                val canScan = devices.isEmpty() || lostManager != null
                if (canCreate || canScan) SettingsGroup(null) {
                    if (canCreate) SettingsRow(stringResource(if (activeDeviceCount < MAX_ACTIVE_SYNC_DEVICES)
                        R.string.devices_layout_create_qr else R.string.devices_layout_reconnect),
                        onClick = { reverseLink = null; passwordError = null; verifyPairing = true },
                        icon = Icons.Outlined.QrCode, supporting = stringResource(R.string.devices_layout_create_qr_supporting),
                        end = RowEnd.Action)
                    if (canScan) {
                        if (canCreate) SettingsRowDivider()
                        SettingsRow(stringResource(R.string.scan_qr), scanPairingQr, icon = NuvoriIcons.Scan,
                            supporting = stringResource(R.string.devices_layout_scan_qr_supporting), end = RowEnd.Action)
                    }
                    if (canCreate) {
                        SettingsRowDivider()
                        SettingsRow(stringResource(R.string.devices_layout_scan_windows), scanWindowsPairingQr, icon = NuvoriIcons.Monitor,
                            supporting = stringResource(R.string.devices_layout_scan_windows_supporting), end = RowEnd.Action)
                    }
                    if (devices.isEmpty()) {
                        SettingsRowDivider()
                        SettingsRow(stringResource(if (showLink) R.string.devices_layout_hide_setup_link else R.string.devices_layout_setup_link),
                            { showLink = !showLink }, icon = NuvoriIcons.Edit, end = RowEnd.Action)
                    }
                }
                scanError?.let { StatusBanner(StatusKind.ERROR, it) }
                if (devices.isEmpty()) {
                    if (permissionDenied) SettingsNote(stringResource(R.string.camera_access_was_denied_paste_the_setup))
                    if (showLink) {
                        OutlinedTextField(link, { link = it }, label = { Text(stringResource(R.string.setup_link_from_the_other_device)) },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(), maxLines = 3)
                        SettingsSecondaryButton(stringResource(R.string.continue_pairing), onClick = { joinLink = link; link = "" },
                            enabled = link.isNotBlank())
                    }
                }
            }
        }
    }
    val subHeader: @Composable (String, SettingsInfo?) -> Unit = { title, info ->
        DevicesSubPageHeader(title, closeSub, Modifier.bringIntoViewRequester(pageTop), info)
    }

    when (page) {
        null -> {
            // A persistent removed/left notice comes before everything else.
            membershipNotice?.let { MembershipNoticeBanner(it, onDismiss = { dismissMembershipNotice(viewModel, it, context) }) }
            MasterPasswordSwitchBanner(viewModel)
            RestoreReconnectNotice(devices.size)

            // Not paired yet, or a pairing under way: pairing comes first.
            if (devices.isEmpty() || state.stage != "idle") {
                Text(stringResource(R.string.add_a_device), modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                addDeviceContent()
            }

            // 1. Status and the main action.
            if (devices.isNotEmpty()) DeviceSyncState(overviewText, connectedCount, activeDeviceCount - 1, waitingCount,
                busy = syncStatus.phase == DeviceSyncPhase.CONNECTING || syncStatus.phase == DeviceSyncPhase.TRANSFERRING,
                onSyncNow = { SyncRequests.request(); viewModel.syncDevicesNow() }, extraNote = driveAccountStatusNote(viewModel))

            // 2. Problems next.
            // A device silent for months holds back the cleanup of old sync history: a suggestion only.
            viewModel.syncCleanupSuggestion()?.let { (deviceId, text) ->
                val removable = isManager && devices.any { it.deviceId == deviceId }
                // Only the managing device can remove; the others mark a long-silent managing device as lost instead.
                val markable = !isManager && deviceId == managerDeviceId
                if (!markable) StatusBanner(kind = StatusKind.INFO, message = text,
                    actionLabel = if (removable) "Remove it" else null,
                    onAction = if (removable) ({ removeDeviceId = deviceId }) else null)
                else if (lostManager == null) StatusBanner(kind = StatusKind.INFO,
                    message = stringResource(R.string.p2m_cleanup_manager_short, managerName),
                    actionLabel = stringResource(R.string.lost_phone_mark_silent_manager, managerName), onAction = { markLost = true },
                    info = SettingsInfo(stringResource(R.string.mark_as_lost), stringResource(R.string.lost_phone_cleanup_manager, managerName)))
            }
            // A removal changed the sync keys, and this device's package has not arrived yet (epoch-keys-v1). The data notice
            // stays in view; how to get the keys is behind (i).
            if (viewModel.waitingForSyncKeys()) StatusBanner(kind = StatusKind.INFO,
                message = stringResource(R.string.p2m_keys_waiting, managerName),
                info = SettingsInfo(stringResource(R.string.p2m_keys_title), listOfNotNull(
                    stringResource(R.string.p2m_keys_info, managerName), lostManagerLine(viewModel)).joinToString("\n\n")))
            if (rejected > 0) StatusBanner(kind = StatusKind.ERROR, title = stringResource(R.string.changes_need_attention),
                message = "$rejected incoming ${if (rejected == 1) "change" else "changes"} could not be applied. Update both devices, then retry.",
                actionLabel = stringResource(R.string.retry_changes), onAction = { viewModel.retryRejectedSyncChanges() })
            ConflictInbox(conflicts) { reviewConflictId = it }

            // 3. Devices in this vault.
            if (devices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.devices_in_this_vault), Modifier.weight(1f).padding(horizontal = 4.dp)
                            .semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.of, activeDeviceCount.toString(), MAX_ACTIVE_SYNC_DEVICES.toString()),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        InfoButton(SettingsInfo(stringResource(R.string.devices_in_this_vault),
                            stringResource(R.string.up_to_6_mobile_devices_and_2_windows_pcs, managerName) + "\n\n" +
                                stringResource(R.string.counts_describe_known_changes_at_the_las)))
                    }
                    managerDisplayName?.let { SettingsNote(stringResource(R.string.devices_layout_manages_group, it)) }
                    localDevice?.let { device ->
                        DeviceSyncSelfCard(device, device.deviceId == managerDeviceId, viewModel::nameThisDevice)
                    }
                    devices.forEach { device ->
                        val (lastContact, lastExchange) = viewModel.deviceSyncContact(device.deviceId)
                        val pendingTransfer = authorityTransfer
                        DeviceSyncPeerCard(device = device, isManager = device.deviceId == managerDeviceId,
                            status = peerStatuses[device.deviceId], lastContact = lastContact,
                            lastExchange = lastExchange, progress = viewModel.deviceSyncProgress(device.deviceId),
                            savedAddress = viewModel.deviceSyncAddress(device.deviceId),
                            // A signed REMOVE cannot be issued while a managing-role transfer is pending.
                            canRemove = isManager && pendingTransfer == null,
                            showRemove = isManager,
                            onTryAddress = { viewModel.setDeviceSyncAddress(device.deviceId, it) },
                            onRemove = { removeDeviceId = device.deviceId },
                            counts = counts.getValue(device.deviceId), advanced = showAdvanced,
                            transferRole = when {
                                pendingTransfer == null || pendingTransfer.targetDeviceId != device.deviceId -> null
                                pendingTransfer.accepted -> "Accepted managing role"
                                else -> "Waiting to accept managing role"
                            },
                            removeHint = if (isManager && pendingTransfer != null)
                                "Cancel the managing-role transfer before removing a device." else null,
                            ack = syncFacts?.peers?.firstOrNull { it.deviceId == device.deviceId }?.let { peer ->
                                overview?.peers?.get(peer.deviceId)?.let { peerAckText(peer, it, statusNow, words) }
                            },
                            // In place of a Remove this device can't do: Mark as lost, once the managing device is silent for 7 days.
                            onMarkLost = if (com.privatevault.app.sync.SilentManagerRules.offerMarkLost(device.deviceId, localDevice?.deviceId,
                                managerDeviceId, lostManager != null, lastContact, lastExchange, statusNow)) ({ markLost = true }) else null,
                            markedLost = !isManager && lostManager?.deviceId == device.deviceId)
                    }
                    val removedDevices = memberships.filter { it.status != MemberStatus.ACTIVE.name && it.deviceId != localDevice?.deviceId }
                    // Removed devices are rarely needed: a closed expander under the active list.
                    if (removedDevices.isNotEmpty()) ExpandableSection(
                        stringResource(R.string.devices_cleanup_removed_count, removedDevices.size),
                        Modifier.padding(horizontal = 4.dp)) {
                        HairlineCard(Modifier.fillMaxWidth()) {
                            Column {
                                removedDevices.forEachIndexed { index, device ->
                                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(devicePlatformIcon(device), contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                        Text(device.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        StatusChip(StatusKind.NEUTRAL, stringResource(R.string.removed))
                                    }
                                }
                            }
                        }
                    }
                    TextButton(onClick = { showAdvanced = !showAdvanced }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(if (showAdvanced) R.string.devices_layout_hide_details else R.string.devices_layout_show_details))
                    }
                    if (showAdvanced) SettingsNote(pluralStringResource(R.plurals.devices_layout_nearby, nearbyCount, nearbyCount))
                }
            }

            // 4. Everything else is a row that opens a sub-page.
            val optionsSummary = when {
                LanSyncService.autoSyncAvailable -> if (autoOn) stringResource(R.string.devices_layout_options_auto_every, intervalLabel)
                    else stringResource(R.string.devices_layout_options_auto_paused)
                windowsOn -> stringResource(R.string.devices_layout_options_background)
                else -> stringResource(R.string.devices_layout_options_while_open)
            }
            val driveChip = driveSyncChip(cloudStatus, driveView?.state == com.privatevault.app.sync.DriveAccountState.DIFFERS)
            val roleSummary = when {
                transfer == null -> null
                !transfer.accepted -> stringResource(R.string.devices_layout_role_offered_to,
                    devices.firstOrNull { it.deviceId == transfer.targetDeviceId }?.displayName
                        ?: stringResource(R.string.devices_layout_other_device))
                else -> stringResource(R.string.devices_layout_role_accepted_by,
                    (devices + listOfNotNull(localDevice)).firstOrNull { it.deviceId == transfer.targetDeviceId }?.displayName
                        ?: stringResource(R.string.devices_layout_other_device))
            }
            if (devices.isNotEmpty() || replacePhone != null) SettingsGroup(null, Modifier.bringIntoViewRequester(pageTop)) {
                if (devices.isNotEmpty()) {
                    SettingsRow(stringResource(R.string.add_a_device), { sub = DevicesSubPage.ADD }, icon = NuvoriIcons.Add)
                    SettingsRowDivider()
                    SettingsRow(stringResource(R.string.devices_layout_sync_options), { sub = DevicesSubPage.OPTIONS },
                        icon = NuvoriIcons.Sync, supporting = optionsSummary)
                    SettingsRowDivider()
                    SettingsRow(stringResource(R.string.devices_layout_drive_sync), { sub = DevicesSubPage.DRIVE }, icon = NuvoriIcons.Cloud,
                        end = driveChip?.let { (kind, label) -> RowEnd.Chip(kind, label) }
                            ?: RowEnd.Value(stringResource(R.string.settings_value_off)))
                }
                replacePhone?.let { view ->
                    if (devices.isNotEmpty()) SettingsRowDivider()
                    ReplacePhoneRow(view) { sub = DevicesSubPage.REPLACE }
                }
                if (roleShown) {
                    SettingsRowDivider()
                    SettingsRow(stringResource(R.string.managing_role), { sub = DevicesSubPage.ROLE }, icon = NuvoriIcons.Shield,
                        supporting = roleSummary)
                }
            }

            // 5. Membership last: leave the group, or for the managing device, why it cannot yet.
            if (devices.isNotEmpty()) {
                if (!isManager && lostManager != null) StatusBanner(StatusKind.WARNING,
                    title = stringResource(R.string.is_marked_as_lost, managerName),
                    message = stringResource(R.string.p2m_lost_next_short),
                    info = SettingsInfo(stringResource(R.string.p2m_whats_next), stringResource(R.string.devices_layout_lost_next)))
                if (lostManager != null && conflicts.isNotEmpty()) SettingsNote(stringResource(R.string.lost_conflicts_first))
                SettingsGroup(null) {
                    if (isManager) {
                        SettingsRow(stringResource(R.string.start_a_separate_group_on_this_device_in), { leaveGroup = true },
                            icon = NuvoriIcons.Devices, end = RowEnd.Action, danger = true)
                        SettingsRowDivider()
                        // Disabled, with the reason as its line.
                        SettingsRow(stringResource(R.string.leave_the_group), null, icon = Icons.Outlined.LinkOff,
                            supporting = stringResource(R.string.this_device_manages_the_group_so_it_can), end = RowEnd.Action,
                            enabled = false, danger = true)
                    } else {
                        // A lost managing device: freeze the old group here, then start a new one or join one.
                        if (lostManager == null) {
                            SettingsRow(stringResource(R.string.mark_as_lost_2, managerName), { markLost = true }, icon = NuvoriIcons.Shield,
                                supporting = stringResource(R.string.p2m_mark_lost_supporting), end = RowEnd.Action)
                        } else {
                            SettingsRow(stringResource(R.string.make_this_the_managing_device), { startNewGroup = true },
                                icon = NuvoriIcons.Shield, end = RowEnd.Action)
                            SettingsRowDivider()
                            SettingsRow(stringResource(R.string.is_back, managerName), { viewModel.undoSyncManagerLost() },
                                icon = NuvoriIcons.Check, end = RowEnd.Action)
                        }
                        SettingsRowDivider()
                        SettingsRow(stringResource(R.string.leave_the_group), { leaveGroup = true }, icon = Icons.Outlined.LinkOff,
                            end = RowEnd.Action, danger = true)
                    }
                }
            }
        }

        DevicesSubPage.ADD -> {
            subHeader(stringResource(R.string.add_a_device), null)
            addDeviceContent()
        }

        // Automatic sync. The Google Play build has none (LanSyncService.autoSyncAvailable): it says when Wi-Fi sync runs.
        DevicesSubPage.OPTIONS -> {
            subHeader(stringResource(R.string.devices_layout_sync_options), null)
            val syncOnOpenRow: @Composable () -> Unit = {
                SettingsToggleRow(stringResource(R.string.sync_when_nuvori_opens), syncOnOpen, { on ->
                    syncOnOpen = on
                    SyncOnOpen.setEnabled(context, on)
                    viewModel.notify(if (on) "Nuvori syncs each time you open it" else "Opening Nuvori no longer starts a sync",
                        StatusKind.SUCCESS)
                }, icon = NuvoriIcons.Activity, supporting = stringResource(R.string.devices_layout_sync_on_open_supporting))
            }
            if (!LanSyncService.autoSyncAvailable) {
                val exactAlarmPage = com.privatevault.app.sync.SyncWindowScheduler.exactAlarmSettings(context)
                val exactAllowed = rememberExactAlarmsAllowed()
                SettingsGroup(stringResource(R.string.devices_layout_wifi_sync), info = SettingsInfo(
                    stringResource(R.string.devices_layout_wifi_sync), stringResource(R.string.devices_layout_wifi_sync_info))) {
                    // Sync windows (SyncWindowScheduler): a short background check at times every device in the group works out alike.
                    SettingsToggleRow(stringResource(R.string.devices_layout_background_switch), windowsOn, { on ->
                        windowsOn = on
                        com.privatevault.app.sync.SyncWindowScheduler.setEnabled(context, on)
                        viewModel.notify(if (on) "Nuvori checks your devices on Wi-Fi in the background"
                            else "Nuvori checks your devices on Wi-Fi only while it's open", StatusKind.SUCCESS)
                    }, icon = NuvoriIcons.Sync,
                        supporting = if (windowsOn) stringResource(R.string.devices_layout_background_on) else null,
                        info = SettingsInfo(stringResource(R.string.devices_layout_background_switch),
                            stringResource(R.string.devices_layout_background_info)))
                    // Live: the next and the last background check.
                    if (windowsOn) Column(Modifier.padding(start = 66.dp, end = 16.dp, bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) { BackgroundCheckStatus(memberships) }
                    // Every 15 minutes, 30 minutes or an hour, one setting for the vault that the managing device chooses (also
                    // while its own background checks are off: the other phones follow it).
                    if (windowsOn || isManager) SyncScheduleRow(viewModel, isManager, stringResource(R.string.devices_layout_phones_check),
                        managerDisplayName, ownChecksOff = !windowsOn, dividerAbove = true)
                    SettingsRowDivider()
                    syncOnOpenRow()
                }
                // Who sets how often phones check is named above; this is for when that device is gone.
                if (windowsOn && !isManager) LostManagerNote(viewModel, Modifier.padding(horizontal = 4.dp), closeSub)
                if (windowsOn && exactAlarmPage != null && !exactAllowed) StatusBanner(kind = StatusKind.WARNING,
                    message = stringResource(R.string.devices_layout_alarms_warning),
                    actionLabel = stringResource(R.string.devices_layout_alarms_action),
                    onAction = { runCatching { context.startActivity(exactAlarmPage) } })
                viewModel.deviceSyncQueueStatus()?.let { StatusBanner(kind = StatusKind.ERROR, message = it) }
            } else {
                SettingsGroup(null) {
                    // H3: what still happens while paused stays in view; how to keep changes moving is behind (i).
                    SettingsToggleRow(stringResource(R.string.automatic_sync), autoOn, setAutomatic, icon = NuvoriIcons.Sync,
                        supporting = if (autoOn) null else stringResource(R.string.devices_layout_auto_paused),
                        info = SettingsInfo(stringResource(R.string.automatic_sync), stringResource(R.string.devices_layout_auto_info)))
                    SettingsRowDivider()
                    SettingsChoiceRow(stringResource(R.string.check_every), interval,
                        LanSyncService.SYNC_INTERVALS.map { option -> SettingsChoice(option, intervalLabels[option] ?: intervalLabel) },
                        onSelect = { option ->
                            interval = option
                            viewModel.setDeviceSyncInterval(option)
                        }, icon = NuvoriIcons.History)
                    SettingsRowDivider()
                    syncOnOpenRow()
                    // Phones without Auto sync (the Google Play build) check at shared times; the managing device sets how often.
                    if (isManager) SyncScheduleRow(viewModel, isManager = true,
                        title = stringResource(R.string.devices_layout_play_phones_check), managerName = managerDisplayName,
                        dividerAbove = true)
                }
                if (notificationDenied) StatusBanner(kind = StatusKind.WARNING,
                    message = stringResource(R.string.allow_notifications_to_keep_automatic_sy),
                    actionLabel = stringResource(R.string.allow_notifications),
                    onAction = { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) })
                SettingsGroup(null) {
                    SettingsRow(stringResource(R.string.add_auto_sync_tile), { requestAutoSyncTile(context) },
                        icon = Icons.Outlined.AppShortcut, end = RowEnd.Action)
                    // Android needs a notification while Auto sync runs. On Android 13+ the user can hide it: the service keeps
                    // running, Android lists Nuvori under Active apps in Quick Settings, and the tile shows On or Paused.
                    if (autoOn && !notificationDenied && android.os.Build.VERSION.SDK_INT >= 33) {
                        SettingsRowDivider()
                        SettingsRow(stringResource(R.string.hide_auto_sync_notification), {
                            LanSyncService.createChannel(context)
                            runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, LanSyncService.CHANNEL_ID)) }
                        }, icon = Icons.Outlined.NotificationsOff, end = RowEnd.External,
                            info = SettingsInfo(stringResource(R.string.hide_auto_sync_notification),
                                stringResource(R.string.devices_layout_notification_info)))
                    }
                }
                viewModel.deviceSyncQueueStatus()?.let { StatusBanner(kind = StatusKind.ERROR, message = it) }
            }
        }

        // Optional sync through the user's own Google Drive, for devices that are apart.
        DevicesSubPage.DRIVE -> {
            subHeader(stringResource(R.string.devices_layout_drive_sync), null)
            CloudSyncPage(viewModel, openDevices = closeSub)
        }

        DevicesSubPage.REPLACE -> replacePhone?.let { view ->
            subHeader(view.title, null)
            ReplacePhonePage(view)
        }

        // Managing role: a three-step handoff that every device can follow.
        DevicesSubPage.ROLE -> if (transfer != null || isManager) {
            subHeader(stringResource(R.string.managing_role), SettingsInfo(stringResource(R.string.managing_role),
                listOf(stringResource(R.string.the_managing_device_adds_and_removes_dev),
                    stringResource(R.string.choose_the_device_that_should_take_over),
                    stringResource(R.string.only_an_android_phone_or_tablet_can_mana)).joinToString("\n\n")))
            val me = localDevice?.deviceId
            val targetName = (devices + listOfNotNull(localDevice)).firstOrNull { it.deviceId == transfer?.targetDeviceId }?.displayName
                ?: stringResource(R.string.devices_layout_other_device)
            TransferStepper(when {
                transfer == null -> TransferStep.OFFER
                !transfer.accepted -> TransferStep.ACCEPT
                else -> TransferStep.COMPLETE
            })
            when {
                transfer == null -> {
                    // No device can take the role: say why instead of an empty list.
                    if (roleCandidates.isEmpty()) SettingsNote(stringResource(R.string.only_an_android_phone_or_tablet_can_mana))
                    else {
                        SettingsNote(stringResource(R.string.devices_layout_role_choose))
                        SettingsGroup(null) {
                            roleCandidates.forEachIndexed { index, device ->
                                if (index > 0) SettingsRowDivider()
                                SettingsRow(stringResource(R.string.offer_to, device.displayName), { transferTargetId = device.deviceId },
                                    icon = devicePlatformIcon(device), end = RowEnd.Action)
                            }
                        }
                    }
                }
                isManager -> {
                    if (transfer.accepted) StatusBanner(kind = StatusKind.SUCCESS, title = stringResource(R.string.complete_transfer),
                        message = stringResource(R.string.accepted_sync_both_devices_then_complete, targetName))
                    else StatusBanner(kind = StatusKind.PROGRESS, title = stringResource(R.string.waiting_for_to_accept, targetName),
                        message = stringResource(R.string.open_devices_sync_on_and_accept_keep_bot, targetName))
                    if (transfer.accepted) SettingsPrimaryButton(stringResource(R.string.complete_transfer),
                        onClick = viewModel::completeAuthorityTransfer, icon = NuvoriIcons.Check)
                    SettingsSecondaryButton(stringResource(R.string.cancel_transfer), onClick = viewModel::cancelAuthorityTransfer,
                        icon = NuvoriIcons.Close)
                }
                transfer.targetDeviceId == me -> {
                    if (transfer.accepted) StatusBanner(kind = StatusKind.PROGRESS, title = stringResource(R.string.accepted),
                        message = stringResource(R.string.waiting_for_to_complete_the_handoff, managerName))
                    else StatusBanner(kind = StatusKind.INFO, title = stringResource(R.string.accept_managing_role),
                        message = stringResource(R.string.offered_this_device_the_managing_role_bo, managerName))
                    if (!transfer.accepted) SettingsPrimaryButton(stringResource(R.string.accept_managing_role_2),
                        onClick = { acceptTransfer = true }, icon = NuvoriIcons.Check)
                    // TODO(sync): the membership chain only lets the managing device sign CANCEL_TRANSFER.
                    // A recipient-side decline needs a new signed action or a cancel request to the manager.
                    SettingsNote(stringResource(R.string.devices_layout_role_decline_on, managerName))
                    LostManagerNote(viewModel, Modifier.padding(horizontal = 4.dp), closeSub)
                }
                else -> StatusBanner(kind = StatusKind.INFO,
                    title = stringResource(if (transfer.accepted) R.string.devices_layout_role_in_progress else R.string.devices_layout_role_offered),
                    message = if (transfer.accepted) stringResource(R.string.devices_layout_role_in_progress_message, targetName, managerName)
                        else stringResource(R.string.devices_layout_role_offered_message, managerName, targetName))
            }
        }
    }

    val lockDesk = LocalLockDesk.current
    val decideTitle = stringResource(R.string.lock_decide)
    conflicts.firstOrNull { it.id == reviewConflictId }?.let { conflict ->
        val decide: (Boolean, Boolean) -> Unit = { useIncoming, combine ->
            val item = conflict.lockedItem
            reviewConflictId = null
            if (item == null || lockDesk == null || viewModel.locks.view.value.state == LockState.OFF)
                viewModel.resolveSyncConflict(conflict.id, useIncoming, conflict.currentVersion, combine)
            // A choice drops one version of what a locked item holds: the code first, as for an edit.
            else lockDesk.ask(setOf(item), decideTitle) { pass ->
                viewModel.resolveSyncConflict(conflict.id, useIncoming, conflict.currentVersion, combine, pass)
            }
        }
        ConflictReviewSheet(conflict, onDismiss = { reviewConflictId = null },
            onChoose = { useIncoming -> decide(useIncoming, false) },
            onCombine = { decide(false, true) })
    }
    if (scanner) QrScanner(onResult = { value ->
        scanner = false
        if (scanWindowsQr) {
            if (runCatching { ReversePairingInvitation.decode(value) }.isSuccess) {
                reverseLink = value
                passwordError = null
                verifyPairing = true
            } else scanError = "Scan the Windows QR shown in Nuvori's Sync page."
        } else if (!viewModel.joinWithSetupPassword(value)) joinLink = value
    }, close = { scanner = false }, title = if (scanWindowsQr) "Scan Windows pairing QR" else "Scan Nuvori pairing QR",
        help = stringResource(R.string.scan_the_qr_shown_on_the_other_device_ke))
    if (joinLink != null) AlertDialog(
        onDismissRequest = {
            if (joining) return@AlertDialog
            joinLink = null; joinPassword = ""; oldJoinPassword = ""; newJoinPassword = ""
            confirmJoinPassword = ""; changeJoinPassword = false; joinError = null
        },
        title = { Text(if (changeJoinPassword) "Use the same password" else "Check this device's password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.both_devices_must_use_the_same_master_pa))
                joinError?.let { Text(it, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                if (changeJoinPassword) {
                    Text(stringResource(R.string.this_changes_the_password_for_this_empty),
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(oldJoinPassword, { oldJoinPassword = it },
                        label = { Text(stringResource(R.string.current_password_on_this_device)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(newJoinPassword, { newJoinPassword = it },
                        label = { Text(stringResource(R.string.password_used_on_managing_device)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(confirmJoinPassword, { confirmJoinPassword = it },
                        label = { Text(stringResource(R.string.confirm_new_password)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                        isError = confirmJoinPassword.isNotEmpty() && confirmJoinPassword != newJoinPassword,
                        supportingText = { if (confirmJoinPassword.isNotEmpty() && confirmJoinPassword != newJoinPassword)
                            Text(stringResource(R.string.passwords_do_not_match)) })
                } else {
                    OutlinedTextField(joinPassword, { joinPassword = it },
                        label = { Text(stringResource(R.string.this_device_s_master_password)) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    // Only an empty vault that isn't paired changes its password here; any other is told where.
                    val elsewhere = joinPasswordText(joinHelp)
                    if (elsewhere != null) Text(elsewhere, style = MaterialTheme.typography.bodySmall)
                    else TextButton(onClick = { changeJoinPassword = true; oldJoinPassword = joinPassword; joinPassword = "" }) {
                        Text(stringResource(R.string.change_this_empty_vault_s_password))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val currentLink = requireNotNull(joinLink)
                val currentPassword = if (changeJoinPassword) oldJoinPassword.toCharArray()
                    else joinPassword.toCharArray()
                val replacementPassword = if (changeJoinPassword) newJoinPassword.toCharArray() else null
                joining = true; joinError = null
                scope.launch {
                    try {
                        if (replacementPassword != null)
                            viewModel.changePasswordAndJoinDevice(currentLink, currentPassword, replacementPassword)
                        else viewModel.joinDevicePairing(currentLink, currentPassword)
                        joinPassword = ""; oldJoinPassword = ""; newJoinPassword = ""
                        confirmJoinPassword = ""; changeJoinPassword = false; joinLink = null
                    } catch (_: java.security.GeneralSecurityException) {
                        joinError = "The current password on this device is incorrect."
                    } catch (error: Exception) {
                        joinError = error.message ?: "Couldn't start pairing. Try again."
                    } finally {
                        currentPassword.fill('\u0000'); replacementPassword?.fill('\u0000')
                        joining = false
                    }
                }
            }, enabled = !joining && if (changeJoinPassword) oldJoinPassword.isNotEmpty() &&
                newJoinPassword.length >= 12 && newJoinPassword == confirmJoinPassword
                else joinPassword.isNotEmpty()) {
                Text(if (joining) "Checking…" else if (changeJoinPassword) "Change and pair" else "Verify and pair")
            }
        },
        dismissButton = { TextButton(onClick = {
            joinError = null
            if (changeJoinPassword) {
                changeJoinPassword = false; oldJoinPassword = ""; newJoinPassword = ""; confirmJoinPassword = ""
            } else { joinLink = null; joinPassword = "" }
        }, enabled = !joining) { Text(if (changeJoinPassword) "Back" else "Cancel") } })
    removeDeviceId?.let { deviceId ->
        val name = devices.firstOrNull { it.deviceId == deviceId }?.displayName ?: "this device"
        val behind by produceState(emptyList<String>(), deviceId) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { viewModel.devicesMissingChangesFrom(deviceId) }
        }
        val outdated by produceState<List<String>?>(null, deviceId) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { viewModel.devicesNeedingUpdateForRemoval(deviceId) }
        }
        AlertDialog(onDismissRequest = { removeDeviceId = null },
            title = { Text(stringResource(R.string.remove_3, name.toString())) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.doesn_t_need_to_approve_it_keeps_its_own, name.toString()))
                // New sync keys only when every other device sent its signed key statement.
                if (outdated?.isEmpty() == true) Text(stringResource(R.string.can_t_read_anything_you_add_from_now_on, name.toString()),
                    style = MaterialTheme.typography.bodyMedium)
                else if (outdated != null) Text("${outdated!!.joinToString()} ${if (outdated!!.size == 1) "needs" else "need"} an update before Nuvori can change the sync keys. $name can't send changes, but it could still read new ones.",
                    color = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.if_was_connected_to_google_drive_sync_al, name.toString()),
                    style = MaterialTheme.typography.bodySmall)
                if (behind.isNotEmpty()) Text("${behind.joinToString()} ${if (behind.size == 1) "has" else "have"} not received every change from $name yet. Sync ${if (behind.size == 1) "that device" else "those devices"} first, or ${if (behind.size == 1) "it" else "they"} will not get those changes.",
                    color = MaterialTheme.colorScheme.error)
            } },
            confirmButton = {
                DangerConfirmButton(if (outdated.isNullOrEmpty()) "Remove" else "Remove anyway", onClick = {
                    removeDeviceId = null
                    viewModel.notify("Removing $name…", StatusKind.PROGRESS)
                    viewModel.removeSyncDevice(deviceId)
                })
            },
            dismissButton = { TextButton(onClick = { removeDeviceId = null }) { Text(stringResource(R.string.cancel)) } })
    }
    if (markLost) AlertDialog(onDismissRequest = { markLost = false },
        title = { Text(stringResource(R.string.mark_as_lost_3, managerName.toString())) },
        text = { Text(stringResource(R.string.this_device_stops_taking_changes_from_yo, managerName.toString())) },
        confirmButton = { DangerConfirmButton(stringResource(R.string.mark_as_lost),
            onClick = { markLost = false; viewModel.markSyncManagerLost() }) },
        dismissButton = { TextButton(onClick = { markLost = false }) { Text(stringResource(R.string.cancel)) } })
    if (startNewGroup) AlertDialog(onDismissRequest = { startNewGroup = false },
        title = { Text(stringResource(R.string.start_a_new_group_here)) },
        text = { Text(listOfNotNull(stringResource(R.string.lost_take_over_body, managerName),
            if (conflicts.isEmpty()) null else stringResource(R.string.lost_conflicts_open),
            if (watchOn) stringResource(R.string.lost_watch_again) else null).joinToString("\n\n"),
            Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { startNewGroup = false; viewModel.startGroupAfterLostManager() }) {
            Text(stringResource(R.string.start_new_group)) } },
        dismissButton = { TextButton(onClick = { startNewGroup = false }) { Text(stringResource(R.string.cancel)) } })
    if (leaveGroup) {
        // "Leave and empty this phone" (as Windows "Start with an empty vault"): ready to join another group.
        var emptyOnLeave by remember { mutableStateOf(false) }
        val canEmpty = remember { viewModel.changesHeldElsewhere() }
        AlertDialog(onDismissRequest = { leaveGroup = false },
        title = { Text(if (isManager) "Start a separate group?" else "Remove this device from the group?") },
        text = { if (isManager) Text(listOfNotNull(stringResource(R.string.this_device_keeps_its_vault_and_starts_a),
            if (watchOn) stringResource(R.string.lost_watch_again) else null).joinToString("\n\n"))
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.this_device_stops_syncing_with_the_group, managerName.toString()))
                if (watchOn) Text(stringResource(R.string.lost_watch_again))
                listOf(false to ("Keep this device's items" to "Everything stays here as a separate vault. You can pair this device again later; its items are added as new copies."),
                    true to ("Leave and empty this device" to "Ready to join a sync group again. Items move to Recently deleted on this device for 30 days. Passkeys and folders are deleted here. Your other devices keep their copies."))
                    .forEach { (empty, labels) ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(selected = emptyOnLeave == empty, enabled = !empty || canEmpty,
                                role = androidx.compose.ui.semantics.Role.RadioButton) { emptyOnLeave = empty },
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = emptyOnLeave == empty, onClick = null, enabled = !empty || canEmpty)
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(labels.first, style = MaterialTheme.typography.bodyLarge)
                                Text(labels.second, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                if (!canEmpty) Text(stringResource(R.string.to_empty_this_device_sync_first_some_cha),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } },
        confirmButton = { DangerConfirmButton(if (isManager) "Start separate group" else if (emptyOnLeave) "Leave and empty" else "Leave group",
            onClick = {
                leaveGroup = false
                MembershipNoticeStore.leaveRequestedAt = System.currentTimeMillis()
                // For a member this also queues the signed leave request for the managing device.
                viewModel.leaveSyncGroup(emptyItems = !isManager && emptyOnLeave)
            }) },
        dismissButton = { TextButton(onClick = { leaveGroup = false }) { Text(stringResource(R.string.cancel)) } })
    }
    transferTargetId?.let { targetId ->
        val name = devices.firstOrNull { it.deviceId == targetId }?.displayName ?: "the other device"
        AlertDialog(onDismissRequest = { transferTargetId = null },
            title = { Text(stringResource(R.string.offer_the_managing_role_to, name.toString())) },
            text = { Text(stringResource(R.string.step_1_of_3_must_be_up_to_date_and_accep, name.toString())) },
            confirmButton = { TextButton(onClick = {
                transferTargetId = null
                viewModel.offerAuthorityTransfer(targetId)
            }) { Text(stringResource(R.string.offer)) } },
            dismissButton = { TextButton(onClick = { transferTargetId = null }) { Text(stringResource(R.string.cancel)) } })
    }
    if (acceptTransfer) AlertDialog(onDismissRequest = { acceptTransfer = false },
        title = { Text(stringResource(R.string.accept_managing_role)) },
        text = { Text(stringResource(R.string.step_2_of_3_this_device_will_add_and_rem, managerName.toString())) },
        confirmButton = { TextButton(onClick = {
            acceptTransfer = false
            viewModel.acceptAuthorityTransfer()
        }) { Text(stringResource(R.string.accept)) } },
        dismissButton = { TextButton(onClick = { acceptTransfer = false }) { Text(stringResource(R.string.cancel)) } })
    if (verifyPairing) AlertDialog(
        onDismissRequest = { if (!verifyingPassword) { verifyPairing = false; pairingPassword = ""; reverseLink = null } },
        title = { Text(stringResource(R.string.verify_before_connecting)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.enter_this_vault_s_master_password_the_n))
                OutlinedTextField(pairingPassword, { pairingPassword = it; passwordError = null },
                    label = { Text(stringResource(R.string.master_password)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), enabled = !verifyingPassword,
                    isError = passwordError != null,
                    supportingText = { passwordError?.let { Text(it) } }, modifier = Modifier.fillMaxWidth())
                if (verifyingPassword) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = !verifyingPassword, onClick = {
                val password = pairingPassword.toCharArray()
                pairingPassword = ""
                verifyingPassword = true
                scope.launch {
                    try {
                        viewModel.hostDevicePairing(password, reverseLink)
                        reverseLink = null
                        verifyPairing = false
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        passwordError = if (error is IllegalArgumentException || error is IllegalStateException)
                            error.message else "Couldn't verify the password. Try again."
                    } finally { password.fill('\u0000'); verifyingPassword = false }
                }
            }) { Text(stringResource(R.string.verify_and_connect)) }
        },
        dismissButton = {
            TextButton(enabled = !verifyingPassword, onClick = { verifyPairing = false; pairingPassword = ""; reverseLink = null }) {
                Text(stringResource(R.string.cancel))
            }
        })
}

/**
 * How often phones without Auto sync check in the background ([VaultViewModel.syncSchedule]), one setting for the
 * vault, as a row in a [SettingsGroup] ([dividerAbove] draws the line above it when it shows). The managing device
 * chooses it in a dialog, once every other device has a Nuvori version that follows it (until then the row is off
 * and says which to update); the other devices show it, with the managing device's name ([managerName], null when
 * unknown). [ownChecksOff]: this phone's own background checks are off, which the managing device is told under it.
 */
@Composable
private fun SyncScheduleRow(viewModel: VaultViewModel, isManager: Boolean, title: String, managerName: String?,
    ownChecksOff: Boolean = false, dividerAbove: Boolean = false) {
    val schedule by viewModel.syncSchedule.collectAsStateWithLifecycle()
    val current = schedule ?: return
    if (dividerAbove) SettingsRowDivider()
    val choices = listOf(SettingsChoice(1, stringResource(R.string.devices_layout_15_min)),
        SettingsChoice(2, stringResource(R.string.devices_layout_30_min)), SettingsChoice(4, stringResource(R.string.devices_layout_1_hour)))
    if (!isManager) {
        val every = if (current.every >= 4) stringResource(R.string.devices_layout_1_hour)
            else stringResource(R.string.devices_layout_n_min, com.privatevault.app.sync.SyncScheduleRules.minutes(current.every))
        SettingsRow(title, onClick = null, icon = NuvoriIcons.Phone,
            supporting = managerName?.let { stringResource(R.string.devices_layout_schedule_set_by, it) }
                ?: stringResource(R.string.devices_layout_schedule_set_by_unknown),
            end = RowEnd.Value(every, chevron = false))
        return
    }
    val waiting = current.waitingOn
    SettingsChoiceRow(title, current.every, choices, onSelect = { viewModel.setSyncSchedule(it) }, icon = NuvoriIcons.Phone,
        supporting = when {
            // Why the row is off.
            waiting.isNotEmpty() -> stringResource(R.string.devices_layout_schedule_update_first, waiting.joinToString())
            ownChecksOff -> stringResource(R.string.devices_layout_schedule_own_off)
            else -> null
        }, note = stringResource(R.string.devices_layout_schedule_note), enabled = waiting.isEmpty())
}

/** What [BackgroundCheckStatus] read, off the main thread. */
private data class BackgroundCheckFacts(val nextMs: Long?, val last: com.privatevault.app.sync.SyncWindowStatus.LastCheck?,
    val clockOff: Boolean, val network: com.privatevault.app.sync.KnownSyncNetworks.WindowRun)

/**
 * Under "Sync on Wi-Fi in the background" while it is on: when the next background check is (or that checks wait for a
 * first sync on this Wi-Fi, [com.privatevault.app.sync.SyncWindowStatusText.nextLine]), how the last one went,
 * and a note when the phone's clock isn't set automatically ([com.privatevault.app.sync.SyncWindowStatus]). Worked out
 * again each minute, just after each check, and when the screen resumes.
 */
@Composable
private fun BackgroundCheckStatus(memberships: List<SyncMembershipEntity>) {
    val context = LocalContext.current
    val exact = rememberExactAlarmsAllowed()
    var resumed by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumed++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val facts by produceState<BackgroundCheckFacts?>(null, resumed) {
        while (true) {
            val read = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                BackgroundCheckFacts(com.privatevault.app.sync.SyncWindowStatus.nextCheckMs(context),
                    com.privatevault.app.sync.SyncWindowStatus.lastCheck(context),
                    com.privatevault.app.sync.SyncWindowStatus.automaticTimeOff(context),
                    // Windows are skipped on a network no paired device proved itself on: say so instead of a time.
                    runCatching { com.privatevault.app.sync.KnownSyncNetworkStore.windowRun(context,
                        com.privatevault.app.sync.SyncWindowScheduler.onLocalNetwork(context)) }
                        .getOrDefault(com.privatevault.app.sync.KnownSyncNetworks.WindowRun.RUN))
            }
            value = read
            // Again a moment after the next check starts, and at least once a minute.
            val untilNext = read.nextMs?.let { it - System.currentTimeMillis() + 2_000 } ?: 60_000L
            delay(untilNext.coerceIn(1_000L, 60_000L))
        }
    }
    val current = facts ?: return
    val text = com.privatevault.app.sync.SyncWindowStatusText
    fun time(ms: Long): String = android.text.format.DateUtils.formatDateTime(context, ms,
        android.text.format.DateUtils.FORMAT_SHOW_TIME)
    text.nextLine(current.nextMs?.let(::time), exact, current.network)?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    current.last?.let { last ->
        val now = System.currentTimeMillis()
        val at = if (text.sameDay(last.atMs, now, java.time.ZoneId.systemDefault())) time(last.atMs)
            else android.text.format.DateUtils.formatDateTime(context, last.atMs, android.text.format.DateUtils.FORMAT_SHOW_DATE or
                android.text.format.DateUtils.FORMAT_SHOW_TIME or android.text.format.DateUtils.FORMAT_ABBREV_MONTH)
        val names = text.reachedNames(last.reachedDeviceIds) { id -> memberships.firstOrNull { it.deviceId == id }?.displayName }
        Text(text.lastCheck(at, names), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (current.clockOff) {
        Text(text.CLOCK_WARNING, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = {
            runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_DATE_SETTINGS)) }
        }) { Text(text.CLOCK_ACTION) }
    }
}

/**
 * True while Android delivers Nuvori's alarms on time ("Alarms & reminders", [com.privatevault.app.sync.SyncWindowScheduler.exactAllowed]).
 * Checked again each time the screen resumes, so the prompt goes away once the user allowed it.
 */
@Composable
private fun rememberExactAlarmsAllowed(): Boolean {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(com.privatevault.app.sync.SyncWindowScheduler.exactAllowed(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = com.privatevault.app.sync.SyncWindowScheduler.exactAllowed(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return allowed
}
