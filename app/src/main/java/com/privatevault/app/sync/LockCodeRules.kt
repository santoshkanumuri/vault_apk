package com.privatevault.app.sync

import com.google.gson.JsonObject
import com.privatevault.app.lock.LockState
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Argon2id with 64 MiB and one lane: the code, the salt and the passes to 32 bytes. */
internal typealias LockKdf = (code: CharArray, salt: ByteArray, iterations: Int) -> ByteArray

/**
 * The lock code as its managing device set it: on, how many digits, whether the keypad is scrambled, and a check value
 * that tells whether a code is right. It never holds the code. [toString] shows neither salt nor check.
 */
internal class LockCodeRecord private constructor(val on: Boolean, val digits: Int, val scramble: Boolean, val setAtMs: Long,
    private val salt: ByteArray, val iterations: Int, private val check: ByteArray) {

    /**
     * Whether [code] is the lock code. Takes one Argon2id run (64 MiB), so call it off the main thread; the values are
     * compared in constant time. The caller wipes [code].
     */
    fun matches(code: CharArray, kdf: LockKdf): Boolean {
        if (!on || !LockCodeRules.isCode(code, digits)) return false
        val tag = LockCodeRules.tag(code, salt, iterations, kdf)
        return try { MessageDigest.isEqual(tag, check) } finally { tag.fill(0) }
    }

    /** The same code with the keypad's scrambling changed at [setAtMs]. */
    fun withScramble(scramble: Boolean, setAtMs: Long): LockCodeRecord {
        require(on) { "The lock code is off" }
        return on(digits, scramble, setAtMs, salt, iterations, check)
    }

    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("on", on)
        if (on) {
            addProperty("digits", digits)
            addProperty("scramble", scramble)
        }
        addProperty("setAtMs", setAtMs)
        if (on) {
            addProperty("salt", Base64.getEncoder().encodeToString(salt))
            addProperty("memoryKib", LockCodeRules.MEMORY_KIB)
            addProperty("iterations", iterations)
            addProperty("parallelism", LockCodeRules.PARALLELISM)
            addProperty("check", Base64.getEncoder().encodeToString(check))
        }
    }

    override fun equals(other: Any?) = other is LockCodeRecord && other.on == on && other.digits == digits &&
        other.scramble == scramble && other.setAtMs == setAtMs && other.iterations == iterations &&
        other.salt.contentEquals(salt) && other.check.contentEquals(check)
    override fun hashCode() = setAtMs.hashCode() * 31 + digits
    override fun toString() = "LockCodeRecord(on=$on)"

    companion object {
        fun on(digits: Int, scramble: Boolean, setAtMs: Long, salt: ByteArray, iterations: Int, check: ByteArray): LockCodeRecord {
            require(digits in LockCodeRules.DIGITS && setAtMs in 0..LockCodeRules.MAX_SET_AT_MS && salt.size == LockCodeRules.SALT_BYTES &&
                iterations in LockCodeRules.MIN_ITERATIONS..LockCodeRules.MAX_ITERATIONS && check.size == LockCodeRules.CHECK_BYTES) {
                "Invalid lock code"
            }
            return LockCodeRecord(true, digits, scramble, setAtMs, salt.copyOf(), iterations, check.copyOf())
        }

        fun off(setAtMs: Long): LockCodeRecord {
            require(setAtMs in 0..LockCodeRules.MAX_SET_AT_MS) { "Invalid lock code" }
            return LockCodeRecord(false, 0, true, setAtMs, ByteArray(0), 0, ByteArray(0))
        }
    }
}

/**
 * Protocol `lock-code-v1` ([FEATURE]), shared with Windows: the lock code of chosen notes, questions and PINs, one for the
 * whole vault. Only the managing device sets it, as the sync schedule ([SyncScheduleRules]), and every device follows it.
 *
 * Entity type [ENTITY_TYPE], entity ID = the vault ID, always an upsert. Plaintext
 * `{"lockCode":{"on":true,"digits":4|6,"scramble":…,"setAtMs":T,"salt":…,"memoryKib":65536,"iterations":3..64,"parallelism":1,"check":…}}`
 * or `{"lockCode":{"on":false,"setAtMs":T}}`. check = HMAC-SHA256(Argon2id(digits, salt), [LABEL]). The vault ID isn't in
 * it, so the code outlives a lost managing device: each device keeps the last record that counted
 * ([com.privatevault.app.lock.LockCodeStore]) and a new managing device signs it again ([inherits]). An invalid change is
 * stored and ignored. Pure functions only, so the vectors (`sync-vectors/lock-code-v1.json`) test them on the JVM.
 */
