@file:OptIn(ExperimentalLayoutApi::class)

package com.privatevault.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.FilledTonalButton
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.groups.GroupTicks
import kotlinx.coroutines.launch

/*
 * An item's groups (nuvori-build/groups/DESIGN.md section 6B): the sheet that ticks them, on the item's page and in every
 * editor, and the Groups field of the editors.
 */

/**
 * Groups on an editor: the chosen ones as chips that a tap takes out, then the button that opens the chooser. It changes
 * only the draft's ids [selected], and leaves the folder's id among them alone.
 */
@Composable
internal fun GroupsField(groups: List<VaultGroup>, selected: Set<String>, itemName: String, viewModel: VaultViewModel,
    onChange: (Set<String>) -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val chosen = remember(groups, selected) { groupsByName(groups.filter { it.folderType == null && it.id in selected }) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.groups_title), style = MaterialTheme.typography.labelLarge)
        if (chosen.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            chosen.forEach { group -> RemovableGroupChip(group.name) { onChange(selected - group.id) } }
        }
        OutlinedButton(onClick = { choosing = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(NuvoriIcons.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (chosen.isEmpty()) R.string.groups_add_to_a_group else R.string.groups_choose))
        }
    }
    if (choosing) GroupChooserSheet(itemName, chosen.mapTo(HashSet()) { it.id }, viewModel, onDismiss = { choosing = false }) { add, remove ->
        choosing = false
        onChange(selected - remove + add)
    }
}

/** The groups of [item], from its page: Done saves them, and the item keeps its date. */
@Composable
internal fun ItemGroupsSheet(item: EntryWithDetails, viewModel: VaultViewModel, onDismiss: () -> Unit) {
    val current = item.groups.filter { it.folderType == null }.mapTo(HashSet()) { it.id }
    GroupChooserSheet(item.entry.title, current, viewModel, onDismiss) { add, remove ->
        if (add.isNotEmpty() || remove.isNotEmpty()) viewModel.changeItemGroups(item.entry.id, add, remove)
        onDismiss()
    }
}

/**
 * Every group with a tick, the ones ticked as it opens first, and "New group" last. [current]: the ids ticked at first;
 * [onDone] gets what changed. Closing it any other way changes nothing, except that a group made here stays.
 */
@Composable
private fun GroupChooserSheet(itemName: String, current: Set<String>, viewModel: VaultViewModel, onDismiss: () -> Unit,
    onDone: (add: Set<String>, remove: Set<String>) -> Unit) {
    val allGroups by viewModel.groups.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val groups = remember(allGroups) { groupsByName(allGroups.filter { it.folderType == null }) }
    val members = remember(entries) { groupMembers(entries) }
    var ticks by rememberSaveable(stateSaver = GroupTicksSaver) { mutableStateOf(GroupTicks(current)) }
    // The order it opened with: a tick never moves a row, and a group that comes later goes last.
    val order = rememberSaveable { ArrayList(groups.sortedByDescending { it.id in current }.map { it.id }) }
    val rows = remember(groups) { groups.sortedBy { group -> order.indexOf(group.id).let { if (it < 0) order.size else it } } }
    var search by rememberSaveable { mutableStateOf("") }
    val searchable = rows.size > GROUPS_SEARCH_OVER
    val shown = remember(rows, search, searchable) {
        if (searchable && search.isNotBlank()) rows.filter { folderMatches(it, search) } else rows
    }
    var naming by rememberSaveable { mutableStateOf(groups.isEmpty()) }
    var name by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    // Makes the group that was typed, ticked. False when it couldn't be saved: the field says so.
    suspend fun addTyped(): Boolean {
        saving = true
        val group = viewModel.saveNewGroup(name)
        saving = false
        failed = group == null
        if (group == null) return false
        ticks = ticks.toggle(group.id)
        naming = false; name = ""; search = ""
        return true
    }
    val add: () -> Unit = { if (name.isNotBlank() && !saving) scope.launch { if (addTyped()) list.animateScrollToItem(viewModel.groups.value.size) } }
    // A name typed but not added yet is meant too.
    val done: () -> Unit = {
        if (!saving) scope.launch { if (!naming || name.isBlank() || addTyped()) onDone(ticks.added, ticks.removed) }
    }
    val title = stringResource(R.string.groups_title)
    GroupSheet(title, onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (itemName.isNotBlank()) Text(itemName, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (searchable) GroupSearchField(search, { search = it }, stringResource(R.string.groups_find),
            Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
        if (rows.isEmpty()) Text(stringResource(R.string.groups_empty_hint), Modifier.padding(horizontal = 20.dp),
            style = MaterialTheme.typography.bodyMedium)
        LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), state = list) {
            itemsIndexed(shown, key = { _, group -> group.id }) { index, group ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 68.dp), color = MaterialTheme.colorScheme.hairline)
                ChooserRow(group.name, members[group.id].orEmpty(), ticks.ticked(group.id)) { ticks = ticks.toggle(group.id) }
            }
            if (shown.isEmpty() && rows.isNotEmpty()) item(key = "none") { GroupNoMatches { search = "" } }
            item(key = "new") {
                if (naming) NewGroupField(name, { name = it; failed = false }, saving, failed, add)
                else NewGroupRow { naming = true }
            }
        }
        Button(onClick = done, enabled = !saving, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).heightIn(min = 48.dp)) {
            Text(stringResource(R.string.done))
        }
    }
}

