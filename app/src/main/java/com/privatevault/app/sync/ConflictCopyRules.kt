package com.privatevault.app.sync

/**
 * An open conflict ends when this device goes to another group or starts its own: the history that holds the version it
 * doesn't show goes with the old group. [LockedSyncStore.archiveUnapplied] keeps that version in Recently deleted. Pure.
 */
internal object ConflictCopyRules {
    /**
     * Of the two changes of a conflict (their versions by change hash), those this device's copy ([current]) doesn't
     * include: the one to keep. Null [current] (nothing recorded) keeps both.
     */
    fun unchosen(sides: Map<String, RecordVersion>, current: RecordVersion?): Set<String> = sides.filterValues { side ->
        current == null || side.relationTo(current) !in setOf(VersionRelation.BEFORE, VersionRelation.EQUAL)
    }.keys
}
