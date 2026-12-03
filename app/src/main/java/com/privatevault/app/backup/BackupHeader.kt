package com.privatevault.app.backup

import com.google.crypto.tink.BinaryKeysetReader
import com.google.crypto.tink.CleartextKeysetHandle
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.config.TinkConfig
import com.privatevault.app.security.RecoveryKit
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The header of a `.pvault` file and of the Google Drive backup key ([BackupCipher] uses it for both).
 * It needs no Argon2id code of its own: opening the password slot takes the derivation as a function,
 * so this file builds and runs in the container's jvm test mode. Shared spec `shared/recovery-kit/SPEC.md`
 * section 4; shared vectors `recovery-kit/recovery-kit-v1.json`.
 *
 * ```
 * PVLT0001 | salt 16 | nonce 12 | length u32 | wrapped                 (2.3.1 and earlier; KdfParams.LEGACY)
 * PVLT0002 | settings 12 | salt 16 | nonce 12 | length u32 | wrapped   (today's writers)
 * PVLT0003 | count u8 (1..4) | count x (type u8 | length u32 (1..131,200) | body)
 *     type 0x01, password: a PVLT0002 header without its magic, with the same associated data
 *     type 0x02, recovery: kitId 5 | E 32 | nonce 12 | AES-256-GCM(keyset, "PVLT0003" || 0x02 || kitId)
 *     any other type: skipped, so newer slot kinds need no new magic
 * ```
 *
 * The Tink stream after the header is the same in every version. Version 1 and 2 headers are read
 * exactly as before, with the same exceptions. A version 3 header is read whole, and checked, before any
 * secret is used.
 */
internal object BackupHeader {
    val MAGIC_V1 = ascii("PVLT0001")
    val MAGIC_V2 = ascii("PVLT0002")
    val MAGIC_V3 = ascii("PVLT0003")
    const val MAGIC_BYTES = 8
    const val SLOT_PASSWORD = 0x01
    const val SLOT_RECOVERY = 0x02
    const val SETTINGS_BYTES = 12
    const val SALT_BYTES = 16
    const val NONCE_BYTES = 12
    const val MAX_SLOTS = 4
    const val MAX_WRAPPED_KEY = 128 * 1024
    const val MAX_SLOT_BODY = MAX_WRAPPED_KEY + 128
    const val MAX_V3_HEADER = 9 + MAX_SLOTS * (5 + MAX_SLOT_BODY)
    private const val PASSWORD_SLOT_FIXED = SETTINGS_BYTES + SALT_BYTES + NONCE_BYTES + 4
    private const val RECOVERY_SLOT_MIN = RecoveryKit.KIT_ID_BYTES + 32 + 12 + 16 + 1

    /** The associated data of the Tink stream after the header. */
    val BODY_ASSOCIATED_DATA = "private-vault-backup-v1".toByteArray()

    init { TinkConfig.register() }

    private fun ascii(text: String) = text.toByteArray(Charsets.US_ASCII)

    /**
     * Argon2id settings as a header stores them. [valid] is the same rule as `KdfParams.valid`
     * (VaultSecurity.kt): 64 MiB, 3 to 64 passes, one lane. A header outside it is refused before any
     * key derivation.
     */
    class Settings(val memoryKib: Int, val iterations: Int, val parallelism: Int) {
        val valid: Boolean get() = memoryKib == LEGACY_MEMORY_KIB && iterations in LEGACY_ITERATIONS..MAX_ITERATIONS && parallelism == 1

        fun bytes(): ByteArray = ByteBuffer.allocate(SETTINGS_BYTES).putInt(memoryKib).putInt(iterations).putInt(parallelism).array()

        companion object {
            const val LEGACY_MEMORY_KIB = 65_536
            const val LEGACY_ITERATIONS = 3
            const val MAX_ITERATIONS = 64

            /** The fixed settings of format 1 headers. */
            val LEGACY = Settings(LEGACY_MEMORY_KIB, LEGACY_ITERATIONS, 1)
        }
    }

