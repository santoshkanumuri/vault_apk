@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.ui.ExperimentalComposeUiApi::class,
)

package com.privatevault.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.EntryType
import com.privatevault.app.search.EverythingSearch
import com.privatevault.app.search.SearchDoc
import com.privatevault.app.search.SearchKind
import com.privatevault.app.search.SearchResults
import kotlinx.coroutines.delay

/*
 * Search everything (search design A): the round search button under the right thumb, the search screen with its
 * field right above the keyboard, and the compact row of dropdown filters that replaced each list's field and chips.
 * What it finds is built in SearchEverythingIndex.kt; matching and ranking are in search/EverythingSearch.kt.
 */

/** TalkBack order on the vault's screens: the title row, the filter row, the search button, then the list. */
internal const val TITLE_ROW_ORDER = -3f
internal const val FILTER_ROW_ORDER = -2f
internal const val SEARCH_BUTTON_ORDER = -1f

/** The pane those three sit in: TalkBack orders them inside it, so the rail and bottom bar keep their places. */
internal fun Modifier.searchTraversalGroup(): Modifier = semantics { isTraversalGroup = true }

/** A vault screen's title row, read first ([TITLE_ROW_ORDER]). */
internal fun Modifier.titleRowOrder(): Modifier = semantics { isTraversalGroup = true; traversalIndex = TITLE_ROW_ORDER }

/** The room the search button takes over a list: 56 dp, 16 dp above the bottom bar, and 16 dp clear above it. */
internal val SEARCH_BUTTON_ROOM = 88.dp

/** [SEARCH_BUTTON_ROOM] where the button shows; 0 on wide layouts, where search is in the rail. */
internal val LocalSearchButtonRoom = compositionLocalOf { 0.dp }

/** A list's bottom padding: [base], or more where the search button would cover the last row. */
@Composable
@ReadOnlyComposable
internal fun searchButtonPadding(base: Dp): Dp = maxOf(base, LocalSearchButtonRoom.current)

/** The round search button at the bottom right. Back from search returns focus here ([focus]). */
@Composable
internal fun SearchEverythingButton(onClick: () -> Unit, focus: FocusRequester, modifier: Modifier = Modifier) {
    FloatingActionButton(onClick = onClick, shape = CircleShape,
        modifier = modifier.size(56.dp).focusRequester(focus).semantics { traversalIndex = SEARCH_BUTTON_ORDER }) {
        Icon(NuvoriIcons.Search, contentDescription = stringResource(R.string.search_everything), modifier = Modifier.size(24.dp))
    }
}

// ---------------------------------------------------------------------------------------------
// The filter row
// ---------------------------------------------------------------------------------------------

/** One compact row of filters under a list's title. It scrolls sideways when the chips don't fit. */
@Composable
internal fun FilterRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().semantics { isTraversalGroup = true; traversalIndex = FILTER_ROW_ORDER }
        .horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = content)
}

/**
 * A filter chip: 40 dp to look at, 48 dp to touch, the current choice and a down arrow. A tap opens [menu]. [set]: a
 * choice other than the default, drawn filled. Screen readers hear "[name]: [value]".
 */
