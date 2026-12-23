package com.privatevault.app.lock

import com.privatevault.app.security.MasterPasswordProof
import com.privatevault.app.sync.LockCodeRecord
import com.privatevault.app.sync.LockKdf

/*
 * The check of the lock code, what a passed one is good for, and which item is open because of it. Plain Kotlin, so the
 * tests run it without a phone. An unlock of the vault is told apart by its key array ([session]), which a lock wipes and
 * drops.
 */

/** The count of wrong codes in a row, kept on this device over restarts. */
internal interface LockTryStore {
    /** What was stored, 0 when nothing was. */
    fun read(): Int
    /** True once [count] is on disk. */
    fun write(count: Int): Boolean
}

/** What a check answered. */
internal sealed interface LockAnswer {
    class Passed(val pass: LockPass) : LockAnswer
    /** Only the master password opens locked items after [left] more. */
    class Wrong(val left: Int) : LockAnswer
    /** Too many wrong codes on this device: the master password is asked for instead. */
    data object MasterPasswordOnly : LockAnswer
    /** The check couldn't run. */
    data object NotChecked : LockAnswer
}

/** Checks codes one at a time, and counts the wrong ones for all items together. */
internal class LockTries(private val store: LockTryStore, private val kdf: LockKdf) {
    fun wrong(): Int = store.read()

    fun masterPasswordOnly(): Boolean = store.read().let { it < 0 || it >= LockRules.WRONG_TRIES }

    /** After the right master password: codes count again from the start. */
    @Synchronized
    fun reset(): Boolean = store.read() == 0 || store.write(0)

    /**
     * Checks [code]. The try is counted and on disk before the check starts, so closing the app never gives one back, and
     * only the right code takes it off again. Takes one Argon2id run: call it off the main thread. The caller wipes [code].
     */
    @Synchronized
    internal fun check(record: LockCodeRecord, code: CharArray): Result {
        val wrong = store.read()
        if (wrong < 0 || wrong >= LockRules.WRONG_TRIES) return Result.MasterPasswordOnly
        if (!record.on || !store.write(wrong + 1)) return Result.NotChecked
        // Throwable: the 64 MiB may not be there. The try isn't the person's mistake then.
        val right = try { record.matches(code, kdf) } catch (_: Throwable) {
            store.write(wrong)
            return Result.NotChecked
        }
        return when {
            right -> { store.write(0); Result.Right }
            wrong + 1 >= LockRules.WRONG_TRIES -> Result.MasterPasswordOnly
            else -> Result.Wrong(LockRules.WRONG_TRIES - wrong - 1)
        }
    }

    internal sealed interface Result {
        data object Right : Result
        class Wrong(val left: Int) : Result
        data object MasterPasswordOnly : Result
        data object NotChecked : Result
    }
}

/**
 * Proof that the lock code, or the master password, was right moments ago, for exactly the items it was asked for, or for
 * the lock code's own settings (the master password only). Good for one use, in the same unlock and for the same record.
 */
internal class LockPass private constructor(private val ids: Set<String>?, private val session: ByteArray,
    private val record: LockCodeRecord?) {
    private var live = true

    /** True once, for exactly [ids], in the unlock and with the record it was made for. */
    @Synchronized
    fun take(ids: Set<String>, session: ByteArray, record: LockCodeRecord?): Boolean =
        (live && this.ids == ids && this.session === session && this.record == record).also { live = false }

    /**
     * True for a check of the settings, which stays good while the new code is typed, until [end]. The record may have
     * changed meanwhile: whoever knows the master password may set a new one.
     */
    @Synchronized
    fun opensSettings(session: ByteArray): Boolean = live && ids == null && this.session === session

    /** The app left the screen, the vault locked, or it isn't needed anymore. */
    @Synchronized
    fun end() { live = false }

    override fun toString() = "LockPass"

    companion object {
        /** Checks [code] for opening [ids]. Off the main thread. */
        fun withCode(tries: LockTries, record: LockCodeRecord, code: CharArray, ids: Set<String>, session: ByteArray): LockAnswer =
            when (val result = tries.check(record, code)) {
                LockTries.Result.Right -> LockAnswer.Passed(LockPass(ids.toSet(), session, record))
                is LockTries.Result.Wrong -> LockAnswer.Wrong(result.left)
                LockTries.Result.MasterPasswordOnly -> LockAnswer.MasterPasswordOnly
                LockTries.Result.NotChecked -> LockAnswer.NotChecked
            }

        /** For opening [ids] after the right master password. Null when [proof] isn't one of this unlock. */
        fun withPassword(proof: MasterPasswordProof, ids: Set<String>, session: ByteArray, record: LockCodeRecord?): LockPass? =
            if (proof.take(session)) LockPass(ids.toSet(), session, record) else null

        /** For setting up, changing or turning off the lock code: only the master password. */
        fun forSettings(proof: MasterPasswordProof, session: ByteArray): LockPass? =
            if (proof.take(session)) LockPass(null, session, null) else null
    }
}

/**
 * Which items are open. Each grant is for one item, and ends when the item is left, the app leaves the screen, the vault
 * locks, the lock code's record changes or the item is gone.
 */
internal class LockGrants {
    /** What shows the item: [ITEM] its page or editor, [PIN] a PIN's sheet or editor, [DRAFT] a new item copied from it. */
    enum class Kind { ITEM, PIN, DRAFT }

    private class Grant(val kind: Kind, val session: ByteArray, val record: LockCodeRecord?)

    private val open = HashMap<String, Grant>()

    /** Opens [id] with [pass], which must have been asked for exactly it. */
    @Synchronized
    fun open(pass: LockPass, id: String, kind: Kind, session: ByteArray, record: LockCodeRecord?): Boolean {
        if (!pass.take(setOf(id), session, record)) return false
        open[id] = Grant(kind, session, record)
        return true
    }

    /** "Use as template" on an open item: the new item, [to], holds its text and is open with it. Saved, it gets its own ID. */
    @Synchronized
    fun extend(from: String, to: String, session: ByteArray, record: LockCodeRecord?, kind: Kind = Kind.DRAFT): Boolean {
        if (!isOpen(from, session, record)) return false
        open[to] = Grant(kind, session, record)
        return true
    }

    @Synchronized
    fun isOpen(id: String, session: ByteArray?, record: LockCodeRecord?): Boolean =
        open[id]?.let { session != null && it.session === session && it.record == record } == true

    @Synchronized
    fun close(id: String) { open.remove(id) }

    /** The person went elsewhere: only the [kind] grants of [ids] stay. */
    @Synchronized
    fun keepOnly(kind: Kind, ids: Set<String>) { open.entries.removeAll { (id, grant) -> grant.kind == kind && id !in ids } }

    /** Ends every grant made for another record than [record]. */
    @Synchronized
    fun recordIs(record: LockCodeRecord?) { open.values.removeAll { it.record != record } }

    @Synchronized
    fun closeAll() { open.clear() }
}
