package com.privatevault.app.lock

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.privatevault.app.sync.LockCodeRecord
import com.privatevault.app.sync.LockCodeRules
import com.privatevault.app.sync.LockKdf
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Argon2id with the app's own settings (PasswordCrypto.derive needs Android). */
internal val testLockKdf: LockKdf = { code, salt, iterations ->
    val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
        .withSalt(salt).withMemoryAsKB(LockCodeRules.MEMORY_KIB).withIterations(iterations).withParallelism(LockCodeRules.PARALLELISM).build()
    ByteArray(32).also { Argon2BytesGenerator().apply { init(params) }.generateBytes(String(code).toByteArray(Charsets.UTF_8), it) }
}

/** Every section of the vectors both apps hold, byte for byte the same file. */
class LockVectorsTest {
    private val vectors: JsonObject = JsonParser.parseString(
        requireNotNull(javaClass.classLoader?.getResource("sync-vectors/lock-code-v1.json")).readText()).asJsonObject
    private fun cases(name: String) = vectors.getAsJsonArray(name).map { it.asJsonObject }
    private fun JsonObject.text(key: String): String? = get(key)?.takeUnless { it.isJsonNull }?.asString
    private fun record(json: JsonObject) = LockCodeRules.parsePayload(
        JsonObject().apply { add("lockCode", json) }.toString().toByteArray(Charsets.UTF_8))
    /** A record that is on or off, all set at the same time. */
    private fun kept(state: String?, at: Long = 1000) = when (state) {
        "on" -> LockCodeRecord.on(4, true, at, ByteArray(16), 3, ByteArray(32))
        "off" -> LockCodeRecord.off(at)
        else -> null
    }
    private fun state(name: String) = when (name) { "on" -> LockState.ON; "off" -> LockState.OFF; else -> LockState.UNKNOWN }

    @Test fun theDocsHoldTheSameFile() {
        val docs = listOf(".", "..", "../..").map { File(it, "docs/lock/lock-code-v1.json") }.firstOrNull { it.exists() }
        if (docs != null) assertArrayEquals(docs.readBytes(),
            requireNotNull(javaClass.classLoader?.getResource("sync-vectors/lock-code-v1.json")).readBytes())
    }

    @Test fun constants() {
        assertEquals(vectors.text("feature"), LockCodeRules.FEATURE)
        assertEquals(vectors.text("entityType"), LockCodeRules.ENTITY_TYPE)
        assertEquals(vectors.text("label"), LockCodeRules.LABEL)
        assertEquals(vectors.text("mark"), LockRules.MARK)
        assertEquals("network", vectors.text("markField"))
        assertEquals(vectors.getAsJsonArray("lockableTypes").map { it.asString }, LockRules.TYPES.toList())
        assertEquals(vectors.get("wrongTries").asInt, LockRules.WRONG_TRIES)
        assertEquals(vectors.get("maxSetAtMs").asLong, LockCodeRules.MAX_SET_AT_MS)
    }

    @Test fun parse() {
        val all = cases("parse")
        assertTrue(all.size >= 28)
        all.forEach { case ->
            val name = case.text("name")
            val plaintext = requireNotNull(case.text("plaintext")).toByteArray(Charsets.UTF_8)
            if (!case.get("valid").asBoolean) {
                assertThrows(name, IllegalArgumentException::class.java) { LockCodeRules.parsePayload(plaintext) }
                assertNull(name, LockCodeRules.read("v", "v", true, plaintext))
                return@forEach
            }
            val record = LockCodeRules.parsePayload(plaintext)
            assertEquals(name, case.get("on").asBoolean to case.get("setAtMs").asLong, record.on to record.setAtMs)
            assertEquals(name, record, LockCodeRules.parsePayload(LockCodeRules.encodePayload(record)))
            // A delete, or a change under another ID, never counts.
            assertNull(LockCodeRules.read("v", "v", false, plaintext))
            assertNull(LockCodeRules.read("v", "other", true, plaintext))
            assertNotNull(LockCodeRules.read("v", "v", true, plaintext))
        }
    }

