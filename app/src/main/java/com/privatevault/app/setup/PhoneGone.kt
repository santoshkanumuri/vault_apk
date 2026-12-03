package com.privatevault.app.setup

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/*
 * "My old phone is gone" on the welcome screen (SYNC-2, part 3): it asks what still has the vault and
 * sends the person down the path that keeps the most. After any restore, Devices & sync explains once
 * how to bring the other devices back. Nothing here syncs; the restore flag is one local boolean.
 */

/** What still has the vault after the old phone is gone. */
internal enum class PhoneGoneSurvivor {
    /** Another Android phone or tablet with Nuvori: it can manage the devices and host pairing. */
    PHONE_OR_TABLET,
    /** Only a Windows PC: it can't manage or host pairing, so this phone does, with the same password. */
    PC_ONLY,
    /** Nothing: a Google Drive backup or a `.pvault` file. */
    NOTHING,
}

/** Where the first run goes after the answer. */
internal enum class PhoneGoneNext {
    /** "Join an existing vault": the master password, then Scan QR. */
    JOIN,
    /** A new vault with the same master password, then Devices & sync with Create QR for the PC. */
    NEW_VAULT_FOR_PC,
    /** "Restore a backup": a master password for this phone, then Backup and import. */
    RESTORE,
}

internal object PhoneGoneRules {
    fun next(survivor: PhoneGoneSurvivor): PhoneGoneNext = when (survivor) {
        PhoneGoneSurvivor.PHONE_OR_TABLET -> PhoneGoneNext.JOIN
        PhoneGoneSurvivor.PC_ONLY -> PhoneGoneNext.NEW_VAULT_FOR_PC
        PhoneGoneSurvivor.NOTHING -> PhoneGoneNext.RESTORE
    }

    /**
     * The "Reconnect your other devices" card after a restore: until it is dismissed or another
     * device is paired, whichever comes first. A restore gives the vault a new identity, so no device
     * of the old group is paired with it.
     */
    fun showReconnect(restorePending: Boolean, pairedDevices: Int): Boolean = restorePending && pairedDevices == 0
}

/** [pending] is true from a restore until the reconnect card is dismissed or a device pairs. [loaded] stays false until read. */
internal data class RestoreReconnectState(val loaded: Boolean = false, val pending: Boolean = false)

/** The one flag behind the reconnect card, in its own preferences file. */
internal object RestoreReconnectStore {
    private const val PREFERENCES = "restore_reconnect"
    private const val PENDING = "pending"

    private val mutableState = MutableStateFlow(RestoreReconnectState())
    val state: StateFlow<RestoreReconnectState> = mutableState.asStateFlow()

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    /** Reads the flag. Disk work on first use; call it off the main thread. */
    fun load(context: Context) {
        mutableState.value = RestoreReconnectState(loaded = true, pending = preferences(context).getBoolean(PENDING, false))
    }

    /** A backup replaced the vault. Saved at once, because the vault locks right after. */
    fun restored(context: Context) {
        preferences(context).edit().putBoolean(PENDING, true).commit()
        mutableState.value = RestoreReconnectState(loaded = true, pending = true)
    }

    /** Dismissed, or another device paired: the card doesn't come back until the next restore. */
    fun done(context: Context) {
        preferences(context).edit().putBoolean(PENDING, false).apply()
        mutableState.value = RestoreReconnectState(loaded = true, pending = false)
    }
}
