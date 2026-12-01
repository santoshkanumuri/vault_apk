package com.privatevault.app.drafts

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Review AND-3: a draft kept through a lock opens only with the vault key, and never with the vault key itself. */
class DraftCipherTest {
    private val vaultKey = ByteArray(32).also(SecureRandom()::nextBytes)
    private val draft = "title=Bank\u0000password=correct horse battery staple".toByteArray()

    @Test fun aDraftRoundTripsAndStartsWithItsHeader() {
        val sealed = DraftCipher.seal(draft, vaultKey)
        assertArrayEquals(DraftCipher.MAGIC, sealed.copyOfRange(0, 8))
        assertArrayEquals(draft, DraftCipher.open(sealed, vaultKey))
    }

    @Test fun theSealedBytesDontHoldThePlaintext() {
        val sealed = DraftCipher.seal(draft, vaultKey)
        val text = String(sealed, Charsets.ISO_8859_1)
        assertFalse(text.contains("correct horse"))
    }

    @Test fun anotherVaultKeyCantOpenIt() {
        val sealed = DraftCipher.seal(draft, vaultKey)
        val other = ByteArray(32).also(SecureRandom()::nextBytes)
        assertTrue(runCatching { DraftCipher.open(sealed, other) }.isFailure)
    }

    @Test fun aChangedByteIsRefused() {
        val sealed = DraftCipher.seal(draft, vaultKey)
        for (index in listOf(0, 8, 20, sealed.size - 1)) {
            val changed = sealed.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            assertTrue("byte $index", runCatching { DraftCipher.open(changed, vaultKey) }.isFailure)
        }
        assertTrue(runCatching { DraftCipher.open(sealed.copyOf(sealed.size - 1), vaultKey) }.isFailure)
        assertTrue(runCatching { DraftCipher.open(ByteArray(0), vaultKey) }.isFailure)
    }

    @Test fun theDraftIsNotEncryptedWithTheVaultKeyItself() {
        val sealed = DraftCipher.seal(draft, vaultKey)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(vaultKey, "AES"), GCMParameterSpec(128, sealed, 8, 12))
        cipher.updateAAD(DraftCipher.MAGIC)
        assertTrue(runCatching { cipher.doFinal(sealed, 20, sealed.size - 20) }.isFailure)
        assertFalse(DraftCipher.draftKey(vaultKey).contentEquals(vaultKey))
    }

    @Test fun eachSealUsesAFreshNonce() {
        val first = DraftCipher.seal(draft, vaultKey)
        val second = DraftCipher.seal(draft, vaultKey)
        assertFalse(first.copyOfRange(8, 20).contentEquals(second.copyOfRange(8, 20)))
    }

    @Test fun onlyAWholeVaultKeyIsAccepted() {
        assertTrue(runCatching { DraftCipher.seal(draft, ByteArray(16)) }.isFailure)
    }

    @Test fun aDraftTooLargeToKeepIsRefused() {
        assertTrue(runCatching { DraftCipher.seal(ByteArray(DraftCipher.MAX_PLAIN_BYTES + 1), vaultKey) }.isFailure)
    }
}
