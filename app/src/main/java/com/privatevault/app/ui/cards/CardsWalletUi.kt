@file:OptIn(ExperimentalFoundationApi::class)

package com.privatevault.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.privatevault.app.cards.CardGroup
import com.privatevault.app.cards.Renewal
import com.privatevault.app.cards.RenewalMatch
import com.privatevault.app.cards.WalletCard
import com.privatevault.app.cards.WalletLine
import com.privatevault.app.cards.cardGroup
import com.privatevault.app.cards.expiresThisMonth
import com.privatevault.app.cards.networkWord
import com.privatevault.app.cards.renewalOf
import com.privatevault.app.cards.renewedFrom
import com.privatevault.app.cards.walletFilterMatches
import com.privatevault.app.cards.walletGroups
import com.privatevault.app.cards.walletLine
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.CardKind
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import java.time.LocalDate

/*
 * The Cards destination as a calm wallet (Cards design, concept A): faces at true proportions in three quiet groups,
 * In use, Expiring soon and Expired, with each expired card pointing to the card that renewed it. Compact shows rows.
 * Nothing here reads or shows the security code except through the fingerprint gate.
 */

/** The fields the wallet rules read. The security code is never one of them. */
internal fun VaultEntry.walletCard(): WalletCard =
    WalletCard(id, title, primaryValue, secondaryValue, tertiaryValue, network)

/** Today's date, read again whenever the app comes back, so a card moves to Expired on the right day. */
@Composable
internal fun rememberWalletToday(): LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) today = LocalDate.now() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return today
}

/** A plural from this feature's strings. */
@Composable
internal fun walletPlural(id: Int, count: Int, vararg args: Any): String {
    @Suppress("UNUSED_VARIABLE") val configuration = LocalConfiguration.current // read again after a language change
    return LocalContext.current.resources.getQuantityString(id, count, *args)
}

/** "Visa credit", "credit" when the network is unknown. */
@Composable
internal fun walletTypeWords(entry: VaultEntry): String = listOf(
    networkWord(displayNetwork(entry)),
    stringResource(if (entry.cardKind == CardKind.DEBIT) R.string.cw_kind_word_debit else R.string.cw_kind_word_credit),
).filter { it.isNotBlank() }.joinToString(" ")

/** The spoken label of a face or row: its name, type, last digits, status and renewal, as one sentence. */
@Composable
internal fun walletCardLabel(entry: VaultEntry, today: LocalDate, renewal: Renewal?, replaces: WalletCard?,
    kept: Boolean = false): String {
    val last = entry.primaryValue.filter(Char::isDigit).takeLast(4)
    val type = walletTypeWords(entry)
    val expiry = entry.tertiaryValue.trim()
    val parts = mutableListOf(
        entry.title.ifBlank { stringResource(R.string.cw_face_untitled) },
        if (last.isEmpty()) stringResource(R.string.cw_label_type, type) else stringResource(R.string.cw_label_type_ending, type, last),
    )
    if (expiry.isNotEmpty()) parts += when {
        cardGroup(expiry, today) == CardGroup.EXPIRED -> stringResource(R.string.cw_label_expired, displayExpiry(expiry))
        expiresThisMonth(expiry, today) -> stringResource(R.string.cw_label_expires_this_month)
        else -> stringResource(R.string.cw_label_expires, displayExpiry(expiry))
    }
    if (renewal != null) parts += stringResource(R.string.cw_label_replaced_by, displayExpiry(renewal.card.expiry))
    if (replaces != null) parts += stringResource(R.string.cw_label_replaces, displayExpiry(replaces.expiry))
    if (kept) parts += stringResource(R.string.cw_label_kept)
    if (entry.favorite) parts += stringResource(R.string.cw_label_favorite)
    return parts.joinToString(", ")
}

/** Why a card counts as the renewal: "Same number, new expiry 10/31". */
@Composable
internal fun renewalReason(renewal: Renewal): String {
    val expiry = displayExpiry(renewal.card.expiry)
    return stringResource(when (renewal.match) {
        RenewalMatch.SAME_NUMBER -> R.string.cw_reason_same_number
        RenewalMatch.SAME_LAST_FOUR -> R.string.cw_reason_same_last_four
        RenewalMatch.SAME_NAME -> R.string.cw_reason_same_name
    }, expiry)
}

