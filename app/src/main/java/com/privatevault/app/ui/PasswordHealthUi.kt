package com.privatevault.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.HealthIssue
import com.privatevault.app.security.HealthLogin
import com.privatevault.app.security.PASSWORD_STRENGTH_LABELS
import com.privatevault.app.security.PasswordHealth
import com.privatevault.app.security.PasswordHealthIgnored
import com.privatevault.app.security.PasswordHealthReport
import com.privatevault.app.security.healthSiteKey
import com.privatevault.app.security.passwordStrengthScore
import com.privatevault.app.security.websiteToOpen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/*
 * Password health (PWD-1): one page with reused, weak and old passwords, worked out on this phone (rules in
 * security/PasswordHealth.kt). It opens over the vault, so a login opened from it slides in on top and Back returns
 * here. The results live only while this page is open and the vault is unlocked; no password is ever shown,
 * logged or written anywhere.
 */

/** Saved logins as Password health sees them. [changedAt]: newest Previous passwords time by login id. */
private fun healthLogins(entries: List<EntryWithDetails>, changedAt: Map<String, Long>): List<HealthLogin> =
    entries.filter { it.entry.type == EntryType.PASSWORD }.map { healthLogin(it.entry, changedAt[it.entry.id]) }

private fun healthLogin(entry: VaultEntry, newestReplacedAt: Long?) = HealthLogin(entry.id, entry.title,
    entry.secondaryValue, healthSiteKey(entry.tertiaryValue, entry.title), entry.createdAt, newestReplacedAt)

/**
 * The login editor's "Also used by N other logins" under the password field, or null. [editingId] is the login
 * being edited (null for a new one); [website] and [title] are the editor's current fields. In memory only.
 */
@Composable
internal fun passwordReuseHint(editingId: String?, password: String, website: String, title: String,
    entries: List<EntryWithDetails>): String? {
    val count = remember(editingId, password, website, title, entries) {
        if (password.isEmpty()) 0 else {
            // Site keys only for the few logins with the same password, not for every login on each keystroke.
            val sharing = entries.filter { it.entry.type == EntryType.PASSWORD && it.entry.id != editingId &&
                it.entry.secondaryValue == password }
            if (sharing.isEmpty()) 0
            else PasswordHealth.alsoUsedBy(password, healthSiteKey(website, title), sharing.map { healthLogin(it.entry, null) })
        }
    }
    val resources = LocalContext.current.resources
    return if (count > 0) resources.getQuantityString(R.plurals.password_health_also_used_by, count, count) else null
}

/** Settings, next to the exact duplicates check: opens Password health. */
@Composable
internal fun PasswordHealthSettingsSection(open: () -> Unit) {
    // A row in Settings > Password tools; the page itself opens over the vault.
    val title = stringResource(R.string.password_health_title)
    SettingsRow(title, open, icon = NuvoriIcons.Shield, supporting = stringResource(R.string.pages_tools_health_supporting),
        info = SettingsInfo(title, stringResource(R.string.password_health_settings_text)))
}

/**
 * The Password health page over the vault. [covered]: a login or the editor is open on top of it, so Back and
 * accessibility belong to that. [openLogin] shows a login; [close] closes the page.
 */
@Composable
internal fun PasswordHealthOverlay(visible: Boolean, covered: Boolean, viewModel: VaultViewModel,
    openLogin: (String) -> Unit, close: () -> Unit) {
    val reduceMotion = rememberReduceMotion()
    val slide = slideDistancePx()
    AnimatedVisibility(visible, enter = NuvoriMotion.enter(true, slide, reduceMotion),
        exit = NuvoriMotion.exit(false, slide, reduceMotion)) {
        BackHandler(enabled = visible && !covered, onBack = close)
        Surface(if (covered) Modifier.fillMaxSize().clearAndSetSemantics { } else Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background) {
            PasswordHealthPage(viewModel, openLogin, close)
        }
    }
}

