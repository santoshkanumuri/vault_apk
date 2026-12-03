package com.privatevault.app.security

import com.google.crypto.tink.subtle.Hkdf
import com.google.crypto.tink.subtle.X25519
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The Recovery Kit (security review SEC-3 b): a random 128-bit key printed on paper as 28 characters,
 * per device and opt-in. Shared spec `shared/recovery-kit/SPEC.md`; shared vectors
 * `recovery-kit/recovery-kit-v1.json` (the same file as Nuvori for Windows' `recovery_kit.rs` tests;
 * change them in both repositories together).
 *
 * The text form and its checks (SPEC 1), the kit keys and the seal (SPEC 2), and the local record
 * (SPEC 3). The decisions built on them are in [RecoveryKitRules]; the record is kept by
 * `RecoveryKitStore` and the backup slots by [com.privatevault.app.backup.BackupHeader].
 *
 * Nothing here logs, and no exception message holds the typed text, a key or a character of it. Every
 * key, shared secret and key copy made here is filled with zero after use; the caller wipes what it
 * passes in and what it gets back.
 */
internal object RecoveryKit {
    const val KEY_BYTES = 16
    const val SYMBOLS = 28
    const val KIT_ID_BYTES = 5
    const val RECORD_BYTES = 174

    /** Where the record lives in the `vault_bootstrap` preferences (SPEC 3.2), written only when the user makes or adds a kit. */
    const val RECORD_PREFERENCE = "recovery_kit_v1"

    /** Crockford Base32: no I, L, O or U. A symbol's value is its index. */
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val DATA_SYMBOLS = 26
    private const val GROUP = 4
    private const val MAX_INPUT_CODE_POINTS = 256
    private const val MAX_PARSED_SYMBOLS = 64

    /** GF(32) with x^5 + x^2 + 1; the inverse of 3 there. */
    private const val GF_POLY = 0x25
    const val INVERSE_OF_3 = 28

    /** Skipped while parsing, after the full-width fold (SPEC 1.5 step 2.2). */
    private val SEPARATORS = setOf(
        0x0009, 0x000A, 0x000D, 0x0020, 0x002D, 0x00A0, 0x00AD, 0x2007, 0x200B, 0x2010, 0x2011,
        0x2012, 0x2013, 0x2014, 0x2015, 0x2212, 0x202F, 0xFEFF,
    )

    private val INFO_KIT_PRIVATE = ascii("nuvori-recovery-x25519-v1")
    private val LABEL_KIT_ID = ascii("nuvori-recovery-kit-id-v1")
    private const val INFO_SEAL_PREFIX = "nuvori-recovery-seal-v1:"
    private val LOCAL_AD_PREFIX = ascii("nuvori-recovery-local-v1")
    private val INFO_RECORD_MAC = ascii("nuvori-recovery-record-mac-v1")
    private val RECORD_MAGIC = ascii("NVRK")
    private const val RECORD_VERSION = 1
    private const val RECORD_MAC_OFFSET = 142
    private const val SEALED_MIN = 32 + 12 + 16 + 1
    private val ZERO = ByteArray(32)

    private fun ascii(text: String) = text.toByteArray(Charsets.US_ASCII)

    /** The two uses of the seal (SPEC 2.2), each with its own HKDF info. */
    enum class Purpose(label: String) {
        LOCAL("local"),
        BACKUP("backup");

        internal val info: ByteArray = ascii(INFO_SEAL_PREFIX + label)
    }

    // ---- GF(32) and the check symbols (SPEC 1.3) ------------------------------------------------

    internal fun gmul(a: Int, b: Int): Int {
        var x = a
        var y = b
        var product = 0
        repeat(5) {
            if (y and 1 != 0) product = product xor x
            y = y shr 1
            x = x shl 1
            if (x and 0x20 != 0) x = x xor GF_POLY
        }
        return product
    }

    /** Σ s[i]·α^(n−1−i): the first symbol has the highest power. */
    private fun horner(symbols: IntArray, count: Int): Int {
        var value = 0
        for (i in 0 until count) value = gmul(value, 2) xor symbols[i]
        return value
    }