/** Everything a gallery item needs, worked out once per change of the cards, the date or this phone's choices. */
private class WalletView(
    val byId: Map<String, EntryWithDetails>,
    val renewals: Map<String, Renewal>,
    val replaces: Map<String, WalletCard>,
    val kept: Set<String>,
    val today: LocalDate,
    val selectedId: String?,
    val compact: Boolean,
    val columns: Int,
    val reduceMotion: Boolean,
    val select: (String) -> Unit,
    val copy: (String, String) -> Unit,
    val authenticate: (() -> Unit) -> Unit,
)

@Composable
internal fun CardsWallet(
    entries: List<EntryWithDetails>,
    listState: LazyListState,
    selectedId: String?,
    select: (String) -> Unit,
    copy: (String, String) -> Unit,
    authenticate: (() -> Unit) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = rememberCardWalletPrefs()
    val today = rememberWalletToday()
    val reduceMotion = rememberReduceMotion()
    var filter by rememberSaveable { mutableStateOf("") }
    var keptOpen by rememberSaveable { mutableStateOf(false) }
    val kept = prefs.kept
    val notReplacement = prefs.notReplacement
    val byId = remember(entries) { entries.associateBy { it.entry.id } }
    val cards = remember(entries) { entries.map { it.entry.walletCard() } }
    // Renewals are found among every card, so a filter never breaks the link between an old card and its new one.
    val renewals = remember(cards, today, notReplacement) {
        cards.mapNotNull { card -> renewalOf(card, cards, today, notReplacement)?.let { card.id to it } }.toMap()
    }
    val replaces = remember(cards, today, notReplacement) { renewedFrom(cards, today, notReplacement) }
    val visible = remember(cards, filter) { cards.filter { walletFilterMatches(it, filter) } }
    val groups = remember(visible, today, kept) { walletGroups(visible, today, kept) }
    val line = remember(cards, today, kept, notReplacement) { walletLine(cards, today, kept, notReplacement) }

    if (cards.isEmpty()) {
        EmptyWallet(onAdd, modifier)
        return
    }
    BoxWithConstraints(modifier) {
        // As many faces of at least 260 dp as fit beside each other, up to three.
        val columns = ((maxWidth - 32.dp + 16.dp) / 276.dp).toInt().coerceIn(1, 3)
        val view = WalletView(byId, renewals, replaces, kept, today, selectedId, prefs.compact, columns, reduceMotion,
            select, copy, authenticate)
        LazyColumn(Modifier.fillMaxSize(), state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp)) {
            item(key = "tools") {
                WalletTools(cards.size, filter, { filter = it }, prefs.compact, prefs::showCompact, line, byId, select)
            }
            if (visible.isEmpty()) item(key = "no-matches") { NoMatches { filter = "" } }
            walletSection(view, "use", R.string.cw_group_in_use, null, groups.inUse)
            walletSection(view, "soon", R.string.cw_group_expiring_soon, R.string.cw_group_expiring_soon_note, groups.expiringSoon)
            if (groups.expired.isNotEmpty() || groups.kept.isNotEmpty()) {
                item(key = "head-expired") {
                    GroupHead(R.string.cw_group_expired, groups.expired.size + groups.kept.size, R.string.cw_group_expired_note)
                }
                expiredItems(view, "expired", groups.expired)
                if (groups.kept.isNotEmpty()) {
                    item(key = "kept-toggle") { KeptToggle(groups.kept.size, keptOpen) { keptOpen = !keptOpen } }
                    if (keptOpen) expiredItems(view, "kept", groups.kept)
                }
            }
        }
    }
}

private fun Modifier.placement(scope: androidx.compose.foundation.lazy.LazyItemScope, reduceMotion: Boolean): Modifier =
    if (reduceMotion) this else with(scope) { this@placement.animateItemPlacement() }

