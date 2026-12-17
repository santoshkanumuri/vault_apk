package com.privatevault.app.sync

/**
 * Rule `photo-hold-v1`, shared with Windows (`photo_hold.rs`). Deleting an entry signs a delete for
 * each of its photos just before the entry's own delete. When another device edited the entry
 * meanwhile, the entry's delete becomes a conflict there, but the photo deletes used to apply at
 * once: photos have no Recently deleted, so keeping the edited version brought the entry back
 * without them, on every device.
 *
 * Now a device that receives such a photo delete holds it: the change joins the history (version
 * and tombstone) but the photo and its image stay, until the entry's own delete decides. A delete
 * that applies removes them with the entry; a delete in conflict keeps them with the entry. When
 * the conflict ends with the entry kept (a choice here, or a change from another device that
 * settles it), every device that still has the entry's photos signs them again, so the devices
 * that deleted them get them back, along with any photo added on the editing device meanwhile.
 *
 * Every device writes the same version for the same photo (the current version, with the counter
 * of the device whose change kept the entry counted once more), so two devices that sign a photo
 * again never make a photo conflict: the second one is simply older or equal. A photo signed again
 * names the entry version it was kept with ([ENTRY_VERSION]): a device where the entry is still
 * deleted waits for that entry change instead of dropping the photo for good.
 *
 * Compatible with the current release: both fields are extra payload fields that older apps ignore,
 * and an older device's photo deletes (without [WITH_ENTRY]) are recognised by the entry delete
 * that follows them in its history.
 */
internal object PhotoHoldRules {
    /** In a photo delete payload: true when it was signed as part of deleting its entry. */
    const val WITH_ENTRY = "withEntry"
    /** In a photo upsert payload: the counters of the entry version the photo was kept with. */
    const val ENTRY_VERSION = "entryVersion"

    /** What the next stored changes of the same author are, without reading their payloads. */
    data class Step(val sequence: Long, val entityType: String, val entityId: String, val kind: String)

    /**
     * Whether a photo delete of the photo's entry [entryId] belongs to deleting that entry. A newer
     * device says so ([withEntry]); for an older one the author's next changes decide: only more
     * photo deletes, then the entry's delete, with no gap in the chain.
     */
    fun deletedWithEntry(withEntry: Boolean?, entryId: String, sequence: Long, following: List<Step>): Boolean {
        if (withEntry != null) return withEntry
        var expected = sequence + 1
        for (step in following.sortedBy { it.sequence }) {
            if (step.sequence < expected) continue
            if (step.sequence != expected) return false
            if (step.kind != "delete") return false
            if (step.entityType == "entry") return step.entityId == entryId
            if (step.entityType != "photo") return false
            expected++
        }
        return false
    }

    /** The version of a photo signed again: its [current] version with [keptBy]'s counter once more. */
    fun republishVersion(current: RecordVersion?, keptBy: String): RecordVersion {
        val counters = current?.counters.orEmpty().toMutableMap()
        counters[keptBy] = Math.addExact(counters[keptBy] ?: 0L, 1L)
        return RecordVersion(counters)
    }

    /**
     * True when a photo signed again with [entryVersion] arrives while its entry is deleted here at
     * [localEntry]: the author kept the entry with a change this device hasn't applied yet, so the
     * photo waits for it. [keptChangeStored] is whether an entry change with exactly [entryVersion] is
     * already stored here (applied, or recorded as a conflict with a second delete made here). Then
     * there is nothing left to wait for: the photo is recorded as for any deleted entry, and comes
     * back signed again if that conflict keeps the entry. Waiting would hold back every later change
     * of its author for good.
     */
    fun awaitsEntry(entryVersion: RecordVersion?, localEntry: RecordVersion?, keptChangeStored: Boolean): Boolean =
        entryVersion != null && localEntry != null && !keptChangeStored &&
            entryVersion.relationTo(localEntry).let { it == VersionRelation.AFTER || it == VersionRelation.CONCURRENT }

    /**
     * The device whose change kept the entry at [version], which every device signing its photos
     * again counts once more: among the stored entry [upserts] with exactly that version, the smallest
     * device id (ids are ASCII, so every platform orders them the same way). [fallback] (this device)
     * when none is stored. Shared with Windows (`kept_by`).
     */
    fun keptBy(upserts: List<Pair<String, RecordVersion>>, version: RecordVersion, fallback: String): String =
        upserts.filter { it.second == version }.minOfOrNull { it.first } ?: fallback

    /**
     * A photo whose current version was already signed again for this entry version or a later one
     * ([photoEntryVersion], from its payload) is left as it is: a device that applied another
     * device's signed photo before its own pass would otherwise sign it once more.
     */
    fun alreadySigned(photoEntryVersion: RecordVersion?, entryVersion: RecordVersion): Boolean =
        photoEntryVersion != null &&
            photoEntryVersion.relationTo(entryVersion).let { it == VersionRelation.AFTER || it == VersionRelation.EQUAL }

    /**
     * A held photo (its delete is recorded, the photo is still here) is signed again once its entry
     * still exists with no open conflict, after the delete of that entry which it was held for.
     */
    fun heldPhotoKept(entryExists: Boolean, openConflict: Boolean, entryDeleteApplied: Boolean): Boolean =
        entryExists && !openConflict && entryDeleteApplied

    /** The entry version counters as a payload object (no wrapper, as in Windows). */
    fun versionJson(version: RecordVersion): com.google.gson.JsonObject = com.google.gson.JsonObject().apply {
        version.counters.toSortedMap().forEach { (device, counter) -> addProperty(device, counter) }
    }

    /** Reads [versionJson] back; null when absent or not a valid version, so the photo applies as before. */
    fun parseVersion(element: com.google.gson.JsonElement?): RecordVersion? = try {
        element?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.associate { (device, value) ->
            require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber)
            device to value.asBigDecimal.longValueExact()
        }?.takeIf { it.isNotEmpty() }?.let(::RecordVersion)?.also { it.validate() }
    } catch (_: Exception) { null }

    /** The review line for an entry whose delete is in conflict and which has [count] photos here. */
    fun reviewNote(count: Int): String? = when {
        count <= 0 -> null
        count == 1 -> "This item's photo stays with it if you keep the edited version."
        else -> "This item's $count photos stay with it if you keep the edited version."
    }
}
