package com.privatevault.app.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * unknown-types-v1: the changes this phone set aside because their item type is unknown here ([ItemTypes]),
 * kept in the sync folder (encrypted with the device key) so they can be counted while locked and applied after an
 * app update. The changes themselves stay in the sync history, untouched and relayed.
 *
 * [types]: the item types this phone read when the ledger was last written. When a newer app version reads more,
 * every listed change is tried again ([dueFor]). [retry]: a change waits for something else (its item, a photo,
 * a key), so the next pass tries again.
 */
internal data class SetAsideLedger(val vaultId: String, val types: Set<String>, val retry: Boolean, val items: List<Item>) {
    data class Item(val mutationId: String, val deviceId: String)

    /** True when the listed changes should be tried now. */
    fun dueFor(known: Set<String>): Boolean = items.isNotEmpty() && (retry || !types.containsAll(known))

    /** Per author, how many changes wait for an update. */
    fun counts(): Map<String, Long> = items.groupingBy { it.deviceId }.eachCount().mapValues { it.value.toLong() }

    /** Adds changes set aside since, once each, in the order they arrived. */
    fun plus(added: List<Item>): SetAsideLedger =
        copy(items = (items + added).distinctBy { it.mutationId }.take(MAX_ITEMS))

    /**
     * The list after a pass tried every listed change: [left] still wait, as do the changes [current] (the list as it
     * is now) gained meanwhile, from a join. The next pass tries again when something waits for what comes by itself
     * ([waiting]: an image, a linked item, a key), when changes were listed meanwhile, or when a photo or cover waits
     * for its item ([waitingForItem]) and something applied. Otherwise only an update tries again.
     */
    fun afterPass(known: Set<String>, left: List<Item>, waiting: Boolean, waitingForItem: Boolean, applied: Int,
        current: SetAsideLedger?): SetAsideLedger {
        val tried = items.mapTo(hashSetOf()) { it.mutationId }
        val meanwhile = current?.takeIf { it.vaultId == vaultId }?.items.orEmpty().filter { it.mutationId !in tried }
        return SetAsideLedger(vaultId, known, waiting || meanwhile.isNotEmpty() || (waitingForItem && applied > 0), left)
            .plus(meanwhile)
    }

    fun encode(): String = JSONObject().put("vaultId", vaultId).put("types", JSONArray(types.sorted()))
        .put("retry", retry)
        .put("items", JSONArray().apply { items.forEach { put(JSONObject().put("m", it.mutationId).put("d", it.deviceId)) } })
        .toString()

    companion object {
        /** A limit for the file, far above anything a mixed-version group writes. */
        const val MAX_ITEMS = 10_000

        fun empty(vaultId: String, known: Set<String>) = SetAsideLedger(vaultId, known, false, emptyList())

        /** Null when unreadable; the caller starts a new one. */
        fun parse(text: String): SetAsideLedger? = runCatching {
            val o = JSONObject(text)
            val types = o.getJSONArray("types")
            val items = o.getJSONArray("items")
            SetAsideLedger(o.getString("vaultId"), (0 until types.length()).mapTo(linkedSetOf()) { types.getString(it) },
                o.optBoolean("retry", false),
                (0 until items.length()).map { items.getJSONObject(it).let { item -> Item(item.getString("m"), item.getString("d")) } })
        }.getOrNull()
    }
}
