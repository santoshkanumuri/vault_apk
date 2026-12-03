package com.privatevault.app.security

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.SecureRandom

/**
 * The Recovery Kit's decisions ([RecoveryKitRules]) against the shared vectors (`recovery-kit/recovery-kit-v1.json`):
 * the lock screen's steps, the checks at every unlock, the kit match rule for Drive keys, which changes delete old
 * backups, the type-back, Check my kit, and what a screen may show about a typed key.
 */
class RecoveryKitRulesTest {
    private val vectors: JsonObject = JsonParser.parseString(
        requireNotNull(javaClass.classLoader?.getResource("recovery-kit/recovery-kit-v1.json")).readText(Charsets.UTF_8)).asJsonObject
    private val record: JsonObject = vectors.getAsJsonObject("record")

    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    private fun JsonObject.bytes(name: String): ByteArray = hex(get(name).asString)
    private fun JsonObject.text(name: String): String = get(name).asString
    private fun key(name: String): JsonObject = vectors.getAsJsonArray("keys").map { it.asJsonObject }.single { it.text("name") == name }

    private val vaultKey get() = record.bytes("vaultKeyHex")
    private val mainText get() = key("main").text("text")

    private fun word(block: () -> Unit): String = try { block(); "ok" } catch (failure: RecoveryKitException) { failure.failure.word }

    @Test fun everyLockScreenCaseGivesTheVectorsWordThroughTheAppsOwnSteps() {
        val cases = record.getAsJsonArray("unlock").map { it.asJsonObject }
        val wrong = cases.mapNotNull { case ->
            // The database stand-in of the vectors: it opens exactly with the vector's vault key.
            val got = word {
                RecoveryKitRules.unlock(case.text("input"), case.bytes("recordHex")) { candidate -> candidate.contentEquals(vaultKey) }.fill(0)
            }
            if (got == case.text("expected")) null else "${case.text("note")}: vectors ${case.text("expected")}, Android $got"
        }
        assertEquals(wrong.joinToString("\n"), emptyList<String>(), wrong)
        assertEquals(cases.size, 7)
    }

    @Test fun theLockScreenReturnsTheVaultKeyAndNeverOpensTheDatabaseBeforeTheRecordChecksOut() {
        var tried = 0
        val opened = RecoveryKitRules.unlock(mainText.lowercase(), record.bytes("recordHex")) { tried++; true }
        assertArrayEquals(vaultKey, opened)
        assertEquals(1, tried)
        // A typo, another kit or a damaged record never reaches the database.
        for (input in listOf("7HKW-5JJK-QWC0-P1KV-C82K-V4SH-68V7", key("other").text("text"))) {
            word { RecoveryKitRules.unlock(input, record.bytes("recordHex")) { tried++; true } }
        }
        word { RecoveryKitRules.unlock(mainText, record.bytes("recordHex").copyOf(100)) { tried++; true } }
        assertEquals(1, tried)
        // No record at all reads as damaged data, as a cut record does.
        assertEquals("invalid-record", word { RecoveryKitRules.unlock(mainText, null) { true } })
        // A database that doesn't open with the key: an earlier vault's record.
        assertEquals("stale-record", word { RecoveryKitRules.unlock(mainText, record.bytes("recordHex")) { false } })
        // A failing open is passed on as it is, and the key it got is wiped.
        var handed: ByteArray? = null
        try {
            RecoveryKitRules.unlock(mainText, record.bytes("recordHex")) { handed = it; throw IllegalStateException("disk") }
            fail()
        } catch (failure: IllegalStateException) { assertEquals("disk", failure.message) }
        assertTrue(handed!!.all { it == 0.toByte() })
    }

    @Test fun theDifferentKitFailureNamesTheDevicesKit() {
        val failure = try {
            RecoveryKitRules.unlock(key("other").text("text"), record.bytes("recordHex")) { true }; null
        } catch (failure: RecoveryKitException) { failure }
        assertEquals(RecoveryKit.Failure.DIFFERENT_KIT, failure?.failure)
        assertEquals(key("main").text("kitIdText"), RecoveryKit.kitIdText(requireNotNull(failure?.kitId)))
    }

