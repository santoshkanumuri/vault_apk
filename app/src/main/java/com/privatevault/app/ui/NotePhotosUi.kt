package com.privatevault.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.VaultPhoto
import com.privatevault.app.notes.NotePhotoMissing
import com.privatevault.app.security.decodePhoto

/*
 * Photos placed in a note's text (nuvori-build spec note-photo-block.md, section 3): the picture at the
 * note's width, never cropped, in a 12dp card; tap opens the usual photo viewer. Only the note's own photos
 * are ever drawn; anything else shows one quiet line.
 */

/** A placed photo on the note's page. [photo] is the note's photo with the block's id, or null. */
@Composable
internal fun NoteInlinePhoto(photo: VaultPhoto?, viewModel: VaultViewModel, open: (VaultPhoto) -> Unit) {
    if (photo == null) { NotePhotoMissing(); return }
    // A new file name after Rotate or Crop draws the new picture.
    val bytes = remember(photo.id, photo.encryptedFileName) { viewModel.loadPhoto(photo) }
    val bitmap = remember(bytes) { bytes?.let { runCatching { decodePhoto(it, 1600) }.getOrNull() } }
    DisposableEffect(bytes) { onDispose { bytes?.fill(0) } }
    if (bitmap == null) { NotePhotoMissing(); return }
    val label = stringResource(R.string.note_photo_in_note)
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceContainer)
        .clickable(onClickLabel = stringResource(R.string.p2e_photo)) { open(photo) }
        .semantics { contentDescription = label }) {
        Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
            contentScale = ContentScale.Fit)
    }
}

/**
 * A placed photo in the note editor: a saved photo of the note, or one added in this editor that is saved
 * with the note. [remove] takes it out of the text; the photo stays with the note.
 */
@Composable
internal fun NoteEditorPhoto(photoId: String, saved: List<VaultPhoto>, drafts: List<DraftPhoto>, viewModel: VaultViewModel,
    remove: () -> Unit) {
    val savedPhoto = saved.firstOrNull { it.id == photoId }
    val draft = drafts.firstOrNull { it.id == photoId }
    val bytes = remember(photoId, savedPhoto?.encryptedThumbnailFileName, draft) {
        when {
            savedPhoto != null -> viewModel.loadThumbnail(savedPhoto)
            draft != null -> viewModel.loadDraftThumbnail(draft)
            else -> null
        }
    }
    val bitmap = remember(bytes) { bytes?.let { runCatching { decodePhoto(it, 960) }.getOrNull() } }
    DisposableEffect(bytes) { onDispose { bytes?.fill(0) } }
    val label = stringResource(R.string.note_photo_in_note)
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        if (bitmap == null) NotePhotoMissing()
        else Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
            .semantics { contentDescription = label }) {
            Image(bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp),
                contentScale = ContentScale.Fit)
        }
        Surface(Modifier.align(Alignment.TopEnd).padding(6.dp), shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = .9f)) {
            IconButton(onClick = remove, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.note_photo_remove),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
