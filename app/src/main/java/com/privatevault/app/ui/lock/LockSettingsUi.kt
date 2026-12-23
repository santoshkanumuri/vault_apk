package com.privatevault.app

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.lock.LockRules
import com.privatevault.app.lock.LockSelection
import com.privatevault.app.lock.LockState
import com.privatevault.app.lock.LockView
import com.privatevault.app.pins.PinItem
import com.privatevault.app.search.ListOrder
import com.privatevault.app.search.ListSort
import com.privatevault.app.search.OrderKeys
import com.privatevault.app.search.WordSearch
import com.privatevault.app.sync.LockCodeRules

/*
 * Settings > Security > Lock code, and its "Choose items" page. The managing device sets the code; the others show what is
 * set and where, with the way out when that device is gone.
 */

/** The kinds that can be locked, in the order of the page, each under its name. */
private val lockKinds: List<Pair<EntryType, Int>> = listOf(EntryType.NOTE to R.string.lock_kind_notes,
    EntryType.QUESTION to R.string.lock_kind_questions, EntryType.PIN to R.string.lock_kind_pins).filter { LockRules.canLock(it.first.name) }

/** [openDevices] shows Devices & sync, which has the steps for a lost managing device. */
@Composable
internal fun LockCodePage(viewModel: VaultViewModel, desk: LockDesk?, openDevices: () -> Unit) {
    val view by viewModel.locks.view.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val pins by viewModel.pins.collectAsStateWithLifecycle()
    val devices by viewModel.pairedDevices.collectAsStateWithLifecycle()
    if (!view.loaded || desk == null) return
    val locked = remember(entries, pins) { lockKinds.sumOf { (type, _) -> lockMarks(entries, pins, type).count { it.value } } }
    val on = view.state == LockState.ON
    // Why turning it on or changing it waits: a device that doesn't know the lock code yet would show locked items.
    val waiting = LockCodeRules.waitingLine(view.waitingOn)
    var turningOff by remember { mutableStateOf(false) }
    val title = stringResource(R.string.lock_settings_title)
    val info = SettingsInfo(title, infoText(stringResource(R.string.lock_info_what), stringResource(R.string.lock_info_forgot),
        stringResource(R.string.lock_info_limits)))

    if (view.manages) {
        SettingsGroup(null) {
            SettingsToggleRow(stringResource(R.string.lock_toggle), on, { turnOn -> if (turnOn) desk.change = LockChange.TURN_ON else turningOff = true },
                icon = PinGlyphs.Padlock, supporting = when {
                    on -> stringResource(R.string.lock_toggle_on)
                    waiting != null -> waiting
                    view.state == LockState.UNKNOWN && locked > 0 -> stringResource(R.string.lock_toggle_unknown)
                    else -> stringResource(R.string.lock_toggle_off)
                }, info = info, enabled = on || waiting == null)
        }
        if (on) SettingsGroup(null) {
            SettingsRow(stringResource(R.string.lock_change), { desk.change = LockChange.CHANGE }, icon = PinGlyphs.Keypad,
                supporting = waiting ?: quantityText(R.plurals.lock_change_text, view.digits, view.digits), enabled = waiting == null)
            SettingsRowDivider()
            SettingsToggleRow(stringResource(R.string.lock_scramble), view.scramble, { viewModel.setLockScramble(it) }, icon = LockGlyphs.Shuffle,
                supporting = stringResource(R.string.lock_scramble_text))
        }
    } else ManagedElsewhere(view, devices.firstOrNull { it.deviceId == view.managerDeviceId }?.displayName, managerMarkedLost(viewModel), info, openDevices)

    if (on) SettingsGroup(stringResource(R.string.lock_items_title)) {
        SettingsRow(if (locked == 0) stringResource(R.string.lock_items_none) else quantityText(R.plurals.lock_items_count, locked, locked),
            { desk.choosing = true }, icon = PinGlyphs.Padlock, supporting = stringResource(R.string.lock_items_choose))
    }
    else if (view.state == LockState.OFF && locked > 0) SettingsNote(quantityText(R.plurals.lock_items_waiting, locked, locked))
    else if (view.state == LockState.UNKNOWN && locked > 0) SettingsNote(stringResource(R.string.lock_unknown_note))
    SettingsNote(stringResource(R.string.lock_settings_note))

    if (turningOff) AlertDialog(modifier = pinDialogModifier, properties = pinDialogProperties, onDismissRequest = { turningOff = false },
        title = { Text(stringResource(R.string.lock_off_title)) },
        text = { Text(if (locked == 0) stringResource(R.string.lock_off_none) else quantityText(R.plurals.lock_off_text, locked, locked)) },
        confirmButton = { DangerConfirmButton(stringResource(R.string.lock_turn_off),
            onClick = { turningOff = false; desk.change = LockChange.TURN_OFF }) },
        dismissButton = { TextButton(onClick = { turningOff = false }) { Text(stringResource(R.string.cancel)) } })
}