    @Test fun theChecksAtUnlockKeepAGoodRecordAndANewerOneAndRemoveTheRest() {
        val good = record.bytes("recordHex")
        val kept = RecoveryKitRules.atUnlock(good, vaultKey)
        assertEquals(RecoveryKitRules.RecordAction.KEEP, kept.action)
        val kit = kept.device as RecoveryKitRules.DeviceKit.Kit
        assertEquals(key("main").text("kitIdHex"), kit.id.hex())
        assertEquals(key("main").text("kitPublicHex"), kit.publicKey.hex())
        assertEquals(record.get("createdAt").asLong, kit.createdAt)

        val none = RecoveryKitRules.atUnlock(null, vaultKey)
        assertEquals(RecoveryKitRules.RecordAction.NONE, none.action)
        assertSame(RecoveryKitRules.DeviceKit.None, none.device)

        // A newer record: kept, unusable, nothing in it read.
        val newer = RecoveryKitRules.atUnlock(good.copyOf().also { it[4] = 2 }, vaultKey)
        assertEquals(RecoveryKitRules.RecordAction.KEEP, newer.action)
        assertSame(RecoveryKitRules.DeviceKit.Unsupported, newer.device)
        assertSame(RecoveryKitRules.DeviceKit.Unsupported, RecoveryKitRules.atUnlock(byteArrayOf(0x4E, 0x56, 0x52, 0x4B, 9), vaultKey).device)

        // Another vault's record (the vectors' stale case), a changed byte, a bad magic or length: removed.
        val stale = record.getAsJsonArray("unlock").map { it.asJsonObject }.single { it.text("expected") == "stale-record" }.bytes("recordHex")
        for ((note, bad) in listOf("another vault" to stale, "other vault key" to good,
            "changed createdAt" to good.copyOf().also { it[12] = (it[12] + 1).toByte() },
            "changed public key" to good.copyOf().also { it[20] = (it[20] + 1).toByte() },
            "cut" to good.copyOf(173), "long" to good + 0, "magic" to "NVRX".toByteArray() + good.copyOfRange(4, 174),
            "empty" to ByteArray(0))) {
            val checkKey = if (note == "other vault key") record.bytes("otherVaultKeyHex") else vaultKey
            val check = RecoveryKitRules.atUnlock(bad, checkKey)
            assertEquals(note, RecoveryKitRules.RecordAction.REMOVE, check.action)
            assertSame(note, RecoveryKitRules.DeviceKit.None, check.device)
        }
    }

    @Test fun aDriveKeyIsUsedOnlyWhileItMatchesTheDevicesKit() {
        val main = hex(key("main").text("kitIdHex"))
        val other = hex(key("other").text("kitIdHex"))
        val kit = RecoveryKitRules.device(record.bytes("recordHex"), vaultKey)
        assertTrue(RecoveryKitRules.keyMatches(main, kit))
        assertFalse("a key for another kit", RecoveryKitRules.keyMatches(other, kit))
        assertFalse("a key made before the kit", RecoveryKitRules.keyMatches(null, kit))
        assertTrue("no kit, no slot", RecoveryKitRules.keyMatches(null, RecoveryKitRules.DeviceKit.None))
        assertFalse("a kit removed since the key was made", RecoveryKitRules.keyMatches(main, RecoveryKitRules.DeviceKit.None))
        // A record that 3.5 would remove gives no kit, so a key with a slot stops.
        assertFalse(RecoveryKitRules.keyMatches(main, RecoveryKitRules.device(record.bytes("recordHex"), record.bytes("otherVaultKeyHex"))))
        // A newer record matches whatever the key has.
        for (keyKitId in listOf(null, main, other)) assertTrue(RecoveryKitRules.keyMatches(keyKitId, RecoveryKitRules.DeviceKit.Unsupported))
    }

    @Test fun onlyAReplaceOrARemoveMakesOldBackupsGo() {
        val main = hex(key("main").text("kitIdHex"))
        val other = hex(key("other").text("kitIdHex"))
        val kit = RecoveryKitRules.device(record.bytes("recordHex"), vaultKey)
        assertFalse("first kit", RecoveryKitRules.oldKitGone(RecoveryKitRules.DeviceKit.None, main))
        assertFalse("nothing before, nothing after", RecoveryKitRules.oldKitGone(RecoveryKitRules.DeviceKit.None, null))
        assertTrue("replace", RecoveryKitRules.oldKitGone(kit, other))
        assertTrue("remove", RecoveryKitRules.oldKitGone(kit, null))
        assertFalse("the same kit added again", RecoveryKitRules.oldKitGone(kit, main))
        assertTrue(RecoveryKitRules.oldKitGone(RecoveryKitRules.DeviceKit.Unsupported, main))
    }

