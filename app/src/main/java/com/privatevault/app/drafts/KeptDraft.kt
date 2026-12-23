package com.privatevault.app.drafts

/**
 * The one place for an unsaved draft kept through a lock: its sealed bytes in memory, and the same in [file], so it
 * also survives the app being closed. A draft kept at a lock stays until the owner has answered "Restore unsaved
 * changes?" for it; until then [keep] refuses to write a newer one over it. Plain Kotlin, so plain JVM tests run it.
 *
 * Main thread only.
 */
internal class KeptDraft(private val file: SealedDraftFile) {
    private var sealed: ByteArray? = null
    /** [sealed] is only a copy of the editor that is still open, made when the app went to the background. */
    private var copy = false
    /** [find] ran since the last lock. Before that, an earlier draft may wait here or in the file. */
    private var looked = false
    /** [find] found a draft that the owner hasn't answered for. */
    private var found = false

    /** True while a draft from an earlier lock waits for its answer. */
    val waiting: Boolean get() = if (looked) found else !copy && stored() != null

    /** After an unlock: the draft to offer, or null when there is none. */
    fun find(): ByteArray? {
        if (!looked) {
            // A copy means the open editor is newer than the unlock, so nothing older was here ([keep]).
            if (!copy) sealed = stored()
            found = !copy && sealed != null
            looked = true
        }
        return sealed?.takeIf { found }
    }

    /**
     * Keeps [bytes]; [asCopy] when the editor stays open. [memoryOnly]: a locked item's text never goes to the file. False
     * when an earlier draft still waits for its answer.
     */
    fun keep(bytes: ByteArray, asCopy: Boolean, memoryOnly: Boolean = false): Boolean {
        if (waiting) return false
        sealed = bytes
        copy = asCopy
        // Without the file, the copy in memory still serves this run of the app.
        runCatching { if (memoryOnly) file.delete() else file.write(bytes) }
        return true
    }

    /** The item was locked after its draft was kept: the draft stays for this run of the app only. */
    fun leaveFile() { runCatching { file.delete() } }

    /** The vault locked: whatever is kept now waits for the next unlock. */
    fun locked() {
        copy = false
        looked = false
        found = false
    }

    /** Back in the app, still unlocked: a copy made for the background isn't needed. */
    fun dropCopy() {
        if (!copy) return
        copy = false
        sealed = null
        runCatching { file.delete() }
    }

    /** Deletes what is kept: the owner answered, or it must not come back. */
    fun forget() {
        sealed?.fill(0)
        sealed = null
        copy = false
        found = false
        runCatching { file.delete() }
    }

    private fun stored(): ByteArray? = sealed ?: runCatching { file.read() }.getOrNull()
}
