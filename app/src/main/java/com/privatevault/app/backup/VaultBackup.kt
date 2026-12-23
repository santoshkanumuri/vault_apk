package com.privatevault.app.backup

import android.content.Context
import com.privatevault.app.data.EntryGroupCrossRef
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.CardKind
import com.privatevault.app.data.VaultDao
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.data.VaultPhoto
import com.privatevault.app.security.EncryptedPhotoStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import com.privatevault.app.security.Totp
import java.util.UUID

class VaultBackupManager(
    private val context: Context,
    private val dao: VaultDao,
    private val photoStore: EncryptedPhotoStore
) {
    /** A `.pvault` file that opens with [password] only (`PVLT0002`): sync snapshots and the backup before a join use this. */
    suspend fun export(output: OutputStream, password: CharArray, vaultKey: ByteArray) {
        export(output, password, vaultKey, kit = null)
    }

    /**
     * A manual export (SPEC 4.7): with this device's [kit], checked with the open vault key just before, the file
     * opens with [password] and with that Recovery Kit (`PVLT0003`); without one it is the usual `PVLT0002` file.
     */
    internal suspend fun export(output: OutputStream, password: CharArray, vaultKey: ByteArray,
        kit: com.privatevault.app.security.RecoveryKitRules.DeviceKit.Kit?) {
        BackupCipher.create(password, com.privatevault.app.security.vaultKdf(context), kit = kit).use { key -> export(output, key, vaultKey) }
    }

    /**
     * Writes a `.pvault` backup with an existing [key], so no password is needed. Google Drive
     * backups use this; the file opens with the password that made [key].
     */
    internal suspend fun export(output: OutputStream, key: BackupCipher.Key, vaultKey: ByteArray) {
        val appearance = com.privatevault.app.appearance.AppearanceStore.read(context).appearance
        val snapshot = dao.backupSnapshot().copy(appearanceAccent = appearance.accent, appearanceSurface = appearance.surface)
        val aside = keptAside(vaultKey)
        val encrypted = BackupCipher.encrypt(output, key)
        ZipOutputStream(encrypted).use { zip ->
            zip.putNextEntry(ZipEntry("vault.json"))
            val (metadata, asidePhotos) = serialize(snapshot, aside)
            try { zip.write(metadata) } finally { metadata.fill(0) }
            zip.closeEntry()
            snapshot.photos.forEach { photo ->
                zip.putNextEntry(ZipEntry("photos/${photo.id}"))
                val bytes = photoStore.decryptedBytes(photo.encryptedFileName, vaultKey)
                try { zip.write(bytes) } finally { bytes.fill(0) }
                zip.closeEntry()
            }
            asidePhotos.forEach { (id, file) ->
                zip.putNextEntry(ZipEntry("photos/$id"))
                val bytes = photoStore.decryptedBytes(file, vaultKey)
                try { zip.write(bytes) } finally { bytes.fill(0) }
                zip.closeEntry()
            }
        }
    }

    /**
     * unknown-types-v1: adds the kept-aside items ([SetAsideStore]) whose type this app version reads now, after an
     * update, with their links to folders that exist and their photos. The rest stays aside. Returns how many items
     * it added. Their sync history, if any, already holds them.
     */
    internal suspend fun importSetAside(vaultKey: ByteArray, known: Set<String> = com.privatevault.app.sync.KNOWN_ITEM_TYPES): Int {
        val store = SetAsideStore(photoStore)
        var added = 0
        for (name in store.bundleNames()) {
            val bundle = runCatching { store.read(name, vaultKey) }.getOrNull() ?: continue
            val (now, still) = SetAsideBackup.takeKnown(bundle, known)
            if (now.entries.length() == 0 && now.groups.length() == 0) continue
            fun objects(array: JSONArray) = (0 until array.length()).map { array.getJSONObject(it) }
            // A set that can't be read now stays as it is, and is tried again at the next unlock.
            val parsed = runCatching {
                Triple(objects(now.entries).map { it.toEntry() }, objects(now.groups).map { it.toGroup() },
                    objects(now.links).map { EntryGroupCrossRef(it.getString("entryId"), it.getString("groupId")) })
            }.getOrNull() ?: continue
            // Each kept image takes a photo's name first; if the items can't be added, the names go back.
            val moved = objects(now.photos).mapNotNull { photo ->
                val kept = (photo.opt("file") as? String)?.takeIf { photoStore.encryptedFile(it).exists() } ?: return@mapNotNull null
                val image = "${UUID.randomUUID()}.vaultphoto"
                val thumbnail = "${UUID.randomUUID()}.vaultthumb"
                runCatching {
                    check(photoStore.encryptedFile(kept).renameTo(photoStore.encryptedFile(image)))
                    runCatching { photoStore.createThumbnail(image, thumbnail, vaultKey) }
                    Triple(VaultPhoto(photo.getString("id"), photo.getString("entryId"), image,
                        if (photoStore.encryptedFile(thumbnail).exists()) thumbnail else "",
                        photo.optBoolean("isCover", false), photo.optLong("addedAt", System.currentTimeMillis())), kept, thumbnail)
                }.getOrNull()
            }
            fun dropThumbnail(thumbnail: String) { if (photoStore.encryptedFile(thumbnail).exists()) photoStore.delete(thumbnail) }
            val (count, photoIds) = try { dao.addSetAside(parsed.first, parsed.second, parsed.third, moved.map { it.first }) }
            catch (failure: Exception) {
                moved.forEach { (photo, kept, thumbnail) ->
                    photoStore.encryptedFile(photo.encryptedFileName).renameTo(photoStore.encryptedFile(kept))
                    dropThumbnail(thumbnail)
                }
                if (failure is kotlinx.coroutines.CancellationException) throw failure
                continue
            }
            // Photos of items that were already here, or were deleted here, are no longer needed.
            moved.filter { it.first.id !in photoIds }.forEach { (photo, _, thumbnail) ->
                photoStore.delete(photo.encryptedFileName); dropThumbnail(thumbnail)
            }
            SetAsideBackup.photoFiles(now).forEach { file -> if (photoStore.encryptedFile(file).exists()) photoStore.delete(file) }
            store.write(name, still, vaultKey)
            added += count
        }
        return added
    }

    /** unknown-types-v1: the items kept aside here ([SetAsideStore]); every backup and pairing copy carries them. */
    private fun keptAside(vaultKey: ByteArray): List<SetAsideBackup.Bundle> =
        runCatching { SetAsideStore(photoStore).all(vaultKey) }.getOrDefault(emptyList()).map { bundle ->
            // A kept image that is gone or can't be opened would fail the whole backup: that photo stays out.
            SetAsideBackup.withPhotos(bundle) { file ->
                runCatching { photoStore.decryptedBytes(file, vaultKey).fill(0) }.isSuccess
            }
        }

    /** Plain logical backup body for the already authenticated and encrypted pairing channel. */
    suspend fun exportForWindowsPairing(output: OutputStream, vaultKey: ByteArray) {
        val snapshot = dao.backupSnapshot()
        val (metadata, asidePhotos) = serialize(snapshot, keptAside(vaultKey))
        try {
            WindowsPortableBackupWriter.write(output, metadata, snapshot.photos.map { photo ->
                WindowsPortablePhoto(photo.id) { photoStore.decryptedBytes(photo.encryptedFileName, vaultKey) }
            } + asidePhotos.map { (id, file) -> WindowsPortablePhoto(id) { photoStore.decryptedBytes(file, vaultKey) } })
        } finally {
            metadata.fill(0)
        }
    }

    suspend fun prepareRestore(input: InputStream, password: CharArray, vaultKey: ByteArray): PreparedRestore =
        prepareDecrypted(BackupCipher.decrypt(input, password), vaultKey)

    /**
     * [prepareRestore] with the 16 key bytes of a parsed Recovery Kit instead of the backup's password
     * (SPEC 5.3). The review and [commitRestore] are the same. The caller wipes [key].
     */
    suspend fun prepareRestoreWithKit(input: InputStream, key: ByteArray, vaultKey: ByteArray): PreparedRestore =
        prepareDecrypted(BackupCipher.decryptWithKit(input, key), vaultKey)

    private suspend fun prepareDecrypted(decrypted: InputStream, vaultKey: ByteArray): PreparedRestore {
        val stagedNames = mutableListOf<String>()
        var json: ByteArray? = null
        try {
            val photoFiles = mutableMapOf<String, String>()
            ZipInputStream(decrypted).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(!entry.name.contains("..") && !entry.name.startsWith("/")) { "Invalid backup entry" }
                    when {
                        entry.name == "vault.json" -> {
                            require(json == null) { "Duplicate vault data" }
                            val buffer = ByteArrayOutputStream()
                            val chunk = ByteArray(8192)
                            try {
                                while (true) {
                                    val count = zip.read(chunk)
                                    if (count < 0) break
                                    require(buffer.size() + count <= 16 * 1024 * 1024) { "Backup metadata is too large" }
                                    buffer.write(chunk, 0, count)
                                }
                                json = buffer.toByteArray()
                            } finally { chunk.fill(0); buffer.reset() }
                        }
                        entry.name.startsWith("photos/") -> {
                            val id = entry.name.substringAfter("photos/")
                            require(id.matches(Regex("[A-Za-z0-9-]+"))) { "Invalid photo entry" }
                            require(id !in photoFiles) { "Duplicate photo data" }
                            val name = "restore-${UUID.randomUUID()}.vaultphoto"
                            stagedNames += name
                            photoStore.encrypt(zip, name, vaultKey)
                            photoFiles[id] = name
                        }
                        else -> error("Unsupported backup entry")
                    }
                    zip.closeEntry()
                }
                // ZIP may stop at its central directory before Tink's final authenticated segment.
                val drain = ByteArray(8192)
                try { while (decrypted.read(drain) != -1) { /* authenticate through EOF */ } }
                finally { drain.fill(0) }
            }
            val (parsed, aside) = parse(json ?: error("Backup has no vault data"))
            val asidePhotoIds = (0 until aside.photos.length()).map { aside.photos.getJSONObject(it).getString("id") }
            val expectedPhotoIds = parsed.photos.map { it.id }.toSet() + asidePhotoIds
            require(photoFiles.keys == expectedPhotoIds && asidePhotoIds.distinct().size == asidePhotoIds.size &&
                parsed.photos.none { it.id in asidePhotoIds }) { "Backup photo data is incomplete" }
            // unknown-types-v1: items of a type this version doesn't read are kept aside, with their photos, under
            // staged names that take their final names when the restore commits.
            val renames = mutableMapOf<String, String>()
            if (!aside.isEmpty) {
                val bundleId = SetAsideStore.newBundleId()
                for (index in 0 until aside.photos.length()) {
                    val photo = aside.photos.getJSONObject(index)
                    val final = SetAsideStore.photoName(bundleId)
                    renames[photoFiles.getValue(photo.getString("id"))] = final
                    photo.put("file", final)
                }
                val staged = SetAsideStore(photoStore).stage(aside, vaultKey)
                stagedNames += staged
                renames[staged] = SetAsideStore.bundleName(bundleId)
            }

            val newPhotos = parsed.photos.map { photo ->
                val encryptedName = photoFiles.getValue(photo.id)
                val thumbnailName = "restore-${UUID.randomUUID()}.vaultthumb"
                stagedNames += thumbnailName
                photoStore.createThumbnail(encryptedName, thumbnailName, vaultKey)
                photo.copy(encryptedFileName = encryptedName, encryptedThumbnailFileName = thumbnailName)
            }
            return PreparedRestore(parsed.copy(photos = newPhotos, setAsideItems = aside.itemCount), stagedNames.toList(),
                photoStore, renames, SetAsideBackup.present(aside))
        } catch (failure: Exception) {
            stagedNames.forEach(photoStore::delete)
            throw failure
        } finally {
            json?.fill(0)
        }
    }

    suspend fun commitRestore(prepared: PreparedRestore) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        check(!prepared.committed && !prepared.committing && !prepared.closed) { "Restore is no longer available" }
        prepared.committing = true
        try {
            val parsed = prepared.data
            val oldPhotos = dao.backupSnapshot().photos
            dao.replaceAll(
                parsed.entries,
                parsed.groups,
                parsed.links,
                parsed.photos,
                com.privatevault.app.data.VaultSettings(
                    lightMode = parsed.lightMode,
                    nfcEnabled = parsed.nfcEnabled,
                    vaultId = java.util.UUID.randomUUID().toString(),
                    backgroundTimeoutMs = parsed.backgroundTimeoutMs,
                    inactivityTimeoutMs = parsed.inactivityTimeoutMs,
                    masterPasswordIntervalMs = parsed.masterPasswordIntervalMs,
                ),
                parsed.passkeys,
            )
            prepared.committed = true
            // unknown-types-v1: the backup's kept-aside items replace the ones kept here.
            runCatching { SetAsideStore(photoStore).install(prepared.setAsideRenames, replace = true) }
            oldPhotos.forEach { photo ->
                runCatching { photoStore.delete(photo.encryptedFileName) }
                if (photo.encryptedThumbnailFileName.isNotBlank()) runCatching { photoStore.delete(photo.encryptedThumbnailFileName) }
            }
        } finally {
            prepared.committing = false
            if (!prepared.committed) prepared.close()
        }
    }

    /**
     * The backup's `vault.json`, with the items kept aside here ([aside]) added back, and the kept-aside photos it
     * now lists (photo ID to kept file).
     */
    private fun serialize(snapshot: BackupData, aside: List<SetAsideBackup.Bundle>): Pair<ByteArray, List<Pair<String, String>>> {
        if (aside.isEmpty()) return serialize(snapshot) to emptyList()
        val root = serializeRoot(snapshot)
        val before = snapshot.photos.mapTo(hashSetOf()) { it.id }
        val files = aside.flatMap { bundle -> (0 until bundle.photos.length()).map { bundle.photos.getJSONObject(it) } }
            .mapNotNull { photo -> (photo.opt("file") as? String)?.let { photo.optString("id") to it } }.toMap()
        aside.forEach { SetAsideBackup.merge(root, it) }
        val listed = root.getJSONArray("photos").let { array -> (0 until array.length()).map { array.getJSONObject(it).getString("id") } }
        val added = listed.filter { it !in before }.mapNotNull { id -> files[id]?.let { id to it } }
        // A listed photo without its kept file would make the backup unreadable: leave such a set out.
        if (added.size != listed.count { it !in before }) return serialize(snapshot) to emptyList()
        return root.toString().toByteArray().also { require(it.size <= 16 * 1024 * 1024) { "Backup metadata is too large" } } to added
    }

    private fun serialize(snapshot: BackupData): ByteArray =
        serializeRoot(snapshot).toString().toByteArray().also { require(it.size <= 16 * 1024 * 1024) { "Backup metadata is too large" } }

    private fun serializeRoot(snapshot: BackupData): JSONObject {
        require(snapshot.vaultId.isNotBlank()) { "Vault ID is missing" }
        val root = JSONObject().put("version", 9)
            .put("lightMode", snapshot.lightMode).put("nfcEnabled", snapshot.nfcEnabled)
            .apply { snapshot.appearanceAccent?.let { put("appearanceAccent", it) }; snapshot.appearanceSurface?.let { put("appearanceSurface", it) } }
            .put("vaultId", snapshot.vaultId)
            .put("backgroundTimeoutMs", snapshot.backgroundTimeoutMs)
            .put("inactivityTimeoutMs", snapshot.inactivityTimeoutMs)
            .put("masterPasswordIntervalMs", snapshot.masterPasswordIntervalMs)
        root.put("entries", JSONArray().apply { snapshot.entries.forEach { put(it.toJson()) } })
        root.put("groups", JSONArray().apply { snapshot.groups.forEach { put(it.toJson()) } })
        root.put("links", JSONArray().apply { snapshot.links.forEach { put(JSONObject().put("entryId", it.entryId).put("groupId", it.groupId)) } })
        root.put("photos", JSONArray().apply { snapshot.photos.forEach { put(it.toJson()) } })
        root.put("passkeys", JSONArray().apply { snapshot.passkeys.forEach { key -> put(JSONObject()
            .put("id", key.id).put("rpId", key.rpId).put("userHandle", key.userHandle).put("username", key.username)
            .put("displayName", key.displayName).put("privateKey", key.privateKey).put("publicKey", key.publicKey).put("createdAt", key.createdAt)) } })
        return root
    }

    /** The backup's items this version reads, and the ones it keeps aside ([SetAsideBackup]). */
    private fun parse(bytes: ByteArray): Pair<BackupData, SetAsideBackup.Bundle> {
        val root = JSONObject(bytes.toString(Charsets.UTF_8))
        require(root.getInt("version") in 1..9) { "Unsupported backup version" }
        val aside = SetAsideBackup.split(root, com.privatevault.app.sync.KNOWN_ITEM_TYPES)
        return parseKnown(root) to aside
    }

    private fun parseKnown(root: JSONObject): BackupData {
        fun <T> JSONArray.mapJson(block: (JSONObject) -> T) = (0 until length()).map { block(getJSONObject(it)) }
        val result = BackupData(
            root.getJSONArray("entries").mapJson { it.toEntry() },
            root.getJSONArray("groups").mapJson { VaultGroup(it.getString("id"), it.getString("name"), it.getString("notes"),
                it.optString("folderType", "").takeIf(String::isNotBlank)?.let(EntryType::valueOf)) },
            root.getJSONArray("links").mapJson { EntryGroupCrossRef(it.getString("entryId"), it.getString("groupId")) },
            root.getJSONArray("photos").mapJson {
                VaultPhoto(
                    id = it.getString("id"),
                    entryId = it.getString("entryId"),
                    encryptedFileName = "",
                    isCover = it.optBoolean("isCover", false),
                    addedAt = it.getLong("addedAt")
                )
            },
            lightMode = root.optBoolean("lightMode", false),
            nfcEnabled = root.optBoolean("nfcEnabled", false),
            appearanceAccent = root.optString("appearanceAccent", "").takeIf { com.privatevault.app.appearance.isValidAppearanceId(it) },
            appearanceSurface = root.optString("appearanceSurface", "").takeIf { com.privatevault.app.appearance.isValidAppearanceId(it) },
            backgroundTimeoutMs = root.optLong("backgroundTimeoutMs", 10_000L).also { require(it in com.privatevault.app.security.backgroundTimeouts) },
            inactivityTimeoutMs = root.optLong("inactivityTimeoutMs", 60_000L).also { require(it in com.privatevault.app.security.inactivityTimeouts) },
            masterPasswordIntervalMs = root.optLong("masterPasswordIntervalMs", 86_400_000L)
                .also { require(it >= 0L) }.let { com.privatevault.app.security.capMasterPasswordInterval(it) },
            passkeys = (if (root.getInt("version") >= 5) root.getJSONArray("passkeys") else JSONArray()).mapJson {
                com.privatevault.app.data.VaultPasskey(it.getString("id"), it.getString("rpId"), it.getString("userHandle"),
                    it.getString("username"), it.getString("displayName"), it.getString("privateKey"), it.getString("publicKey"), it.getLong("createdAt"))
            },
            vaultId = if (root.getInt("version") >= 7) root.getString("vaultId") else "",
        )
        require(result.passkeys.map { it.id }.distinct().size == result.passkeys.size) { "Duplicate passkeys" }
        result.passkeys.forEach(com.privatevault.app.passkeys.PasskeyCrypto::validateReceived)
        require(result.entries.map { it.id }.distinct().size == result.entries.size) { "Duplicate entries" }
        require(result.groups.map { it.id }.distinct().size == result.groups.size) { "Duplicate groups" }
        require(result.photos.map { it.id }.distinct().size == result.photos.size) { "Duplicate photos" }
        require(result.links.distinct().size == result.links.size) { "Duplicate links" }
        val entryIds = result.entries.map { it.id }.toSet()
        val groupIds = result.groups.map { it.id }.toSet()
        require(result.links.all { it.entryId in entryIds && it.groupId in groupIds }) { "Broken group links" }
        val folders = result.groups.filter { it.folderType != null }.associateBy { it.id }
        val types = result.entries.associate { it.id to it.type }
        require(result.links.all { folders[it.groupId]?.folderType == null || folders[it.groupId]?.folderType == types[it.entryId] } &&
            result.links.groupBy { it.entryId }.values.all { links -> links.count { it.groupId in folders } <= 1 }) { "Invalid folder links" }
        require(result.photos.all { it.entryId in entryIds }) { "Orphaned photos" }
        val codeIds = result.entries.filter { it.type == EntryType.AUTHENTICATOR }.map { it.id }.toSet()
        require(result.entries.all { it.linkedAuthenticatorId.isBlank() ||
            (it.type == EntryType.PASSWORD && it.linkedAuthenticatorId in codeIds) }) { "Broken authenticator links" }
        result.entries.filter { it.type == EntryType.AUTHENTICATOR }.forEach {
            Totp.validate(it.secondaryValue, it.totpAlgorithm, it.totpDigits, it.totpPeriod)
        }
        return result
    }

    private fun VaultEntry.toJson() = JSONObject()
        .put("id", id).put("type", type.name).put("title", title)
        .put("primaryValue", primaryValue).put("secondaryValue", secondaryValue)
        .put("tertiaryValue", tertiaryValue).put("fourthValue", fourthValue).put("cardKind", cardKind.name).put("network", network)
        .put("totpAlgorithm", totpAlgorithm).put("totpDigits", totpDigits).put("totpPeriod", totpPeriod)
        .put("linkedApps", linkedApps)
        .put("autofillSignatures", autofillSignatures).put("autofillOrigins", autofillOrigins)
        .put("linkedAuthenticatorId", linkedAuthenticatorId)
        .put("notes", notes).put("color", color).put("tags", tags).put("favorite", favorite)
        .put("lastOpenedAt", lastOpenedAt).put("sortOrder", sortOrder)
        .put("createdAt", createdAt).put("updatedAt", updatedAt)

    private fun JSONObject.toEntry() = VaultEntry(
        id = getString("id"),
        type = EntryType.valueOf(getString("type")),
        title = getString("title"),
        primaryValue = getString("primaryValue"),
        secondaryValue = getString("secondaryValue"),
        tertiaryValue = getString("tertiaryValue"),
        fourthValue = getString("fourthValue"),
        cardKind = optString("cardKind", CardKind.CREDIT.name).let(CardKind::valueOf),
        network = com.privatevault.app.lock.LockRules.markToRead(getString("type"), optString("network", "")),
        totpAlgorithm = optString("totpAlgorithm", "SHA1"),
        totpDigits = optInt("totpDigits", 6),
        totpPeriod = optInt("totpPeriod", 30),
        linkedApps = optString("linkedApps", ""),
        autofillSignatures = optString("autofillSignatures", ""),
        autofillOrigins = optString("autofillOrigins", ""),
        linkedAuthenticatorId = optString("linkedAuthenticatorId", ""),
        notes = getString("notes"),
        color = getLong("color"),
        tags = optString("tags", ""),
        favorite = optBoolean("favorite", false),
        lastOpenedAt = optLong("lastOpenedAt", 0),
        sortOrder = optLong("sortOrder", 0),
        createdAt = getLong("createdAt"),
        updatedAt = getLong("updatedAt")
    )
    private fun JSONObject.toGroup() = VaultGroup(getString("id"), getString("name"), optString("notes", ""),
        optString("folderType", "").takeIf(String::isNotBlank)?.let(EntryType::valueOf))
    private fun VaultGroup.toJson() = JSONObject().put("id", id).put("name", name).put("notes", notes).put("folderType", folderType?.name ?: "")
    private fun VaultPhoto.toJson() = JSONObject().put("id", id).put("entryId", entryId).put("isCover", isCover).put("addedAt", addedAt)
}

