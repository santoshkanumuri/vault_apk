@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.privatevault.app

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.PluralsRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.notes.NotebookList
import com.privatevault.app.search.ListSort
import com.privatevault.app.security.ItemUsageStore
import com.privatevault.app.security.LoginSource
import com.privatevault.app.security.matchesLoginSource
import com.privatevault.app.security.UsageSnapshot
import com.privatevault.app.security.mostUsedLogins
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * The sort chosen for each type's list. It's a display choice kept on this phone, not vault data, so it never
 * syncs; it survives a restart.
 */
@Stable
internal class ListSorts(private val preferences: SharedPreferences?) {
    private val chosen = mutableStateMapOf<EntryType, ListSort>().apply {
        EntryType.entries.forEach { type ->
            put(type, ListSort.fromKey(preferences?.getString(key(type), null), codes(type), logins(type), notes(type)))
        }
    }

    fun of(type: EntryType): ListSort = chosen[type] ?: ListSort.default(codes(type), logins(type), notes(type))

    fun set(type: EntryType, sort: ListSort) {
        chosen[type] = sort
        runCatching { preferences?.edit()?.putString(key(type), sort.key)?.apply() }
    }

    private fun codes(type: EntryType) = type == EntryType.AUTHENTICATOR
    private fun logins(type: EntryType) = type == EntryType.PASSWORD
    private fun notes(type: EntryType) = type == EntryType.NOTE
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
 * One type's list (Passwords, Codes, Notes, Security questions, Autofill details): every item of the type, sorted as
 * chosen (the same choices as Nuvori for Windows), under one compact row of dropdown filters: sort, folder and, on
 * Passwords when app logins exist, websites or Android apps ([source]). Search everything finds items; the list has
 * no field of its own. Cards keep their wallet ([CategoryCollection]). Notes read like a notebook ([notebookItems]):
 * pinned ones on top, and a Tag filter ([tag]) when notes have tags.
 */
@Composable
internal fun TypeCollection(
    tab: VaultTab, all: List<EntryWithDetails>, folders: List<VaultGroup>, selectedFolder: VaultGroup?,
    sorts: ListSorts, onFolder: (String?) -> Unit,
    onEditFolder: (VaultGroup?) -> Unit, onDeleteFolder: (VaultGroup) -> Unit,
    selectedId: String?, select: (String) -> Unit, copy: (String, String) -> Unit,
    authenticate: (() -> Unit) -> Unit, modifier: Modifier,
    listState: LazyListState? = null,
    cardScroll: ScrollState? = null,
    onAdd: (() -> Unit)? = null,
    source: LoginSource = LoginSource.ALL,
    onSource: (LoginSource) -> Unit = {},
    tag: String? = null,
    onTag: (String?) -> Unit = {},
) {
    val type = tab.type
    if (type == null || type == EntryType.CARD) {
        val cards = remember(all, tab) { entriesForTab(all, tab, "", "Default") }
        CategoryCollection(tab, cards, folders, selectedFolder, "", "Default", {}, onFolder, onEditFolder, onDeleteFolder,
            selectedId, select, copy, authenticate, modifier, listState, cardScroll, onAdd)
        return
    }
    val codes = type == EntryType.AUTHENTICATOR
    val logins = type == EntryType.PASSWORD
    val notes = type == EntryType.NOTE
    val context = LocalContext.current
    val sort = sorts.of(type)
    val ofType = remember(all, type) { all.filter { it.entry.type == type } }
    // The use counts of every synced device (codes and logins), read when the list opens or its items change. A copy
    // doesn't reorder the list under the finger; the new count shows the next time.
    var usage by remember(type) { mutableStateOf(if (codes || logins) null else UsageSnapshot.EMPTY) }
    // "Most used" on the Passwords list (MostUsedRule), from the same counts.
    var mostUsed by remember(type) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(type, ofType) {
        if (codes || logins) {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching { ItemUsageStore.snapshot(context) }.getOrDefault(UsageSnapshot.EMPTY)
            }
            if (logins) mostUsed = withContext(Dispatchers.IO) {
                runCatching { mostUsedLogins(ofType.map { it.entry }, snapshot) }.getOrDefault(emptySet())
            }
            usage = snapshot
        }
    }
    // "Show use counts" (this phone only) hides the numbers, never the flame or the order.
    val useCounts = remember(usage, logins) {
        val loaded = usage
        if (!logins || loaded == null || !com.privatevault.app.security.UseCountsPreference.show(context)) emptyMap()
        else ofType.associate { it.entry.id to loaded.count(it.entry.id) }.filterValues { it > 0 }
    }
    val passkeyLogins = LocalPasskeyLogins.current
    val index = remember(ofType) { VaultSearchIndex(ofType) }
    val counts = remember(ofType) { folderCounts(ofType) }
    val loadedUsage = usage
    // Passwords: logins saved for websites, for Android apps ("android://…"), or both. Offered only when there are app logins.
    val appLogins = remember(ofType) { hasAppLogins(type, ofType) }
    val bySource = if (appLogins) source else LoginSource.ALL
    // Notes: every tag with its count. A chosen tag that no note carries any more stops filtering.
    val tagCounts = remember(ofType, notes) { if (notes) notebookTags(ofType) else emptyList() }
    val byTag = tag?.takeIf { chosen -> tagCounts.any { it.tag.equals(chosen, ignoreCase = true) } }
    LaunchedEffect(tag, byTag) { if (tag != null && byTag == null) onTag(null) }
    val visible = remember(index, selectedFolder?.id, sort, loadedUsage, bySource, mostUsed, passkeyLogins, byTag) {
        typeList(index, selectedFolder?.id, "", sort, uses = { id -> loadedUsage?.score(id) ?: 0.0 },
            mostUsed = { it in mostUsed }, passkey = { it in passkeyLogins })
            .filter { matchesLoginSource(it.entry, bySource) && (byTag == null || NotebookList.hasTag(it.entry.tags, byTag)) }
    }
    val lazyState = listState ?: rememberLazyListState()
    val notebookLabels = NotebookLabels(stringResource(R.string.notebook_pinned), stringResource(R.string.notebook_other_notes))
    // "2 days ago" on note rows, read again whenever the list changes.
    val now = remember(visible) { System.currentTimeMillis() }
    // A new filter or sort starts at the top; coming back to the tab keeps the place.
    val filterKey = "${selectedFolder?.id}|${sort.key}|$bySource|$byTag"
    var shownFilter by rememberSaveable(type) { mutableStateOf(filterKey) }
    LaunchedEffect(filterKey) {
        if (filterKey != shownFilter) {
            shownFilter = filterKey
            lazyState.scrollToItem(0)
        }
    }
    Column(modifier) {
        FilterRow {
            SortMenuChip(ListSort.options(codes, logins, notes), sort, ListSort.default(codes, logins, notes)) { sorts.set(type, it) }
            if (folders.isNotEmpty() || !codes) FolderMenuChip(folders, counts, ofType.size, selectedFolder, onFolder,
                onNewFolder = if (codes) null else {{ onEditFolder(null) }}, onEditFolder, onDeleteFolder)
            if (appLogins) LoginSourceMenuChip(source, onSource)
            if (tagCounts.isNotEmpty()) TagMenuChip(tagCounts, byTag, onTag)
        }
        val label = tab.label.lowercase(Locale.ROOT)
        when {
            // Most used and Suggested wait for the counts, so the list doesn't reshuffle as it opens.
            loadedUsage == null && (sort == ListSort.MOST_USED || sort == ListSort.SUGGESTED) -> Spacer(Modifier.weight(1f))
            visible.isEmpty() -> EmptyState(type.icon, when {
                    bySource != LoginSource.ALL -> stringResource(R.string.lists_empty_no_match, label)
                    byTag != null -> stringResource(R.string.notebook_empty_tag)
                    selectedFolder != null -> stringResource(R.string.lists_empty_folder)
                    else -> stringResource(R.string.lists_empty_none, label)
                }, null, // An icon, one line and at most one action, the same on every list.
                Modifier.weight(1f).fillMaxWidth(),
                actionLabel = if (onAdd != null && selectedFolder == null && bySource == LoginSource.ALL && byTag == null)
                    stringResource(R.string.lists_add_item, type.itemLabel.lowercase(Locale.ROOT)) else null,
                onAction = onAdd, tintIndex = type.tintIndex)
            // EntryListRow shows the "Most used" badge on the logins in LocalMostUsedLogins.
            else -> CompositionLocalProvider(LocalMostUsedLogins provides mostUsed, LocalUseCounts provides useCounts) { LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = lazyState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = searchButtonPadding(24.dp)),
                verticalArrangement = if (codes) Arrangement.spacedBy(10.dp) else Arrangement.Top) {
                if (codes) items(visible, key = { it.entry.id }) { item ->
                    Box(Modifier.animateItemPlacement()) { CodeTile(item.entry, copy, open = { select(item.entry.id) }) }
                }
                else if (notes) notebookItems(visible, notebookLabels, selectedId, now, copy, authenticate, select)
                else itemsIndexed(visible, key = { _, item -> item.entry.id }) { position, item ->
                    EntryRowWithActions(item, position, visible.size, item.entry.id == selectedId, false, copy, authenticate,
                        Modifier.animateItemPlacement()) { select(item.entry.id) }
                }
            } }
        }
    }
}

