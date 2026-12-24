package com.privatevault.app.watch

import java.nio.ByteBuffer
import java.security.MessageDigest

/** Eight bytes for each item id, sorted, for [WatchOtherItems]. Pure, so plain JVM tests cover it. */
internal object OtherItemIds {
    fun of(id: String): Long = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(id.toByteArray(Charsets.UTF_8))).long

    fun encode(ids: List<String>): ByteArray {
        val sorted = ids.map(::of).distinct().sorted()
        return ByteBuffer.allocate(sorted.size * Long.SIZE_BYTES).also { sorted.forEach(it::putLong) }.array()
    }

    fun decode(bytes: ByteArray): Set<Long> {
        require(bytes.size % Long.SIZE_BYTES == 0)
        val buffer = ByteBuffer.wrap(bytes)
        return List(bytes.size / Long.SIZE_BYTES) { buffer.long }.toSet()
    }
}
