package com.privatevault.app.backup

import com.google.crypto.tink.subtle.X25519
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.privatevault.app.security.RecoveryKit
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.security.GeneralSecurityException
import java.util.zip.ZipInputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The `backup` and `headerCases` sections of the Recovery Kit vectors (`recovery-kit/recovery-kit-v1.json`,
 * shared with Nuvori for Windows), through [BackupHeader]: both columns, the password one with Argon2id
 * from Bouncy Castle under the same parameters as `PasswordCrypto.derive`. `BackupCipherRecoveryKitTest`
 * runs the same files through [BackupCipher] itself. Also: version 1 and 2 headers fail exactly as before.
 */
class BackupHeaderTest {
    private val vectors: JsonObject = JsonParser.parseString(
        requireNotNull(javaClass.classLoader?.getResource("recovery-kit/recovery-kit-v1.json")).readText(Charsets.UTF_8)).asJsonObject
    private val backup: JsonObject = vectors.getAsJsonObject("backup")

    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    private fun JsonObject.bytes(name: String): ByteArray = hex(get(name).asString)
    private fun JsonObject.text(name: String): String = get(name).asString

    private fun key(name: String): JsonObject = vectors.getAsJsonArray("keys").map { it.asJsonObject }.single { it.text("name") == name }
    private val mainKey get() = key("main").bytes("keyHex")
    private val password get() = backup.text("password")

    /** Argon2id as `PasswordCrypto.derive` runs it (Bouncy Castle, version 1.3, UTF-8 password). */
    private fun argon2(password: String, salt: ByteArray, settings: BackupHeader.Settings): ByteArray {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withSalt(salt)
            .withMemoryAsKB(settings.memoryKib)
            .withIterations(settings.iterations)
            .withParallelism(settings.parallelism)
            .build()
        return ByteArray(32).also { Argon2BytesGenerator().apply { init(params) }.generateBytes(password.toByteArray(Charsets.UTF_8), it) }
    }

    /** Every case uses the same password and salt: one real Argon2id run, and a count of the calls. */
    private val derived = HashMap<String, ByteArray>()
    private var deriveCalls = 0
    private fun derive(password: String) = { salt: ByteArray, settings: BackupHeader.Settings ->
        deriveCalls++
        assertTrue("settings are checked before any key derivation", settings.valid)
        derived.getOrPut("$password|${salt.hex()}|${settings.memoryKib}/${settings.iterations}/${settings.parallelism}") {
            argon2(password, salt, settings)
        }.copyOf()
    }

    private fun failureWord(failure: Throwable): String = when (failure) {
        is BackupFormatException -> failure.failure.word
        // Versions 1 and 2 report a short read as before, with EOFException.
        is EOFException -> "invalid"
        // AEADBadTagException (a wrong password or a changed header), or a keyset Tink refuses.
        is GeneralSecurityException -> "wrong-secret-or-damaged"
        else -> throw failure
    }

    /** "ok" when [file] opens with the secret and its body is the vectors' ZIP; otherwise the failure word. */
    private fun open(file: ByteArray, withPassword: Boolean): String = try {
        val data = DataInputStream(file.inputStream())
        val header = BackupHeader.read(data)
        val keyset = if (withPassword) BackupHeader.openWithPassword(header, derive(password)) else BackupHeader.openWithKit(header, mainKey)
        assertEquals(backup.text("keysetHex"), keyset.hex())
        val body = BackupHeader.decryptingStream(keyset, data).use { it.readBytes() }
        assertTrue("the keyset is wiped once Tink has read it", keyset.all { it == 0.toByte() })
        assertEquals(backup.text("zipHex"), body.hex())
        "ok"
    } catch (failure: Exception) {
        failureWord(failure)
    }

    @Test fun theLimitsAreTheSpecs() {
        val limits = vectors.getAsJsonObject("limits")
        assertEquals(limits.get("maxSlots").asInt, BackupHeader.MAX_SLOTS)
        assertEquals(limits.get("maxSlotBody").asInt, BackupHeader.MAX_SLOT_BODY)
        assertEquals(limits.get("maxWrappedKey").asInt, BackupHeader.MAX_WRAPPED_KEY)
        assertEquals(limits.get("maxV3Header").asInt, BackupHeader.MAX_V3_HEADER)
        assertEquals(524_829, BackupHeader.MAX_V3_HEADER)
    }

