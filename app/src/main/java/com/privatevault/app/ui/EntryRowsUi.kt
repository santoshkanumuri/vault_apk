package com.privatevault.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.privatevault.app.autofill.autofillProfile
import com.privatevault.app.data.CardKind
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.lock.LockRules
import com.privatevault.app.lock.isCovered
import com.privatevault.app.security.Totp

/** Last four digits with a mask, never the full number. */
internal fun maskedCardEnding(number: String): String {
    val digits = number.filter(Char::isDigit)
    return if (digits.isEmpty()) "" else "•••• ${digits.takeLast(4)}"
}

/**
 * One calm line under an item's title. Never includes passwords, answers, CVVs or full card numbers.
 * A login without a username (for example a password-only save from Windows) says so instead of going blank.
 */
internal fun entrySubtitle(item: EntryWithDetails, includeType: Boolean = false, includeFolder: Boolean = true): String {
    val entry = item.entry
    // A locked item says so in place of what it holds, which isn't here ([coveredCopy]).
    val detail: List<String> = if (entry.isCovered) listOf("Locked") else when (entry.type) {
        EntryType.PASSWORD -> listOf(entry.primaryValue.ifBlank { "No username" },
            accountSiteLabel(entry)?.takeIf { !it.equals(entry.title, ignoreCase = true) }.orEmpty())
        EntryType.CARD -> listOf(if (entry.cardKind == CardKind.DEBIT) "Debit" else "Credit",
            entry.network.ifBlank { com.privatevault.app.nfc.cardNetwork(entry.primaryValue) }, maskedCardEnding(entry.primaryValue))
        EntryType.AUTHENTICATOR -> listOf(entry.primaryValue)
        EntryType.QUESTION -> listOf(entry.primaryValue)
        EntryType.NOTE -> listOf(entry.notes.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(80))
        EntryType.AUTOFILL -> listOf(entry.autofillProfile()?.let { profile ->
            listOf(profile.name, profile.email, profile.phone, profile.address1, profile.city).firstOrNull { it.isNotBlank() }
        }.orEmpty())
        // Never the whole number: the issuer and the last four, as a card's row shows.
        EntryType.PASS -> listOf(entry.network, com.privatevault.app.cards.OtherCardRules.lastFour(entry.primaryValue)
            .takeIf { it.isNotEmpty() }?.let { "ending $it" }.orEmpty())
        EntryType.PIN -> emptyList()
    }
    val folder = if (includeFolder) item.groups.firstOrNull { it.folderType != null }?.name.orEmpty() else ""
    return (listOfNotNull(if (includeType) entry.type.itemLabel else null) + detail + folder)
        .map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" · ")
}

/** Copy shortcuts offered on long-press. Labels name the field; values never appear in the menu. */
internal fun copyActions(entry: VaultEntry, copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit): List<Pair<String, () -> Unit>> =
    buildList {
        when (entry.type) {
            EntryType.PASSWORD -> {
                if (entry.primaryValue.isNotBlank()) add("Copy username" to { copy("Username", entry.primaryValue) })
                if (entry.secondaryValue.isNotEmpty()) add("Copy password" to { copy("Password", entry.secondaryValue) })
                if (entry.tertiaryValue.isNotBlank()) add("Copy website" to { copy("Website", entry.tertiaryValue) })
            }
            EntryType.CARD -> {
                if (entry.primaryValue.isNotBlank()) add("Copy card number" to { copy("Card number", entry.primaryValue) })
                if (entry.tertiaryValue.isNotBlank()) add("Copy expiry" to { copy("Expiry", entry.tertiaryValue) })
                if (entry.secondaryValue.isNotBlank()) add("Copy name on card" to { copy("Name on card", entry.secondaryValue) })
                if (entry.fourthValue.isNotBlank()) add("Copy CVV" to { authenticate { copy("CVV", entry.fourthValue) } })
            }
            EntryType.AUTHENTICATOR -> add("Copy code" to {
                runCatching { Totp.code(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, entry.totpPeriod) }
                    .onSuccess { copy("Authenticator code", it) }
            })
            EntryType.QUESTION -> if (entry.secondaryValue.isNotEmpty()) add("Copy answer" to { copy("Answer", entry.secondaryValue) })
            EntryType.NOTE -> if (entry.notes.isNotBlank()) add("Copy note" to { copy("Note", entry.notes) })
            EntryType.AUTOFILL -> entry.autofillProfile()?.let { profile ->
                if (profile.name.isNotBlank()) add("Copy name" to { copy("Name", profile.name) })
                if (profile.email.isNotBlank()) add("Copy email" to { copy("Email", profile.email) })
                if (profile.phone.isNotBlank()) add("Copy mobile number" to { copy("Mobile number", profile.phone) })
            }
            EntryType.PASS -> {
                if (entry.primaryValue.isNotBlank()) add("Copy number" to { copy("Card number", entry.primaryValue.trim()) })
                if (entry.secondaryValue.isNotBlank()) add("Copy member name" to { copy("Member name", entry.secondaryValue) })
            }
            // A PIN is copied only after its own check (ui/pins).
            EntryType.PIN -> Unit
        }
    }