    private fun checkSymbols(data: IntArray): Pair<Int, Int> {
        var a = 0
        for (i in 0 until DATA_SYMBOLS) a = a xor data[i]
        val b = gmul(gmul(horner(data, DATA_SYMBOLS), 2), 2)
        val c0 = gmul(a xor b, INVERSE_OF_3)
        return c0 to (a xor c0)
    }

    /** True when the 28 [symbols] pass both checks and the unused bits of symbol 26 are zero. */
    internal fun valid(symbols: IntArray): Boolean {
        if (symbols.size != SYMBOLS || symbols[DATA_SYMBOLS - 1] and 3 != 0) return false
        var s0 = 0
        for (symbol in symbols) s0 = s0 xor symbol
        return s0 == 0 && horner(symbols, SYMBOLS) == 0
    }

    // ---- Text form (SPEC 1.2, 1.4 and 1.5) ----------------------------------------------------------

    /** The 28 symbol values of [key]: 26 data symbols (R shifted left by 2), then the 2 check symbols. */
    internal fun symbols(key: ByteArray): IntArray {
        require(key.size == KEY_BYTES)
        val out = IntArray(SYMBOLS)
        var bits = 0
        var held = 0
        var index = 0
        for (byte in key) {
            held = (held shl 8) or (byte.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                out[index++] = (held ushr bits) and 31
            }
            held = held and ((1 shl bits) - 1)
        }
        // 128 bits are 25 symbols and 3 bits; the last data symbol holds those 3 bits and 2 zero bits.
        out[index] = (held shl (5 - bits)) and 31
        val (c0, c1) = checkSymbols(out)
        out[DATA_SYMBOLS] = c0
        out[DATA_SYMBOLS + 1] = c1
        return out
    }

    /** The printed form of [key]: 7 groups of 4 symbols joined with `-` (35 characters). */
    fun encode(key: ByteArray): String {
        val symbols = symbols(key)
        return try { grouped(symbols) } finally { symbols.fill(0) }
    }

    private fun grouped(symbols: IntArray): String = buildString {
        symbols.forEachIndexed { index, symbol ->
            if (index > 0 && index % GROUP == 0) append('-')
            append(ALPHABET[symbol])
        }
    }

    /**
     * The 16 key bytes of a typed or pasted kit (SPEC 1.5), or [RecoveryKitException] with
     * [Failure.INVALID_CHARACTER], [Failure.TOO_SHORT], [Failure.TOO_LONG] or [Failure.CHECKSUM].
     * The exception carries the kind only; a screen that names the character takes it from its own field.
     * The caller wipes the result.
     */
    fun parse(text: CharSequence): ByteArray {
        // Unicode scalar values; an unpaired surrogate counts as one.
        if (Character.codePointCount(text, 0, text.length) > MAX_INPUT_CODE_POINTS) throw RecoveryKitException(Failure.TOO_LONG)
        val symbols = IntArray(MAX_PARSED_SYMBOLS + 1)
        var count = 0
        try {
            var index = 0
            while (index < text.length) {
                val codePoint = Character.codePointAt(text, index)
                index += Character.charCount(codePoint)
                val c = folded(codePoint)
                if (c == SKIPPED) continue
                val value = valueOf(c)
                if (value < 0) throw RecoveryKitException(Failure.INVALID_CHARACTER)
                symbols[count++] = value
                if (count > MAX_PARSED_SYMBOLS) throw RecoveryKitException(Failure.TOO_LONG)
            }
            if (count < SYMBOLS) throw RecoveryKitException(Failure.TOO_SHORT)
            if (count > SYMBOLS) throw RecoveryKitException(Failure.TOO_LONG)
            val key = symbols.copyOf(SYMBOLS)
            try {
                if (!valid(key)) throw RecoveryKitException(Failure.CHECKSUM)
                return keyOf(key)
            } finally { key.fill(0) }
        } finally { symbols.fill(0) }
    }

