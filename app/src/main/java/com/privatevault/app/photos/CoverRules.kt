package com.privatevault.app.photos

/**
 * Covers in lists (LOOK-1, ESS-5): the photo the owner chose as an item's cover stands in for its letter tile in lists,
 * Search everything and the item's header. Only on this device, from the encrypted thumbnail; nothing new syncs.
 * Nuvori for Windows follows the same rules (`src/lib/covers.ts`).
 */
internal object CoverRules {
    /** The shorter edge a list picture is decoded to, in pixels: a 36 dp tile on a 3x screen. */
    const val EDGE_PX = 112

    /**
     * The item types (EntryType names) whose cover may show: notes, contact details and security questions. Logins
     * keep their website logos, cards their faces and codes their icons.
     */
    private val TYPES = setOf("NOTE", "AUTOFILL", "QUESTION")

    fun showsCover(typeName: String): Boolean = typeName in TYPES

    /**
     * The photo the owner set as the cover, or null. Only a photo marked as the cover counts, never simply the first
     * one, so an ID photo never turns up in a list unless it was chosen.
     */
    fun <P> cover(photos: List<P>, isCover: (P) -> Boolean): P? = photos.firstOrNull(isCover)

    /**
     * Whether a cover may show in lists on this device. Nuvori for Windows up to 2.5.6 made an item's first photo its
     * cover by itself, and that mark synced here, so a cover from before covers in lists may never have been chosen (an
     * ID scan in a note). A cover shows when its photo was added ([addedAt]) after this device first ran covers in lists
     * ([since]), or when the owner chose it on this device since then ([chosenHere]: Set as cover, or Show in lists).
     * Nuvori for Windows applies the same rule (`src-tauri/src/cover_thumbs.rs`).
     */
    fun listed(addedAt: Long, since: Long, chosenHere: Boolean): Boolean = chosenHere || addedAt >= since

    /**
     * The size to decode a [width] by [height] picture to, so that its shorter edge is [edge] pixels for a square crop.
     * Never larger than the picture itself.
     */
    fun decodeSize(width: Int, height: Int, edge: Int = EDGE_PX): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return width to height
        val shorter = minOf(width, height)
        if (shorter <= edge) return width to height
        val scale = edge.toDouble() / shorter
        return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
    }
}
