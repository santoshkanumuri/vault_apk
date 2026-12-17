@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.privatevault.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.InetAddresses
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
                    Text(stringResource(R.string.if_discovery_cannot_find_this_device_ent),
                        style = MaterialTheme.typography.bodySmall)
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
                Text(stringResource(R.string.lost_phone_silent_manager_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (markedLost) Text(stringResource(R.string.lost_phone_marked_next),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    joiningExisting: Boolean = false) {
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
    val intervalLabel = when (interval) {
        30_000L -> "30 seconds"
        60_000L -> "1 minute"
        300_000L -> "5 minutes"
        else -> "15 minutes"
    }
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
    val addDeviceCard: @Composable () -> Unit = {
        SettingsSection(stringResource(R.string.add_a_device)) {
            // Security review L-12: a warning only; pairing still works on a rooted phone.
            integrityWarning?.let { StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.check_this_phone), message = it) }
            if (devices.isEmpty() && (state.stage == "idle" || state.stage == "failed")) {
                Text(if (joiningExisting) "Scan the QR code from the device that manages your vault."
                    else "Connect another Android device or a Windows PC to sync over Wi-Fi.",
                    style = MaterialTheme.typography.bodyMedium)
                PairingStep(1, stringResource(R.string.create_a_qr_on_the_managing_device), stringResource(R.string.open_devices_sync_there_and_tap_create_q))
                PairingStep(2, stringResource(R.string.scan_it_here), stringResource(R.string.on_the_empty_device_tap_scan_qr_and_poin))
                PairingStep(3, stringResource(R.string.compare_the_codes), stringResource(R.string.confirm_the_same_code_appears_on_both_de))
                Text(stringResource(R.string.keep_both_devices_unlocked_during_setup),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (state.message.isNotBlank()) StatusBanner(kind = when (state.stage) {
                "failed" -> StatusKind.ERROR
                "paired", "enrolled_pending" -> StatusKind.SUCCESS
                "connecting", "transferring" -> StatusKind.PROGRESS
                else -> StatusKind.INFO
            }, message = state.message)
            if (state.stage == "failed" && state.hotspotHint) PairingHotspotHint()
            when (state.stage) {
                "offering" -> {
                    Text(stringResource(R.string.t_1_scan_this_qr_on_the_new_device), style = MaterialTheme.typography.titleSmall)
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
                        Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f))
                    val phoneAddress = remember(state.invitation) {
                        PairingInvitation.decode(state.invitation).address
                    }
                    Text(stringResource(R.string.phone_wi_fi_address, phoneAddress.toString()), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.on_another_android_phone_start_with_an_e),
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingsSecondaryButton(stringResource(R.string.copy_link), onClick = { copyLink(state.invitation) },
                            modifier = Modifier.weight(1f), icon = NuvoriIcons.Copy, fill = false)
                        SettingsSecondaryButton(stringResource(R.string.cancel), onClick = viewModel::cancelDevicePairing,
                            modifier = Modifier.weight(1f), fill = false)
                    }
                }
                "confirm" -> {
                    Text(stringResource(R.string.t_2_compare_the_code_on_both_devices), style = MaterialTheme.typography.titleSmall)
                    Text(state.confirmation, style = MaterialTheme.typography.headlineLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingsPrimaryButton(stringResource(R.string.codes_match), onClick = viewModel::approveDevicePairing,
                            modifier = Modifier.weight(1f), icon = NuvoriIcons.Check, fill = false)
                        SettingsSecondaryButton(stringResource(R.string.cancel), onClick = viewModel::cancelDevicePairing,
                            modifier = Modifier.weight(1f), fill = false)
                    }
                }
                "connecting", "transferring" -> {
                    Text(if (state.stage == "connecting") "Connecting to the new device"
                        else "3. Copying the vault", style = MaterialTheme.typography.titleSmall)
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
                    if (devices.isNotEmpty() && !canHostPairing) Text(
                        "To add a device, start pairing from ${devices.firstOrNull { it.deviceId == managerDeviceId }?.displayName ?: "the managing device"}.",
                        style = MaterialTheme.typography.bodyMedium)
                    if (!canHostPairing && devices.isEmpty())
                        Text(stringResource(R.string.start_a_new_pairing_invitation_from_the),
                            style = MaterialTheme.typography.bodySmall)
                    val canCreate = canHostPairing && !joiningExisting
                    // After "Mark as lost", this device can also join the new group.
                    val canScan = devices.isEmpty() || lostManager != null
                    if (canCreate || canScan) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canCreate) SettingsPrimaryButton(
                            if (activeDeviceCount < MAX_ACTIVE_SYNC_DEVICES) "Create QR" else "Reconnect",
                            onClick = { reverseLink = null; passwordError = null; verifyPairing = true },
                            modifier = Modifier.weight(1f), icon = Icons.Outlined.QrCode, fill = false)
                        if (canScan) SettingsSecondaryButton(stringResource(R.string.scan_qr), onClick = {
                            scanWindowsQr = false
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                PackageManager.PERMISSION_GRANTED) scanner = true
                            else cameraPermission.launch(Manifest.permission.CAMERA)
                        }, modifier = Modifier.weight(1f), icon = NuvoriIcons.Scan, fill = false)
                    }
                    if (canCreate) SettingsSecondaryButton(stringResource(R.string.scan_windows_qr_if_the_pc_cannot_reach_t), onClick = {
                        scanWindowsQr = true
                        scanError = null
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                            PackageManager.PERMISSION_GRANTED) scanner = true
                        else cameraPermission.launch(Manifest.permission.CAMERA)
                    }, icon = NuvoriIcons.Scan)
                    scanError?.let { StatusBanner(StatusKind.ERROR, it) }
                    if (devices.isEmpty()) {
                        if (permissionDenied) Text(stringResource(R.string.camera_access_was_denied_paste_the_setup),
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { showLink = !showLink }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (showLink) "Hide setup link" else "Use setup link instead")
                        }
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
    }

    val isManager = localDevice != null && localDevice?.deviceId == managerDeviceId
    val managerName = (memberships + listOfNotNull(localDevice)).firstOrNull { it.deviceId == managerDeviceId }?.displayName
        ?: "the managing device"
    // The managing device's own name, null when unknown or blank (SyncScheduleRows says "your managing device").
    val managerDisplayName = (memberships + listOfNotNull(localDevice)).firstOrNull { it.deviceId == managerDeviceId }
        ?.displayName?.takeIf { it.isNotBlank() }
    val membershipNotice = rememberMembershipNotice(viewModel)

    // A persistent removed/left notice comes before everything else.
    membershipNotice?.let { MembershipNoticeBanner(it, onDismiss = { dismissMembershipNotice(viewModel, it, context) }) }
    MasterPasswordSwitchBanner(viewModel)
    RestoreReconnectNotice(devices.size)

    // Not paired yet: pairing is the only thing to do, so it comes first.
    if (devices.isEmpty()) addDeviceCard()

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
            message = stringResource(R.string.lost_phone_cleanup_manager, managerName),
            actionLabel = stringResource(R.string.lost_phone_mark_silent_manager, managerName), onAction = { markLost = true })
    }
    // A removal changed the sync keys, and this device's package has not arrived yet (epoch-keys-v1).
    if (viewModel.waitingForSyncKeys()) StatusBanner(kind = StatusKind.INFO,
        message = "Waiting for new sync keys from $managerName. Changes made here stay on this device until they arrive. " +
            "Open Nuvori on $managerName, or put both devices on the same Wi-Fi.")
    if (rejected > 0) StatusBanner(kind = StatusKind.ERROR, title = stringResource(R.string.changes_need_attention),
        message = "$rejected incoming ${if (rejected == 1) "change" else "changes"} could not be applied. Update both devices, then retry.",
        actionLabel = stringResource(R.string.retry_changes), onAction = { viewModel.retryRejectedSyncChanges() })
    ConflictInbox(conflicts) { reviewConflictId = it }

    // 3. Devices in this vault.
    if (devices.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SettingsHeading(stringResource(R.string.devices_in_this_vault), Modifier.weight(1f))
                Text(stringResource(R.string.of, activeDeviceCount.toString(), MAX_ACTIVE_SYNC_DEVICES.toString()), style = MaterialTheme.typography.labelMedium)
            }
            Text(stringResource(R.string.up_to_6_mobile_devices_and_2_windows_pcs, managerName.toString()),
                style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { showAdvanced = !showAdvanced }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (showAdvanced) "Hide connection details" else "Show connection details")
            }
            if (showAdvanced) {
                Text("$nearbyCount nearby Nuvori service${if (nearbyCount == 1) "" else "s"} found on Wi-Fi. Nearby does not mean paired.",
                    style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.counts_describe_known_changes_at_the_las),
                    style = MaterialTheme.typography.bodySmall)
            }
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
            if (removedDevices.isNotEmpty()) HairlineCard(Modifier.fillMaxWidth()) {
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
    }

    // 4. Automatic sync. The Google Play build has none (LanSyncService.autoSyncAvailable): it says when Wi-Fi sync runs.
    if (devices.isNotEmpty() && !LanSyncService.autoSyncAvailable) SettingsSection("Wi-Fi sync",
        description = "Nuvori checks your paired devices on Wi-Fi when you open it, save a change or tap Sync now, " +
            "and in the background, at times your devices agree on. A Windows PC joins only while Nuvori is unlocked " +
            "on it. Google Drive sync below also keeps devices in sync when they aren't on the same Wi-Fi.") {
        // Sync windows (SyncWindowScheduler): a short background check at times every device in the group works out alike.
        var windowsOn by remember { mutableStateOf(com.privatevault.app.sync.SyncWindowScheduler.enabled(context)) }
        SettingsSwitchRow("Sync on Wi-Fi in the background", windowsOn, { on ->
            windowsOn = on
            com.privatevault.app.sync.SyncWindowScheduler.setEnabled(context, on)
            viewModel.notify(if (on) "Nuvori checks your devices on Wi-Fi in the background"
                else "Nuvori checks your devices on Wi-Fi only while it's open", StatusKind.SUCCESS)
        }, description = if (windowsOn) "On. Background checks run on Wi-Fi where your devices have synced before, " +
            "even while your phone is locked. On a new Wi-Fi, open Nuvori or tap Sync now there once. If no device " +
            "answers for a while, it checks once an hour until you open Nuvori."
            else "Off. Nuvori checks your devices on Wi-Fi only when you open it, save a change or tap Sync now.")
        if (windowsOn) BackgroundCheckStatus(memberships)
        // Every 15 minutes, 30 minutes or an hour, one setting for the vault that the managing device chooses (also
        // while its own background checks are off: the other phones follow it).
        if (windowsOn || isManager) SyncScheduleRows(viewModel, isManager, "Phones check in the background every",
            managerDisplayName, ownChecksOff = !windowsOn)
        val exactAlarmPage = com.privatevault.app.sync.SyncWindowScheduler.exactAlarmSettings(context)
        val exactAllowed = rememberExactAlarmsAllowed()
        if (windowsOn && exactAlarmPage != null && !exactAllowed) StatusBanner(kind = StatusKind.WARNING,
            message = "Background checks may start late and miss your other devices. Turn on Alarms & reminders for Nuvori.",
            actionLabel = "Open Alarms & reminders", onAction = { runCatching { context.startActivity(exactAlarmPage) } })
        var syncOnOpen by remember { mutableStateOf(SyncOnOpen.enabled(context)) }
        SettingsSwitchRow(stringResource(R.string.sync_when_nuvori_opens), syncOnOpen, { on ->
            syncOnOpen = on
            SyncOnOpen.setEnabled(context, on)
            viewModel.notify(if (on) "Nuvori syncs each time you open it" else "Opening Nuvori no longer starts a sync",
                StatusKind.SUCCESS)
        }, description = if (syncOnOpen) "On. Opening Nuvori checks nearby devices and Google Drive."
            else "Off. Opening Nuvori doesn't start a check. Saving a change or tapping Sync now still checks.")
        viewModel.deviceSyncQueueStatus()?.let { StatusBanner(kind = StatusKind.ERROR, message = it) }
    }
    if (devices.isNotEmpty() && LanSyncService.autoSyncAvailable) SettingsSection(stringResource(R.string.automatic_sync),
        description = stringResource(R.string.nuvori_checks_your_paired_devices_while)) {
        SettingsSwitchRow(stringResource(R.string.automatic_sync), autoOn, setAutomatic,
            description = if (autoOn) "On. Checks every $intervalLabel."
                // H3: what still happens while paused, and what keeps changes moving.
                else "Paused. Saving a change or tapping Sync now still checks once. Keep it on for one device, or use Google Drive, so changes always reach your other devices.")
        var syncOnOpen by remember { mutableStateOf(SyncOnOpen.enabled(context)) }
        SettingsSwitchRow(stringResource(R.string.sync_when_nuvori_opens), syncOnOpen, { on ->
            syncOnOpen = on
            SyncOnOpen.setEnabled(context, on)
            viewModel.notify(if (on) "Nuvori syncs each time you open it" else "Opening Nuvori no longer starts a sync",
                StatusKind.SUCCESS)
        }, description = if (syncOnOpen) "On. Opening Nuvori checks nearby devices and Google Drive, also while automatic sync is paused."
            else "Off. Opening Nuvori doesn't start a check.")
        // Phones without Auto sync (the Google Play build) check at shared times; the managing device sets how often.
        if (isManager) SyncScheduleRows(viewModel, isManager = true,
            title = "Phones from Google Play check in the background every", managerName = managerDisplayName)
        Text(stringResource(R.string.check_every), style = MaterialTheme.typography.labelLarge)
        LanSyncService.SYNC_INTERVALS.toList().chunked(2).forEach { options ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    val label = when (option) {
                        30_000L -> "30 s"
                        60_000L -> "1 min"
                        300_000L -> "5 min"
                        else -> "15 min"
                    }
                    FilterChip(selected = interval == option, onClick = {
                        interval = option
                        viewModel.setDeviceSyncInterval(option)
                    }, label = { Text(label) }, modifier = Modifier.weight(1f),
                        leadingIcon = if (interval == option) {
                            { Icon(NuvoriIcons.Check, contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                        } else null)
                }
            }
        }
        SettingsSecondaryButton(stringResource(R.string.add_auto_sync_tile), onClick = { requestAutoSyncTile(context) },
            icon = Icons.Outlined.AppShortcut)
        // Android needs a notification while Auto sync runs. On Android 13+ the user can hide it: the service keeps
        // running, Android lists Nuvori under Active apps in Quick Settings, and the tile shows On or Paused.
        if (autoOn && !notificationDenied && android.os.Build.VERSION.SDK_INT >= 33) {
            Text("Android shows a notification while Auto sync is on. To hide it, turn off the Auto sync notification. " +
                "Sync keeps running, and the Auto sync tile still shows On or Paused.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SettingsSecondaryButton(stringResource(R.string.hide_auto_sync_notification), onClick = {
                LanSyncService.createChannel(context)
                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, LanSyncService.CHANNEL_ID)) }
            }, icon = Icons.Outlined.NotificationsOff)
        }
        if (notificationDenied) StatusBanner(kind = StatusKind.WARNING,
            message = stringResource(R.string.allow_notifications_to_keep_automatic_sy),
            actionLabel = stringResource(R.string.allow_notifications),
            onAction = { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) })
        viewModel.deviceSyncQueueStatus()?.let { StatusBanner(kind = StatusKind.ERROR, message = it) }
    }

    // 4b. Optional sync through the user's own Google Drive, for devices that are apart.
    if (devices.isNotEmpty()) CloudSyncCard(viewModel)

    // 5. Add a device (after the devices people already have).
    if (devices.isNotEmpty()) addDeviceCard()

    ReplacePhoneSection(viewModel)

    // 6. Managing role: a three-step handoff that every device can follow.
    val transfer = authorityTransfer
    if (devices.isNotEmpty() && (isManager || transfer != null)) SettingsSection(stringResource(R.string.managing_role),
        description = stringResource(R.string.the_managing_device_adds_and_removes_dev)) {
        val me = localDevice?.deviceId
        val targetName = (devices + listOfNotNull(localDevice)).firstOrNull { it.deviceId == transfer?.targetDeviceId }?.displayName
            ?: "the other device"
        TransferStepper(when {
            transfer == null -> TransferStep.OFFER
            !transfer.accepted -> TransferStep.ACCEPT
            else -> TransferStep.COMPLETE
        })
        when {
            transfer == null -> {
                Text(stringResource(R.string.choose_the_device_that_should_take_over),
                    style = MaterialTheme.typography.bodyMedium)
                if (roleCandidates.size < devices.size) Text(stringResource(R.string.only_an_android_phone_or_tablet_can_mana),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                roleCandidates.forEach { device ->
                    SettingsSecondaryButton(stringResource(R.string.offer_to, device.displayName.toString()), icon = devicePlatformIcon(device),
                        onClick = { transferTargetId = device.deviceId })
                }
            }
            isManager -> {
                if (transfer.accepted) StatusBanner(kind = StatusKind.SUCCESS, title = stringResource(R.string.complete_transfer),
                    message = stringResource(R.string.accepted_sync_both_devices_then_complete, targetName.toString()))
                else StatusBanner(kind = StatusKind.PROGRESS, title = stringResource(R.string.waiting_for_to_accept, targetName.toString()),
                    message = stringResource(R.string.open_devices_sync_on_and_accept_keep_bot, targetName.toString()))
                if (transfer.accepted) SettingsPrimaryButton(stringResource(R.string.complete_transfer),
                    onClick = viewModel::completeAuthorityTransfer, icon = NuvoriIcons.Check)
                SettingsSecondaryButton(stringResource(R.string.cancel_transfer), onClick = viewModel::cancelAuthorityTransfer,
                    icon = NuvoriIcons.Close)
            }
            transfer.targetDeviceId == me -> {
                if (transfer.accepted) StatusBanner(kind = StatusKind.PROGRESS, title = stringResource(R.string.accepted),
                    message = stringResource(R.string.waiting_for_to_complete_the_handoff, managerName.toString()))
                else StatusBanner(kind = StatusKind.INFO, title = stringResource(R.string.accept_managing_role),
                    message = stringResource(R.string.offered_this_device_the_managing_role_bo, managerName.toString()))
                if (!transfer.accepted) SettingsPrimaryButton(stringResource(R.string.accept_managing_role_2),
                    onClick = { acceptTransfer = true }, icon = NuvoriIcons.Check)
                // TODO(sync): the membership chain only lets the managing device sign CANCEL_TRANSFER.
                // A recipient-side decline needs a new signed action or a cancel request to the manager.
                Text("To decline or cancel, use Cancel transfer on $managerName.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> StatusBanner(kind = StatusKind.INFO,
                title = if (transfer.accepted) "Handoff in progress" else "Managing role offered",
                message = if (transfer.accepted) "$targetName accepted. $managerName completes the handoff."
                    else "$managerName offered the managing role to $targetName. Waiting for it to accept.")
        }
    }

    // 7. Membership: leave the group, or for the managing device, why it cannot yet.
    if (devices.isNotEmpty()) Card(Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.leave_the_group), modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            if (isManager) {
                Text(stringResource(R.string.this_device_manages_the_group_so_it_can),
                    style = MaterialTheme.typography.bodyMedium)
                SettingsDangerButton(stringResource(R.string.remove_this_device_from_the_group), onClick = {}, enabled = false,
                    icon = Icons.Outlined.LinkOff)
                if (transfer == null) SettingsSecondaryButton(stringResource(R.string.transfer_managing_role), onClick = {
                    if (roleCandidates.size == 1) transferTargetId = roleCandidates.first().deviceId
                    else if (roleCandidates.isEmpty()) viewModel.notify("Only an Android phone or tablet can manage the group. Pair one first.", StatusKind.INFO)
                    else viewModel.notify("Choose a device under Managing role.", StatusKind.INFO)
                }, icon = NuvoriIcons.Shield)
                TextButton(onClick = { leaveGroup = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.start_a_separate_group_on_this_device_in), color = MaterialTheme.colorScheme.error)
                }
            } else {
                Text(stringResource(R.string.this_device_keeps_its_vault_copy_and_sto, managerName.toString()),
                    style = MaterialTheme.typography.bodyMedium)
                SettingsDangerButton(stringResource(R.string.remove_this_device_from_the_group), onClick = { leaveGroup = true },
                    icon = Icons.Outlined.LinkOff)
                // A lost managing device: freeze the old group here, then start a new one or join one.
                if (lostManager == null) {
                    Text(stringResource(R.string.lost_mark_it_as_lost_this_device_then_st, managerName.toString()),
                        style = MaterialTheme.typography.bodySmall)
                    SettingsSecondaryButton(stringResource(R.string.mark_as_lost_2, managerName.toString()), onClick = { markLost = true },
                        icon = NuvoriIcons.Shield)
                } else {
                    StatusBanner(StatusKind.WARNING, title = stringResource(R.string.is_marked_as_lost, managerName.toString()),
                        message = stringResource(R.string.this_device_no_longer_takes_changes_from))
                    SettingsPrimaryButton(stringResource(R.string.make_this_the_managing_device), onClick = { startNewGroup = true },
                        icon = NuvoriIcons.Shield)
                    TextButton(onClick = viewModel::undoSyncManagerLost, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.is_back, managerName.toString()))
                    }
                }
            }
        }
    }

    conflicts.firstOrNull { it.id == reviewConflictId }?.let { conflict ->
        ConflictReviewSheet(conflict, onDismiss = { reviewConflictId = null },
            onChoose = { useIncoming ->
                viewModel.resolveSyncConflict(conflict.id, useIncoming, conflict.currentVersion)
                reviewConflictId = null
            },
            onCombine = {
                viewModel.resolveSyncConflict(conflict.id, useIncoming = false, conflict.currentVersion, combineNotes = true)
                reviewConflictId = null
            })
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
                    TextButton(onClick = { changeJoinPassword = true; oldJoinPassword = joinPassword; joinPassword = "" }) {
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
                TextButton(onClick = {
                    removeDeviceId = null
                    viewModel.notify("Removing $name…", StatusKind.PROGRESS)
                    viewModel.removeSyncDevice(deviceId)
                }) { Text(if (outdated.isNullOrEmpty()) "Remove" else "Remove anyway", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removeDeviceId = null }) { Text(stringResource(R.string.cancel)) } })
    }
    if (markLost) AlertDialog(onDismissRequest = { markLost = false },
        title = { Text(stringResource(R.string.mark_as_lost_3, managerName.toString())) },
        text = { Text(stringResource(R.string.this_device_stops_taking_changes_from_yo, managerName.toString())) },
        confirmButton = { TextButton(onClick = { markLost = false; viewModel.markSyncManagerLost() }) {
            Text(stringResource(R.string.mark_as_lost), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { markLost = false }) { Text(stringResource(R.string.cancel)) } })
    if (startNewGroup) AlertDialog(onDismissRequest = { startNewGroup = false },
        title = { Text(stringResource(R.string.start_a_new_group_here)) },
        text = { Text(stringResource(R.string.this_device_keeps_its_items_and_manages, managerName.toString())) },
        confirmButton = { TextButton(onClick = { startNewGroup = false; viewModel.startGroupAfterLostManager() }) {
            Text(stringResource(R.string.start_new_group)) } },
        dismissButton = { TextButton(onClick = { startNewGroup = false }) { Text(stringResource(R.string.cancel)) } })
    if (leaveGroup) {
        // "Leave and empty this phone" (as Windows "Start with an empty vault"): ready to join another group.
        var emptyOnLeave by remember { mutableStateOf(false) }
        val canEmpty = remember { viewModel.changesHeldElsewhere() }
        AlertDialog(onDismissRequest = { leaveGroup = false },
        title = { Text(if (isManager) "Start a separate group?" else "Remove this device from the group?") },
        text = { if (isManager) Text(
            stringResource(R.string.this_device_keeps_its_vault_and_starts_a))
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.this_device_stops_syncing_with_the_group, managerName.toString()))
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
        confirmButton = { TextButton(onClick = {
            leaveGroup = false
            MembershipNoticeStore.leaveRequestedAt = System.currentTimeMillis()
            // For a member this also queues the signed leave request for the managing device.
            viewModel.leaveSyncGroup(emptyItems = !isManager && emptyOnLeave)
        }) { Text(if (isManager) "Start separate group" else if (emptyOnLeave) "Leave and empty" else "Leave group",
            color = MaterialTheme.colorScheme.error) } },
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

@Composable
private fun CloudPoint(title: String, detail: String) {
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(NuvoriIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp).size(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/**
 * Sync through the user's own Google Drive, for devices that are not on the same Wi-Fi. Same
 * wording as the Windows Sync page card. Shown only while this device is in a sync group.
 */
@Composable
internal fun CloudSyncCard(viewModel: VaultViewModel) {
    val status by viewModel.cloudSyncStatus.collectAsStateWithLifecycle()
    val checkInterval by com.privatevault.app.sync.CloudSyncRunner.checkInterval.collectAsStateWithLifecycle()
    // One Google account for the whole group (drive-account spec 5): kept current while this card shows.
    val driveView by viewModel.driveAccount.collectAsStateWithLifecycle()
    DriveAccountUpdates(viewModel, status)
    val differs = driveView?.state == com.privatevault.app.sync.DriveAccountState.DIFFERS
    val offered = driveView.offeredEmail()
    var moveTo by remember { mutableStateOf<com.privatevault.app.sync.DrivePick.Confirm?>(null) }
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
            is com.privatevault.app.sync.DrivePick.Confirm -> { moveTo = pick }
            is com.privatevault.app.sync.DrivePick.Connect -> connectWith(pick.email)
            else -> {}
        }
    }, onFailed = { viewModel.notify(context.getString(R.string.drive_account_picker_failed), StatusKind.ERROR) })
    val (chipKind, chipLabel) = when (com.privatevault.app.sync.DriveAccountRules.chip(status.syncing, differs,
            status.needsSignIn, status.lastError != null)) {
        com.privatevault.app.sync.DriveAccountChip.SYNCING -> StatusKind.PROGRESS to "Syncing"
        com.privatevault.app.sync.DriveAccountChip.DIFFERENT -> StatusKind.WARNING to stringResource(R.string.drive_account_chip_different)
        com.privatevault.app.sync.DriveAccountChip.SIGN_IN -> StatusKind.WARNING to "Sign in again"
        com.privatevault.app.sync.DriveAccountChip.ATTENTION -> StatusKind.WARNING to "Needs attention"
        com.privatevault.app.sync.DriveAccountChip.ON -> StatusKind.SUCCESS to "On"
    }
    HairlineCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsIconBadge(NuvoriIcons.Cloud)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (status.connected) "Google Drive" else "Sync when your devices are apart",
                        modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                    Text(if (status.connected) status.account
                        else offered?.let { stringResource(R.string.drive_account_offer_subtitle, it) }
                            ?: "Optional. Uses your own Google Drive, not a Nuvori server.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (status.connected) StatusChip(chipKind, chipLabel)
            }
            if (!status.connected) {
                driveView?.let { DrivePeersDifferBanner(it) }
                CloudPoint(stringResource(R.string.works_anywhere), stringResource(R.string.your_devices_sync_through_your_drive_whe))
                CloudPoint(stringResource(R.string.google_can_t_read_it), stringResource(R.string.every_change_is_encrypted_on_this_device))
                CloudPoint(stringResource(R.string.only_a_hidden_nuvori_folder), stringResource(R.string.nuvori_can_t_see_or_change_your_other_dr))
                CloudPoint(stringResource(R.string.one_account_for_all_devices),
                    offered?.let { stringResource(R.string.drive_account_offer_point, it) }
                        ?: stringResource(R.string.use_the_same_google_account_on_every_dev))
                SettingsPrimaryButton(if (waiting) "Waiting for Google…"
                    else offered?.let { stringResource(R.string.drive_account_connect, it) } ?: "Connect Google Drive",
                    onClick = connect, icon = NuvoriIcons.Cloud, enabled = !waiting)
                if (com.privatevault.app.sync.DriveAccountRules.offersOtherAccount(driveView))
                    SettingsSecondaryButton(stringResource(R.string.drive_account_use_another), onClick = pickAccount,
                        icon = NuvoriIcons.LogIn, enabled = !waiting)
            } else {
                // This device on another account than the group's: switching also answers a needed sign-in.
                driveView?.takeIf { differs }?.let { DriveDiffersBanner(it, waiting, onSwitch = connect) }
                if (status.needsSignIn) { if (!differs) StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.google_needs_you_to_sign_in_again),
                    message = stringResource(R.string.access_was_removed_or_expired_nothing_is),
                    actionLabel = if (waiting) null else "Sign in again", onAction = connect) }
                else status.lastError?.let { StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.last_drive_sync_didn_t_finish), message = it) }
                driveView?.let { DrivePeersDifferBanner(it) }
                Text("Last Drive sync: ${if (status.lastSyncAt > 0) relativeTime(status.lastSyncAt, now) else "not yet"}",
                    style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.check_google_drive_every), style = MaterialTheme.typography.labelLarge)
                com.privatevault.app.sync.CloudSyncRunner.CHECK_INTERVALS.chunked(2).forEach { options ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEach { option ->
                            val label = when (option) {
                                15_000L -> "15 s"
                                60_000L -> "1 min"
                                300_000L -> "5 min"
                                else -> "Sync now only"
                            }
                            FilterChip(selected = checkInterval == option,
                                onClick = { if (checkInterval != option) viewModel.setCloudCheckInterval(option) },
                                label = { Text(label) }, modifier = Modifier.weight(1f),
                                leadingIcon = if (checkInterval == option) {
                                    { Icon(NuvoriIcons.Check, contentDescription = null,
                                        modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                                } else null)
                        }
                    }
                }
                Text(if (checkInterval == 0L) "Checks when you open or unlock Nuvori and when you tap Sync now. This phone's own changes still upload right away."
                    else "While Nuvori is open, and about every 15 minutes in the background. Shorter means other devices' changes arrive sooner. This phone's own changes upload right away.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.your_drive_stores_encrypted_changes_only),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (com.privatevault.app.sync.DriveAccountRules.offersOtherAccount(driveView))
                    SettingsSecondaryButton(stringResource(R.string.drive_account_use_another), onClick = pickAccount,
                        icon = NuvoriIcons.LogIn, enabled = !waiting)
                SettingsSecondaryButton(stringResource(R.string.disconnect), onClick = { confirmDisconnect = true }, icon = NuvoriIcons.LogOut)
            }
        }
    }
    moveTo?.let { move ->
        DriveMoveConfirm(move.from, move.to, onMove = { moveTo = null; connectWith(move.to) }, onDismiss = { moveTo = null })
    }
    if (confirmDisconnect) AlertDialog(onDismissRequest = { confirmDisconnect = false },
        title = { Text(stringResource(R.string.disconnect_google_drive_on_this_device)) },
        text = { Text(stringResource(R.string.this_device_stops_syncing_through_google)) },
        confirmButton = { TextButton(onClick = {
            confirmDisconnect = false
            viewModel.disconnectGoogleDrive()
        }) { Text(stringResource(R.string.disconnect)) } },
        dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(R.string.cancel)) } })
}

