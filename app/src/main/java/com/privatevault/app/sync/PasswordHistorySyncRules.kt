package com.privatevault.app.sync

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.privatevault.app.data.SyncOperationEntity
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Protocol `password-history-v1` ([SyncFeatures.PASSWORD_HISTORY]), shared with Windows (`password_history_sync.rs`):
 * the earlier passwords of each login (Previous passwords), the same on every device.
 *
 * - Entity type [ENTITY_TYPE], one entity per login. Entity id: [entityId], an HMAC of the login's id under the
 *   group's content key, because entity ids travel in plain text.
 * - Upsert plaintext `{"passwordHistory":{"entryId","clearedAt","passwords":[{"password","replacedAt"}]}}`. There is no
 *   delete. Every field is checked ([parsePayload]); an unreadable change (a delete too) is kept in its author's
 *   chain and ignored, so it never holds back that device's later changes.
 * - Never a conflict to review. Two values always merge the same way ([merge]): the later clear wins, the lists are
 *   joined, a password replaced at or before the clear goes, each password stays once with its latest time, and the
 *   [LIMIT] newest stay.
 * - A device writes a change only for something done on it (a password replaced there, a clear, a restore, a login
 *   deleted for good, or the list it kept before this version, once). A received value is merged and never sent
 *   back. Nothing is written for a login in Recently deleted; a login deleted for good gets a clear with an empty
 *   list, so the other devices drop its passwords too. A device keeps no list of a login it does not have.
 * - Clocks (SPEC-password-history-fixes.md): a replaced password is stamped [stampReplaced], a clear
 *   [stampClear]; a received value goes through [received] first.
 *
 * Pure functions only, so the shared vector file (`sync-vectors/password-history-v1.json`) tests them on the JVM.
 */
internal object PasswordHistorySyncRules {
    const val ENTITY_TYPE = "password_history"
    const val ID_PREFIX = "nuvori-sync-password-history-id-v1:"
    /** Previous passwords per login, as on this phone ([com.privatevault.app.data.PasswordHistoryEntry.LIMIT]). */
    const val LIMIT = 10
    const val MAX_PASSWORD_CHARS = 4096
    const val MAX_ENTRY_ID_CHARS = 128
    /** Times are Unix milliseconds that every platform holds exactly: 0 to 2^53 - 1. */
    const val MAX_TIME = (1L shl 53) - 1L
    /** How far ahead of this device's clock a received time may be: one day. */
    const val MAX_AHEAD = 86_400_000L
    private val INTEGER = Regex("-?(0|[1-9][0-9]{0,17})")

    data class Previous(val password: String, val replacedAt: Long)

    /** The earlier passwords of one login, and the time of its last clear (0: never cleared). */
    data class History(val clearedAt: Long = 0L, val passwords: List<Previous> = emptyList())

