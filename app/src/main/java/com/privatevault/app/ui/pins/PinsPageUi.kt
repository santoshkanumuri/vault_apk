package com.privatevault.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.privatevault.app.controls.FilledTonalButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.pins.PinItem
import com.privatevault.app.pins.PinRules
import com.privatevault.app.search.ListOrder
import com.privatevault.app.search.ListSort
import com.privatevault.app.search.OrderKeys
import com.privatevault.app.search.SearchDoc
import com.privatevault.app.search.SearchKind
import com.privatevault.app.search.SearchWeights
import com.privatevault.app.search.WordSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/*
 * More > PINs: every PIN as a tile, sorted by name. A tile never holds the PIN: it opens the PIN sheet, which asks first.
 */

/** With more PINs than this, a search field stands above them. */
private const val SEARCH_ABOVE = 8

private const val WAITING_CHECK_MILLIS = 5_000L

@Immutable
internal class PinTile(val pin: PinItem, val linked: VaultEntry?) {
    val forCard get() = linked?.type == EntryType.CARD
}

/** [pins] by name, each with what it is linked to; [query] matches its name and the linked item's. */
internal fun pinTiles(pins: List<PinItem>, entries: List<EntryWithDetails>, query: String = ""): List<PinTile> {
    val linkable = entries.filter { it.entry.type == EntryType.CARD || it.entry.type == EntryType.PASSWORD }.associateBy { it.entry.id }
    val words = WordSearch.tokenize(query)
    return ListOrder.sorted(pins, ListSort.NAME) { OrderKeys(it.title, it.updatedAt, false) }
        .map { PinTile(it, linkable[it.linkedId]?.entry) }
        .filter { tile ->
            if (words.isEmpty()) true
            else WordSearch.fold(tile.pin.title + " " + tile.linked?.title.orEmpty()).let { text -> words.all { it in text } }
        }
}

/** What Search everything finds of PINs: their names and what they are linked to. A result opens the PIN sheet, with nothing to copy. */
internal fun pinHits(pins: List<PinItem>, entries: List<EntryWithDetails>): List<SearchHit> = pinTiles(pins, entries).map { tile ->
    val pin = tile.pin
    val linkedTitle = tile.linked?.title.orEmpty()
    SearchHit(
        SearchDoc(SearchKind.PINS, pin.id, pin.title, linkedTitle,
            listOfNotNull(WordSearch.field(pin.title, SearchWeights.TITLE), WordSearch.field(linkedTitle, SearchWeights.ACCOUNT)),
            changedAt = pin.updatedAt),
        SearchTarget.Pin(pin.id), pin = pin, pinLink = tile.linked)
}

/**
 * Why adding a PIN waits (a device still needs the update), or null. While it waits this looks again every few seconds: the
 * other device's update changes nothing else on this page.
 */
@Composable
internal fun rememberPinsWaiting(viewModel: VaultViewModel): String? {
    var line by remember(viewModel) { mutableStateOf(PinRules.waitingLine(viewModel.devicesWithoutPins())) }
    LaunchedEffect(viewModel, line == null) {
        while (line != null) {
            delay(WAITING_CHECK_MILLIS)
            line = PinRules.waitingLine(withContext(Dispatchers.IO) { viewModel.devicesWithoutPins() })
        }
    }
    return line
}

/** [waiting] is why adding waits ([rememberPinsWaiting]). [openItem] shows a linked card or login on its own page. */
@Composable
internal fun PinsPage(pins: List<PinItem>, entries: List<EntryWithDetails>, desk: PinDesk, waiting: String?, openItem: (String, EntryType) -> Unit,
    modifier: Modifier = Modifier) {
    if (pins.isEmpty()) { PinsEmpty(desk, waiting, modifier); return }
    // Only names are searched here, so the words may stay with the screen.
    var query by rememberSaveable { mutableStateOf("") }
    val searches = pins.size > SEARCH_ABOVE
    val tiles = remember(pins, entries, query, searches) { pinTiles(pins, entries, if (searches) query else "") }
    val cards = tiles.filter { it.forCard }
    val others = tiles.filterNot { it.forCard }
    val headed = cards.isNotEmpty() && others.isNotEmpty()
    val cardsTitle = stringResource(R.string.pins_group_cards)
    val othersTitle = stringResource(R.string.pins_group_more)
    BoxWithConstraints(modifier) {
        val columns = (maxWidth / 184.dp).toInt().coerceIn(2, 6)
        LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = searchButtonPadding(24.dp)),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (searches) item(key = "search", span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(query, { query = it.take(100) }, Modifier.widthIn(max = 560.dp).fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.pins_search)) }, leadingIcon = { Icon(NuvoriIcons.Search, null) },
                    trailingIcon = if (query.isEmpty()) null else {
                        { IconButton(onClick = { query = "" }) { Icon(NuvoriIcons.Close, stringResource(R.string.clear_search)) } }
                    }, keyboardOptions = KeyboardOptions(autoCorrect = false, imeAction = ImeAction.Search))
            }
            if (tiles.isEmpty()) item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.pins_no_match), Modifier.fillMaxWidth().padding(vertical = 32.dp), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            pinGroup("cards", cardsTitle.takeIf { headed }, cards, desk, openItem)
            pinGroup("others", othersTitle.takeIf { headed }, others, desk, openItem)
        }
    }
}

