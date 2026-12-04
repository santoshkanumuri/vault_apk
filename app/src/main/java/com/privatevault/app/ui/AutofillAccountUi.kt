package com.privatevault.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.httpsOrigin

// Mid-dark hues keep white letters readable on both light and dark surfaces.
private val accountAvatarPalette = listOf(
    Color(0xFF1565C0), Color(0xFF2E7D32), Color(0xFF7B1FA2), Color(0xFFBF360C),
    Color(0xFFAD1457), Color(0xFF00796B), Color(0xFF3949AB), Color(0xFF5D4037),
)

/** Same title, same color on every screen and every launch. */
internal fun accountAvatarColor(seed: String): Color =
    accountAvatarPalette[(seed.trim().lowercase().hashCode() and Int.MAX_VALUE) % accountAvatarPalette.size]

/**
 * Decorative: the title is always read from the text next to it. Uses the shared tinted letter avatar so an
 * account looks the same in autofill, the codes picker, the main app and on Windows.
 */
@Composable
internal fun AccountLetterAvatar(title: String, modifier: Modifier = Modifier, size: Dp = 40.dp, site: String? = null) =
    NuvoriAvatar(title, modifier, size, site = site)

/** The saved login's website without the scheme, or null when it is not a usable HTTPS address. */
internal fun accountSiteLabel(entry: VaultEntry): String? =
    (httpsOrigin(entry.tertiaryValue) ?: httpsOrigin("https://${entry.tertiaryValue.trim()}"))?.removePrefix("https://")

/** Spoken after an item's name when it carries the [MostUsedBadge]. */
internal const val MOST_USED_SPOKEN = "most used"

/**
 * "Most used": a login this device uses most ([com.privatevault.app.security.MostUsedRule], at most one per site), or
 * the passkey it uses most for a site. The orange flame after the name (`ic_most_used`), the same mark as in the
 * keyboard suggestions, Nuvori for Windows and its browser extension. [decorative]: a row whose own description
 * already says [MOST_USED_SPOKEN] hides the flame from accessibility services; elsewhere it is read as "Most used".
 */
@Composable
internal fun MostUsedBadge(modifier: Modifier = Modifier, decorative: Boolean = true) {
    // The drawable's own orange (#EA580C) keeps at least 3:1 contrast on light and dark surfaces, so no tint.
    Icon(painterResource(R.drawable.ic_most_used), contentDescription = if (decorative) null else stringResource(R.string.most_used),
        modifier = modifier.size(15.dp), tint = Color.Unspecified)
}

/** A name with the [MostUsedBadge] right after it, as Windows shows it. The name gives way first when space is short. */
@Composable
internal fun TextWithMostUsed(text: String, mostUsed: Boolean, style: androidx.compose.ui.text.TextStyle, maxLines: Int = 1,
    decorative: Boolean = true) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text, Modifier.weight(1f, fill = false), style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        if (mostUsed) MostUsedBadge(decorative = decorative)
    }
}

/**
 * One saved login in the account picker. The password is never shown, spoken or measured.
 * [moreAction] adds an overflow menu with one more choice, such as "Fill and link…".
 * [mostUsed] adds the [MostUsedBadge].
 */
@Composable
internal fun AutofillAccountRow(
    entry: VaultEntry,
    action: String,
    codeLinked: Boolean = false,
    moreAction: String? = null,
    onMore: () -> Unit = {},
    mostUsed: Boolean = false,
    onClick: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val account = entry.primaryValue.ifBlank { entry.title }
    val showTitle = entry.primaryValue.isNotBlank() && entry.title != entry.primaryValue
    val site = accountSiteLabel(entry)?.takeIf { it != entry.title }
    val description = buildString {
        append(action).append(": ").append(account)
        if (showTitle) append(", ").append(entry.title)
        if (mostUsed) append(", ").append(MOST_USED_SPOKEN)
        if (codeLinked) append(", authenticator code linked")
    }
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth().semantics { role = Role.Button; contentDescription = description }) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            AccountLetterAvatar(entry.title, site = com.privatevault.app.security.loginIconSite(entry))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TextWithMostUsed(account, mostUsed, MaterialTheme.typography.titleMedium, maxLines = 2)
                if (showTitle) Text(entry.title, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (site != null) Text(site, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (codeLinked) StatusChip(StatusKind.INFO, stringResource(R.string.code_linked), Modifier.padding(top = 4.dp))
            }
            Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            if (moreAction != null) Box {
                IconButton(onClick = { menu = true }) {
                    Icon(NuvoriIcons.More, contentDescription = stringResource(R.string.more_choices_for, account.toString()))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(moreAction) }, onClick = { menu = false; onMore() },
                        modifier = Modifier.heightIn(min = 48.dp))
                }
            }
        }
    }
}
