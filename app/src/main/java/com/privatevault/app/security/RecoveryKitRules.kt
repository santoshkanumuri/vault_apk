package com.privatevault.app.security

import java.security.MessageDigest

/**
 * The Recovery Kit's decisions (shared spec `shared/recovery-kit/SPEC.md`, sections 3.5, 4.7, 5.1, 6.1 to 6.3),
 * kept apart from storage and screens so the unit tests cover them. `RecoveryKitStore` keeps the record, the
 * view model runs the steps, and [com.privatevault.app.backup.BackupCipher] writes the backup slots.
 *
 * Nothing here logs, keeps a key or holds the typed text after it returns; every parsed key and opened vault key
 * that isn't returned is filled with zero.
 */
internal object RecoveryKitRules {
    /** What this device's record means once the vault key is known (SPEC 3.5). */
    sealed interface DeviceKit {
        /** No record, or one that doesn't check out with the open vault key. */
        data object None : DeviceKit

        /** A record a newer Nuvori wrote: kept, nothing in it used; it matches any backup key (SPEC 4.7). */
        data object Unsupported : DeviceKit

        /** A version 1 record whose MAC checked out with the open vault key just now. Public values only. */
        class Kit(val id: ByteArray, val publicKey: ByteArray, val createdAt: Long) : DeviceKit
    }

    /** What the checks at an unlock do with the record (SPEC 3.5). */
    enum class RecordAction {
        /** There is no record. */
        NONE,
        /** A good version 1 record, or a newer one: it stays. */
        KEEP,
        /** A record that doesn't match the vault (MAC) or isn't a record (magic, length): it goes, with a one-time notice. */
        REMOVE,
    }

    class UnlockCheck(val action: RecordAction, val device: DeviceKit)

    /**
     * The checks at every unlock, as soon as the vault key is in hand (SPEC 3.5). Also the check before any use of
     * the kit's public key ([device]): it runs on the record as stored right then, never on a copy from the lock
     * screen.
     */
    fun atUnlock(record: ByteArray?, vaultKey: ByteArray): UnlockCheck {
        if (record == null) return UnlockCheck(RecordAction.NONE, DeviceKit.None)
        return try {
            val checked = RecoveryKit.checkRecord(record, vaultKey)
            UnlockCheck(RecordAction.KEEP, DeviceKit.Kit(checked.kitId, checked.kitPublic, checked.createdAt))
        } catch (failure: RecoveryKitException) {
            if (failure.failure == RecoveryKit.Failure.UNSUPPORTED_RECORD) UnlockCheck(RecordAction.KEEP, DeviceKit.Unsupported)
            else UnlockCheck(RecordAction.REMOVE, DeviceKit.None)
        }
    }

    /** The device's kit right now, for sealing a new backup key (only a [DeviceKit.Kit] gets a slot) and for [keyMatches]. */
    fun device(record: ByteArray?, vaultKey: ByteArray): DeviceKit = atUnlock(record, vaultKey).device

    /**
     * The kit match rule (SPEC 4.7): a stored Drive backup key is used only when the kit ID in its header ([keyKitId],
     * null for a key without a recovery slot) is the device's current kit, or both have none. A newer record matches
     * any key, so a key a newer Nuvori made keeps working.
     */
    fun keyMatches(keyKitId: ByteArray?, device: DeviceKit): Boolean = when (device) {
        DeviceKit.Unsupported -> true
        DeviceKit.None -> keyKitId == null
        is DeviceKit.Kit -> keyKitId != null && MessageDigest.isEqual(keyKitId, device.id)
    }

    /**
     * SPEC 6.1 step 5: whether a kit change makes this device's older Drive backups go (they may carry the old kit's
     * slot). Only a replace or a remove does; a first kit deletes nothing, and adding the same kit again changes no
     * backup. A newer record counts as a kit, so its backups would go too (the screens offer no change over one).
     */
    fun oldKitGone(before: DeviceKit, afterKitId: ByteArray?): Boolean = when (before) {
        DeviceKit.None -> false
        DeviceKit.Unsupported -> true
        is DeviceKit.Kit -> afterKitId == null || !MessageDigest.isEqual(before.id, afterKitId)
    }

    /** The kinds of change (SPEC 6.2, 6.4, 6.5 and 6.6), with the fixed sentence each one logs. */
    enum class Change(val logSentence: String) {
        MADE("Recovery Kit made"),
        REPLACED("Recovery Kit replaced"),
        REMOVED("Recovery Kit removed"),
        ADDED("Recovery Kit added"),
    }

    /** Fixed log sentences (SPEC 3.5, 5.1, 5.2, 6.3). Never with a key, its text, a character of it or a kit ID (SPEC 7.2). */
    object Log {
        const val REMOVED_AT_UNLOCK = "Recovery Kit data didn't match the vault and was removed"
        const val OPENED = "Vault opened with the Recovery Kit"
        const val NOT_OPENED = "A Recovery Kit didn't open the vault"
        const val PASSWORD_CHANGED = "Master password changed with the Recovery Kit"
        const val CHECKED = "Recovery Kit checked"
    }

