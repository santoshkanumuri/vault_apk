package com.privatevault.app.security

import com.google.crypto.tink.subtle.X25519
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.SecureRandom

/**
 * The Recovery Kit vectors (`recovery-kit/recovery-kit-v1.json`, a copy of `shared/recovery-kit/vectors.json`
 * from `gen_vectors.py`; Nuvori for Windows tests the same file in `recovery_kit.rs`; change them together):
 * the sections `gf32`, `keys`, `parse`, `localSlot` and `record`. [com.privatevault.app.backup.BackupHeaderTest]
 * covers `backup` and `headerCases`. Every case must pass.
 */
class RecoveryKitTest {
    private val vectors: JsonObject = JsonParser.parseString(
        requireNotNull(javaClass.classLoader?.getResource("recovery-kit/recovery-kit-v1.json")).readText(Charsets.UTF_8)).asJsonObject

    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    private fun JsonObject.bytes(name: String): ByteArray = hex(get(name).asString)
    private fun JsonObject.text(name: String): String = get(name).asString

    private fun key(name: String): JsonObject = vectors.getAsJsonArray("keys").map { it.asJsonObject }.single { it.text("name") == name }

    /** The vectors' word for what parsing [input] gives: the key's hex, or the failure. */
    private fun parseWord(input: String): String = try {
        RecoveryKit.parse(input).hex()
    } catch (failure: RecoveryKitException) {
        failure.failure.word
    }

    @Test fun theFileIsTheVersionThisCodeImplements() {
        assertEquals("nuvori-recovery-kit-vectors", vectors.text("format"))
        assertEquals(1, vectors.get("version").asInt)
        val limits = vectors.getAsJsonObject("limits")
        assertEquals(RecoveryKit.RECORD_BYTES, limits.get("recordBytes").asInt)
    }

    @Test fun gf32ProductsAndTheInverseOf3() {
        val gf = vectors.getAsJsonObject("gf32")
        assertEquals(gf.get("inverseOf3").asInt, RecoveryKit.INVERSE_OF_3)
        assertEquals(1, RecoveryKit.gmul(3, RecoveryKit.INVERSE_OF_3))
        val products = gf.getAsJsonArray("products")
        assertTrue(products.size() >= 6)
        products.forEach { element ->
            val (a, b, product) = element.asJsonArray.map { it.asInt }
            assertEquals("gmul($a, $b)", product, RecoveryKit.gmul(a, b))
            assertEquals("gmul($b, $a)", product, RecoveryKit.gmul(b, a))
        }
    }

    @Test fun everyKeyEncodesParsesAndDerivesAsTheVectorsSay() {
        val keys = vectors.getAsJsonArray("keys").map { it.asJsonObject }
        assertEquals(listOf("main", "other", "zeros", "ones", "counting"), keys.map { it.text("name") })
        keys.forEach { case ->
            val name = case.text("name")
            val key = case.bytes("keyHex")
            val symbols = RecoveryKit.symbols(key)
            assertEquals(name, case.getAsJsonArray("dataSymbols").map { it.asInt }, symbols.take(26))
            assertEquals(name, case.getAsJsonArray("checkSymbols").map { it.asInt }, symbols.drop(26))
            assertTrue(name, RecoveryKit.valid(symbols))
            assertEquals(name, case.text("text"), RecoveryKit.encode(key))
            assertEquals(name, case.text("keyHex"), RecoveryKit.parse(case.text("text")).hex())
            RecoveryKit.derive(key).use { kit ->
                assertEquals(name, case.text("kitPrivateHex"), kit.privateKey.hex())
                assertEquals(name, case.text("kitPublicHex"), kit.publicKey.hex())
                assertEquals(name, case.text("kitIdHex"), kit.id.hex())
                assertEquals(name, case.text("kitIdText"), RecoveryKit.kitIdText(kit.id))
                assertArrayEquals(name, kit.id, RecoveryKit.kitId(kit.publicKey))
            }
        }
    }

    @Test fun closingTheKitKeysWipesThePrivateKey() {
        val kit = RecoveryKit.derive(key("main").bytes("keyHex"))
        kit.close()
        assertTrue(kit.privateKey.all { it == 0.toByte() })
    }

