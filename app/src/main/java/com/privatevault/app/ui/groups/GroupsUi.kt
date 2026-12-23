package com.privatevault.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.groups.GroupPlace
import kotlinx.coroutines.launch

/*
 * The Groups pages (nuvori-build/groups/DESIGN.md): the list here, one group in GroupPageUi.kt, Add items in
 * GroupPickerUi.kt, and an item's groups in GroupChooserUi.kt. They cover the vault's screens; the way back through
 * them is GroupNav's.
 */

internal const val GROUP_NAME_MAX = 120
/** A search field shows only over a longer list of groups. */
internal const val GROUPS_SEARCH_OVER = 8
/** The groups pages stay readable on a wide screen. */
internal val GROUPS_MAX_WIDTH = 720.dp

/** Saves a new group and gives it back, or null when that failed ([VaultViewModel.addGroup] says why). */
internal suspend fun VaultViewModel.saveNewGroup(name: String): VaultGroup? {
    val group = VaultGroup(name = name.trim())
    addGroup(group).join()
    return group.takeIf { groups.value.any { it.id == group.id } }
}

/**
 * The groups page [nav] is on, with its dialogs and Add items over it. [members]: every group's items ([groupMembers]).
 * [pages] outlives this composable, so a page comes back at the same scroll place after an item was opened from it.
 */
@Composable
internal fun GroupPages(nav: GroupNav, tab: Int, groups: List<VaultGroup>, entries: List<EntryWithDetails>,
    members: Map<String, List<EntryWithDetails>>, pages: SaveableStateHolder, viewModel: VaultViewModel,
    copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit, openItem: (String) -> Unit, back: () -> Unit) {
    // The page keeps showing while it slides away.
    var last by remember { mutableStateOf(nav.page) }
    nav.page?.let { last = it }
    val shown = last ?: return
    val reduceMotion = rememberReduceMotion()
    val slide = slideDistancePx()
    val gone = stringResource(R.string.groups_gone)
    val loaded by viewModel.loaded.collectAsStateWithLifecycle()
    BackHandler(enabled = nav.showsGroups, onBack = back)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        AnimatedContent(shown, if (nav.picking) Modifier.clearAndSetSemantics { } else Modifier, label = "groups",
            transitionSpec = { NuvoriMotion.sharedAxis(this, !nav.steppedBack, slide, reduceMotion) }) { page ->
            pages.SaveableStateProvider(page.key) {
                val place = page.place
                if (place is GroupPlace.Group) {
                    val group = groups.firstOrNull { it.id == place.id }
                    if (group != null) GroupPageScreen(group, members[group.id].orEmpty(), copy, authenticate, back, openItem,
                        addItems = { nav.picking = true }, remove = { item -> viewModel.removeFromGroup(item.entry.id, group) },
                        edit = { name, notes -> viewModel.editGroup(group, name, notes) },
                        delete = { viewModel.deleteGroup(group); back() })
                    // Deleted on another device while it was open. A group just made here may still be on its way to [groups].
                    else LaunchedEffect(nav.page, loaded) {
                        if (loaded && nav.page == page && viewModel.groups.value.none { it.id == place.id }) {
                            viewModel.notify(gone, StatusKind.INFO)
                            back()
                        }
                    }
                } else GroupsListScreen(groups, members, viewModel, back, open = { id -> nav.openGroup(id, null, tab) },
                    created = { id -> nav.openGroup(id, null, tab, pick = true) })
            }
        }
        val picked = (shown.place as? GroupPlace.Group)?.let { place -> groups.firstOrNull { it.id == place.id } }
        AnimatedVisibility(nav.picking && picked != null, enter = NuvoriMotion.enter(true, slide, reduceMotion),
            exit = NuvoriMotion.exit(false, slide, reduceMotion)) {
            if (picked != null) GroupItemsPicker(picked, entries, members[picked.id].orEmpty(),
                save = { add, remove -> viewModel.changeGroupItems(picked.id, add, remove) }, close = { nav.picking = false })
        }
    }
}

/** A groups page's frame: its top bar, then its content, at most [GROUPS_MAX_WIDTH] wide. */
@Composable
internal fun GroupPageFrame(title: String?, back: () -> Unit, actions: @Composable RowScope.() -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = GROUPS_MAX_WIDTH).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                BackIcon(back)
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    if (title != null) {
                        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                        InfoButton(SettingsInfo(title, stringResource(R.string.groups_info_text)))
                    }
                }
                actions()
            }
            Box(Modifier.weight(1f).fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun GroupsListScreen(groups: List<VaultGroup>, members: Map<String, List<EntryWithDetails>>, viewModel: VaultViewModel,
    back: () -> Unit, open: (String) -> Unit, created: (String) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    val sorted = remember(groups) { groupsByName(groups) }
    val searchable = groups.size > GROUPS_SEARCH_OVER
    val shown = remember(sorted, search, searchable) {
        if (searchable && search.isNotBlank()) sorted.filter { folderMatches(it, search) } else sorted
    }
    GroupPageFrame(stringResource(R.string.groups_title), back, actions = {
        IconButton(onClick = { adding = true }, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Add, contentDescription = stringResource(R.string.groups_new))
        }
    }) {
        if (groups.isEmpty()) EmptyState(NuvoriIcons.Layers, stringResource(R.string.groups_empty), stringResource(R.string.groups_empty_hint),
            Modifier.fillMaxSize(), actionLabel = stringResource(R.string.groups_new), onAction = { adding = true }, tintIndex = 1)
        else Column(Modifier.fillMaxSize()) {
            if (searchable) GroupSearchField(search, { search = it }, stringResource(R.string.groups_find),
                Modifier.padding(horizontal = 16.dp))
            if (shown.isEmpty()) GroupNoMatches { search = "" }
            else LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = rememberLazyListState(), contentPadding = PaddingValues(16.dp)) {
                itemsIndexed(shown, key = { _, group -> group.id }) { index, group ->
                    GroupListRow(group, members[group.id].orEmpty(), index, shown.size) { open(group.id) }
                }
            }
        }
    }
    if (adding) NewGroupDialog(viewModel, onDismiss = { adding = false }) { id -> adding = false; created(id) }
}