    private const val SKIPPED = -1

    /**
     * Steps 2.1 to 2.4 of SPEC 1.5 for one code point: the full-width fold, then [SKIPPED] for a separator,
     * otherwise the code point after upper-casing ASCII and mapping O, I and L.
     */
    private fun folded(codePoint: Int): Int {
        var c = codePoint
        if (c in 0xFF01..0xFF5E) c -= 0xFEE0 else if (c == 0x3000) c = 0x20
        if (c in SEPARATORS) return SKIPPED
        if (c in 0x61..0x7A) c -= 0x20
        return when (c) {
            'O'.code -> '0'.code
            'I'.code, 'L'.code -> '1'.code
            else -> c
        }
    }

    /** The symbol value of a folded code point, or -1 when the alphabet doesn't have it. */
    private fun valueOf(c: Int): Int = if (c <= 0x7F) ALPHABET.indexOf(c.toChar()) else -1

    /**
     * For the screen only, never for a log: the first character of [text] that isn't used in keys, as
     * [parse] sees it after the full-width fold, upper-casing and the look-alikes (SPEC 1.5 steps 2.1 to
     * 2.4), or null when there is none. [parse] keeps its error to the kind; a field that shows
     * [Failure.INVALID_CHARACTER] names the character with this, from its own text (SPEC 7.2).
     */
    fun invalidCharacter(text: CharSequence): String? {
        var index = 0
        while (index < text.length) {
            val codePoint = Character.codePointAt(text, index)
            index += Character.charCount(codePoint)
            val c = folded(codePoint)
            if (c != SKIPPED && valueOf(c) < 0) return String(Character.toChars(c))
        }
        return null
    }

    /** How many key characters [text] holds so far, for "n of 28 characters": separators and unused characters don't count. */
    fun symbolCount(text: CharSequence): Int {
        var count = 0
        var index = 0
        while (index < text.length) {
            val codePoint = Character.codePointAt(text, index)
            index += Character.charCount(codePoint)
            val c = folded(codePoint)
            if (c != SKIPPED && valueOf(c) >= 0) count++
        }
        return count
    }

    /** R from the 26 data symbols: their 130 bits without the last 2 (zero after [valid]). */
    private fun keyOf(symbols: IntArray): ByteArray {
        val key = ByteArray(KEY_BYTES)
        var bits = 0
        var held = 0
        var index = 0
        for (i in 0 until DATA_SYMBOLS) {
            held = (held shl 5) or symbols[i]
            bits += 5
            if (bits >= 8 && index < KEY_BYTES) {
                bits -= 8
                key[index++] = (held ushr bits).toByte()
                held = held and ((1 shl bits) - 1)
            }
        }
        return key
    }

    /** The kit ID as shown: 8 symbols of its 40 bits, written `XXXX-XXXX` (SPEC 1.6). Public, never accepted as a key. */
    fun kitIdText(kitId: ByteArray): String {
        require(kitId.size == KIT_ID_BYTES)
        var bits = 0L
        for (byte in kitId) bits = (bits shl 8) or (byte.toLong() and 0xFF)
        return buildString {
            for (j in 0 until 8) {
                if (j == 4) append('-')
                append(ALPHABET[((bits ushr (35 - 5 * j)) and 31).toInt()])
            }
        }
    }

    // ---- Kit keys and the seal (SPEC 2) -------------------------------------------------------------

    /** The keys of one kit. [close] wipes [privateKey]. */
    class KitKeys internal constructor(val privateKey: ByteArray, val publicKey: ByteArray, val id: ByteArray) : AutoCloseable {
        override fun close() { privateKey.fill(0) }
    }

    /** kitPrivate = HKDF(R, info "nuvori-recovery-x25519-v1"), kitPublic = X25519(kitPrivate, 9), and the kit ID. */
    fun derive(key: ByteArray): KitKeys {
        require(key.size == KEY_BYTES)
        val private = hkdf(key, ByteArray(0), INFO_KIT_PRIVATE)
        return try {
            val public = X25519.publicFromPrivate(private)
            KitKeys(private, public, kitId(public))
        } catch (failure: Exception) {
            private.fill(0)
            throw failure
        }
    }

