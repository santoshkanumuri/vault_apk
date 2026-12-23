package com.privatevault.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.notes.RichNoteSource
import com.privatevault.app.notes.RichNotes

/** Asks before the photo viewer deletes: photos have no Undo and no Recently deleted. [owner] is the photo's item. */
@Composable
internal fun PhotoDeleteDialog(photoId: String, owner: VaultEntry?, enabled: Boolean, onDelete: () -> Unit, onCancel: () -> Unit) {
    // The same rule as VaultViewModel.deletePhoto, which takes a placed photo out of the note's text too.
    val inNoteText = remember(photoId, owner) {
        owner != null && owner.type == EntryType.NOTE &&
            RichNotes.load(owner).let { it.source == RichNoteSource.RICH && photoId in RichNotes.placedPhotoIds(it.document) }
    }
    AlertDialog(
        modifier = Modifier.imePadding().widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.photo_delete_title)) },
        text = { Text(stringResource(if (inNoteText) R.string.photo_delete_note_text else R.string.photo_delete_text)) },
        confirmButton = { DangerConfirmButton(stringResource(R.string.delete), onClick = onDelete, enabled = enabled) },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } })
}