@Composable
private fun PasswordHealthPage(viewModel: VaultViewModel, openLogin: (String) -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val ignoredIds by remember { PasswordHealthIgnored.ids(context) }.collectAsStateWithLifecycle()
    var failed by remember { mutableStateOf(false) }
    // Worked out off the main thread whenever the logins or the ignored list change; dropped when the page closes
    // or the vault locks (the vault screen leaves composition).
    val report by produceState<PasswordHealthReport?>(null, entries, ignoredIds) {
        val changedAt = try { viewModel.passwordChangeTimes() } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true; return@produceState }
        val ignored = ignoredIds.toHashSet()
        value = withContext(Dispatchers.Default) {
            PasswordHealth.report(healthLogins(entries, changedAt), ignored, System.currentTimeMillis())
        }
        failed = false
    }
    val byId = remember(entries) { entries.filter { it.entry.type == EntryType.PASSWORD }.associateBy { it.entry.id } }
    val ignoredNotice = stringResource(R.string.password_health_ignored_notice)
    val undo = stringResource(R.string.password_health_undo)
    val setIgnored: (EntryWithDetails, Boolean) -> Unit = { item, ignore ->
        val app = context.applicationContext
        PasswordHealthIgnored.set(app, item.entry.id, ignore)
        if (ignore) viewModel.notify(ignoredNotice.format(item.entry.title.ifBlank { "Untitled" }), StatusKind.NEUTRAL, undo) {
            PasswordHealthIgnored.set(app, item.entry.id, false)
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            BackIcon(close)
            Text(stringResource(R.string.password_health_title), Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            InfoButton(SettingsInfo(stringResource(R.string.password_health_title), stringResource(R.string.password_health_intro)))
        }
        LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxWidth().align(Alignment.CenterHorizontally).weight(1f),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "intro") {
                Text(stringResource(R.string.sc_health_caption), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            }
            val current = report
            if (failed) item(key = "failed") {
                StatusBanner(kind = StatusKind.ERROR, message = stringResource(R.string.password_health_failed))
            } else if (current == null) item(key = "checking") {
                StatusBanner(kind = StatusKind.PROGRESS, message = stringResource(R.string.password_health_checking))
            } else if (byId.isEmpty()) item(key = "empty") {
                StatusBanner(kind = StatusKind.INFO, message = stringResource(R.string.password_health_no_logins))
            } else healthSections(current, byId, ignoredIds.toSet(), viewModel, openLogin, setIgnored)
        }
    }
}

