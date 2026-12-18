package com.privatevault.app

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.privatevault.app.security.CodeSkipReason
import com.privatevault.app.security.ImportExtrasReview
import com.privatevault.app.security.ImportLeftOut
import com.privatevault.app.security.ImportedCardRow
import com.privatevault.app.security.SkippedCode
import com.privatevault.app.security.websiteLabel

/*
 * The password import review, a full page: how many logins, codes, folders, cards, favorites and linked websites the
 * file brings, what stays behind, the logins and cards to tick, and one Import button. Card numbers show their last
 * four digits only.
 */

/** The review's extras in words: the counts as rows, how each kind comes in (behind one (i)), and the warnings. */
private class ImportExtrasText(val rows: List<Triple<Int, androidx.compose.ui.graphics.vector.ImageVector, Int>>,
    val notes: List<String>, val warnings: List<String>)

@Composable
private fun importExtrasText(extras: ImportExtrasReview): ImportExtrasText {
    val resources = LocalContext.current.resources
    val rows = listOf(
        Triple(R.string.p2s_import_row_codes, NuvoriIcons.Code, extras.codes),
        Triple(R.string.p2s_import_row_folders, NuvoriIcons.Folder, extras.folders),
        Triple(R.string.p2s_import_row_cards, NuvoriIcons.Card, extras.cards.size),
        Triple(R.string.p2s_import_row_favorites, NuvoriIcons.Star, extras.favorites),
        Triple(R.string.p2s_import_row_websites, NuvoriIcons.ExternalLink, extras.linkedWebsites),
    ).filter { it.third > 0 }
    val notes = buildList {
        if (extras.codes > 0) add(stringResource(R.string.import_codes_explained))
        if (extras.separateCodes > 0) add(resources.getQuantityString(R.plurals.sc_import_separate_codes, extras.separateCodes, extras.separateCodes))
        if (extras.folders > 0) add(stringResource(R.string.import_folders_explained))
        if (extras.linkedWebsites > 0) add(stringResource(R.string.import_websites_explained))
    }
    val warnings = buildList {
        // Setup keys and hidden values that land in notes (shown without a tap) stay in view, not behind (i).
        extras.codesKeptInNotes.forEach { (reason, count) ->
            add(resources.getQuantityString(R.plurals.import_codes_in_notes, count, count, codeSkipReasonText(resources, reason)))
        }
        if (extras.hiddenFieldsInNotes > 0)
            add(resources.getQuantityString(R.plurals.import_hidden_fields, extras.hiddenFieldsInNotes, extras.hiddenFieldsInNotes))
        if (extras.codeConflicts > 0) add(resources.getQuantityString(R.plurals.import_code_conflicts, extras.codeConflicts, extras.codeConflicts))
        leftOutText(resources, extras.leftOut)?.let { add(it) }
        if (extras.leftOut.passkeys > 0) add(stringResource(R.string.import_passkeys_hint))
    }
    return ImportExtrasText(rows, notes, warnings)
}

