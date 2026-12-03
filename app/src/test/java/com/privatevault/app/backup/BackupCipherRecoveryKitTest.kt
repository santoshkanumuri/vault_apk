package com.privatevault.app.backup

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.privatevault.app.security.KdfParams
import com.privatevault.app.security.PasswordCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.security.GeneralSecurityException
import java.security.SecureRandom

/**
 * The Recovery Kit vectors through [BackupCipher] itself, with the app's own Argon2id ([PasswordCrypto]):
 * `PVLT0003` files open with the password and with the kit, a v3 Drive key keeps its recovery slot through
 * a rewrap, and today's `PVLT0002` writer is byte for byte the vectors' password slot.
 * [BackupHeaderTest] covers the same vectors without [BackupCipher].
 */
class BackupCipherRecoveryKitTest {
    private val vectors: JsonObject = JsonParser.parseString(
        requireNotNull(javaClass.classLoader?.getResource("recovery-kit/recovery-kit-v1.json")).readText(Charsets.UTF_8)).asJsonObject
    private val backup: JsonObject = vectors.getAsJsonObject("backup")

    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    private fun JsonObject.bytes(name: String): ByteArray = hex(get(name).asString)
    private fun JsonObject.text(name: String): String = get(name).asString

    private fun key(name: String): JsonObject = vectors.getAsJsonArray("keys").map { it.asJsonObject }.single { it.text("name") == name }
    private val mainKey get() = key("main").bytes("keyHex")
    private val password get() = backup.text("password").toCharArray()
    private val keyset get() = backup.bytes("keysetHex")

    /** Hands out [chunks] in order: the salt, then the nonce, as [BackupCipher] draws them. */
    private class FixedRandom(vararg chunks: ByteArray) : SecureRandom() {
        private val queue = ArrayDeque(chunks.toList())
        override fun nextBytes(bytes: ByteArray) {
            val next = queue.removeFirst()
            check(next.size == bytes.size) { "asked for ${bytes.size} bytes, have ${next.size}" }
            next.copyInto(bytes)
        }
    }

    private fun word(block: () -> ByteArray): String = try {
        assertEquals(backup.text("zipHex"), block().hex())
        "ok"
    } catch (failure: Exception) {
        when (failure) {
            is BackupFormatException -> failure.failure.word
            is EOFException -> "invalid"
            is GeneralSecurityException -> "wrong-secret-or-damaged"
            else -> throw failure
        }
    }

    private fun withPassword(file: ByteArray) = word { BackupCipher.decrypt(ByteArrayInputStream(file), password).use { it.readBytes() } }
    private fun withKit(file: ByteArray) = word { BackupCipher.decryptWithKit(ByteArrayInputStream(file), mainKey).use { it.readBytes() } }

    @Test fun theAppsArgon2idGivesTheVectorsKey() {
        assertEquals(backup.text("argon2KeyHex"), PasswordCrypto.derive(password, backup.bytes("passwordSaltHex"), KdfParams.LEGACY).hex())
    }

    @Test fun theV3FileOpensWithThePasswordAndTheKitAndTheV2FileWithThePasswordOnly() {
        assertEquals("ok", withPassword(backup.bytes("fileV3Hex")))
        assertEquals("ok", withKit(backup.bytes("fileV3Hex")))
        assertEquals("ok", withPassword(backup.bytes("fileV2Hex")))
        assertEquals("no-kit-slot", withKit(backup.bytes("fileV2Hex")))
    }

