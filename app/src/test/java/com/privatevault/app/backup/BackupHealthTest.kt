package com.privatevault.app.backup

import com.google.gson.JsonParser
import com.privatevault.app.sync.CloudFile
import com.privatevault.app.sync.GoogleDrive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/** SYNC-1's stale-backup warning, notification limit and lost-phone nudge, and SYNC-3a's upload check. */
class BackupHealthTest {
    private val day = DriveBackupPlan.DAY
    private val start = 1_794_000_000_000L

    @Test fun aBackupIsStaleAfterTwiceItsIntervalButNeverBeforeAWeek() {
        assertEquals(7 * day, BackupHealthRules.staleAfter(DriveBackupPlan.HOUR))
        assertEquals(7 * day, BackupHealthRules.staleAfter(DriveBackupPlan.DAY))
        assertEquals(14 * day, BackupHealthRules.staleAfter(DriveBackupPlan.WEEK))
        assertEquals(60 * day, BackupHealthRules.staleAfter(DriveBackupPlan.MONTH))
    }

    @Test fun aDailyBackupWarnsOnceItIsOlderThanSevenDays() {
        fun warning(age: Long) = BackupHealthRules.warning(true, start + age, start, start - 30 * day, day, 0)
        assertNull("fresh", warning(day))
        assertNull("exactly seven days is not older", warning(7 * day))
        assertEquals(BackupWarning.Stale(7, never = false), warning(7 * day + 1))
        assertEquals(BackupWarning.Stale(9, never = false), warning(9 * day + 3_600_000))
    }

    @Test fun aWeeklyOrMonthlyBackupWaitsForTwoIntervals() {
        assertNull(BackupHealthRules.warning(true, start + 10 * day, start, 0, DriveBackupPlan.WEEK, 0))
        assertEquals(BackupWarning.Stale(15, never = false), BackupHealthRules.warning(true, start + 15 * day, start, 0, DriveBackupPlan.WEEK, 0))
        assertNull(BackupHealthRules.warning(true, start + 45 * day, start, 0, DriveBackupPlan.MONTH, 0))
        assertEquals(BackupWarning.Stale(61, never = false), BackupHealthRules.warning(true, start + 61 * day, start, 0, DriveBackupPlan.MONTH, 0))
    }

    @Test fun nothingWarnsWhileBackupIsOff() {
        assertNull(BackupHealthRules.warning(false, start + 100 * day, start, start, day, 10))
    }

    @Test fun aBackupThatNeverRanCountsFromWhenItWasTurnedOn() {
        assertNull(BackupHealthRules.warning(true, start + 3 * day, 0, start, day, 0))
        assertEquals(BackupWarning.Stale(8, never = true), BackupHealthRules.warning(true, start + 8 * day, 0, start, day, 0))
        assertNull("no start time known", BackupHealthRules.warning(true, start + 80 * day, 0, 0, day, 0))
    }

    @Test fun aClockThatMovedBackwardsWarnsOfNothing() {
        assertNull(BackupHealthRules.warning(true, start - day, start, start - 30 * day, day, 0))
    }

    @Test fun threeFailuresInARowWarnEvenWhenTheLastBackupIsRecent() {
        assertNull(BackupHealthRules.warning(true, start + day, start, start, day, 2))
        assertEquals(BackupWarning.Failing(3), BackupHealthRules.warning(true, start + day, start, start, day, 3))
        assertEquals("failing names the fix first", BackupWarning.Failing(5),
            BackupHealthRules.warning(true, start + 20 * day, start, start, day, 5))
    }

    @Test fun onlyRealFailuresCountAndASuccessResets() {
        assertEquals(1, BackupHealthRules.failuresAfter(0, BackupAttempt.FAILED))
        assertEquals(3, BackupHealthRules.failuresAfter(2, BackupAttempt.FAILED))
        assertEquals("no network neither counts nor resets", 2, BackupHealthRules.failuresAfter(2, BackupAttempt.NOT_COUNTED))
        assertEquals(0, BackupHealthRules.failuresAfter(7, BackupAttempt.SUCCEEDED))
        assertEquals(1000, BackupHealthRules.failuresAfter(1000, BackupAttempt.FAILED))
        assertEquals(1, BackupHealthRules.failuresAfter(-4, BackupAttempt.FAILED))
    }

