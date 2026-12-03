package com.privatevault.app

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.privatevault.app.cards.notReplacementKey

/**
 * The wallet's choices on this phone only, like the Windows app's local ones: cards kept for records, renewals the
 * user unlinked ("Not the replacement"), and whether the stacks are spread out. Card ids only, never card details;
 * nothing synced. One instance per process, so the gallery and the details screen see the same choices.
 */
@Stable
internal class CardWalletPrefs private constructor(context: Context) {
    private val preferences = context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE)

    var kept: Set<String> by mutableStateOf(preferences.getStringSet(KEPT, null)?.toSet() ?: emptySet())
        private set
    var notReplacement: Set<String> by mutableStateOf(preferences.getStringSet(NOT_REPLACEMENT, null)?.toSet() ?: emptySet())
        private set
    var spread: Boolean by mutableStateOf(preferences.getBoolean(SPREAD, false))
        private set

    init {
        // Compact was removed: forget its old choice once.
        if (preferences.contains(OLD_COMPACT)) preferences.edit().remove(OLD_COMPACT).apply()
    }

    fun keepForRecords(cardId: String, keep: Boolean) {
        kept = if (keep) kept + cardId else kept - cardId
        preferences.edit().putStringSet(KEPT, kept).apply()
    }

    fun markNotReplacement(oldId: String, newId: String, unlinked: Boolean) {
        val key = notReplacementKey(oldId, newId)
        notReplacement = if (unlinked) notReplacement + key else notReplacement - key
        preferences.edit().putStringSet(NOT_REPLACEMENT, notReplacement).apply()
    }

    fun showSpread(value: Boolean) {
        spread = value
        preferences.edit().putBoolean(SPREAD, value).apply()
    }

    companion object {
        private const val KEPT = "cards_wallet_kept"
        private const val NOT_REPLACEMENT = "cards_wallet_not_replacement"
        private const val SPREAD = "cards_wallet_spread"
        private const val OLD_COMPACT = "cards_wallet_compact"
        @Volatile private var shared: CardWalletPrefs? = null

        fun get(context: Context): CardWalletPrefs =
            shared ?: synchronized(this) { shared ?: CardWalletPrefs(context.applicationContext).also { shared = it } }
    }
}

@Composable
internal fun rememberCardWalletPrefs(): CardWalletPrefs = CardWalletPrefs.get(LocalContext.current)
