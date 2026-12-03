package com.privatevault.app.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.GeneralSecurityException
import javax.crypto.AEADBadTagException

/** SYNC-3b: when the Drive backup card suggests a check, which backup is checked, how a failure reads, and the temporary files. */
class BackupCheckRulesTest {
    private val day = 86_400_000L
    private val start = 1_794_000_000_000L

    private fun suggestion(now: Long, lastBackupAt: Long = now - day, enabledAt: Long = start, lastCheckedAt: Long = 0L,
        checkedBackupMadeAt: Long = 0L, passwordChangedAt: Long = 0L, enabled: Boolean = true) =
        BackupCheckRules.suggestion(enabled, now, lastBackupAt, enabledAt, lastCheckedAt, checkedBackupMadeAt, passwordChangedAt)

    @Test fun nothingIsSuggestedWhileBackupsAreOffOrBeforeTheFirstBackup() {
        val now = start + 400 * day
        assertEquals(BackupCheckSuggestion.NONE, suggestion(now, enabled = false))
        assertEquals(BackupCheckSuggestion.NONE, suggestion(now, lastBackupAt = 0L))
        assertEquals(BackupCheckSuggestion.NONE, suggestion(now, enabled = false, passwordChangedAt = now - 2 * day))
    }

    @Test fun aCheckIsDueAboutSixMonthsAfterTheLastOne() {
        val checked = start + 10 * day
        assertEquals(BackupCheckSuggestion.NONE, suggestion(checked + 182 * day, lastCheckedAt = checked, checkedBackupMadeAt = checked - day))
        assertEquals(BackupCheckSuggestion.DUE, suggestion(checked + 182 * day + 1, lastCheckedAt = checked, checkedBackupMadeAt = checked - day))
    }

    @Test fun withoutAnyCheckTheSixMonthsCountFromTurningBackupsOn() {
        assertEquals("just turned on", BackupCheckSuggestion.NONE, suggestion(start + day))
        assertEquals(BackupCheckSuggestion.NONE, suggestion(start + 182 * day))
        assertEquals(BackupCheckSuggestion.DUE, suggestion(start + 183 * day))
        assertEquals("no start time is known", BackupCheckSuggestion.NONE, suggestion(start + 400 * day, enabledAt = 0L))
    }

    @Test fun aClockThatMovedBackwardsSuggestsNothing() {
        assertEquals(BackupCheckSuggestion.NONE, suggestion(start, lastCheckedAt = start + 300 * day))
        assertEquals(BackupCheckSuggestion.NONE, suggestion(start - 300 * day, enabledAt = start))
    }

    @Test fun aPasswordChangeSuggestsACheckOnceABackupWithTheNewPasswordExists() {
        val changed = start + 50 * day
        val checked = start + 40 * day
        assertEquals("the new backup isn't made yet", BackupCheckSuggestion.NONE,
            suggestion(changed + 60_000, lastBackupAt = changed - day, lastCheckedAt = checked, checkedBackupMadeAt = checked - day,
                passwordChangedAt = changed))
        assertEquals(BackupCheckSuggestion.PASSWORD_CHANGED,
            suggestion(changed + 60_000, lastBackupAt = changed + 30_000, lastCheckedAt = checked, checkedBackupMadeAt = checked - day,
                passwordChangedAt = changed))
        assertEquals("a backup made at the same millisecond counts", BackupCheckSuggestion.PASSWORD_CHANGED,
            suggestion(changed + 60_000, lastBackupAt = changed, passwordChangedAt = changed))
    }

    @Test fun checkingAnOlderBackupAfterThePasswordChangeKeepsTheSuggestion() {
        val changed = start + 50 * day
        // Checked after the change, but the backup that opened was made before it (with the old password).
        assertEquals(BackupCheckSuggestion.PASSWORD_CHANGED, suggestion(changed + 2 * day, lastBackupAt = changed + day,
            lastCheckedAt = changed + 2 * day - 1, checkedBackupMadeAt = changed - day, passwordChangedAt = changed))
        // The backup with the new password opened: nothing more to suggest.
        assertEquals(BackupCheckSuggestion.NONE, suggestion(changed + 2 * day, lastBackupAt = changed + day,
            lastCheckedAt = changed + 2 * day - 1, checkedBackupMadeAt = changed + day, passwordChangedAt = changed))
    }

    @Test fun thePasswordSuggestionComesBeforeTheSixMonthOne() {
        val changed = start + 300 * day
        assertEquals(BackupCheckSuggestion.PASSWORD_CHANGED, suggestion(changed + day, lastBackupAt = changed + 1,
            lastCheckedAt = start, checkedBackupMadeAt = start, passwordChangedAt = changed))
    }

    private data class Backup(val fileId: String, val backupId: String, val createdAt: Long)

