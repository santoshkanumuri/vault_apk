@file:OptIn(ExperimentalFoundationApi::class)

package com.privatevault.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.privatevault.app.autofill.autofillProfile
import com.privatevault.app.cards.CardGroup
import com.privatevault.app.cards.cardGroup
import com.privatevault.app.controls.FilledTonalButton
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.groups.GroupContents
import java.time.LocalDate

/*
 * One group's page (nuvori-build/groups/DESIGN.md section 6): its items by kind, each drawn as its own list draws it and
 * copied in one tap. No secret shows here: an item's own page reveals. A long press has the copy choices and Remove from
 * group.
 */

/** [members] are in a group's order ([GroupContents.ordered]). */
@Composable
internal fun GroupPageScreen(group: VaultGroup, members: List<EntryWithDetails>, copy: (String, String) -> Unit,
    authenticate: (() -> Unit) -> Unit, back: () -> Unit, openItem: (String) -> Unit, addItems: () -> Unit,
    remove: (EntryWithDetails) -> Unit, edit: (name: String, notes: String) -> Unit, delete: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val sections = remember(members) { GroupContents.sections(members) { it.entry.type.name } }
    val now = remember(members) { System.currentTimeMillis() }
    val side = Modifier.padding(horizontal = 16.dp)
    GroupPageFrame(null, back, actions = { GroupMenu(edit = { editing = true }, delete = { deleting = true }) }) {
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "header") { GroupHeader(group.name, members, addItems, side) }
            if (group.notes.isNotBlank()) item(key = "notes") { GroupNotes(group.notes, side) }
            if (members.isEmpty()) item(key = "empty") {
                EmptyState(NuvoriIcons.Layers, stringResource(R.string.groups_nothing_yet), null, Modifier.fillMaxWidth().padding(top = 24.dp),
                    actionLabel = stringResource(R.string.groups_add_items), onAction = addItems, tintIndex = 1)
            }
            sections.forEach { (kind, rows) ->
                val type = rows.first().entry.type
                item(key = "caption:$kind") {
                    GroupCaption(stringResource(type.groupLabelRes), rows.size, side.padding(top = 20.dp))
                }
                when (type) {
                    EntryType.CARD -> item(key = "cards") { GroupCards(rows, copy, authenticate, openItem, remove) }
                    EntryType.AUTHENTICATOR -> items(rows, key = { it.entry.id }) { item ->
                        WithItemMenu(item.entry, copy, authenticate, { remove(item) }, side.padding(bottom = 10.dp).animateItemPlacement()) { menu ->
                            CodeTile(item.entry, copy, open = { openItem(item.entry.id) }, onLongClick = menu,
                                onLongClickLabel = stringResource(R.string.groups_item_options))
                        }
                    }
                    EntryType.NOTE -> itemsIndexed(rows, key = { _, item -> item.entry.id }) { index, item ->
                        WithItemMenu(item.entry, copy, authenticate, { remove(item) }, side.animateItemPlacement()) { menu ->
                            NoteListRow(item, index, rows.size, { openItem(item.entry.id) }, now = now, onLongClick = menu,
                                onLongClickLabel = stringResource(R.string.groups_item_options))
                        }
                    }
                    EntryType.PASSWORD, EntryType.PASS, EntryType.QUESTION, EntryType.AUTOFILL ->
                        itemsIndexed(rows, key = { _, item -> item.entry.id }) { index, item ->
                            WithItemMenu(item.entry, copy, authenticate, { remove(item) }, side.animateItemPlacement()) { menu ->
                                EntryListRow(item, index, rows.size, { openItem(item.entry.id) }, onLongClick = menu,
                                    onLongClickLabel = stringResource(R.string.groups_item_options), action = rowCopyButton(item.entry, copy))
                            }
                        }
                    // PINs are in no group (ui/pins).
                    EntryType.PIN -> Unit
                }
            }
        }
    }
    if (editing) EditGroupDialog(group, onDismiss = { editing = false }) { name, notes -> editing = false; edit(name, notes) }
    if (deleting) DeleteGroupDialog(group, onDismiss = { deleting = false }) { deleting = false; delete() }
}

@Composable
private fun GroupMenu(edit: () -> Unit, delete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.More, contentDescription = stringResource(R.string.groups_more_actions))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.groups_edit)) }, onClick = { open = false; edit() },
                leadingIcon = { Icon(NuvoriIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) })
            val danger = MaterialTheme.colorScheme.error
            DropdownMenuItem(text = { Text(stringResource(R.string.groups_delete), color = danger) }, onClick = { open = false; delete() },
                leadingIcon = { Icon(NuvoriIcons.Delete, contentDescription = null, modifier = Modifier.size(18.dp), tint = danger) })
        }
    }
}

