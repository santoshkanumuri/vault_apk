package com.privatevault.app

/*
 * What the Recovery Kit screens (RecoveryKitUi.kt, RecoveryKitLockUi.kt) get from VaultViewModel. Public values only:
 * a kit ID, a date, the managing device's name, and the printed form of a key that was just made, which the Make
 * screens must show (SPEC 6.2 step 3). Nothing here holds a vault key, a password or a typed key.
 */

/** Settings > Security's view of this device's kit while the vault is open (SPEC 3.5). */
internal sealed interface RecoveryKitInfo {
    data object None : RecoveryKitInfo

    /** A record a newer Nuvori made: kept, unused, and no change is offered over it. */
    data object Unsupported : RecoveryKitInfo

    /** [checkedAt]: when Check my kit last opened this vault with this kit on this device (local only), or 0. */
    data class On(val kitId: String, val createdAt: Long, val checkedAt: Long = 0L) : RecoveryKitInfo
}

/** A one-time prompt in the open vault, each shown once (SPEC 3.5, 5.2 and 5.3). */
internal enum class RecoveryKitOffer {
    /** The checks at unlock removed a record that didn't match the vault. */
    REMOVED,

    /** The kit opened the vault and a new master password was saved: "Make a new kit" is offered once. */
    MAKE_NEW,

    /** A backup was restored with a kit: "Use this Recovery Kit on this device too?" */
    ADD,
}

/** What the kit screens do: make a first kit, replace it, add one the user has, check it or remove it (SPEC 6). */
internal enum class RecoveryKitFlow { MAKE, REPLACE, ADD, CHECK, REMOVE }

/**
 * A key just made, while it waits to be typed back (SPEC 6.2 step 3): its printed form ([RecoveryKit.encode], 7 groups
 * joined with `-`), its kit ID and date, and the kit it replaces, if any.
 */
internal class RecoveryKitShown(val text: String, val kitId: String, val createdAt: Long, val replaces: String?) {
    val groups: List<String> get() = text.split('-')
}

/** The answer of a kit step: [Ok] with what to show, or [Error] with a sentence for the screen. */
internal sealed interface KitAnswer<out T> {
    class Ok<out T>(val value: T) : KitAnswer<T>
    class Error(val message: String) : KitAnswer<Nothing>
}

/** The forced new master password screen after a kit unlock (SPEC 5.2), by this device's role. */
internal enum class KitResetStage { CHECKING, NEW_PASSWORD, SWITCH, NOT_MANAGING, WAITING }

/**
 * That screen's state. [name] is the managing device (SWITCH, NOT_MANAGING; empty when unknown), [reason] says why it
 * waits (WAITING), [inGroup] that the new password goes to the other devices too, [ownGroup] that this device just
 * started a group of its own ([KitWayOut]), [openConflicts] that sync conflicts wait for a choice, and [words] are the user's own words for the strength check, read from the
 * vault in memory only.
 */
internal data class KitResetView(
    val stage: KitResetStage,
    val name: String = "",
    val reason: String = "",
    val inGroup: Boolean = false,
    val ownGroup: Boolean = false,
    val openConflicts: Boolean = false,
    val error: String? = null,
    val busy: Boolean = false,
    val words: List<String> = emptyList(),
)
