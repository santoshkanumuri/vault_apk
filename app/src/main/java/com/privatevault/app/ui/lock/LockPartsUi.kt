package com.privatevault.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.lock.LockNeed
import com.privatevault.app.lock.LockRules
import com.privatevault.app.lock.LockSelection
import com.privatevault.app.lock.LockState
import com.privatevault.app.lock.VaultLocks
import com.privatevault.app.lock.hasLockMark
import com.privatevault.app.lock.isCovered
import com.privatevault.app.pins.PinItem

/*
 * Locked items where the app shows items: the mark in lists, the page and the editor that wait for the code, the menu
 * entries, and the ticks and buttons of Select.
 */

internal object LockGlyphs {
    /** Takes a lock off. */
    val Open: ImageVector by lazy { lucide("lock-open") {
        rect(3f, 11f, 18f, 11f, 2f)
        path("M7 11V7a5 5 0 0 1 9.9-1")
    } }
    /** The keypad's digits change places. */
    val Shuffle: ImageVector by lazy { lucide("shuffle") {
        path("m18 14 4 4-4 4")
        path("m18 2 4 4-4 4")
        path("M2 18h1.973a4 4 0 0 0 3.3-1.7l5.454-8.6a4 4 0 0 1 3.3-1.7H22")
        path("M2 6h1.972a4 4 0 0 1 3.6 2.2")
        path("M22 18h-6.041a4 4 0 0 1-3.3-1.8l-.359-.45")
    } }
}

/** The small padlock of a locked item. The row's own words say "Locked". */
@Composable
internal fun LockMark(modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Icon(PinGlyphs.Padlock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = modifier.size(size))
}

/** The line of a locked item in a list, in place of what it holds. */
@Composable
internal fun LockedLine(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        LockMark(size = 12.dp)
        Text(stringResource(R.string.lock_locked), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1)
    }
}

// The item page

/**
 * [content] for an item that may show: one that isn't locked, or the one that the code opened, with all it holds.
 * Otherwise a page that waits for the code. [active]: this item is the one on screen, not one that is sliding away.
 */
@Composable
internal fun ItemOrLock(item: EntryWithDetails, viewModel: VaultViewModel, active: Boolean, close: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable (EntryWithDetails) -> Unit) {
    val desk = LocalLockDesk.current
    val id = item.entry.id
    val covered = item.entry.isCovered
    val opened = viewModel.locks.opened.value?.takeIf { covered && it.entry.id == id && viewModel.locks.isOpen(id) }
    // The keypad comes by itself as the item is opened. Once it closed again, or was locked here just now, it waits for a tap.
    var asked by remember(id) { mutableStateOf(!covered) }
    LaunchedEffect(id, active, covered, opened == null) {
        if (!covered || !active || asked) return@LaunchedEffect
        asked = true
        if (opened == null) desk?.open(id, item.entry.title, onCancel = close)
    }
    when {
        !covered -> content(item)
        // Not under another app's window, a permission question or the way to the recent apps either.
        opened != null -> Box(Modifier.fillMaxSize().drawnWhile(rememberAppInFront())) { content(opened) }
        else -> Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                BackIcon(close)
                Text(item.entry.title, Modifier.weight(1f).padding(start = 4.dp, end = 12.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            // Not on the way out: an item that was just left closes at once, and its page slides away empty.
            if (active) LockedBody(viewModel, R.string.lock_page_text, R.string.lock_page_text_password, Modifier.weight(1f)) { desk?.open(id, item.entry.title) }
        }
    }
}

/** What stands in the place of a locked item: the mark, one line ([byCode], or [byPassword] when no code opens it now) and the way to open it. */
@Composable
private fun LockedBody(viewModel: VaultViewModel, byCode: Int, byPassword: Int, modifier: Modifier = Modifier, open: () -> Unit) {
    val view by viewModel.locks.view.collectAsStateWithLifecycle()
    val text = stringResource(if (view.need == LockNeed.CODE) byCode else byPassword)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LockBadge(PinGlyphs.Padlock)
        Text(text, Modifier.widthIn(max = 360.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Button(onClick = open, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
            Text(stringResource(if (view.need == LockNeed.CODE) R.string.lock_enter_code else R.string.lock_use_password))
        }
    }
}

/** On an opened item's page: it doesn't stay open. */
@Composable
internal fun LockedAgainChip(entry: VaultEntry, viewModel: VaultViewModel) {
    val view by viewModel.locks.view.collectAsStateWithLifecycle()
    if (!entry.hasLockMark || view.state == LockState.OFF) return
    Surface(shape = NuvoriShapes.Chip, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(PinGlyphs.Padlock, null, Modifier.size(14.dp))
            Text(stringResource(R.string.lock_again_chip), style = MaterialTheme.typography.labelMedium)
        }
    }
}

// The editor

/**
 * True while an editor's fields must not show: they hold a locked item ([id] and [network], a null [id] for a new one),
 * and the app was left since the code was entered. What was typed stays in memory.
 */
@Composable
internal fun rememberEditorShut(viewModel: VaultViewModel, id: String?, type: EntryType, network: String): Boolean {
    // Asked first: it is what draws the editor again when a lock closes or opens.
    val open = viewModel.locks.isOpen(id ?: VaultLocks.NEW_ITEM)
    return !open && viewModel.locks.guards(id, type, network)
}

/** In place of an editor's fields until the code is entered again. [leave] is the editor's own way out, which asks about changes. */
@Composable
internal fun ShutEditor(viewModel: VaultViewModel, id: String?, leave: () -> Unit) {
    val desk = LocalLockDesk.current
    val title = stringResource(R.string.lock_editor_title)
    // The keyboard belongs to a field that isn't there anymore.
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.clearFocus(force = true); keyboard?.hide() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            BackIcon(leave)
            Text(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold)
        }
        LockedBody(viewModel, R.string.lock_editor_text, R.string.lock_editor_text_password, Modifier.weight(1f)) {
            if (id == null) desk?.openDraft(title) else desk?.open(id, title)
        }
    }
}

