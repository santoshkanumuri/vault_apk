package com.privatevault.app.sync

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken

/**
 * Protocol `sync-schedule-v1` ([FEATURE]), shared with Windows: how often phones without Auto sync check for the
 * other devices in the background (15, 30 or 60 minutes, as [SyncWindows] windows), one setting for the whole vault.
 * Only the managing device changes it, as with the master password, and every device follows it.
 *
 * Entity type [ENTITY_TYPE], entity ID = the vault ID, always an upsert. Plaintext
 * `{"syncSchedule":{"everyWindows":N,"setAtMs":T}}` with N in [SyncWindows.EVERY_CHOICES] and T the UTC epoch ms the
 * managing device chose it, 0 <= T < 2^53. Extra keys are ignored; anything else makes the change invalid.
 * Applying a change writes nothing else: the value is read from the stored changes ([current]).
 *
 * Pure functions only, so the shared vector file (`sync-vectors/sync-schedule-v1.json`) tests them on the JVM.
 */
internal object SyncScheduleRules {
    const val FEATURE = "sync-schedule-v1"
    const val ENTITY_TYPE = "sync_schedule"
    /** Every window (15 minutes): the value before any change, and what devices on older builds keep. */
    const val DEFAULT_EVERY = 1
    /** Times stay below 2^53, so that every platform reads them exactly. */
    const val MAX_SET_AT_MS = (1L shl 53) - 1

    /** One choice of the managing device: wake for every [everyWindows]-th window, chosen at [setAtMs]. */
    data class Schedule(val everyWindows: Int, val setAtMs: Long) {
        init {
            require(everyWindows in SyncWindows.EVERY_CHOICES && setAtMs in 0..MAX_SET_AT_MS) { "Invalid sync schedule" }
        }
    }

    fun encodePayload(schedule: Schedule): ByteArray = JsonObject().apply {
        add("syncSchedule", JsonObject().apply {
            addProperty("everyWindows", schedule.everyWindows)
            addProperty("setAtMs", schedule.setAtMs)
        })
    }.toString().toByteArray(Charsets.UTF_8)

    /**
     * The schedule in a decrypted payload: one strict JSON object (no comments, single quotes, bare names or
     * trailing data), whose `syncSchedule` object holds `everyWindows` (1, 2 or 4) and `setAtMs`, both whole numbers
     * written plainly. Extra keys are ignored. Anything else throws [IllegalArgumentException], so the change is set aside.
     */
    fun parsePayload(json: String): Schedule = try {
        val body = strictObject(json).get("syncSchedule")
        require(body != null && body.isJsonObject)
        val schedule = body.asJsonObject
        val every = requireNotNull(number(schedule, "everyWindows"))
        val setAt = requireNotNull(number(schedule, "setAtMs"))
        require(every in SyncWindows.EVERY_CHOICES.map(Int::toLong))
        Schedule(every.toInt(), setAt)
    } catch (_: Exception) { throw IllegalArgumentException("Invalid sync schedule change") }

    /**
     * The schedule a stored change holds, or null when the change is invalid: a delete, an entity ID other than
     * [vaultId], or a payload [parsePayload] refuses.
     */
    fun read(vaultId: String, entityId: String, upsert: Boolean, json: String): Schedule? =
        if (!upsert || entityId != vaultId) null else runCatching { parsePayload(json) }.getOrNull()

    /** A valid schedule change held here, with its author (the change's device ID) and change hash. */
    data class Candidate(val author: String, val hash: String, val schedule: Schedule)

    /**
     * The change that counts: among the candidates whose author is [manager] (the managing device of the current
     * membership head), the greatest `setAtMs`, then the greatest change hash in UTF-8 byte order. Changes of any
     * other device, a former managing device included, never count. Null when there is none.
     */
    fun current(candidates: List<Candidate>, manager: String?): Candidate? =
        candidates.filter { manager != null && it.author == manager }
            .maxWithOrNull(compareBy<Candidate> { it.schedule.setAtMs }.then(Comparator { a, b -> utf8Compare(a.hash, b.hash) }))

    /**
     * How often phones wake, in windows: the [current] change's value, or else the value this device last saw as
     * current ([lastSeen]), or else [DEFAULT_EVERY].
     */
    fun currentEvery(candidates: List<Candidate>, manager: String?, lastSeen: Int?): Int =
        current(candidates, manager)?.schedule?.everyWindows
            ?: lastSeen?.takeIf { it in SyncWindows.EVERY_CHOICES } ?: DEFAULT_EVERY

    /**
     * The `setAtMs` of a new choice made at [nowMs]: later than the current one ([currentSetAtMs]) even when this
     * device's clock went back, so the newest choice always counts.
     */
    fun nextSetAt(nowMs: Long, currentSetAtMs: Long?): Long =
        maxOf(nowMs.coerceIn(0, MAX_SET_AT_MS), currentSetAtMs?.let { (it + 1).coerceAtMost(MAX_SET_AT_MS) } ?: 0L)

    /**
     * The managing device writes a change only when every other active member announced [FEATURE] (over Wi-Fi or in
     * its Drive progress file): an older build sets aside an unknown kind of change it can't read. The other active
     * members ([otherActive]) that did not, by device ID. [announced] maps a device ID to the features it announced.
     */
    fun devicesWithoutFeature(otherActive: List<String>, announced: Map<String, List<String>>): List<String> =
        otherActive.filter { FEATURE !in announced[it].orEmpty() }

    /** Minutes between checks for [every] windows. */
    fun minutes(every: Int): Long = every * SyncWindows.PERIOD_MS / 60_000

    private fun utf8Compare(a: String, b: String): Int {
        val x = a.toByteArray(Charsets.UTF_8)
        val y = b.toByteArray(Charsets.UTF_8)
        for (i in 0 until minOf(x.size, y.size)) {
            val diff = (x[i].toInt() and 0xff) - (y[i].toInt() and 0xff)
            if (diff != 0) return diff
        }
        return x.size - y.size
    }

    /** One JSON object and nothing after it, read strictly, as Windows reads it. */
    private fun strictObject(json: String): JsonObject {
        val reader = JsonReader(java.io.StringReader(json))
        reader.setStrictness(Strictness.STRICT)
        val body = JsonParser.parseReader(reader).asJsonObject
        require(reader.peek() == JsonToken.END_DOCUMENT)
        return body
    }

    /** A JSON integer written plainly (no sign, fraction or exponent), in 0..[MAX_SET_AT_MS]. */
    private fun number(body: JsonObject, key: String): Long? {
        val element: JsonElement = body.get(key) ?: return null
        if (!element.isJsonPrimitive || !element.asJsonPrimitive.isNumber) return null
        val text = element.asJsonPrimitive.asNumber.toString()
        if (!text.matches(Regex("0|[1-9][0-9]{0,15}"))) return null
        return text.toLong().takeIf { it <= MAX_SET_AT_MS }
    }
}
