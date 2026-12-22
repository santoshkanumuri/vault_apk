package com.privatevault.app.backup

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.time.LocalDate

class BackupFileTest {
    @get:Rule val folder = TemporaryFolder()
    private val backup = ByteArray(200_000) { (it * 31).toByte() }

    /** A file opened as Android's "w" may do it: from the start, with the old bytes still there. */
    private fun keeping(file: File): OutputStream = FileOutputStream(RandomAccessFile(file, "rw").fd)
    private fun older(): File = folder.newFile().apply { writeBytes(ByteArray(300_000) { 1 }) }
    private fun save(output: OutputStream): MeasuredOutput =
        MeasuredOutput(output).also { measured -> measured.use { it.write(backup[0].toInt()); it.write(backup, 1, backup.size - 1) } }
    private fun check(saved: MeasuredOutput, waits: List<Long> = emptyList(), open: () -> InputStream?) =
        runBlocking { checkBackupFile(saved.length, saved.sha256(), waits, open = open) }

    @Test fun theSuggestedNameHasTheDateAsOnWindows() =
        assertEquals("Nuvori backup 2026-11-05.pvault", backupFileName(LocalDate.of(2026, 11, 5)))

    @Test fun replacingALargerFileLeavesNothingBehind() {
        val file = older()
        val modes = mutableListOf<String>()
        val saved = save(openEmptied { mode -> modes += mode; FileOutputStream(file, false).takeIf { mode == "wt" } })
        assertEquals(listOf("wt"), modes)
        assertArrayEquals(backup, file.readBytes())
        assertEquals(BackupFileState.WHOLE, check(saved) { file.inputStream() })
    }

    @Test fun aStorageAppThatRefusesWtStillGetsAnEmptyFile() {
        for (refuse in listOf<() -> OutputStream?>({ throw FileNotFoundException("mode") },
            { throw IllegalArgumentException("Bad mode: wt") }, { throw UnsupportedOperationException() }, { null })) {
            val file = older()
            val saved = save(openEmptied { mode -> if (mode == "wt") refuse() else keeping(file) })
            assertArrayEquals(backup, file.readBytes())
            assertEquals(BackupFileState.WHOLE, check(saved) { file.inputStream() })
        }
    }

    @Test fun aFileThatCantBeOpenedAtAllFails() {
        assertTrue(runCatching { openEmptied { throw SecurityException() } }.exceptionOrNull() is SecurityException)
        assertTrue(runCatching { openEmptied { null } }.isFailure)
    }

    @Test fun anOldFilesEndIsFound() {
        // A storage app that ignores the "t" and gives no file to cut.
        val file = older()
        val kept = keeping(file)
        val saved = save(openEmptied { object : OutputStream() {
            override fun write(value: Int) = kept.write(value)
            override fun write(bytes: ByteArray, offset: Int, count: Int) = kept.write(bytes, offset, count)
            override fun close() = kept.close()
        } })
        assertEquals(300_000L, file.length())
        assertEquals(BackupFileState.LEFTOVER, check(saved) { file.inputStream() })
    }

    @Test fun aStorageAppThatIgnoresTheTGetsAnEmptyFileToo() {
        val file = older()
        val saved = save(openEmptied { keeping(file) })
        assertArrayEquals(backup, file.readBytes())
        assertEquals(BackupFileState.WHOLE, check(saved) { file.inputStream() })
    }

    /** What a storage app that uploads later may show: never called a bad backup, and never counted as a good one. */
    @Test fun aFileThatDoesntHoldTheBackupYetIsUnconfirmed() {
        val saved = { save(ByteArrayOutputStream()) }
        assertEquals(BackupFileState.WHOLE, check(saved()) { ByteArrayInputStream(backup) })
        assertEquals(BackupFileState.UNCONFIRMED, check(saved()) { ByteArrayInputStream(backup, 0, backup.size - 1) })
        assertEquals(BackupFileState.UNCONFIRMED, check(saved()) { ByteArrayInputStream(ByteArray(0)) })
        // The older file, larger or as large.
        assertEquals(BackupFileState.UNCONFIRMED, check(saved()) { ByteArrayInputStream(ByteArray(300_000) { 1 }) })
        assertEquals(BackupFileState.UNCONFIRMED, check(saved()) { ByteArrayInputStream(ByteArray(backup.size) { 1 }) })
        assertEquals(BackupFileState.UNCONFIRMED, check(saved()) { null })
        assertEquals(BackupFileState.UNCONFIRMED, check(saved()) { throw IOException() })
    }

    @Test fun oneByteLeftBehindIsFound() =
        assertEquals(BackupFileState.LEFTOVER, check(save(ByteArrayOutputStream())) { ByteArrayInputStream(backup + 0.toByte()) })

    @Test fun aStorageAppThatNeverEndsTheFileDoesntHoldUpTheAnswer() {
        val saved = save(ByteArrayOutputStream())
        val slow = object : InputStream() {
            override fun read(): Int = 1
            override fun read(bytes: ByteArray, offset: Int, count: Int): Int { Thread.sleep(5); bytes[offset] = 1; return 1 }
        }
        assertEquals(BackupFileState.UNCONFIRMED, runBlocking { checkBackupFile(saved.length, saved.sha256(), limitMs = 50) { slow } })
    }

    @Test fun aFileSavedAMomentLaterCounts() {
        var reads = 0
        assertEquals(BackupFileState.WHOLE, check(save(ByteArrayOutputStream()), waits = listOf(1, 1, 1)) {
            when (++reads) { 1 -> throw IOException(); 2 -> ByteArrayInputStream(backup, 0, 10); else -> ByteArrayInputStream(backup) }
        })
        assertEquals(3, reads)
    }
}