    /** The password wrap: AES-256-GCM of the keyset under Argon2id(password, [salt], [settings]). */
    class PasswordSlot internal constructor(
        val settings: Settings,
        internal val associatedData: ByteArray,
        internal val salt: ByteArray,
        internal val nonce: ByteArray,
        internal val wrapped: ByteArray,
    )

    /** The keyset sealed to the kit with ID [kitId] (SPEC 4.4). */
    class RecoverySlot internal constructor(val kitId: ByteArray, internal val sealed: ByteArray)

    /** One version 3 slot as it is in the file, so a rewrap can keep it byte for byte. */
    class Slot internal constructor(val type: Int, internal val body: ByteArray)

    /** A header read whole: its version and the slots a secret can open. [slots] is empty for versions 1 and 2. */
    class Header internal constructor(val version: Int, val password: PasswordSlot?, val recovery: RecoverySlot?, internal val slots: List<Slot>)

    // ---- Reading (SPEC 4.5) -------------------------------------------------------------------------

    /**
     * Reads the header at the start of [data] and leaves [data] at the first byte of the Tink stream.
     * Versions 1 and 2 as before: a short read throws EOFException, bad settings or length
     * "Invalid backup header", another magic "Unsupported backup format". Version 3: every structure
     * failure, a short read included, is "Invalid backup header" ([Failure.INVALID]).
     */
    fun read(data: DataInputStream): Header {
        val magic = ByteArray(MAGIC_BYTES).also(data::readFully)
        return when {
            magic.contentEquals(MAGIC_V1) -> Header(1, readPasswordTail(data, magic, Settings.LEGACY), null, emptyList())
            magic.contentEquals(MAGIC_V2) -> {
                val settingsBytes = ByteArray(SETTINGS_BYTES).also(data::readFully)
                val settings = settingsOf(settingsBytes, 0)
                if (!settings.valid) throw BackupFormatException(Failure.INVALID)
                Header(2, readPasswordTail(data, magic + settingsBytes, settings), null, emptyList())
            }
            magic.contentEquals(MAGIC_V3) -> readV3(data)
            else -> throw BackupFormatException(Failure.UNSUPPORTED)
        }
    }

    /** [read] on a whole stored header, as a Drive backup key keeps it. */
    fun parse(header: ByteArray): Header = read(DataInputStream(header.inputStream()))

    /** True when [header] starts with the version 3 magic. */
    fun isV3(header: ByteArray): Boolean =
        header.size >= MAGIC_BYTES && header.copyOf(MAGIC_BYTES).contentEquals(MAGIC_V3)

    /**
     * True when [header] is exactly one valid version 3 header with a password slot: what a stored Google
     * Drive backup key must hold, so the Drive card can check and strengthen it with the password.
     */
    fun isStorableV3(header: ByteArray): Boolean = isV3(header) && header.size <= MAX_V3_HEADER && runCatching {
        val input = header.inputStream()
        val parsed = read(DataInputStream(input))
        parsed.password != null && input.available() == 0
    }.getOrDefault(false)

    private fun readPasswordTail(data: DataInputStream, associatedData: ByteArray, settings: Settings): PasswordSlot {
        val salt = ByteArray(SALT_BYTES).also(data::readFully)
        val nonce = ByteArray(NONCE_BYTES).also(data::readFully)
        val wrappedSize = data.readInt()
        if (wrappedSize !in 1..MAX_WRAPPED_KEY) throw BackupFormatException(Failure.INVALID)
        val wrapped = ByteArray(wrappedSize).also(data::readFully)
        return PasswordSlot(settings, associatedData, salt, nonce, wrapped)
    }