/** On a device that doesn't manage: what is set, which device changes it, and what to do when that one is lost. */
@Composable
private fun ManagedElsewhere(view: LockView, manager: String?, markedLost: Boolean, info: SettingsInfo, openDevices: () -> Unit) {
    val name = manager?.takeIf { it.isNotBlank() } ?: stringResource(R.string.lock_managing_device)
    val state = when (view.state) {
        LockState.ON -> stringResource(R.string.lock_readonly_on)
        else -> stringResource(R.string.lock_readonly_off)
    }
    val line = when (view.state) {
        LockState.ON -> quantityText(if (view.scramble) R.plurals.lock_readonly_scrambled else R.plurals.lock_readonly_in_order, view.digits, view.digits) +
            " " + stringResource(R.string.lock_readonly_where, name)
        LockState.OFF -> stringResource(R.string.lock_readonly_turn_on, name)
        LockState.UNKNOWN -> stringResource(R.string.lock_readonly_turn_on, name)
    }
    SettingsGroup(null) {
        SettingsRow(state, onClick = null, icon = PinGlyphs.Padlock, supporting = line, end = RowEnd.Action, info = info)
        SettingsRowDivider()
        SettingsRow(when {
            !markedLost -> stringResource(R.string.lock_lost, name)
            manager.isNullOrBlank() -> stringResource(R.string.lock_lost_marked_unnamed)
            else -> stringResource(R.string.lock_lost_marked, name)
        }, openDevices, icon = NuvoriIcons.Devices,
            supporting = stringResource(if (markedLost) R.string.lock_lost_marked_text else R.string.lock_lost_text))
    }
}

/** One item to tick: its ID, what it is called here, and the line under it. */
private class LockChoice(val id: String, val name: String, val line: String, val locked: Boolean, val item: EntryWithDetails?, val pin: PinItem?)

/** "Choose items": every note, security question and PIN with a box, and what to do with the ticked ones. */
@Composable
internal fun LockItemsPage(desk: LockDesk, viewModel: VaultViewModel, close: () -> Unit) {
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val pins by viewModel.pins.collectAsStateWithLifecycle()
    var selection by remember { mutableStateOf(LockSelection()) }
    var query by remember { mutableStateOf("") }
    val marks = remember(entries, pins) { lockKinds.flatMap { (type, _) -> lockMarks(entries, pins, type).entries }.associate { it.key to it.value } }
    val lockedLine = stringResource(R.string.lock_locked)
    val untitled = stringResource(R.string.codes_tile_untitled)
    val kinds = remember(entries, pins, query, lockedLine, untitled) {
        val words = WordSearch.tokenize(query)
        lockKinds.map { (type, name) ->
            val all = if (type == EntryType.PIN) pins.map { pin ->
                LockChoice(pin.id, pin.title.ifBlank { untitled }, if (pin.locked) lockedLine else linkedItem(pin, entries)?.title.orEmpty(), pin.locked, null, pin)
            } else entries.filter { it.entry.type == type }.map { item ->
                LockChoice(item.entry.id, item.entry.title.ifBlank { untitled }, entrySubtitle(item), marks[item.entry.id] == true, item, null)
            }
            name to ListOrder.sorted(all, ListSort.NAME) { OrderKeys(it.name, 0L, false) }
                .filter { choice -> words.isEmpty() || WordSearch.fold(choice.name).let { text -> words.all { it in text } } }
        }.filter { it.second.isNotEmpty() }
    }
    val title = stringResource(R.string.lock_choose_title)
    BackHandler(onBack = close)
    Surface(Modifier.fillMaxSize().semantics { paneTitle = title }, color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BackIcon(close)
                    val count = selection.count(marks)
                    Text(if (count == 0) title else quantityText(R.plurals.lock_selected, count, count),
                        Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (marks.isEmpty()) EmptyState(PinGlyphs.Padlock, stringResource(R.string.lock_choose_empty), null,
                    Modifier.weight(1f).fillMaxWidth(), tintIndex = 1)
                else {
                    GroupSearchField(query, { query = it.take(100) }, stringResource(R.string.lock_choose_search), Modifier.padding(horizontal = 16.dp))
                    if (kinds.isEmpty()) GroupNoMatches(Modifier.weight(1f)) { query = "" }
                    else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
                        kinds.forEachIndexed { place, (name, choices) ->
                            item(key = "kind-$name") {
                                GroupCaption(stringResource(name), choices.size, Modifier.padding(top = if (place == 0) 0.dp else 16.dp))
                            }
                            itemsIndexed(choices, key = { _, choice -> choice.id }) { index, choice ->
                                LockChoiceRow(choice, index, choices.size, choice.id in selection.ticked, entries) { selection = selection.toggle(choice.id) }
                            }
                        }
                    }
                }
                LockSelectActions(selection, marks, desk, viewModel) { selection = LockSelection() }
            }
        }
    }
}

@Composable
private fun LockChoiceRow(choice: LockChoice, index: Int, count: Int, ticked: Boolean, entries: List<EntryWithDetails>, toggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().groupedSegment(index, count, scheme.raised, scheme.hairline).clip(segmentShape(index, count))
        .toggleable(ticked, role = Role.Checkbox) { toggle() }
        .heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (choice.item != null) EntryLeading(choice.item.entry)
        else if (choice.pin != null) PinLeading(choice.pin, linkedItem(choice.pin, entries))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(choice.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (choice.locked) LockedLine()
            else if (choice.line.isNotBlank()) Text(choice.line, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Checkbox(checked = ticked, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
    }
}
