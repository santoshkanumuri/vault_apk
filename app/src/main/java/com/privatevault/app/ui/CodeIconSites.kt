package com.privatevault.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.loginIconSite

private val TOP_LEVEL = Regex("\\.[a-z]{2,}$", RegexOption.IGNORE_CASE)

/**
 * The website whose icon a code shows. Nuvori for Windows uses the same rules (`codeSite` in
 * src/lib/siteIcons.ts), so a code looks the same on every device. A code has no website of its own:
 * 1. the icon site of a login that links this code ([loginIconSite], so a login for an Android app counts too);
 * 2. its issuer, when that is a host ("github.com");
 * 3. the website of the logins with the same title, when they all share one host.
 * Null otherwise: the issuer name then goes to the brand lookup ([SiteIconSet.brandDomain]).
 */
internal fun codeIconSite(code: VaultEntry, logins: List<VaultEntry>): String? {
    fun site(login: VaultEntry): String? = loginIconSite(login).takeIf { SiteIconLogic.hostOf(it) != null }
    logins.firstOrNull { it.linkedAuthenticatorId == code.id && site(it) != null }?.let { return site(it) }
    val title = code.title.trim()
    if (SiteIconLogic.hostOf(title) != null && TOP_LEVEL.containsMatchIn(title)) return title
    if (title.isEmpty()) return null
    val same = logins.filter { it.title.trim().equals(title, ignoreCase = true) && site(it) != null }
    val hosts = same.mapTo(HashSet()) { SiteIconLogic.hostOf(site(it)) }
    return if (hosts.size == 1) site(same.first()) else null
}

/** Code id to [codeIconSite], for every code in [entries] that has one. */
internal fun codeIconSites(entries: List<VaultEntry>): Map<String, String> {
    val logins = entries.filter { it.type == EntryType.PASSWORD }
    return entries.filter { it.type == EntryType.AUTHENTICATOR }
        .mapNotNull { code -> codeIconSite(code, logins)?.let { code.id to it } }.toMap()
}

/** [codeIconSites] of the open vault. Empty outside it: codes then fall back to their issuer name. */
internal val LocalCodeIconSites = compositionLocalOf<Map<String, String>> { emptyMap() }

@Composable
internal fun CodeIconSitesProvider(entries: List<VaultEntry>, content: @Composable () -> Unit) {
    val sites = remember(entries) { codeIconSites(entries) }
    CompositionLocalProvider(LocalCodeIconSites provides sites, content = content)
}

@Composable
internal fun CodeIconSitesProvider(viewModel: VaultViewModel, content: @Composable () -> Unit) {
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val plain = remember(entries) { entries.map { it.entry } }
    CodeIconSitesProvider(plain, content)
}

/** A code's icon: its website's ([LocalCodeIconSites]), else its issuer's brand, else its letter. */
@Composable
internal fun CodeAvatar(code: VaultEntry, modifier: Modifier = Modifier, size: Dp = 36.dp) =
    NuvoriAvatar(code.title, modifier, size, site = LocalCodeIconSites.current[code.id], brand = code.title)
