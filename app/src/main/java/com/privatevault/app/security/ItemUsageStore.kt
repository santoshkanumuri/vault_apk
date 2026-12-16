package com.privatevault.app.security

import android.content.Context
import com.privatevault.app.sync.ItemUsageSyncRules
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors

/**
 * This device's usage record ([ItemUse] per id) and the records the other devices of the sync group shared
 * (protocol `item-usage-v1`, [ItemUsageSyncRules]), each in a [SealedFile]. Neither enters a backup. They hold ids,
 * counts and times only, so they can be written while the vault is locked: a keyboard suggestion is picked after
 * the picker has closed. Local writes run on one background thread, in order.
 *
 * [snapshot] adds up every device's uses, so "Most used", the order of suggestions and the use counts agree on
 * every device once they synced. The unlocked app publishes this device's record ([pendingPublish]).
 */
internal object ItemUsageStore {
    /** Keyboard picks already counted, so a fill event read twice counts once. */
    private const val MAX_EVENTS = 32
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "nuvori-usage").apply { isDaemon = true } }

    /**
     * This device's record. [changedAt] moves on every change; [publishedChange] is the [changedAt] that was last
     * published, at [publishedAt], with the reset [publishedReset].
     */
    private data class Record(
        val uses: Map<String, ItemUse>,
        val events: List<String>,
        val reset: ItemUsageSyncRules.Reset = ItemUsageSyncRules.Reset.NONE,
        val changedAt: Long = 0L,
        val publishedChange: Long = 0L,
        val publishedAt: Long = 0L,
        val publishedReset: String = "",
    )

    /** What the unlocked app publishes: this device's uses and reset, and the change it covers. */
    internal class Pending(val record: ItemUsageSyncRules.Record, val changedAt: Long)

    /** The group as usage totals need it: this device's ID and the active members. Null when not in a group. */
    internal class Group(val localDeviceId: String, val active: Set<String>)

    /** A peer's latest record and when it was written, for last-writer-wins between concurrent versions. */
    internal class PeerRecord(val record: ItemUsageSyncRules.Record, val occurredAt: String)

    /** Reads the group for [snapshot]. Tests replace it. */
    @Volatile internal var groupProvider: (Context) -> Group? = { com.privatevault.app.sync.ItemUsageSync.group(it) }

    private fun file(context: Context) = SealedFile(context, "item-usage", "nuvori_item_usage_v1", 256 * 1024)
    private fun peerFile(context: Context) = SealedFile(context, "peer-item-usage", "nuvori_peer_item_usage_v1", 2 * 1024 * 1024)

    /** One use of [id] now. Fire and forget: a failure only loses this one use. */
    fun record(context: Context, id: String) = recordAll(context, listOf(id))

    /**
     * One use of each of [ids] now, for example a passkey and the logins of the same account. Fire and forget.
     * The same id twice counts once.
     */
    fun recordAll(context: Context, ids: Collection<String>) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val distinct = ids.filter(String::isNotBlank).distinct()
        if (distinct.isEmpty()) return
        writer.execute {
            runCatching {
                update(app) { record ->
                    record.copy(uses = distinct.fold(record.uses) { uses, id -> ItemUsage.record(uses, id, now) },
                        changedAt = nextChange(record, now))
                }
            }
        }
    }

    /** A keyboard suggestion was picked. [eventKey] names that pick; a key seen before is not counted again. */
    fun recordKeyboardPick(context: Context, eventKey: String, id: String) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        writer.execute {
            runCatching {
                update(app) { record ->
                    if (eventKey in record.events) record
                    else record.copy(uses = ItemUsage.record(record.uses, id, now),
                        events = (record.events + eventKey).takeLast(MAX_EVENTS), changedAt = nextChange(record, now))
                }
            }
        }
    }

    /** Waits until every write sent so far is on disk. For tests. */
    fun awaitWrites() { writer.submit { }.get() }

    /**
     * "Reset use counts": forgets every use on this device and starts a new reset, which the other devices adopt
     * when they receive it, so their counts start again too. It runs after the writes sent so far, so none of them
     * comes back. Blocks until done: call off the main thread.
     */
    fun resetAll(context: Context) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        writer.submit {
            update(app) { record ->
                val reset = ItemUsageSyncRules.Reset(UUID.randomUUID().toString(), maxOf(now, record.reset.at + 1))
                record.copy(uses = emptyMap(), reset = reset, changedAt = nextChange(record, now))
            }
        }.get()
    }

    /**
     * A peer's record carried a newer reset: forget this device's uses and adopt it. Nothing happens when [reset] is
     * not newer than this device's own. Blocks until done.
     */
    fun adoptReset(context: Context, reset: ItemUsageSyncRules.Reset) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        writer.submit {
            update(app) { record ->
                if (!ItemUsageSyncRules.newer(reset, record.reset)) record
                else record.copy(uses = emptyMap(), reset = reset, changedAt = nextChange(record, now))
            }
        }.get()
    }

    /** This device's record when it is due to publish ([ItemUsageSyncRules.publishDue]), else null. */
    fun pendingPublish(context: Context, now: Long = System.currentTimeMillis()): Pending? {
        val record = runCatching { read(context.applicationContext) }.getOrNull() ?: return null
        if (!ItemUsageSyncRules.publishDue(record.changedAt, record.publishedChange, record.reset.id, record.publishedReset,
                record.publishedAt, now)) return null
        return Pending(ItemUsageSyncRules.Record(record.reset, ItemUsageSyncRules.payloadItems(record.uses, now)), record.changedAt)
    }

    /** [pending] was written as a change at [now]. Later uses stay due. Blocks until done. */
    fun markPublished(context: Context, pending: Pending, now: Long = System.currentTimeMillis()) {
        val app = context.applicationContext
        writer.submit {
            update(app) { it.copy(publishedChange = pending.changedAt, publishedAt = now, publishedReset = pending.record.reset.id) }
        }.get()
    }

    /** The peers' records, by device ID. An unreadable file reads as none. */
    @Synchronized fun peers(context: Context): Map<String, PeerRecord> = runCatching {
        val plain = peerFile(context.applicationContext).read() ?: return@runCatching emptyMap()
        val json = JSONObject(plain.toString(Charsets.UTF_8)).getJSONObject("devices")
        json.keys().asSequence().associateWith { device ->
            val peer = json.getJSONObject(device)
            PeerRecord(ItemUsageSyncRules.parsePayload(peer.getJSONObject("record").toString()), peer.getString("at"))
        }
    }.getOrDefault(emptyMap())

    /** Keeps [record] as [deviceId]'s latest, written at [occurredAt]. Throws when it can't be saved. */
    @Synchronized fun savePeer(context: Context, deviceId: String, record: ItemUsageSyncRules.Record, occurredAt: String) {
        val all = peers(context) + (deviceId to PeerRecord(record, occurredAt))
        val devices = JSONObject()
        all.forEach { (device, peer) ->
            devices.put(device, JSONObject().put("at", peer.occurredAt)
                .put("record", JSONObject(ItemUsageSyncRules.encodePayload(peer.record).toString(Charsets.UTF_8))))
        }
        peerFile(context.applicationContext).write(JSONObject().put("v", 1).put("devices", devices).toString().toByteArray(Charsets.UTF_8))
    }

    /**
     * Every device's uses together, as they are now ([ItemUsageSyncRules.combine]). Outside a sync group, this
     * device's own. Call off the main thread. An unreadable record reads as empty.
     */
    fun snapshot(context: Context): UsageSnapshot {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val local = runCatching { read(app) }.getOrDefault(Record(emptyMap(), emptyList()))
        val group = runCatching { groupProvider(app) }.getOrNull() ?: return UsageSnapshot(local.uses, now, local.uses)
        val peers = peers(app).mapValues { it.value.record }
        val total = ItemUsageSyncRules.combine(ItemUsageSyncRules.Record(local.reset, local.uses), peers, group.active, group.localDeviceId)
        val reset = ItemUsageSyncRules.current(peers.filterKeys { it in group.active && it != group.localDeviceId }.values.map { it.reset } + local.reset)
        return UsageSnapshot(total, now, if (local.reset == reset) local.uses else emptyMap())
    }

    /** A change time that always moves forward, even when the clock went back. */
    private fun nextChange(record: Record, now: Long) = maxOf(now, record.changedAt + 1)

    @Synchronized private fun update(context: Context, change: (Record) -> Record) {
        val record = change(runCatching { read(context) }.getOrDefault(Record(emptyMap(), emptyList())))
        write(context, record)
    }

    @Synchronized private fun read(context: Context): Record {
        val plain = file(context).read() ?: return Record(emptyMap(), emptyList())
        val json = JSONObject(plain.toString(Charsets.UTF_8))
        val items = json.getJSONObject("items")
        val uses = items.keys().asSequence().associateWith { id ->
            val value = items.getJSONArray(id)
            ItemUse(value.getDouble(0), value.getInt(1), value.getLong(2))
        }
        val events = json.optJSONArray("events")?.let { array -> (0 until array.length()).map(array::getString) }.orEmpty()
        val reset = json.optJSONObject("reset")?.let { ItemUsageSyncRules.Reset(it.getString("id"), it.getLong("at")) }
            ?: ItemUsageSyncRules.Reset.NONE
        // A record from before syncing (no "changedAt") counts as changed once, so its uses are shared.
        val changedAt = json.optLong("changedAt", if (uses.isEmpty()) 0L else 1L)
        return Record(uses, events, reset, changedAt, json.optLong("publishedChange", 0L), json.optLong("publishedAt", 0L),
            json.optString("publishedReset", ""))
    }

    private fun write(context: Context, record: Record) {
        val items = JSONObject()
        record.uses.forEach { (id, use) -> items.put(id, JSONArray().put(use.score).put(use.count).put(use.lastUsedAt)) }
        file(context).write(JSONObject().put("v", 2).put("items", items).put("events", JSONArray(record.events))
            .put("reset", JSONObject().put("id", record.reset.id).put("at", record.reset.at))
            .put("changedAt", record.changedAt).put("publishedChange", record.publishedChange)
            .put("publishedAt", record.publishedAt).put("publishedReset", record.publishedReset)
            .toString().toByteArray(Charsets.UTF_8))
    }
}