// Menus

/** "Lock this note" or "Remove lock", for a note, a question or a PIN. Nothing while the lock code is off. */
@Composable
internal fun LockMenuItem(entry: VaultEntry, viewModel: VaultViewModel, closeMenu: () -> Unit) {
    val desk = LocalLockDesk.current ?: return
    if (!LockRules.canLock(entry.type.name)) return
    LockMenuChoice(viewModel, entry.isCovered || entry.hasLockMark, when (entry.type) {
        EntryType.NOTE -> R.string.lock_this_note
        EntryType.QUESTION -> R.string.lock_this_question
        else -> R.string.lock_action
    }, closeMenu, lock = { desk.lock(setOf(entry.id)) }, unlock = { title -> desk.unlock(setOf(entry.id), title) })
}

@Composable
internal fun LockMenuItem(pin: PinItem, viewModel: VaultViewModel, closeMenu: () -> Unit) {
    val desk = LocalLockDesk.current ?: return
    if (!LockRules.canLock(EntryType.PIN.name)) return
    LockMenuChoice(viewModel, pin.locked, R.string.lock_this_pin, closeMenu, lock = { desk.lock(setOf(pin.id)) },
        unlock = { title -> desk.unlock(setOf(pin.id), title) })
}

@Composable
private fun LockMenuChoice(viewModel: VaultViewModel, locked: Boolean, lockLabel: Int, closeMenu: () -> Unit, lock: () -> Unit,
    unlock: (String) -> Unit) {
    val view by viewModel.locks.view.collectAsStateWithLifecycle()
    val question = stringResource(R.string.lock_remove_question)
    if (locked && view.state != LockState.OFF) DropdownMenuItem(text = { Text(stringResource(R.string.lock_remove)) },
        onClick = { closeMenu(); unlock(question) }, leadingIcon = { Icon(LockGlyphs.Open, null, Modifier.size(18.dp)) })
    else if (!locked && view.state == LockState.ON) DropdownMenuItem(text = { Text(stringResource(lockLabel)) },
        onClick = { closeMenu(); lock() }, leadingIcon = { Icon(PinGlyphs.Padlock, null, Modifier.size(18.dp)) })
}

/** Whether [entry]'s menu has a lock entry: rows with nothing to copy still open theirs then. */
@Composable
internal fun hasLockChoice(entry: VaultEntry, viewModel: VaultViewModel?): Boolean {
    if (viewModel == null || LocalLockDesk.current == null || !LockRules.canLock(entry.type.name)) return false
    val view by viewModel.locks.view.collectAsStateWithLifecycle()
    return view.state == LockState.ON || view.state == LockState.UNKNOWN && entry.isCovered
}

// Select

/** What is ticked while a list selects, and how a tap ticks. Null: the lists open their items. */
internal class LockTicks(val selection: LockSelection, val toggle: (String) -> Unit)

internal val LocalLockTicks = compositionLocalOf<LockTicks?> { null }

/** The box of a row while its list selects. The whole row is the button, so the box itself is silent. */
@Composable
internal fun LockTickBox(ticked: Boolean) {
    Box(Modifier.size(36.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) { Checkbox(checked = ticked, onCheckedChange = null) }
}

/** What may be locked on one destination, by ID, and whether it is. */
internal fun lockMarks(entries: List<EntryWithDetails>, pins: List<PinItem>, type: EntryType?): Map<String, Boolean> = buildMap {
    if (type == EntryType.PIN) { if (LockRules.canLock(EntryType.PIN.name)) pins.forEach { put(it.id, it.locked) } }
    else if (type != null && LockRules.canLock(type.name)) entries.forEach { item ->
        if (item.entry.type == type) put(item.entry.id, item.entry.isCovered || item.entry.hasLockMark)
    }
}

/** The title row while a list selects: how many are ticked, and the way out. Back does the same. */
@Composable
internal fun LockSelectTitle(count: Int, modifier: Modifier = Modifier, stop: () -> Unit) {
    BackHandler(onBack = stop)
    Row(modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = stop, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Close, stringResource(R.string.lock_select_stop), Modifier.size(22.dp))
        }
        Text(quantityText(R.plurals.lock_selected, count, count), Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "Lock 3" and "Remove 2 locks" for what is ticked. Each acts on the items that it changes. */
@Composable
internal fun LockSelectActions(selection: LockSelection, marks: Map<String, Boolean>, desk: LockDesk, viewModel: VaultViewModel,
    modifier: Modifier = Modifier, done: () -> Unit) {
    val lock = remember(selection, marks) { selection.toLock(marks) }
    val unlock = remember(selection, marks) { selection.toUnlock(marks) }
    val removeTitle = quantityText(R.plurals.lock_remove_count_question, unlock.size, unlock.size)
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { desk.lock(lock, done) }, enabled = lock.isNotEmpty(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(PinGlyphs.Padlock, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (lock.isEmpty()) stringResource(R.string.lock_action) else stringResource(R.string.lock_count, lock.size), maxLines = 2)
                }
                OutlinedButton(onClick = { desk.unlock(unlock, removeTitle, done) }, enabled = unlock.isNotEmpty(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(LockGlyphs.Open, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (unlock.isEmpty()) stringResource(R.string.lock_remove) else quantityText(R.plurals.lock_remove_count, unlock.size, unlock.size),
                        maxLines = 2, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