internal data class WindowsPortablePhoto(val id: String, val readBytes: () -> ByteArray)

internal object WindowsPortableBackupWriter {
    private const val MAX_METADATA = 16 * 1024 * 1024
    private const val MAX_PHOTO = 128L * 1024 * 1024
    private const val MAX_BODY = 512L * 1024 * 1024
    private const val MAX_PHOTO_COUNT = 0xffff_ffffL

    fun write(output: OutputStream, metadata: ByteArray, photos: List<WindowsPortablePhoto>) {
        require(metadata.size in 1..MAX_METADATA) { "Invalid portable backup metadata size" }
        require(photos.size.toLong() <= MAX_PHOTO_COUNT) { "Too many portable backup photos" }
        val ids = HashSet<String>(photos.size)
        photos.forEach { photo ->
            require(photo.id.matches(Regex("[A-Za-z0-9-]{1,128}")) && ids.add(photo.id)) {
                "Invalid or duplicate photo ID"
            }
        }

        val data = DataOutputStream(output)
        data.write("NUVPORT1".toByteArray(Charsets.US_ASCII))
        data.writeInt(metadata.size)
        data.write(metadata)
        data.writeInt(photos.size)
        var totalSize = metadata.size.toLong()
        photos.forEach { photo ->
            val id = photo.id.toByteArray(Charsets.US_ASCII)
            val bytes = photo.readBytes()
            try {
                totalSize += bytes.size.toLong()
                require(bytes.size in 1..MAX_PHOTO && totalSize <= MAX_BODY) {
                    "Portable backup photo data exceeds size limits"
                }
                data.writeShort(id.size)
                data.write(id)
                data.writeLong(bytes.size.toLong())
                data.write(bytes)
            } finally {
                bytes.fill(0)
            }
        }
    }
}