/** "Recent first ▾": the list's order. */
@Composable
private fun SortMenuChip(options: List<ListSort>, sort: ListSort, default: ListSort, onSort: (ListSort) -> Unit) {
    FilterMenuChip(stringResource(R.string.filter_sort), sortLabel(sort), sort != default) { close ->
        options.forEach { option ->
            FilterMenuChoice(sortLabel(option), sort == option, { close(); onSort(option) })
        }
    }
}

/**
 * "All folders ▾": every folder with its count; choosing one filters the list. Below them, New folder and, with a
 * folder chosen, Rename folder and Delete folder.
 */
@Composable
private fun FolderMenuChip(folders: List<VaultGroup>, counts: Map<String, Int>, total: Int, selected: VaultGroup?,
    onFolder: (String?) -> Unit, onNewFolder: (() -> Unit)?, onEditFolder: (VaultGroup?) -> Unit,
    onDeleteFolder: (VaultGroup) -> Unit) {
    val sorted = remember(folders) {
        val collator = com.privatevault.app.search.ListOrder.nameCollator()
        folders.sortedWith { a, b -> collator.compare(com.privatevault.app.search.ListOrder.nameKey(a.name),
            com.privatevault.app.search.ListOrder.nameKey(b.name)) }
    }
    val allFolders = stringResource(R.string.filter_all_folders)
    FilterMenuChip(stringResource(R.string.filter_folder), selected?.name ?: allFolders, selected != null) { close ->
        FilterMenuChoice(allFolders, selected == null, { close(); onFolder(null) },
            description = quantityText(R.plurals.lists_folder_all_description, total, total), trailing = total.toString())
        sorted.forEach { folder ->
            val count = counts[folder.id] ?: 0
            FilterMenuChoice(folder.name, selected?.id == folder.id, { close(); onFolder(folder.id) },
                description = quantityText(R.plurals.lists_folder_description, count, folder.name, count),
                trailing = count.toString())
        }
        if (onNewFolder != null || selected != null) HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
        if (onNewFolder != null) FilterMenuAction(stringResource(R.string.lists_new_folder), NuvoriIcons.Add) { close(); onNewFolder() }
        if (selected != null) {
            FilterMenuAction(stringResource(R.string.lists_rename_folder), NuvoriIcons.Edit) { close(); onEditFolder(selected) }
            FilterMenuAction(stringResource(R.string.lists_delete_folder), NuvoriIcons.Delete) { close(); onDeleteFolder(selected) }
        }
    }
}

