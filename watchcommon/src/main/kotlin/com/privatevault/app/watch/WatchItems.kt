package com.privatevault.app.watch

/** A Data Layer item waiting on the watch: the phone that made it ([node]), its [path] and its bytes. */
class WatchItem(val node: String?, val path: String?, val data: ByteArray?)

/**
 * Reads the items waiting on the watch. After a move to a new phone the old phone's items can still be there, sealed
 * with a key this watch no longer has, so one item that can't be read never keeps the others from being read.
 */
object WatchItems {
    /**
     * Offers every waiting copy of the codes to [apply] and returns true when one was taken. The [paired] phone's copy
     * goes last, so it is the one that stays when two phones sent one the watch can read.
     */
    fun applySnapshots(items: List<WatchItem>, paired: String?, apply: (ByteArray) -> Boolean): Boolean {
        var applied = false
        items.filter { it.path == WatchSync.SNAPSHOT_PATH }.sortedBy { paired != null && it.node == paired }.forEach { item ->
            val data = item.data ?: return@forEach
            if (runCatching { apply(data) }.getOrDefault(false)) applied = true
        }
        return applied
    }

    /** The accent the [paired] phone sent, else one from any phone; null when there is none, for the default color. */
    fun accent(items: List<WatchItem>, paired: String?): String? =
        items.filter { it.path == WatchSync.APPEARANCE_PATH }.sortedByDescending { paired != null && it.node == paired }
            .firstNotNullOfOrNull { item -> item.data?.let(::parseWatchAppearance) }
}
