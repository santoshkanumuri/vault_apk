package com.privatevault.app.updates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateRulesTest {
    private val hour = 60 * 60 * 1000L
    private val now = 1_800_000_000_000L

    /** A Google Play install of build 77 that has never checked. */
    private val play = UpdateCheckState(loaded = true, source = InstallSource.GOOGLE_PLAY, installedName = "2.3.6", installedCode = 77)
    /** Google Play named build 78. */
    private val waiting = UpdateRules.answered(play, now, UpdateStage.AVAILABLE, 78)

    @Test fun onlyThePlayStoreCountsAsGooglePlay() {
        assertEquals(InstallSource.GOOGLE_PLAY, installSource("com.android.vending"))
        assertEquals(InstallSource.OTHER, installSource(null))
        assertEquals(InstallSource.OTHER, installSource(""))
        assertEquals(InstallSource.OTHER, installSource("com.google.android.packageinstaller"))
        assertEquals(InstallSource.OTHER, installSource("com.android.vending.evil"))
        assertEquals(InstallSource.OTHER, installSource("com.amazon.venezia"))
    }

    @Test fun aNewerVersionCodeWaitsOnlyForAGooglePlayInstall() {
        assertTrue(UpdateRules.updateWaiting(waiting))
        assertFalse(UpdateRules.updateWaiting(waiting.copy(source = InstallSource.OTHER)))
        assertFalse(UpdateRules.updateWaiting(play))
        // Saved before this copy was updated to that version (or newer): nothing waits.
        assertFalse(UpdateRules.updateWaiting(waiting.copy(installedCode = 78)))
        assertFalse(UpdateRules.updateWaiting(waiting.copy(installedCode = 80)))
    }

    @Test fun answersKeepOnlyNewerVersions() {
        assertEquals(78L, waiting.availableCode)
        assertEquals(UpdateStage.AVAILABLE, waiting.stage)
        assertEquals(now, waiting.checkedAt)
        assertEquals(now, waiting.lastAttemptAt)
        // Play answered that nothing is newer: the known version is forgotten.
        val upToDate = UpdateRules.answered(waiting, now + hour, UpdateStage.NONE, 0)
        assertEquals(0L, upToDate.availableCode)
        assertEquals(UpdateStage.NONE, upToDate.stage)
        assertFalse(UpdateRules.updateWaiting(upToDate))
        // A code that isn't newer than this copy never counts, whatever Play says.
        val same = UpdateRules.answered(play, now, UpdateStage.AVAILABLE, 77)
        assertEquals(0L, same.availableCode)
        assertEquals(UpdateStage.NONE, same.stage)
    }

    @Test fun theSettingsCardShowsUntilThatVersionIsSkipped() {
        assertTrue(UpdateRules.showSettingsCard(waiting))
        val skipped = UpdateRules.skipped(waiting)
        assertEquals(78L, skipped.skipped)
        assertFalse(UpdateRules.showSettingsCard(skipped))
        // A newer version than the skipped one shows again.
        val newer = UpdateRules.answered(skipped, now + hour, UpdateStage.AVAILABLE, 79)
        assertTrue(UpdateRules.showSettingsCard(newer))
        // Skipping never lowers what was skipped.
        assertEquals(90L, UpdateRules.skipped(waiting.copy(skipped = 90)).skipped)
        assertFalse(UpdateRules.showSettingsCard(play))
        assertFalse(UpdateRules.showSettingsCard(waiting.copy(source = InstallSource.OTHER)))
    }

    @Test fun theReminderShowsOncePerVersion() {
        assertTrue(UpdateRules.showReminder(waiting))
        val reminded = UpdateRules.reminded(waiting, 78)
        assertFalse(UpdateRules.showReminder(reminded))
        // A later answer for the same version doesn't bring it back.
        assertFalse(UpdateRules.showReminder(UpdateRules.answered(reminded, now + 7 * hour, UpdateStage.AVAILABLE, 78)))
        // A newer version does.
        assertTrue(UpdateRules.showReminder(UpdateRules.answered(reminded, now + 7 * hour, UpdateStage.AVAILABLE, 79)))
        assertEquals(80L, UpdateRules.reminded(waiting.copy(reminded = 80), 78).reminded)
    }

    @Test fun theReminderStaysAwayWhenSkippedOffStartedOrNotFromPlay() {
        assertFalse(UpdateRules.showReminder(UpdateRules.skipped(waiting)))
        assertFalse(UpdateRules.showReminder(waiting.copy(autoCheck = false)))
        assertFalse(UpdateRules.showReminder(waiting.copy(source = InstallSource.OTHER)))
        assertFalse(UpdateRules.showReminder(play))
        for (stage in listOf(UpdateStage.DOWNLOADING, UpdateStage.DOWNLOADED, UpdateStage.INSTALLING, UpdateStage.IN_PROGRESS))
            assertFalse(stage.name, UpdateRules.showReminder(waiting.copy(stage = stage)))
    }

    @Test fun theReminderFollowsOnlyLocksFromOpeningOrLeaving() {
        for (reason in listOf("STARTUP", "BACKGROUND", "SCREEN_OFF", "MANUAL")) assertTrue(reason, UpdateRules.reminderMayFollowLock(reason))
        for (reason in listOf("INACTIVITY", "RESTORED", "")) assertFalse(reason, UpdateRules.reminderMayFollowLock(reason))
    }

    @Test fun theAutomaticCheckRunsEverySixHoursAtMost() {
        assertTrue(UpdateRules.checkOnOpen(play, now))
        val checked = play.copy(lastAttemptAt = now)
        assertFalse(UpdateRules.checkOnOpen(checked, now))
        assertFalse(UpdateRules.checkOnOpen(checked, now + 6 * hour - 1))
        assertTrue(UpdateRules.checkOnOpen(checked, now + 6 * hour))
        // The clock went back: check rather than wait for a time that may never come.
        assertTrue(UpdateRules.checkOnOpen(checked, now - hour))
    }

    @Test fun theAutomaticCheckNeverRunsOffOrOutsideGooglePlay() {
        assertFalse(UpdateRules.checkOnOpen(play.copy(autoCheck = false), now))
        assertFalse(UpdateRules.checkOnOpen(play.copy(source = InstallSource.OTHER), now))
        assertFalse(UpdateRules.checkOnOpen(play.copy(source = InstallSource.OTHER, startedCode = 78), now))
        assertFalse(UpdateRules.checkOnOpen(play.copy(loaded = false), now))
        assertFalse(UpdateRules.checkOnOpen(play.copy(checking = true), now))
    }

    @Test fun aStartedUpdateIsLookedAtAgainOnEachOpeningUntilInstalled() {
        val started = UpdateRules.started(waiting).copy(autoCheck = false, lastAttemptAt = now)
        assertEquals(78L, started.startedCode)
        assertTrue(UpdateRules.checkOnOpen(started, now + 1))
        // Once this copy is that version, it stops.
        assertFalse(UpdateRules.checkOnOpen(started.copy(installedCode = 78), now + 1))
    }

    @Test fun answersInProgressKeepTheStartedUpdateAndOthersForgetIt() {
        val downloading = UpdateRules.answered(play, now, UpdateStage.DOWNLOADING, 78, progress = .5f)
        assertEquals(78L, downloading.startedCode)
        assertEquals(.5f, downloading.progress!!, 0f)
        assertEquals(78L, UpdateRules.answered(play, now, UpdateStage.DOWNLOADED, 78).startedCode)
        assertEquals(78L, UpdateRules.answered(play, now, UpdateStage.IN_PROGRESS, 78).startedCode)
        // Back to an update that just waits (the user cancelled): automatic checks that are off stay off.
        val cancelled = UpdateRules.answered(downloading, now + 1, UpdateStage.AVAILABLE, 78)
        assertEquals(0L, cancelled.startedCode)
        assertNull(cancelled.progress)
        assertEquals(0L, UpdateRules.answered(downloading, now + 1, UpdateStage.NONE, 0).startedCode)
    }

    @Test fun playStatusesMapToStages() {
        assertEquals(UpdateStage.AVAILABLE, UpdateRules.stage(PlayAvailability.AVAILABLE, PlayInstall.NONE))
        assertEquals(UpdateStage.NONE, UpdateRules.stage(PlayAvailability.NOT_AVAILABLE, PlayInstall.NONE))
        assertEquals(UpdateStage.IN_PROGRESS, UpdateRules.stage(PlayAvailability.IN_PROGRESS, PlayInstall.NONE))
        assertEquals(UpdateStage.DOWNLOADING, UpdateRules.stage(PlayAvailability.IN_PROGRESS, PlayInstall.DOWNLOADING))
        assertEquals(UpdateStage.DOWNLOADING, UpdateRules.stage(PlayAvailability.IN_PROGRESS, PlayInstall.PENDING))
        assertEquals(UpdateStage.DOWNLOADED, UpdateRules.stage(PlayAvailability.AVAILABLE, PlayInstall.DOWNLOADED))
        assertEquals(UpdateStage.INSTALLING, UpdateRules.stage(PlayAvailability.IN_PROGRESS, PlayInstall.INSTALLING))
        // No usable answer: the caller records a failed check and keeps what it knew.
        assertNull(UpdateRules.stage(PlayAvailability.UNKNOWN, PlayInstall.NONE))
        assertNull(UpdateRules.stage(PlayAvailability.UNKNOWN, PlayInstall.OTHER))
    }

    @Test fun aFailedCheckKeepsWhatWasKnownAndReportsOnlyCheckNow() {
        val checking = waiting.copy(checking = true)
        val automatic = UpdateRules.failed(checking, now + hour, manual = false)
        assertFalse(automatic.problem)
        assertFalse(automatic.checking)
        assertEquals(now + hour, automatic.lastAttemptAt)
        assertEquals(now, automatic.checkedAt)
        assertEquals(78L, automatic.availableCode)
        assertTrue(UpdateRules.failed(checking, now + hour, manual = true).problem)
        // The next answer clears the problem.
        assertFalse(UpdateRules.answered(UpdateRules.failed(checking, now, manual = true), now + 1, UpdateStage.NONE, 0).problem)
    }

    @Test fun flexibleProgressReportsMoveTheStage() {
        val started = UpdateRules.started(waiting)
        val pending = UpdateRules.installReport(started, PlayInstall.PENDING, 0, 0)
        assertEquals(UpdateStage.DOWNLOADING, pending.stage)
        assertNull(pending.progress)
        val half = UpdateRules.installReport(pending, PlayInstall.DOWNLOADING, 5_000_000, 10_000_000)
        assertEquals(.5f, half.progress!!, 0.0001f)
        val done = UpdateRules.installReport(half, PlayInstall.DOWNLOADED, 10_000_000, 10_000_000)
        assertEquals(UpdateStage.DOWNLOADED, done.stage)
        assertNull(done.progress)
        assertEquals(78L, done.startedCode)
        assertEquals(UpdateStage.INSTALLING, UpdateRules.installReport(done, PlayInstall.INSTALLING, 0, 0).stage)
    }

    @Test fun aCancelledOrFailedDownloadOffersUpdateAgain() {
        val downloading = UpdateRules.installReport(UpdateRules.started(waiting), PlayInstall.DOWNLOADING, 1, 10)
        val stopped = UpdateRules.installReport(downloading, PlayInstall.OTHER, 0, 0)
        assertEquals(UpdateStage.AVAILABLE, stopped.stage)
        assertEquals(0L, stopped.startedCode)
        assertNull(stopped.progress)
        // A stray report while nothing downloads changes nothing.
        assertEquals(waiting, UpdateRules.installReport(waiting, PlayInstall.OTHER, 0, 0))
        assertEquals(waiting, UpdateRules.installReport(waiting, PlayInstall.NONE, 0, 0))
        // Never for a copy Google Play didn't install.
        val other = waiting.copy(source = InstallSource.OTHER)
        assertEquals(other, UpdateRules.installReport(other, PlayInstall.DOWNLOADED, 1, 1))
    }

    @Test fun downloadFractionStaysBetweenZeroAndOne() {
        assertNull(UpdateRules.downloadFraction(0, 0))
        assertNull(UpdateRules.downloadFraction(5, -1))
        assertNull(UpdateRules.downloadFraction(-1, 10))
        assertEquals(0f, UpdateRules.downloadFraction(0, 10)!!, 0f)
        assertEquals(1f, UpdateRules.downloadFraction(12, 10)!!, 0f)
        assertEquals(.25f, UpdateRules.downloadFraction(25, 100)!!, 0.0001f)
    }

    @Test fun startedNeverLowersTheStartedVersion() {
        assertEquals(80L, UpdateRules.started(waiting.copy(startedCode = 80)).startedCode)
        assertEquals(78L, UpdateRules.started(waiting).startedCode)
    }
}
