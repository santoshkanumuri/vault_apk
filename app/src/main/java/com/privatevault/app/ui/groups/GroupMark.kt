package com.privatevault.app

import android.content.res.Resources
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.groups.GroupContents
import com.privatevault.app.search.ListOrder
import com.privatevault.app.search.ListSort
import com.privatevault.app.search.OrderKeys

/*
 * The pieces every groups screen shares (nuvori-build/groups/DESIGN.md section 3): a group's mark, made of what's in
 * it, the line that counts its items, and the chips an item's page shows. Nuvori for Windows draws the same.
 */

/** The item kinds in the order a group shows them ([GroupContents.KIND_ORDER]). */
internal val GROUP_KINDS: List<EntryType> = EntryType.entries.sortedBy { GroupContents.rank(it.name) }

/** The heading and the filter chip of a kind: "Passwords", "Other cards". */
internal val EntryType.groupLabelRes: Int get() =
    if (this == EntryType.PASS) R.string.groups_section_other_cards else searchKind.labelRes

/** Every group's items by group id, in a group's order. One pass; remember it per change of [entries], not per group. */
internal fun groupMembers(entries: List<EntryWithDetails>): Map<String, List<EntryWithDetails>> =
    GroupContents.members(entries, { item -> item.groups.filter { it.folderType == null }.map { it.id } }) { item ->
        GroupContents.Keys(item.entry.type.name, item.entry.title, item.entry.favorite)
    }

/** Groups by name, as the lists sort names. */
internal fun groupsByName(groups: List<VaultGroup>): List<VaultGroup> =
    ListOrder.sorted(groups, ListSort.NAME) { OrderKeys(it.name, 0L, false) }

private fun groupCountPlural(type: EntryType): Int = when (type) {
    EntryType.CARD -> R.plurals.cw_card_count
    EntryType.PASS -> R.plurals.groups_count_other_cards
    else -> countPlurals(type).first
}

/** "1 card · 2 passwords · 1 code", or "No items yet". */
internal fun groupCountLine(resources: Resources, members: List<EntryWithDetails>): String {
    if (members.isEmpty()) return resources.getString(R.string.groups_no_items)
    val counts = members.groupingBy { it.entry.type }.eachCount()
    return GROUP_KINDS.mapNotNull { type ->
        counts[type]?.let { count -> resources.getQuantityString(groupCountPlural(type), count, count) }
    }.joinToString(" · ")
}

@Composable
internal fun rememberGroupCountLine(members: List<EntryWithDetails>): String {
    // Read again after a language change.
    val configuration = LocalConfiguration.current
    val resources = LocalContext.current.resources
    return remember(members, configuration, resources) { groupCountLine(resources, members) }
}

/** A name keeps to one line, and may use two where a large font would cut it short. */
@Composable
internal fun groupNameLines(): Int = if (LocalDensity.current.fontScale >= 1.3f) 2 else 1

/**
 * A group's picture: its first items' own pictures ([members], in a group's order), one centred, two in a row, or up to
 * four in a square. Empty: the group icon. Decorative, so screen readers never hear it.
 */
@Composable
internal fun GroupMark(members: List<EntryWithDetails>, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(modifier.size(size).clip(shape).background(scheme.surfaceContainerHigh).border(1.dp, scheme.hairline, shape)
        .clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        if (members.isEmpty()) Icon(NuvoriIcons.Layers, contentDescription = null, tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(size * .5f))
        // A picture, so the letters in it follow its size: not the font size, and not the text around it's line height.
        else CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f),
            LocalTextStyle provides LocalTextStyle.current.copy(lineHeight = TextUnit.Unspecified)) {
            if (members.size == 1) EntryLeading(members.first().entry, size = size * .6f)
            else {
                val cell = if (size >= 56.dp) 20.dp else if (size >= 44.dp) 16.dp else 13.dp
                val gap = if (size >= 44.dp) 3.dp else 2.dp
                Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                    members.take(4).chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                            row.forEach { item -> key(item.entry.id) { EntryLeading(item.entry, size = cell) } }
                            if (row.size == 1) Spacer(Modifier.size(cell))
                        }
                    }
                }
            }
        }
    }
}

/** A section's caption, as Settings and the lists have it, with how many items follow. */
@Composable
internal fun GroupCaption(text: String, count: Int?, modifier: Modifier = Modifier) {
    val spoken = if (count == null) text else stringResource(R.string.groups_section_spoken, text, count)
    Row(modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp)
        .clearAndSetSemantics { heading(); contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        if (count != null) Text(count.toString(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A group on an item's page. A tap opens the group's page. 32 dp to look at, 48 dp to touch, like a tag. */
@Composable
internal fun GroupChip(name: String, onClick: (() -> Unit)?) =
    ItemPlaceChip(name, NuvoriIcons.Layers, stringResource(R.string.groups_open, name), onClick = onClick)

/** The folder on an item's page. A tap opens its list with the folder chosen. */
@Composable
internal fun FolderChip(name: String, onClick: (() -> Unit)?) =
    ItemPlaceChip(name, NuvoriIcons.Folder, stringResource(R.string.groups_open_folder, name), onClick = onClick)

/** After an item's groups: opens the chooser. */
@Composable
internal fun ChangeGroupsChip(onClick: () -> Unit) = ItemPlaceChip(stringResource(R.string.groups_add_to_group), NuvoriIcons.Add,
    spoken = stringResource(R.string.groups_change), outlined = true, onClick = onClick)

/** A group chosen in an editor. A tap takes it out. */
@Composable
internal fun RemovableGroupChip(name: String, onRemove: () -> Unit) = ItemPlaceChip(name, NuvoriIcons.Layers,
    spoken = stringResource(R.string.groups_remove_from, name), removable = true, onClick = onRemove)

/** [spoken] names the whole button for screen readers. Without [onClick] the chip is a plain label. */
@Composable
private fun ItemPlaceChip(name: String, icon: ImageVector, spoken: String, outlined: Boolean = false, removable: Boolean = false,
    onClick: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    val shape = NuvoriShapes.Chip
    val interaction = remember { MutableInteractionSource() }
    val look = if (outlined) Modifier.border(1.dp, scheme.outline, shape) else Modifier.background(scheme.surfaceContainerHigh)
    val chip: @Composable (Modifier) -> Unit = { inner ->
        Row(Modifier.clip(shape).then(look).then(inner).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
            Text(name, Modifier.widthIn(max = 260.dp), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant,
                maxLines = groupNameLines(), overflow = TextOverflow.Ellipsis)
            if (removable) Icon(NuvoriIcons.Close, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
    }
    if (onClick == null) { chip(Modifier); return }
    Box(Modifier.heightIn(min = 48.dp)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = spoken }, contentAlignment = Alignment.Center) {
        chip(Modifier.indication(interaction, LocalIndication.current).clearAndSetSemantics { })
    }
}