private fun LazyListScope.healthSections(report: PasswordHealthReport, byId: Map<String, EntryWithDetails>,
    ignoredIds: Set<String>, viewModel: VaultViewModel, openLogin: (String) -> Unit,
    setIgnored: (EntryWithDetails, Boolean) -> Unit) {
    item(key = "summary") {
        val attention = report.needsAttention
        if (attention == 0) StatusBanner(kind = StatusKind.SUCCESS, title = stringResource(R.string.password_health_all_good_title),
            message = stringResource(R.string.sc_health_all_good))
        else StatusBanner(kind = StatusKind.WARNING,
            title = LocalContext.current.resources.getQuantityString(R.plurals.password_health_attention, attention, attention),
            message = stringResource(R.string.sc_health_attention))
    }

    val groups = report.reused.map { group -> group to group.shownIds.mapNotNull(byId::get) }.filter { it.second.isNotEmpty() }
    if (groups.isNotEmpty()) {
        sectionHeader("reused", R.string.password_health_reused_title, R.string.sc_health_reused, R.string.password_health_reused_text)
        groups.forEach { (group, shown) ->
            item(key = "reused-group:${group.loginIds.first()}") {
                val resources = LocalContext.current.resources
                val size = group.loginIds.size
                val hidden = size - group.shownIds.size
                Column(Modifier.padding(top = 4.dp, start = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(resources.getQuantityString(R.plurals.password_health_reused_group, size, size),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (hidden > 0) Text(resources.getQuantityString(R.plurals.password_health_reused_group_ignored, hidden, hidden),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            loginRows("reused:${group.loginIds.first()}", shown, ignoredIds, viewModel, openLogin, setIgnored) { null }
        }
    }

    val weak = report.weak.mapNotNull(byId::get)
    if (weak.isNotEmpty()) {
        sectionHeader("weak", R.string.password_health_weak_title, R.string.sc_health_weak, R.string.password_health_weak_text)
        loginRows("weak", weak, ignoredIds, viewModel, openLogin, setIgnored) { item ->
            stringResource(R.string.password_health_strength, PASSWORD_STRENGTH_LABELS[passwordStrengthScore(item.entry.secondaryValue)])
        }
    }

    val old = report.old.filter { it.loginId in byId }
    if (old.isNotEmpty()) {
        val oldById = old.associateBy { it.loginId }
        sectionHeader("old", R.string.password_health_old_title, R.string.sc_health_old, R.string.password_health_old_text)
        loginRows("old", old.mapNotNull { byId[it.loginId] }, ignoredIds, viewModel, openLogin, setIgnored) { item ->
            val aged = oldById.getValue(item.entry.id)
            val date = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(aged.setAt))
            stringResource(if (aged.fromHistory) R.string.password_health_changed_on else R.string.password_health_added_on, date)
        }
    }

    val ignored = report.ignored.mapNotNull(byId::get)
    if (ignored.isNotEmpty()) {
        sectionHeader("ignored", R.string.password_health_ignored_title, R.string.sc_health_ignored, R.string.password_health_ignored_text)
        loginRows("ignored", ignored, ignoredIds, viewModel, openLogin, setIgnored) { item ->
            report.issues[item.entry.id].orEmpty().map { issue ->
                stringResource(when (issue) {
                    HealthIssue.REUSED -> R.string.password_health_issue_reused
                    HealthIssue.WEAK -> R.string.password_health_issue_weak
                    HealthIssue.OLD -> R.string.password_health_issue_old
                })
            }.ifEmpty { listOf(stringResource(R.string.password_health_no_issues)) }.joinToString(" · ")
        }
    }
}

/** A section's title, one short line under it, and (i) for the longer explanation ([more]). */
private fun LazyListScope.sectionHeader(key: String, title: Int, text: Int, more: Int) {
    item(key = "header:$key") {
        Row(Modifier.padding(top = 16.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            InfoButton(SettingsInfo(stringResource(title), stringResource(more)))
        }
    }
}

private fun LazyListScope.loginRows(section: String, logins: List<EntryWithDetails>, ignoredIds: Set<String>,
    viewModel: VaultViewModel, openLogin: (String) -> Unit, setIgnored: (EntryWithDetails, Boolean) -> Unit,
    detail: @Composable (EntryWithDetails) -> String?) {
    itemsIndexed(logins, key = { _, item -> "$section:${item.entry.id}" }) { index, item ->
        HealthLoginRow(item, index, logins.size, detail(item), item.entry.id in ignoredIds, viewModel,
            open = { openLogin(item.entry.id) }, setIgnored = { setIgnored(item, it) })
    }
}

/** A login in one of the lists: tap opens it; the menu offers Change password (its website) and Ignore. */
@Composable
private fun HealthLoginRow(item: EntryWithDetails, index: Int, count: Int, detail: String?, ignored: Boolean,
    viewModel: VaultViewModel, open: () -> Unit, setIgnored: (Boolean) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val title = item.entry.title.ifBlank { "Untitled" }
    val subtitle = entrySubtitle(item)
    val cannotOpen = stringResource(R.string.linked_websites_cannot_open)
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().groupedSegment(index, count, scheme.raised, scheme.hairline).clip(segmentShape(index, count)),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 64.dp)
            .tappable(onClickLabel = stringResource(R.string.password_health_open_login), pressedScale = .985f, onClick = open)
            .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            EntryLeading(item.entry)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                Icon(NuvoriIcons.More, contentDescription = stringResource(R.string.password_health_actions, title),
                    modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                // The login's own website, like Open website on the login's page: http and https only.
                if (websiteToOpen(item.entry.tertiaryValue) != null) DropdownMenuItem(
                    text = { Text(stringResource(R.string.password_health_change_password)) },
                    onClick = { menu = false; if (!openWebsite(context, item.entry.tertiaryValue)) viewModel.notify(cannotOpen, StatusKind.WARNING) },
                    leadingIcon = { Icon(NuvoriIcons.Password, null, Modifier.size(18.dp)) })
                DropdownMenuItem(
                    text = { Text(stringResource(if (ignored) R.string.password_health_stop_ignoring else R.string.password_health_ignore)) },
                    onClick = { menu = false; setIgnored(!ignored) },
                    leadingIcon = { Icon(if (ignored) NuvoriIcons.Eye else NuvoriIcons.EyeOff, null, Modifier.size(18.dp)) })
            }
        }
    }
}