    @Test fun writesTheSharedWireShape() {
        cases("parse").filter { it.text("name") in setOf("four digits", "six digits, not scrambled", "off") }.forEach {
            val plaintext = requireNotNull(it.text("plaintext"))
            assertEquals(plaintext, LockCodeRules.encodePayload(LockCodeRules.parsePayload(plaintext.toByteArray())).toString(Charsets.UTF_8))
        }
        // Turned off, nothing of the code goes out.
        assertEquals("{\"lockCode\":{\"on\":false,\"setAtMs\":1000}}", LockCodeRules.encodePayload(LockCodeRules.parsePayload(
            requireNotNull(cases("parse").first { it.text("name") == "off ignores leftovers of a code" }.text("plaintext")).toByteArray()))
            .toString(Charsets.UTF_8))
    }

    @Test fun refusesBytesThatAreNotUtf8() {
        val good = requireNotNull(cases("parse").first().text("plaintext")).toByteArray(Charsets.UTF_8)
        assertThrows(IllegalArgumentException::class.java) { LockCodeRules.parsePayload(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + good) }
        assertThrows(IllegalArgumentException::class.java) { LockCodeRules.parsePayload(good + byteArrayOf(0xFF.toByte())) }
        assertThrows(IllegalArgumentException::class.java) { LockCodeRules.parsePayload(ByteArray(0)) }
    }

    @Test fun check() {
        cases("check").forEach { case ->
            val code = requireNotNull(case.text("code"))
            assertEquals(case.text("name"), case.get("matches").asBoolean,
                record(case.getAsJsonObject("record")).matches(code.toCharArray(), testLockKdf))
        }
        // What this app writes for the same code, salt and time is the same record.
        val first = cases("check").first().getAsJsonObject("record")
        assertEquals(record(first), LockCodeRules.create("2580".toCharArray(), true, 1000, ByteArray(16) { it.toByte() }, testLockKdf))
    }

    @Test fun current() = cases("current").forEach { case ->
        val candidates = case.getAsJsonArray("candidates").map { it.asJsonArray }.map {
            LockCodeRules.Candidate(it[0].asString, it[1].asString, requireNotNull(kept("on", it[2].asLong)))
        }
        val expected = case.text("current")
        assertEquals(case.text("name"), expected, LockCodeRules.current(candidates, case.text("manager"))?.hash)
        assertEquals(case.text("name"), expected, LockCodeRules.current(candidates.reversed(), case.text("manager"))?.hash)
    }

    @Test fun state() = cases("state").forEach { case ->
        listOf(true, false).forEach { manages ->
            assertEquals(case.text("name"), state(requireNotNull(case.text("state"))),
                LockCodeRules.state(LockCodeRules.effective(kept(case.text("current")), kept(case.text("kept")), manages)))
        }
    }

    @Test fun opens() = cases("opens").forEach { case ->
        val need = when (case.text("needs")) { "nothing" -> LockNeed.NOTHING; "code" -> LockNeed.CODE; else -> LockNeed.MASTER_PASSWORD }
        assertEquals(case.text("name"), need, LockRules.opens(requireNotNull(case.text("type")), requireNotNull(case.text("mark")),
            state(requireNotNull(case.text("state"))), case.get("wrong")?.asInt ?: 0))
    }

    @Test fun inherit() = cases("inherit").forEach { case ->
        assertEquals(case.text("name"), case.get("write").asBoolean, LockCodeRules.inherits(case.get("manages").asBoolean,
            case.get("transferPending").asBoolean, case.get("others").asInt, case.get("allAnnounced").asBoolean,
            kept(case.text("own")), kept(case.text("kept"))))
    }

    @Test fun merge() = cases("merge").forEach {
        assertEquals(it.text("result"), LockRules.merge(requireNotNull(it.text("mine")), requireNotNull(it.text("theirs"))))
    }

    @Test fun easy() = cases("easy").forEach {
        assertEquals(it.text("code"), it.get("easy").asBoolean, LockRules.isEasy(requireNotNull(it.text("code"))))
    }

    @Test fun aRecordNeverShowsItsSaltOrCheck() {
        val json = cases("check").first().getAsJsonObject("record")
        val record = record(json)
        listOf("salt", "check").forEach { assertFalse(record.toString().contains(requireNotNull(json.text(it)))) }
        assertEquals("LockCodeRecord(on=true)", record.toString())
    }
}
