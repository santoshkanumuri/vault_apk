package com.privatevault.app.sync

/**
 * The photos a device brings along when it joins a group and keeps its items ([MergeJoin.apply]). A photo isn't part of
 * the item's content that decides whose copy stays ([MergeJoinRules]), and Recently deleted holds none, so a photo of an
 * item that is still there follows whichever copy stayed: this device may be the only one that has it. Pure; the same
 * rule as Windows `snapshot_import::merge_inventory`.
 */
internal object JoinPhotoRules {
    data class Photo(val id: String, val entryId: String, val isCover: Boolean)

    /**
     * The photos of [mine] to keep, by ID, and whether each is still its item's cover. [items] are the items of this
     * device that are in the vault after the join, with this device's copy or the group's. A photo the group already has
     * ([group]) or deleted ([deleted], photo IDs) stays the group's, and so does the group's choice of a cover.
     */
    fun follow(mine: List<Photo>, items: Set<String>, group: List<Photo>, deleted: Set<String>): Map<String, Boolean> {
        val held = group.mapTo(hashSetOf()) { it.id }
        val covered = group.filter { it.isCover }.mapTo(hashSetOf()) { it.entryId }
        return mine.filter { it.entryId in items && it.id !in held && it.id !in deleted }
            .associate { it.id to (it.isCover && it.entryId !in covered) }
    }
}