internal object LockCodeRules {
    const val FEATURE = "lock-code-v1"
    const val ENTITY_TYPE = "lock_code"
    const val LABEL = "nuvori-lock-code-v1"
    val DIGITS: Set<Int> = setOf(4, 6)
    const val MEMORY_KIB = 65_536
    const val PARALLELISM = 1
    /** What this build writes, and the fewest passes it reads. */
    const val MIN_ITERATIONS = 3
    const val MAX_ITERATIONS = 64
    const val SALT_BYTES = 16
    const val CHECK_BYTES = 32
    const val MAX_SET_AT_MS = SyncScheduleRules.MAX_SET_AT_MS

    /** Exactly [digits] of the digits 0 to 9: other scripts' digits aren't a code. */
    fun isCode(code: CharArray, digits: Int): Boolean = code.size == digits && code.all { it in '0'..'9' }

    /** A record for a new [code] with a fresh random [salt]. One Argon2id run. The caller wipes [code]. */
    fun create(code: CharArray, scramble: Boolean, setAtMs: Long, salt: ByteArray, kdf: LockKdf): LockCodeRecord {
        require(code.size in DIGITS && isCode(code, code.size)) { "Choose 4 or 6 digits." }
        val tag = tag(code, salt, MIN_ITERATIONS, kdf)
        return try { LockCodeRecord.on(code.size, scramble, setAtMs, salt, MIN_ITERATIONS, tag) } finally { tag.fill(0) }
    }