@Composable
internal fun FilterMenuChip(name: String, value: String, set: Boolean, modifier: Modifier = Modifier,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val shape = NuvoriShapes.Chip
    val interaction = remember { MutableInteractionSource() }
    val spoken = stringResource(R.string.filter_chip_spoken, name, value)
    val ink = if (set) scheme.onPrimaryContainer else scheme.onSurface
    Box(modifier) {
        Box(Modifier.heightIn(min = 48.dp)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) { open = true }
            .semantics { contentDescription = spoken }, contentAlignment = Alignment.Center) {
            Row(Modifier.height(40.dp).clip(shape)
                .then(if (set) Modifier.background(scheme.primaryContainer) else Modifier.border(1.dp, scheme.outline, shape))
                .indication(interaction, LocalIndication.current)
                .clearAndSetSemantics { }
                .padding(start = 14.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(value, Modifier.widthIn(max = 200.dp), color = ink, style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(NuvoriIcons.ChevronDown, contentDescription = null, tint = if (set) ink else scheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { menu { open = false } }
    }
}

/** One choice in a filter chip's menu, checked when [chosen]. [trailing] shows a count; [leading] a mark. */
@Composable
internal fun FilterMenuChoice(text: String, chosen: Boolean, onClick: () -> Unit, description: String? = null,
    leading: (@Composable () -> Unit)? = null, trailing: String? = null) {
    DropdownMenuItem(
        text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                leading?.invoke()
                Text(text, Modifier.widthIn(max = 240.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        onClick = onClick,
        leadingIcon = {
            if (chosen) Icon(NuvoriIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp))
            else Spacer(Modifier.size(18.dp))
        },
        trailingIcon = if (trailing == null) null else {{
            Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }},
        modifier = Modifier.semantics {
            selected = chosen
            if (description != null) contentDescription = description
        })
}

/** A menu action under the choices, such as "New folder". */
@Composable
internal fun FilterMenuAction(text: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, onClick = onClick,
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) })
}

/**
 * A button in the filter row that switches how the list looks (Cards' Spread / Stack), drawn like a chip: 40 dp to
 * look at, 48 dp to touch. Screen readers hear [text] and [state].
 */
@Composable
internal fun FilterToggleChip(text: String, icon: ImageVector, state: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val shape = NuvoriShapes.Chip
    val interaction = remember { MutableInteractionSource() }
    Box(modifier.heightIn(min = 48.dp)
        .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
        .semantics { stateDescription = state }, contentAlignment = Alignment.Center) {
        Row(Modifier.height(40.dp).clip(shape).border(1.dp, scheme.outline, shape)
            .indication(interaction, LocalIndication.current)
            .padding(start = 10.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            Text(text, color = scheme.onSurface, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The search screen
// ---------------------------------------------------------------------------------------------

/** The places "Go to" offers before anything is typed. */
internal enum class SearchGoTo(val label: Int) {
    CARDS(R.string.search_kind_cards), CODES(R.string.search_kind_codes), PINS(R.string.search_kind_pins),
    NOTES(R.string.search_kind_notes),
    SIGN_INS(R.string.search_kind_sign_ins), PASSKEYS(R.string.search_kind_passkeys), SETTINGS(R.string.search_kind_settings);

    val icon: ImageVector get() = when (this) {
        CARDS -> NuvoriIcons.Card
        CODES -> NuvoriIcons.Code
        PINS -> PinGlyphs.Keypad
        NOTES -> NuvoriIcons.Note
        SIGN_INS -> NuvoriIcons.LogIn
        PASSKEYS -> NuvoriIcons.Passkey
        SETTINGS -> NuvoriIcons.Settings
    }
}

/**
 * Search everything. [fieldAtTop]: the field sits at the top (Ctrl+K on a wide layout); otherwise it sits at the
 * bottom, right above the keyboard, with the results above it. [from] is the kind of the screen it was opened from,
 * whose group comes first. [type] is the chosen type chip (null: All). Back and Escape call [onClose].
 */
@Composable
internal fun SearchEverythingPanel(
    index: SearchIndex,
    query: String,
    onQuery: (String) -> Unit,
    type: SearchKind?,
    onType: (SearchKind?) -> Unit,
    from: SearchKind?,
    fieldAtTop: Boolean,
    onOpen: (SearchTarget) -> Unit,
    onGoTo: (SearchGoTo) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    copy: ((String, String) -> Unit)? = null,
) {
    val results = remember(index, query, from) { EverythingSearch.search(index.docs, query, from) }
    // A type with no results left shows All.
    val shownType = type?.takeIf { results.count(it) > 0 }
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val resources = LocalContext.current.resources
    val listState = rememberLazyListState()
    // A picker (Mention an item, NoteMentionPickerUi.kt) names itself and shows no "Go to" places.
    val pickerHint = LocalSearchPickerHint.current
    val name = pickerHint ?: stringResource(R.string.search_everything)
    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        runCatching { field.requestFocus() }
        keyboard?.show()
    }
    // New results start at their first row.
    LaunchedEffect(query, shownType) { listState.scrollToItem(0) }
    // The count, said once typing pauses.
    var spoken by remember { mutableStateOf("") }
    LaunchedEffect(results) {
        spoken = ""
        if (results.blank) return@LaunchedEffect
        delay(SPOKEN_COUNT_DELAY_MS)
        spoken = if (results.total == 0) resources.getString(R.string.search_no_results_spoken)
            else resources.getQuantityString(R.plurals.search_results_spoken, results.total, results.total)
    }
    val open: (SearchDoc) -> Unit = { doc ->
        index.hit(doc)?.let { hit ->
            keyboard?.hide()
            onOpen(hit.target)
        }
    }
    val bar: @Composable () -> Unit = {
        SearchBar(query, { value -> onQuery(value); if (type != null) onType(null) }, field, fieldAtTop,
            onSearch = { results.first(shownType)?.let(open) }, onClose = onClose, hint = name)
    }
    Column(modifier
        .onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) { onClose(); true } else false
        }
        .semantics { paneTitle = name }) {
        if (fieldAtTop) {
            bar()
            TypeChips(results, shownType, onType)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            verticalArrangement = if (fieldAtTop) Arrangement.Top else Arrangement.Bottom) {
            when {
                results.blank -> {
                    val recent = index.recent
                    if (recent.isNotEmpty()) {
                        item(key = "recent-head") { GroupHead(stringResource(R.string.search_recently_opened), null) }
                        items(recent, key = { "recent:" + it.key }) { doc ->
                            index.hit(doc)?.let { hit -> SearchRow(hit, "", copy) { open(doc) } }
                        }
                    }
                    // What search finds is behind the heading's (i), not a line under the grid.
                    if (pickerHint == null) item(key = "goto-head") {
                        GroupHead(stringResource(R.string.search_go_to), null,
                            SettingsInfo(stringResource(R.string.p2s_search_tips_title), stringResource(R.string.sc_search_hint)))
                    }
                    if (pickerHint == null) item(key = "goto") { GoToGrid(onGoTo) }
                }
                // The same empty state as the lists: an icon and one line.
                results.total == 0 -> item(key = "none") {
                    Column(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        TintedIcon(NuvoriIcons.Search, tint(0), size = 48.dp)
                        Text(stringResource(R.string.search_no_matches, query.trim()), style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                else -> results.shown(shownType).forEach { (group, rows) ->
                    val kind = group.kind
                    val total = group.docs.size
                    item(key = "head:" + kind.name) { GroupHead(stringResource(kind.labelRes), total) }
                    items(group.docs.take(rows), key = { it.key }) { doc ->
                        index.hit(doc)?.let { hit -> SearchRow(hit, query, copy) { open(doc) } }
                    }
                    if (rows < total) item(key = "more:" + kind.name) {
                        val label = stringResource(kind.labelRes)
                        val spokenMore = stringResource(R.string.search_show_all_spoken, total, label)
                        com.privatevault.app.controls.TextButton(onClick = { onType(kind) },
                            modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = spokenMore }) {
                            Text(stringResource(R.string.search_show_all, total))
                        }
                    }
                }
            }
        }
        if (!fieldAtTop) {
            TypeChips(results, shownType, onType)
            bar()
        }
        Box(Modifier.size(1.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = spoken
        })
    }
}

/** How long typing has to pause before the result count is said. */
private const val SPOKEN_COUNT_DELAY_MS = 450L

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, field: FocusRequester, top: Boolean,
    onSearch: () -> Unit, onClose: () -> Unit, hint: String) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = if (top) 8.dp else 4.dp, bottom = if (top) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Back, contentDescription = stringResource(R.string.search_close), modifier = Modifier.size(22.dp))
        }
        OutlinedTextField(
            query, onQuery,
            modifier = Modifier.weight(1f).heightIn(min = 52.dp).focusRequester(field).semantics { contentDescription = hint },
            placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(NuvoriIcons.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
            trailingIcon = if (query.isEmpty()) null else {{
                IconButton(onClick = { onQuery(""); runCatching { field.requestFocus() } }, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.clear_search), modifier = Modifier.size(20.dp))
                }
            }},
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            shape = RoundedCornerShape(26.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = scheme.raised, unfocusedContainerColor = scheme.raised,
                unfocusedBorderColor = scheme.hairline, focusedBorderColor = scheme.primary,
                unfocusedLeadingIconColor = scheme.onSurfaceVariant, focusedLeadingIconColor = scheme.onSurface),
        )
    }
}

