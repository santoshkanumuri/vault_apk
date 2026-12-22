package com.privatevault.app

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.notes.NoteMentions
import com.privatevault.app.search.SearchKind

/** Set while Search everything serves as a picker: its field's hint, and no "Go to" places. */
internal val LocalSearchPickerHint = staticCompositionLocalOf<String?> { null }

/**
 * Mention an item (nuvori-build spec note-mentions.md, section 4): the search screen over the vault's items only
 * (logins, cards, codes, notes, security questions, contact details), never the note being edited ([exclude]).
 * Picking one hands it to [onPick]; the note editor puts its mention at the caret.
 */
@Composable
internal fun NoteMentionPicker(entries: List<EntryWithDetails>, exclude: String?, onPick: (VaultEntry) -> Unit, onDismiss: () -> Unit) {
    val resources = LocalContext.current.resources
    var query by rememberSaveable { mutableStateOf("") }
    var type by remember { mutableStateOf<SearchKind?>(null) }
    // Items only: what search finds besides them (folders, passkeys, sign-ins, Settings, Help) can't be mentioned.
    val index = remember(entries, exclude) {
        val items = entries.filter { it.entry.id != exclude && NoteMentions.canMention(it.entry) }
        val all = buildSearchIndex(resources, items, emptyList(), emptyList(), emptyList(), emptyList())
        SearchIndex(all.hits.filter { it.target is SearchTarget.Item })
    }
    val byId = remember(entries) { entries.associateBy { it.entry.id } }
    // Where Search everything puts its field: above the keyboard on a phone, at the top on a wide screen.
    val fieldAtTop = LocalConfiguration.current.screenWidthDp >= 840
    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            CompositionLocalProvider(LocalSearchPickerHint provides stringResource(R.string.mention_search_hint)) {
                SearchEverythingPanel(index, query, { query = it }, type, { type = it }, from = null, fieldAtTop = fieldAtTop,
                    onOpen = { target -> (target as? SearchTarget.Item)?.let { byId[it.id]?.entry }?.let(onPick) },
                    onGoTo = {}, onClose = onDismiss, modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing))
            }
        }
    }
}
