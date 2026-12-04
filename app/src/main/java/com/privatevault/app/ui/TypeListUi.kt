@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.privatevault.app

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.PluralsRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.search.ListSort
import com.privatevault.app.security.ItemUsageStore
import com.privatevault.app.security.LoginSource
import com.privatevault.app.security.isAndroidAppLogin
import com.privatevault.app.security.matchesLoginSource
import com.privatevault.app.security.UsageSnapshot
import com.privatevault.app.security.mostUsedLogins
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * The sort chosen for each type's list. It's a display choice kept on this phone, not vault data, so it never
 * syncs; it survives a restart.
 */
@Stable
internal class ListSorts(private val preferences: SharedPreferences?) {
    private val chosen = mutableStateMapOf<EntryType, ListSort>().apply {
        EntryType.entries.forEach { type -> put(type, ListSort.fromKey(preferences?.getString(key(type), null), codes(type))) }
    }

    fun of(type: EntryType): ListSort = chosen[type] ?: ListSort.default(codes(type))

    fun set(type: EntryType, sort: ListSort) {
        chosen[type] = sort
        runCatching { preferences?.edit()?.putString(key(type), sort.key)?.apply() }
    }

    private fun codes(type: EntryType) = type == EntryType.AUTHENTICATOR
    private fun key(type: EntryType) = "list_sort_" + type.name.lowercase(Locale.ROOT)
}

@Composable
internal fun rememberListSorts(): ListSorts {
    val context = LocalContext.current
    return remember(context) {
        ListSorts(runCatching { context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE) }.getOrNull())
    }
}

/**
 * One type's list (Passwords, Codes, Notes, Security questions, Autofill details): every item of the type, with
 * folders as filter chips above it and the same sort choices as Nuvori for Windows. A search ranks matches by
 * where the words are found (see [typeList]). Cards keep their wallet ([CategoryCollection]).
 */
