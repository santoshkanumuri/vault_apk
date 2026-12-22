package com.privatevault.app.backup

import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.LocalDate
import kotlinx.coroutines.delay

/*
 * The file an encrypted backup is exported to, chosen in the system file picker. It may be an older, larger backup
 * that is replaced, and a storage app decides how it is written, so the file is emptied first and read back after.
 * Plain Kotlin, tested in BackupFileTest.
 */

/** The suggested name, as in Nuvori for Windows: a new day doesn't replace an older backup. */
internal fun backupFileName(today: LocalDate): String = "Nuvori backup $today.pvault"

/**
 * Opens the chosen file for writing from empty. [open] is ContentResolver.openOutputStream with a mode: only "wt" asks
 * for an empty file, and "w" may keep what is there. A storage app that refuses "wt" gets "w", and the file is cut
 * where it allows that; [checkBackupFile] finds anything left behind.
 */
internal fun openEmptied(open: (mode: String) -> OutputStream?): OutputStream {
    val emptied = try { open("wt") } catch (_: Exception) { null }
    if (emptied != null) return emptied
    val output = requireNotNull(open("w"))
    runCatching { (output as? FileOutputStream)?.channel?.truncate(0) }
    return output
}

/** Passes everything on to [output], keeping its length and SHA-256 for [checkBackupFile]. */
internal class MeasuredOutput(private val output: OutputStream) : OutputStream() {
    private val digest = MessageDigest.getInstance("SHA-256")
    var length = 0L
        private set
    /** The SHA-256 of everything written. Read it once, when writing is done. */
    fun sha256(): ByteArray = digest.digest()

    override fun write(value: Int) = write(byteArrayOf(value.toByte()), 0, 1)
    override fun write(bytes: ByteArray, offset: Int, count: Int) {
        output.write(bytes, offset, count)
        digest.update(bytes, offset, count)
        length += count
    }
    override fun flush() = output.flush()
    override fun close() = output.close()
}

internal enum class BackupFileState { WHOLE, DIFFERENT, UNREADABLE }

/**
 * Reads the saved file once and compares it with what was written: [length] bytes with this [sha256]. No password is
 * needed, and only a small buffer is held, so large photo backups are fine. Some storage apps finish saving a moment
 * after the file is closed, so a file that doesn't match yet is read again after each of [waitsMs].
 */
internal suspend fun checkBackupFile(length: Long, sha256: ByteArray, waitsMs: List<Long> = listOf(500, 1_500, 3_000),
    open: () -> InputStream?): BackupFileState {
    var state = readBack(length, sha256, open)
    for (wait in waitsMs) {
        if (state == BackupFileState.WHOLE) break
        delay(wait)
        state = readBack(length, sha256, open)
    }
    return state
}

private fun readBack(length: Long, sha256: ByteArray, open: () -> InputStream?): BackupFileState = try {
    open()?.use { input ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (total <= length) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
            total += count
        }
        if (total == length && MessageDigest.isEqual(digest.digest(), sha256)) BackupFileState.WHOLE else BackupFileState.DIFFERENT
    } ?: BackupFileState.UNREADABLE
} catch (_: Exception) {
    BackupFileState.UNREADABLE
}