/**
 * The password import review as its own page over the app: what the file holds as rows of counts, the warnings that
 * must stay in view, the choices for changed passwords, every login (new ones ticked), the cards, and one Import
 * button pinned at the bottom. Close, Back and Cancel all cancel the import, as the dialog did.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordImportReviewPage(preview: PasswordImportPreview, viewModel: VaultViewModel) {
    var filter by remember { mutableStateOf(PasswordImportFilter.ALL) }
    val visible = preview.items.filter { filter.matches(it.status) }
    val canImport = preview.items.filter { it.status == PasswordImportStatus.PASSWORD_DIFFERS }.all { it.decision != null }
    val extras = importExtrasText(preview.extras)
    val scheme = MaterialTheme.colorScheme
    // Read outside the dialog window, as PhotoViewer does: inside it the insets can read as zero, which would put
    // the Import button under the navigation bar.
    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
    Dialog(onDismissRequest = viewModel::cancelPasswordImport, properties = DialogProperties(usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize(), color = scheme.background) {
            Column(Modifier.fillMaxSize().padding(safeInsets)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = viewModel::cancelPasswordImport, modifier = Modifier.size(48.dp)) {
                        Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.p2s_import_close), modifier = Modifier.size(22.dp))
                    }
                    Text(stringResource(R.string.p2s_import_title), Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
                        // Kept in view at the top: the export file itself holds every password in plain text.
                        item(key = "readable") {
                            StatusBanner(kind = StatusKind.WARNING, message = stringResource(R.string.the_export_file_contains_readable_passwo))
                        }
                        item(key = "summary") {
                            ImportSummary(preview, extras, Modifier.padding(top = 16.dp))
                        }
                        // What won't come in, or lands in notes, stays in view.
                        itemsIndexed(extras.warnings, key = { index, _ -> "warning-$index" }) { _, warning ->
                            StatusBanner(kind = StatusKind.WARNING, message = warning, modifier = Modifier.padding(top = 8.dp))
                        }
                        if (preview.conflictCount > 0) item(key = "changed") {
                            val changedTitle = stringResource(R.string.p2s_import_changed_heading)
                            SettingsGroup(changedTitle, Modifier.padding(top = 16.dp),
                                info = SettingsInfo(changedTitle, stringResource(R.string.sc_import_changed))) {
                                SettingsRow(stringResource(R.string.keep_all_saved),
                                    { viewModel.setAllPasswordImportDecisions(PasswordImportDecision.KEEP_SAVED) },
                                    icon = NuvoriIcons.Check, end = RowEnd.Action)
                                SettingsRowDivider()
                                SettingsRow(stringResource(R.string.use_all_imported),
                                    { viewModel.setAllPasswordImportDecisions(PasswordImportDecision.USE_IMPORTED) },
                                    icon = NuvoriIcons.Import, end = RowEnd.Action)
                            }
                        }
                        item(key = "logins-head") {
                            Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.p2s_import_logins_heading), Modifier.padding(horizontal = 4.dp).semantics { heading() },
                                    style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    PasswordImportFilter.entries.forEach { option ->
                                        val count = preview.items.count { option.matches(it.status) }
                                        FilterChip(selected = filter == option, onClick = { filter = option }, shape = NuvoriShapes.Chip,
                                            label = { Text(stringResource(R.string.p2s_import_filter_count, option.label, count), maxLines = 1) })
                                    }
                                }
                            }
                        }
                        if (visible.isEmpty()) item(key = "logins-none") {
                            Text(stringResource(R.string.p2s_import_none_shown), Modifier.fillMaxWidth().padding(vertical = 16.dp),
                                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
                        }
                        itemsIndexed(visible, key = { _, item -> "login-${item.rowId}" }) { index, item ->
                            ImportLoginRow(item, index, visible.size, viewModel)
                        }
                        importedCardItems(preview.extras.cards, viewModel::setImportedCardSelected)
                    }
                }
                HorizontalDivider(color = scheme.hairline)
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                    SettingsPrimaryButton(stringResource(R.string.p2s_import_action), onClick = viewModel::confirmPasswordImport,
                        icon = NuvoriIcons.Import, enabled = canImport, modifier = Modifier.widthIn(max = 720.dp))
                }
            }
        }
    }
}

/** "In this file": one row per kind with its count. How the extras come in is behind the group's (i). */
@Composable
private fun ImportSummary(preview: PasswordImportPreview, extras: ImportExtrasText, modifier: Modifier = Modifier) {
    val title = stringResource(R.string.p2s_import_in_file)
    val rows = listOf(
        Triple(R.string.p2s_import_row_new, NuvoriIcons.Add, preview.newCount),
        Triple(R.string.p2s_import_row_saved, NuvoriIcons.Check, preview.alreadySavedCount),
        Triple(R.string.p2s_import_row_changed, NuvoriIcons.Password, preview.conflictCount),
        Triple(R.string.p2s_import_row_ambiguous, NuvoriIcons.Warning, preview.ambiguousCount),
        Triple(R.string.p2s_import_row_repeated, NuvoriIcons.Duplicate, preview.duplicateRows),
    ).filterIndexed { index, row -> index < 2 || row.third > 0 } + extras.rows
    SettingsGroup(title, modifier, info = if (extras.notes.isEmpty()) null
        else SettingsInfo(stringResource(R.string.sc_import_extras_how), extras.notes.joinToString("\n\n"))) {
        rows.forEachIndexed { index, (label, icon, count) ->
            if (index > 0) SettingsRowDivider()
            SettingsRow(stringResource(label), onClick = null, icon = icon, end = RowEnd.Value(count.toString(), chevron = false))
        }
    }
}

