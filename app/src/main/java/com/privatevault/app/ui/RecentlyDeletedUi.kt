package com.privatevault.app

import androidx.compose.ui.res.stringResource
import com.privatevault.app.controls.TextButton
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.PasswordHistoryEntry
import com.privatevault.app.data.TrashedEntry

internal fun ago(at: Long, now: Long = System.currentTimeMillis()): String =
    // Android prints "0 minutes ago" for the first minute.
    if (now - at < DateUtils.MINUTE_IN_MILLIS) "just now"
    else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()

private fun EntryType.trashLabel(): String = when (this) {
    EntryType.PASSWORD -> "Login"
    EntryType.CARD -> "Card"
    EntryType.AUTHENTICATOR -> "Authenticator code"
    EntryType.NOTE -> "Note"
    EntryType.QUESTION -> "Security question"
    EntryType.AUTOFILL -> "Autofill details"
}

/**
 * A login's earlier passwords, newest first (up to 10). This phone keeps them when the password
 * changes here or on a paired device. They are not synced. Collapsed until tapped.
 */
@Composable
internal fun PreviousPasswords(viewModel: VaultViewModel, entryId: String, updatedAt: Long, copy: (String, String) -> Unit) {
    var list by remember(entryId) { mutableStateOf(emptyList<PasswordHistoryEntry>()) }
    var open by remember(entryId) { mutableStateOf(false) }
    var revealed by remember(entryId) { mutableStateOf(emptySet<Long>()) }
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(entryId, updatedAt) { list = viewModel.passwordHistory(entryId) }
    if (list.isEmpty()) return
    HairlineCard(Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp)
                .tappable(pressedScale = .99f) { open = !open }
                .semantics { contentDescription = "Previous passwords, ${list.size}. ${if (open) "Tap to hide" else "Tap to show"}" },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(NuvoriIcons.History, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.previous_passwords), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("${list.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(if (open) NuvoriIcons.ChevronUp else NuvoriIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            if (open) {
                list.forEach { old ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
                    val shown = old.id in revealed
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(R.string.replaced, (ago(old.replacedAt)).toString()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (shown) old.password else "••••••••", style = MaterialTheme.typography.bodyLarge,
                                fontFamily = if (shown) FontFamily.Monospace else null)
                        }
                        IconButton(onClick = { revealed = if (shown) revealed - old.id else revealed + old.id }, modifier = Modifier.size(48.dp)) {
                            Icon(if (shown) NuvoriIcons.EyeOff else NuvoriIcons.Eye, contentDescription = if (shown) "Hide previous password" else "Reveal previous password", modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { copy("Previous password", old.password) }, modifier = Modifier.size(48.dp)) {
                            Icon(NuvoriIcons.Copy, contentDescription = stringResource(R.string.copy_previous_password), modifier = Modifier.size(20.dp))
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.previous_passwords_note), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.clear)) }
                }
            }
        }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.clear_previous_passwords)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.forget_previous_passwords_message))
                // Clearing writes a new change; the earlier encrypted changes go when the history is compacted.
                Text(stringResource(R.string.previous_passwords_copies_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { confirmClear = false; viewModel.clearPasswordHistory(entryId) { list = emptyList() } }) { Text(stringResource(R.string.clear)) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } })
}

/**
 * Settings > Recently deleted: entries and passkeys deleted on this phone or on a paired device, kept
 * here for 30 days. A restore makes a new entry that syncs to the other devices; a passkey comes back
 * as the same passkey ([RecentlyDeletedPasskeys]).
 */
@Composable
internal fun RecentlyDeletedPage(viewModel: VaultViewModel) {
    val items by viewModel.trash.collectAsStateWithLifecycle()
    val passkeys by viewModel.passkeyTrash.collectAsStateWithLifecycle()
    var forget by remember { mutableStateOf<TrashedEntry?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.loadTrash() }
    val title = stringResource(R.string.recently_deleted)
    SettingsSection(title,
        description = LocalContext.current.resources.getQuantityString(R.plurals.pages_trash_kept_days, TrashedEntry.DAYS, TrashedEntry.DAYS),
        info = SettingsInfo(title, stringResource(R.string.passkey_trash_page_description, TrashedEntry.DAYS))) {
        // Empty: an icon and one line.
        if (items.isEmpty() && passkeys.isEmpty()) EmptyState(NuvoriIcons.Delete, stringResource(R.string.nothing_deleted_recently), null,
            Modifier.fillMaxWidth())
        items.forEachIndexed { index, item ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
            val now = System.currentTimeMillis()
            val days = ((item.expiresAt - now + 86_399_999L) / 86_400_000L).coerceAtLeast(0)
            val name = item.title.ifBlank { "Untitled" }
            TrashItemRow(name,
                "${item.type.trashLabel()} · deleted ${if (item.deletedElsewhere) "on another device " else ""}${ago(item.deletedAt, now)} · " +
                    if (days <= 1) "deleted for good tomorrow" else "$days days left",
                restoreLabel = stringResource(R.string.p2m_restore_item, name), deleteLabel = stringResource(R.string.p2m_delete_item, name),
                onRestore = { viewModel.restoreTrashed(item) }, onDelete = { forget = item })
        }
        RecentlyDeletedPasskeys(viewModel, passkeys, dividerFirst = items.isNotEmpty())
        if (items.isNotEmpty() || passkeys.isNotEmpty())
            SettingsDangerButton(stringResource(R.string.empty_recently_deleted_2), onClick = { confirmEmpty = true }, icon = NuvoriIcons.Delete)
    }
    forget?.let { item ->
        AlertDialog(onDismissRequest = { forget = null },
            title = { Text("Delete ${item.title.ifBlank { "this entry" }} for good?") },
            text = { Text(stringResource(R.string.this_phone_forgets_its_copy_you_can_t_un)) },
            confirmButton = { TextButton(onClick = { forget = null; viewModel.forgetTrashed(item) }) { Text(stringResource(R.string.delete_for_good), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { forget = null }) { Text(stringResource(R.string.cancel)) } })
    }
    if (confirmEmpty) AlertDialog(onDismissRequest = { confirmEmpty = false },
        title = { Text(stringResource(R.string.empty_recently_deleted)) },
        text = { Text(LocalContext.current.resources.getQuantityString(R.plurals.passkey_trash_empty_message,
            items.size + passkeys.size, items.size + passkeys.size)) },
        confirmButton = { TextButton(onClick = { confirmEmpty = false; viewModel.emptyTrash() }) { Text(stringResource(R.string.empty), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text(stringResource(R.string.cancel)) } })
}

/**
 * One item in Recently deleted: its name and what it is, then Restore and a red delete icon (which asks first, in the
 * caller's dialog). [restoreLabel] and [deleteLabel] name the item for screen readers.
 */
@Composable
internal fun TrashItemRow(title: String, detail: String, restoreLabel: String, deleteLabel: String, onRestore: () -> Unit,
    onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onRestore, modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = restoreLabel }) {
            Text(stringResource(R.string.restore))
        }
        IconButton(onClick = onDelete) {
            Icon(NuvoriIcons.Delete, contentDescription = deleteLabel, tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp))
        }
    }
}
