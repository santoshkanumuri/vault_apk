package com.privatevault.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.PasskeySummary
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.ItemUsageStore
import com.privatevault.app.security.MostUsedRule
import com.privatevault.app.security.UsageSnapshot
import com.privatevault.app.security.passkeyMatchesLogin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Which section Home marks "Most used". It only adds up the uses ItemUsageStore already keeps per item (fills, passkey
 * sign-ins, copied codes, Quick copy); nothing new is counted, saved or synced. Notes, PINs and autofill details have
 * no counts, so they never carry the badge.
 */

/** A section's uses added up: [score] fades with time as an item's does, [count] is the plain total. */
internal data class PlaceUse(val score: Double, val count: Int)

internal object MostUsedPlaceRule {
    /** A section needs this many uses before it can be marked, so the first few taps don't decide it. */
    const val MIN_USES = 5
    /** Sections within this share of the top one count as used about the same. */
    const val CLOSE = .8

    /**
     * The section to mark, or null while none has enough uses. Between sections used about the same lately, [kept]
     * (the one marked now) stays, else the one with the most uses in all: one use more or less doesn't move the badge.
     */
    fun pick(uses: Map<HomePlace, PlaceUse>, kept: HomePlace? = null): HomePlace? {
        val enough = uses.filterValues { it.count >= MIN_USES && it.score >= MostUsedRule.MIN_SCORE }
        val top = enough.maxOfOrNull { it.value.score } ?: return null
        val close = enough.filterValues { it.score >= top * CLOSE }
        if (kept in close) return kept
        return close.entries.sortedWith(compareByDescending<Map.Entry<HomePlace, PlaceUse>> { it.value.count }.thenBy { it.key })
            .first().key
    }

    /** [usage] added up per section, over the items that are still in the vault. */
    fun uses(entries: List<VaultEntry>, passkeys: List<PasskeySummary>, usage: UsageSnapshot): Map<HomePlace, PlaceUse> {
        val used = passkeys.filter { usage.count(it.id) > 0 }
        val all = entries.filter { usage.count(it.id) > 0 }.mapNotNull { entry ->
            val place = when (entry.type) {
                EntryType.PASSWORD -> HomePlace.PASSWORDS
                EntryType.CARD, EntryType.PASS -> HomePlace.CARDS
                EntryType.AUTHENTICATOR -> HomePlace.CODES
                EntryType.QUESTION -> HomePlace.QUESTIONS
                EntryType.NOTE, EntryType.PIN, EntryType.AUTOFILL -> return@mapNotNull null
            }
            // A passkey sign-in is also recorded on the logins of the same account. Here it is a use of Passkeys only.
            val byPasskey = if (place != HomePlace.PASSWORDS) emptyList()
                else used.filter { passkeyMatchesLogin(it.rpId, it.username, entry) }
            place to PlaceUse((usage.score(entry.id) - byPasskey.sumOf { usage.score(it.id) }).coerceAtLeast(0.0),
                (usage.count(entry.id) - byPasskey.sumOf { usage.count(it.id) }).coerceAtLeast(0))
        } + used.map { HomePlace.PASSKEYS to PlaceUse(usage.score(it.id), usage.count(it.id)) }
        return all.groupBy({ it.first }, { it.second })
            .mapValues { (_, uses) -> PlaceUse(uses.sumOf { it.score }, uses.sumOf { it.count }) }
    }
}

/**
 * The section to mark on Home, or null when [on] is off. The counts are read each time Home opens ([showing]) or its
 * items change, never while they are only used, so the tile doesn't move under the finger.
 */
@Composable
internal fun rememberMostUsedPlace(on: Boolean, showing: Boolean, entries: List<EntryWithDetails>,
    passkeys: List<PasskeySummary>): HomePlace? {
    val context = LocalContext.current
    var place by remember { mutableStateOf<HomePlace?>(null) }
    LaunchedEffect(on, showing, entries, passkeys) {
        if (on && showing) {
            val kept = place
            place = withContext(Dispatchers.IO) {
                runCatching {
                    MostUsedPlaceRule.pick(MostUsedPlaceRule.uses(entries.map { it.entry }, passkeys, ItemUsageStore.snapshot(context)), kept)
                }.getOrNull()
            }
        }
    }
    return place.takeIf { on }
}