/** "All logins ▾": logins for websites, for Android apps, or both ([LoginSource]). */
@Composable
private fun LoginSourceMenuChip(source: LoginSource, onSource: (LoginSource) -> Unit) {
    val options = listOf(LoginSource.ALL to R.string.filter_all_logins, LoginSource.WEBSITES to R.string.app_logins_websites,
        LoginSource.APPS to R.string.app_logins_apps)
    val label = stringResource(options.first { it.first == source }.second)
    FilterMenuChip(stringResource(R.string.filter_show), label, source != LoginSource.ALL) { close ->
        options.forEach { (option, text) ->
            FilterMenuChoice(stringResource(text), source == option, { close(); onSource(option) })
        }
    }
}

@Composable
private fun sortLabel(sort: ListSort): String = stringResource(when (sort) {
    ListSort.RECENT -> R.string.lists_sort_recent
    ListSort.NAME -> R.string.lists_sort_name
    ListSort.FAVORITES -> R.string.lists_sort_favorites
    ListSort.MOST_USED -> R.string.lists_sort_most_used
    ListSort.SUGGESTED -> R.string.lists_sort_suggested
})

/** The plurals for "512 passwords" and "12 of 512 passwords", read by the count beside the list's title. */
internal fun countPlurals(type: EntryType): Pair<Int, Int> = when (type) {
    EntryType.PASSWORD -> R.plurals.lists_count_passwords to R.plurals.lists_count_passwords_of
    EntryType.AUTHENTICATOR -> R.plurals.lists_count_codes to R.plurals.lists_count_codes_of
    EntryType.NOTE -> R.plurals.lists_count_notes to R.plurals.lists_count_notes_of
    EntryType.QUESTION -> R.plurals.lists_count_questions to R.plurals.lists_count_questions_of
    EntryType.AUTOFILL -> R.plurals.lists_count_profiles to R.plurals.lists_count_profiles_of
    EntryType.CARD, EntryType.PASS -> R.plurals.lists_count_items to R.plurals.lists_count_items_of
    EntryType.PIN -> R.plurals.pins_count to R.plurals.pins_count_of
}

/** A plural from the resources, read like [stringResource] so it follows a language change. */
@Composable
@ReadOnlyComposable
internal fun quantityText(@PluralsRes id: Int, count: Int, vararg args: Any): String {
    LocalConfiguration.current
    return LocalContext.current.resources.getQuantityString(id, count, *args)
}

/** Every tag on [notes], with how many notes carry it ([NotebookList.tagCounts]). */
internal fun notebookTags(notes: List<EntryWithDetails>): List<NotebookList.TagCount> =
    NotebookList.tagCounts(notes.map { it.entry.tags })