    @Test fun atMostOneNotificationAWeek() {
        val stale = BackupWarning.Stale(8, never = false)
        assertFalse("healthy", BackupHealthRules.shouldNotify(null, 0, start))
        assertTrue("first warning", BackupHealthRules.shouldNotify(stale, 0, start))
        assertFalse(BackupHealthRules.shouldNotify(stale, start, start + 6 * day))
        assertFalse(BackupHealthRules.shouldNotify(BackupWarning.Failing(3), start, start + 7 * day - 1))
        assertTrue(BackupHealthRules.shouldNotify(stale, start, start + 7 * day))
        assertTrue("clock moved backwards", BackupHealthRules.shouldNotify(stale, start, start - day))
    }

    @Test fun theNudgeIsForTwentyItemsOnThisPhoneOnlyWithNoRecentCopy() {
        fun nudge(items: Int = 20, paired: Int = 0, enabled: Boolean = false, lastBackupAt: Long = 0, lastExportAt: Long = 0,
            dismissed: Boolean = false, now: Long = start) =
            BackupHealthRules.protectNudge(items, paired, enabled, lastBackupAt, lastExportAt, dismissed, now)
        assertTrue(nudge())
        assertFalse("19 items", nudge(items = 19))
        assertFalse("a paired device", nudge(paired = 1))
        assertFalse("Drive backup is on: a broken one gets the warning", nudge(enabled = true))
        assertFalse("dismissed for good", nudge(dismissed = true))
        assertFalse("Drive backup 13 days ago", nudge(lastBackupAt = start - 13 * day))
        assertTrue("Drive backup 14 days ago", nudge(lastBackupAt = start - 14 * day))
        assertFalse("file exported 2 days ago", nudge(lastExportAt = start - 2 * day))
        assertTrue("file exported 20 days ago", nudge(lastExportAt = start - 20 * day))
        assertFalse("a time in the future counts as recent", nudge(lastExportAt = start + day))
    }

    @Test fun theChecksumMatchesOnlyTheSameBytes() {
        val abc = DriveBackupChecksum.hex(MessageDigest.getInstance("MD5").digest("abc".toByteArray()))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", abc)
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", DriveBackupChecksum.hex(MessageDigest.getInstance("MD5").digest(ByteArray(0))))
        assertTrue(DriveBackupChecksum.matches(abc, "900150983cd24fb0d6963f7d28e17f72"))
        assertTrue("Drive's hex in capitals", DriveBackupChecksum.matches(abc, "900150983CD24FB0D6963F7D28E17F72"))
        assertFalse(DriveBackupChecksum.matches(abc, "900150983cd24fb0d6963f7d28e17f73"))
        assertFalse("missing", DriveBackupChecksum.matches(abc, null))
        assertFalse("empty", DriveBackupChecksum.matches(abc, ""))
        assertFalse("too short", DriveBackupChecksum.matches(abc, abc.take(31)))
    }

    @Test fun anUploadIsVerifiedByNameSizeAndChecksum() {
        val name = DriveBackupNames.name("0123456789abcdef", start)
        val md5 = "900150983cd24fb0d6963f7d28e17f72"
        fun uploaded(fileName: String = name, size: Long = 3, checksum: String? = md5) =
            UploadedBackup(CloudFile("id", fileName, size, "2026-12-01T10:00:00Z"), checksum)
        assertTrue(DriveBackupChecksum.verified(uploaded(), name, 3, md5))
        assertFalse("size", DriveBackupChecksum.verified(uploaded(size = 2), name, 3, md5))
        assertFalse("name", DriveBackupChecksum.verified(uploaded(fileName = "$name.x"), name, 3, md5))
        assertFalse("checksum", DriveBackupChecksum.verified(uploaded(checksum = "d41d8cd98f00b204e9800998ecf8427e"), name, 3, md5))
        assertFalse("no checksum", DriveBackupChecksum.verified(uploaded(checksum = null), name, 3, md5))
    }

    @Test fun drivesChecksumIsReadFromTheUploadAnswer() {
        val answer = JsonParser.parseString(
            """{"id":"f1","name":"n","size":"3","modifiedTime":"2026-12-01T10:00:00.000Z","md5Checksum":"900150983cd24fb0d6963f7d28e17f72"}""")
            .asJsonObject
        assertEquals("900150983cd24fb0d6963f7d28e17f72", GoogleDrive.md5Of(answer))
        assertEquals(CloudFile("f1", "n", 3, "2026-12-01T10:00:00.000Z"), GoogleDrive.parseFile(answer))
        assertNull(GoogleDrive.md5Of(JsonParser.parseString("""{"id":"f1"}""").asJsonObject))
        assertNull(GoogleDrive.md5Of(JsonParser.parseString("""{"md5Checksum":{"x":1}}""").asJsonObject))
    }
}