    private fun readV3(data: DataInputStream): Header = try {
        val count = data.readUnsignedByte()
        if (count !in 1..MAX_SLOTS) throw BackupFormatException(Failure.INVALID)
        var password: PasswordSlot? = null
        var recovery: RecoverySlot? = null
        val slots = ArrayList<Slot>(count)
        repeat(count) {
            val type = data.readUnsignedByte()
            val length = data.readInt()
            if (length !in 1..MAX_SLOT_BODY) throw BackupFormatException(Failure.INVALID)
            val body = ByteArray(length).also(data::readFully)
            when (type) {
                SLOT_PASSWORD -> {
                    if (password != null) throw BackupFormatException(Failure.INVALID)
                    password = passwordSlot(body)
                }
                SLOT_RECOVERY -> {
                    if (recovery != null || length < RECOVERY_SLOT_MIN) throw BackupFormatException(Failure.INVALID)
                    recovery = RecoverySlot(body.copyOfRange(0, RecoveryKit.KIT_ID_BYTES), body.copyOfRange(RecoveryKit.KIT_ID_BYTES, length))
                }
                // Any other type is a slot kind from a newer Nuvori: skipped here, kept by withPasswordBody.
            }
            slots += Slot(type, body)
        }
        Header(3, password, recovery, slots)
    } catch (_: EOFException) {
        throw BackupFormatException(Failure.INVALID)
    }

    /** A password slot body: L ≥ 45, valid settings, wrapped length 1..131,072 and L = 44 + that length. */
    private fun passwordSlot(body: ByteArray): PasswordSlot {
        if (body.size < PASSWORD_SLOT_FIXED + 1) throw BackupFormatException(Failure.INVALID)
        val settings = settingsOf(body, 0)
        if (!settings.valid) throw BackupFormatException(Failure.INVALID)
        val wrappedSize = ByteBuffer.wrap(body, PASSWORD_SLOT_FIXED - 4, 4).int
        if (wrappedSize !in 1..MAX_WRAPPED_KEY || body.size != PASSWORD_SLOT_FIXED + wrappedSize) throw BackupFormatException(Failure.INVALID)
        return PasswordSlot(
            settings = settings,
            associatedData = MAGIC_V2 + body.copyOfRange(0, SETTINGS_BYTES),
            salt = body.copyOfRange(SETTINGS_BYTES, SETTINGS_BYTES + SALT_BYTES),
            nonce = body.copyOfRange(SETTINGS_BYTES + SALT_BYTES, PASSWORD_SLOT_FIXED - 4),
            wrapped = body.copyOfRange(PASSWORD_SLOT_FIXED, body.size),
        )
    }

    private fun settingsOf(bytes: ByteArray, offset: Int): Settings {
        val values = ByteBuffer.wrap(bytes, offset, SETTINGS_BYTES)
        return Settings(values.int, values.int, values.int)
    }

    // ---- Opening (SPEC 4.6) -------------------------------------------------------------------------