    /** SHA-256("nuvori-recovery-kit-id-v1" || kitPublic), first 5 bytes. */
    fun kitId(kitPublic: ByteArray): ByteArray {
        require(kitPublic.size == 32)
        return MessageDigest.getInstance("SHA-256").run {
            update(LABEL_KIT_ID)
            digest(kitPublic)
        }.copyOf(KIT_ID_BYTES)
    }

    private fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray): ByteArray =
        // Tink uses 32 zero bytes for an empty salt, as RFC 5869 says.
        Hkdf.computeHkdf("HMACSHA256", ikm, salt, info, 32)

    /** K = HKDF(Z, salt = E || kitPublic, info = "nuvori-recovery-seal-v1:" || purpose). */
    internal fun sealKey(shared: ByteArray, ephemeralPublic: ByteArray, kitPublic: ByteArray, purpose: Purpose): ByteArray =
        hkdf(shared, ephemeralPublic + kitPublic, purpose.info)

    /** `E || nonce || AES-256-GCM(K, nonce, [plain], [associatedData])` for [kitPublic], with a fresh ephemeral key and nonce. */
    fun seal(kitPublic: ByteArray, purpose: Purpose, plain: ByteArray, associatedData: ByteArray,
        random: SecureRandom = SecureRandom()): ByteArray {
        val ephemeral = ByteArray(32).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        return try { sealWith(kitPublic, purpose, plain, associatedData, ephemeral, nonce) } finally { ephemeral.fill(0) }
    }

    /** [seal] with a given ephemeral private key and nonce: for the shared vectors only. Never reuse either. */
    internal fun sealWith(kitPublic: ByteArray, purpose: Purpose, plain: ByteArray, associatedData: ByteArray,
        ephemeral: ByteArray, nonce: ByteArray): ByteArray {
        require(kitPublic.size == 32 && ephemeral.size == 32 && nonce.size == 12)
        val public = X25519.publicFromPrivate(ephemeral)
        // Tink refuses the low-order points with an exception.
        val shared = X25519.computeSharedSecret(ephemeral, kitPublic)
        try {
            require(!MessageDigest.isEqual(shared, ZERO)) { "Invalid Recovery Kit key" }
            val key = sealKey(shared, public, kitPublic, purpose)
            return try {
                public + nonce + Cipher.getInstance("AES/GCM/NoPadding").run {
                    init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
                    updateAAD(associatedData)
                    doFinal(plain)
                }
            } finally { key.fill(0) }
        } finally { shared.fill(0) }
    }

    /**
     * What [seal] sealed to the kit of [kitPrivate], or null when it can't be opened: too short, a
     * low-order or invalid E, an all-zero shared secret, another kit, or a changed byte. The caller
     * wipes the result.
     */
    fun open(kitPrivate: ByteArray, purpose: Purpose, sealed: ByteArray, associatedData: ByteArray): ByteArray? {
        if (kitPrivate.size != 32 || sealed.size < SEALED_MIN) return null
        val ephemeral = sealed.copyOfRange(0, 32)
        val shared = runCatching { X25519.computeSharedSecret(kitPrivate, ephemeral) }.getOrNull() ?: return null
        try {
            if (MessageDigest.isEqual(shared, ZERO)) return null
            val key = sealKey(shared, ephemeral, X25519.publicFromPrivate(kitPrivate), purpose)
            return try {
                runCatching {
                    Cipher.getInstance("AES/GCM/NoPadding").run {
                        init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 32, 12))
                        updateAAD(associatedData)
                        doFinal(sealed, 44, sealed.size - 44)
                    }
                }.getOrNull()
            } finally { key.fill(0) }
        } finally { shared.fill(0) }
    }

    // ---- The local record (SPEC 3) ------------------------------------------------------------------

    /** The associated data of the local slot: "nuvori-recovery-local-v1" || kitId. */
    internal fun localAssociatedData(kitId: ByteArray): ByteArray = LOCAL_AD_PREFIX + kitId

    /** A version 1 record as read at the lock screen, before its MAC can be checked. */
    class Record internal constructor(val kitId: ByteArray, val createdAt: Long, val kitPublic: ByteArray, internal val localSlot: ByteArray)

    /**
     * The 174-byte record for [key] and [vaultKey] (SPEC 3.1): the local slot seals the vault key to the
     * kit, and the MAC under the vault key stops a swapped kitPublic. `RecoveryKitStore` saves it.
     */
    fun buildRecord(key: ByteArray, vaultKey: ByteArray, createdAt: Long, random: SecureRandom = SecureRandom()): ByteArray {
        val ephemeral = ByteArray(32).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        return try { buildRecordWith(key, vaultKey, createdAt, ephemeral, nonce) } finally { ephemeral.fill(0) }
    }

    /** [buildRecord] with a given ephemeral private key and nonce: for the shared vectors only. */
    internal fun buildRecordWith(key: ByteArray, vaultKey: ByteArray, createdAt: Long, ephemeral: ByteArray, nonce: ByteArray): ByteArray {
        require(vaultKey.size == 32 && createdAt >= 0)
        return derive(key).use { kit ->
            val local = sealWith(kit.publicKey, Purpose.LOCAL, vaultKey, localAssociatedData(kit.id), ephemeral, nonce)
            val body = ByteBuffer.allocate(RECORD_MAC_OFFSET)
                .put(RECORD_MAGIC).put(RECORD_VERSION.toByte()).put(kit.id).putLong(createdAt).put(kit.publicKey).put(local)
                .array()
            body + recordMac(body, vaultKey)
        }
    }

    /**
     * The record's fields without the vault key (SPEC 3.3), in this order: [Failure.INVALID_RECORD] for a
     * short record or another magic, [Failure.UNSUPPORTED_RECORD] for a version other than 1, then
     * [Failure.INVALID_RECORD] for a length other than 174.
     */
    fun readRecord(record: ByteArray): Record {
        if (record.size < 5 || !record.copyOf(4).contentEquals(RECORD_MAGIC)) throw RecoveryKitException(Failure.INVALID_RECORD)
        if (record[4].toInt() != RECORD_VERSION) throw RecoveryKitException(Failure.UNSUPPORTED_RECORD)
        if (record.size != RECORD_BYTES) throw RecoveryKitException(Failure.INVALID_RECORD)
        return Record(
            kitId = record.copyOfRange(5, 10),
            createdAt = ByteBuffer.wrap(record, 10, 8).long,
            kitPublic = record.copyOfRange(18, 50),
            localSlot = record.copyOfRange(50, RECORD_MAC_OFFSET),
        )
    }

    /** [readRecord], then the MAC under the open [vaultKey] in constant time (SPEC 3.5): [Failure.INVALID_RECORD] when it fails. */
    fun checkRecord(record: ByteArray, vaultKey: ByteArray): Record {
        val parsed = readRecord(record)
        if (!macMatches(record, vaultKey)) throw RecoveryKitException(Failure.INVALID_RECORD)
        return parsed
    }

    /**
     * Steps 2 to 4 of a kit unlock (SPEC 5.1) for the 16 key bytes the caller parsed: the record's fields,
     * the kit's keys ([Failure.DIFFERENT_KIT] when its ID or public key differs from the record's), the
     * local slot, and the MAC under what it holds ([Failure.INVALID_RECORD]). Returns the vault key to try
     * on the database (step 5, the caller's; a failure there is [Failure.STALE_RECORD]). Never deletes
     * anything. The caller wipes the result.
     */
    fun openRecord(record: ByteArray, key: ByteArray): ByteArray {
        val parsed = readRecord(record)
        return derive(key).use { kit ->
            if (!MessageDigest.isEqual(kit.id, parsed.kitId) || !MessageDigest.isEqual(kit.publicKey, parsed.kitPublic)) {
                throw RecoveryKitException(Failure.DIFFERENT_KIT, parsed.kitId)
            }
            val vaultKey = open(kit.privateKey, Purpose.LOCAL, parsed.localSlot, localAssociatedData(parsed.kitId))
                ?: throw RecoveryKitException(Failure.INVALID_RECORD)
            if (vaultKey.size != 32 || !macMatches(record, vaultKey)) {
                vaultKey.fill(0)
                throw RecoveryKitException(Failure.INVALID_RECORD)
            }
            vaultKey
        }
    }

    /** macKey = HKDF(vaultKey, info "nuvori-recovery-record-mac-v1"). */
    internal fun recordMacKey(vaultKey: ByteArray): ByteArray {
        require(vaultKey.size == 32)
        return hkdf(vaultKey, ByteArray(0), INFO_RECORD_MAC)
    }

    private fun recordMac(body: ByteArray, vaultKey: ByteArray): ByteArray {
        val macKey = recordMacKey(vaultKey)
        return try {
            Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(macKey, "HmacSHA256"))
                update(body, 0, RECORD_MAC_OFFSET)
                doFinal()
            }
        } finally { macKey.fill(0) }
    }

    private fun macMatches(record: ByteArray, vaultKey: ByteArray): Boolean {
        if (record.size != RECORD_BYTES || vaultKey.size != 32) return false
        val expected = recordMac(record, vaultKey)
        return MessageDigest.isEqual(expected, record.copyOfRange(RECORD_MAC_OFFSET, RECORD_BYTES))
    }

    /** Why a kit step failed, by the word the shared vectors use (SPEC 1.5 and 5.1). */
    enum class Failure(val word: String) {
        INVALID_CHARACTER("invalid-character"),
        TOO_SHORT("too-short"),
        TOO_LONG("too-long"),
        CHECKSUM("checksum"),
        DIFFERENT_KIT("different-kit"),
        INVALID_RECORD("invalid-record"),
        UNSUPPORTED_RECORD("unsupported-record"),
        STALE_RECORD("stale-record"),
    }
}