    @Test fun everyHeaderCaseGivesTheVectorsWords() {
        val wrong = vectors.getAsJsonArray("headerCases").map { it.asJsonObject }.mapNotNull { case ->
            val file = case.bytes("fileHex")
            val got = withPassword(file) to withKit(file)
            val expected = case.text("withPassword") to case.text("withMainKit")
            if (got == expected) null else "${case.text("note")}: vectors $expected, Android $got"
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    @Test fun todaysWriterMakesTheVectorsPasswordSlotByteForByte() {
        // Any v2 header with the vectors' keyset; rewrap draws the salt and then the nonce.
        val old = BackupCipher.Key(backup.bytes("headerV2EquivalentHex"), keyset)
        BackupCipher.rewrap(old, password, KdfParams.LEGACY,
            FixedRandom(backup.bytes("passwordSaltHex"), backup.bytes("passwordNonceHex"))).use { key ->
            assertEquals(backup.text("headerV2EquivalentHex"), key.header.hex())
        }
    }

    @Test fun aV3DriveKeyKeepsItsRecoverySlotThroughEveryKeyOperation() {
        val header = backup.bytes("headerV3Hex")
        val stored = BackupCipher.encode(BackupCipher.Key(header, keyset))
        val key = BackupCipher.decode(stored)
        assertArrayEquals(header, key.header)
        assertEquals(KdfParams.LEGACY, BackupCipher.settings(key))
        assertTrue(BackupCipher.opens(key, password))
        assertFalse(BackupCipher.opens(key, "not the vector password".toCharArray()))
        assertEquals(key("main").text("kitIdHex"), BackupCipher.kitId(key)?.hex())

        // The same settings, salt and nonce give the same header: only the password slot is rebuilt.
        BackupCipher.rewrap(key, password, KdfParams.LEGACY,
            FixedRandom(backup.bytes("passwordSaltHex"), backup.bytes("passwordNonceHex"))).use { same ->
            assertEquals(backup.text("headerV3Hex"), same.header.hex())
        }
        val stronger = BackupCipher.rewrap(key, password, KdfParams.LEGACY.copy(iterations = 4))
        assertEquals(4, BackupCipher.settings(stronger).iterations)
        val recoveryBody = backup.bytes("recoverySlotBodyHex")
        assertArrayEquals(recoveryBody, stronger.header.copyOfRange(stronger.header.size - recoveryBody.size, stronger.header.size))
        assertEquals(key("main").text("kitIdHex"), BackupCipher.kitId(stronger)?.hex())

        // A backup made with the stronger key opens with the password and with the kit.
        val file = ByteArrayOutputStream().also { output ->
            BackupCipher.encrypt(output, stronger).use { it.write("after the rewrap".toByteArray()) }
        }.toByteArray()
        assertEquals("after the rewrap", BackupCipher.decrypt(ByteArrayInputStream(file), password).use { it.readBytes().toString(Charsets.UTF_8) })
        assertEquals("after the rewrap", BackupCipher.decryptWithKit(ByteArrayInputStream(file), mainKey).use { it.readBytes().toString(Charsets.UTF_8) })
        stronger.close()
        key.close()
    }

    @Test fun aNewKeyWithTheDevicesKitIsV3AndOpensWithThePasswordAndTheKit() {
        val vaultKey = ByteArray(32) { 3 }
        val record = com.privatevault.app.security.RecoveryKit.buildRecord(mainKey, vaultKey, 1L)
        val kit = com.privatevault.app.security.RecoveryKitRules.device(record, vaultKey)
            as com.privatevault.app.security.RecoveryKitRules.DeviceKit.Kit
        BackupCipher.create(password, KdfParams.LEGACY, kit = kit).use { key ->
            // Password slot first, then the recovery slot, nothing else (SPEC 4.7).
            assertEquals(listOf(BackupHeader.SLOT_PASSWORD, BackupHeader.SLOT_RECOVERY), BackupHeader.parse(key.header).slots.map { it.type })
            assertEquals(key("main").text("kitIdHex"), BackupCipher.kitId(key)?.hex())
            assertEquals(KdfParams.LEGACY, BackupCipher.settings(key))
            assertArrayEquals(key.header, BackupCipher.decode(BackupCipher.encode(key)).header)
            val file = ByteArrayOutputStream().also { output ->
                BackupCipher.encrypt(output, key).use { it.write("made with a kit".toByteArray()) }
            }.toByteArray()
            assertEquals("made with a kit", BackupCipher.decrypt(ByteArrayInputStream(file), password).use { it.readBytes().toString(Charsets.UTF_8) })
            assertEquals("made with a kit", BackupCipher.decryptWithKit(ByteArrayInputStream(file), mainKey).use { it.readBytes().toString(Charsets.UTF_8) })
            try { BackupCipher.decryptWithKit(ByteArrayInputStream(file), key("other").bytes("keyHex")); fail() }
            catch (failure: BackupFormatException) { assertEquals(BackupHeader.Failure.DIFFERENT_KIT, failure.failure) }
        }
        // Without a kit, the header is v2 as before.
        BackupCipher.create(password, KdfParams.LEGACY).use { key ->
            assertArrayEquals(BackupHeader.MAGIC_V2, key.header.copyOf(8))
            assertNull(BackupCipher.kitId(key))
        }
    }

    @Test fun aV2KeyHasNoKitId() {
        assertNull(BackupCipher.kitId(BackupCipher.Key(backup.bytes("headerV2EquivalentHex"), keyset)))
    }

    @Test fun aStoredKeyRefusesV3HeadersThatAreNotWhole() {
        val header = backup.bytes("headerV3Hex")
        fun stored(header: ByteArray) = java.nio.ByteBuffer.allocate(4 + header.size + keyset.size).putInt(header.size).put(header).put(keyset).array()
        val recoveryOnly = vectors.getAsJsonArray("headerCases").map { it.asJsonObject }
            .single { it.text("note") == "recovery slot only" }.bytes("fileHex").copyOf(9 + 5 + 180)
        for ((note, bad) in listOf("trailing byte" to header + 0, "no password slot" to recoveryOnly,
            "two password slots" to vectors.getAsJsonArray("headerCases").map { it.asJsonObject }
                .single { it.text("note") == "two password slots" }.bytes("fileHex").copyOf(9 + 3 * 5 + 175 + 175 + 180))) {
            try { BackupCipher.decode(stored(bad)); fail("decoded: $note") } catch (_: IllegalArgumentException) { }
        }
        // A header too large for any version is refused before it is read.
        val huge = java.nio.ByteBuffer.allocate(8).putInt(BackupHeader.MAX_V3_HEADER + 1).putInt(0).array()
        try { BackupCipher.decode(huge); fail("decoded") } catch (_: IllegalArgumentException) { }
        // A v2 header keeps its old limit.
        val v2 = backup.bytes("headerV2EquivalentHex")
        val longV2 = v2 + ByteArray(131_148 - v2.size + 1)
        try { BackupCipher.decode(stored(longV2)); fail("decoded a v2 header over the old limit") } catch (_: IllegalArgumentException) { }
        BackupCipher.decode(stored(v2 + ByteArray(131_148 - v2.size))).close()
    }

    @Test fun headerSettingsFollowTheSameRuleAsTheVaultsSettings() {
        for (memory in listOf(0, 1, 65_535, 65_536, 65_537, 131_072, Int.MAX_VALUE, -1)) {
            for (iterations in listOf(-1, 0, 1, 2, 3, 4, 63, 64, 65, Int.MAX_VALUE)) {
                for (parallelism in listOf(0, 1, 2, -1)) {
                    assertEquals("$memory/$iterations/$parallelism", KdfParams(memory, iterations, parallelism).valid,
                        BackupHeader.Settings(memory, iterations, parallelism).valid)
                }
            }
        }
    }
}
