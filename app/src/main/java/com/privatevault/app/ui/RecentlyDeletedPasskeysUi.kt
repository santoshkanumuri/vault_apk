package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.TrashedPasskeySummary
import com.privatevault.app.sync.PasskeyTrashRules

/**
 * Recently deleted: the passkeys this phone kept ([TrashedPasskeySummary]: site, account and when, never a key), after
 * the entries. Restore saves the same passkey again, so it signs in to its website again and syncs back to the other
 * devices; Delete for good forgets this phone's copy.
 */
@Composable
internal fun RecentlyDeletedPasskeys(viewModel: VaultViewModel, items: List<TrashedPasskeySummary>, dividerFirst: Boolean) {
    var forget by remember { mutableStateOf<TrashedPasskeySummary?>(null) }
    val resources = LocalContext.current.resources
    items.forEachIndexed { index, item ->
        if (index > 0 || dividerFirst) HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
        val now = System.currentTimeMillis()
        val days = PasskeyTrashRules.daysLeft(item.deletedAt, now).toInt()
        val detail = listOfNotNull(
            stringResource(R.string.passkey_trash_kind),
            item.username.takeIf(String::isNotBlank),
            stringResource(if (item.deletedElsewhere) R.string.passkey_trash_deleted_elsewhere else R.string.passkey_trash_deleted,
                ago(item.deletedAt, now)),
            if (days <= 1) stringResource(R.string.passkey_trash_last_day)
            else resources.getQuantityString(R.plurals.passkey_trash_days_left, days, days),
        ).joinToString(" · ")
        val restoreLabel = stringResource(R.string.passkey_trash_restore_label, item.rpId)
        val forgetLabel = stringResource(R.string.passkey_trash_forget_label, item.rpId)
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.rpId, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.restoreTrashedPasskey(item) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = restoreLabel }) {
                    Text(stringResource(R.string.restore))
                }
                TextButton(onClick = { forget = item },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = forgetLabel }) {
                    Text(stringResource(R.string.delete_for_good), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    forget?.let { item ->
        AlertDialog(onDismissRequest = { forget = null },
            title = { Text(stringResource(R.string.passkey_trash_forget_title, item.rpId)) },
            text = { Text(stringResource(R.string.passkey_trash_forget_message, item.rpId, item.username)) },
            confirmButton = {
                TextButton(onClick = { forget = null; viewModel.forgetTrashedPasskey(item) }) {
                    Text(stringResource(R.string.delete_for_good), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { forget = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