    @Test fun argon2idHereGivesTheVectorsKey() {
        val kdf = backup.getAsJsonObject("kdf")
        val settings = BackupHeader.Settings(kdf.get("memoryKib").asInt, kdf.get("iterations").asInt, kdf.get("parallelism").asInt)
        assertTrue(settings.valid)
        assertArrayEquals(BackupHeader.Settings.LEGACY.bytes(), settings.bytes())
        assertEquals(backup.text("argon2KeyHex"), argon2(password, backup.bytes("passwordSaltHex"), settings).hex())
    }

    @Test fun theV3HeaderIsBuiltFromTheVectorsInputs() {
        val keyset = backup.bytes("keysetHex")
        assertEquals(115, keyset.size)
        val passwordBody = BackupHeader.passwordBody(keyset, BackupHeader.Settings.LEGACY, backup.bytes("passwordSaltHex"),
            backup.bytes("passwordNonceHex"), backup.bytes("argon2KeyHex"))
        assertEquals(backup.text("passwordSlotBodyHex"), passwordBody.hex())
        assertEquals(175, passwordBody.size)
        assertEquals(backup.text("passwordAssociatedDataHex"), (BackupHeader.MAGIC_V2 + BackupHeader.Settings.LEGACY.bytes()).hex())

        val main = key(backup.text("key"))
        val kitPublic = main.bytes("kitPublicHex")
        val kitId = main.bytes("kitIdHex")
        val ephemeral = backup.bytes("recoveryEphemeralPrivateHex")
        val ephemeralPublic = X25519.publicFromPrivate(ephemeral)
        assertEquals(backup.text("recoveryEphemeralPublicHex"), ephemeralPublic.hex())
        val shared = X25519.computeSharedSecret(ephemeral, kitPublic)
        assertEquals(backup.text("recoverySharedSecretHex"), shared.hex())
        assertEquals(backup.text("recoveryHkdfInfo"), String(RecoveryKit.Purpose.BACKUP.info, Charsets.US_ASCII))
        assertEquals(backup.text("recoveryWrappingKeyHex"), RecoveryKit.sealKey(shared, ephemeralPublic, kitPublic, RecoveryKit.Purpose.BACKUP).hex())
        assertEquals(backup.text("recoveryAssociatedDataHex"), BackupHeader.recoveryAssociatedData(kitId).hex())
        val recoveryBody = BackupHeader.recoveryBodyWith(keyset, kitPublic, kitId, ephemeral, backup.bytes("recoveryNonceHex"))
        assertEquals(backup.text("recoverySlotBodyHex"), recoveryBody.hex())
        assertEquals(180, recoveryBody.size)

        val header = BackupHeader.v3(passwordBody, recoveryBody)
        assertEquals(backup.text("headerV3Hex"), header.hex())
        assertEquals(backup.get("headerV3Length").asInt, header.size)
        assertEquals(backup.text("headerV2EquivalentHex"), (BackupHeader.MAGIC_V2 + passwordBody).hex())
        // The writer (SPEC 4.7) turns the password wrap's v2 header and a recovery body into the vectors' v3 header.
        assertEquals(backup.text("headerV3Hex"), BackupHeader.withRecoverySlot(backup.bytes("headerV2EquivalentHex"), recoveryBody).hex())
        for (notV2 in listOf(header, BackupHeader.MAGIC_V1 + passwordBody, BackupHeader.MAGIC_V2)) {
            try { BackupHeader.withRecoverySlot(notV2, recoveryBody); fail() } catch (_: IllegalArgumentException) { }
        }
        // Both files are the header, then the same stream.
        val stream = backup.bytes("fileV3Hex").copyOfRange(header.size, backup.bytes("fileV3Hex").size)
        assertEquals(backup.text("fileV3Hex"), (header + stream).hex())
        assertEquals(backup.text("fileV2Hex"), (BackupHeader.MAGIC_V2 + passwordBody + stream).hex())
        // The recovery body refuses a kit ID that isn't its public key's.
        try { BackupHeader.recoveryBodyWith(keyset, kitPublic, key("other").bytes("kitIdHex"), ephemeral, ByteArray(12)); fail() }
        catch (_: IllegalArgumentException) { }
    }