/** A tiny card in the card's own color, used where other items show a letter avatar. */
@Composable
internal fun MiniCardSwatch(color: Long, modifier: Modifier = Modifier, width: Dp = 36.dp) {
    val base = Color(color)
    val ink = if (base.luminance() > .5f) Color.Black.copy(alpha = .55f) else Color.White.copy(alpha = .7f)
    Box(modifier.width(width).heightIn(min = width * .63f, max = width * .63f).clip(RoundedCornerShape(5.dp))
        .background(base).border(1.dp, MaterialTheme.colorScheme.hairline, RoundedCornerShape(5.dp))
        .clearAndSetSemantics { }) {
        Box(Modifier.padding(start = width * .14f, top = width * .2f).size(width * .2f, width * .15f)
            .clip(RoundedCornerShape(2.dp)).background(ink))
    }
}

/**
 * Leading visual for an item: card swatch for cards; a login's or code's website icon ([CodeAvatar]); the cover the
 * owner chose for a note, contact details or a security question ([rememberCoverPicture]); otherwise a letter avatar
 * in the shared tint.
 */
@Composable
internal fun EntryLeading(entry: VaultEntry, size: Dp = 36.dp) {
    when (entry.type) {
        EntryType.CARD -> Box(Modifier.size(size), contentAlignment = Alignment.Center) { MiniCardSwatch(entry.color, width = size) }
        EntryType.AUTHENTICATOR -> CodeAvatar(entry, size = size)
        else -> {
            val cover = rememberCoverPicture(entry)
            if (cover != null) CoverTile(cover, size)
            else NuvoriAvatar(entry.title, size = size, site = if (entry.type == EntryType.PASSWORD) com.privatevault.app.security.loginIconSite(entry) else null)
        }
    }
}

@Composable
internal fun FavoriteMark(modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Icon(NuvoriIcons.StarFilled, contentDescription = null, tint = statusColors(StatusKind.WARNING).accent,
        modifier = modifier.size(size))
}

/** A pinned note's mark where other items show the favorite star (notes say "Pin"). */
@Composable
internal fun PinMark(modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Icon(NuvoriIcons.Pin, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
        modifier = modifier.size(size))
}

/** "passkey_mark": a passkey for this login's account is saved too. The row's description says so. */
@Composable
internal fun PasskeyMark(modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Icon(NuvoriIcons.Passkey, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
        modifier = modifier.size(size))
}

/**
 * Ids of the logins that earn "Most used" ([com.privatevault.app.security.mostUsedLogins]). The Passwords list provides
 * them and [EntryListRow] shows the [MostUsedBadge] on those rows; other lists show none.
 */
internal val LocalMostUsedLogins = compositionLocalOf<Set<String>> { emptySet() }