/** One login of the file: a tick for a new one, its state, its extras, and Keep saved / Use imported when it changed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImportLoginRow(item: PasswordImportItem, index: Int, count: Int, viewModel: VaultViewModel) {
    val scheme = MaterialTheme.colorScheme
    val selectLabel = stringResource(R.string.p2s_import_select, item.label)
    val tick = if (item.status == PasswordImportStatus.NEW) Modifier.toggleable(value = item.selected, role = Role.Checkbox,
        onValueChange = { viewModel.setPasswordImportSelected(item.rowId, it) }).semantics { contentDescription = selectLabel }
        else Modifier
    Column(Modifier.fillMaxWidth().groupedSegment(index, count, scheme.raised, scheme.hairline).clip(segmentShape(index, count))) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).then(tick)
            .padding(start = if (item.status == PasswordImportStatus.NEW) 4.dp else 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (item.status == PasswordImportStatus.NEW) Checkbox(checked = item.selected, onCheckedChange = null,
                modifier = Modifier.padding(horizontal = 4.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.label, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                ImportedLoginExtras(item)
                if (item.status == PasswordImportStatus.AMBIGUOUS) Text(stringResource(R.string.p2s_import_ambiguous_row),
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            StatusChip(when (item.status) {
                PasswordImportStatus.NEW -> StatusKind.INFO
                PasswordImportStatus.ALREADY_SAVED -> StatusKind.NEUTRAL
                PasswordImportStatus.PASSWORD_DIFFERS, PasswordImportStatus.AMBIGUOUS -> StatusKind.WARNING
            }, stringResource(when (item.status) {
                PasswordImportStatus.NEW -> R.string.p2s_import_status_new
                PasswordImportStatus.ALREADY_SAVED -> R.string.p2s_import_status_saved
                PasswordImportStatus.PASSWORD_DIFFERS -> R.string.p2s_import_status_differs
                PasswordImportStatus.AMBIGUOUS -> R.string.p2s_import_status_ambiguous
            }))
        }
        if (item.status == PasswordImportStatus.PASSWORD_DIFFERS) {
            val choices = listOf(PasswordImportDecision.KEEP_SAVED to R.string.p2s_import_keep_saved,
                PasswordImportDecision.USE_IMPORTED to R.string.p2s_import_use_imported)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                choices.forEachIndexed { position, (decision, label) ->
                    SegmentedButton(selected = item.decision == decision,
                        onClick = { viewModel.setPasswordImportDecision(item.rowId, decision) },
                        shape = SegmentedButtonDefaults.itemShape(index = position, count = choices.size)) {
                        Text(stringResource(label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** "Not imported: 3 secure notes, 2 identities." Null when everything came in. */
private fun leftOutText(resources: Resources, leftOut: ImportLeftOut): String? {
    if (!leftOut.any) return null
    val parts = listOf(
        R.plurals.import_left_secure_notes to leftOut.secureNotes,
        R.plurals.import_left_identities to leftOut.identities,
        R.plurals.import_left_cards to leftOut.cards,
        R.plurals.import_left_ssh_keys to leftOut.sshKeys,
        R.plurals.import_left_passkeys to leftOut.passkeys,
        R.plurals.import_left_logins_without_password to leftOut.loginsWithoutPassword,
        R.plurals.import_left_other to leftOut.other,
    ).filter { it.second > 0 }.map { (id, count) -> resources.getQuantityString(id, count, count) }
    return resources.getString(R.string.import_not_imported, parts.joinToString(", "))
}

internal fun codeSkipReasonText(resources: Resources, reason: CodeSkipReason): String = resources.getString(when (reason) {
    CodeSkipReason.HOTP -> R.string.import_code_reason_hotp
    CodeSkipReason.STEAM -> R.string.import_code_reason_steam
    CodeSkipReason.OTHER_TYPE -> R.string.import_code_reason_other_type
    CodeSkipReason.UNREADABLE -> R.string.import_code_reason_unreadable
    CodeSkipReason.OVER_LIMIT -> R.string.import_code_reason_over_limit
})

/**
 * The cards in the file, after the logins, in one group. New cards are ticked; already saved ones are listed but not
 * imported. What "already saved" means is behind the heading's (i).
 */
