package com.privatevault.app.watch

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.security.MessageDigest

/**
 * What the phone and the watch tell each other about the copy of the codes, beside the copy itself. Both items are
 * plain JSON of a time, a checksum of the encrypted copy and a flag: no name, code or key. Each has its own path, which
 * older phones and watches ignore, so any mix of versions keeps working.
 */
object WatchLink {
    /** From the phone: [WatchStatus]. */
    const val STATUS_PATH = "/nuvori/watch-status/v1"
    /** From the watch: [WatchAck]. */
    const val ACK_PATH = "/nuvori/watch-ack/v1"

    /** Names one encrypted copy. Every copy has a new nonce, so two sends never share a name. */
    fun digest(payload: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(payload).take(8).joinToString("") { "%02x".format(it) }

    internal val digestPattern = Regex("[0-9a-f]{16}")

    internal fun <T : Any> read(bytes: ByteArray, parse: (JsonObject) -> T?): T? {
        if (bytes.size > 256) return null
        return runCatching { parse(JsonParser.parseString(bytes.toString(Charsets.UTF_8)).asJsonObject) }.getOrNull()
    }
}

/**
 * The phone's word on its last copy: when it was [made], which one it was ([of], [WatchLink.digest]), and whether
 * changes to codes are [waiting] on the phone, locked, until Nuvori is unlocked there.
 */
data class WatchStatus(val made: Long, val of: String, val waiting: Boolean) {
    init { require(made >= 0 && WatchLink.digestPattern.matches(of)) }

    fun encode(): ByteArray = """{"made":$made,"of":"$of","waiting":$waiting}""".toByteArray(Charsets.UTF_8)

    companion object {
        /** Null for bad JSON, a wrong shape or values that make no sense. */
        fun parse(bytes: ByteArray): WatchStatus? = WatchLink.read(bytes) {
            WatchStatus(it.get("made").asLong, it.get("of").asString, it.get("waiting").asBoolean)
        }
    }
}

/**
 * The watch's answer: the copy it [has] ("" for none), when that arrived ([at], the watch's clock), and whether the
 * watch has a screen [lock]. Without one it shows no codes, and erases them when the next copy arrives.
 */
data class WatchAck(val has: String, val at: Long, val lock: Boolean) {
    init { require(at >= 0 && (has.isEmpty() || WatchLink.digestPattern.matches(has))) }

    fun encode(): ByteArray = """{"has":"$has","at":$at,"lock":$lock}""".toByteArray(Charsets.UTF_8)

    companion object {
        fun parse(bytes: ByteArray): WatchAck? = WatchLink.read(bytes) {
            WatchAck(it.get("has").asString, it.get("at").asLong, it.get("lock").asBoolean)
        }
    }
}

/** How sure the watch is that its codes are the phone's latest. */
enum class WatchFreshness {
    /** The phone is near and has nothing newer. */
    CURRENT,
    /** The phone holds locked changes to codes. */
    WAITING,
    /** The copy is over a week old and the phone isn't near to say whether that matters. */
    OLD,
    /** Neither: the list says when the copy was made. */
    DATED,
    /** From a phone that doesn't send a [WatchStatus]: the list says when the copy arrived, as before. */
    ARRIVED;

    companion object {
        const val OLD_AFTER_MS = 7L * 24 * 60 * 60 * 1000

        /**
         * [status] is the phone's last word and [has] the copy on this watch; [phoneNear] is null while the watch
         * doesn't know.
         */
        fun of(nowMs: Long, status: WatchStatus?, has: String?, phoneNear: Boolean?): WatchFreshness = when {
            status == null || has == null -> ARRIVED
            status.of != has -> ARRIVED
            status.waiting -> WAITING
            phoneNear == true -> CURRENT
            phoneNear == false && nowMs - status.made >= OLD_AFTER_MS -> OLD
            else -> DATED
        }
    }
}

/** What the phone's Watch page says about the watch, while watch codes are on. */
enum class WatchDelivery {
    /** The watch confirmed the last copy. */
    CURRENT,
    /** The watch confirmed an earlier copy; the last one goes out when it reconnects. */
    ON_ITS_WAY,
    /** No screen lock on the watch, and it erased its codes: it has to be connected again. */
    ERASED,
    /** The watch has a screen lock but no codes and no pairing: it lost them, and has to be connected again. */
    RECONNECT,
    /** A watch app that doesn't confirm: the page says only when the last copy was sent, as before. */
    UNCONFIRMED;

    companion object {
        /** [sent] is the last copy this phone sent, null when an older version sent it. */
        fun of(sent: String?, ack: WatchAck?): WatchDelivery = when {
            ack == null -> UNCONFIRMED
            !ack.lock -> ERASED
            sent == null -> UNCONFIRMED
            ack.has.isEmpty() -> RECONNECT
            ack.has == sent -> CURRENT
            else -> ON_ITS_WAY
        }

        /** Whether a watch that answered still has codes, after the empty [copy] that erases them was sent. */
        fun erasing(copy: String, acks: List<WatchAck>): Boolean = acks.isNotEmpty() && acks.none { it.has == copy || it.has.isEmpty() }

        /** The answer that counts when another watch left one behind: the one about [sent], else the newest. */
        fun pick(sent: String?, acks: List<WatchAck>): WatchAck? = acks.firstOrNull { it.has == sent } ?: acks.maxByOrNull { it.at }
    }
}
