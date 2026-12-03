package com.privatevault.app.updates

/*
 * Update reminders (Google Play installs only): the rules for when the reminder screen, the Settings card and the
 * automatic check apply. Pure Kotlin, so JVM tests cover it. [PlayUpdates] asks Google Play's in-app updates library
 * and [UpdateStore] keeps the answers; neither decides anything on its own.
 *
 * Google Play names a newer version only by its version code (versionCode in app/build.gradle.kts), so every
 * comparison here is between version codes. There is no server of Nuvori's own: the Play Store app on the phone answers.
 */

/** The Play Store app's package name, as Android reports the installer of an app it installed. */
internal const val PLAY_STORE_PACKAGE = "com.android.vending"

/** Only a copy that Google Play installed can ask Google Play for updates. Anything else checks nothing. */
internal enum class InstallSource { GOOGLE_PLAY, OTHER }

internal fun installSource(installerPackage: String?): InstallSource =
    if (installerPackage == PLAY_STORE_PACKAGE) InstallSource.GOOGLE_PLAY else InstallSource.OTHER

/** Google Play's updateAvailability(), in this app's words. [UNKNOWN] means Play gave no usable answer. */
internal enum class PlayAvailability { UNKNOWN, NOT_AVAILABLE, AVAILABLE, IN_PROGRESS }

/** Google Play's installStatus(), in this app's words. Statuses the app doesn't act on are [OTHER]. */
internal enum class PlayInstall { NONE, PENDING, DOWNLOADING, DOWNLOADED, INSTALLING, OTHER }

/**
 * Where an update stands. [AVAILABLE]: newer version on Play, nothing started. [DOWNLOADING], [DOWNLOADED] and
 * [INSTALLING]: a flexible update the user started (downloads while Nuvori stays open, then needs a restart).
 * [IN_PROGRESS]: a full-screen (immediate) update that was left before it finished; starting it again resumes it.
 */
internal enum class UpdateStage { NONE, AVAILABLE, DOWNLOADING, DOWNLOADED, INSTALLING, IN_PROGRESS }

/**
 * What this phone knows about updates. Version codes of 0 mean "none". [checking] and [problem] describe the check
 * running now or the last one the user started; they aren't saved.
 */
internal data class UpdateCheckState(
    val loaded: Boolean = false,
    val source: InstallSource = InstallSource.OTHER,
    val installedName: String = "",
    val installedCode: Long = 0,
    /** The automatic check when Nuvori opens. On by default: it only asks the Play Store app on this phone. */
    val autoCheck: Boolean = true,
    /** Wall-clock ms of the last check, answered or not. The automatic check waits [UpdateRules.AUTO_CHECK_INTERVAL_MS] from it. */
    val lastAttemptAt: Long = 0,
    /** Wall-clock ms of the last answer from Google Play; 0 = never. */
    val checkedAt: Long = 0,
    /** The newer version code Google Play named in that answer, 0 when it named none. */
    val availableCode: Long = 0,
    val stage: UpdateStage = UpdateStage.NONE,
    /** How much of a flexible update has downloaded, 0 to 1, when Play says. */
    val progress: Float? = null,
    /** The highest version code the reminder screen has shown, so it shows once per version. */
    val reminded: Long = 0,
    /** The highest version code the user skipped on the Settings card. A newer one shows again. */
    val skipped: Long = 0,
    /** The version code of an update the user started; until it's installed, Nuvori looks again each time it opens. */
    val startedCode: Long = 0,
    val checking: Boolean = false,
    val problem: Boolean = false,
)

internal object UpdateRules {
    /** The automatic check asks Google Play at most this often (when Nuvori opens or comes back to the front). */
    const val AUTO_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L

    /** A version newer than this copy is on Google Play. False for any copy Google Play didn't install. */
    fun updateWaiting(state: UpdateCheckState): Boolean =
        state.source == InstallSource.GOOGLE_PLAY && state.availableCode > state.installedCode

    /** The Settings card: while an update waits, until the user skips that version. */
    fun showSettingsCard(state: UpdateCheckState): Boolean = updateWaiting(state) && state.availableCode > state.skipped

    /**
     * The reminder screen after an unlock: once per new version, only while nothing has started, only with automatic
     * checks on, and never for a version the user skipped. Where and when it may show at all is the screen's
     * decision ([reminderMayFollowLock] and the unlock it follows).
     */
    fun showReminder(state: UpdateCheckState): Boolean =
        updateWaiting(state) && state.autoCheck && state.stage == UpdateStage.AVAILABLE &&
            state.availableCode > state.reminded && state.availableCode > state.skipped

    /**
     * Whether an unlock after this lock may show the reminder: after Nuvori was opened (STARTUP), left (BACKGROUND,
     * SCREEN_OFF) or locked with Lock now (MANUAL); not after an inactivity lock, where the user was in the middle of
     * something, or after a restore. [reason] is a LockReason name.
     */
    fun reminderMayFollowLock(reason: String): Boolean = reason in setOf("STARTUP", "BACKGROUND", "SCREEN_OFF", "MANUAL")

