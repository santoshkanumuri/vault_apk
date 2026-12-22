package com.privatevault.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.notes.NoteMentionLinks
import com.privatevault.app.notes.NoteMentions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Mentions on an item's details (nuvori-build spec note-mentions.md): what a note's chips open, and the quiet
 * "Mentioned in" list of the notes that mention this item. Both are worked out from what the vault already holds in
 * memory; nothing is stored or synced.
 */

/** What a note's mention chips need here: the items on this phone, and opening one. */
@Composable
internal fun rememberNoteMentionLinks(entries: List<EntryWithDetails>, viewModel: VaultViewModel, openEntry: (String) -> Unit): NoteMentionLinks {
    val gone = stringResource(R.string.mention_item_deleted)
    val open by rememberUpdatedState(openEntry)
    return remember(entries, gone, viewModel) {
        val byId = entries.associateBy { it.entry.id }
        NoteMentionLinks(itemFor = { id -> byId[id]?.entry }, open = { id -> open(id) }, gone = { viewModel.notify(gone) })
    }
}

/** The notes that mention item [id], newest first: built off the main thread, once per change of the vault's items. */
@Composable
internal fun rememberMentionedIn(id: String, entries: List<EntryWithDetails>): List<EntryWithDetails> {
    val notes by produceState(emptyList<EntryWithDetails>(), id, entries) {
        value = withContext(Dispatchers.Default) {
            val ids = NoteMentions.indexOf(entries) { it.entry }[id].orEmpty()
            if (ids.isEmpty()) emptyList() else {
                val byId = entries.associateBy { it.entry.id }
                ids.mapNotNull { byId[it] }
            }
        }
    }
    return notes
}

/** "Mentioned in": one row per note, as the lists draw it; a row opens the note. Nothing when no note mentions it. */
internal fun LazyListScope.mentionedInItems(notes: List<EntryWithDetails>, openEntry: (String) -> Unit, title: @Composable (String) -> Unit) {
    if (notes.isEmpty()) return
    item(key = "mentioned-in-title") { title(stringResource(R.string.mentioned_in)) }
    item(key = "mentioned-in") {
        Column {
            notes.forEachIndexed { index, note ->
                EntryListRow(note, index, notes.size, onClick = { openEntry(note.entry.id) })
            }
        }
    }
}
