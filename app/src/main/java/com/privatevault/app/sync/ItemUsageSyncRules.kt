package com.privatevault.app.sync


import com.privatevault.app.data.SyncMembershipEntity
import com.privatevault.app.data.SyncOperationEntity
import com.privatevault.app.security.ItemUsage
import com.privatevault.app.security.ItemUse
import org.json.JSONArray
import org.json.JSONObject

/**
 * Protocol `item-usage-v1` ([FEATURE]), shared with Windows (`item_usage_sync.rs`): how often each device used each
 * saved item, so "Most used" and use counts are the same on every device.
 *
 * - One record per device: entity type [ENTITY_TYPE], entity id = the author's own device ID (a device publishes
 *   only its own uses), always an upsert. A new version replaces the old one; history compaction drops the old ones.
 * - Plaintext `{"itemUsage":{"reset":{"id":"<id>","at":<ms>},"items":{"<item id>":[score,count,lastUsedAt]}}}`,
 *   encrypted like every entity. Ids, numbers and times only: no titles, accounts, sites or values.
 * - Totals ([combine]) add the records of the active members that share the current reset.
 * - Reset ("Reset use counts"): a device starts a new [Reset] (a random id and the time). The latest reset ([newer])
 *   wins everywhere: a device that receives a newer one clears its own uses and adopts it, and every record with
 *   an older reset counts for nothing. An offline device therefore can't bring old counts back.
 *
 * Pure functions only, so the shared vector file (`sync-vectors/item-usage-v1.json`) tests them on the JVM.
 */
internal object ItemUsageSyncRules {
    const val FEATURE = "item-usage-v1"
    const val ENTITY_TYPE = "item_usage"
    /** The most items one record carries: the highest scores now. */
    const val MAX_ITEMS = 1000
    /** The most items a received record may hold. */
    const val MAX_RECEIVED_ITEMS = 2000
    /** A device publishes its uses at most this often, unless a reset waits. Uses are never urgent. */
    const val MIN_PUBLISH_MS = 15L * 60 * 1000
    private const val MAX_SCORE = 10_000_000.0
    /** 2100-01-01: a later time is not a real use. */
    private const val MAX_TIME = 4_102_444_800_000L
    private val RESET_ID = Regex("^[A-Za-z0-9-]{1,64}$")

    /** A reset of every device's counts. [NONE] means none ever happened. */
    data class Reset(val id: String, val at: Long) {
        companion object { val NONE = Reset("", 0L) }
    }

    /** One device's uses since [reset]. */
    data class Record(val reset: Reset, val items: Map<String, ItemUse>)

    /** True when [a] is later than [b]: by time, then by id, so every device picks the same one. */
    fun newer(a: Reset, b: Reset): Boolean = a.at > b.at || (a.at == b.at && a.id > b.id)

    /** The latest of [resets] and [NONE]. */
    fun current(resets: Iterable<Reset>): Reset = resets.fold(Reset.NONE) { best, next -> if (newer(next, best)) next else best }

    fun encodePayload(record: Record): ByteArray {
        val items = JSONObject()
        record.items.forEach { (id, use) -> items.put(id, JSONArray().put(use.score).put(use.count).put(use.lastUsedAt)) }
        return JSONObject().put("itemUsage", JSONObject()
            .put("reset", JSONObject().put("id", record.reset.id).put("at", record.reset.at))
            .put("items", items)).toString().toByteArray(Charsets.UTF_8)
    }

    /** A decrypted payload. Extra keys are ignored. Anything malformed throws [IllegalArgumentException]. */
    fun parsePayload(json: String): Record = try {
        val body = JSONObject(json).getJSONObject("itemUsage")
        val resetJson = body.getJSONObject("reset")
        val resetId = resetJson.get("id") as? String ?: throw IllegalArgumentException()
        val resetAt = (resetJson.get("at") as? Number)?.toLong()?.takeIf { (resetJson.get("at") as Number).toDouble() == it.toDouble() }
            ?: throw IllegalArgumentException()
        val reset = Reset(resetId, resetAt)
        require(if (resetId.isEmpty()) resetAt == 0L else RESET_ID.matches(resetId) && resetAt in 1..MAX_TIME)
        val itemsJson = body.getJSONObject("items")
        require(itemsJson.length() <= MAX_RECEIVED_ITEMS)
        val items = itemsJson.keys().asSequence().associateWith { id ->
            require(id.isNotBlank() && id.length <= 256 && id.none(Char::isISOControl))
            val value = itemsJson.getJSONArray(id)
            require(value.length() == 3)
            val score = (value.get(0) as? Number)?.toDouble() ?: throw IllegalArgumentException()
            val count = wholeNumber(value.get(1))
            val last = wholeNumber(value.get(2))
            require(score.isFinite() && score in 0.0..MAX_SCORE && count in 0..Int.MAX_VALUE.toLong() && last in 0..MAX_TIME)
            ItemUse(score, count.toInt(), last)
        }
        Record(reset, items)
    } catch (invalid: IllegalArgumentException) { throw invalid }
    catch (_: Exception) { throw IllegalArgumentException("Invalid item usage change") }

