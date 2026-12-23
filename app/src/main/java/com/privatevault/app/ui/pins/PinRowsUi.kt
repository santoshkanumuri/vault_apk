package com.privatevault.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.pins.PinItem
import com.privatevault.app.pins.PinRules
import com.privatevault.app.search.ListOrder
import com.privatevault.app.search.ListSort
import com.privatevault.app.search.OrderKeys

/*
 * PINs on the page of the card or login they belong to: a masked row each, with Show (the PIN sheet) and Copy, which both
 * ask first. The rows never hold a PIN.
 */

/** The PINs of one item as its page lists them: the one that is simply its "PIN" first, the others by name. */
internal fun linkedPins(pins: List<PinItem>, itemId: String, itemTitle: String): List<PinItem> =
    ListOrder.sorted(pins.filter { it.linkedId == itemId }, ListSort.NAME) { OrderKeys(it.title, it.updatedAt, false) }
        .sortedByDescending { PinRules.label(it.title, itemTitle) == PinRules.TYPE }

/** The PINs linked to [item] ([linkedPins]). */
@Composable
internal fun rememberLinkedPins(viewModel: VaultViewModel, item: VaultEntry): List<PinItem> {
    val pins by viewModel.pins.collectAsStateWithLifecycle()
    return remember(pins, item.id, item.title) { linkedPins(pins, item.id, item.title) }
}

/** How many rows [CardPinRows] draws: one per PIN, or the quiet "Add PIN". */
internal fun cardPinRowCount(pins: List<PinItem>): Int = maxOf(1, pins.size)

/** A card's PINs inside its grouped details, at rows [first] and on of [count]. */
@Composable
internal fun CardPinRows(card: VaultEntry, pins: List<PinItem>, desk: PinDesk, first: Int, count: Int) {
    val scheme = MaterialTheme.colorScheme
    if (pins.isEmpty()) Row(Modifier.fillMaxWidth().groupedSegment(first, count, scheme.raised, scheme.hairline)
        .clickable(role = Role.Button) { desk.add(card.id, card.title) }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(NuvoriIcons.Add, null, Modifier.size(20.dp), tint = scheme.primary)
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.pins_add), style = MaterialTheme.typography.bodyLarge, color = scheme.primary)
    }
    pins.forEachIndexed { index, pin ->
        PinRow(pin, card.title, desk, Modifier.groupedSegment(first + index, count, scheme.raised, scheme.hairline).heightIn(min = 64.dp))
    }
}

/** One PIN's row: how it is called on this page, four dots whatever its length, Show and Copy. */
@Composable
internal fun PinRow(pin: PinItem, linkedTitle: String, desk: PinDesk, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val label = PinRules.label(pin.title, linkedTitle)
    val hidden = stringResource(R.string.pins_hidden_spoken)
    Row(Modifier.fillMaxWidth().then(modifier).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            Text("•".repeat(PinRules.MASKED_SLOTS), Modifier.semantics { contentDescription = hidden }, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodyLarge)
        }
        IconButton(onClick = { desk.open(pin.id) }, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Eye, stringResource(R.string.pins_show_named, label), Modifier.size(20.dp))
        }
        IconButton(onClick = { desk.ask(pin.id, copy = true) }, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Copy, stringResource(R.string.pins_copy_named, label), Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
        }
    }
}

/** "Add PIN" in a card's or login's menu; nothing for other items. */
@Composable
internal fun AddPinMenuItem(entry: VaultEntry, closeMenu: () -> Unit) {
    val desk = LocalPinDesk.current ?: return
    if (entry.type != EntryType.CARD && entry.type != EntryType.PASSWORD) return
    DropdownMenuItem(text = { Text(stringResource(R.string.pins_add)) }, onClick = { closeMenu(); desk.add(entry.id, entry.title) },
        leadingIcon = { Icon(PinGlyphs.Keypad, null, Modifier.size(18.dp)) })
}

/** What deleting an item says, with what happens to its PINs. */
@Composable
internal fun deleteItemText(viewModel: VaultViewModel, item: VaultEntry): String {
    val pins = rememberLinkedPins(viewModel, item).size
    val text = stringResource(R.string.sc_delete_item_text)
    return if (pins == 0) text else text + " " + quantityText(R.plurals.pins_item_deleted, pins, pins)
}
