package com.privatevault.app.setup

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What Finish setting up keeps on this phone. [loaded] stays false until the preferences are read. */
internal data class FinishSetupStoreState(
    val loaded: Boolean = false,
    val dismissed: Boolean = false,
    val completed: Boolean = false,
    val tileAdded: Boolean = false,
)

/**
 * The card's saved state and whether the Quick copy tile is in Quick Settings. Android has no call
 * that says whether a tile was added, so the tile service records it when Android adds it, removes
 * it or shows it. Three non-secret flags in their own preferences file; nothing here syncs.
 */
internal object FinishSetupStore {
    private const val PREFERENCES = "finish_setup"
    private const val DISMISSED = "dismissed"
    private const val COMPLETED = "completed"
    private const val TILE_ADDED = "quick_copy_tile_added"

    private val mutableState = MutableStateFlow(FinishSetupStoreState())
    val state: StateFlow<FinishSetupStoreState> = mutableState.asStateFlow()

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    /** Reads the saved flags. Disk work on first use; call it off the main thread. */
    fun load(context: Context) {
        val saved = preferences(context)
        mutableState.value = FinishSetupStoreState(loaded = true, dismissed = saved.getBoolean(DISMISSED, false),
            completed = saved.getBoolean(COMPLETED, false), tileAdded = saved.getBoolean(TILE_ADDED, false))
    }

    fun dismiss(context: Context) {
        preferences(context).edit().putBoolean(DISMISSED, true).apply()
        mutableState.update { it.copy(dismissed = true) }
    }

    /** Every step was done at once: the card stays away from now on. */
    fun complete(context: Context) {
        preferences(context).edit().putBoolean(COMPLETED, true).apply()
        mutableState.update { it.copy(completed = true) }
    }

    /** The Quick copy tile was added ([added] true) or removed. Writes only a change. */
    fun setTileAdded(context: Context, added: Boolean) {
        val saved = preferences(context)
        if (saved.getBoolean(TILE_ADDED, !added) != added) saved.edit().putBoolean(TILE_ADDED, added).apply()
        mutableState.update { if (it.loaded) it.copy(tileAdded = added) else it }
    }
}