    @Test fun theV3FileOpensWithThePasswordAndWithTheKitAndTheV2FileWithThePasswordOnly() {
        val fileV3 = backup.bytes("fileV3Hex")
        val fileV2 = backup.bytes("fileV2Hex")
        assertEquals(1_093, fileV3.size)
        assertEquals("ok", open(fileV3, withPassword = true))
        assertEquals("ok", open(fileV3, withPassword = false))
        assertEquals("ok", open(fileV2, withPassword = true))
        assertEquals("no-kit-slot", open(fileV2, withPassword = false))

        // The body is a stored ZIP of the vectors' vault.json.
        val keyset = BackupHeader.openWithKit(BackupHeader.parse(fileV3), mainKey)
        val data = DataInputStream(fileV3.inputStream()).also { BackupHeader.read(it) }
        ZipInputStream(BackupHeader.decryptingStream(keyset, data)).use { zip ->
            assertEquals("vault.json", zip.nextEntry?.name)
            assertEquals(backup.text("vaultJson"), zip.readBytes().toString(Charsets.UTF_8))
            assertNull(zip.nextEntry)
        }
    }

    @Test fun everyHeaderCaseGivesTheVectorsWordsAndMalformedOnesNeverRunArgon2id() {
        val cases = vectors.getAsJsonArray("headerCases").map { it.asJsonObject }
        assertEquals(17, cases.size)
        val wrong = cases.mapNotNull { case ->
            val file = case.bytes("fileHex")
            deriveCalls = 0
            val withPassword = open(file, withPassword = true)
            val argon2Runs = deriveCalls
            val withKit = open(file, withPassword = false)
            val malformed = case.text("withPassword") in setOf("invalid", "unsupported", "no-password-slot")
            when {
                withPassword != case.text("withPassword") || withKit != case.text("withMainKit") ->
                    "${case.text("note")}: vectors ${case.text("withPassword")}/${case.text("withMainKit")}, Android $withPassword/$withKit"
                malformed && argon2Runs != 0 -> "${case.text("note")}: Argon2id ran $argon2Runs times"
                !malformed && argon2Runs != 1 -> "${case.text("note")}: Argon2id ran $argon2Runs times"
                else -> null
            }
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    @Test fun aRandomRecoverySlotOpensWithItsKitOnly() {
        val main = key("main")
        val keyset = backup.bytes("keysetHex")
        val body = BackupHeader.recoveryBody(keyset, main.bytes("kitPublicHex"), main.bytes("kitIdHex"))
        assertFalse(body.contentEquals(backup.bytes("recoverySlotBodyHex")))
        val header = BackupHeader.parse(BackupHeader.v3(backup.bytes("passwordSlotBodyHex"), body))
        assertArrayEquals(keyset, BackupHeader.openWithKit(header, mainKey))
        val other = try { BackupHeader.openWithKit(header, key("other").bytes("keyHex")); null } catch (failure: BackupFormatException) { failure.failure }
        assertEquals(BackupHeader.Failure.DIFFERENT_KIT, other)
    }

    @Test fun anotherKitsSlotNamesTheFilesKitId() {
        val case = vectors.getAsJsonArray("headerCases").map { it.asJsonObject }.single { it.text("withMainKit") == "different-kit" }
        val failure = try { BackupHeader.openWithKit(BackupHeader.parse(case.bytes("fileHex")), mainKey); null }
        catch (failure: BackupFormatException) { failure }
        assertEquals(BackupHeader.Failure.DIFFERENT_KIT, failure?.failure)
        assertEquals(key("other").text("kitIdHex"), failure?.kitId?.hex())
        assertEquals("This backup needs the Recovery Kit with kit ID ${key("other").text("kitIdText")}.", failure?.message)
    }

    @Test fun aWrongPasswordIsStillAnAeadTagFailure() {
        val header = BackupHeader.parse(backup.bytes("fileV3Hex"))
        try { BackupHeader.openWithPassword(header, derive("not the vector password")); fail("opened") }
        catch (_: AEADBadTagException) { }
    }

    // ---- Versions 1 and 2: the same results and the same exceptions as before ----------------------------

    private val keyset get() = backup.bytes("keysetHex")
    private val stream get() = backup.bytes("fileV2Hex").copyOfRange(backup.bytes("headerV2EquivalentHex").size, backup.bytes("fileV2Hex").size)

    /** A format 1 file as 2.3.1 wrote it: no settings, associated data "PVLT0001", Argon2id LEGACY. */
    private fun fileV1(): ByteArray {
        val salt = ByteArray(16) { 3 }
        val nonce = ByteArray(12) { 5 }
        val wrappingKey = argon2(password, salt, BackupHeader.Settings.LEGACY)
        val wrapped = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(wrappingKey, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(BackupHeader.MAGIC_V1)
            doFinal(keyset)
        }
        return ByteArrayOutputStream().also { output ->
            java.io.DataOutputStream(output).apply {
                write(BackupHeader.MAGIC_V1); write(salt); write(nonce); writeInt(wrapped.size); write(wrapped); write(stream)
            }
        }.toByteArray()
    }

    @Test fun aFormat1FileOpensAsBefore() {
        val file = fileV1()
        val header = BackupHeader.parse(file)
        assertEquals(1, header.version)
        assertEquals(BackupHeader.Settings.LEGACY.bytes().hex(), header.password?.settings?.bytes()?.hex())
        assertNull(header.recovery)
        assertEquals("ok", open(file, withPassword = true))
        assertEquals("no-kit-slot", open(file, withPassword = false))
    }

    private fun readFailure(bytes: ByteArray): Throwable? = runCatching { BackupHeader.read(DataInputStream(bytes.inputStream())) }.exceptionOrNull()

    @Test fun versions1And2FailWithTheSameExceptionsAndMessagesAsBefore() {
        val v2 = backup.bytes("fileV2Hex")
        val v1 = fileV1()
        // A short read anywhere in a version 1 or 2 header is EOFException, as DataInputStream gives it.
        for (length in listOf(0, 7, 8, 19, 20, 35, 47, 51, 52, 100, 182)) {
            assertTrue("v2 cut at $length", readFailure(v2.copyOf(length)) is EOFException)
        }
        for (length in listOf(8, 23, 35, 39, 40, 100)) {
            assertTrue("v1 cut at $length", readFailure(v1.copyOf(length)) is EOFException)
        }
        assertEquals(183, backup.bytes("headerV2EquivalentHex").size)
        assertNull(readFailure(v2.copyOf(183)))
        // Settings outside the limits: "Invalid backup header", before the rest is read.
        val badSettings = v2.copyOf(20).also { it[8 + 1] = 0x7f }
        val settingsFailure = readFailure(badSettings)
        assertTrue(settingsFailure is IllegalArgumentException)
        assertEquals("Invalid backup header", settingsFailure?.message)
        // A wrapped length of 0 or over 128 KiB: "Invalid backup header".
        for (length in listOf(0, 128 * 1024 + 1, -1)) {
            val changed = v2.copyOf().also { java.nio.ByteBuffer.wrap(it, 48, 4).putInt(length) }
            assertEquals("v2 length $length", "Invalid backup header", readFailure(changed)?.message)
            val changedV1 = v1.copyOf().also { java.nio.ByteBuffer.wrap(it, 36, 4).putInt(length) }
            assertEquals("v1 length $length", "Invalid backup header", readFailure(changedV1)?.message)
        }
        // Another magic: the message the restore screens show today.
        for (magic in listOf("PVLT0000", "PVLT0004", "PK\u0003\u0004abcd")) {
            val failure = readFailure(magic.toByteArray(Charsets.ISO_8859_1) + v2.copyOfRange(8, v2.size))
            assertTrue(failure is IllegalArgumentException)
            assertEquals("Unsupported backup format. Update Nuvori to open it.", failure?.message)
        }
        // The stream starts right after the header, as before.
        val data = DataInputStream(v2.inputStream())
        BackupHeader.read(data)
        assertEquals(v2.size - 183, data.available())
    }

    @Test fun aVersion3ShortReadIsInvalidAtEveryLength() {
        val header = backup.bytes("headerV3Hex")
        for (length in 8 until header.size) {
            val failure = readFailure(header.copyOf(length))
            assertTrue("cut at $length", failure is BackupFormatException && failure.failure == BackupHeader.Failure.INVALID)
            assertEquals("Invalid backup header", failure?.message)
        }
        assertNull(readFailure(header))
    }

    @Test fun settingsFollowTheVaultsLimits() {
        assertTrue(BackupHeader.Settings(65_536, 3, 1).valid)
        assertTrue(BackupHeader.Settings(65_536, 64, 1).valid)
        assertFalse(BackupHeader.Settings(65_536, 2, 1).valid)
        assertFalse(BackupHeader.Settings(65_536, 65, 1).valid)
        assertFalse(BackupHeader.Settings(65_535, 3, 1).valid)
        assertFalse(BackupHeader.Settings(131_072, 3, 1).valid)
        assertFalse(BackupHeader.Settings(65_536, 3, 2).valid)
        assertFalse(BackupHeader.Settings(65_536, 3, 0).valid)
    }

    // ---- Stored keys and rewraps ----------------------------------------------------------------------

    @Test fun aStoredV3KeyMustBeOneWholeHeaderWithAPasswordSlot() {
        val header = backup.bytes("headerV3Hex")
        assertTrue(BackupHeader.isStorableV3(header))
        assertFalse("trailing byte", BackupHeader.isStorableV3(header + 0))
        assertFalse("cut short", BackupHeader.isStorableV3(header.copyOf(header.size - 1)))
        assertFalse("a v2 header", BackupHeader.isStorableV3(backup.bytes("headerV2EquivalentHex")))
        val recoveryOnly = vectors.getAsJsonArray("headerCases").map { it.asJsonObject }.single { it.text("note") == "recovery slot only" }
        val recoveryOnlyHeader = recoveryOnly.bytes("fileHex").copyOf(9 + 5 + 180)
        assertEquals(3, BackupHeader.parse(recoveryOnlyHeader).version)
        assertFalse("no password slot", BackupHeader.isStorableV3(recoveryOnlyHeader))
        assertTrue(BackupHeader.isV3(header))
        assertFalse(BackupHeader.isV3(backup.bytes("headerV2EquivalentHex")))
        assertFalse(BackupHeader.isV3(ByteArray(3)))
    }

    @Test fun aRewrapReplacesOnlyThePasswordSlotAndKeepsTheOthersInPlace() {
        val passwordBody = backup.bytes("passwordSlotBodyHex")
        val recoveryBody = backup.bytes("recoverySlotBodyHex")
        val header = BackupHeader.v3(passwordBody, recoveryBody)
        assertArrayEquals("the same body gives the same header", header, BackupHeader.withPasswordBody(header, passwordBody))

        val stronger = BackupHeader.passwordBody(keyset, BackupHeader.Settings(65_536, 4, 1), ByteArray(16) { 7 }, ByteArray(12) { 8 }, ByteArray(32) { 9 })
        val rewrapped = BackupHeader.withPasswordBody(header, stronger)
        assertArrayEquals("magic, count, type and the same length", header.copyOf(14), rewrapped.copyOf(14))
        val parsed = BackupHeader.parse(rewrapped)
        assertEquals(4, parsed.password?.settings?.iterations)
        assertArrayEquals(key("main").bytes("kitIdHex"), parsed.recovery?.kitId)
        assertArrayEquals("the recovery slot is kept byte for byte, last", recoveryBody,
            rewrapped.copyOfRange(rewrapped.size - recoveryBody.size, rewrapped.size))

        // An unknown slot in the middle stays in its place too.
        val withUnknown = vectors.getAsJsonArray("headerCases").map { it.asJsonObject }
            .single { it.text("note") == "unknown slot type 0x7f is skipped" }.bytes("fileHex")
        val unknownHeader = withUnknown.copyOf(9 + 5 + 175 + 5 + 4 + 5 + 180)
        assertTrue(BackupHeader.isStorableV3(unknownHeader))
        val rewrappedUnknown = BackupHeader.withPasswordBody(unknownHeader, stronger)
        val tail = unknownHeader.copyOfRange(9 + 5 + 175, unknownHeader.size)
        assertArrayEquals(tail, rewrappedUnknown.copyOfRange(rewrappedUnknown.size - tail.size, rewrappedUnknown.size))
        assertEquals(unknownHeader.size, rewrappedUnknown.size)

        try { BackupHeader.withPasswordBody(backup.bytes("headerV2EquivalentHex"), stronger); fail("rewrapped a v2 header as v3") }
        catch (_: IllegalArgumentException) { }
        try { BackupHeader.withPasswordBody(header, stronger + 0); fail("took a malformed password body") }
        catch (_: IllegalArgumentException) { }
    }
}
