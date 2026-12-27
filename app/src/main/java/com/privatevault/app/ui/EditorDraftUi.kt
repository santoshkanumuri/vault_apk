package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.drafts.EditorDraftData
import com.privatevault.app.lock.LockState
import com.privatevault.app.lock.isCovered
import com.privatevault.app.notes.RichNoteEditorState
import com.privatevault.app.notes.TableItem
import com.privatevault.app.notes.TextItem
import kotlinx.coroutines.flow.drop

/**
 * In an item editor: typing in a rich note counts as activity, as typing in a field does, and the photos added so
 * far are counted for the restore offer (review AND-3). [EditorDrafts] holds the rest.
 */
@Composable
internal fun KeepDraftEffects(draft: EditorDraft, photos: PhotoDraftEditorState, note: RichNoteEditorState? = null) {
    val added = photos.photos
    DisposableEffect(draft, added) {
        draft.photos = added
        onDispose { if (draft.photos === added) draft.photos = null }
    }
    LaunchedEffect(draft, note) {
        if (note == null) return@LaunchedEffect
        snapshotFlow {
            note.items.map { item ->
                when (item) {
                    is TextItem -> item.segment.value.text
                    is TableItem -> item.rows.joinToString("\n") { row -> row.joinToString("\t") { it.text } }
                    else -> item.key
                }
            }
        }.drop(1).collect { draft.noteEdited() }
    }
}

/**
 * The editor draft's prompts in the open vault: "Restore unsaved changes?" once after an unlock that follows a lock
 * with unsaved changes, and a warning shortly before an inactivity lock while the editor holds unsaved work.
 * [leaveEditor] asks before an open editor is closed, for one that was opened and typed in before the offer came.
 */
@Composable
internal fun EditorDraftPrompts(viewModel: VaultViewModel, locks: LockDesk, leaveEditor: (() -> Unit) -> Unit) {
    val drafts = viewModel.editorDrafts
    val offer by drafts.offer
    val warning by drafts.lockWarning
    val reopenedAsNew = stringResource(R.string.keep_drafts_reopened_as_new)
    val lockedTitle = stringResource(R.string.lock_editor_title)
    val lock by viewModel.locks.view.collectAsStateWithLifecycle()
    offer?.let { kept ->
        // A locked item's draft: its name stays out of the question, and the lock code comes before its text.
        val guarded = drafts.offerGuarded && lock.state != LockState.OFF
        val restore = {
            // Going on with this draft is the answer to a button tapped on the home screen widget as well.
            com.privatevault.app.widget.WidgetRequest.clear()
            if (drafts.restore(viewModel.entries.value, viewModel.locks.opened.value)) viewModel.notify(reopenedAsNew, StatusKind.INFO)
        }
        RestoreDraftDialog(kept, guarded,
            restore = {
                val open: () -> Unit = {
                    val item = kept.entryId?.takeIf { id -> viewModel.entries.value.any { it.entry.id == id && it.entry.isCovered } }
                    when {
                        item != null -> locks.open(item, lockedTitle, opened = restore)
                        guarded -> locks.openDraft(lockedTitle, opened = restore)
                        else -> restore()
                    }
                }
                if (drafts.openHasUnsavedWork) leaveEditor(open) else open()
            },
            discard = drafts::forgetSaved)
    }
    LockingSoonBanner(warning, keepEditing = viewModel::touchFromUser)
}

@Composable
private fun RestoreDraftDialog(kept: EditorDraftData, locked: Boolean, restore: () -> Unit, discard: () -> Unit) {
    val name = kept.fields["title"]?.trim().orEmpty()
    val message = when {
        locked -> stringResource(R.string.lock_draft_text)
        name.isEmpty() -> stringResource(R.string.sc_draft_unnamed)
        kept.entryId != null -> stringResource(R.string.sc_draft_saved_item, name)
        else -> stringResource(R.string.sc_draft_new_item, name)
    }
    // A choice is needed: back and a tap outside don't discard what was typed by accident.
    AlertDialog(onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false,
            securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(R.string.keep_drafts_restore_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message)
                if (kept.photos > 0) Text(stringResource(R.string.keep_drafts_restore_photos))
            }
        },
        confirmButton = { Button(onClick = restore) { Text(stringResource(R.string.keep_drafts_restore)) } },
        dismissButton = { DangerTextButton(stringResource(R.string.discard), onClick = discard) })
}

/**
 * Over the editor, clear of the keyboard: the vault is about to lock after inactivity. The live region stays in place
 * while the warning comes and goes, so TalkBack reads it out when it appears, as it does for a snackbar.
 */
@Composable
private fun LockingSoonBanner(visible: Boolean, keepEditing: () -> Unit) {
    val colors = statusColors(StatusKind.WARNING)
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.TopCenter) {
        Box(Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) {
            if (visible) Snackbar(
                modifier = Modifier.widthIn(max = 560.dp),
                containerColor = colors.container,
                contentColor = colors.content,
                shape = NuvoriShapes.Card,
                action = {
                    // Also for TalkBack, whose double tap is not a touch the timer sees.
                    TextButton(onClick = keepEditing) {
                        Text(stringResource(R.string.keep_editing), color = colors.accent, fontWeight = FontWeight.SemiBold)
                    }
                },
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusIcon(StatusKind.WARNING, colors.accent)
                    Text(stringResource(R.string.keep_drafts_locking_soon), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