    internal fun tag(code: CharArray, salt: ByteArray, iterations: Int, kdf: LockKdf): ByteArray {
        val key = kdf(code, salt, iterations)
        return try {
            Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(key, "HmacSHA256"))
                doFinal(LABEL.toByteArray(Charsets.UTF_8))
            }
        } finally { key.fill(0) }
    }

    /** The plaintext of a change, and of the kept record. It holds the check value: the caller wipes it. */
    fun encodePayload(record: LockCodeRecord): ByteArray =
        JsonObject().apply { add("lockCode", record.toJson()) }.toString().toByteArray(Charsets.UTF_8)

    /**
     * The record in a decrypted payload, read as strictly as Windows reads it ([SyncScheduleRules.parsePayload] has the
     * same rules). Extra keys are ignored, and so is everything but `on` and `setAtMs` when it is off. Anything else
     * throws [IllegalArgumentException].
     */
    fun parsePayload(plaintext: ByteArray): LockCodeRecord = try {
        val json = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(plaintext)).toString()
        require(!json.startsWith('\uFEFF'))
        val payload = SyncScheduleRules.strictObject(json)
        SyncScheduleRules.requireSound(payload)
        val body = payload.get("lockCode")
        require(body != null && body.isJsonObject)
        parse(body.asJsonObject)
    } catch (_: Exception) { throw IllegalArgumentException("Invalid lock code change") }

    private fun parse(body: JsonObject): LockCodeRecord {
        val setAtMs = requireNotNull(SyncScheduleRules.number(body, "setAtMs"))
        if (!flag(body, "on")) return LockCodeRecord.off(setAtMs)
        require(SyncScheduleRules.number(body, "memoryKib") == MEMORY_KIB.toLong() &&
            SyncScheduleRules.number(body, "parallelism") == PARALLELISM.toLong())
        val iterations = requireNotNull(SyncScheduleRules.number(body, "iterations"))
        val digits = requireNotNull(SyncScheduleRules.number(body, "digits"))
        require(iterations in MIN_ITERATIONS.toLong()..MAX_ITERATIONS.toLong() && digits in DIGITS.map(Int::toLong))
        return LockCodeRecord.on(digits.toInt(), flag(body, "scramble"), setAtMs, bytes(body, "salt", SALT_BYTES),
            iterations.toInt(), bytes(body, "check", CHECK_BYTES))
    }

    private fun flag(body: JsonObject, key: String): Boolean {
        val element = body.get(key)
        require(element != null && element.isJsonPrimitive && element.asJsonPrimitive.isBoolean)
        return element.asBoolean
    }

    private fun bytes(body: JsonObject, key: String, size: Int): ByteArray {
        val element = body.get(key)
        require(element != null && element.isJsonPrimitive && element.asJsonPrimitive.isString)
        val text = element.asString
        val decoded = Base64.getDecoder().decode(text)
        // Java accepts missing padding and set unused bits; the round trip refuses both, as Windows does.
        require(decoded.size == size && Base64.getEncoder().encodeToString(decoded) == text)
        return decoded
    }

    /** The record a stored change holds, or null when the change is invalid: a delete, another entity ID, a bad payload. */
    fun read(vaultId: String, entityId: String, upsert: Boolean, plaintext: ByteArray): LockCodeRecord? =
        if (!upsert || entityId != vaultId) null else runCatching { parsePayload(plaintext) }.getOrNull()

    /** A valid change held here, with its author (the change's device ID) and change hash. */
    class Candidate(val author: String, val hash: String, val record: LockCodeRecord)

    /**
     * The change that counts: the managing device's ([manager]) greatest `setAtMs`, then the greatest change hash. Never
     * another device's, a former managing device's or a removed one's, however new.
     */
    fun current(candidates: List<Candidate>, manager: String?): Candidate? =
        candidates.filter { manager != null && it.author == manager }
            .maxWithOrNull(compareBy<Candidate> { it.record.setAtMs }
                .then(Comparator { a, b -> SyncScheduleRules.utf8Compare(a.hash, b.hash) }))

    /**
     * The record this device goes by: the group's [current] one, else the one it [kept]. On the managing device
     * ([manages]) a kept record that is newer than its own change wins: it was set here while no other device was in the
     * group, or by the device that managed in between, and waits to be signed ([inherits]). On the others only
     * an "off" gives way to a newer kept code.
     */
    fun effective(current: LockCodeRecord?, kept: LockCodeRecord?, manages: Boolean): LockCodeRecord? = when {
        current == null -> kept
        waits(current, kept) && manages -> kept
        // The role came back to a device that had turned the code off long ago, and a later managing device set one: that
        // device signs the later one again as it hears of it. Until then its old "off" doesn't open anything here.
        !current.on && waits(current, kept) && kept?.on == true -> kept
        else -> current
    }

    private fun waits(own: LockCodeRecord?, kept: LockCodeRecord?): Boolean =
        kept != null && (own == null || kept.setAtMs > own.setAtMs)

    fun state(record: LockCodeRecord?): LockState = when {
        record == null -> LockState.UNKNOWN
        record.on -> LockState.ON
        else -> LockState.OFF
    }

    /**
     * Whether the managing device now signs the record it kept, unchanged: after it took over or was handed the role, or
     * once a device paired. [own]: its own change that counts. [others]: the other active devices.
     */
    fun inherits(manages: Boolean, transferPending: Boolean, others: Int, allAnnounced: Boolean, own: LockCodeRecord?,
        kept: LockCodeRecord?): Boolean = manages && !transferPending && others > 0 && allAnnounced && waits(own, kept)

    /** The time of a new choice: later than what is known here, even when this device's clock went back. */
    fun nextSetAt(nowMs: Long, vararg known: LockCodeRecord?): Long =
        SyncScheduleRules.nextSetAt(nowMs, known.mapNotNull { it?.setAtMs }.maxOrNull())

    /** Which other devices must update before the lock code can be used; null when none. */
    fun waitingLine(devices: List<String>): String? = when (devices.size) {
        0 -> null
        1 -> "Update Nuvori on ${devices[0]} to use the lock code."
        2 -> "Update Nuvori on ${devices[0]} and ${devices[1]} to use the lock code."
        else -> "Update Nuvori on your other ${devices.size} devices to use the lock code."
    }

    /** The other active devices ([otherActive]) that didn't announce [FEATURE], by device ID. */
    fun devicesWithoutFeature(otherActive: List<String>, announced: Map<String, List<String>>): List<String> =
        otherActive.filter { FEATURE !in announced[it].orEmpty() }
}
