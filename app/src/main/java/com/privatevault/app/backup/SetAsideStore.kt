package com.privatevault.app.backup

import com.privatevault.app.security.EncryptedPhotoStore
import java.io.File
import java.util.UUID

/**
 * unknown-types-v1: where a restore or a pairing copy keeps the items this app version doesn't read
 * ([SetAsideBackup]). Each kept set is one file in the encrypted photo folder, `setaside-<id>.vaultkeep`, saved like
 * a photo (with a key derived from the vault key), and each of its photos is `setaside-<id>-<photo>.vaultkeep`. The
 * photo sweeps leave these names alone (neither `restore-` nor a photo or thumbnail extension).
 */
internal class SetAsideStore(private val photoStore: EncryptedPhotoStore) {
    private val directory: File get() = photoStore.encryptedFile(PREFIX).parentFile!!

    /** The kept sets, oldest first. */
    fun bundleNames(): List<String> = directory.listFiles().orEmpty()
        .filter { it.isFile && BUNDLE.matches(it.name) }.sortedBy { it.lastModified() }.map { it.name }

    fun read(name: String, vaultKey: ByteArray): SetAsideBackup.Bundle {
        val bytes = photoStore.decryptedBytes(name, vaultKey)
        return try { SetAsideBackup.Bundle.parse(bytes.toString(Charsets.UTF_8)) } finally { bytes.fill(0) }
    }

    /** Every kept set that opens; one that doesn't stays as it is. */
    fun all(vaultKey: ByteArray): List<SetAsideBackup.Bundle> =
        bundleNames().mapNotNull { runCatching { read(it, vaultKey) }.getOrNull() }

    /** Writes [bundle] as [name] through a temporary file, or removes it when empty. */
    fun write(name: String, bundle: SetAsideBackup.Bundle, vaultKey: ByteArray) {
        if (bundle.isEmpty) { photoStore.delete(name); return }
        val staged = stage(bundle, vaultKey)
        check(photoStore.encryptedFile(staged).renameTo(photoStore.encryptedFile(name))) { "Could not keep items aside" }
    }

    /** Writes [bundle] under a `restore-` name, which an abandoned restore's cleanup removes. Returns that name. */
    fun stage(bundle: SetAsideBackup.Bundle, vaultKey: ByteArray): String {
        val name = "restore-${UUID.randomUUID()}.vaultkeep"
        val bytes = bundle.encode().toByteArray(Charsets.UTF_8)
        try { bytes.inputStream().use { photoStore.encrypt(it, name, vaultKey) } } finally { bytes.fill(0) }
        return name
    }

    /**
     * After a restore or a join commits: with [replace] (the vault was replaced) the earlier kept sets go, then the
     * staged files take their final names ([renames]: staged name to final name).
     */
    fun install(renames: Map<String, String>, replace: Boolean) {
        if (replace) directory.listFiles().orEmpty().filter { it.isFile && it.name.startsWith(PREFIX) }.forEach { it.delete() }
        renames.forEach { (staged, final) -> photoStore.encryptedFile(staged).renameTo(photoStore.encryptedFile(final)) }
    }

    companion object {
        private const val PREFIX = "setaside-"
        private val BUNDLE = Regex("setaside-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.vaultkeep")

        fun newBundleId(): String = UUID.randomUUID().toString()
        fun bundleName(bundleId: String) = "$PREFIX$bundleId.vaultkeep"
        fun photoName(bundleId: String) = "$PREFIX$bundleId-${UUID.randomUUID()}.vaultkeep"
    }
}
