package com.privatevault.app.drafts

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer

/** One editor field in its text form, and whether it differs from what the editor first showed. */
internal class DraftField(val key: String, val current: String, val changed: Boolean) {
    constructor(key: String, current: String, initial: String) : this(key, current, current != initial)
}

/**
 * An unsaved editor draft as it is kept through a lock (review AND-3): the item it edits ([entryId], null for a new
 * item), the item type's name, every field in its text form, and which of them the person changed. [encode] is only
 * ever stored sealed by [DraftCipher]; it never goes to disk or to the system's saved state as plaintext.
 */
internal class EditorDraftData(
    val entryId: String?,
    val type: String,
    val fields: Map<String, String>,
    val changed: Set<String>,
    /** Photos added in the editor. They are not kept, so the restore offer says to add them again. */
    val photos: Int = 0,
) {
    /**
     * The fields to put back in the editor. On a saved item that still exists, only what the person changed, so the
     * edits land on the item as it is now, with anything another device changed meanwhile. On a new item, or one that
     * was deleted meanwhile (it then opens as a new item), every field.
     */
    fun fieldsToRestore(itemStillExists: Boolean): Map<String, String> =
        if (entryId != null && itemStillExists) fields.filterKeys { it in changed } else fields

    /** The plaintext for [DraftCipher.seal]. The caller wipes it after sealing. */
    fun encode(): ByteArray {
        val id = entryId?.toByteArray(Charsets.UTF_8)
        val typeBytes = type.toByteArray(Charsets.UTF_8)
        val pairs = fields.map { (key, value) ->
            Triple(key.toByteArray(Charsets.UTF_8), value.toByteArray(Charsets.UTF_8), key in changed)
        }
        try {
            val size = 1L + 1 + (id?.let { 4 + it.size } ?: 0) + 4 + typeBytes.size + 4 + 4 +
                pairs.sumOf { (key, value) -> 9L + key.size + value.size }
            require(size <= DraftCipher.MAX_PLAIN_BYTES) { "Draft too large to keep" }
            val out = ByteBuffer.allocate(size.toInt())
            out.put(VERSION.toByte())
            out.put((if (id != null) 1 else 0).toByte())
            id?.let { out.putInt(it.size).put(it) }
            out.putInt(typeBytes.size).put(typeBytes)
            out.putInt(photos.coerceAtLeast(0))
            out.putInt(pairs.size)
            pairs.forEach { (key, value, edited) ->
                out.putInt(key.size).put(key).putInt(value.size).put(value).put((if (edited) 1 else 0).toByte())
            }
            return out.array()
        } finally {
            id?.fill(0)
            pairs.forEach { (key, value) -> key.fill(0); value.fill(0) }
        }
    }

    /** Never prints field values: they can hold passwords, card numbers and notes. */
    override fun toString(): String =
        "EditorDraftData(type=$type, saved=${entryId != null}, fields=${fields.size}, changed=${changed.size}, photos=$photos)"

    companion object {
        const val VERSION = 1
        private const val MAX_FIELDS = 200

        /** Null for anything that isn't a whole, well-formed draft of this version. */
        fun decode(bytes: ByteArray): EditorDraftData? = try {
            val input = ByteBuffer.wrap(bytes)
            if (input.get().toInt() != VERSION) null
            else {
                val entryId = when (input.get().toInt()) {
                    0 -> null
                    1 -> readText(input)
                    else -> throw IllegalArgumentException()
                }
                val type = readText(input)
                val photos = input.int
                val count = input.int
                require(photos >= 0 && count in 0..MAX_FIELDS && type.isNotEmpty() && entryId?.isEmpty() != true)
                val fields = LinkedHashMap<String, String>()
                val changed = LinkedHashSet<String>()
                repeat(count) {
                    val key = readText(input)
                    require(key.isNotEmpty() && key !in fields)
                    fields[key] = readText(input)
                    when (input.get().toInt()) {
                        0 -> Unit
                        1 -> changed += key
                        else -> throw IllegalArgumentException()
                    }
                }
                if (input.hasRemaining()) null else EditorDraftData(entryId, type, fields, changed, photos)
            }
        } catch (_: IllegalArgumentException) { null }
        catch (_: BufferUnderflowException) { null }

        private fun readText(input: ByteBuffer): String {
            val size = input.int
            require(size in 0..input.remaining())
            val bytes = ByteArray(size).also { input.get(it) }
            return try { String(bytes, Charsets.UTF_8) } finally { bytes.fill(0) }
        }

        /**
         * [together] lists fields that only make sense as a set (a login's linked apps and their signing
         * certificates): when one of them changed, all of them count as changed, so they come back together.
         */
        fun of(entryId: String?, type: String, fields: List<DraftField>, photos: Int = 0,
               together: List<Set<String>> = emptyList()): EditorDraftData {
            val changed = fields.filter { it.changed }.mapTo(LinkedHashSet()) { it.key }
            together.filter { set -> set.any { it in changed } }.forEach { set -> changed += set.filter { key -> fields.any { it.key == key } } }
            return EditorDraftData(entryId, type, fields.associate { it.key to it.current }, changed, photos)
        }
    }
}

/** A set of ids (groups and folders) as one field value: each id as its length, a colon and the id. */
internal object DraftText {
    fun joinIds(ids: Collection<String>): String = buildString { ids.forEach { append(it.length).append(':').append(it) } }

    /** Null when [text] wasn't made by [joinIds]. */
    fun splitIds(text: String): Set<String>? {
        val ids = LinkedHashSet<String>()
        var at = 0
        while (at < text.length) {
            val colon = text.indexOf(':', at)
            if (colon <= at || colon - at > 6) return null
            val length = text.substring(at, colon).toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val end = colon + 1 + length
            if (end > text.length) return null
            ids += text.substring(colon + 1, end)
            at = end
        }
        return ids
    }
}
