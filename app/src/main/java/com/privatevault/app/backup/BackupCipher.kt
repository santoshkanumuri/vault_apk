package com.privatevault.app.backup

import com.google.crypto.tink.BinaryKeysetReader
import com.google.crypto.tink.BinaryKeysetWriter
import com.google.crypto.tink.CleartextKeysetHandle
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.config.TinkConfig
import com.privatevault.app.security.KdfParams
import com.privatevault.app.security.PasswordCrypto
import com.privatevault.app.security.RecoveryKitRules
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * The `.pvault` envelope. Format `PVLT0002` (written since the timed Argon2id settings):
 *
 * ```
 * "PVLT0002" | memory KiB, iterations, parallelism (3 x int32) | salt (16) | nonce (12)
 *            | wrapped length (int32) | wrapped keyset | Tink streaming AEAD body
 * ```
 *
 * Format `PVLT0001` (2.3.1 and earlier) has no settings after the magic and always used
 * [KdfParams.LEGACY]. Format `PVLT0003` (Recovery Kit, SPEC 4) holds a list of slots: the password
 * slot is a `PVLT0002` header without its magic, and a recovery slot seals the same keyset to a
 * Recovery Kit. Every format opens ([BackupHeader] reads them). A new key is `PVLT0002`, or
 * `PVLT0003` with a password slot and a recovery slot when the caller passes this device's kit
 * (SPEC 4.7: a record whose MAC checked out with the open vault key just now).
 *
 * The wrapped keyset is a Tink `AES128_GCM_HKDF_1MB` keyset, sealed with AES-256-GCM under
 * Argon2id(password, salt). The associated data is everything before the salt: the magic, and in
 * format 2 the settings too, so a changed setting cannot go unnoticed. The body is encrypted with
 * that keyset and the associated data `private-vault-backup-v1`.
 *
 * A [Key] holds one header and its keyset. A manual export makes a new key each time. Google Drive
 * backups make one key when they are turned on and reuse it, so a scheduled backup needs no
 * password: every Tink stream picks its own random salt and nonce prefix, so reusing the keyset is
 * safe, and every file still opens with the password and [decrypt].
 */
internal object BackupCipher {
    private val MAGIC_V1 = BackupHeader.MAGIC_V1
    private val MAGIC = BackupHeader.MAGIC_V2
    private val MAGIC_V3 = BackupHeader.MAGIC_V3
    private const val SETTINGS_BYTES = BackupHeader.SETTINGS_BYTES
    private val ASSOCIATED_DATA = BackupHeader.BODY_ASSOCIATED_DATA
    private const val SALT_BYTES = BackupHeader.SALT_BYTES
    private const val NONCE_BYTES = BackupHeader.NONCE_BYTES
    private const val MAX_WRAPPED_KEY = BackupHeader.MAX_WRAPPED_KEY
    private const val KEY_TEMPLATE = "AES128_GCM_HKDF_1MB"

    init { TinkConfig.register() }

    /** One backup key: the file header and the plain serialized keyset. [close] clears the keyset. */
    class Key internal constructor(val header: ByteArray, keyset: ByteArray) : AutoCloseable {
        private val secret = keyset
        internal fun keyset(): ByteArray = secret
        override fun close() { secret.fill(0) }
    }

    /**
     * Makes a new keyset and wraps it with [password] under [kdf]: the vault's own timed settings,
     * so the file costs an attacker as much per guess as the vault. With [kit], the keyset is also
     * sealed to that Recovery Kit in a second slot (`PVLT0003`, password slot first); without one the
     * header is `PVLT0002`, byte for byte as before. Slow on purpose (Argon2id); call off the main thread.
     */
    fun create(password: CharArray, kdf: KdfParams, random: SecureRandom = SecureRandom(),
        kit: RecoveryKitRules.DeviceKit.Kit? = null): Key {
        require(password.size >= PasswordCrypto.MIN_PASSWORD_LENGTH) { "The password is too short" }
        val keyset = KeysetHandle.generateNew(KeyTemplates.get(KEY_TEMPLATE))
        val serialized = ByteArrayOutputStream().also {
            CleartextKeysetHandle.write(keyset, BinaryKeysetWriter.withOutputStream(it))
        }.toByteArray()
        val header = wrapKeyset(serialized, password, kdf, random)
        if (kit == null) return Key(header, serialized)
        return try {
            Key(BackupHeader.withRecoverySlot(header, BackupHeader.recoveryBody(serialized, kit.publicKey, kit.id, random)), serialized)
        } catch (failure: Exception) {
            serialized.fill(0)
            throw failure
        }
    }

    /**
     * The same keyset under new settings: a backup key from 2.3.1 or earlier moves to [kdf]. The
     * files already made with [key] keep opening, because each file carries its own header. In a
     * `PVLT0003` key only the password slot changes; every other slot stays byte for byte, in its place.
     */
    fun rewrap(key: Key, password: CharArray, kdf: KdfParams, random: SecureRandom = SecureRandom()): Key {
        val keyset = key.keyset().copyOf()
        try {
            val wrapped = wrapKeyset(keyset, password, kdf, random)
            val header = if (BackupHeader.isV3(key.header)) {
                BackupHeader.withPasswordBody(key.header, wrapped.copyOfRange(MAGIC.size, wrapped.size))
            } else wrapped
            return Key(header, keyset)
        } catch (failure: Exception) {
            keyset.fill(0)
            throw failure
        }
    }

