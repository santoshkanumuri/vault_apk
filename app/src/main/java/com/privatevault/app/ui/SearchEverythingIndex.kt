package com.privatevault.app

import android.content.res.Resources
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.PasskeySummary
import com.privatevault.app.data.SignInMethod
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.pins.PinItem
import com.privatevault.app.search.EverythingSearch
import com.privatevault.app.search.SearchDoc
import com.privatevault.app.search.SearchKind
import com.privatevault.app.search.SearchWeights
import com.privatevault.app.search.WordSearch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/*
 * What Search everything (search design A) finds, built from what the app already holds in memory: items of every type,
 * groups, folders, passkeys, sign-in methods, the Settings pages and the help answers. Matching, grouping and ranking are in
 * search/EverythingSearch.kt. Rows show only what list rows show: never a password, answer, code, setup key, security
 * code, full card number, or more of a note than its first line.
 */

/** Where a search result leads. */
internal sealed interface SearchTarget {
    data class Item(val id: String, val type: EntryType) : SearchTarget
    data class Group(val id: String) : SearchTarget
    data class Folder(val id: String, val type: EntryType) : SearchTarget
    /** A saved passkey: the Passkeys page opens with it in view and its details open. */
    data class Passkey(val id: String) : SearchTarget
    /** A site's sign-in methods: the Sign-ins page opens with that site in view. */
    data class SignIn(val site: String) : SearchTarget
    /** A Settings page by its key in SettingsDialog, or [PASSWORD_HEALTH_PAGE]. */
    data class Page(val page: String) : SearchTarget
    /** A help answer by its place in the Help page's list: the page opens with it open and in view. */
    data class Help(val index: Int) : SearchTarget
    /** A PIN: its sheet opens and asks first. */
    data class Pin(val id: String) : SearchTarget
}

/** Password health opens over the vault, not inside Settings. */
internal const val PASSWORD_HEALTH_PAGE = "Password health"

/** One result: what it matches on and shows ([doc]), where it leads, and what its row shows before the text. */
internal class SearchHit(
    val doc: SearchDoc,
    val target: SearchTarget,
    val entry: VaultEntry? = null,
    /** A PIN by name, and the card or login it is linked to; never the PIN itself. */
    val pin: PinItem? = null,
    val pinLink: VaultEntry? = null,
    val icon: ImageVector? = null,
    val tintIndex: Int = 0,
    val site: String? = null,
    val provider: String? = null,
    /** A group's items, for its mark. */
    val members: List<EntryWithDetails>? = null,
)

internal class SearchIndex(val hits: List<SearchHit>) {
    val docs: List<SearchDoc> = hits.map { it.doc }
    private val byKey = hits.associateBy { it.doc.key }
    fun hit(doc: SearchDoc): SearchHit? = byKey[doc.key]
    /** "Recently opened", before anything is typed: items opened on this phone, newest first. */
    val recent: List<SearchDoc> = EverythingSearch.recentlyOpened(docs)
}

internal val EntryType.searchKind: SearchKind get() = when (this) {
    EntryType.PASSWORD -> SearchKind.PASSWORDS
    EntryType.CARD -> SearchKind.CARDS
    EntryType.AUTHENTICATOR -> SearchKind.CODES
    EntryType.NOTE -> SearchKind.NOTES
    EntryType.QUESTION -> SearchKind.QUESTIONS
    EntryType.AUTOFILL -> SearchKind.AUTOFILL
    // Other cards are found with the cards, in the wallet.
    EntryType.PASS -> SearchKind.CARDS
    EntryType.PIN -> SearchKind.PINS
}

/** The group a destination's search puts first; Home and More keep the fixed order. */
internal val VaultTab.searchKind: SearchKind? get() = type?.searchKind

