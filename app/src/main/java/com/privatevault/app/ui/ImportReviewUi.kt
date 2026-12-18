package com.privatevault.app

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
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
import com.privatevault.app.security.CodeSkipReason
import com.privatevault.app.security.ImportExtrasReview
import com.privatevault.app.security.ImportLeftOut
import com.privatevault.app.security.ImportedCardRow
import com.privatevault.app.security.SkippedCode
import com.privatevault.app.security.websiteLabel

/*
 * The parts of the password import review beyond the logins: how many codes, folders, cards, favorites and linked
 * websites the file brings, what stays behind, and the cards to tick. Card numbers show their last four digits only.
 */

/** Counts and notes, shown under the login summary. Nothing when the file holds only plain logins. */
internal fun LazyListScope.importExtrasItems(extras: ImportExtrasReview) {
    item(key = "import-extras") {
        val resources = LocalContext.current.resources
        val counts = buildList {
            if (extras.codes > 0) add(resources.getQuantityString(R.plurals.import_count_codes, extras.codes, extras.codes))
            if (extras.folders > 0) add(resources.getQuantityString(R.plurals.import_count_folders, extras.folders, extras.folders))
            if (extras.cards.isNotEmpty()) add(resources.getQuantityString(R.plurals.import_count_cards, extras.cards.size, extras.cards.size))
            if (extras.favorites > 0) add(resources.getQuantityString(R.plurals.import_count_favorites, extras.favorites, extras.favorites))
            if (extras.linkedWebsites > 0) add(resources.getQuantityString(R.plurals.import_count_linked_websites, extras.linkedWebsites, extras.linkedWebsites))
        }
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
        if (counts.isNotEmpty() || notes.isNotEmpty() || warnings.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // What happens to each extra is behind one (i); what won't come in stays in view as warnings.
                val line = if (counts.isNotEmpty()) stringResource(R.string.import_extras_also, counts.joinToString(" · "))
                    else if (notes.isNotEmpty()) stringResource(R.string.sc_import_extras_how) else null
                if (line != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(line, Modifier.weight(1f))
                    if (notes.isNotEmpty()) InfoButton(SettingsInfo(stringResource(R.string.sc_import_extras_how),
                        notes.joinToString("\n\n")))
                }
                warnings.forEach { StatusBanner(kind = StatusKind.WARNING, message = it) }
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

/** The cards in the file, after the logins. New cards are ticked; already saved ones are listed but not imported. */
internal fun LazyListScope.importedCardItems(cards: List<ImportedCardRow>, onSelected: (Int, Boolean) -> Unit) {
    if (cards.isEmpty()) return
    item(key = "import-cards-heading") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.import_cards_heading), fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.import_cards_explained), style = MaterialTheme.typography.bodySmall)
        }
    }
    items(cards, key = { "import-card-${it.index}" }) { card ->
        val digits = listOf(card.network, card.lastDigits).filter(String::isNotEmpty).let { parts ->
            if (card.lastDigits.isEmpty()) parts.joinToString(" ") else stringResource(R.string.import_card_digits, card.network, card.lastDigits).trim()
        }
        val label = listOf(card.title, digits, card.expiry).filter(String::isNotBlank).let { parts ->
            if (parts.size == 3) stringResource(R.string.import_card_row, parts[0], parts[1], parts[2]) else parts.joinToString(" · ")
        }
        val selectLabel = stringResource(R.string.import_card_select, label)
        val rowModifier = if (card.alreadySaved) Modifier else Modifier.toggleable(value = card.selected, role = Role.Checkbox,
            onValueChange = { onSelected(card.index, it) }).semantics { contentDescription = selectLabel }
        Row(rowModifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (!card.alreadySaved) Checkbox(checked = card.selected, onCheckedChange = null)
            Text(label, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(if (card.alreadySaved) R.string.import_card_already_saved else R.string.import_card_new),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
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