    @Test fun theTypeBackTakesTheWholeKeyInAnyFormAndTellsATypoFromAnotherKey() {
        val shown = key("main").bytes("keyHex")
        assertTrue(RecoveryKitRules.typedBackMatches(mainText, shown))
        assertTrue(RecoveryKitRules.typedBackMatches(mainText.lowercase().replace("-", " "), shown))
        assertTrue(RecoveryKitRules.typedBackMatches(mainText.replace("0", "O").replace("1", "l"), shown))
        assertFalse(RecoveryKitRules.typedBackMatches(key("other").text("text"), shown))
        assertEquals("checksum", word { RecoveryKitRules.typedBackMatches("7HKW-5JJK-QWC0-P1KV-C82K-V4SH-68V7", shown) })
        assertEquals("too-short", word { RecoveryKitRules.typedBackMatches(mainText.dropLast(1), shown) })
        assertEquals("too-short", word { RecoveryKitRules.typedBackMatches(key("main").text("kitIdText"), shown) })
    }

    @Test fun checkMyKitComparesWithTheOpenVaultAndWritesNothing() {
        val good = record.bytes("recordHex")
        val before = good.copyOf()
        val checked = RecoveryKitRules.check(mainText, good, vaultKey)
        assertEquals(key("main").text("kitIdHex"), checked.kitId.hex())
        assertEquals(record.get("createdAt").asLong, checked.createdAt)
        assertArrayEquals(before, good)
        assertEquals("different-kit", word { RecoveryKitRules.check(key("other").text("text"), good, vaultKey) })
        assertEquals("checksum", word { RecoveryKitRules.check("7HKW-5JJK-QWC0-P1KV-C82K-V4SH-68V7", good, vaultKey) })
        assertEquals("unsupported-record", word { RecoveryKitRules.check(mainText, good.copyOf().also { it[4] = 2 }, vaultKey) })
        assertEquals("invalid-record", word { RecoveryKitRules.check(mainText, null, vaultKey) })
        // The record opens, but to another vault's key than the open one.
        val stale = record.getAsJsonArray("unlock").map { it.asJsonObject }.single { it.text("expected") == "stale-record" }.bytes("recordHex")
        assertEquals("stale-record", word { RecoveryKitRules.check(mainText, stale, vaultKey) })
    }

    @Test fun aNewRecordWorksWithEveryRuleAndANewKitIsAnotherKit() {
        val random = SecureRandom()
        val vault = ByteArray(32).also(random::nextBytes)
        val first = ByteArray(16).also(random::nextBytes)
        val second = ByteArray(16).also(random::nextBytes)
        val firstRecord = RecoveryKit.buildRecord(first, vault, 5L)
        val secondRecord = RecoveryKit.buildRecord(second, vault, 6L)
        val firstKit = RecoveryKitRules.device(firstRecord, vault) as RecoveryKitRules.DeviceKit.Kit
        val secondKit = RecoveryKitRules.device(secondRecord, vault) as RecoveryKitRules.DeviceKit.Kit
        assertArrayEquals(vault, RecoveryKitRules.unlock(RecoveryKit.encode(first), firstRecord) { it.contentEquals(vault) })
        // After a replace, the old kit opens nothing here, and old Drive keys stop.
        assertEquals("different-kit", word { RecoveryKitRules.unlock(RecoveryKit.encode(first), secondRecord) { true } })
        assertFalse(RecoveryKitRules.keyMatches(firstKit.id, secondKit))
        assertTrue(RecoveryKitRules.oldKitGone(firstKit, secondKit.id))
        assertEquals(5L, RecoveryKitRules.check(RecoveryKit.encode(first), firstRecord, vault).createdAt)
    }

