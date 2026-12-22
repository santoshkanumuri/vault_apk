package com.privatevault.app.photos

/** The photo viewer's plain rules, kept apart from the screen so they can be tested on their own. */
internal object ViewerRules {
    /**
     * The photo the viewer draws: the item's current record for [openId], or null (closed) when none is open or the
     * photo is gone. Looked up on every draw, because Rotate and Crop save the picture under a new file name.
     */
    fun <P> shown(photos: List<P>, openId: String?, id: (P) -> String): P? =
        if (openId == null) null else photos.firstOrNull { id(it) == openId }

    /** An edit starts only when none is [saving] and the picture on screen is still the photo's newest one. */
    fun mayEdit(saving: Boolean, shownFile: String, newestFile: String): Boolean = !saving && shownFile == newestFile
}