internal val SearchKind.labelRes: Int get() = when (this) {
    SearchKind.PASSWORDS -> R.string.search_kind_passwords
    SearchKind.CARDS -> R.string.search_kind_cards
    SearchKind.CODES -> R.string.search_kind_codes
    SearchKind.PINS -> R.string.search_kind_pins
    SearchKind.NOTES -> R.string.search_kind_notes
    SearchKind.QUESTIONS -> R.string.search_kind_questions
    SearchKind.AUTOFILL -> R.string.search_kind_autofill
    SearchKind.GROUPS -> R.string.groups_title
    SearchKind.FOLDERS -> R.string.search_kind_folders
    SearchKind.PASSKEYS -> R.string.search_kind_passkeys
    SearchKind.SIGN_INS -> R.string.search_kind_sign_ins
    SearchKind.SETTINGS -> R.string.search_kind_settings
    SearchKind.HELP -> R.string.search_kind_help
}

/** A page Search everything finds: its key in SettingsDialog, its name and description, extra words, and its icon. */
private class SearchablePage(val page: String, val title: Int, val description: Int, val words: Int, val icon: ImageVector)

/** The Settings pages in the order the Settings list shows them, then Devices & sync, Sign-ins and Password health. */
private val searchablePages: List<SearchablePage> by lazy {
    listOf(
        SearchablePage(SettingsPages.SECURITY, R.string.settings_page_lock, R.string.settings_search_lock, R.string.search_words_security, NuvoriIcons.Lock),
        SearchablePage(SettingsPages.LOCK_CODE, R.string.lock_settings_title, R.string.lock_search, R.string.lock_search_words, PinGlyphs.Padlock),
        SearchablePage(SettingsPages.WAYS_BACK_IN, R.string.wbi_title, R.string.wbi_search, R.string.wbi_search_words, NuvoriIcons.LogIn),
        SearchablePage(SettingsPages.RECOVERY_KIT, R.string.recovery_kit_title, R.string.settings_search_recovery_kit, R.string.settings_search_recovery_kit_words, NuvoriIcons.Shield),
        SearchablePage(SettingsPages.AUTOFILL, R.string.settings_page_autofill, R.string.fill_logins_and_open_codes_quickly, R.string.search_words_autofill, NuvoriIcons.Password),
        SearchablePage(SettingsPages.PASSKEYS, R.string.passkeys, R.string.sign_in_without_passwords_android_14_or, R.string.search_words_passkeys, NuvoriIcons.Passkey),
        SearchablePage(SettingsPages.QUICK_COPY, R.string.settings_page_quick_copy, R.string.settings_search_quick_copy, R.string.settings_search_quick_copy_words, NuvoriIcons.Copy),
        SearchablePage(SettingsPages.WATCH, R.string.watch, R.string.show_authenticator_codes_on_wear_os, R.string.search_words_watch, NuvoriIcons.Watch),
        SearchablePage(SettingsPages.BACKUP, R.string.settings_page_backup, R.string.settings_search_backup, R.string.search_words_backup, NuvoriIcons.Cloud),
        SearchablePage(SettingsPages.IMPORT, R.string.settings_page_import, R.string.settings_search_import, R.string.settings_search_import_words, NuvoriIcons.Import),
        SearchablePage(SettingsPages.IMPORT_CODES, R.string.import_authenticator_codes, R.string.move_codes_from_another_app, R.string.search_words_import_codes, NuvoriIcons.Code),
        SearchablePage(SettingsPages.EXPORT, R.string.settings_page_export, R.string.settings_search_export, R.string.settings_search_export_words, NuvoriIcons.Upload),
        SearchablePage(SettingsPages.PASSWORD_TOOLS, R.string.settings_page_password_tools, R.string.settings_search_password_tools, R.string.settings_search_password_tools_words, NuvoriIcons.Wrench),
        SearchablePage(SettingsPages.RECENTLY_DELETED, R.string.recently_deleted, R.string.restore_items_deleted_in_the_last_30_day, R.string.search_words_deleted, NuvoriIcons.Delete),
        SearchablePage(SettingsPages.WIDGET, R.string.widget_title, R.string.widget_search_page, R.string.widget_search_page_words, NuvoriIcons.Phone),
        SearchablePage(SettingsPages.APPEARANCE, R.string.appearance, R.string.light_or_dark_colors_and_website_icons, R.string.search_words_appearance, NuvoriIcons.Palette),
        SearchablePage(SettingsPages.HOME_LAYOUT, R.string.hl_title, R.string.hl_search, R.string.hl_search_words, NuvoriIcons.Home),
        // NFC card import moved into Autofill; the old name opens it there (SettingsPages.canonical).
        SearchablePage("Cards and NFC", R.string.contactless_cards, R.string.optional_contactless_card_scanning, R.string.search_words_cards, NuvoriIcons.Nfc),
        SearchablePage("Help", R.string.help, R.string.answers_and_shortcuts_for_common_tasks, R.string.search_words_help, NuvoriIcons.Question),
        SearchablePage("About", R.string.about, R.string.privacy_and_security_limits, R.string.search_words_about, NuvoriIcons.Info),
        SearchablePage("Android devices", R.string.devices_sync, R.string.search_page_devices, R.string.search_words_devices, NuvoriIcons.Devices),
        SearchablePage("Sign-ins", R.string.sign_ins, R.string.search_page_sign_ins, R.string.search_words_sign_ins, NuvoriIcons.LogIn),
        SearchablePage(PASSWORD_HEALTH_PAGE, R.string.password_health_title, R.string.password_health_settings_text, R.string.search_words_health, NuvoriIcons.Shield),
    )
}

