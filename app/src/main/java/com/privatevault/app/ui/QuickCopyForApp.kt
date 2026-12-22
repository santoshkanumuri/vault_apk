package com.privatevault.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.AppItemMatch

/*
 * Quick copy starts where you were (FILL-3): opened over an app, the Passwords, Cards and Questions tabs show that
 * app's items first, under "For Splitwise". The app is the one the Codes tab already suggests for
 * ([recentCodeApp], behind the same opt-in); its name and package stay in memory while the picker is open.
 * When nothing matches, no group shows and nothing is said.
 */

/** [category]'s items in [listed] that are for [app], best first ([AppItemMatch]). None for codes or without a name. */
internal fun quickCopyForApp(listed: List<VaultEntry>, category: QuickCategory, app: String?, appLabel: String?): List<VaultEntry> {
    if (category == QuickCategory.CODES || app.isNullOrBlank() || appLabel.isNullOrBlank()) return emptyList()
    return AppItemMatch.pick(listed, app, appLabel) { entry ->
        if (category == QuickCategory.PASSWORDS)
            AppItemMatch.ItemFields(entry.title, entry.tertiaryValue, entry.autofillSignatures, entry.linkedApps)
        else AppItemMatch.ItemFields(entry.title)
    }
}

/** The heading over the rest of the list, once the app's group is above it. */
internal fun quickCopyOthersLabel(category: QuickCategory): Int = when (category) {
    QuickCategory.PASSWORDS -> R.string.quick_copy_other_passwords
    QuickCategory.CARDS -> R.string.quick_copy_other_cards
    QuickCategory.QUESTIONS -> R.string.quick_copy_other_questions
    QuickCategory.CODES -> R.string.quick_copy_other_codes
}

/** A group's heading, in the chip the Codes tab uses for its suggestions. */
@Composable
internal fun QuickCopyGroupHead(label: String, kind: StatusKind) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp).semantics { heading() }, verticalAlignment = Alignment.CenterVertically) {
        StatusChip(kind, label)
    }
}