    /**
     * Whether opening Nuvori should ask Google Play now: always while an update the user started isn't installed
     * yet (to offer Restart or resume it), otherwise only with automatic checks on and when the interval has passed
     * or the clock went back.
     */
    fun checkOnOpen(state: UpdateCheckState, now: Long): Boolean {
        if (!state.loaded || state.source != InstallSource.GOOGLE_PLAY || state.checking) return false
        if (state.startedCode > state.installedCode) return true
        return state.autoCheck && intervalPassed(now, state.lastAttemptAt)
    }

    fun intervalPassed(now: Long, lastAttemptAt: Long): Boolean =
        lastAttemptAt <= 0 || now < lastAttemptAt || now - lastAttemptAt >= AUTO_CHECK_INTERVAL_MS

    /** The stage Google Play's answer means, or null when Play didn't say ([PlayAvailability.UNKNOWN] and no install). */
    fun stage(availability: PlayAvailability, install: PlayInstall): UpdateStage? = when {
        install == PlayInstall.DOWNLOADED -> UpdateStage.DOWNLOADED
        install == PlayInstall.DOWNLOADING || install == PlayInstall.PENDING -> UpdateStage.DOWNLOADING
        install == PlayInstall.INSTALLING -> UpdateStage.INSTALLING
        availability == PlayAvailability.IN_PROGRESS -> UpdateStage.IN_PROGRESS
        availability == PlayAvailability.AVAILABLE -> UpdateStage.AVAILABLE
        availability == PlayAvailability.NOT_AVAILABLE -> UpdateStage.NONE
        else -> null
    }

    /**
     * The state after Google Play answered at [now]. With no newer version, the known one and a started update are
     * forgotten; the reminded and skipped versions stay, so neither comes back for the same version. An update that
     * waits with nothing in progress forgets a started one too (the user cancelled it), so automatic checks that are
     * off stay off.
     */
    fun answered(state: UpdateCheckState, now: Long, stage: UpdateStage, availableCode: Long, progress: Float? = null): UpdateCheckState {
        val newer = stage != UpdateStage.NONE && availableCode > state.installedCode
        val inProgress = newer && stage != UpdateStage.AVAILABLE
        return state.copy(
            lastAttemptAt = now, checkedAt = now, checking = false, problem = false,
            availableCode = if (newer) availableCode else 0,
            stage = if (newer) stage else UpdateStage.NONE,
            progress = if (newer && stage == UpdateStage.DOWNLOADING) progress else null,
            startedCode = if (inProgress) maxOf(state.startedCode, availableCode) else 0,
        )
    }

    /** The state after a check got no answer. A check the user started reports it; the automatic one stays quiet. */
    fun failed(state: UpdateCheckState, now: Long, manual: Boolean): UpdateCheckState =
        state.copy(lastAttemptAt = now, checking = false, problem = manual)

    /** A flexible update's progress report from Google Play's listener. */
    fun installReport(state: UpdateCheckState, install: PlayInstall, bytes: Long, total: Long): UpdateCheckState {
        if (state.source != InstallSource.GOOGLE_PLAY) return state
        val stage = stage(PlayAvailability.UNKNOWN, install)
        if (stage == null) {
            // Cancelled or failed while downloading or installing: back to an update that waits, so Update shows again.
            val stopped = install == PlayInstall.OTHER &&
                (state.stage == UpdateStage.DOWNLOADING || state.stage == UpdateStage.INSTALLING)
            return if (stopped) state.copy(stage = UpdateStage.AVAILABLE, progress = null, startedCode = 0) else state
        }
        return state.copy(stage = stage, progress = if (stage == UpdateStage.DOWNLOADING) downloadFraction(bytes, total) else null,
            startedCode = maxOf(state.startedCode, state.availableCode))
    }

    /** Downloaded share, 0 to 1, or null while Play doesn't know the size yet. */
    fun downloadFraction(bytes: Long, total: Long): Float? =
        if (total <= 0L || bytes < 0L) null else (bytes.toDouble() / total).coerceIn(0.0, 1.0).toFloat()

    /** Marks the version on the reminder screen as shown. */
    fun reminded(state: UpdateCheckState, code: Long): UpdateCheckState = state.copy(reminded = maxOf(state.reminded, code))

    /** "Skip this version": hides the card and the reminder until Google Play names a newer version. */
    fun skipped(state: UpdateCheckState): UpdateCheckState = state.copy(skipped = maxOf(state.skipped, state.availableCode))

    /** An update the user just started (the flow was accepted), so Nuvori looks again on its next opening. */
    fun started(state: UpdateCheckState): UpdateCheckState = state.copy(startedCode = maxOf(state.startedCode, state.availableCode))
}
