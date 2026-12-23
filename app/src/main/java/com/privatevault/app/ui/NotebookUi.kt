@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.privatevault.app

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.lock.isCovered
import com.privatevault.app.notes.NotebookList

/*
 * The Notes list as a notebook (NOTE-4): pinned notes in their own group on top, then the rest in the chosen order;
 * each row shows its title, when it changed and two lines of its text, and "4 of 12" on a checklist. Nuvori for
 * Windows draws the same row (src/pages/notes/NoteRows.tsx).
 */

/** The words above each group of the Notes list: "Pinned" and "Notes". */
internal class NotebookLabels(val pinned: String, val others: String)

/**
 * The Notes list's rows: with pinned notes, a "Pinned" group and a "Notes" group, each in its own card; with none, one
 * card without a heading. [visible] is already filtered and sorted. [now] dates the rows ("2 days ago").
 */
internal fun LazyListScope.notebookItems(visible: List<EntryWithDetails>, labels: NotebookLabels, selectedId: String?,
    now: Long, copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit, select: (String) -> Unit) {
    val (pinned, others) = NotebookList.pinnedFirst(visible) { it.entry.favorite }
    if (pinned.isNotEmpty()) {
        item(key = "notebook-heading-pinned") { NotebookHeading(labels.pinned, first = true) }
        notebookGroup(pinned, selectedId, now, copy, authenticate, select)
        if (others.isNotEmpty()) item(key = "notebook-heading-others") { NotebookHeading(labels.others, first = false) }
    }
    notebookGroup(others, selectedId, now, copy, authenticate, select)
}

private fun LazyListScope.notebookGroup(rows: List<EntryWithDetails>, selectedId: String?, now: Long,
    copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit, select: (String) -> Unit) {
    itemsIndexed(rows, key = { _, item -> item.entry.id }) { position, item ->
        NoteRowWithActions(item, position, rows.size, item.entry.id == selectedId, now, copy, authenticate,
            Modifier.animateItemPlacement()) { select(item.entry.id) }
    }
}

/** The one heading style of lists and Settings: a small label in the accent colour. */
@Composable
private fun NotebookHeading(text: String, first: Boolean) {
    Text(text, Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = if (first) 4.dp else 16.dp, bottom = 6.dp)
        .semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

/** A note row whose long-press offers Copy note, as every other list row does. */
@Composable
private fun NoteRowWithActions(item: EntryWithDetails, index: Int, count: Int, selected: Boolean, now: Long,
    copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit, modifier: Modifier = Modifier, open: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val actions = remember(item.entry) { copyActions(item.entry, copy, authenticate) }
    val locks = LocalLockDesk.current?.viewModel?.takeIf { hasLockChoice(item.entry, it) }
    Box(modifier) {
        NoteListRow(item, index, count, open, selected = selected, now = now,
            onLongClick = if (actions.isEmpty() && locks == null) null else {{ menu = true }})
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            actions.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; action() },
                    leadingIcon = { Icon(NuvoriIcons.Copy, null, Modifier.size(18.dp)) })
            }
            if (locks != null) LockMenuItem(item.entry, locks) { menu = false }
        }
    }
}

/**
 * One note in the notebook: its picture, title, then "2 days ago" and up to two lines of its text, and "4 of 12" when
 * it has a checklist. Drawn as one segment of a grouped 12dp card, like [EntryListRow].
 */
@Composable
internal fun NoteListRow(item: EntryWithDetails, index: Int, count: Int, onClick: () -> Unit, modifier: Modifier = Modifier,
    selected: Boolean = false, now: Long = System.currentTimeMillis(), onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String = "Copy options") {
    val scheme = MaterialTheme.colorScheme
    val entry = item.entry
    val preview = remember(entry.notes) { NotebookList.preview(entry.notes) }
    val progress = remember(entry.notes) { NotebookList.checklistProgress(entry.notes) }
    val ticks = LocalLockTicks.current
    val ticked = ticks != null && entry.id in ticks.selection.ticked
    val locked = entry.isCovered
    val container = if (if (ticks == null) selected else ticked) scheme.primaryContainer.copy(alpha = .55f) else scheme.raised
    val title = entry.title.ifBlank { "Untitled" }
    val changed = ago(entry.updatedAt, now)
    val description = listOfNotNull(
        stringResource(R.string.notebook_row_spoken, title),
        if (entry.favorite) stringResource(R.string.notebook_pinned) else null,
        progress?.let { stringResource(R.string.notebook_progress_spoken, it.done, it.total) },
        if (locked) stringResource(R.string.lock_locked) else null,
    ).joinToString(". ")
    val line = buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(changed) }
        if (preview.isNotEmpty()) { append("  "); append(preview) }
    }
    Row(
        modifier.fillMaxWidth()
            .groupedSegment(index, count, container, scheme.hairline)
            .clip(segmentShape(index, count))
            .tappable(onLongClick = onLongClick.takeIf { ticks == null }, onLongClickLabel = if (onLongClick != null && ticks == null) onLongClickLabel else null,
                pressedScale = .985f, onClick = { if (ticks == null) onClick() else ticks.toggle(entry.id) })
            .semantics { contentDescription = description; if (ticks != null) this.selected = ticked }
            .heightIn(min = 60.dp)
            .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ticks == null) EntryLeading(entry) else LockTickBox(ticked)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (locked) LockedLine()
            else Text(line, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        // Spoken with the row ("4 of 12 checked"), so the short form stays silent.
        if (progress != null) Text(stringResource(R.string.notebook_progress, progress.done, progress.total),
            Modifier.padding(start = 8.dp).clearAndSetSemantics { }, color = scheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium, maxLines = 1)
        Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant.copy(alpha = .7f),
            modifier = Modifier.padding(start = 4.dp).size(18.dp))
    }
}

/** "All tags ▾": every tag on a note, with its count; choosing one shows only the notes that carry it. */
@Composable
internal fun TagMenuChip(tags: List<NotebookList.TagCount>, selected: String?, onTag: (String?) -> Unit) {
    val all = stringResource(R.string.notebook_all_tags)
    FilterMenuChip(stringResource(R.string.notebook_filter_tag), selected ?: all, selected != null) { close ->
        FilterMenuChoice(all, selected == null, { close(); onTag(null) })
        tags.forEach { tag ->
            FilterMenuChoice(tag.tag, selected.equals(tag.tag, ignoreCase = true), { close(); onTag(tag.tag) },
                trailing = tag.count.toString())
        }
    }
}

/**
 * A tag on an item's page. A tap opens Search everything with the tag typed in, the one rule for tag chips on every
 * item (FIND-1). Without [onClick] it is a plain label. 32 dp to look at, 48 dp to touch.
 */
@Composable
internal fun TagChip(name: String, onClick: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    val shape = NuvoriShapes.Chip
    val interaction = remember { MutableInteractionSource() }
    val spoken = stringResource(R.string.notebook_search_tag, name)
    val chip: @Composable (Modifier) -> Unit = { inner ->
        Row(Modifier.clip(shape).background(scheme.surfaceContainerHigh).then(inner).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(NuvoriIcons.Tag, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
            Text(name, style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
        }
    }
    if (onClick == null) { chip(Modifier); return }
    Box(Modifier.heightIn(min = 48.dp)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClickLabel = spoken, onClick = onClick),
        contentAlignment = Alignment.Center) {
        chip(Modifier.indication(interaction, LocalIndication.current))
    }
}