/** "All 9", "Passwords 4", …: narrows the results to one type. Shown only when something matched. */
@Composable
private fun TypeChips(results: SearchResults, type: SearchKind?, onType: (SearchKind?) -> Unit) {
    if (results.total == 0) return
    Row(Modifier.fillMaxWidth().semantics { isTraversalGroup = true }.horizontalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TypeChip(stringResource(R.string.search_type_all, results.total), type == null) { onType(null) }
        results.groups.forEach { group ->
            TypeChip(stringResource(R.string.search_type_count, stringResource(group.kind.labelRes), group.docs.size),
                type == group.kind) { onType(group.kind) }
        }
    }
}

@Composable
private fun TypeChip(text: String, chosen: Boolean, onClick: () -> Unit) {
    FilterChip(chosen, onClick, label = { Text(text, maxLines = 1) }, shape = NuvoriShapes.Chip,
        leadingIcon = if (chosen) {{ Icon(NuvoriIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }} else null)
}

@Composable
private fun GroupHead(label: String, count: Int?, info: SettingsInfo? = null) {
    // Read as one heading with its count; with an (i), the button stays its own target.
    val merged = if (info == null) Modifier.semantics(mergeDescendants = true) { heading() } else Modifier
    Row(Modifier.fillMaxWidth().padding(top = if (info == null) 10.dp else 2.dp, bottom = if (info == null) 2.dp else 0.dp)
        .then(merged), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).then(if (info == null) Modifier else Modifier.semantics { heading() }),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (count != null) Text(count.toString(), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (info != null) InfoButton(info)
    }
}

/**
 * One result: its mark, its name and one line under it with the typed words marked, and a chevron. With [copy], an
 * item that has something to copy gets a copy button in place of the chevron, and a code shows its live code
 * (SearchResultCopy.kt).
 */
@Composable
private fun SearchRow(hit: SearchHit, query: String, copy: ((String, String) -> Unit)?, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val mark = SpanStyle(background = scheme.primaryContainer, color = scheme.onPrimaryContainer)
    val title = hit.doc.title.ifBlank { stringResource(R.string.codes_tile_untitled) }
    val entry = hit.entry
    val copyKind = if (copy != null && entry != null) searchCopyFor(entry) else null
    val live = if (copyKind == SearchCopy.CODE && entry != null) rememberSearchLiveCode(entry) else null
    val copyNow = if (copyKind != null && entry != null && copy != null) rememberSearchCopy(entry, copyKind, copy) else null
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(10.dp))
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        SearchLeading(hit)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(marked(title, query, mark), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // The marks of the lists, in their order: star, passkey, flame.
                if (hit.entry != null && hit.doc.favorite) { if (hit.entry?.type == EntryType.NOTE) PinMark() else FavoriteMark() }
                if (hit.doc.passkey) PasskeyMark()
                if (hit.doc.mostUsed) MostUsedBadge()
            }
            if (live != null && copyNow != null) SearchCodeLine(live, marked(hit.doc.subtitle, query, mark), copyNow)
            else if (hit.doc.subtitle.isNotBlank()) Text(marked(hit.doc.subtitle, query, mark), style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (copyKind != null && copyNow != null) SearchCopyButton(title, copyKind, live, copyNow)
        else Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant.copy(alpha = .7f),
            modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SearchLeading(hit: SearchHit) {
    val entry = hit.entry
    val provider = hit.provider
    val site = hit.site
    val members = hit.members
    when {
        entry != null -> EntryLeading(entry, size = 36.dp)
        members != null -> GroupMark(members, size = 36.dp)
        provider != null -> ProviderMark(provider, size = 36.dp)
        site != null -> NuvoriAvatar(site, size = 36.dp, icon = NuvoriIcons.Passkey, site = site)
        hit.pin != null -> PinLeading(hit.pin, hit.pinLink)
        else -> TintedIcon(hit.icon ?: NuvoriIcons.Search, tint(hit.tintIndex), size = 36.dp)
    }
}

/** [text] with the parts that match [query] marked ([EverythingSearch.highlights]). */
private fun marked(text: String, query: String, mark: SpanStyle): AnnotatedString {
    val ranges = EverythingSearch.highlights(text, query)
    if (ranges.isEmpty()) return AnnotatedString(text)
    val source = text
    val end = source.length
    return buildAnnotatedString {
        append(source)
        ranges.forEach { range -> addStyle(mark, range.first, minOf(range.last + 1, end)) }
    }
}

@Composable
private fun GoToGrid(onGoTo: (SearchGoTo) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SearchGoTo.entries.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { place ->
                    Column(Modifier.weight(1f).heightIn(min = 64.dp).clip(NuvoriShapes.Card)
                        .background(scheme.raised).border(1.dp, scheme.hairline, NuvoriShapes.Card)
                        .clickable(role = Role.Button) { onGoTo(place) }.padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                        Icon(place.icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(20.dp))
                        Text(stringResource(place.label), style = MaterialTheme.typography.labelMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
                // The last row keeps the columns of the others.
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The narrow layout's search: the whole screen, sliding up a little as it opens (fading only with reduced motion). */
@Composable
internal fun SearchEverythingOverlay(visible: Boolean, content: @Composable () -> Unit) {
    val reduceMotion = rememberReduceMotion()
    AnimatedVisibility(visible,
        enter = if (reduceMotion) fadeIn(snap()) else fadeIn(tween(NuvoriMotion.SCREEN_MS)) +
            slideInVertically(tween(NuvoriMotion.SCREEN_MS, easing = NuvoriMotion.EaseOut)) { it / 10 },
        exit = if (reduceMotion) fadeOut(snap()) else fadeOut(tween(NuvoriMotion.FADE_OUT_MS)) +
            slideOutVertically(tween(NuvoriMotion.FADE_OUT_MS)) { it / 10 }) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
    }
}

/** The wide layout's search: a side sheet over the list, beside the rail, over a scrim that closes it. */
@Composable
internal fun BoxScope.SearchEverythingSheet(visible: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val reduceMotion = rememberReduceMotion()
    AnimatedVisibility(visible, Modifier.matchParentSize(),
        enter = if (reduceMotion) fadeIn(snap()) else fadeIn(tween(NuvoriMotion.SCREEN_MS)),
        exit = if (reduceMotion) fadeOut(snap()) else fadeOut(tween(NuvoriMotion.FADE_OUT_MS))) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .32f))
            .pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
    }
    AnimatedVisibility(visible, Modifier.fillMaxHeight(),
        enter = if (reduceMotion) fadeIn(snap()) else slideInHorizontally(tween(NuvoriMotion.SCREEN_MS, easing = NuvoriMotion.EaseOut)) { -it / 3 } +
            fadeIn(tween(NuvoriMotion.SCREEN_MS)),
        exit = if (reduceMotion) fadeOut(snap()) else slideOutHorizontally(tween(NuvoriMotion.FADE_OUT_MS)) { -it / 3 } +
            fadeOut(tween(NuvoriMotion.FADE_OUT_MS))) {
        Surface(Modifier.fillMaxHeight().widthIn(max = 440.dp).fillMaxWidth(), color = MaterialTheme.colorScheme.background,
            shape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp), shadowElevation = 8.dp) { content() }
    }
}

/**
 * For a passkey, a site's sign-ins or a help answer on a Settings page: brings it into view once search opened the
 * page for [target], after the page has slid in, then marks it shown ([SearchReveal]).
 */
@Composable
internal fun searchReveal(target: SearchTarget): Modifier {
    val requester = remember { BringIntoViewRequester() }
    val wanted = SearchReveal.target == target
    LaunchedEffect(wanted) {
        if (!wanted) return@LaunchedEffect
        delay(REVEAL_AFTER_MS)
        runCatching { requester.bringIntoView() }
        SearchReveal.done(target)
    }
    return Modifier.bringIntoViewRequester(requester)
}

/** Settings slides in for [NuvoriMotion.SCREEN_MS]; the reveal waits until it has settled. */
private const val REVEAL_AFTER_MS = 320L
