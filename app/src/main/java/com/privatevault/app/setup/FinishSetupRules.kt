package com.privatevault.app.setup

/*
 * Finish setting up (AND-5, ranked item 3): a dismissible Home card with the steps that make Nuvori
 * useful after the vault exists. These rules decide which steps show, which are done, what each
 * step's one button does, and whether the card or the separate "Protect against a lost phone" card
 * shows. Pure, so the unit tests cover them; FinishSetupUi.kt reads the facts and draws the card.
 */

/** The steps, in the order Home shows them. */
internal enum class FinishSetupStep { AUTOFILL, PASSKEYS, FINGERPRINT, QUICK_COPY_TILE, BACKUP }

/** What a step's one button does. */
internal enum class FinishSetupAction {
    /** Android's "choose your Autofill service" screen, with Nuvori suggested. */
    OPEN_AUTOFILL_SETTINGS,
    /** Credential Manager's provider settings (Android 14 and newer). */
    OPEN_PASSKEY_SETTINGS,
    /** The master password again, then the fingerprint prompt, as after a password unlock. */
    TURN_ON_FINGERPRINT,
    /** Android's screen for adding a fingerprint or face: none is set up yet. */
    ADD_FINGERPRINT,
    /** Android's "Add tile" prompt (Android 13 and newer). */
    ADD_TILE,
    /** Steps for adding the tile by hand (Android 12 and older). */
    SHOW_TILE_STEPS,
    /** Settings, Backup and import, where Google Drive backup is turned on. */
    OPEN_BACKUP_SETTINGS,
}

/** Whether this phone has a strong fingerprint or face that Nuvori can use. */
internal enum class BiometricReadiness { READY, NOT_ENROLLED, UNAVAILABLE }

/** What the steps read on this phone right now. Nothing here is secret. */
internal data class FinishSetupFacts(
    val sdk: Int,
    /** Nuvori is the selected Android Autofill service. */
    val autofillOn: Boolean,
    /** Nuvori is an enabled Credential Manager provider; null where it can't be (Android 13 and older) or Android didn't say. */
    val passkeysOn: Boolean?,
    val biometric: BiometricReadiness,
    /** "Require the master password again" is set to every unlock, so fingerprint unlock is off by choice. */
    val masterPasswordEveryUnlock: Boolean,
    /** A fingerprint or face session is set up and still valid. */
    val fingerprintOn: Boolean,
    /** The Quick copy tile is in Quick Settings, as far as this phone has seen. */
    val tileAdded: Boolean,
    /**
     * The vault is protected against a lost phone by the rule of the "Protect against a lost phone" card
     * (BackupHealthRules.protectNudge): Google Drive backup on, a paired device, or a recent backup or export.
     */
    val backupProtected: Boolean,
    /** That card's nudge was dismissed, on its own card or here. The backup step then stays away too. */
    val backupNudgeDismissed: Boolean,
)

/** The card's saved state. */
internal data class FinishSetupSaved(val dismissed: Boolean = false, val completed: Boolean = false)

internal data class FinishSetupRow(val step: FinishSetupStep, val done: Boolean, val action: FinishSetupAction)

internal data class FinishSetupView(
    val rows: List<FinishSetupRow>,
    val cardVisible: Boolean,
    /** Home may show the separate "Protect against a lost phone" card (its own rule still decides). */
    val separateBackupNudgeAllowed: Boolean,
    /** Every step is done now: save that, so the card doesn't come back when one is undone later. */
    val nowComplete: Boolean,
)

internal object FinishSetupRules {
    /** Nuvori offers passkeys from Android 14, where Credential Manager providers exist. */
    const val PASSKEYS_FROM_SDK = 34
    /** StatusBarManager.requestAddTileService exists from Android 13. */
    const val TILE_REQUEST_FROM_SDK = 33

    fun rows(facts: FinishSetupFacts): List<FinishSetupRow> = buildList {
        add(FinishSetupRow(FinishSetupStep.AUTOFILL, facts.autofillOn, FinishSetupAction.OPEN_AUTOFILL_SETTINGS))
        if (facts.sdk >= PASSKEYS_FROM_SDK && facts.passkeysOn != null)
            add(FinishSetupRow(FinishSetupStep.PASSKEYS, facts.passkeysOn, FinishSetupAction.OPEN_PASSKEY_SETTINGS))
        if (!facts.masterPasswordEveryUnlock && facts.biometric != BiometricReadiness.UNAVAILABLE) {
            val ready = facts.biometric == BiometricReadiness.READY
            add(FinishSetupRow(FinishSetupStep.FINGERPRINT, ready && facts.fingerprintOn,
                if (ready) FinishSetupAction.TURN_ON_FINGERPRINT else FinishSetupAction.ADD_FINGERPRINT))
        }
        add(FinishSetupRow(FinishSetupStep.QUICK_COPY_TILE, facts.tileAdded,
            if (facts.sdk >= TILE_REQUEST_FROM_SDK) FinishSetupAction.ADD_TILE else FinishSetupAction.SHOW_TILE_STEPS))
        if (!facts.backupNudgeDismissed)
            add(FinishSetupRow(FinishSetupStep.BACKUP, facts.backupProtected, FinishSetupAction.OPEN_BACKUP_SETTINGS))
    }

    /**
     * The card and the backup nudge for [facts] and [saved]; either is null while still being read.
     * Until both are known nothing shows, and the separate nudge waits too unless the card can't show,
     * so it never flashes and then gives way to the card.
     */
    fun view(facts: FinishSetupFacts?, saved: FinishSetupSaved?): FinishSetupView {
        val finished = saved != null && (saved.dismissed || saved.completed)
        if (facts == null || saved == null || finished)
            return FinishSetupView(emptyList(), cardVisible = false, separateBackupNudgeAllowed = finished, nowComplete = false)
        val rows = rows(facts)
        val visible = rows.any { !it.done }
        return FinishSetupView(rows, cardVisible = visible,
            separateBackupNudgeAllowed = !(visible && rows.any { it.step == FinishSetupStep.BACKUP }),
            nowComplete = !visible)
    }

    /**
     * Dismissing the card while it asks for a backup also dismisses the "Protect against a lost phone"
     * nudge: they are one nudge, shown once.
     */
    fun dismissEndsBackupNudge(view: FinishSetupView): Boolean =
        view.cardVisible && view.rows.any { it.step == FinishSetupStep.BACKUP && !it.done }
}