/**
 * How often each login was used on every synced device, by id. Only the Passwords list provides it, and only while
 * "Show use counts" is on; [EntryListRow] then shows "12 uses" on rows without another trailing text.
 */
internal val LocalUseCounts = compositionLocalOf<Map<String, Int>> { emptyMap() }

/**
 * The standard item row: avatar, title with favorite star, one-line subtitle and a chevron, drawn as one
 * segment of a grouped 12dp card. Never shows secrets. [action] is a 48 dp button in place of the chevron.
 */
@Composable
internal fun EntryListRow(
    item: EntryWithDetails,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    includeType: Boolean = false,
    subtitle: String = entrySubtitle(item, includeType),
    trailing: String? = null,
    trailingColor: Color? = null,
    contentDescription: String? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String = "Copy options",
    action: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val ticks = LocalLockTicks.current?.takeIf { LockRules.canLock(item.entry.type.name) }
    val ticked = ticks != null && item.entry.id in ticks.selection.ticked
    val container = if (if (ticks == null) selected else ticked) scheme.primaryContainer.copy(alpha = .55f) else scheme.raised
    val passkey = item.entry.type == EntryType.PASSWORD && item.entry.id in LocalPasskeyLogins.current
    val mostUsed = item.entry.type == EntryType.PASSWORD && item.entry.id in LocalMostUsedLogins.current
    val uses = if (trailing == null && item.entry.type == EntryType.PASSWORD) LocalUseCounts.current[item.entry.id] ?: 0 else 0
    val description = (contentDescription ?: "Open ${item.entry.type.legacyLabel()}: ${item.entry.title}") +
        (if (mostUsed) ". Most used" else "") + (if (passkey) ". Passkey saved" else "") +
        (if (uses > 0) ". Used $uses ${if (uses == 1) "time" else "times"}" else "") + if (item.entry.isCovered) ". Locked" else ""
    Row(
        modifier.fillMaxWidth()
            .groupedSegment(index, count, container, scheme.hairline)
            .clip(segmentShape(index, count))
            .tappable(onLongClick = onLongClick.takeIf { ticks == null }, onLongClickLabel = if (onLongClick != null && ticks == null) onLongClickLabel else null,
                pressedScale = .985f, onClick = { if (ticks == null) onClick() else ticks.toggle(item.entry.id) })
            .semantics { this.contentDescription = description; if (ticks != null) this.selected = ticked }
            .heightIn(min = 60.dp)
            .padding(start = 14.dp, end = if (action == null) 10.dp else 2.dp)
            .padding(vertical = if (action == null) 10.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (ticks == null) EntryLeading(item.entry) else LockTickBox(ticked)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.entry.title.ifBlank { "Untitled" }, Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.entry.favorite) { if (item.entry.type == EntryType.NOTE) PinMark() else FavoriteMark() }
                if (item.entry.isCovered) LockMark()
                if (passkey) PasskeyMark()
                // The row's description already says "Most used", so the flame stays decorative.
                if (mostUsed) MostUsedBadge()
            }
            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) Text(trailing, Modifier.padding(start = 8.dp), color = trailingColor ?: scheme.error,
            style = MaterialTheme.typography.labelMedium, maxLines = 1)
        else if (uses > 0) Text(if (uses == 1) "1 use" else "$uses uses", Modifier.padding(start = 8.dp),
            color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        if (action != null) action()
        else Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = scheme.onSurfaceVariant.copy(alpha = .7f),
            modifier = Modifier.padding(start = 4.dp).size(18.dp))
    }
}

/** Lower-case type name kept for existing accessibility labels ("Open password: Mail"). */
internal fun EntryType.legacyLabel(): String = when (this) {
    EntryType.CARD -> "card"; EntryType.QUESTION -> "security question"; EntryType.PASSWORD -> "password"
    EntryType.NOTE -> "note"; EntryType.AUTHENTICATOR -> "authenticator"; EntryType.AUTOFILL -> "autofill profile"
    EntryType.PASS -> "other card"
    EntryType.PIN -> "PIN"
}