    /**
     * SPEC 6.2 step 4: true when [typed] is the key on screen ([shown], 16 bytes). A typo the checks catch throws
     * [RecoveryKitException] with its kind, as [RecoveryKit.parse] does; false means "That doesn't match the key on
     * screen" (a valid key, but another one).
     */
    fun typedBackMatches(typed: CharSequence, shown: ByteArray): Boolean {
        val parsed = RecoveryKit.parse(typed)
        return try { MessageDigest.isEqual(parsed, shown) } finally { parsed.fill(0) }
    }

    /**
     * What a key field says while the user types (SPEC 1.5, 7.3): [symbols] for "n of 28 characters", [ready] once
     * the text parses, and the [failure] worth showing now. A key that is still too short shows only its count. The
     * [character] of [RecoveryKit.Failure.INVALID_CHARACTER] comes from the field's own text, for the screen only
     * (SPEC 7.2): nothing keeps or logs it.
     */
    class Typing(val symbols: Int, val ready: Boolean, val failure: RecoveryKit.Failure?, val character: String?)

    fun typing(text: CharSequence): Typing {
        val symbols = RecoveryKit.symbolCount(text)
        return try {
            RecoveryKit.parse(text).fill(0)
            Typing(symbols, ready = true, failure = null, character = null)
        } catch (failure: RecoveryKitException) {
            when (failure.failure) {
                RecoveryKit.Failure.TOO_SHORT -> Typing(symbols, ready = false, failure = null, character = null)
                RecoveryKit.Failure.INVALID_CHARACTER ->
                    Typing(symbols, ready = false, failure = failure.failure, character = shownInvalidCharacter(text))
                else -> Typing(symbols, ready = false, failure = failure.failure, character = null)
            }
        }
    }

    /**
     * The character an invalid-character message names (SPEC 1.5 step 2.5), from the field's own text, for the screen
     * only (SPEC 7.2). Null when there is none, or when it can't be seen on its own (a control, format, space or
     * combining character, a lone surrogate): the message then names no character.
     */
    fun shownInvalidCharacter(text: CharSequence): String? = RecoveryKit.invalidCharacter(text)?.takeIf { character ->
        Character.getType(character.codePointAt(0)) !in hiddenTypes
    }

    private val hiddenTypes = setOf(Character.CONTROL, Character.FORMAT, Character.SPACE_SEPARATOR, Character.LINE_SEPARATOR,
        Character.PARAGRAPH_SEPARATOR, Character.SURROGATE, Character.UNASSIGNED, Character.PRIVATE_USE,
        Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK).map { it.toInt() }.toSet()

    /**
     * A kit unlock at the lock screen (SPEC 5.1), steps 1 to 5 in order: parse [text] (the SPEC 1.5 kinds), read the
     * [record] (null when there is none, which reads as [RecoveryKit.Failure.INVALID_RECORD]), derive the kit and
     * compare it ([RecoveryKit.Failure.DIFFERENT_KIT]), open the local slot and check the MAC
     * ([RecoveryKit.Failure.INVALID_RECORD]), then [opensDatabase] with that vault key
     * ([RecoveryKit.Failure.STALE_RECORD] when it doesn't). Returns the vault key, which the caller wipes. Never
     * deletes anything: only the checks after an unlock do ([atUnlock]). Failures throw [RecoveryKitException].
     */
    inline fun unlock(text: CharSequence, record: ByteArray?, opensDatabase: (vaultKey: ByteArray) -> Boolean): ByteArray {
        val key = RecoveryKit.parse(text)
        try {
            val vaultKey = RecoveryKit.openRecord(record ?: ByteArray(0), key)
            val opened = try { opensDatabase(vaultKey) } catch (failure: Throwable) { vaultKey.fill(0); throw failure }
            if (!opened) {
                vaultKey.fill(0)
                throw RecoveryKitException(RecoveryKit.Failure.STALE_RECORD)
            }
            return vaultKey
        } finally { key.fill(0) }
    }

    /**
     * Check my kit (SPEC 6.3): parse [text], open this device's [record] with it, and compare the vault key it holds
     * with the open [vaultKey] in constant time. Returns the record's public fields; otherwise throws
     * [RecoveryKitException] with the 1.5 or 5.1 kind ([RecoveryKit.Failure.STALE_RECORD] when the record opens to
     * another vault's key). Writes nothing.
     */
    fun check(text: CharSequence, record: ByteArray?, vaultKey: ByteArray): RecoveryKit.Record {
        val stored = record ?: ByteArray(0)
        val key = RecoveryKit.parse(text)
        try {
            val opened = RecoveryKit.openRecord(stored, key)
            try {
                if (!MessageDigest.isEqual(opened, vaultKey)) throw RecoveryKitException(RecoveryKit.Failure.STALE_RECORD)
            } finally { opened.fill(0) }
            return RecoveryKit.readRecord(stored)
        } finally { key.fill(0) }
    }
}