/** One group: its heading, then faces in rows or compact rows. */
private fun LazyListScope.walletSection(view: WalletView, id: String, title: Int, note: Int?, cards: List<WalletCard>) {
    if (cards.isEmpty()) return
    item(key = "head-$id") { GroupHead(title, cards.size, note) }
    if (view.compact) {
        cards.forEachIndexed { index, card ->
            item(key = card.id) {
                Box(Modifier.placement(this, view.reduceMotion)) { CompactRow(view, card, index, cards.size) }
            }
        }
    } else if (view.columns == 1) {
        cards.forEach { card ->
            item(key = card.id) {
                Box(Modifier.fillMaxWidth().placement(this, view.reduceMotion).padding(bottom = 20.dp), contentAlignment = Alignment.TopCenter) {
                    FaceCell(view, card, Modifier.widthIn(max = 420.dp).fillMaxWidth())
                }
            }
        }
    } else {
        cards.chunked(view.columns).forEach { row ->
            item(key = row.joinToString("+") { it.id }) {
                Row(Modifier.fillMaxWidth().placement(this, view.reduceMotion).padding(bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { card -> FaceCell(view, card, Modifier.weight(1f)) }
                    repeat(view.columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** Expired cards: in Faces, each one hands off to the card that renewed it, or to a "Got the new card?" slot. */
private fun LazyListScope.expiredItems(view: WalletView, id: String, cards: List<WalletCard>) {
    if (cards.isEmpty()) return
    if (view.compact) {
        cards.forEachIndexed { index, card ->
            item(key = card.id) { Box(Modifier.placement(this, view.reduceMotion)) { CompactRow(view, card, index, cards.size) } }
        }
    } else cards.forEach { card ->
        item(key = card.id) {
            Box(Modifier.fillMaxWidth().placement(this, view.reduceMotion).padding(bottom = 24.dp), contentAlignment = Alignment.TopCenter) {
                Handoff(view, card, Modifier.widthIn(max = 420.dp).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun WalletTools(count: Int, filter: String, onFilter: (String) -> Unit, compact: Boolean, onCompact: (Boolean) -> Unit,
    line: WalletLine?, byId: Map<String, EntryWithDetails>, select: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (count > 1) NuvoriSearchField(filter, onFilter, stringResource(R.string.cw_filter_placeholder))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(walletPlural(R.plurals.cw_card_count, count, count), Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ViewChip(stringResource(R.string.cw_view_faces), !compact) { onCompact(false) }
            Spacer(Modifier.width(6.dp))
            ViewChip(stringResource(R.string.cw_view_compact), compact) { onCompact(true) }
        }
        if (line != null) WalletCalmLine(line, byId, select)
    }
}

@Composable
private fun ViewChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected, onClick, { Text(label) }, shape = NuvoriShapes.Chip,
        leadingIcon = if (selected) {{ Icon(NuvoriIcons.Check, null, Modifier.size(16.dp)) }} else null)
}

/** The one calm line: the most pressing card, or that every card is current. Announced when it changes. */
@Composable
private fun WalletCalmLine(line: WalletLine, byId: Map<String, EntryWithDetails>, select: (String) -> Unit) {
    val (kind, text, action) = when (line) {
        is WalletLine.Lost -> Triple(StatusKind.WARNING,
            stringResource(R.string.cw_line_lost, titleOf(line.card)), line.card.id to stringResource(R.string.cw_line_update_it))
        is WalletLine.Soon -> Triple(StatusKind.WARNING,
            if (line.thisMonth) stringResource(R.string.cw_line_soon_this_month, titleOf(line.card))
            else stringResource(R.string.cw_line_soon, titleOf(line.card), displayExpiry(line.card.expiry)),
            line.card.id to stringResource(R.string.cw_line_show_card))
        WalletLine.Current -> Triple(StatusKind.SUCCESS, stringResource(R.string.cw_line_current), null)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically) {
            StatusIcon(kind, statusColors(kind).accent, size = 16.dp)
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (action != null && byId.containsKey(action.first)) TextButton(onClick = { select(action.first) }) { Text(action.second) }
    }
}

@Composable
private fun titleOf(card: WalletCard): String = card.title.ifBlank { stringResource(R.string.cw_face_untitled) }

@Composable
private fun GroupHead(title: Int, count: Int, note: Int?) {
    val countLabel = walletPlural(R.plurals.cw_card_count, count, count)
    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            Surface(Modifier.semantics { contentDescription = countLabel }, shape = NuvoriShapes.Chip,
                color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
                Text(count.toString(), Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        if (note != null) Text(stringResource(note), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A face with its one-line caption: when it expires, or that it renewed an older card. */
@Composable
private fun FaceCell(view: WalletView, card: WalletCard, modifier: Modifier) {
    val item = view.byId[card.id] ?: return
    val renewal = view.renewals[card.id]
    val replaces = view.replaces[card.id]
    val label = walletCardLabel(item.entry, view.today, renewal, replaces)
    Column(modifier) {
        WalletCardFront(item.entry.faceInfo(), Modifier.fillMaxWidth(), selected = card.id == view.selectedId,
            description = label, onClick = { view.select(card.id) })
        val group = cardGroup(card.expiry, view.today)
        when {
            group == CardGroup.EXPIRING_SOON && renewal != null -> Caption(StatusKind.SUCCESS,
                stringResource(R.string.cw_caption_replacement_saved, displayExpiry(card.expiry)))
            group == CardGroup.EXPIRING_SOON && expiresThisMonth(card.expiry, view.today) -> Caption(StatusKind.WARNING,
                stringResource(R.string.cw_caption_this_month))
            group == CardGroup.EXPIRING_SOON -> Caption(StatusKind.WARNING,
                stringResource(R.string.cw_caption_expires, displayExpiry(card.expiry)))
            replaces != null -> Caption(null, stringResource(R.string.cw_caption_replaces, displayExpiry(replaces.expiry)),
                badge = stringResource(R.string.cw_renewed))
        }
    }
}

/** Under a face. The face's own label already says this, so the caption is not read twice. */
@Composable
private fun Caption(kind: StatusKind?, text: String, badge: String? = null) {
    val colors = kind?.let { statusColors(it) }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 2.dp).clearAndSetSemantics { },
        verticalAlignment = Alignment.CenterVertically) {
        if (kind != null) StatusIcon(kind, colors!!.accent, size = 16.dp)
        if (badge != null) Surface(shape = NuvoriShapes.Chip, color = statusColors(StatusKind.SUCCESS).container,
            contentColor = statusColors(StatusKind.SUCCESS).content) {
            Text(badge, Modifier.padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall,
            color = if (kind == StatusKind.WARNING) colors!!.accent else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** An expired card, dimmed, a short line, and then the card that renewed it or a slot for the new card. */
@Composable
private fun Handoff(view: WalletView, card: WalletCard, modifier: Modifier) {
    val item = view.byId[card.id] ?: return
    val renewal = view.renewals[card.id]
    val renewed = renewal?.let { view.byId[it.card.id] }
    val label = walletCardLabel(item.entry, view.today, renewal, null, kept = card.id in view.kept)
    Column(modifier) {
        WalletCardFront(item.entry.faceInfo(), Modifier.fillMaxWidth(), muted = true, selected = card.id == view.selectedId,
            description = label, onClick = { view.select(card.id) })
        Caption(StatusKind.ERROR, stringResource(R.string.cw_caption_expired, displayExpiry(card.expiry)))
        HandoffLink(renewed != null)
        if (renewal != null && renewed != null) {
            val newLabel = walletCardLabel(renewed.entry, view.today, null, card)
            Row(verticalAlignment = Alignment.CenterVertically) {
                WalletMiniFace(renewed.entry.faceInfo(), Modifier.width(168.dp),
                    description = stringResource(R.string.cw_open_replacement, newLabel), onClick = { view.select(renewed.entry.id) })
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).clearAndSetSemantics { }) {
                    Text(renewed.entry.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(renewalReason(renewal), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DashedSlot(stringResource(R.string.cw_got_new_card), Modifier.width(168.dp).aspectRatio(WALLET_CARD_RATIO),
                    small = true, description = stringResource(R.string.cw_got_new_card_label, titleOf(card))) { view.select(card.id) }
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.cw_got_new_card_note), Modifier.weight(1f).clearAndSetSemantics { },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The short line from an old card to its replacement: solid when renewed, dashed while it waits. */
@Composable
private fun HandoffLink(renewed: Boolean) {
    val color = MaterialTheme.colorScheme.outline
    Row(Modifier.fillMaxWidth().height(40.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.padding(start = 40.dp).width(2.dp).fillMaxHeight()) {
            drawLine(color, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = size.width,
                pathEffect = if (renewed) null else PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
        }
        Spacer(Modifier.width(10.dp))
        Text(stringResource(if (renewed) R.string.cw_renewed else R.string.cw_not_renewed_yet),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun KeptToggle(count: Int, open: Boolean, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(NuvoriShapes.Control)
        .tappable(onClickLabel = stringResource(if (open) R.string.cw_kept_hide else R.string.cw_kept_show), onClick = toggle)
        .padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (open) NuvoriIcons.ChevronDown else NuvoriIcons.ChevronRight, null, Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(walletPlural(R.plurals.cw_kept_count, count, count), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A compact row: a small face, the name, the type and last digits, the status, and copy buttons. */
@Composable
private fun CompactRow(view: WalletView, card: WalletCard, index: Int, count: Int) {
    val item = view.byId[card.id] ?: return
    val entry = item.entry
    val scheme = MaterialTheme.colorScheme
    val group = cardGroup(card.expiry, view.today)
    val renewal = view.renewals[card.id]
    val label = walletCardLabel(entry, view.today, renewal, view.replaces[card.id], kept = card.id in view.kept)
    val selected = card.id == view.selectedId
    val title = titleOf(card)
    Row(Modifier.fillMaxWidth().groupedSegment(index, count, if (selected) scheme.secondaryContainer else scheme.raised, scheme.hairline)
        .clip(segmentShape(index, count)), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 64.dp).tappable(pressedScale = .985f) { view.select(card.id) }
            .semantics { contentDescription = label }.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
                WalletMiniFace(entry.faceInfo(), Modifier.width(52.dp), muted = group == CardGroup.EXPIRED, showText = false)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (entry.favorite) FavoriteMark(Modifier.padding(start = 4.dp))
                    }
                    val last = entry.primaryValue.filter(Char::isDigit).takeLast(4)
                    Text(listOfNotNull(walletTypeWords(entry).ifBlank { null },
                        last.ifEmpty { null }?.let { stringResource(R.string.cw_ending, it) },
                        entry.tertiaryValue.trim().ifEmpty { null }?.let(::displayExpiry)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    when {
                        group == CardGroup.EXPIRED -> StatusChip(StatusKind.ERROR, stringResource(R.string.cw_chip_expired),
                            Modifier.padding(top = 4.dp))
                        group == CardGroup.EXPIRING_SOON && renewal != null -> StatusChip(StatusKind.SUCCESS,
                            stringResource(R.string.cw_chip_replaced), Modifier.padding(top = 4.dp))
                        group == CardGroup.EXPIRING_SOON -> StatusChip(StatusKind.WARNING,
                            stringResource(if (expiresThisMonth(card.expiry, view.today)) R.string.cw_chip_this_month else R.string.cw_chip_soon),
                            Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        if (entry.primaryValue.isNotBlank()) IconButton(onClick = { view.copy(CARD_NUMBER_COPY_LABEL, entry.primaryValue) },
            modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Copy, stringResource(R.string.cw_copy_number_for, title), Modifier.size(20.dp),
                tint = scheme.onSurfaceVariant)
        }
        if (entry.fourthValue.isNotEmpty()) IconButton(onClick = {
            // Copied only after the fingerprint check succeeds, the same call as the card's other copy actions. Never shown here.
            view.authenticate { view.copy(SECURITY_CODE_COPY_LABEL, entry.fourthValue) }
        }, modifier = Modifier.size(48.dp)) {
            Icon(CardWalletFingerprint, stringResource(R.string.cw_copy_code_for, title), Modifier.size(20.dp),
                tint = scheme.onSurfaceVariant)
        }
    }
}

/** The labels the copy helper puts in "… copied" and on the clipboard, the same words as the card's other screens. */
internal const val CARD_NUMBER_COPY_LABEL = "Card number"
internal const val SECURITY_CODE_COPY_LABEL = "Security code"

@Composable
private fun NoMatches(clear: () -> Unit) {
    HairlineCard(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(NuvoriIcons.Search, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.cw_no_matches), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Text(stringResource(R.string.cw_no_matches_note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            OutlinedButton(onClick = clear, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cw_clear_filter)) }
        }
    }
}

/** No cards yet: a dashed card-sized slot that adds the first one, and what the wallet keeps safe. */
@Composable
private fun EmptyWallet(onAdd: () -> Unit, modifier: Modifier) {
    Box(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DashedSlot(stringResource(R.string.cw_add_first_card), Modifier.fillMaxWidth().aspectRatio(WALLET_CARD_RATIO),
                small = false, description = null, onClick = onAdd)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.cw_empty_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.cw_empty_body), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.cw_empty_sync), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A dashed, card-shaped button with a plus and a short line. */
@Composable
internal fun DashedSlot(text: String, modifier: Modifier, small: Boolean, description: String?, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val outline = scheme.outline
    val corner: Dp = if (small) 10.dp else 16.dp
    Box(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(corner)).tappable(onClick = onClick)
        .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 1.5.dp.toPx()
            drawRoundRect(outline, topLeft = Offset(stroke / 2, stroke / 2),
                size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(corner.toPx()),
                style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
        }
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (small) 4.dp else 10.dp)) {
            Surface(shape = RoundedCornerShape(50), color = if (small) Color.Transparent else scheme.primaryContainer,
                contentColor = if (small) scheme.onSurfaceVariant else scheme.onPrimaryContainer) {
                Icon(NuvoriIcons.Add, null, Modifier.padding(if (small) 0.dp else 10.dp).size(if (small) 20.dp else 24.dp))
            }
            Text(text, style = if (small) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, color = if (small) scheme.onSurfaceVariant else scheme.onSurface,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
