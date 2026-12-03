package com.privatevault.app.drafts

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The one kept draft, in `noBackupFilesDir` (never in a backup: the app also turns backups off), replaced as a
 * whole. It only ever holds [DraftCipher] output, so it is unreadable without the vault key. Clearing app data
 * removes it. Callers run on the main thread; the file is a few kilobytes, larger only for a long note.
 */
internal class SealedDraftFile(private val directory: File, name: String = "editor-draft.sealed") {
    private val file = File(directory, name)
    private val partial = File(directory, "$name.partial")

    fun write(sealed: ByteArray) {
        require(sealed.size <= DraftCipher.MAX_SEALED_BYTES) { "Draft too large to keep" }
        directory.mkdirs()
        try {
            FileOutputStream(partial).use { out -> out.write(sealed); out.fd.sync() }
            // One atomic replace. File.renameTo also replaces on Android, but not on a Windows JVM (unit tests).
            Files.move(partial.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (failure: Exception) {
            partial.delete()
            throw failure
        }
    }

    /** The sealed bytes, or null when there is none or the file can't be a draft. */
    fun read(): ByteArray? {
        if (!file.isFile) return null
        val length = file.length()
        if (length <= 0 || length > DraftCipher.MAX_SEALED_BYTES) return null
        return file.readBytes()
    }

    fun delete() {
        partial.delete()
        file.delete()
    }
}
