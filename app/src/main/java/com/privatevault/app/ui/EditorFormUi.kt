@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.privatevault.app

import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.privatevault.app.controls.Button
import com.privatevault.app.data.VaultGroup

/*
 * The pieces every add and edit screen is built from (cards, passwords, codes, security questions, autofill details
 * and notes), so they all read the same way: a top bar with back, the title and Save; titled sections of fields,
 * each with an optional (i); and a row that folds the extras away under More details.
 */

/**
 * Back, the screen's title read as a heading, and Save: the screen's one main action, always in reach (also above
 * the keyboard and a note's formatting bar). [saveLabel] is what TalkBack reads, such as "Save password".
 */
@Composable
internal fun EditorTopBar(title: String, saveLabel: String, saveEnabled: Boolean, onSave: () -> Unit, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        BackIcon(onBack)
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Button(onClick = onSave, enabled = saveEnabled, contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.heightIn(min = 40.dp).semantics { contentDescription = saveLabel }) {
            Icon(NuvoriIcons.Check, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.save), maxLines = 1)
        }
    }
}

/** A titled group of fields, its title read as a heading. [info] puts an (i) beside the title for the longer text. */
@Composable
internal fun EditorSection(title: String, modifier: Modifier = Modifier, info: SettingsInfo? = null,
    content: @Composable ColumnScope.() -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = if (info != null) 48.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary)
            if (info != null) InfoButton(info)
        }
        content()
    }
}

/** A row that opens and closes what's under it: a title, a line on what's inside, and a chevron. */
@Composable
internal fun FoldRow(title: String, hint: String, open: Boolean, openLabel: String, closedLabel: String, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(NuvoriShapes.Control)
        .border(1.dp, MaterialTheme.colorScheme.hairline, NuvoriShapes.Control)
        .clickable(onClickLabel = if (open) openLabel else closedLabel, role = Role.Button, onClick = onToggle)
        .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(if (open) NuvoriIcons.ChevronUp else NuvoriIcons.ChevronDown, null)
    }
}

/** What a [FoldRow] opens, sliding in (or simply appearing when animations are reduced). */
@Composable
internal fun FoldBody(open: Boolean, reduceMotion: Boolean, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(open,
        enter = if (reduceMotion) fadeIn(snap()) else expandVertically() + fadeIn(),
        exit = if (reduceMotion) fadeOut(snap()) else shrinkVertically() + fadeOut()) {
        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** More details: the extras every item can have, folded away until wanted. */
@Composable
internal fun MoreDetails(open: Boolean, hint: String, reduceMotion: Boolean, onToggle: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column {
        FoldRow(stringResource(R.string.ef_more_details), hint, open, stringResource(R.string.ef_more_details_open),
            stringResource(R.string.ef_more_details_closed), onToggle)
        FoldBody(open, reduceMotion, content)
    }
}

/** A full-width Save button for the end of a form, the same action as Save in the top bar. */
@Composable
internal fun EditorSaveButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Icon(NuvoriIcons.Check, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

/** Groups to link an item to, each a 48 dp row with a checkbox. Nothing when there are none. */
@Composable
internal fun GroupChecks(groups: List<VaultGroup>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    if (groups.isEmpty()) return
    Column {
        Text(stringResource(R.string.groups), style = MaterialTheme.typography.labelLarge)
        groups.forEach { group ->
            val checked = group.id in selected
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(checked, role = Role.Checkbox) { onChange(if (checked) selected - group.id else selected + group.id) },
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked, null)
                Text(group.name)
            }
        }
    }
}

/**
 * The one folder an item sits in, or none: chips that wrap onto more lines rather than scroll sideways. [allGroups]
 * tells folders from plain groups, so choosing a folder leaves the item's groups as they are.
 */
@Composable
internal fun FolderChoice(folders: List<VaultGroup>, allGroups: List<VaultGroup>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    if (folders.isEmpty()) return
    val folderIds = remember(allGroups) { allGroups.filter { it.folderType != null }.mapTo(HashSet()) { it.id } }
    val withoutFolder = selected.filterNot { it in folderIds }.toSet()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.ef_folder), style = MaterialTheme.typography.labelLarge)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = selected.none { it in folderIds }, onClick = { onChange(withoutFolder) },
                label = { Text(stringResource(R.string.none)) })
            folders.forEach { folder ->
                FilterChip(selected = folder.id in selected, onClick = { onChange(withoutFolder + folder.id) },
                    label = { Text(folder.name) },
                    leadingIcon = { Icon(NuvoriIcons.Folder, null, Modifier.size(16.dp)) })
            }
        }
    }
}

/** True while TalkBack or another touch-exploration service is on: then focus never jumps on by itself. */
@Composable
internal fun rememberTouchExploring(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
            .getOrDefault(false)
    }
}
