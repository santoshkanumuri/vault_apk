package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.unit.dp

// Small pieces the rebuilt Settings pages share, on top of SettingsKit.kt.

/** A row whose tap opens [info] in a sheet: for an explanation that is a topic of its own ("How watch sync works"). */
@Composable
internal fun SettingsInfoRow(info: SettingsInfo, modifier: Modifier = Modifier, icon: ImageVector? = NuvoriIcons.Info,
    supporting: String? = null) {
    var open by rememberSaveable { mutableStateOf(false) }
    SettingsRow(info.title, onClick = { open = true }, modifier = modifier, icon = icon, supporting = supporting, end = RowEnd.Action)
    if (open) InfoSheet(info) { open = false }
}

/**
 * A row that shows or hides the content under it (a group of less used things, such as troubleshooting logs).
 * [expanded] and [onToggle] belong to the caller, so the content can sit outside the row's group.
 */
@Composable
internal fun SettingsExpanderRow(title: String, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier,
    icon: ImageVector? = null, supporting: String? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).tappable(pressedScale = .99f, onClick = onToggle)
        .semantics(mergeDescendants = true) {
            role = Role.Button
            if (expanded) collapse { onToggle(); true } else expand { onToggle(); true }
        }
        .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (icon != null) SettingsIconBadge(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) Text(supporting, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(if (expanded) NuvoriIcons.ChevronUp else NuvoriIcons.ChevronDown, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

/** Paragraphs for an (i) sheet, from several texts. */
internal fun infoText(vararg parts: String): String = parts.filter { it.isNotBlank() }.joinToString("\n\n")
