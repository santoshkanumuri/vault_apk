package com.privatevault.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.groups.GroupPickSections
import com.privatevault.app.groups.GroupSuggestions
import com.privatevault.app.groups.GroupTicks
import com.privatevault.app.groups.SuggestionItem
import com.privatevault.app.search.ListOrder
import com.privatevault.app.search.ListSort
import com.privatevault.app.search.OrderKeys
import com.privatevault.app.search.WordSearch

/*
 * Add items (nuvori-build/groups/DESIGN.md section 6A): every item of the vault, ticked when it is in the group, with
 * search and one chip per kind. Nothing changes until Save, which sends only what was ticked and unticked here.
 */

/** The ids to suggest for [group] ([GroupSuggestions]), the most recently opened or changed items first. */
private fun suggestedFor(group: VaultGroup, entries: List<EntryWithDetails>, inGroup: Set<String>): List<String> {
    val items = entries.sortedByDescending { maxOf(it.entry.lastOpenedAt, it.entry.updatedAt) }.map { (entry) ->
        val login = entry.type == EntryType.PASSWORD
        SuggestionItem(entry.id, entry.title, if (login) WordSearch.hostOf(entry.tertiaryValue) else "",
            if (login) entry.linkedAuthenticatorId else "")
    }
    val (members, others) = items.partition { it.id in inGroup }
    return GroupSuggestions.suggest(group.name, members, others)
}

/** [members] are the group's items as the picker opens. [save] gets the ids to add and to take out. */
@Composable
internal fun GroupItemsPicker(group: VaultGroup, entries: List<EntryWithDetails>, members: List<EntryWithDetails>,
    save: (add: Set<String>, remove: Set<String>) -> Unit, close: () -> Unit) {
    var ticks by rememberSaveable(stateSaver = GroupTicksSaver) { mutableStateOf(GroupTicks(members.mapTo(HashSet()) { it.entry.id })) }
    var query by rememberSaveable { mutableStateOf("") }
    var chosenKind by rememberSaveable { mutableStateOf<EntryType?>(null) }
    var discarding by rememberSaveable { mutableStateOf(false) }
    val kinds = remember(entries) { entries.mapTo(HashSet()) { it.entry.type }.let { held -> GROUP_KINDS.filter { it in held } } }
    val kind = chosenKind?.takeIf { it in kinds }
    val byName = remember(entries) { ListOrder.sorted(entries, ListSort.NAME) { OrderKeys(it.entry.title, 0L, false) } }
    val index = remember(byName) { VaultSearchIndex(byName) }
    // Worked out once, as the picker opens, so rows never move while the user ticks them.
    val opened = ticks.opened
    val suggested = remember(group.id) { suggestedFor(group, entries, opened) }
    val sections: List<Pair<Int?, List<EntryWithDetails>>> = remember(index, kind, query, opened, suggested) {
        val pool = if (kind == null) byName else byName.filter { it.entry.type == kind }
        if (query.isNotBlank()) listOf(null to index.matches(pool, query).sortedByDescending { it.second }.map { it.first })
        else GroupPickSections.of(pool, opened, if (kind == null) suggested else emptyList()) { it.entry.id }.let { parts ->
            val plain = parts.inGroup.isEmpty() && parts.suggested.isEmpty()
            listOf(R.string.groups_pick_in_group to parts.inGroup, R.string.groups_pick_suggested to parts.suggested,
                (if (plain) null else R.string.groups_pick_rest) to parts.rest)
        }.filter { it.second.isNotEmpty() }
    }
    val leave: () -> Unit = { if (ticks.changed) discarding = true else close() }
    BackHandler(onBack = leave)
    val title = stringResource(R.string.groups_pick_title, group.name)
    Surface(Modifier.fillMaxSize().semantics { paneTitle = title }, color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = GROUPS_MAX_WIDTH).fillMaxSize()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = leave, modifier = Modifier.size(48.dp)) {
                        Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.groups_close), modifier = Modifier.size(22.dp))
                    }
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        maxLines = groupNameLines(), overflow = TextOverflow.Ellipsis)
                }
                if (entries.isEmpty()) EmptyState(NuvoriIcons.Layers, stringResource(R.string.groups_no_items), null,
                    Modifier.weight(1f).fillMaxWidth(), tintIndex = 1)
                else {
                    GroupSearchField(query, { query = it }, stringResource(R.string.groups_pick_search), Modifier.padding(horizontal = 16.dp))
                    KindChips(kinds, kind) { chosenKind = it }
                    if (sections.all { it.second.isEmpty() }) GroupNoMatches(Modifier.weight(1f)) { query = "" }
                    else PickList(sections, ticks, withKind = kind == null, resetKey = query to kind, Modifier.weight(1f).fillMaxWidth()) {
                        ticks = ticks.toggle(it)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.groups_pick_selected, remember(entries, ticks) { ticks.count(entries.map { it.entry.id }) }),
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { save(ticks.added, ticks.removed); close() }, enabled = ticks.changed,
                        modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 112.dp)) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
    if (discarding) AlertDialog(modifier = wideDialogModifier, properties = wideDialogProperties, onDismissRequest = { discarding = false },
        title = { Text(stringResource(R.string.groups_discard_title)) },
        text = { Text(stringResource(R.string.groups_discard_text)) },
        confirmButton = { DangerConfirmButton(stringResource(R.string.discard), onClick = { discarding = false; close() }) },
        dismissButton = { TextButton(onClick = { discarding = false }) { Text(stringResource(R.string.keep_editing)) } })
}