    /** The first 32 hex characters of HMAC-SHA256(content key, [ID_PREFIX] + entry id). */
    fun entityId(contentKey: ByteArray, entryId: String): String {
        require(contentKey.size == 32)
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(contentKey, "HmacSHA256")) }
        return mac.doFinal("$ID_PREFIX$entryId".toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }.take(32)
    }

    /** 1 to [MAX_ENTRY_ID_CHARS] code points, none of them a control character (Cc). */
    fun validEntryId(entryId: String): Boolean {
        val count = entryId.codePointCount(0, entryId.length)
        if (count !in 1..MAX_ENTRY_ID_CHARS) return false
        var index = 0
        while (index < entryId.length) {
            val point = entryId.codePointAt(index)
            if (Character.getType(point) == Character.CONTROL.toInt()) return false
            index += Character.charCount(point)
        }
        return true
    }

    /** Unsigned comparison of the UTF-8 bytes, as Rust and Python order strings. */
    private fun compareUtf8(a: String, b: String): Int {
        val x = a.toByteArray(Charsets.UTF_8)
        val y = b.toByteArray(Charsets.UTF_8)
        for (i in 0 until minOf(x.size, y.size)) {
            val difference = (x[i].toInt() and 0xff) - (y[i].toInt() and 0xff)
            if (difference != 0) return difference
        }
        return x.size - y.size
    }

    /**
     * The value every device settles on: passwords replaced at or before the clear go, each password stays once with
     * its latest time, newest first (then by the password's UTF-8 bytes), the [LIMIT] newest.
     */
    fun normalize(clearedAt: Long, passwords: List<Previous>): History {
        val latest = HashMap<String, Long>()
        passwords.filter { it.replacedAt > clearedAt }.forEach { item ->
            latest[item.password] = maxOf(latest[item.password] ?: Long.MIN_VALUE, item.replacedAt)
        }
        val sorted = latest.map { (password, at) -> Previous(password, at) }.sortedWith { a, b ->
            if (a.replacedAt != b.replacedAt) b.replacedAt.compareTo(a.replacedAt) else compareUtf8(a.password, b.password)
        }
        return History(clearedAt, sorted.take(LIMIT))
    }

    /** The merge of two values of one login. The order of the two does not matter; merging again changes nothing. */
    fun merge(a: History, b: History): History {
        val clearedAt = maxOf(a.clearedAt, b.clearedAt)
        return normalize(clearedAt, a.passwords + b.passwords)
    }

    /** The latest time a received value may hold at this device's clock [now]. */
    fun limit(now: Long): Long = if (now >= MAX_TIME - MAX_AHEAD) MAX_TIME else maxOf(now, 0L) + MAX_AHEAD

    /**
     * What this device takes from a received value at its clock [now]: the value's own clear applies first, then a
     * clear at or after [limit] is ignored and a password replaced after it is left out. So a device whose clock is far
     * ahead can neither wipe nor flood the other devices' lists.
     */
    fun received(history: History, now: Long): History {
        val limit = limit(now)
        val own = normalize(history.clearedAt, history.passwords)
        val clearedAt = if (own.clearedAt < limit) own.clearedAt else 0L
        return normalize(clearedAt, own.passwords.filter { it.replacedAt <= limit })
    }

    /** Whether a password a received entry change replaced at [at] stays here ([received]'s rule, and after the clear). */
    fun keepsReceived(at: Long, clearedAt: Long, now: Long): Boolean = at > clearedAt && at in 0..limit(now)

    /**
     * When a password replaced on this device at [now] counts as replaced: after this login's clear, even one stamped
     * ahead of this clock. So a clear never removes a password replaced on a device that had already received it.
     */
    fun stampReplaced(now: Long, clearedAt: Long): Long = minOf(maxOf(now, clearedAt + 1L, 0L), MAX_TIME)

    /**
     * When a clear of [passwords] counts: at the newest of them, never the clock. So it removes exactly what this device
     * shows, and no password replaced later on another device.
     */
    fun stampClear(clearedAt: Long, passwords: List<Previous>): Long =
        minOf(maxOf(clearedAt, passwords.maxOfOrNull { it.replacedAt } ?: 0L, 0L), MAX_TIME)

    /** What this device writes of its list: only passwords and times every receiver reads ([parseHistory]), the [LIMIT] newest. */
    fun writable(history: History): History =
        normalize(history.clearedAt.coerceIn(0L, MAX_TIME), history.passwords.filter {
            it.password.codePointCount(0, it.password.length) in 1..MAX_PASSWORD_CHARS && it.replacedAt in 0..MAX_TIME
        })

    /** The plaintext of one upsert. */
    fun payload(entryId: String, history: History): ByteArray {
        val list = JsonArray()
        history.passwords.forEach { item ->
            list.add(JsonObject().apply { addProperty("password", item.password); addProperty("replacedAt", item.replacedAt) })
        }
        val body = JsonObject().apply {
            addProperty("entryId", entryId)
            addProperty("clearedAt", history.clearedAt)
            add("passwords", list)
        }
        return JsonObject().apply { add("passwordHistory", body) }.toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * The login id and history of a decrypted upsert, as written (not merged). Extra keys are ignored and duplicates
     * are allowed. A missing field, a string or fraction where an integer belongs, a value out of range or more than
     * [LIMIT] passwords throws [IllegalArgumentException]: the change is kept and ignored.
     */
    fun parseHistory(json: String): Pair<String, History> {
        val result = try {
            val body = JsonParser.parseString(json).asJsonObject.getAsJsonObject("passwordHistory")
            fun primitive(obj: JsonObject, name: String): JsonPrimitive =
                requireNotNull(obj.get(name)?.takeIf { it.isJsonPrimitive }).asJsonPrimitive
            fun text(obj: JsonObject, name: String): String = primitive(obj, name).also { require(it.isString) }.asString
            // A JSON integer only: a string, a fraction or an exponent is refused.
            fun time(obj: JsonObject, name: String): Long {
                val value = primitive(obj, name)
                require(value.isNumber && INTEGER.matches(value.asString))
                return value.asString.toLong().also { require(it in 0..MAX_TIME) }
            }
            val entryId = text(body, "entryId")
            require(validEntryId(entryId))
            val clearedAt = time(body, "clearedAt")
            val list = requireNotNull(body.get("passwords")?.takeIf { it.isJsonArray }).asJsonArray
            require(list.size() <= LIMIT)
            val passwords = list.map { element ->
                require(element.isJsonObject)
                val item = element.asJsonObject
                val password = text(item, "password")
                require(password.codePointCount(0, password.length) in 1..MAX_PASSWORD_CHARS)
                Previous(password, time(item, "replacedAt"))
            }
            entryId to History(clearedAt, passwords)
        } catch (_: Exception) { throw IllegalArgumentException("Invalid previous passwords change") }
        return result
    }

    /** [parseHistory], and [entityId] must be the one of the login. */
    fun parsePayload(json: String, entityId: String, contentKey: ByteArray): Pair<String, History> {
        val parsed = parseHistory(json)
        require(entityId(contentKey, parsed.first) == entityId) { "Previous passwords id does not match its login" }
        return parsed
    }

    /** AAD of a change: `nuvori-sync-password_history-v1:<vaultId>:<mutationId>:<entityId>`. */
    fun aad(vaultId: String, mutationId: String, entityId: String) = "nuvori-sync-$ENTITY_TYPE-v1:$vaultId:$mutationId:$entityId"

    /** The pointwise maximum, so the next local write dominates every version seen here. */
    fun mergeVersions(local: RecordVersion, incoming: RecordVersion): RecordVersion = AppearanceSyncRules.merge(local, incoming)

    /** What a snapshot holds for one entity: the merge of every readable upsert, and the latest writer of the maximal ones. */
    data class Choice(val entityId: String, val operation: SyncOperationEntity, val entryId: String, val history: History)

    /**
     * Of each entity's readable upserts: their merge (older values too: a later value already holds them), with the
     * latest writer of the changes no other change includes. [read] decrypts one change, or throws for an unreadable
     * one (left out).
     */
    fun current(operations: List<SyncOperationEntity>, read: (SyncOperationEntity) -> Pair<String, History>): List<Choice> =
        operations.filter { it.entityType == ENTITY_TYPE && it.kind == "upsert" }.mapNotNull { operation ->
            runCatching { operation to read(operation) }.getOrNull()
        }.groupBy { it.first.entityId }.mapNotNull { (entityId, changes) ->
            val versions = changes.map { it.first to RecordVersion.parse(it.first.recordVersionJson) }
            val latest = versions.filter { (change, version) ->
                versions.none { (other, otherVersion) -> other.hash != change.hash && version.relationTo(otherVersion) == VersionRelation.BEFORE }
            }.map { it.first }.reduceOrNull { a, b ->
                if (AppearanceSyncRules.incomingWins(a.occurredAtUtc, a.deviceId, b.occurredAtUtc, b.deviceId)) b else a
            } ?: return@mapNotNull null
            val history = changes.fold(History()) { merged, change -> merge(merged, change.second.second) }
            Choice(entityId, latest, changes.first().second.first, history)
        }

    /**
     * True when this device may write a previous-passwords change: it is an active member, it has another active
     * member, and every other active member announced [SyncFeatures.PASSWORD_HISTORY]. Released builds stop a
     * writer's chain at an unknown entity type, so one member without it keeps the gate closed.
     */
    fun gateOpen(localDeviceId: String, members: List<com.privatevault.app.data.SyncMembershipEntity>,
        peerFeatures: Map<String, List<String>>): Boolean {
        val active = members.filter { it.status == MemberStatus.ACTIVE.name }
        if (active.none { it.deviceId == localDeviceId }) return false
        val others = active.filter { it.deviceId != localDeviceId }
        return others.isNotEmpty() && others.all { SyncFeatures.PASSWORD_HISTORY in peerFeatures[it.deviceId].orEmpty() }
    }
}