    private fun wholeNumber(value: Any?): Long {
        val number = value as? Number ?: throw IllegalArgumentException()
        val whole = number.toLong()
        require(number.toDouble() == whole.toDouble())
        return whole
    }

    /** The items a record carries: all of [uses], or the [MAX_ITEMS] highest scores at [now]. */
    fun payloadItems(uses: Map<String, ItemUse>, now: Long): Map<String, ItemUse> =
        if (uses.size <= MAX_ITEMS) uses
        else uses.entries.sortedWith(compareByDescending<Map.Entry<String, ItemUse>> { ItemUsage.decayed(it.value.score, now - it.value.lastUsedAt) }
            .thenBy { it.key }).take(MAX_ITEMS).associate { it.key to it.value }

    /**
     * The uses of every device together: this device's [local] record and the [peers] records of the active members
     * ([active]) that share the current reset. Per item: the counts add up, the last use is the latest, and the
     * scores add up as they weigh at that latest use, so the total decays like one record.
     */
    fun combine(local: Record, peers: Map<String, Record>, active: Set<String>, localDeviceId: String): Map<String, ItemUse> {
        val counted = peers.filterKeys { it in active && it != localDeviceId }
        val reset = current(counted.values.map { it.reset } + local.reset)
        val records = (listOf(local) + counted.values).filter { it.reset == reset }
        val total = HashMap<String, ItemUse>()
        for (record in records) for ((id, use) in record.items) {
            val before = total[id]
            total[id] = if (before == null) use else {
                val last = maxOf(before.lastUsedAt, use.lastUsedAt)
                ItemUse(ItemUsage.decayed(before.score, last - before.lastUsedAt) + ItemUsage.decayed(use.score, last - use.lastUsedAt),
                    (before.count.toLong() + use.count).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), last)
            }
        }
        return total
    }

    /**
     * True when this device may write its usage record: it is an active member, it has another active member, and
     * every other active member announced [FEATURE] (a released build sets aside an unknown entity type and then
     * stops that author's later changes). Drive progress files announce features too.
     */
    fun gateOpen(localDeviceId: String, members: List<SyncMembershipEntity>, peerFeatures: Map<String, List<String>>): Boolean {
        val active = members.filter { it.status == MemberStatus.ACTIVE.name }
        if (active.none { it.deviceId == localDeviceId }) return false
        val others = active.filter { it.deviceId != localDeviceId }
        return others.isNotEmpty() && others.all { FEATURE in peerFeatures[it.deviceId].orEmpty() }
    }

    /**
     * Whether a change publishes now: something changed since the last record ([changedAt] differs from
     * [publishedChange]), and either a reset waits to go out or [MIN_PUBLISH_MS] passed since [publishedAt].
     */
    fun publishDue(changedAt: Long, publishedChange: Long, resetId: String, publishedReset: String, publishedAt: Long, now: Long): Boolean =
        changedAt != publishedChange && (resetId != publishedReset || now - publishedAt >= MIN_PUBLISH_MS || now < publishedAt)

    /**
     * How an incoming record meets the stored one of its device. Only the device itself writes it, so a later version
     * applies; a concurrent one (a device restored from an old copy) goes by the later time, then the greater device.
     */
    fun decide(relation: VersionRelation, storedAt: String?, storedDevice: String?, incomingAt: String, incomingDevice: String): AppearanceOutcome =
        when (relation) {
            VersionRelation.BEFORE, VersionRelation.EQUAL -> AppearanceOutcome.OBSOLETE
            VersionRelation.AFTER -> AppearanceOutcome.APPLY
            else -> if (AppearanceSyncRules.incomingWins(storedAt, storedDevice, incomingAt, incomingDevice)) AppearanceOutcome.APPLY
                else AppearanceOutcome.OBSOLETE
        }

    /**
     * The newest record of each device in a history of [operations]: of its changes no other change includes, the last
     * writer. Used when a device joins from a snapshot and has applied none of them.
     */
    fun currentByDevice(operations: List<SyncOperationEntity>): Map<String, SyncOperationEntity> =
        operations.filter { it.entityType == ENTITY_TYPE && it.kind == "upsert" && it.entityId == it.deviceId }
            .groupBy { it.entityId }
            .mapValues { (_, ops) ->
                val candidates = ops.map { it to RecordVersion.parse(it.recordVersionJson) }
                candidates.filter { (_, version) -> candidates.none { (_, other) -> version.relationTo(other) == VersionRelation.BEFORE } }
                    .map { it.first }.reduce { best, next ->
                        if (AppearanceSyncRules.incomingWins(best.occurredAtUtc, best.deviceId, next.occurredAtUtc, next.deviceId)) next else best
                    }
            }
}
