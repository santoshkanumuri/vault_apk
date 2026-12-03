package com.privatevault.app.drafts

import com.google.crypto.tink.subtle.Hkdf
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The format of an unsaved editor draft kept through a lock (review AND-3): the 8 bytes [MAGIC], a 12-byte nonce,
 * then AES-256-GCM with [MAGIC] as associated data, under a draft key derived from the vault key with HKDF-SHA256.
 *
 * The vault key is the key that opens the SQLCipher database, and it exists only while the vault is unlocked, so a
 * kept draft opens exactly when the vault does: with the master password, or fingerprint or face while that session
 * lasts. The draft key can never open the database, and the vault key itself never encrypts a draft (the same
 * separation as [com.privatevault.app.security.PhotoCipher]). The format never leaves the phone.
 */
internal object DraftCipher {
    val MAGIC: ByteArray = "NUVDRFT1".toByteArray(Charsets.US_ASCII)
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val INFO = "nuvori-editor-draft-key-v1"
    /** Room for the longest note the editor saves (plain text and formatting) and every other field. */
    const val MAX_PLAIN_BYTES = 4 * 1024 * 1024
    val MAX_SEALED_BYTES = MAGIC.size + NONCE_BYTES + MAX_PLAIN_BYTES + TAG_BITS / 8

    /** The draft key. Wipe it after use. */
    fun draftKey(vaultKey: ByteArray): ByteArray {
        require(vaultKey.size == 32) { "Invalid vault key" }
        return Hkdf.computeHkdf("HMACSHA256", vaultKey, ByteArray(0), INFO.toByteArray(Charsets.US_ASCII), 32)
    }

    fun seal(plain: ByteArray, vaultKey: ByteArray, random: SecureRandom = SecureRandom()): ByteArray {
        require(plain.size <= MAX_PLAIN_BYTES) { "Draft too large to keep" }
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val key = draftKey(vaultKey)
        val sealed = try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
                updateAAD(MAGIC)
                doFinal(plain)
            }
        } finally { key.fill(0) }
        return MAGIC + nonce + sealed
    }

    /** The plaintext. Throws when [sealed] is not a draft, was changed, or was kept under another vault key. */
    fun open(sealed: ByteArray, vaultKey: ByteArray): ByteArray {
        val header = MAGIC.size + NONCE_BYTES
        require(sealed.size >= header + TAG_BITS / 8 && sealed.size <= MAX_SEALED_BYTES) { "Not a kept draft" }
        require(sealed.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) { "Not a kept draft" }
        val key = draftKey(vaultKey)
        try {
            return Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, sealed, MAGIC.size, NONCE_BYTES))
                updateAAD(MAGIC)
                doFinal(sealed, header, sealed.size - header)
            }
        } finally { key.fill(0) }
    }
}
