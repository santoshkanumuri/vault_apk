package com.privatevault.app.lock

import com.google.crypto.tink.subtle.Hkdf
import com.privatevault.app.drafts.SealedDraftFile
import com.privatevault.app.sync.LockCodeRecord
import com.privatevault.app.sync.LockCodeRules
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The bytes of the kept record: [MAGIC], a 12-byte nonce, then AES-256-GCM with [MAGIC] as associated data, under a key
 * derived from the vault key with HKDF-SHA256 (as [com.privatevault.app.drafts.DraftCipher], with a key of its own). A 4 digit
 * code is guessed in moments by whoever holds its check value, so that never lies on disk in the clear.
 */
internal object LockCodeCipher {
    val MAGIC: ByteArray = "NUVLOCK1".toByteArray(Charsets.US_ASCII)
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val INFO = "nuvori-lock-code-store-key-v1"
    private const val MAX_BYTES = 4096

    private fun key(vaultKey: ByteArray): ByteArray {
        require(vaultKey.size == 32) { "Invalid vault key" }
        return Hkdf.computeHkdf("HMACSHA256", vaultKey, ByteArray(0), INFO.toByteArray(Charsets.US_ASCII), 32)
    }

    fun seal(record: LockCodeRecord, vaultKey: ByteArray, random: SecureRandom = SecureRandom()): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val key = key(vaultKey)
        val plain = LockCodeRules.encodePayload(record)
        try {
            return MAGIC + nonce + Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
                updateAAD(MAGIC)
                doFinal(plain)
            }
        } finally { key.fill(0); plain.fill(0) }
    }

    /** Throws when [sealed] isn't a kept record, was changed, or belongs to another vault. */
    fun open(sealed: ByteArray, vaultKey: ByteArray): LockCodeRecord {
        val header = MAGIC.size + NONCE_BYTES
        require(sealed.size in header + TAG_BITS / 8..MAX_BYTES && sealed.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) { "Not a kept lock code" }
        val key = key(vaultKey)
        val plain = try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, sealed, MAGIC.size, NONCE_BYTES))
                updateAAD(MAGIC)
                doFinal(sealed, header, sealed.size - header)
            }
        } finally { key.fill(0) }
        return try { LockCodeRules.parsePayload(plain) } finally { plain.fill(0) }
    }
}

/**
 * The last lock code record that counted on this device, whatever the vault ID: in `noBackupFilesDir`, sealed with the
 * vault key ([LockCodeCipher]). It stays through leaving a group, a removal, a takeover and a restore, so the code keeps
 * working when the managing device is lost. Joining a group and emptying the vault drop it ([forget]).
 */
internal class LockCodeStore(directory: File) {
    private val file = SealedDraftFile(directory, NAME)

    /** The kept record; null when there is none, or it doesn't open with this vault's key. */
    fun read(vaultKey: ByteArray): LockCodeRecord? = synchronized(GUARD) {
        runCatching { file.read()?.let { LockCodeCipher.open(it, vaultKey) } }.getOrNull()
    }

    /** Throws when it can't be saved. */
    fun write(record: LockCodeRecord, vaultKey: ByteArray) = synchronized(GUARD) { file.write(LockCodeCipher.seal(record, vaultKey)) }

    fun forget() = synchronized(GUARD) { file.delete() }

    internal companion object {
        const val NAME = "lock-code.sealed"
        private val GUARD = Any()
    }
}