@Composable
private fun ChooserRow(name: String, items: List<EntryWithDetails>, ticked: Boolean, toggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tint = if (ticked) scheme.primaryContainer.copy(alpha = .45f).compositeOver(scheme.surfaceContainerLow) else Color.Transparent
    Row(Modifier.fillMaxWidth().background(tint).toggleable(ticked, role = Role.Checkbox) { toggle() }
        .heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GroupMark(items, size = 36.dp)
        GroupNameAndCount(name, rememberGroupCountLine(items), Modifier.weight(1f))
        Checkbox(checked = ticked, onCheckedChange = null)
    }
}

@Composable
private fun NewGroupRow(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 60.dp)
        .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp).background(scheme.surfaceContainerHigh, shape).border(1.dp, scheme.hairline, shape),
            contentAlignment = Alignment.Center) {
            Icon(NuvoriIcons.Add, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
        Text(stringResource(R.string.groups_new), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun NewGroupField(name: String, onName: (String) -> Unit, saving: Boolean, failed: Boolean, add: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GroupNameField(name, onName, stringResource(R.string.groups_new_name), Modifier.weight(1f), focus, failed, onDone = add)
        FilledTonalButton(onClick = add, enabled = name.isNotBlank() && !saving, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.groups_add))
        }
    }
}

/**
 * A bottom sheet with a text field in it. It is a dialog of its own rather than Material's ModalBottomSheet, whose
 * content the keyboard covers before Android 13. Screenshots are blocked, as in every window of the app.
 */
@Composable
private fun GroupSheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val reduceMotion = rememberReduceMotion()
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    // Read outside the dialog's window, as PhotoViewer does: inside it the bars can read as zero, which would put Done
    // under the navigation bar.
    val bars = WindowInsets.systemBars.asPaddingValues()
    Dialog(onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        // The scrim below is the only dimming.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.setDimAmount(0f) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .32f)).pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
            AnimatedVisibility(shown, enter = if (reduceMotion) fadeIn(snap()) else fadeIn(tween(NuvoriMotion.SCREEN_MS)) +
                slideInVertically(tween(NuvoriMotion.SCREEN_MS, easing = NuvoriMotion.EaseOut)) { it / 3 }) {
                Surface(Modifier.padding(top = bars.calculateTopPadding() + 48.dp).widthIn(max = 640.dp).fillMaxWidth().semantics { paneTitle = title },
                    shape = NuvoriShapes.Sheet, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    val keyboard = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
                    Column(Modifier.fillMaxWidth().padding(bottom = maxOf(bars.calculateBottomPadding(), keyboard)), content = content)
                }
            }
        }
    }
}
