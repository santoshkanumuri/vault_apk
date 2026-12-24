package com.privatevault.app.watch

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.privatevault.app.security.SetupKey
import com.privatevault.app.security.Totp
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class WatchAccount(
    val id: String,
    val name: String,
    val account: String,
    val secret: String,
    val algorithm: String,
    val digits: Int,
    val period: Int,
    // Newer phones also send the three below; null from an older phone. They sit inside each account because the
    // watch refuses any other root key (decode), and an older watch's Gson skips members it doesn't know.
    /** True for a favorite on the phone; null otherwise. */
    val favorite: Boolean? = null,
    /** The place among the most used codes on every synced device, 1 for the most used ([WatchYourCodes.ranks]). */
    val rank: Int? = null,
    /** The code's logo ([WatchMark]), when it fits ([WatchMarks.fit]). */
    val mark: WatchMark? = null,
)

data class WatchSnapshot(val vaultId: String, val accounts: List<WatchAccount>)

object WatchSync {
    const val SNAPSHOT_PATH = "/nuvori/watch-codes/v1"
    const val PAIR_PATH = "/nuvori/watch-pair/v1"
    const val PROBE_PATH = "/nuvori/watch-probe/v1"
    /** PAIR replies: 1 saved, 0 refused (no screen lock or a bad message). */
    const val PAIR_SAVED: Byte = 1
    /** PAIR reply from watches with the M-02 check: refused because the watch is paired with another phone that is still connected (M-02). */
    const val PAIR_OTHER_PHONE: Byte = 2
    /** Plain JSON {"accent":"<id>","surface":"<id>"}. A color id is not secret and never holds vault data. */
    const val APPEARANCE_PATH = "/nuvori/watch-appearance/v1"
    /** The largest snapshot (JSON before encryption) a watch accepts, released watches included. */
    const val MAX_SNAPSHOT_BYTES = 90_000
    private val label = "nuvori-watch-totp-v1".toByteArray(Charsets.UTF_8)
    private val gson = Gson()

    /**
     * Security review M-02: whether the watch accepts a PAIR from [requester]. The watch remembers the
     * node that paired it ([pinned]); another node may replace the pairing only when that phone is no
     * longer connected, which is what happens when the watch moves to a new phone. A watch paired
     * before this check has no pinned node and accepts the next PAIR, as before, and pins its sender.
     */
    fun mayPair(pinned: String?, requester: String, connected: Set<String>): Boolean =
        requester.isNotEmpty() && (pinned == null || pinned == requester || pinned !in connected)

    /**
     * Legacy: the watch key used before each pairing got a random key. It never changes for a vault, so the phone
     * uses it only for watches paired before that change, until the next Connect replaces it. Do not use it for new pairings.
     */
    fun keyFromVault(vaultKey: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(vaultKey, "HmacSHA256"))
        return mac.doFinal(label)
    }

    /**
     * [account] as every watch reads it, or null to leave it out. Released watches (2.1.3) refuse all codes when one
     * has a setup key in another spelling than [SetupKey.toSave], such as a short key an older PC version saved, or a
     * name over 200 characters.
     */
    fun readable(account: WatchAccount): WatchAccount? = SetupKey.toSave(account.secret)?.let {
        account.copy(name = readableText(account.name), account = readableText(account.account), secret = it)
    }

    private fun readableText(value: String): String =
        String(CharArray(minOf(value.length, 200)) { if (value[it].isISOControl()) ' ' else value[it] })

    fun encode(snapshot: WatchSnapshot): ByteArray {
        validate(snapshot)
        return gson.toJson(snapshot).toByteArray(Charsets.UTF_8).also {
            require(it.size <= MAX_SNAPSHOT_BYTES) { "Too many authenticator accounts for watch sync." }
        }
    }

    fun decode(bytes: ByteArray): WatchSnapshot {
        require(bytes.size <= MAX_SNAPSHOT_BYTES)
        val root = JsonParser.parseString(bytes.toString(Charsets.UTF_8)).asJsonObject
        require(root.keySet() == setOf("vaultId", "accounts"))
        val accounts = root.getAsJsonArray("accounts")
        require(accounts.size() <= 500)
        val parsed = gson.fromJson(root, WatchSnapshot::class.java)
        // The extras only order and decorate the list: one this watch can't use is dropped, never the codes.
        val ids = parsed.accounts.map { it.id }.toSet()
        val cleaned = parsed.copy(accounts = parsed.accounts.map { account ->
            account.copy(favorite = account.favorite?.takeIf { it },
                rank = account.rank?.takeIf { it in 1..MAX_RANK },
                mark = account.mark?.takeIf { validMark(it, ids) })
        })
        validate(cleaned)
        return cleaned
    }

    fun encrypt(key: ByteArray, plaintext: ByteArray): ByteArray {
        require(key.size == 32)
        val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(label)
        return byteArrayOf(1) + nonce + cipher.doFinal(plaintext)
    }

    fun decrypt(key: ByteArray, payload: ByteArray): ByteArray {
        require(key.size == 32 && payload.size in 30..100_000 && payload[0] == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, payload.copyOfRange(1, 13)))
        cipher.updateAAD(label)
        return cipher.doFinal(payload, 13, payload.size - 13)
    }

    private fun validate(snapshot: WatchSnapshot) {
        require(snapshot.vaultId.length in 1..100)
        require(snapshot.accounts.size <= 500)
        require(snapshot.accounts.map { it.id }.distinct().size == snapshot.accounts.size)
        snapshot.accounts.forEach {
            require(it.id.length in 1..100 && it.name.length <= 200 && it.account.length <= 200)
            require((it.id + it.name + it.account).none(Char::isISOControl))
            Totp.validate(it.secret, it.algorithm, it.digits, it.period)
            require(it.rank == null || it.rank in 1..MAX_RANK)
        }
        val ids = snapshot.accounts.map { it.id }.toSet()
        require(snapshot.accounts.all { account -> account.mark?.let { validMark(it, ids) } ?: true })
    }

    private const val MAX_RANK = 500

    private fun validMark(mark: WatchMark, ids: Set<String>): Boolean =
        if (mark.same != null) mark.d == null && mark.rgb == null && mark.same in ids else WatchMarks.isGlyph(mark)
}

private val appearanceId = Regex("[a-z][a-z0-9-]{0,31}")

/** The accent id in an appearance DataItem, or null for bad JSON, a wrong shape or an invalid id. */
fun parseWatchAppearance(bytes: ByteArray): String? = appearanceValue(bytes, "accent")

/** The background id in an appearance DataItem; null from a phone that sends only the accent. */
fun parseWatchSurface(bytes: ByteArray): String? = appearanceValue(bytes, "surface")

private fun appearanceValue(bytes: ByteArray, name: String): String? {
    if (bytes.size > 256) return null
    return runCatching {
        val root = JsonParser.parseString(bytes.toString(Charsets.UTF_8)).asJsonObject
        root.get(name).asString.takeIf { appearanceId.matches(it) }
    }.getOrNull()
}

/** [surface] is the phone's background. Released watches read only the accent and skip it. */
fun encodeWatchAppearance(accent: String, surface: String? = null): ByteArray {
    require(appearanceId.matches(accent) && (surface == null || appearanceId.matches(surface)))
    val more = surface?.let { ""","surface":"$it"""" }.orEmpty()
    return """{"accent":"$accent"$more}""".toByteArray(Charsets.UTF_8)
}