    @Test fun theCheckTakesThisPhonesNewestBackupNotAnotherPhones() {
        val files = listOf(Backup("a", "1111111111111111", start), Backup("b", "1111111111111111", start + day),
            Backup("c", "2222222222222222", start + 2 * day))
        assertEquals("b", BackupCheckRules.newest(files, "1111111111111111", { it.backupId }, { it.createdAt })?.fileId)
        assertEquals("c", BackupCheckRules.newest(files, "2222222222222222", { it.backupId }, { it.createdAt })?.fileId)
        assertNull(BackupCheckRules.newest(files, "3333333333333333", { it.backupId }, { it.createdAt }))
        assertNull(BackupCheckRules.newest(emptyList<Backup>(), "1111111111111111", { it.backupId }, { it.createdAt }))
    }

    @Test fun aWrongPasswordIsToldApartFromADamagedOrNewerBackup() {
        assertEquals(BackupCheckFailure.WRONG_PASSWORD, BackupCheckRules.failure(AEADBadTagException("Tag mismatch")))
        assertEquals(BackupCheckFailure.NEWER_FORMAT,
            BackupCheckRules.failure(IllegalArgumentException("Unsupported backup format. Update Nuvori to open it.")))
        assertEquals(BackupCheckFailure.NEWER_FORMAT, BackupCheckRules.failure(IllegalArgumentException("Unsupported backup version")))
        // A damaged body fails while reading, wrapped in an I/O error, even when the cause is a bad tag.
        assertEquals(BackupCheckFailure.DAMAGED, BackupCheckRules.failure(IOException("Failed to decrypt", AEADBadTagException())))
        assertEquals(BackupCheckFailure.DAMAGED, BackupCheckRules.failure(EOFException()))
        assertEquals(BackupCheckFailure.DAMAGED, BackupCheckRules.failure(IllegalArgumentException("Backup photo data is incomplete")))
        assertEquals(BackupCheckFailure.DAMAGED, BackupCheckRules.failure(IllegalArgumentException()))
        assertEquals(BackupCheckFailure.DAMAGED, BackupCheckRules.failure(GeneralSecurityException("other")))
    }

    @Test fun aFileThatOpensOnlyWithItsRecoveryKitIsNotCalledDamaged() {
        assertEquals(BackupCheckFailure.KIT_ONLY,
            BackupCheckRules.failure(BackupFormatException(BackupHeader.Failure.NO_PASSWORD_SLOT)))
        // The kit reader's other refusals stay as they were: a newer format, and damage.
        assertEquals(BackupCheckFailure.NEWER_FORMAT, BackupCheckRules.failure(BackupFormatException(BackupHeader.Failure.UNSUPPORTED)))
        assertEquals(BackupCheckFailure.DAMAGED, BackupCheckRules.failure(BackupFormatException(BackupHeader.Failure.INVALID)))
        // A real v3 file without a password slot, through the reader: the vectors' "recovery slot only" case.
        val vectors = com.google.gson.JsonParser.parseString(requireNotNull(javaClass.classLoader?.getResource(
            "recovery-kit/recovery-kit-v1.json")).readText(Charsets.UTF_8)).asJsonObject
        val file = vectors.getAsJsonArray("headerCases").map { it.asJsonObject }
            .single { it.get("note").asString == "recovery slot only" }.get("fileHex").asString
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val header = BackupHeader.read(java.io.DataInputStream(file.inputStream()))
        val failure = runCatching { BackupHeader.openWithPassword(header) { _, _ -> ByteArray(32) } }.exceptionOrNull()
        assertEquals(BackupCheckFailure.KIT_ONLY, BackupCheckRules.failure(requireNotNull(failure)))
    }

    @Test fun theDownloadLivesInItsOwnCacheFolderAndASweepEmptiesIt() {
        val cache = Files.createTempDirectory("check-cache").toFile()
        try {
            val download = BackupCheckFiles.download(cache, "0f8e-12ab")
            assertEquals(File(cache, "backup-check"), download.parentFile)
            assertTrue(download.name.startsWith("check-") && download.name.endsWith(".pvault.tmp"))
            download.parentFile!!.mkdirs()
            download.writeBytes(ByteArray(32))
            File(download.parentFile, "older.tmp").writeBytes(ByteArray(8))
            val untouched = File(cache, "camera").apply { mkdirs() }
            File(untouched, "photo.jpg").writeBytes(ByteArray(8))
            assertTrue(BackupCheckFiles.sweep(cache))
            assertFalse(download.exists())
            assertTrue("other cache files stay", File(untouched, "photo.jpg").exists())
            assertTrue("a missing folder is already clean", BackupCheckFiles.sweep(Files.createTempDirectory("empty").toFile()))
        } finally { cache.deleteRecursively() }
    }

    @Test fun aTemporaryNameCannotLeaveTheFolder() {
        val cache = File("cache")
        for (bad in listOf("", "../x", "a/b", "a.b", "a\\b")) {
            assertTrue(bad, runCatching { BackupCheckFiles.download(cache, bad) }.isFailure)
        }
    }
}