    /**
     * The keyset under the password slot of [header]. [derive] turns the slot's salt and settings into
     * the wrapping key (Argon2id; [BackupCipher] uses PasswordCrypto) and runs only here, after the
     * whole header was read. No password slot: [Failure.NO_PASSWORD_SLOT]. A wrong password or a changed
     * header throws AEADBadTagException, as before. The caller wipes the result.
     */
    fun openWithPassword(header: Header, derive: (salt: ByteArray, settings: Settings) -> ByteArray): ByteArray {
        val slot = header.password ?: throw BackupFormatException(Failure.NO_PASSWORD_SLOT)
        val wrappingKey = derive(slot.salt, slot.settings)
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(wrappingKey, "AES"), GCMParameterSpec(128, slot.nonce))
                updateAAD(slot.associatedData)
                doFinal(slot.wrapped)
            }
        } finally { wrappingKey.fill(0) }
    }

    /**
     * The keyset under the recovery slot of [header], for the 16 bytes of a parsed kit ([key]; the
     * caller wipes it). No recovery slot: [Failure.NO_KIT_SLOT]. Another kit's slot:
     * [Failure.DIFFERENT_KIT] with the file's kit ID. A low-order E, a zero shared secret or a changed
     * byte: [Failure.WRONG_SECRET_OR_DAMAGED]. The caller wipes the result.
     */
    fun openWithKit(header: Header, key: ByteArray): ByteArray {
        require(key.size == RecoveryKit.KEY_BYTES)
        val slot = header.recovery ?: throw BackupFormatException(Failure.NO_KIT_SLOT)
        return RecoveryKit.derive(key).use { kit ->
            if (!MessageDigest.isEqual(kit.id, slot.kitId)) throw BackupFormatException(Failure.DIFFERENT_KIT, slot.kitId)
            RecoveryKit.open(kit.privateKey, RecoveryKit.Purpose.BACKUP, slot.sealed, recoveryAssociatedData(slot.kitId))
                ?: throw BackupFormatException(Failure.WRONG_SECRET_OR_DAMAGED)
        }
    }

    /**
     * The decrypted Tink stream that follows the header in [body], with the opened [keyset], which this
     * wipes. Tink refuses a keyset it can't use as a streaming key (a GeneralSecurityException, as before).
     */
    fun decryptingStream(keyset: ByteArray, body: InputStream): InputStream {
        val handle = try {
            CleartextKeysetHandle.read(BinaryKeysetReader.withBytes(keyset))
        } finally { keyset.fill(0) }
        return handle.getPrimitive(StreamingAead::class.java).newDecryptingStream(body, BODY_ASSOCIATED_DATA)
    }

    // ---- Building (SPEC 4.3, 4.4 and 4.7) -----------------------------------------------------------

    /**
     * A password slot body (a version 2 header without its magic) for [keyset] under [wrappingKey],
     * which is Argon2id(password, [salt], [settings]). The associated data is the version 2 magic and the
     * settings, in every version.
     */
    fun passwordBody(keyset: ByteArray, settings: Settings, salt: ByteArray, nonce: ByteArray, wrappingKey: ByteArray): ByteArray {
        require(settings.valid && salt.size == SALT_BYTES && nonce.size == NONCE_BYTES)
        val settingsBytes = settings.bytes()
        val wrapped = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(wrappingKey, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(MAGIC_V2 + settingsBytes)
            doFinal(keyset)
        }
        return ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).apply {
                write(settingsBytes); write(salt); write(nonce); writeInt(wrapped.size); write(wrapped); flush()
            }
        }.toByteArray()
    }

    /** The associated data of the recovery slot: "PVLT0003" || 0x02 || kitId. */
    internal fun recoveryAssociatedData(kitId: ByteArray): ByteArray = MAGIC_V3 + SLOT_RECOVERY.toByte() + kitId

    /** A recovery slot body: [kitId] || seal([kitPublic], "backup", [keyset]). [kitId] must be the ID of [kitPublic]. */
    fun recoveryBody(keyset: ByteArray, kitPublic: ByteArray, kitId: ByteArray, random: SecureRandom = SecureRandom()): ByteArray {
        require(MessageDigest.isEqual(RecoveryKit.kitId(kitPublic), kitId))
        return kitId + RecoveryKit.seal(kitPublic, RecoveryKit.Purpose.BACKUP, keyset, recoveryAssociatedData(kitId), random)
    }

    /** [recoveryBody] with a given ephemeral private key and nonce: for the shared vectors only. */
    internal fun recoveryBodyWith(keyset: ByteArray, kitPublic: ByteArray, kitId: ByteArray, ephemeral: ByteArray, nonce: ByteArray): ByteArray {
        require(MessageDigest.isEqual(RecoveryKit.kitId(kitPublic), kitId))
        return kitId + RecoveryKit.sealWith(kitPublic, RecoveryKit.Purpose.BACKUP, keyset, recoveryAssociatedData(kitId), ephemeral, nonce)
    }

    /** The version 3 header writers make (SPEC 4.7): the password slot, then the recovery slot. */
    fun v3(passwordBody: ByteArray, recoveryBody: ByteArray): ByteArray =
        build(listOf(Slot(SLOT_PASSWORD, passwordBody), Slot(SLOT_RECOVERY, recoveryBody)))
            .also { parse(it) }

    /**
     * The version 3 header of a new backup key (SPEC 4.7) from the version 2 [header] the password wrap made and a
     * [recoveryBody] for the same keyset: the password slot, then the recovery slot, and nothing else.
     */
    fun withRecoverySlot(header: ByteArray, recoveryBody: ByteArray): ByteArray {
        require(header.size > MAGIC_BYTES && header.copyOf(MAGIC_BYTES).contentEquals(MAGIC_V2)) { "Invalid backup key" }
        return v3(header.copyOfRange(MAGIC_BYTES, header.size), recoveryBody)
    }

    /**
     * Version 3 [header] with the body of its password slot replaced by [passwordBody] (a stronger
     * rewrap, SPEC 4.7). Every other slot stays byte for byte, in its place.
     */
    fun withPasswordBody(header: ByteArray, passwordBody: ByteArray): ByteArray {
        val parsed = parse(header)
        require(parsed.version == 3 && parsed.password != null) { "Invalid backup key" }
        passwordSlot(passwordBody)
        return build(parsed.slots.map { if (it.type == SLOT_PASSWORD) Slot(SLOT_PASSWORD, passwordBody) else it })
    }

    private fun build(slots: List<Slot>): ByteArray {
        require(slots.size in 1..MAX_SLOTS && slots.all { it.type in 0..0xFF && it.body.size in 1..MAX_SLOT_BODY })
        return ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).apply {
                write(MAGIC_V3)
                writeByte(slots.size)
                slots.forEach { slot -> writeByte(slot.type); writeInt(slot.body.size); write(slot.body) }
                flush()
            }
        }.toByteArray()
    }

    /** Why a backup didn't open, by the word the shared vectors use (SPEC 4.6). */
    enum class Failure(val word: String) {
        UNSUPPORTED("unsupported"),
        INVALID("invalid"),
        NO_PASSWORD_SLOT("no-password-slot"),
        NO_KIT_SLOT("no-kit-slot"),
        DIFFERENT_KIT("different-kit"),
        WRONG_SECRET_OR_DAMAGED("wrong-secret-or-damaged"),
    }
}