/** The mark, the name, how many items, and Add items: beside the name, or under it with a large font. */
@Composable
private fun GroupHeader(name: String, members: List<EntryWithDetails>, addItems: () -> Unit, modifier: Modifier) {
    val large = LocalDensity.current.fontScale >= 1.3f
    val add: @Composable (Modifier) -> Unit = { place ->
        FilledTonalButton(onClick = addItems, modifier = place.heightIn(min = 48.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 16.dp)) {
            Icon(NuvoriIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.groups_add_items))
        }
    }
    Column(modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            GroupMark(members, size = 56.dp)
            Column(Modifier.weight(1f)) {
                Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(if (members.isEmpty()) stringResource(R.string.groups_no_items)
                    else quantityText(R.plurals.lists_count_items, members.size, members.size),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // An empty group has the button in the middle of its page.
            if (!large && members.isNotEmpty()) add(Modifier)
        }
        if (large && members.isNotEmpty()) add(Modifier.fillMaxWidth())
    }
}

/** The group's own notes: four lines, then Show more. */
@Composable
private fun GroupNotes(notes: String, modifier: Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    var long by remember(notes) { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(notes, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = if (open) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!open) long = it.hasVisualOverflow })
        if (long) TextButton(onClick = { open = !open }, contentPadding = PaddingValues(horizontal = 0.dp),
            modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(if (open) R.string.groups_show_less else R.string.groups_show_more))
        }
    }
}

/** The group's payment cards as the wallet draws them: one face, or a row that snaps from face to face. */
@Composable
private fun GroupCards(cards: List<EntryWithDetails>, copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit,
    openItem: (String) -> Unit, remove: (EntryWithDetails) -> Unit) {
    val today = rememberWalletToday()
    val face: @Composable (EntryWithDetails, Modifier) -> Unit = { card, modifier ->
        WithItemMenu(card.entry, copy, authenticate, { remove(card) }, modifier) { menu ->
            GroupCard(card.entry, today, copy, { openItem(card.entry.id) }, menu)
        }
    }
    if (cards.size == 1) face(cards.first(), Modifier.padding(horizontal = 16.dp).widthIn(max = 340.dp).fillMaxWidth())
    else {
        val row = rememberLazyListState()
        LazyRow(state = row, flingBehavior = rememberSnapFlingBehavior(row), contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(cards, key = { it.entry.id }) { card -> face(card, Modifier.width(280.dp).animateItemPlacement()) }
        }
    }
}

/** A face that opens its card, and under it the last four digits with Copy number. */
@Composable
private fun GroupCard(card: VaultEntry, today: LocalDate, copy: (String, String) -> Unit, open: () -> Unit, menu: () -> Unit) {
    val expired = cardGroup(card.tertiaryValue, today) == CardGroup.EXPIRED
    val line = listOfNotNull(maskedCardEnding(card.primaryValue).takeIf { it.isNotEmpty() },
        if (expired) stringResource(R.string.cw_caption_expired, displayExpiry(card.tertiaryValue)) else null).joinToString(" · ")
    Column {
        WalletCardFront(card.faceInfo(), Modifier.fillMaxWidth(), muted = expired,
            description = walletCardLabel(card, today, renewal = null, replaces = null), onClick = open, onLongClick = menu,
            onLongClickLabel = stringResource(R.string.groups_item_options))
        if (line.isNotEmpty()) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            // The face's own label already says this.
            Text(line, Modifier.weight(1f).clearAndSetSemantics { }, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            rowCopyButton(card, copy)?.invoke()
        }
    }
}

/**
 * One tap copies what the item is opened for most: a password, a card's number, an answer (as search results do), a
 * profile's email, or an other card's number. Null when it has none.
 */
@Composable
private fun rowCopyButton(entry: VaultEntry, copy: (String, String) -> Unit): (@Composable () -> Unit)? {
    val title = entry.title.ifBlank { stringResource(R.string.codes_tile_untitled) }
    searchCopyFor(entry)?.let { kind -> return { SearchCopyButton(title, kind, null, rememberSearchCopy(entry, kind, copy)) } }
    val (spoken, label, value) = when (entry.type) {
        EntryType.AUTOFILL -> Triple(R.string.groups_copy_email, "Email", remember(entry) { entry.autofillProfile()?.email.orEmpty() })
        EntryType.PASS -> Triple(R.string.groups_copy_number, "Card number", entry.primaryValue.trim())
        else -> return null
    }
    if (value.isBlank()) return null
    return {
        IconButton(onClick = { copy(label, value) }, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Copy, contentDescription = stringResource(spoken, title), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp))
        }
    }
}

/** An item of the group with its long-press menu: the copy choices of every list, then Remove from group. */
@Composable
private fun WithItemMenu(entry: VaultEntry, copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit, remove: () -> Unit,
    modifier: Modifier = Modifier, content: @Composable (openMenu: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val actions = remember(entry) { copyActions(entry, copy, authenticate) }
    val locks = LocalLockDesk.current?.viewModel
    Box(modifier) {
        content { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; action() },
                    leadingIcon = { Icon(NuvoriIcons.Copy, contentDescription = null, modifier = Modifier.size(18.dp)) })
            }
            if (locks != null) LockMenuItem(entry, locks) { open = false }
            if (actions.isNotEmpty()) HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
            DropdownMenuItem(text = { Text(stringResource(R.string.groups_remove)) }, onClick = { open = false; remove() },
                leadingIcon = { Icon(NuvoriIcons.Close, contentDescription = null, modifier = Modifier.size(18.dp)) })
        }
    }
}
