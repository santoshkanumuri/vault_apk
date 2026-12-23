package com.privatevault.app.security

import java.security.GeneralSecurityException
import java.security.MessageDigest

/**
 * Proof that the open vault's master password was just typed. Only [check] makes one, and it is good for one use in the
 * unlock it was made in ([session] is that unlock's key array).
 */
internal class MasterPasswordProof private constructor(private val session: ByteArray) {
    private var used = false

    /** True once, in the same unlock. */
    @Synchronized
    fun take(session: ByteArray): Boolean {
        val right = !used && this.session === session
        used = true
        return right
    }

    override fun toString() = "MasterPasswordProof"

    companion object {
        /**
         * Checks [password] against the open vault's key ([session]); [unlock] opens the key with a password and throws a
         * [GeneralSecurityException] for a wrong one. Slow on purpose (about a second): call it off the main thread. Null
         * for a wrong password; throws when the check couldn't run. The caller wipes [password].
         */
        fun check(session: ByteArray, password: CharArray, unlock: (CharArray) -> ByteArray): MasterPasswordProof? {
            val opened = try { unlock(password) } catch (_: GeneralSecurityException) { return null }
            val right = try { MessageDigest.isEqual(opened, session) } finally { opened.fill(0) }
            return if (right) MasterPasswordProof(session) else null
        }
    }
}