/**
 * Everything search can find, in [SearchKind] order. Item fields are the ones every list already searched
 * ([searchFields]); rows show [entrySubtitle], what the lists show. [help] is [helpSearchAnswers]. [mostUsed] and
 * [passkeyLogins] are the logins with the flame and with a passkey mark, which rank and show as in the lists.
 */
internal fun buildSearchIndex(
    resources: Resources,
    entries: List<EntryWithDetails>,
    groups: List<VaultGroup>,
    passkeys: List<PasskeySummary>,
    signIns: List<SignInMethod>,
    help: List<Triple<Int, String, String>>,
    mostUsed: Set<String> = emptySet(),
    passkeyLogins: Set<String> = emptySet(),
    pins: List<PinItem> = emptyList(),
): SearchIndex {
    val hits = ArrayList<SearchHit>(entries.size + groups.size + passkeys.size + signIns.size + help.size + 16)
    entries.forEach { item ->
        val entry = item.entry
        hits += SearchHit(
            SearchDoc(entry.type.searchKind, entry.id, entry.title, entrySubtitle(item), searchFields(item),
                entry.favorite, entry.updatedAt, entry.lastOpenedAt,
                mostUsed = entry.type == EntryType.PASSWORD && entry.id in mostUsed,
                passkey = entry.type == EntryType.PASSWORD && entry.id in passkeyLogins),
            SearchTarget.Item(entry.id, entry.type), entry = entry)
    }
    val plainGroups = groups.filter { it.folderType == null }
    val members = if (plainGroups.isEmpty()) emptyMap() else groupMembers(entries)
    plainGroups.forEach { group ->
        val items = members[group.id].orEmpty()
        hits += SearchHit(
            SearchDoc(SearchKind.GROUPS, group.id, group.name, groupCountLine(resources, items),
                listOfNotNull(WordSearch.field(group.name, SearchWeights.TITLE), WordSearch.field(group.notes, SearchWeights.NOTES))),
            SearchTarget.Group(group.id), members = items)
    }
    // Folders the lists filter by. Card folders have no list to open, so they stay out.
    groups.forEach { folder ->
        val type = folder.folderType ?: return@forEach
        if (type == EntryType.CARD) return@forEach
        hits += SearchHit(
            SearchDoc(SearchKind.FOLDERS, folder.id, folder.name,
                resources.getString(R.string.search_folder_in, resources.getString(type.searchKind.labelRes)),
                listOfNotNull(WordSearch.field(folder.name, SearchWeights.TITLE), WordSearch.field(folder.notes, SearchWeights.NOTES))),
            SearchTarget.Folder(folder.id, type), icon = NuvoriIcons.Folder, tintIndex = type.tintIndex)
    }
    hits += pinHits(pins, entries)
    passkeys.forEach { passkey ->
        val subtitle = if (passkey.username.isBlank()) resources.getString(R.string.search_passkey)
            else resources.getString(R.string.search_passkey_for, passkey.username)
        hits += SearchHit(
            SearchDoc(SearchKind.PASSKEYS, passkey.id, passkey.rpId, subtitle,
                listOfNotNull(WordSearch.field(passkey.rpId, SearchWeights.TITLE), WordSearch.field(passkey.username, SearchWeights.ACCOUNT)),
                changedAt = passkey.createdAt),
            SearchTarget.Passkey(passkey.id), icon = NuvoriIcons.Passkey, site = passkey.rpId)
    }
    // One row per site, provider and account, as the Sign-ins page lists them; it opens on the site.
    signIns.filter { !it.pendingDelete }.forEach { method ->
        val provider = SignInMarks.name(method.provider)
        hits += SearchHit(
            SearchDoc(SearchKind.SIGN_INS, "${method.site}\n${method.provider}\n${method.accountKey}", method.site,
                resources.getString(R.string.search_sign_in_with, SignInMethodsLogic.label(method)),
                listOfNotNull(WordSearch.field(method.site, SearchWeights.TITLE), WordSearch.field(provider, SearchWeights.TAGS),
                    WordSearch.field(method.account, SearchWeights.ACCOUNT)),
                changedAt = method.lastUsedAt),
            SearchTarget.SignIn(method.site), provider = method.provider)
    }
    searchablePages.forEach { page ->
        val title = resources.getString(page.title)
        val description = resources.getString(page.description)
        hits += SearchHit(
            SearchDoc(SearchKind.SETTINGS, page.page, title, description, listOfNotNull(
                WordSearch.field(title, SearchWeights.TITLE),
                WordSearch.field(description, SearchWeights.NOTES),
                WordSearch.field(resources.getString(page.words), SearchWeights.TAGS))),
            SearchTarget.Page(page.page), icon = page.icon)
    }
    val answerLabel = resources.getString(R.string.search_help_answer)
    help.forEach { (index, question, answer) ->
        hits += SearchHit(
            SearchDoc(SearchKind.HELP, index.toString(), question, answerLabel,
                listOfNotNull(WordSearch.field(question, SearchWeights.TITLE), WordSearch.field(answer, SearchWeights.NOTES))),
            SearchTarget.Help(index), icon = NuvoriIcons.Question)
    }
    return SearchIndex(hits)
}

/**
 * A passkey, sign-in or help answer chosen in search, for its page to bring into view (and open) once Settings shows
 * it. The page clears it when done; closing Settings clears it too.
 */
internal object SearchReveal {
    var target by mutableStateOf<SearchTarget?>(null)

    fun done(shown: SearchTarget) {
        if (target == shown) target = null
    }
}

/**
 * Ctrl+K and "/" on a hardware keyboard (MainActivity): open Search everything while the vault shows a screen that has
 * it. [available] is kept by the vault's home screen.
 */
internal object SearchShortcut {
    @Volatile var available: Boolean = false
    /** True while the round search button shows, so snackbars rise above it (PrivateVaultApp). */
    var buttonShown by mutableStateOf(false)
    private val requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val opens: SharedFlow<Unit> = requests.asSharedFlow()

    /** True when search opens, so the key is used; false lets the key go on as usual. */
    fun request(): Boolean = available && requests.subscriptionCount.value > 0 && requests.tryEmit(Unit)
}
