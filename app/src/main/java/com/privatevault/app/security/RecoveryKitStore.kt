package com.privatevault.app.security

import android.content.Context

/**
 * This device's Recovery Kit record (SPEC 3.2) and the few one-time flags its screens need. The record is the 174
 * bytes of [RecoveryKit.buildRecord] as padded Base64 under [RecoveryKit.RECORD_PREFERENCE] in the vault key's own
 * preferences, written with their commit ([VaultKeyRecords.commit]), so a write that doesn't reach the disk fails.
 * The decisions are in [RecoveryKitRules].
 *
 * Nothing here holds a key, the key's text or anything a kit could be derived from: the record has the kit's public
 * key, its ID and date, and the vault key sealed to the kit. The flags hold no secret either; the kit ID they may
 * keep is public (SPEC 7.2).
 */
internal class RecoveryKitStore(context: Context) {
    private val app = context.applicationContext
    private val records: VaultKeyRecords =
        PreferenceVaultKeyRecords(app.getSharedPreferences(BOOTSTRAP_PREFERENCES, Context.MODE_PRIVATE))
    private val flags = app.getSharedPreferences(FLAGS, Context.MODE_PRIVATE)

    /** A record is stored, whatever it holds: the lock screen offers the kit only then (SPEC 5.1). */
    val hasRecord: Boolean get() = records.has(RecoveryKit.RECORD_PREFERENCE)

    /** The stored record, or null. Text that isn't Base64 comes back as no bytes, which reads as an invalid record. */
    fun record(): ByteArray? = records.string(RecoveryKit.RECORD_PREFERENCE)?.let { text ->
        runCatching { java.util.Base64.getDecoder().decode(text) }.getOrDefault(ByteArray(0))
    }

    /** Writes [record] over any earlier one in one commit (SPEC 3.4: add, or replace). Throws when it isn't saved. */
    fun save(record: ByteArray) {
        require(record.size == RecoveryKit.RECORD_BYTES)
        records.commit(mapOf(RecoveryKit.RECORD_PREFERENCE to java.util.Base64.getEncoder().encodeToString(record)), emptyMap(), emptySet())
    }

    /** Deletes the record (SPEC 3.4: remove). Throws when it isn't saved. */
    fun remove() = records.commit(emptyMap(), emptyMap(), setOf(RecoveryKit.RECORD_PREFERENCE))

    /** The device's kit right now, checked with the open [vaultKey] (SPEC 3.5, before any use of the public key). */
    fun device(vaultKey: ByteArray): RecoveryKitRules.DeviceKit = RecoveryKitRules.device(record(), vaultKey)

    /**
     * The checks at every unlock (SPEC 3.5), with the vault key just opened: a record that doesn't match the vault or
     * isn't a record is deleted, and a one-time notice waits for the app ([takeRemovedNotice]). Nothing goes to Logcat,
     * so a release build never records kit activity. Returns the device's kit.
     */
    fun checkAtUnlock(vaultKey: ByteArray): RecoveryKitRules.DeviceKit {
        val check = RecoveryKitRules.atUnlock(record(), vaultKey)
        if (check.action == RecoveryKitRules.RecordAction.REMOVE) {
            remove()
            flags.edit().putBoolean(REMOVED_NOTICE, true).commit()
        }
        return check.device
    }

    /** True once after [checkAtUnlock] removed the record, wherever the vault was unlocked. */
    fun takeRemovedNotice(): Boolean {
        if (!flags.getBoolean(REMOVED_NOTICE, false)) return false
        flags.edit().remove(REMOVED_NOTICE).commit()
        return true
    }

    // ---- One-time cards and offers (SPEC 5.2, 5.3, 7.1; never repeated) ---------------------------------------

    /** The card in Settings > Security that introduces kits, until it's dismissed or a kit is made. */
    var setupCardDismissed: Boolean
        get() = flags.getBoolean(SETUP_CARD_DISMISSED, false)
        set(value) { flags.edit().putBoolean(SETUP_CARD_DISMISSED, value).apply() }

    /** Google Drive backup was just turned on without a kit: its card shows one note, once. */
    fun driveBackupTurnedOn() {
        if (!flags.getBoolean(DRIVE_CARD_SHOWN, false)) flags.edit().putBoolean(DRIVE_CARD_DUE, true).putBoolean(DRIVE_CARD_SHOWN, true).apply()
    }

    val driveCardDue: Boolean get() = flags.getBoolean(DRIVE_CARD_DUE, false)

    fun dismissDriveCard() { flags.edit().remove(DRIVE_CARD_DUE).apply() }

    /** After the kit opened the vault and a new password was saved: "Make a new kit" is offered once (SPEC 9, question 1). */
    fun offerNewKit() { flags.edit().putBoolean(NEW_KIT_OFFER, true).commit() }

    fun takeNewKitOffer(): Boolean {
        if (!flags.getBoolean(NEW_KIT_OFFER, false)) return false
        flags.edit().remove(NEW_KIT_OFFER).commit()
        return true
    }

    /**
     * After a restore opened with a kit (SPEC 5.3): "Use this Recovery Kit on this device too?" is offered once at the
     * next unlock. Only the public kit ID is kept, so the offer can stay away when this device already has that kit;
     * the user types the key again.
     */
    fun offerToAddKit(kitId: ByteArray) {
        flags.edit().putString(ADD_KIT_OFFER, kitId.joinToString("") { "%02x".format(it.toInt() and 0xFF) }).commit()
    }

    /** The kit ID of a pending add offer, taken once, or null. */
    fun takeAddKitOffer(): ByteArray? {
        val text = flags.getString(ADD_KIT_OFFER, null) ?: return null
        flags.edit().remove(ADD_KIT_OFFER).commit()
        if (text.length != 2 * RecoveryKit.KIT_ID_BYTES || !text.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return ByteArray(RecoveryKit.KIT_ID_BYTES) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }

    /**
     * When Check my kit last opened the vault with kit [kitId] (its printed ID) on this device, or 0 when it never did
     * or the kit has changed since. Local only, never synced: Ways back in and the Recovery Kit page show it.
     */
    fun checkedAt(kitId: String): Long =
        if (flags.getString(CHECKED_KIT, null) == kitId) flags.getLong(CHECKED_AT, 0L) else 0L

    fun markChecked(kitId: String, at: Long) { flags.edit().putString(CHECKED_KIT, kitId).putLong(CHECKED_AT, at).apply() }

    companion object {
        /** The vault key's preferences ([VaultKeyManager]); `VaultKeyFile.create` removes the record there too. */
        const val BOOTSTRAP_PREFERENCES = "vault_bootstrap"
        private const val FLAGS = "recovery_kit_notes"
        private const val REMOVED_NOTICE = "removed_notice"
        private const val SETUP_CARD_DISMISSED = "setup_card_dismissed"
        private const val DRIVE_CARD_DUE = "drive_card_due"
        private const val DRIVE_CARD_SHOWN = "drive_card_shown"
        private const val NEW_KIT_OFFER = "new_kit_offer"
        private const val ADD_KIT_OFFER = "add_kit_offer"
        private const val CHECKED_KIT = "checked_kit"
        private const val CHECKED_AT = "checked_at"
    }
}
