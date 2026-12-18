@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// The pieces every Settings page is built from (plan: one row per setting, the longer text behind (i)).
// A row is a leading icon, a title, at most one short supporting line, and one trailing element.

/** The longer explanation of a setting, shown in a sheet from an (i) button. Paragraphs are split by a blank line. */
internal data class SettingsInfo(val title: String, val text: String)

/** A small (i) button that opens [info] in a bottom sheet. 48 dp touch target, 20 dp icon. */
@Composable
internal fun InfoButton(info: SettingsInfo, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = modifier) {
        Icon(NuvoriIcons.Info, contentDescription = stringResource(R.string.settings_kit_more_about, info.title),
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
    if (open) InfoSheet(info) { open = false }
}

/** The sheet behind an (i) button: a heading and the text. Swipe down, tap outside or Back closes it. */
@Composable
internal fun InfoSheet(info: SettingsInfo, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = NuvoriShapes.Sheet, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(info.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { heading() })
            info.text.split("\n\n").forEach { paragraph ->
                Text(paragraph, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A titled group of rows in one card. Put [SettingsRowDivider] between rows. */
@Composable
internal fun SettingsGroup(title: String?, modifier: Modifier = Modifier, info: SettingsInfo? = null,
    rows: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) Row(Modifier.fillMaxWidth().heightIn(min = if (info != null) 48.dp else 24.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            if (info != null) InfoButton(info)
        }
        HairlineCard(Modifier.fillMaxWidth()) { Column(content = rows) }
    }
}

/** The inset line between two rows of a [SettingsGroup]. */
@Composable
internal fun SettingsRowDivider(inset: Boolean = true) {
    HorizontalDivider(Modifier.padding(start = if (inset) 66.dp else 0.dp), color = MaterialTheme.colorScheme.hairline)
}

/** What a [SettingsRow] shows at its end. */
internal sealed interface RowEnd {
    /** Opens a page in Settings. */
    data object Chevron : RowEnd
    /** Leaves Nuvori (Android settings, another app). */
    data object External : RowEnd
    /** Runs an action or opens a dialog; the row itself is the button. */
    data object Action : RowEnd
    /** The current value, then a chevron when the row opens a page or a choice. */
    data class Value(val text: String, val chevron: Boolean = true) : RowEnd
    /** A coloured status, for states that need attention. */
    data class Chip(val kind: StatusKind, val label: String, val chevron: Boolean = true) : RowEnd
}

private val RowMinHeight = 56.dp

/**
 * One setting or link: icon, title, an optional short line, and [end]. The whole row is the tap target.
 * [danger] colours it red (destructive actions go last on a page and confirm first). A disabled row keeps
 * its supporting line readable, because that line usually says why it is disabled.
 */
@Composable
internal fun SettingsRow(title: String, onClick: (() -> Unit)?, modifier: Modifier = Modifier, icon: ImageVector? = null,
    supporting: String? = null, end: RowEnd = RowEnd.Chevron, info: SettingsInfo? = null, enabled: Boolean = true,
    danger: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val titleColor = when {
        !enabled -> scheme.onSurface.copy(alpha = .38f)
        danger -> scheme.error
        else -> Color.Unspecified
    }
    val tap = if (onClick != null && enabled) Modifier.tappable(pressedScale = .99f, onClick = onClick) else Modifier
    Row(modifier.fillMaxWidth().heightIn(min = RowMinHeight).then(tap)
        .padding(start = 16.dp, end = if (info != null) 4.dp else 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (icon != null) {
            if (danger) Icon(icon, contentDescription = null, tint = if (enabled) scheme.error else titleColor,
                modifier = Modifier.padding(horizontal = 8.dp).size(20.dp))
            else SettingsIconBadge(icon)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        RowEndContent(end, enabled)
        if (info != null) InfoButton(info)
    }
}

@Composable
private fun RowEndContent(end: RowEnd, enabled: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant.let { if (enabled) it else it.copy(alpha = .38f) }
    when (end) {
        RowEnd.Action -> Unit
        RowEnd.Chevron -> Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = muted, modifier = Modifier.size(18.dp))
        RowEnd.External -> Icon(NuvoriIcons.ExternalLink, contentDescription = stringResource(R.string.settings_kit_opens_outside),
            tint = muted, modifier = Modifier.size(18.dp))
        is RowEnd.Value -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(end.text, style = MaterialTheme.typography.bodyMedium, color = muted, maxLines = 1)
            if (end.chevron) Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = muted, modifier = Modifier.size(18.dp))
        }
        is RowEnd.Chip -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusChip(end.kind, end.label)
            if (end.chevron) Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = muted, modifier = Modifier.size(18.dp))
        }
    }
}

/** An on/off setting as a row: icon, title, an optional short line, the switch, and (i). The whole row toggles. */
@Composable
internal fun SettingsToggleRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier,
    icon: ImageVector? = null, supporting: String? = null, info: SettingsInfo? = null, enabled: Boolean = true) {
    Row(modifier.fillMaxWidth().heightIn(min = RowMinHeight)
        .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
        .padding(start = 16.dp, end = if (info != null) 4.dp else 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (icon != null) SettingsIconBadge(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f))
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        if (info != null) InfoButton(info)
    }
}

/** One option of a [SettingsChoiceRow]. [supporting] is an optional short line under the label in the dialog. */
internal data class SettingsChoice<T>(val value: T, val label: String, val supporting: String? = null)

/**
 * A single choice as a row that shows the current value and opens a dialog with the options, instead of a
 * radio list on the page. [note] is one line shown in the dialog under the options (a consequence to know).
 */
@Composable
internal fun <T> SettingsChoiceRow(title: String, selected: T, choices: List<SettingsChoice<T>>, onSelect: (T) -> Unit,
    modifier: Modifier = Modifier, icon: ImageVector? = null, supporting: String? = null, info: SettingsInfo? = null,
    note: String? = null, enabled: Boolean = true) {
    var open by rememberSaveable { mutableStateOf(false) }
    val current = choices.firstOrNull { it.value == selected }?.label ?: stringResource(R.string.settings_kit_custom)
    SettingsRow(title, onClick = { open = true }, modifier = modifier, icon = icon, supporting = supporting,
        end = RowEnd.Value(current, chevron = false), info = info, enabled = enabled)
    if (open) SettingsChoiceDialog(title, selected, choices, note, onDismiss = { open = false }) { value ->
        open = false
        if (value != selected) onSelect(value)
    }
}

/** The dialog of a [SettingsChoiceRow]: tap an option to choose it and close. */
@Composable
internal fun <T> SettingsChoiceDialog(title: String, selected: T, choices: List<SettingsChoice<T>>, note: String? = null,
    onDismiss: () -> Unit, onSelect: (T) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(Modifier.selectableGroup()) {
                    choices.forEach { choice ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(choice.value == selected, role = Role.RadioButton, onClick = { onSelect(choice.value) }),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = choice.value == selected, onClick = null)
                            Column(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp)) {
                                Text(choice.label, style = MaterialTheme.typography.bodyLarge)
                                if (choice.supporting != null) Text(choice.supporting, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

/** A short line under a group, kept in view (a warning, or why something is off). */
@Composable
internal fun SettingsNote(text: String, modifier: Modifier = Modifier, warning: Boolean = false) {
    Text(text, modifier = modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall,
        color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}