internal fun LazyListScope.importedCardItems(cards: List<ImportedCardRow>, onSelected: (Int, Boolean) -> Unit) {
    if (cards.isEmpty()) return
    item(key = "import-cards-heading") {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.import_cards_heading), Modifier.weight(1f).padding(horizontal = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            InfoButton(SettingsInfo(stringResource(R.string.p2s_import_cards_info_title), stringResource(R.string.import_cards_explained)))
        }
    }
    itemsIndexed(cards, key = { _, card -> "import-card-${card.index}" }) { position, card ->
        val scheme = MaterialTheme.colorScheme
        val digits = listOf(card.network, card.lastDigits).filter(String::isNotEmpty).let { parts ->
            if (card.lastDigits.isEmpty()) parts.joinToString(" ") else stringResource(R.string.import_card_digits, card.network, card.lastDigits).trim()
        }
        val label = listOf(card.title, digits, card.expiry).filter(String::isNotBlank).let { parts ->
            if (parts.size == 3) stringResource(R.string.import_card_row, parts[0], parts[1], parts[2]) else parts.joinToString(" · ")
        }
        val selectLabel = stringResource(R.string.import_card_select, label)
        val rowModifier = if (card.alreadySaved) Modifier else Modifier.toggleable(value = card.selected, role = Role.Checkbox,
            onValueChange = { onSelected(card.index, it) }).semantics { contentDescription = selectLabel }
        Row(Modifier.fillMaxWidth().groupedSegment(position, cards.size, scheme.raised, scheme.hairline)
            .clip(segmentShape(position, cards.size)).then(rowModifier).heightIn(min = 56.dp)
            .padding(start = if (card.alreadySaved) 16.dp else 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!card.alreadySaved) Checkbox(checked = card.selected, onCheckedChange = null, modifier = Modifier.padding(horizontal = 4.dp))
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            StatusChip(if (card.alreadySaved) StatusKind.NEUTRAL else StatusKind.INFO,
                stringResource(if (card.alreadySaved) R.string.import_card_already_saved else R.string.import_card_new))
        }
    }
}

/** Under a login: whether its 2FA code comes along, and the other websites it will fill on. */
@Composable
internal fun ImportedLoginExtras(item: PasswordImportItem) {
    if (!item.hasCode && item.linkedWebsites.isEmpty()) return
    Column(Modifier.padding(start = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (item.hasCode) Text(stringResource(R.string.import_login_has_code), style = MaterialTheme.typography.bodySmall)
        if (item.linkedWebsites.isNotEmpty()) Text(
            stringResource(R.string.import_login_also_fills, item.linkedWebsites.joinToString(", ", transform = ::websiteLabel)),
            style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The accounts a code import leaves out, each with why: at most [shown] rows, then a count of the rest. Never a
 * setup key: a skipped line shows its label or its line number.
 */
@Composable
internal fun SkippedCodesList(skipped: List<SkippedCode>, shown: Int = 50) {
    if (skipped.isEmpty()) return
    val resources = LocalContext.current.resources
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(resources.getQuantityString(R.plurals.import_codes_skipped_heading, skipped.size, skipped.size), fontWeight = FontWeight.SemiBold)
        skipped.take(shown).forEach { code ->
            val name = when {
                code.label.isNotBlank() -> code.label
                code.line > 0 -> stringResource(R.string.import_code_line, code.line)
                else -> stringResource(R.string.import_code_unnamed)
            }
            Text(stringResource(R.string.import_code_skipped_row, name, codeSkipReasonText(resources, code.reason)),
                style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (skipped.size > shown) Text(resources.getQuantityString(R.plurals.import_codes_skipped_more, skipped.size - shown, skipped.size - shown),
            style = MaterialTheme.typography.bodySmall)
    }
}

/** Under the accounts of a code import: how many more there are than the list shows, and the ones left out. */
@Composable
internal fun ImportCodesFooter(notListed: Int, skipped: List<SkippedCode>) {
    if (notListed > 0) Text(LocalContext.current.resources.getQuantityString(R.plurals.import_codes_listed_more, notListed, notListed),
        style = MaterialTheme.typography.bodySmall)
    SkippedCodesList(skipped)
}