private fun LazyGridScope.pinGroup(key: String, title: String?, tiles: List<PinTile>, desk: PinDesk, openItem: (String, EntryType) -> Unit) {
    if (title != null) item(key = "$key-head", span = { GridItemSpan(maxLineSpan) }) {
        Text(title, Modifier.padding(top = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    items(tiles, key = { it.pin.id }) { tile -> PinTileButton(tile, desk, openItem) }
}

/** One tile: the plate, the name and what it is for. All of it is one button; a long press opens the PIN's menu. */
@Composable
private fun PinTileButton(tile: PinTile, desk: PinDesk, openItem: (String, EntryType) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val name = tile.pin.title.ifBlank { stringResource(R.string.pins_pin) }
    val linked = tile.linked?.title?.takeIf { it.isNotBlank() }
    val locked = desk.viewModel.pinNeedsCode(tile.pin)
    val lockedWord = stringResource(R.string.lock_locked)
    val spoken = (if (linked == null) stringResource(R.string.pins_tile_spoken, name)
        else stringResource(R.string.pins_tile_spoken_linked, name, linked)) + if (locked) ". $lockedWord" else ""
    val ticks = LocalLockTicks.current
    val ticked = ticks != null && tile.pin.id in ticks.selection.ticked
    Box(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().clip(PinTileShape).tappable(onLongClickLabel = if (ticks == null) stringResource(R.string.pins_more_actions) else null,
            onLongClick = if (ticks == null) {{ menu = true }} else null,
            onClick = { if (ticks == null) desk.open(tile.pin.id) else ticks.toggle(tile.pin.id) })
            .semantics { contentDescription = spoken; if (ticks != null) selected = ticked }) {
            Column(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
                Box(Modifier.fillMaxWidth()) {
                    PinPlate(tile.pin, tile.linked, Modifier.fillMaxWidth().aspectRatio(WALLET_CARD_RATIO))
                    if (ticks != null) Surface(Modifier.align(Alignment.TopEnd).padding(6.dp), shape = NuvoriShapes.Control,
                        color = MaterialTheme.colorScheme.surface) { LockTickBox(ticked) }
                }
                Text(name, Modifier.padding(start = 2.dp, end = 2.dp, top = 8.dp), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Its line is always there, so the tiles of a row end together.
                if (locked) LockedLine(Modifier.padding(start = 2.dp, end = 2.dp, bottom = 4.dp))
                else Text(linked.orEmpty(), Modifier.padding(start = 2.dp, end = 2.dp, bottom = 4.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        PinMenu(menu, { menu = false }, tile.pin, tile.linked, desk, openItem)
    }
}

@Composable
private fun PinsEmpty(desk: PinDesk, waiting: String?, modifier: Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PinSlots(remember { List(4) { PinSlot.Empty } }, "", Modifier.widthIn(max = 260.dp).padding(bottom = 12.dp).clearAndSetSemantics { },
            maxSlot = 44.dp)
        Text(stringResource(R.string.pins_empty_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(stringResource(R.string.pins_empty_text), Modifier.widthIn(max = 360.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (waiting != null) Text(waiting, Modifier.widthIn(max = 360.dp).padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        else FilledTonalButton(onClick = { desk.add() }, modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp)) {
            Icon(NuvoriIcons.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.pins_add))
        }
    }
}
