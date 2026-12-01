package com.privatevault.app.passkeys

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Base64

/**
 * PK-1: which sites Nuvori holds a passkey for, readable while the vault is locked without naming any site.
 *
 * The index holds a keyed hash (HMAC-SHA256) of each passkey's RP ID, the number of passkeys, a keyed tag of the whole
 * set and a MAC over all of it. The key stays in Android Keystore ([PasskeySiteIndexStore]); here it is only the
 * function `mac`, so the format and the decisions are plain Kotlin.
 *
 * The index can only take Nuvori out of a passkey sheet. Whatever it can't vouch for answers [Answer.UNKNOWN] and
 * Nuvori offers itself as before: no index yet, a damaged or foreign file, a lost key, or a passkey change from another
 * device still waiting to apply.
 */
internal object PasskeySiteIndex {
    const val VERSION = 1
    /** With more passkey sites than this, no index is kept and Nuvori offers itself in every sheet. */
    const val MAX_SITES = 4096
    const val MAX_BYTES = 256 * 1024
    private const val DOMAIN = "nuvori-passkey-site-index-v1"
    private val HASH = Regex("[A-Za-z0-9_-]{43}")

    enum class Answer {
        /** Nuvori holds a passkey for this RP ID. */
        LISTED,
        /** Nuvori holds no passkey for this RP ID, and nothing that could add one is waiting. */
        NOT_LISTED,
        /** The index can't tell: offer Nuvori as before. */
        UNKNOWN,
    }

    /** A verified index: [sites] are keyed hashes of RP IDs, [count] the number of passkeys, [tag] the keyed set tag. */
    class Snapshot internal constructor(val count: Int, val sites: Set<String>, val tag: String)

    fun siteHash(rpId: String, mac: (ByteArray) -> ByteArray): String = b64(mac(message("site", listOf(rpId))))

    /** One keyed value for the whole set ([rpIds] has one RP ID per passkey), so an unchanged vault rewrites nothing. */
    fun setTag(rpIds: List<String>, mac: (ByteArray) -> ByteArray): String =
        b64(mac(message("set", listOf(rpIds.size.toString()) + rpIds.distinct().sorted())))

    /** The index file for [rpIds], one RP ID per passkey. Null when there are too many sites to list. */
    fun encode(rpIds: List<String>, mac: (ByteArray) -> ByteArray): ByteArray? {
        val distinct = rpIds.distinct()
        if (distinct.size > MAX_SITES) return null
        val sites = distinct.map { siteHash(it, mac) }.distinct().sorted()
        val tag = setTag(rpIds, mac)
        val seal = b64(mac(sealMessage(rpIds.size, tag, sites)))
        val bytes = JSONObject().put("v", VERSION).put("count", rpIds.size).put("tag", tag)
            .put("sites", JSONArray(sites)).put("mac", seal).toString().toByteArray(Charsets.UTF_8)
        return bytes.takeIf { it.size <= MAX_BYTES }
    }

    /** The index in [bytes], or null when it is damaged, from another version, or sealed under another key. */
    fun decode(bytes: ByteArray, mac: (ByteArray) -> ByteArray): Snapshot? = runCatching {
        require(bytes.size <= MAX_BYTES)
        val json = JSONObject(String(bytes, Charsets.UTF_8))
        require(json.getInt("v") == VERSION)
        val count = json.getInt("count")
        val tag = json.getString("tag")
        val array = json.getJSONArray("sites")
        require(array.length() <= MAX_SITES)
        val sites = (0 until array.length()).map { array.getString(it) }
        require(count >= 0 && sites.size <= count && sites.isNotEmpty() == (count > 0))
        require(HASH.matches(tag) && sites.all { HASH.matches(it) })
        require(sites.zipWithNext().all { (left, right) -> left < right })
        val seal = json.getString("mac")
        require(HASH.matches(seal) && MessageDigest.isEqual(mac(sealMessage(count, tag, sites)), decodeHash(seal)))
        Snapshot(count, sites.toSet(), tag)
    }.getOrNull()

    /** True when [snapshot] already describes exactly [rpIds]. */
    fun unchanged(snapshot: Snapshot?, rpIds: List<String>, mac: (ByteArray) -> ByteArray): Boolean =
        snapshot != null && MessageDigest.isEqual(snapshot.tag.toByteArray(Charsets.US_ASCII),
            setTag(rpIds, mac).toByteArray(Charsets.US_ASCII))

    /**
     * What the index says about [rpId]. [changesWaiting] is asked only for a site that isn't listed: true when changes
     * from other devices that may add a passkey wait to apply, so the index may be behind. A failure there counts as true.
     */
    fun answer(snapshot: Snapshot?, rpId: String, mac: (ByteArray) -> ByteArray, changesWaiting: () -> Boolean): Answer = when {
        snapshot == null -> Answer.UNKNOWN
        siteHash(rpId, mac) in snapshot.sites -> Answer.LISTED
        runCatching(changesWaiting).getOrDefault(true) -> Answer.UNKNOWN
        else -> Answer.NOT_LISTED
    }

    /** Whether Nuvori offers itself for a site, given what the index answered. Only a clear "no passkey" hides it. */
    fun offer(answer: Answer): Boolean = answer != Answer.NOT_LISTED

    private fun sealMessage(count: Int, tag: String, sites: List<String>): ByteArray =
        message("index", listOf(VERSION.toString(), count.toString(), tag) + sites)

    /** Domain-separated and length-prefixed, so different inputs never give the same bytes to the MAC. */
    private fun message(kind: String, parts: List<String>): ByteArray = buildString {
        append(DOMAIN).append('/').append(kind)
        parts.forEach { append('\n').append(it.length).append(':').append(it) }
    }.toByteArray(Charsets.UTF_8)

    private fun b64(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun decodeHash(value: String): ByteArray = Base64.getUrlDecoder().decode(value)
}