/**
 * A backup that can't be opened, as [BackupHeader.Failure]. Its message is the text the restore screens
 * already show for [BackupHeader.Failure.UNSUPPORTED] and [BackupHeader.Failure.INVALID], so versions 1 and 2
 * fail exactly as before. [kitId] is the file's kit ID for [BackupHeader.Failure.DIFFERENT_KIT] (public).
 * A wrong password is still an AEADBadTagException.
 */
internal class BackupFormatException(val failure: BackupHeader.Failure, val kitId: ByteArray? = null) :
    IllegalArgumentException(messageOf(failure, kitId)) {
    private companion object {
        fun messageOf(failure: BackupHeader.Failure, kitId: ByteArray?): String = when (failure) {
            BackupHeader.Failure.UNSUPPORTED -> "Unsupported backup format. Update Nuvori to open it."
            BackupHeader.Failure.INVALID -> "Invalid backup header"
            BackupHeader.Failure.NO_PASSWORD_SLOT -> "This backup opens only with its Recovery Kit."
            BackupHeader.Failure.NO_KIT_SLOT -> "This backup was made without a Recovery Kit. Use the master password it was made with."
            BackupHeader.Failure.DIFFERENT_KIT ->
                kitId?.let { "This backup needs the Recovery Kit with kit ID ${RecoveryKit.kitIdText(it)}." }
                    ?: "This backup needs another Recovery Kit."
            BackupHeader.Failure.WRONG_SECRET_OR_DAMAGED -> "Your kit didn't open this backup. The file may be damaged."
        }
    }
}