    @Test fun aScreenCanNameTheRefusedCharacterAndCountWhatWasTyped() {
        // The parse error itself stays the kind only; the field names the character from its own text.
        val failure = try { RecoveryKit.parse("UHKW-5JJK-QVC0-P1KV-C82K-V4SH-68V7"); null } catch (failure: RecoveryKitException) { failure }
        assertEquals(RecoveryKit.Failure.INVALID_CHARACTER, failure?.failure)
        assertFalse("U" in failure?.message.orEmpty())
        assertEquals("U", RecoveryKit.invalidCharacter("UHKW-5JJK"))
        assertEquals("U", RecoveryKit.invalidCharacter("uhkw"))
        assertEquals(".", RecoveryKit.invalidCharacter("7HKW.5JJK"))
        // After the full-width fold: a full-width U is named as U, a full-width letter that is used is fine.
        assertEquals("U", RecoveryKit.invalidCharacter("7H\uFF35W"))
        assertNull(RecoveryKit.invalidCharacter("\uFF17\uFF28 kw-o\u2013il"))
        assertEquals("\u00E9", RecoveryKit.invalidCharacter("7H\u00E9"))
        assertEquals("\uD83D\uDD11", RecoveryKit.invalidCharacter("7H\uD83D\uDD11"))
        // Every vectors case that fails as invalid-character has a character to name, and every valid case has none.
        val parse = vectors.getAsJsonObject("parse")
        parse.getAsJsonArray("invalid").map { it.asJsonObject }.forEach { case ->
            val named = RecoveryKit.invalidCharacter(case.text("input"))
            if (case.text("error") == "invalid-character") assertTrue(case.text("input"), named != null)
        }
        parse.getAsJsonArray("valid").map { it.asJsonObject }.forEach { case ->
            assertNull(case.text("input"), RecoveryKit.invalidCharacter(case.text("input")))
            assertEquals(case.text("input"), RecoveryKit.SYMBOLS, RecoveryKit.symbolCount(case.text("input")))
        }
        assertEquals(0, RecoveryKit.symbolCount(""))
        assertEquals(4, RecoveryKit.symbolCount("7hkw-"))
        assertEquals(8, RecoveryKit.symbolCount(key("main").text("kitIdText")))
        assertEquals(3, RecoveryKit.symbolCount("7U H.K"))
    }

    @Test fun aKeyFieldShowsTheCountWhileShortAndAProblemOnlyWhenThereIsOne() {
        val empty = RecoveryKitRules.typing("")
        assertEquals(0, empty.symbols); assertFalse(empty.ready); assertNull(empty.failure)
        // Still too short: the count only, never "too short" while the user is typing.
        val half = RecoveryKitRules.typing(mainText.take(17))
        assertEquals(14, half.symbols); assertFalse(half.ready); assertNull(half.failure)
        val whole = RecoveryKitRules.typing(" ${mainText.lowercase().replace("-", " ")} ")
        assertEquals(28, whole.symbols); assertTrue(whole.ready); assertNull(whole.failure); assertNull(whole.character)
        val refused = RecoveryKitRules.typing("7HKW-U")
        assertEquals(RecoveryKit.Failure.INVALID_CHARACTER, refused.failure)
        assertEquals("U", refused.character)
        assertEquals(4, refused.symbols)
        assertEquals(RecoveryKit.Failure.TOO_LONG, RecoveryKitRules.typing(mainText + "7").failure)
        // All 28 characters with one changed: the check symbols catch it.
        val typo = (if (mainText[0] == '7') "8" else "7") + mainText.drop(1)
        val checked = RecoveryKitRules.typing(typo)
        assertEquals(RecoveryKit.Failure.CHECKSUM, checked.failure)
        assertFalse(checked.ready)
        assertNull(checked.character)
    }

    @Test fun aMessageNamesOnlyACharacterThatCanBeSeen() {
        // Folded first, as parse sees it: a full-width U reads as U.
        assertEquals("U", RecoveryKitRules.shownInvalidCharacter("7HKW-\uFF35"))
        assertEquals("\u00E9", RecoveryKitRules.shownInvalidCharacter("7HK\u00E9"))
        assertEquals("\uD83D\uDD11", RecoveryKitRules.shownInvalidCharacter("7H\uD83D\uDD11"))
        // Unseen characters: the field still refuses them, and the message names none.
        listOf("7HKW\u200D", "7HKW\u0007", "7HKW\u2028", "7HK\u0301", "7HK\uD83D", "7HK\uE000").forEach { text ->
            assertEquals(RecoveryKit.Failure.INVALID_CHARACTER, RecoveryKitRules.typing(text).failure)
            assertNull(text, RecoveryKitRules.shownInvalidCharacter(text))
        }
        assertNull(RecoveryKitRules.shownInvalidCharacter(mainText))
    }
}