/** One group in the list: its mark, its name and what it holds. */
@Composable
private fun GroupListRow(group: VaultGroup, items: List<EntryWithDetails>, index: Int, count: Int, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().groupedSegment(index, count, scheme.raised, scheme.hairline)
        .clip(segmentShape(index, count)).tappable(pressedScale = .985f, onClick = open)
        .heightIn(min = 72.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        GroupMark(items)
        GroupNameAndCount(group.name, rememberGroupCountLine(items), Modifier.weight(1f))
        Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant.copy(alpha = .7f), modifier = Modifier.size(18.dp))
    }
}

/** A row's two lines: a name, and one muted line under it unless it is blank. */
@Composable
internal fun GroupNameAndCount(name: String, line: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
            maxLines = groupNameLines(), overflow = TextOverflow.Ellipsis)
        if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = groupNameLines(), overflow = TextOverflow.Ellipsis)
    }
}

/** The search field over a list of groups or items. */
@Composable
internal fun GroupSearchField(query: String, onQuery: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    OutlinedTextField(query, onQuery, modifier.fillMaxWidth(), singleLine = true, shape = NuvoriShapes.Control,
        label = { Text(hint) },
        leadingIcon = { Icon(NuvoriIcons.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
        trailingIcon = if (query.isEmpty()) null else {{
            IconButton(onClick = { onQuery("") }) {
                Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.clear_search), modifier = Modifier.size(20.dp))
            }
        }},
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
}

/** What a search shows when nothing matches. */
@Composable
internal fun GroupNoMatches(modifier: Modifier = Modifier, clear: () -> Unit) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.groups_no_matches), style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = clear, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.clear_search)) }
    }
}

/** The name of a group: one line, at most [GROUP_NAME_MAX] characters. [onDone] is the keyboard's Done. */
@Composable
internal fun GroupNameField(name: String, onName: (String) -> Unit, label: String, modifier: Modifier = Modifier,
    focus: FocusRequester = remember { FocusRequester() }, failed: Boolean = false, imeAction: ImeAction = ImeAction.Done, onDone: () -> Unit = {}) {
    OutlinedTextField(name, { onName(it.take(GROUP_NAME_MAX)) }, modifier.fillMaxWidth().focusRequester(focus),
        label = { Text(label) }, singleLine = true, isError = failed, shape = NuvoriShapes.Control,
        supportingText = if (failed) {{ Text(stringResource(R.string.groups_not_saved)) }} else null,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }))
}

/** New group: only its name. Next saves it and hands over its id ([created]); its items are chosen on the next page. */
@Composable
private fun NewGroupDialog(viewModel: VaultViewModel, onDismiss: () -> Unit, created: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val next: () -> Unit = {
        if (name.isNotBlank() && !saving) scope.launch {
            saving = true
            val group = viewModel.saveNewGroup(name)
            saving = false
            failed = group == null
            if (group != null) created(group.id)
        }
    }
    AlertDialog(modifier = wideDialogModifier, properties = wideDialogProperties, onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.groups_new)) },
        text = {
            // In the dialog's own content: outside it this would run before the field exists.
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            GroupNameField(name, { name = it; failed = false }, stringResource(R.string.groups_name), focus = focus,
                failed = failed, onDone = next)
        },
        confirmButton = { Button(onClick = next, enabled = name.isNotBlank() && !saving) { Text(stringResource(R.string.groups_next)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
internal fun EditGroupDialog(group: VaultGroup, onDismiss: () -> Unit, save: (name: String, notes: String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(group.name) }
    var notes by rememberSaveable { mutableStateOf(group.notes) }
    AlertDialog(modifier = wideDialogModifier, properties = wideDialogProperties, onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.groups_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GroupNameField(name, { name = it }, stringResource(R.string.groups_name), imeAction = ImeAction.Next)
                OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.groups_notes)) },
                    minLines = 2, shape = NuvoriShapes.Control,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            }
        },
        confirmButton = { Button(onClick = { save(name, notes) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
internal fun DeleteGroupDialog(group: VaultGroup, onDismiss: () -> Unit, delete: () -> Unit) {
    AlertDialog(properties = wideDialogProperties, modifier = wideDialogModifier, onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_2, group.name)) },
        text = { Text(stringResource(R.string.groups_delete_text)) },
        confirmButton = { DangerConfirmButton(stringResource(R.string.groups_delete), onClick = delete) },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}