/**
 * How often phones without Auto sync check in the background ([VaultViewModel.syncSchedule]), one setting for the
 * vault. The managing device chooses it, once every other device has a Nuvori version that follows it; the other
 * devices show it, with the managing device's name ([managerName], null when unknown). [ownChecksOff]: this phone's
 * own background checks are off, which the managing device is told under its choice.
 */
@Composable
private fun SyncScheduleRows(viewModel: VaultViewModel, isManager: Boolean, title: String, managerName: String?,
    ownChecksOff: Boolean = false) {
    val schedule by viewModel.syncSchedule.collectAsStateWithLifecycle()
    val current = schedule ?: return
    val choices = listOf(1 to "15 min", 2 to "30 min", 4 to "1 hour")
    if (!isManager) {
        val every = if (current.every >= 4) "Every hour"
            else "Every ${com.privatevault.app.sync.SyncScheduleRules.minutes(current.every)} minutes"
        val setBy = managerName?.let { "Set by $it, your managing device." } ?: "Set by your managing device."
        Text(title, style = MaterialTheme.typography.labelLarge)
        Text("$every. $setBy", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val waiting = current.waitingOn
    Text(title, style = MaterialTheme.typography.labelLarge)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { (option, label) ->
            val selected = current.every == option
            FilterChip(selected = selected, enabled = waiting.isEmpty(),
                onClick = { viewModel.setSyncSchedule(option) }, label = { Text(label) },
                leadingIcon = if (selected) {
                    { Icon(NuvoriIcons.Check, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
                } else null)
        }
    }
    Text(when {
        waiting.isNotEmpty() -> "To change this, first update Nuvori on ${waiting.joinToString()}."
        ownChecksOff -> "Applies to every phone in this vault. Windows PCs check every 15 minutes. " +
            "This phone's own background checks are off."
        else -> "Applies to every phone in this vault. Windows PCs check every 15 minutes."
    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
