package com.privatevault.app.sync

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * photo-hold-v1 ([PhotoHoldRules]). The rules on their own, then a model of several devices that
 * applies changes the way [IncomingEntryChangeApplier] and [PhotoRepublisher] use the rules (the
 * Room-backed classes can't run in these JVM tests): an entry deleted on one device while another
 * edits it keeps its photos when the edit is kept, on every device.
 */
class PhotoHoldRulesTest {
    private fun v(vararg counters: Pair<String, Long>) = RecordVersion(counters.toMap())
    private fun step(sequence: Long, type: String, id: String, kind: String = "delete") =
        PhotoHoldRules.Step(sequence, type, id, kind)

    @Test fun aNewerDeviceSaysWhetherAPhotoDeleteGoesWithItsEntry() {
        assertTrue(PhotoHoldRules.deletedWithEntry(true, "e", 4, emptyList()))
        assertFalse(PhotoHoldRules.deletedWithEntry(false, "e", 4, listOf(step(5, "entry", "e"))))
    }

    @Test fun anOlderDevicesPhotoDeleteIsReadFromTheChangesAfterIt() {
        // Photo deletes, then the entry's delete, with no gap: deleting the entry.
        assertTrue(PhotoHoldRules.deletedWithEntry(null, "e", 4,
            listOf(step(6, "entry", "e"), step(5, "photo", "p2"), step(3, "photo", "p0"))))
        // Nothing after it yet, another entry, an upsert, a gap or another change first: a photo delete alone.
        assertFalse(PhotoHoldRules.deletedWithEntry(null, "e", 4, emptyList()))
        assertFalse(PhotoHoldRules.deletedWithEntry(null, "e", 4, listOf(step(5, "entry", "other"))))
        assertFalse(PhotoHoldRules.deletedWithEntry(null, "e", 4, listOf(step(5, "entry", "e", "upsert"))))
        assertFalse(PhotoHoldRules.deletedWithEntry(null, "e", 4, listOf(step(6, "entry", "e"))))
        assertFalse(PhotoHoldRules.deletedWithEntry(null, "e", 4, listOf(step(5, "group", "g"), step(6, "entry", "e"))))
        assertFalse(PhotoHoldRules.deletedWithEntry(null, "e", 4, listOf(step(5, "photo", "p2", "upsert"), step(6, "entry", "e"))))
    }

    @Test fun aPhotoSignedAgainCountsTheKeepingDeviceOnce() {
        assertEquals(v("A" to 2L, "B" to 1L), PhotoHoldRules.republishVersion(v("A" to 2L), "B"))
        assertEquals(v("A" to 3L), PhotoHoldRules.republishVersion(v("A" to 2L), "A"))
        assertEquals(v("B" to 1L), PhotoHoldRules.republishVersion(null, "B"))
        // Strictly newer than the delete it answers, so it applies everywhere.
        assertEquals(VersionRelation.AFTER, PhotoHoldRules.republishVersion(v("A" to 2L), "B").relationTo(v("A" to 2L)))
    }

    @Test fun aPhotoSignedAgainWaitsOnlyForAnEntryChangeNotAppliedYet() {
        val delete = v("A" to 2L)
        val kept = v("A" to 2L, "B" to 2L)
        assertTrue(PhotoHoldRules.awaitsEntry(kept, delete, keptChangeStored = false))
        assertFalse(PhotoHoldRules.awaitsEntry(kept, kept, keptChangeStored = true))
        // Deleted again after it was kept: the photo is recorded only, as before.
        assertFalse(PhotoHoldRules.awaitsEntry(kept, v("A" to 3L, "B" to 2L), keptChangeStored = true))
        assertFalse(PhotoHoldRules.awaitsEntry(null, delete, keptChangeStored = false))
        assertFalse(PhotoHoldRules.awaitsEntry(kept, null, keptChangeStored = false))
        // Deleted here a second time, concurrently: the kept change is stored as a conflict. Nothing to wait for.
        assertTrue(PhotoHoldRules.awaitsEntry(kept, v("A" to 1L, "C" to 1L), keptChangeStored = false))
        assertFalse(PhotoHoldRules.awaitsEntry(kept, v("A" to 1L, "C" to 1L), keptChangeStored = true))
    }

    @Test fun theKeepingDeviceIsTheSmallestIdAmongUpsertsWithExactlyTheKeptVersion() {
        val kept = v("A" to 2L, "B" to 2L)
        assertEquals("B", PhotoHoldRules.keptBy(listOf("C" to v("A" to 1L), "B" to kept, "D" to kept), kept, "Z"))
        assertEquals("B", PhotoHoldRules.keptBy(listOf("D" to kept, "B" to kept), kept, "Z"))
        // None stored with that version: this device.
        assertEquals("Z", PhotoHoldRules.keptBy(listOf("A" to v("A" to 2L)), kept, "Z"))
    }

    @Test fun theEntryVersionTravelsAsCountersAndBadValuesAreIgnored() {
        val version = v("A" to 2L, "B" to 7L)
        val json = PhotoHoldRules.versionJson(version)
        assertEquals("""{"A":2,"B":7}""", json.toString())
        assertEquals(version, PhotoHoldRules.parseVersion(JsonParser.parseString(json.toString())))
        assertNull(PhotoHoldRules.parseVersion(null))
        assertNull(PhotoHoldRules.parseVersion(JsonParser.parseString("{}")))
        assertNull(PhotoHoldRules.parseVersion(JsonParser.parseString("""{"A":0}""")))
        assertNull(PhotoHoldRules.parseVersion(JsonParser.parseString("""{"A":"x"}""")))
        assertNull(PhotoHoldRules.parseVersion(JsonParser.parseString("[1]")))
    }

    @Test fun aPhotoAlreadySignedAgainForTheKeptEntryIsLeftAlone() {
        val kept = v("A" to 2L, "B" to 2L)
        assertTrue(PhotoHoldRules.alreadySigned(kept, kept))
        assertTrue(PhotoHoldRules.alreadySigned(v("A" to 2L, "B" to 3L), kept))
        assertFalse(PhotoHoldRules.alreadySigned(null, kept))
        assertFalse(PhotoHoldRules.alreadySigned(v("A" to 2L), kept))
    }

    @Test fun heldPhotosAreSignedAgainOnlyOnceTheirEntryWasKept() {
        assertTrue(PhotoHoldRules.heldPhotoKept(entryExists = true, openConflict = false, entryDeleteApplied = true))
        assertFalse(PhotoHoldRules.heldPhotoKept(entryExists = true, openConflict = true, entryDeleteApplied = true))
        assertFalse(PhotoHoldRules.heldPhotoKept(entryExists = true, openConflict = false, entryDeleteApplied = false))
        assertFalse(PhotoHoldRules.heldPhotoKept(entryExists = false, openConflict = false, entryDeleteApplied = true))
    }

    @Test fun theReviewSaysThePhotosStayWithTheItem() {
        assertNull(PhotoHoldRules.reviewNote(0))
        assertEquals("This item's photo stays with it if you keep the edited version.", PhotoHoldRules.reviewNote(1))
        assertEquals("This item's 3 photos stay with it if you keep the edited version.", PhotoHoldRules.reviewNote(3))
    }

    // ---- A model of devices applying changes with these rules ----

    private data class Op(val author: String, val sequence: Long, val type: String, val id: String, val kind: String,
        val version: RecordVersion, val entryId: String = "", val withEntry: Boolean? = null,
        val entryVersion: RecordVersion? = null)

    private enum class Outcome { APPLIED, CONFLICT, OBSOLETE, WAIT }

    private class Conflict(val local: RecordVersion, val remote: RecordVersion, val hadDelete: Boolean)

    private inner class Device(val id: String) {
        val entries = linkedMapOf<String, Boolean>()           // entry id -> exists here
        val entryVersion = linkedMapOf<String, RecordVersion>()
        val entryDeleted = hashSetOf<String>()                  // delete tombstone known
        val photos = linkedMapOf<String, String>()              // photo rows: id -> entry id
        val photoVersion = linkedMapOf<String, RecordVersion>()
        val photoTombstone = linkedMapOf<String, Pair<String, Long>>()
        val conflicts = linkedMapOf<String, Conflict>()
        val applied = linkedMapOf<String, Op>()                 // every change this device holds, by "author:seq"
        var sequence = 0L
        val kept = linkedSetOf<String>()

        fun key(op: Op) = "${op.author}:${op.sequence}"
        fun head(author: String) = applied.values.filter { it.author == author }.maxOfOrNull { it.sequence } ?: 0L

        fun write(type: String, id: String, kind: String, version: RecordVersion, entryId: String = "",
            withEntry: Boolean? = null, entryVersion: RecordVersion? = null): Op {
            val op = Op(this.id, ++sequence, type, id, kind, version, entryId, withEntry, entryVersion)
            check(apply(op, emptyList()) == Outcome.APPLIED)
            return op
        }

        fun apply(op: Op, following: List<Op>): Outcome {
            val outcome = if (op.type == "entry") applyEntry(op) else applyPhoto(op, following)
            if (outcome != Outcome.WAIT) applied[key(op)] = op
            return outcome
        }

        private fun applyEntry(op: Op): Outcome {
            val local = entryVersion[op.id]
            val relation = if (local == null) VersionRelation.AFTER else op.version.relationTo(local)
            return when (relation) {
                VersionRelation.AFTER -> {
                    if (op.kind == "upsert") { entries[op.id] = true; entryDeleted.remove(op.id) }
                    else { entries[op.id] = false; entryDeleted += op.id; photos.values.removeAll { it == op.id } }
                    entryVersion[op.id] = op.version
                    conflicts[op.id]?.let { conflict ->
                        if (listOf(conflict.local, conflict.remote).all { op.version.relationTo(it) in
                                setOf(VersionRelation.AFTER, VersionRelation.EQUAL) }) {
                            conflicts.remove(op.id)
                            if (op.kind == "upsert" && conflict.hadDelete) kept += op.id
                        }
                    }
                    Outcome.APPLIED
                }
                VersionRelation.CONCURRENT -> {
                    conflicts[op.id] = Conflict(requireNotNull(local), op.version, op.kind == "delete" || entries[op.id] == false)
                    Outcome.CONFLICT
                }
                else -> Outcome.OBSOLETE
            }
        }

        private fun applyPhoto(op: Op, following: List<Op>): Outcome {
            val local = photoVersion[op.id]
            val relation = if (local == null) VersionRelation.AFTER else op.version.relationTo(local)
            if (relation != VersionRelation.AFTER) return Outcome.OBSOLETE
            if (op.kind == "upsert") {
                val deletedHere = entries[op.entryId] != true && op.entryId in entryDeleted
                val stored = applied.values.any { it.type == "entry" && it.id == op.entryId && it.version == op.entryVersion }
                val awaits = deletedHere && PhotoHoldRules.awaitsEntry(op.entryVersion, entryVersion[op.entryId], stored)
                if (entries[op.entryId] != true) {
                    if (awaits || !deletedHere) return Outcome.WAIT
                } else photos[op.id] = op.entryId
            } else {
                val owner = photos[op.id]
                val held = owner != null && entries[owner] == true && PhotoHoldRules.deletedWithEntry(op.withEntry, owner,
                    op.sequence, following.map { PhotoHoldRules.Step(it.sequence, it.type, it.id, it.kind) })
                if (!held) photos.remove(op.id)
                photoTombstone[op.id] = op.author to op.sequence
            }
            photoVersion[op.id] = op.version
            return Outcome.APPLIED
        }

        /** [PhotoRepublisher.run]. */
        fun republish() {
            val held = photos.filter { (photo, entry) ->
                val tombstone = photoTombstone[photo]
                tombstone != null && photoVersion[photo] == applied["${tombstone.first}:${tombstone.second}"]?.version &&
                    PhotoHoldRules.heldPhotoKept(entries[entry] == true, entry in conflicts, applied.values.any {
                        it.type == "entry" && it.id == entry && it.kind == "delete" && it.author == tombstone.first &&
                            it.sequence > tombstone.second
                    })
            }.values
            val targets = (kept + held).toSortedSet()
            kept.clear()
            for (entry in targets) {
                if (entries[entry] != true || entry in conflicts) continue
                val keptBy = PhotoHoldRules.keptBy(applied.values.filter { it.type == "entry" && it.id == entry && it.kind == "upsert" }
                    .map { it.author to it.version }, entryVersion.getValue(entry), id)
                for (photo in photos.filterValues { it == entry }.keys.sorted()) {
                    val current = applied.values.firstOrNull { it.type == "photo" && it.id == photo && it.version == photoVersion[photo] }
                    if (PhotoHoldRules.alreadySigned(current?.entryVersion, entryVersion.getValue(entry))) continue
                    write("photo", photo, "upsert", PhotoHoldRules.republishVersion(photoVersion[photo], keptBy),
                        entryId = entry, entryVersion = entryVersion.getValue(entry))
                }
            }
        }

        /** [SyncConflictResolver.resolve]: [useIncoming] picks the other device's side. */
        fun resolve(entry: String, useIncoming: Boolean) {
            val conflict = conflicts.getValue(entry)
            val chosen = if (useIncoming) applied.values.first { it.type == "entry" && it.id == entry && it.version == conflict.remote }
                else applied.values.first { it.type == "entry" && it.id == entry && it.version == conflict.local }
            val counters = (conflict.local.counters.keys + conflict.remote.counters.keys).associateWith {
                maxOf(conflict.local.counters[it] ?: 0L, conflict.remote.counters[it] ?: 0L)
            }.toMutableMap()
            counters[id] = (counters[id] ?: 0L) + 1L
            write("entry", entry, chosen.kind, RecordVersion(counters))
            republish()
        }

        fun photosOf(entry: String) = photos.filterValues { it == entry }.keys.toSortedSet()
    }

    /** One pass: [to] applies every change [from] holds that it doesn't, by author and sequence, then signs again. */
    private fun sync(from: Device, to: Device, only: (Op) -> Boolean = { true }) {
        val pending = from.applied.values.filter { to.key(it) !in to.applied && only(it) }
            .sortedWith(compareBy({ it.author }, { it.sequence })).toMutableList()
        do {
            var progress = false
            for (op in pending.toList()) {
                if (op.sequence != to.head(op.author) + 1) continue
                if (to.apply(op, pending.filter { it.author == op.author && it.sequence > op.sequence }) != Outcome.WAIT) {
                    pending.remove(op); progress = true
                }
            }
        } while (progress)
        to.republish()
    }

    private fun devices(vararg ids: String): List<Device> {
        val all = ids.map { Device(it) }
        // Entry e with photos p1 and p2, made on the first device and synced everywhere.
        val first = all.first()
        first.write("entry", "e", "upsert", v(first.id to 1L))
        first.write("photo", "p1", "upsert", v(first.id to 1L), entryId = "e")
        first.write("photo", "p2", "upsert", v(first.id to 1L), entryId = "e")
        all.drop(1).forEach { sync(first, it) }
        return all
    }

    /** [LocalEntryChangeWriter.delete]: a delete for each photo, then the entry's. [withEntry] null: the current release. */
    private fun Device.deleteEntry(entry: String, withEntry: Boolean? = true) {
        photosOf(entry).forEach { photo ->
            val next = PhotoHoldRules.republishVersion(photoVersion[photo], id)
            photos.remove(photo)
            write("photo", photo, "delete", next, withEntry = withEntry)
        }
        write("entry", entry, "delete", PhotoHoldRules.republishVersion(entryVersion[entry], id))
    }

    private fun Device.edit(entry: String) = write("entry", entry, "upsert", PhotoHoldRules.republishVersion(entryVersion[entry], id))
    private fun Device.addPhoto(entry: String, photo: String) = write("photo", photo, "upsert", v(id to 1L), entryId = entry)

    @Test fun deleteOnAEditOnBKeepOnBPhotosSurviveOnBoth() {
        val (a, b) = devices("A", "B")
        a.deleteEntry("e")
        b.edit("e")
        b.addPhoto("e", "p3")
        sync(a, b)
        sync(b, a)
        // The entry's delete is a conflict on B; its photos are held there, with the one B added.
        assertTrue(b.conflicts.containsKey("e") && a.conflicts.containsKey("e"))
        assertEquals(setOf("p1", "p2", "p3"), b.photosOf("e"))
        b.resolve("e", useIncoming = false)
        sync(b, a)
        for (device in listOf(a, b)) {
            assertEquals(true, device.entries["e"])
            assertTrue(device.conflicts.isEmpty())
            assertEquals(device.id, setOf("p1", "p2", "p3"), device.photosOf("e"))
        }
        // Nothing more to send: the devices agree.
        sync(a, b); sync(b, a)
        assertEquals(a.photoVersion, b.photoVersion)
    }

    @Test fun keptOnTheDeletingDeviceThePhotosComeBackToo() {
        val (a, b) = devices("A", "B")
        a.deleteEntry("e")
        b.edit("e")
        b.addPhoto("e", "p3")
        sync(a, b)
        sync(b, a)
        a.resolve("e", useIncoming = true)
        sync(a, b)      // B's conflict closes with A's choice; B signs the photos again
        sync(b, a)
        for (device in listOf(a, b)) assertEquals(device.id, setOf("p1", "p2", "p3"), device.photosOf("e"))
        assertEquals(a.photoVersion, b.photoVersion)
    }

    @Test fun aDeviceOnTheCurrentReleaseSendsDeletesThatAreStillHeld() {
        val (a, b) = devices("A", "B")
        a.deleteEntry("e", withEntry = null)
        b.edit("e")
        sync(a, b)
        assertEquals(setOf("p1", "p2"), b.photosOf("e"))
        b.resolve("e", useIncoming = false)
        sync(b, a)
        assertEquals(setOf("p1", "p2"), a.photosOf("e"))
    }

    @Test fun photoDeletesThatArriveBeforeTheEntryDeleteAreHeldUntilItDecides() {
        val (a, b) = devices("A", "B")
        a.deleteEntry("e")
        b.edit("e")
        sync(a, b) { it.type == "photo" }
        assertEquals(setOf("p1", "p2"), b.photosOf("e"))
        assertTrue(b.conflicts.isEmpty())
        sync(a, b)
        assertTrue(b.conflicts.containsKey("e"))
        assertEquals(setOf("p1", "p2"), b.photosOf("e"))
    }

    @Test fun anEntryDeleteThatAppliesTakesItsHeldPhotos() {
        val (a, b) = devices("A", "B")
        a.deleteEntry("e")
        sync(a, b) { it.type == "photo" }
        assertEquals(setOf("p1", "p2"), b.photosOf("e"))
        sync(a, b)
        assertEquals(false, b.entries["e"])
        assertTrue(b.photosOf("e").isEmpty())
        assertTrue(b.applied.values.none { it.author == "B" })
    }

    @Test fun choosingTheDeleteRemovesThePhotosEverywhere() {
        val (a, b) = devices("A", "B")
        a.deleteEntry("e")
        b.edit("e")
        sync(a, b)
        sync(b, a)
        b.resolve("e", useIncoming = true)
        sync(b, a)
        for (device in listOf(a, b)) {
            assertEquals(false, device.entries["e"])
            assertTrue(device.photosOf("e").isEmpty())
        }
    }

    @Test fun aPhotoDeleteOnItsOwnAppliesAtOnce() {
        val (a, b) = devices("A", "B")
        a.photos.remove("p1")
        a.write("photo", "p1", "delete", v("A" to 2L), withEntry = false)
        sync(a, b)
        assertEquals(setOf("p2"), b.photosOf("e"))
        // From the current release, with nothing after it: also at once.
        a.photos.remove("p2")
        a.write("photo", "p2", "delete", v("A" to 2L))
        sync(a, b)
        assertTrue(b.photosOf("e").isEmpty())
    }

    @Test fun aChoiceOnAnotherDeviceStillBringsThePhotosBack() {
        val (a, b, c, d) = devices("A", "B", "C", "D")
        a.deleteEntry("e")
        b.edit("e")
        sync(b, c)          // C has B's edit before A's delete: it holds the photos too
        sync(a, b); sync(a, c); sync(a, d)
        assertEquals(false, d.entries["e"])
        assertTrue(b.conflicts.containsKey("e") && c.conflicts.containsKey("e"))
        b.resolve("e", useIncoming = false)
        sync(b, c)          // C's conflict closes; it already has B's signed photos and signs nothing more
        assertEquals(b.photoVersion, c.photoVersion)
        assertTrue(c.applied.values.none { it.author == "C" })
        sync(c, d)
        assertEquals(true, d.entries["e"])
        assertEquals(setOf("p1", "p2"), d.photosOf("e"))
        sync(b, a)
        assertEquals(setOf("p1", "p2"), a.photosOf("e"))
        assertTrue(listOf(a, b, c, d).all { it.conflicts.isEmpty() })
    }

    @Test fun twoDevicesSigningThePhotosAgainNeverConflictAndALateDeviceWaitsForTheEntry() {
        val (a, b, c, d) = devices("A", "B", "C", "D")
        a.deleteEntry("e")
        b.edit("e")
        sync(b, c)
        sync(a, b); sync(a, c); sync(a, d)
        sync(b, a)
        // Kept on the device that deleted it: B and C both sign the photos again, with equal versions.
        a.resolve("e", useIncoming = true)
        sync(a, b); sync(a, c)
        assertEquals(b.photoVersion, c.photoVersion)
        assertTrue(b.applied.values.any { it.author == "B" && it.type == "photo" })
        assertTrue(c.applied.values.any { it.author == "C" && it.type == "photo" })
        // D gets C's signed photos before A's choice: they wait for it instead of being dropped.
        sync(c, d) { it.author == "C" }
        assertTrue(d.photosOf("e").isEmpty())
        assertTrue(d.applied.values.none { it.author == "C" && it.type == "photo" })
        sync(a, d)
        sync(c, d)
        assertEquals(setOf("p1", "p2"), d.photosOf("e"))
        // B's equal versions are simply older or equal now: no photo conflict anywhere.
        sync(b, d); sync(b, c); sync(c, b); sync(b, a); sync(c, a)
        for (device in listOf(a, b, c, d)) {
            assertEquals(device.id, setOf("p1", "p2"), device.photosOf("e"))
            assertTrue(device.id, device.conflicts.isEmpty())
            assertEquals(device.id, b.photoVersion, device.photoVersion)
        }
    }

    @Test fun aSecondDeleteHereDoesNotHoldBackTheKeepingDevicesLaterChanges() {
        val (a, b, c) = listOf(Device("A"), Device("B"), Device("C"))
        // Entry e reaches C before its photos do.
        a.write("entry", "e", "upsert", v("A" to 1L))
        sync(a, b); sync(a, c)
        a.write("photo", "p1", "upsert", v("A" to 1L), entryId = "e")
        a.write("photo", "p2", "upsert", v("A" to 1L), entryId = "e")
        sync(a, b)
        c.deleteEntry("e")                              // a second, independent delete
        a.deleteEntry("e")
        b.edit("e")
        sync(a, b)
        b.resolve("e", useIncoming = false)             // B keeps its edit and signs the photos again
        b.write("entry", "f", "upsert", v("B" to 1L))   // a later change of B's
        sync(a, c); sync(b, c)
        // On C the kept entry change is a conflict with C's own delete: the signed photos are recorded,
        // not left waiting, and B's later change applies.
        assertEquals(false, c.entries["e"])
        assertTrue(c.conflicts.containsKey("e"))
        assertTrue(c.applied.values.any { it.author == "B" && it.type == "photo" })
        assertEquals(true, c.entries["f"])
        // C keeps the edited version too: B signs the photos again for C's choice, and every device has them.
        c.resolve("e", useIncoming = true)
        sync(c, b); sync(b, c); sync(b, a); sync(c, a); sync(a, b); sync(a, c); sync(b, c); sync(c, b)
        for (device in listOf(a, b, c)) {
            assertEquals(device.id, true, device.entries["e"])
            assertEquals(device.id, setOf("p1", "p2"), device.photosOf("e"))
            assertTrue(device.id, device.conflicts.isEmpty())
        }
    }
}