@Composable
internal fun TypeCollection(
    tab: VaultTab, all: List<EntryWithDetails>, folders: List<VaultGroup>, selectedFolder: VaultGroup?,
    search: String, sorts: ListSorts, onFolder: (String?) -> Unit,
    onEditFolder: (VaultGroup?) -> Unit, onDeleteFolder: (VaultGroup) -> Unit,
    selectedId: String?, select: (String) -> Unit, copy: (String, String) -> Unit,
    authenticate: (() -> Unit) -> Unit, modifier: Modifier,
    listState: LazyListState? = null,
    cardScroll: ScrollState? = null,
    onAdd: (() -> Unit)? = null,
    onPasswordHealth: (() -> Unit)? = null,
) {
    val type = tab.type
    if (type == null || type == EntryType.CARD) {
        val cards = remember(all, tab) { entriesForTab(all, tab, "", "Default") }
        CategoryCollection(tab, cards, folders, selectedFolder, "", "Default", {}, onFolder, onEditFolder, onDeleteFolder,
            selectedId, select, copy, authenticate, modifier, listState, cardScroll, onAdd)
        return
    }
    val codes = type == EntryType.AUTHENTICATOR
    val context = LocalContext.current
    val sort = sorts.of(type)
    val searching = search.isNotBlank()
    // This phone's use counts (codes only), read each time the list opens. A copy doesn't reorder the list under
    // the finger; the new count shows the next time.
    var usage by remember(type) { mutableStateOf(if (codes) null else UsageSnapshot.EMPTY) }
    LaunchedEffect(type) {
        if (codes) usage = withContext(Dispatchers.IO) {
            runCatching { ItemUsageStore.snapshot(context) }.getOrDefault(UsageSnapshot.EMPTY)
        }
    }
    val ofType = remember(all, type) { all.filter { it.entry.type == type } }
    // "Most used" on the Passwords list (MostUsedRule): this phone's uses, read when the list opens or its logins change.
    var mostUsed by remember(type) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(type, ofType) {
        if (type == EntryType.PASSWORD) mostUsed = withContext(Dispatchers.IO) {
            runCatching { mostUsedLogins(ofType.map { it.entry }, ItemUsageStore.snapshot(context)) }.getOrDefault(emptySet())
        }
    }
    val index = remember(ofType) { VaultSearchIndex(ofType) }
    val counts = remember(ofType) { folderCounts(ofType) }
    val loadedUsage = usage
    // Passwords: logins saved for websites, for Android apps ("android://…"), or both. Offered only when there are app logins.
    val hasAppLogins = remember(ofType) { type == EntryType.PASSWORD && ofType.any { isAndroidAppLogin(it.entry) } }
    var source by rememberSaveable(type) { mutableStateOf(LoginSource.ALL) }
    val bySource = if (hasAppLogins) source else LoginSource.ALL
    val visible = remember(index, selectedFolder?.id, search, sort, loadedUsage, bySource) {
        typeList(index, selectedFolder?.id, search, sort) { id -> loadedUsage?.score(id) ?: 0.0 }
            .filter { matchesLoginSource(it.entry, bySource) }
    }
    val lazyState = listState ?: rememberLazyListState()
    // A new filter, sort or search starts at the top; coming back to the tab keeps the place.
    val filterKey = "${selectedFolder?.id}|${sort.key}|${search.trim()}|$bySource"
    var shownFilter by rememberSaveable(type) { mutableStateOf(filterKey) }
    LaunchedEffect(filterKey) {
        if (filterKey != shownFilter) {
            shownFilter = filterKey
            lazyState.scrollToItem(0)
        }
    }
    Column(modifier) {
        if (folders.isNotEmpty() || !codes) FolderChips(folders, counts, ofType.size, selectedFolder, onFolder,
            onNewFolder = if (codes || searching) null else {{ onEditFolder(null) }})
        if (!searching) SortChips(ListSort.options(codes), sort, { sorts.set(type, it) }) {
            if (hasAppLogins) LoginSourceChips(source) { source = it }
        }
        val label = tab.label.lowercase(Locale.ROOT)
        when {
            // Most used waits for the counts, so the list doesn't reshuffle as it opens.
            loadedUsage == null && sort == ListSort.MOST_USED -> Spacer(Modifier.weight(1f))
            visible.isEmpty() -> EmptyState(if (searching) NuvoriIcons.Search else type.icon, when {
                    searching || bySource != LoginSource.ALL -> stringResource(R.string.lists_empty_no_match, label)
                    selectedFolder != null -> stringResource(R.string.lists_empty_folder)
                    else -> stringResource(R.string.lists_empty_none, label)
                }, when {
                    searching && selectedFolder != null -> stringResource(R.string.lists_empty_no_match_in_folder_body)
                    searching -> stringResource(R.string.lists_empty_no_match_body)
                    selectedFolder != null -> stringResource(R.string.lists_empty_folder_body)
                    else -> null
                }, Modifier.weight(1f).fillMaxWidth(),
                actionLabel = if (onAdd != null && !searching && selectedFolder == null && bySource == LoginSource.ALL)
                    stringResource(R.string.lists_add_item, type.itemLabel.lowercase(Locale.ROOT)) else null,
                onAction = onAdd, tintIndex = type.tintIndex)
            // EntryListRow shows the "Most used" badge on the logins in LocalMostUsedLogins.
            else -> CompositionLocalProvider(LocalMostUsedLogins provides mostUsed) { LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = lazyState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = searchButtonPadding(24.dp)),
                verticalArrangement = if (codes) Arrangement.spacedBy(10.dp) else Arrangement.Top) {
                item(key = "count") {
                    ListCountRow(type, visible.size, ofType.size, selectedFolder, onEditFolder, onDeleteFolder,
                        onPasswordHealth.takeIf { type == EntryType.PASSWORD && !searching })
                }
                if (codes) items(visible, key = { it.entry.id }) { item ->
                    Box(Modifier.animateItemPlacement()) { CodeTile(item.entry, copy, open = { select(item.entry.id) }) }
                }
                else itemsIndexed(visible, key = { _, item -> item.entry.id }) { position, item ->
                    EntryRowWithActions(item, position, visible.size, item.entry.id == selectedId, false, copy, authenticate,
                        Modifier.animateItemPlacement()) { select(item.entry.id) }
                }
            } }
        }
    }
}

/** "All" and one chip per folder, each with its count; a tap filters the list, a tap on the chosen folder clears it. */
@Composable
private fun FolderChips(folders: List<VaultGroup>, counts: Map<String, Int>, total: Int, selected: VaultGroup?,
    onFolder: (String?) -> Unit, onNewFolder: (() -> Unit)?) {
    val sorted = remember(folders) {
        val collator = com.privatevault.app.search.ListOrder.nameCollator()
        folders.sortedWith { a, b -> collator.compare(com.privatevault.app.search.ListOrder.nameKey(a.name),
            com.privatevault.app.search.ListOrder.nameKey(b.name)) }
    }
    val state = rememberLazyListState()
    // A folder chosen elsewhere (a Home search result) scrolls into view.
    LaunchedEffect(selected?.id) {
        val target = sorted.indexOfFirst { it.id == selected?.id }
        if (target < 0) return@LaunchedEffect
        snapshotFlow { state.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
        val info = state.layoutInfo
        val shown = info.visibleItemsInfo.any { it.key == selected?.id && it.offset >= 0 && it.offset + it.size <= info.viewportEndOffset }
        if (!shown) state.animateScrollToItem(target + 1)
    }
    LazyRow(Modifier.fillMaxWidth(), state = state, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = "all") {
            val description = quantityText(R.plurals.lists_folder_all_description, total, total)
            FolderChip(stringResource(R.string.lists_folder_all), total, selected == null, description) { onFolder(null) }
        }
        items(sorted, key = { it.id }) { folder ->
            val count = counts[folder.id] ?: 0
            val description = quantityText(R.plurals.lists_folder_description, count, folder.name, count)
            FolderChip(folder.name, count, selected?.id == folder.id, description) {
                onFolder(if (selected?.id == folder.id) null else folder.id)
            }
        }
        if (onNewFolder != null) item(key = "new") {
            AssistChip(onClick = onNewFolder, label = { Text(stringResource(R.string.lists_new_folder)) }, shape = NuvoriShapes.Chip,
                leadingIcon = { Icon(NuvoriIcons.Add, null, Modifier.size(16.dp)) })
        }
    }
}