/**
 * A Recovery Kit step that failed, as [RecoveryKit.Failure]. The message is a fixed sentence: it never
 * holds the typed text or a character of it. [kitId] is the device's kit ID for
 * [RecoveryKit.Failure.DIFFERENT_KIT] (public; the screen shows it, logs never do).
 */
internal class RecoveryKitException(val failure: RecoveryKit.Failure, val kitId: ByteArray? = null) :
    IllegalArgumentException(messageOf(failure, kitId)) {
    private companion object {
        fun messageOf(failure: RecoveryKit.Failure, kitId: ByteArray?): String = when (failure) {
            RecoveryKit.Failure.INVALID_CHARACTER -> "The key has a character that isn't used in Recovery Kit keys. Check it against your printed kit."
            RecoveryKit.Failure.TOO_SHORT -> "The key is too short. It has 28 characters, in 7 groups of 4."
            RecoveryKit.Failure.TOO_LONG -> "The key is too long. It has 28 characters, in 7 groups of 4."
            RecoveryKit.Failure.CHECKSUM -> "This key has a typo. Check each group against your printed kit."
            RecoveryKit.Failure.DIFFERENT_KIT -> "This is a different Recovery Kit." +
                (kitId?.let { " The kit for this device has kit ID ${RecoveryKit.kitIdText(it)}." } ?: "")
            RecoveryKit.Failure.INVALID_RECORD -> "This device's Recovery Kit data is damaged, so a kit can't open the vault here. " +
                "A backup made with the kit can still be restored."
            RecoveryKit.Failure.UNSUPPORTED_RECORD -> "This device's Recovery Kit was made by a newer version of Nuvori. Update Nuvori to use it."
            RecoveryKit.Failure.STALE_RECORD -> "The Recovery Kit on this device belongs to an earlier vault, so it can't open this one."
        }
    }
}