    /** The settings that [key] was wrapped with: those of its password slot. */
    fun settings(key: Key): KdfParams {
        val settings = (BackupHeader.parse(key.header).password ?: throw IllegalArgumentException("Invalid backup key")).settings
        return KdfParams(settings.memoryKib, settings.iterations, settings.parallelism)
    }

    /** True when [password] opens the header of [key]. Slow (Argon2id). */
    fun opens(key: Key, password: CharArray): Boolean =
        runCatching { unwrapKeyset(BackupHeader.parse(key.header), password).fill(0) }.isSuccess

    /**
     * The kit ID in the recovery slot of [key], or null for a key without one (every `PVLT0001` and
     * `PVLT0002` key). A stored Drive key is used only while it matches this device's kit (SPEC 4.7,
     * [RecoveryKitRules.keyMatches]).
     */
    fun kitId(key: Key): ByteArray? = BackupHeader.parse(key.header).recovery?.kitId?.copyOf()

    /** A `PVLT0002` header: the magic, then [BackupHeader.passwordBody]. */
    private fun wrapKeyset(serialized: ByteArray, password: CharArray, kdf: KdfParams, random: SecureRandom): ByteArray {
        require(kdf.valid) { "Invalid key settings" }
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val wrappingKey = PasswordCrypto.derive(password, salt, kdf)
        val body = try {
            BackupHeader.passwordBody(serialized, BackupHeader.Settings(kdf.memoryKib, kdf.iterations, kdf.parallelism), salt, nonce, wrappingKey)
        } catch (failure: Exception) {
            serialized.fill(0)
            throw failure
        } finally {
            wrappingKey.fill(0)
        }
        return MAGIC + body
    }

    /** The keyset under the password slot of [header], with Argon2id under the slot's own settings. */
    private fun unwrapKeyset(header: BackupHeader.Header, password: CharArray): ByteArray =
        BackupHeader.openWithPassword(header) { salt, settings ->
            val kdf = KdfParams(settings.memoryKib, settings.iterations, settings.parallelism)
            require(kdf.valid) { "Invalid backup header" }
            PasswordCrypto.derive(password, salt, kdf)
        }

    /**
     * Writes the header of [key] to [output] and returns the stream for the backup body. Closing
     * the returned stream finishes the last authenticated segment and closes [output].
     */
    fun encrypt(output: OutputStream, key: Key): OutputStream {
        output.write(key.header)
        val handle = CleartextKeysetHandle.read(BinaryKeysetReader.withBytes(key.keyset()))
        return handle.getPrimitive(StreamingAead::class.java).newEncryptingStream(output, ASSOCIATED_DATA)
    }

    /**
     * Reads the header from [input], opens the keyset with [password], and returns the decrypted
     * body. A wrong password or a changed header fails here; a changed body fails while reading.
     * A `PVLT0003` file opens through its password slot; one without a password slot throws
     * [BackupFormatException] with [BackupHeader.Failure.NO_PASSWORD_SLOT].
     */
    fun decrypt(input: InputStream, password: CharArray): InputStream {
        val data = DataInputStream(input)
        return BackupHeader.decryptingStream(unwrapKeyset(BackupHeader.read(data), password), data)
    }

    /**
     * [decrypt] with the 16 key bytes of a parsed Recovery Kit (`RecoveryKit.parse`) instead of a
     * password: opens the recovery slot of a `PVLT0003` file. Fails with [BackupFormatException]:
     * [BackupHeader.Failure.NO_KIT_SLOT] (every `PVLT0001` and `PVLT0002` file),
     * [BackupHeader.Failure.DIFFERENT_KIT] or [BackupHeader.Failure.WRONG_SECRET_OR_DAMAGED]. The caller
     * wipes [key].
     */
    fun decryptWithKit(input: InputStream, key: ByteArray): InputStream {
        val data = DataInputStream(input)
        return BackupHeader.decryptingStream(BackupHeader.openWithKit(BackupHeader.read(data), key), data)
    }

    /** `header length (int32) | header | keyset`, for [DriveBackupKeyFile]. The caller encrypts it. */
    fun encode(key: Key): ByteArray {
        val keyset = key.keyset()
        return ByteBuffer.allocate(4 + key.header.size + keyset.size)
            .putInt(key.header.size).put(key.header).put(keyset).array()
    }

    /**
     * The key that [encode] wrote. A `PVLT0001` or `PVLT0002` header is taken as before; a `PVLT0003`
     * header (up to [BackupHeader.MAX_V3_HEADER] bytes) must be exactly one valid header with a
     * password slot.
     */
    fun decode(bytes: ByteArray): Key {
        val buffer = ByteBuffer.wrap(bytes)
        val headerSize = buffer.int
        require(headerSize in MAGIC.size + SALT_BYTES + NONCE_BYTES + 5..BackupHeader.MAX_V3_HEADER &&
            headerSize < bytes.size - 4) { "Invalid backup key" }
        val header = ByteArray(headerSize).also(buffer::get)
        val magic = header.copyOfRange(0, MAGIC.size)
        when {
            magic.contentEquals(MAGIC) || magic.contentEquals(MAGIC_V1) ->
                require(headerSize <= MAX_WRAPPED_KEY + 64 + SETTINGS_BYTES) { "Invalid backup key" }
            magic.contentEquals(MAGIC_V3) -> require(BackupHeader.isStorableV3(header)) { "Invalid backup key" }
            else -> throw IllegalArgumentException("Invalid backup key")
        }
        val keyset = ByteArray(buffer.remaining()).also(buffer::get)
        return Key(header, keyset)
    }
}