/** All, then one chip for each kind the vault has. */
@Composable
private fun KindChips(kinds: List<EntryType>, chosen: EntryType?, choose: (EntryType?) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (listOf(null) + kinds).forEach { kind ->
            FilterChip(selected = kind == chosen, onClick = { choose(kind) }, shape = NuvoriShapes.Chip,
                label = { Text(stringResource(kind?.groupLabelRes ?: R.string.groups_pick_all), maxLines = 1) },
                leadingIcon = if (kind == chosen) {{ Icon(NuvoriIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }} else null)
        }
    }
}

/** The sections, each in its own card under its heading, if it has one. A new [resetKey] starts at the top. */
@Composable
private fun PickList(sections: List<Pair<Int?, List<EntryWithDetails>>>, ticks: GroupTicks, withKind: Boolean, resetKey: Any,
    modifier: Modifier, toggle: (String) -> Unit) {
    val state = rememberLazyListState()
    LaunchedEffect(resetKey) { state.scrollToItem(0) }
    LazyColumn(modifier, state = state, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
        sections.forEachIndexed { position, (heading, rows) ->
            if (heading != null) item(key = "heading:$heading") {
                GroupCaption(stringResource(heading), null, Modifier.padding(top = if (position == 0) 0.dp else 16.dp))
            }
            itemsIndexed(rows, key = { _, item -> item.entry.id }) { index, item ->
                PickRow(item, index, rows.size, ticks.ticked(item.entry.id), withKind) { toggle(item.entry.id) }
            }
        }
    }
}

/** One item: a tap anywhere ticks it. [withKind]: the line under the title starts with what it is, where kinds mix. */
@Composable
private fun PickRow(item: EntryWithDetails, index: Int, count: Int, ticked: Boolean, withKind: Boolean, toggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val container = if (ticked) scheme.primaryContainer.copy(alpha = .45f).compositeOver(scheme.raised) else scheme.raised
    Row(Modifier.fillMaxWidth().groupedSegment(index, count, container, scheme.hairline).clip(segmentShape(index, count))
        .toggleable(ticked, role = Role.Checkbox) { toggle() }
        .heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        EntryLeading(item.entry)
        Spacer(Modifier.width(12.dp))
        GroupNameAndCount(item.entry.title.ifBlank { stringResource(R.string.codes_tile_untitled) },
            remember(item, withKind) { entrySubtitle(item, includeType = withKind) }, Modifier.weight(1f))
        Checkbox(checked = ticked, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
    }
}