    @Test fun everyValidSpellingParsesToTheMainKey() {
        val valid = vectors.getAsJsonObject("parse").getAsJsonArray("valid").map { it.asJsonObject }
        assertTrue(valid.size >= 9)
        val wrong = valid.mapNotNull { case ->
            val got = parseWord(case.text("input"))
            if (got == case.text("keyHex")) null else "${case.text("note")}: $got"
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    @Test fun everyInvalidInputGivesTheVectorsErrorWordAndNoInputInTheMessage() {
        val invalid = vectors.getAsJsonObject("parse").getAsJsonArray("invalid").map { it.asJsonObject }
        assertTrue(invalid.size >= 11)
        val wrong = invalid.mapNotNull { case ->
            val got = parseWord(case.text("input"))
            if (got == case.text("error")) null else "${case.text("note")}: vectors ${case.text("error")}, Android $got"
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
        invalid.forEach { case ->
            val input = case.text("input")
            val message = runCatching { RecoveryKit.parse(input) }.exceptionOrNull()?.message.orEmpty()
            // The message is a fixed sentence: no group of the typed text, and no character it named.
            input.split('-', '.', ' ').filter { it.length >= 3 }.forEach { group -> assertFalse(case.text("note"), group in message) }
            assertFalse(case.text("note"), "“" in message || "\"" in message)
        }
    }

    @Test fun parsingFollowsTheSpecsOrderOfChecks() {
        // Step 1 counts code points: 256 spaces are fine (too short), 257 are too long, and so are 129
        // characters outside the BMP (258 UTF-16 units, 129 code points, is under the limit: invalid character).
        assertEquals("too-short", parseWord(" ".repeat(256)))
        assertEquals("too-long", parseWord(" ".repeat(257)))
        assertEquals("invalid-character", parseWord("😀".repeat(129)))
        assertEquals("too-long", parseWord("😀".repeat(257)))
        // A lone surrogate is one code point, and not in the alphabet.
        assertEquals("invalid-character", parseWord("\uD83D"))
        // Characters are checked left to right, and more than 64 symbols stop the parse.
        assertEquals("invalid-character", parseWord("U" + "0".repeat(70)))
        assertEquals("too-long", parseWord("0".repeat(65) + "U"))
        assertEquals("too-long", parseWord("0".repeat(29)))
        // Full-width forms and the ideographic space fold before anything else.
        val main = key("main")
        val text = main.text("text")
        assertEquals(main.text("keyHex"), parseWord(text.replace("-", "　")))
        assertEquals(main.text("keyHex"), parseWord(text.replace("-", "－")))
        // Only ASCII letters are upper-cased: a full-width lower-case letter folds to ASCII first.
        assertEquals(main.text("keyHex"), parseWord(text.lowercase().map { if (it in 'a'..'z') (it.code + 0xFEE0).toChar() else it }.joinToString("")))
        // Other look-alikes stay invalid.
        assertEquals("invalid-character", parseWord(text.replaceFirst('7', 'И')))
    }

    @Test fun everyOneAndTwoSymbolChangeOfTheMainKeyIsRefused() {
        val counts = vectors.getAsJsonObject("parse").getAsJsonObject("exhaustiveCheck")
        val main = RecoveryKit.symbols(key("main").bytes("keyHex"))
        var singles = 0
        for (i in 0 until 28) for (value in 0 until 32) {
            if (value == main[i]) continue
            val changed = main.copyOf().also { it[i] = value }
            assertFalse(RecoveryKit.valid(changed))
            singles++
        }
        var doubles = 0
        for (i in 0 until 28) for (j in i + 1 until 28) for (a in 1 until 32) for (b in 1 until 32) {
            val changed = main.copyOf()
            changed[i] = changed[i] xor a
            changed[j] = changed[j] xor b
            if (RecoveryKit.valid(changed)) fail("accepted a change at $i and $j")
            doubles++
        }
        assertEquals(counts.get("singleChanges").asInt, singles)
        assertEquals(counts.get("doubleChanges").asInt, doubles)
    }

    @Test fun theLocalSlotSealsTheVaultKeyAsTheVectorsSay() {
        val slot = vectors.getAsJsonObject("localSlot")
        val main = key(slot.text("key"))
        val kitPublic = main.bytes("kitPublicHex")
        val kitId = main.bytes("kitIdHex")
        val ephemeral = slot.bytes("ephemeralPrivateHex")
        val ephemeralPublic = X25519.publicFromPrivate(ephemeral)
        assertEquals(slot.text("ephemeralPublicHex"), ephemeralPublic.hex())
        val shared = X25519.computeSharedSecret(ephemeral, kitPublic)
        assertEquals(slot.text("sharedSecretHex"), shared.hex())
        assertEquals(slot.text("hkdfSaltHex"), (ephemeralPublic + kitPublic).hex())
        assertEquals(slot.text("hkdfInfo"), String(RecoveryKit.Purpose.LOCAL.info, Charsets.US_ASCII))
        assertEquals(slot.text("wrappingKeyHex"), RecoveryKit.sealKey(shared, ephemeralPublic, kitPublic, RecoveryKit.Purpose.LOCAL).hex())
        val associatedData = RecoveryKit.localAssociatedData(kitId)
        assertEquals(slot.text("associatedDataHex"), associatedData.hex())

        val vaultKey = slot.bytes("vaultKeyHex")
        val sealed = RecoveryKit.sealWith(kitPublic, RecoveryKit.Purpose.LOCAL, vaultKey, associatedData, ephemeral, slot.bytes("nonceHex"))
        assertEquals(slot.text("sealedHex"), sealed.hex())
        assertEquals(slot.get("sealedLength").asInt, sealed.size)

        val mainPrivate = main.bytes("kitPrivateHex")
        assertArrayEquals(vaultKey, RecoveryKit.open(mainPrivate, RecoveryKit.Purpose.LOCAL, sealed, associatedData))
        assertNull("another kit", RecoveryKit.open(key("other").bytes("kitPrivateHex"), RecoveryKit.Purpose.LOCAL, sealed, associatedData))
        assertNull("the other purpose", RecoveryKit.open(mainPrivate, RecoveryKit.Purpose.BACKUP, sealed, associatedData))
        assertNull("other associated data", RecoveryKit.open(mainPrivate, RecoveryKit.Purpose.LOCAL, sealed, associatedData + 0))
        for (index in sealed.indices step 7) {
            val changed = sealed.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            assertNull("byte $index changed", RecoveryKit.open(mainPrivate, RecoveryKit.Purpose.LOCAL, changed, associatedData))
        }
        assertNull("too short", RecoveryKit.open(mainPrivate, RecoveryKit.Purpose.LOCAL, sealed.copyOf(60), associatedData))
        val lowOrder = ByteArray(32) + sealed.copyOfRange(32, sealed.size)
        assertNull("a low-order E", RecoveryKit.open(mainPrivate, RecoveryKit.Purpose.LOCAL, lowOrder, associatedData))
    }

    @Test fun aRandomSealOpensAndNeverRepeats() {
        val main = key("main")
        val plain = ByteArray(32) { it.toByte() }
        val ad = "ad".toByteArray()
        val first = RecoveryKit.seal(main.bytes("kitPublicHex"), RecoveryKit.Purpose.BACKUP, plain, ad, SecureRandom())
        val second = RecoveryKit.seal(main.bytes("kitPublicHex"), RecoveryKit.Purpose.BACKUP, plain, ad, SecureRandom())
        assertFalse(first.contentEquals(second))
        assertArrayEquals(plain, RecoveryKit.open(main.bytes("kitPrivateHex"), RecoveryKit.Purpose.BACKUP, first, ad))
        assertArrayEquals(plain, RecoveryKit.open(main.bytes("kitPrivateHex"), RecoveryKit.Purpose.BACKUP, second, ad))
        // A low-order kit public key is refused: Tink throws, or the shared secret is zero.
        try { RecoveryKit.seal(ByteArray(32), RecoveryKit.Purpose.BACKUP, plain, ad); fail("sealed to a low-order point") }
        catch (_: Exception) { }
    }

    @Test fun theRecordIsBuiltAndCheckedAsTheVectorsSay() {
        val vector = vectors.getAsJsonObject("record")
        val main = key(vector.text("key"))
        val slot = vectors.getAsJsonObject("localSlot")
        val vaultKey = vector.bytes("vaultKeyHex")
        val record = RecoveryKit.buildRecordWith(main.bytes("keyHex"), vaultKey, vector.get("createdAt").asLong,
            slot.bytes("ephemeralPrivateHex"), slot.bytes("nonceHex"))
        assertEquals(vector.text("recordHex"), record.hex())
        assertEquals(vector.get("length").asInt, record.size)
        assertEquals("as the vault_bootstrap preferences keep it", vector.text("recordBase64"), java.util.Base64.getEncoder().encodeToString(record))
        assertEquals(vector.text("macKeyHex"), RecoveryKit.recordMacKey(vaultKey).hex())
        assertEquals(vector.text("macHex"), record.copyOfRange(142, 174).hex())
        assertEquals(slot.text("sealedHex"), record.copyOfRange(50, 142).hex())

        val parsed = RecoveryKit.checkRecord(record, vaultKey)
        assertEquals(main.text("kitIdHex"), parsed.kitId.hex())
        assertEquals(main.text("kitPublicHex"), parsed.kitPublic.hex())
        assertEquals(vector.get("createdAt").asLong, parsed.createdAt)
        assertEquals(1_796_083_200_000L, RecoveryKit.readRecord(record).createdAt)

        val withOtherKey = try { RecoveryKit.checkRecord(record, vector.bytes("otherVaultKeyHex")); "ok" }
        catch (failure: RecoveryKitException) { failure.failure.word }
        assertEquals(vector.text("verifyWithOtherVaultKey"), withOtherKey)
        assertEquals("invalid-record", withOtherKey)
    }

    @Test fun aRandomRecordOpensWithItsKitOnly() {
        val main = key("main").bytes("keyHex")
        val vaultKey = ByteArray(32).also(SecureRandom()::nextBytes)
        val record = RecoveryKit.buildRecord(main, vaultKey, 1L)
        assertEquals(RecoveryKit.RECORD_BYTES, record.size)
        assertArrayEquals(vaultKey, RecoveryKit.openRecord(record, main))
        val other = try { RecoveryKit.openRecord(record, key("other").bytes("keyHex")); null } catch (failure: RecoveryKitException) { failure }
        assertNotNull(other)
        assertEquals(RecoveryKit.Failure.DIFFERENT_KIT, other!!.failure)
        assertTrue("the message names the device's kit", "H9GV-E757" in other.message.orEmpty())
    }

    /** SPEC 5.1 in order: parse the text, then the record's steps, then a stand-in database open. */
    private fun unlock(record: ByteArray, input: String, vaultKey: ByteArray): String {
        val key = try { RecoveryKit.parse(input) } catch (failure: RecoveryKitException) { return failure.failure.word }
        val candidate = try { RecoveryKit.openRecord(record, key) } catch (failure: RecoveryKitException) { return failure.failure.word }
        finally { key.fill(0) }
        return try { if (candidate.contentEquals(vaultKey)) "ok" else RecoveryKit.Failure.STALE_RECORD.word } finally { candidate.fill(0) }
    }

    @Test fun everyLockScreenCaseGivesTheVectorsWord() {
        val vector = vectors.getAsJsonObject("record")
        val cases = vector.getAsJsonArray("unlock").map { it.asJsonObject }
        assertEquals(setOf("ok", "different-kit", "invalid-record", "stale-record", "unsupported-record", "checksum"),
            cases.map { it.text("expected") }.toSet())
        val wrong = cases.mapNotNull { case ->
            val got = unlock(case.bytes("recordHex"), case.text("input"), vector.bytes("vaultKeyHex"))
            if (got == case.text("expected")) null else "${case.text("note")}: vectors ${case.text("expected")}, Android $got"
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
    }

    @Test fun aRecordIsReadInTheSpecsOrder() {
        val record = hex(vectors.getAsJsonObject("record").text("recordHex"))
        fun word(bytes: ByteArray) = try { RecoveryKit.readRecord(bytes); "ok" } catch (failure: RecoveryKitException) { failure.failure.word }
        assertEquals("invalid-record", word(ByteArray(0)))
        assertEquals("invalid-record", word(record.copyOf(4)))
        assertEquals("unsupported-record", word(record.copyOf(5).also { it[4] = 2 }))
        assertEquals("invalid-record", word("NVRX".toByteArray() + record.copyOfRange(4, 174)))
        assertEquals("invalid-record", word(record + 0))
        assertEquals("ok", word(record))
    }
}