data class BackupData(
    val entries: List<VaultEntry>,
    val groups: List<VaultGroup>,
    val links: List<EntryGroupCrossRef>,
    val photos: List<VaultPhoto>,
    val lightMode: Boolean = false,
    val nfcEnabled: Boolean = false,
    val passkeys: List<com.privatevault.app.data.VaultPasskey> = emptyList(),
    val vaultId: String = "",
    val backgroundTimeoutMs: Long = 10_000L,
    val inactivityTimeoutMs: Long = 60_000L,
    val masterPasswordIntervalMs: Long = 86_400_000L,
    /** Optional appearance ids. Null in backups made before Nuvori 2.2.4; restore then keeps the default colors. */
    val appearanceAccent: String? = null,
    val appearanceSurface: String? = null,
    /** unknown-types-v1: items of a newer type that a restore keeps aside ([SetAsideBackup]), for the review. */
    val setAsideItems: Int = 0,
)

class PreparedRestore internal constructor(val data: BackupData, private val files: List<String>, private val store: EncryptedPhotoStore,
    /** unknown-types-v1: staged kept-aside files and their final names ([SetAsideStore.install]). */
    internal val setAsideRenames: Map<String, String> = emptyMap(),
    /** unknown-types-v1: the kept-aside items and folders, as ("entry" or "group", ID): present, though not shown. */
    internal val setAsidePresent: Set<Pair<String, String>> = emptySet()) : AutoCloseable {
    internal var committed = false
    internal var committing = false
    internal var closed = false
    override fun close() { if (!committed && !committing) { closed = true; files.forEach(store::delete) } }
}
