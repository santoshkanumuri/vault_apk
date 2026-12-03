package com.privatevault.app.sync

/**
 * Recently deleted for passkeys: the decisions, in plain Kotlin so they are unit tested ([PasskeyTrashRulesTest]).
 *
 * A passkey deleted on this phone, deleted on a paired device, or dropped by a merge join leaves a copy in this
 * phone's Recently deleted ([com.privatevault.app.data.TrashedPasskey]) for [DAYS] days, as entries do. The copy holds
 * the private key, so it is stored like the passkey itself: in the encrypted vault only. It never syncs and is not in
 * backups. Deleting a passkey in Nuvori never removes it from its website, so a restore makes it work again there.
 *
 * Why a restore wins over the delete on every device: [restoreVersion] counts one more step of this device on top of
 * every version it knows of the passkey (its record version, which a delete set, and any delete it holds as an open
 * conflict). Each delete is then BEFORE the restore. A device that applied the delete inserts the passkey again
 * (`IncomingEntryChangeApplier`, Windows `incoming_apply.rs`: an AFTER upsert is applied), and a delete that arrives
 * after the restore is outdated there and changes nothing. The restore is an ordinary passkey upsert with the same
 * credential ID: no new field and no new kind of change.
 */
internal object PasskeyTrashRules {
    /** Same as entries ([com.privatevault.app.data.TrashedEntry.DAYS]) and Nuvori for Windows. */
    const val DAYS = 30
    private const val DAY_MILLIS = 86_400_000L

    /** When a copy kept at [deletedAt] goes for good. */
    fun expiresAt(deletedAt: Long): Long = deletedAt + DAYS * DAY_MILLIS

    /** The purge at unlock removes copies deleted before this. */
    fun purgeBefore(now: Long): Long = now - DAYS * DAY_MILLIS

    /** Whole days left, rounded up and never below 0, as the page counts them for entries. */
    fun daysLeft(deletedAt: Long, now: Long): Long =
        ((expiresAt(deletedAt) - now + DAY_MILLIS - 1) / DAY_MILLIS).coerceAtLeast(0)

    enum class Restore {
        /** Save the kept copy again. */
        SAVE,
        /** The vault holds this same passkey again (synced back, imported, restored from a backup): drop the copy. */
        ALREADY_SAVED,
        /** Another passkey uses the credential ID: nothing is restored, the copy stays. */
        DIFFERENT_PASSKEY,
    }

    /** What a restore of [kept] does while the vault holds [saved] under the same credential ID (null: none). */
    fun <T> restore(kept: T, saved: T?): Restore = when {
        saved == null -> Restore.SAVE
        saved == kept -> Restore.ALREADY_SAVED
        else -> Restore.DIFFERENT_PASSKEY
    }

    /**
     * The version a passkey save or delete writes ([LocalPasskeyChangeWriter]): this device's record version of it
     * ([stored], null when it has none) with one more step for [deviceId].
     */
    fun nextVersion(stored: RecordVersion?, deviceId: String): RecordVersion =
        RecordVersion(stored?.counters.orEmpty().toMutableMap().apply { this[deviceId] = (this[deviceId] ?: 0L) + 1L })

    /**
     * The version a restore writes: [stored] joined with [openDeletes], the versions of deletes this device holds as
     * open conflicts on the passkey (the same passkey deleted on two devices before they synced), plus one step for
     * [deviceId]. It is AFTER [stored] and AFTER each of [openDeletes], so it also settles those conflicts.
     */
    fun restoreVersion(stored: RecordVersion?, openDeletes: List<RecordVersion>, deviceId: String): RecordVersion {
        val joined = HashMap<String, Long>()
        (listOfNotNull(stored) + openDeletes).forEach { version ->
            version.counters.forEach { (device, counter) -> joined[device] = maxOf(joined[device] ?: 0L, counter) }
        }
        return nextVersion(RecordVersion(joined), deviceId)
    }

    /**
     * Merge join: Recently deleted keeps this device's passkey when the group deleted it ([dropped]), or when no
     * reviewable conflict could be made ([refused]) and the group has no passkey with that ID ([groupHasIt] false).
     */
    fun keepAfterJoin(dropped: Boolean, refused: Boolean, groupHasIt: Boolean): Boolean = dropped || (refused && !groupHasIt)
}
