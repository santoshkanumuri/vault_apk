package com.privatevault.wear

import android.content.Intent
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.privatevault.app.watch.WatchItem
import com.privatevault.app.watch.WatchItems
import com.privatevault.app.watch.WatchLink
import com.privatevault.app.watch.WatchStatus
import com.privatevault.app.watch.WatchSync
import com.privatevault.app.watch.parseWatchAppearance
import com.privatevault.app.watch.parseWatchSurface
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.util.concurrent.TimeUnit

class WatchSyncService : WearableListenerService() {
    override fun onRequest(nodeId: String, path: String, request: ByteArray): com.google.android.gms.tasks.Task<ByteArray>? {
        if (path == WatchSync.PROBE_PATH) return Tasks.forResult(byteArrayOf((if (request.isEmpty() && WatchStore.get(this).isSecure()) 1 else 0).toByte()))
        if (path == WatchSync.SNAPSHOT_PATH) {
            val store = WatchStore.get(this)
            val applied = runCatching { store.delivering { store.apply(request) } }.getOrDefault(false)
            // Also when it wasn't: a watch that lost its screen lock has just erased its codes.
            updated()
            PhoneLink.confirm(this)
            return Tasks.forResult(byteArrayOf((if (applied) 1 else 0).toByte()))
        }
        if (path != WatchSync.PAIR_PATH) return null
        val store = WatchStore.get(this)
        // M-02: only the phone that paired this watch may replace the pairing while it is connected.
        val pinned = store.pairedNode()
        if (pinned != null && pinned != nodeId) {
            val connected = runCatching {
                Tasks.await(Wearable.getNodeClient(this).connectedNodes, 10, TimeUnit.SECONDS).map { it.id }.toSet()
            }.getOrNull()
            // When the watch can't tell which phones are connected, it keeps its pairing.
            if (connected == null || !WatchSync.mayPair(pinned, nodeId, connected)) {
                return Tasks.forResult(byteArrayOf(WatchSync.PAIR_OTHER_PHONE))
            }
        }
        val key = ByteArray(32)
        val accepted = try {
            val stream = DataInputStream(ByteArrayInputStream(request))
            val vaultId = stream.readUTF()
            stream.readFully(key)
            require(stream.available() == 0)
            store.delivering {
                store.pair(vaultId, key, nodeId)
                // A queued DataItem can arrive before the pairing message.
                runCatching {
                    val items = Tasks.await(Wearable.getDataClient(this).dataItems, 10, TimeUnit.SECONDS)
                    try { WatchItems.applySnapshots(items.map { WatchItem(it.uri.host, it.uri.path, it.data) }, nodeId, store::apply) }
                    finally { items.release() }
                }
            }
            updated()
            true
        } catch (_: Exception) {
            false
        } finally { key.fill(0) }
        return Tasks.forResult(byteArrayOf((if (accepted) 1 else 0).toByte()))
    }

    override fun onDataChanged(events: DataEventBuffer) {
        val store = WatchStore.get(this)
        var changed = false
        var copy = false
        events.forEach { event ->
            val data = if (event.type == DataEvent.TYPE_DELETED) null else event.dataItem.data ?: return@forEach
            when (event.dataItem.uri.path) {
                WatchSync.SNAPSHOT_PATH -> if (data != null) {
                    copy = true
                    runCatching { store.delivering { store.apply(data) } }
                }
                WatchLink.STATUS_PATH -> {
                    // Another phone's word says nothing about this watch's codes.
                    val paired = store.pairedNode()
                    if (paired != null && paired != event.dataItem.uri.host) return@forEach
                    val status = data?.let { WatchStatus.parse(it) ?: return@forEach }
                    if (store.setStatus(status)) changed = true
                }
                WatchSync.APPEARANCE_PATH -> {
                    val accent = data?.let { parseWatchAppearance(it) ?: return@forEach }
                    if (store.setAppearance(accent, data?.let(::parseWatchSurface))) changed = true
                }
                // Other paths stay ignored, so older phones and watches keep working.
            }
        }
        // After any copy: a watch that lost its screen lock has just erased its codes.
        if (changed || copy) updated()
        // Also when the copy couldn't be used, so the phone learns that this watch still has the one before.
        if (copy) PhoneLink.confirm(this)
    }

    /** The open app and the Tile show what changed. */
    private fun updated() {
        sendBroadcast(Intent(ACTION_UPDATED).setPackage(packageName))
        WatchTile.update(this)
    }

    companion object { const val ACTION_UPDATED = "com.privatevault.wear.CODES_UPDATED" }
}
