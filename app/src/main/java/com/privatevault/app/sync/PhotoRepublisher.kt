package com.privatevault.app.sync

import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.security.EncryptedPhotoStore
import kotlinx.coroutines.ensureActive

/**
 * photo-hold-v1 ([PhotoHoldRules]): signs again the photos of entries that were kept against a delete,
 * so the devices that deleted them get them back. Runs after each apply pass and after a conflict
 * choice. [kept] are the entries an applied change just kept ([IncomingEntryChangeApplier.keptEntries]);
 * held photos whose entry was kept are found from the stored state too, so a pass that stopped early
 * still signs them on the next one. Returns how many photos it signed.
 */
internal class PhotoRepublisher(private val database: VaultDatabase, private val identity: AndroidDeviceIdentityStore,
    private val blobs: PhotoSyncBlobs, private val photos: EncryptedPhotoStore) {

    suspend fun run(vaultKey: ByteArray, kept: Set<String>): Int {
        val entries = (kept + heldAndKept()).sorted()
        if (entries.isEmpty()) return 0
        val writer = LocalPhotoChangeWriter(database, identity, blobs, photos)
        var signed = 0
        for (entryId in entries) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val stored = database.dao().entry(entryId) ?: continue
            val syncDao = database.syncDao()
            if (syncDao.conflicts().any { it.entityType == "entry" && it.entityId == entryId && it.resolvedAtUtc.isEmpty() }) continue
            val state = syncDao.recordState("entry", entryId) ?: continue
            val version = RecordVersion.parse(state.recordVersionJson)
            // The device whose change kept the entry: every device that signs these photos again
            // counts the same device, so they write equal versions and never a photo conflict.
            val keptBy = PhotoHoldRules.keptBy(syncDao.operationsForEntity("entry", entryId)
                .filter { it.kind == "upsert" }.map { it.deviceId to RecordVersion.parse(it.recordVersionJson) },
                version, identity.getOrCreate().deviceId)
            for (photo in stored.photos.sortedBy { it.id }) {
                if (PhotoHoldRules.alreadySigned(signedWith(photo.id, vaultKey), version)) continue
                val done = runCatching { writer.republish(photo, vaultKey, keptBy, version) }
                done.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
                if (done.isSuccess) signed++
            }
        }
        return signed
    }

    /** The entry version the photo's current change was signed again with, if it was. */
    private suspend fun signedWith(photoId: String, vaultKey: ByteArray): RecordVersion? {
        val state = database.syncDao().recordState("photo", photoId) ?: return null
        val version = RecordVersion.parse(state.recordVersionJson)
        val current = database.syncDao().operationsForEntity("photo", photoId)
            .firstOrNull { it.kind == "upsert" && RecordVersion.parse(it.recordVersionJson) == version } ?: return null
        val keyring = database.syncKeyring(vaultKey)
        return runCatching {
            val payload = try { IncomingEntryChangeApplier(database).decrypt(current.toSyncChange(), keyring) } finally { keyring.wipe() }
            SyncEntryCodec.parsePhoto(payload.getJSONObject("photo").toString(), photoId).entryVersion
        }.getOrNull()
    }

    /** Entries with a held photo whose entry delete was decided and the entry kept. */
    private suspend fun heldAndKept(): Set<String> {
        val syncDao = database.syncDao()
        val open = syncDao.conflicts().filter { it.entityType == "entry" && it.resolvedAtUtc.isEmpty() }
            .mapTo(hashSetOf()) { it.entityId }
        val entries = database.dao().entryIds().toHashSet()
        return database.dao().allPhotos().filter { photo ->
            val tombstone = syncDao.tombstone("photo", photo.id) ?: return@filter false
            val state = syncDao.recordState("photo", photo.id) ?: return@filter false
            // Held: the photo's current version is its delete, yet the photo is still here.
            RecordVersion.parse(state.recordVersionJson) == RecordVersion.parse(tombstone.recordVersionJson) &&
                PhotoHoldRules.heldPhotoKept(photo.entryId in entries, photo.entryId in open,
                    syncDao.operationsForEntity("entry", photo.entryId).any {
                        it.kind == "delete" && it.deviceId == tombstone.deletedByDeviceId && it.sequence > tombstone.deleteSequence
                    })
        }.mapTo(linkedSetOf()) { it.entryId }
    }
}