@Composable
private fun FolderChip(name: String, count: Int, selected: Boolean, description: String, onClick: () -> Unit) {
    FilterChip(selected, onClick, label = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.widthIn(max = 160.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(count.toString(), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, modifier = Modifier.semantics { contentDescription = description }, shape = NuvoriShapes.Chip,
        leadingIcon = if (selected) {{ Icon(NuvoriIcons.Check, null, Modifier.size(16.dp)) }} else null)
}

@Composable
private fun SortChips(options: List<ListSort>, sort: ListSort, onSort: (ListSort) -> Unit,
    trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { option ->
            FilterChip(sort == option, { onSort(option) }, { Text(sortLabel(option)) }, shape = NuvoriShapes.Chip,
                leadingIcon = if (sort == option) {{ Icon(NuvoriIcons.Check, null, Modifier.size(16.dp)) }} else null)
        }
        trailing()
    }
}

/** Websites, Android apps or both, after a thin divider, in the sort row ([LoginSource]). */
@Composable
private fun RowScope.LoginSourceChips(source: LoginSource, onSource: (LoginSource) -> Unit) {
    Box(Modifier.padding(horizontal = 4.dp).size(width = 1.dp, height = 32.dp).align(Alignment.CenterVertically)
        .background(MaterialTheme.colorScheme.outlineVariant))
    listOf(LoginSource.ALL to R.string.app_logins_all, LoginSource.WEBSITES to R.string.app_logins_websites,
        LoginSource.APPS to R.string.app_logins_apps).forEach { (option, label) ->
        FilterChip(source == option, { onSource(option) }, { Text(stringResource(label)) }, shape = NuvoriShapes.Chip,
            leadingIcon = if (source == option) {{ Icon(NuvoriIcons.Check, null, Modifier.size(16.dp)) }} else null)
    }
}

@Composable
private fun sortLabel(sort: ListSort): String = stringResource(when (sort) {
    ListSort.RECENT -> R.string.lists_sort_recent
    ListSort.NAME -> R.string.lists_sort_name
    ListSort.FAVORITES -> R.string.lists_sort_favorites
    ListSort.MOST_USED -> R.string.lists_sort_most_used
})

/** "512 passwords", or "12 of 512 passwords" in a folder or a search, with the chosen folder's actions. */
@Composable
private fun ListCountRow(type: EntryType, shown: Int, total: Int, folder: VaultGroup?,
    onEditFolder: (VaultGroup?) -> Unit, onDeleteFolder: (VaultGroup) -> Unit, onPasswordHealth: (() -> Unit)? = null) {
    val (all, part) = countPlurals(type)
    val text = if (shown == total) quantityText(all, total, total) else quantityText(part, total, shown, total)
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).padding(start = 2.dp), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (folder != null) {
            var menu by remember(folder.id) { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.More, stringResource(R.string.lists_folder_actions, folder.name), Modifier.size(20.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.lists_rename_folder)) },
                        onClick = { menu = false; onEditFolder(folder) },
                        leadingIcon = { Icon(NuvoriIcons.Edit, null, Modifier.size(18.dp)) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.lists_delete_folder)) },
                        onClick = { menu = false; onDeleteFolder(folder) },
                        leadingIcon = { Icon(NuvoriIcons.Delete, null, Modifier.size(18.dp)) })
                }
            }
        } else if (onPasswordHealth != null) PasswordHealthListLink(onPasswordHealth)
    }
}

private fun countPlurals(type: EntryType): Pair<Int, Int> = when (type) {
    EntryType.PASSWORD -> R.plurals.lists_count_passwords to R.plurals.lists_count_passwords_of
    EntryType.AUTHENTICATOR -> R.plurals.lists_count_codes to R.plurals.lists_count_codes_of
    EntryType.NOTE -> R.plurals.lists_count_notes to R.plurals.lists_count_notes_of
    EntryType.QUESTION -> R.plurals.lists_count_questions to R.plurals.lists_count_questions_of
    EntryType.AUTOFILL -> R.plurals.lists_count_profiles to R.plurals.lists_count_profiles_of
    EntryType.CARD -> R.plurals.lists_count_items to R.plurals.lists_count_items_of
}

/** A plural from the resources, read like [stringResource] so it follows a language change. */
@Composable
@ReadOnlyComposable
private fun quantityText(@PluralsRes id: Int, count: Int, vararg args: Any): String {
    LocalConfiguration.current
    return LocalContext.current.resources.getQuantityString(id, count, *args)
}
