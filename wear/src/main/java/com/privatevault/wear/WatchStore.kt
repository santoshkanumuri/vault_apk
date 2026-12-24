package com.privatevault.wear

import android.app.KeyguardManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.privatevault.app.watch.WatchAck
import com.privatevault.app.watch.WatchDisplay
import com.privatevault.app.watch.WatchLink
import com.privatevault.app.watch.WatchSnapshot
import com.privatevault.app.watch.WatchStatus
import com.privatevault.app.watch.WatchSync
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class WatchStore private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("watch_pair", Context.MODE_PRIVATE)
    private val snapshotFile = AtomicFile(File(context.filesDir, "watch_codes"))
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun isSecure(): Boolean = (context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure

    /** The Data Layer node of the phone that paired this watch (M-02), or null for a pairing made before this check. */
    fun pairedNode(): String? = prefs.getString(PAIRED_NODE, null)

    @Synchronized fun pair(vaultId: String, key: ByteArray, node: String) {
        require(isSecure() && vaultId.length in 1..100 && key.size == 32 && node.length in 1..200)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val wrapped = cipher.doFinal(key)
        val previous = prefs.getString("vault_id", null)
        val previousKey = readKey()
        val keyChanged = previousKey?.contentEquals(key) != true
        previousKey?.fill(0)
        require(prefs.edit().putString("vault_id", vaultId).putString(PAIRED_NODE, node)
            .putString("wrapped_key", android.util.Base64.encodeToString(cipher.iv + wrapped, android.util.Base64.NO_WRAP)).commit())
        if (previous != vaultId) {
            snapshotFile.delete()
            prefs.edit().remove(SYNCED_AT).remove(RECENT_IDS).commit()
        } else if (keyChanged) snapshotFile.delete() // Each pairing sends a new key; the old copy can no longer be read.
        linkPrefs.edit().clear().commit()
    }

    private val deliveries = Any()

    /**
     * Reads what waits and applies it without another delivery in between, so an older copy can't come back after a
     * newer one, or after a removal. It may wait for the Data Layer: never on the main thread.
     */
    fun <T> delivering(block: () -> T): T = synchronized(deliveries, block)

    @Synchronized fun apply(payload: ByteArray): Boolean {
        if (!isSecure()) { clear(); return false }
        val key = readKey() ?: return false
        try {
            val plaintext = WatchSync.decrypt(key, payload)
            try {
                val snapshot = WatchSync.decode(plaintext)
                if (snapshot.vaultId != prefs.getString("vault_id", null)) return false
                // The same data item is offered again each time the app opens; only a new copy is written and dated.
                val stored = runCatching { snapshotFile.openRead().use { it.readBytes() } }.getOrNull()
                if (stored != null && stored.contentEquals(payload)) return true
                val output = snapshotFile.startWrite()
                try { output.write(payload); snapshotFile.finishWrite(output) }
                catch (failure: Exception) { snapshotFile.failWrite(output); throw failure }
                prefs.edit().putLong(SYNCED_AT, System.currentTimeMillis()).apply()
                return true
            } finally { plaintext.fill(0) }
        } finally { key.fill(0) }
    }

    @Synchronized fun read(): WatchSnapshot? {
        if (!isSecure()) { clear(); return null }
        val key = readKey() ?: return null
        return try {
            val payload = runCatching { snapshotFile.openRead().use { it.readBytes() } }.getOrNull() ?: return null
            val plaintext = WatchSync.decrypt(key, payload)
            try { WatchSync.decode(plaintext).takeIf { it.vaultId == prefs.getString("vault_id", null) } }
            finally { plaintext.fill(0) }
        } catch (_: Exception) { null }
        finally { key.fill(0) }
    }

    /** The name of the copy on this watch ([WatchLink.digest]), or null when there is none. */
    @Synchronized fun digest(): String? =
        runCatching { snapshotFile.openRead().use { it.readBytes() } }.getOrNull()?.let(WatchLink::digest)

    /** What the phone last said about its copy ([WatchStatus]). Not secret: a time, a checksum and a flag. */
    fun status(): WatchStatus? = linkPrefs.getString(STATUS, null)?.let { WatchStatus.parse(it.toByteArray()) }

    /** Null, from an older phone, clears it. Returns true when it changed. */
    @Synchronized fun setStatus(status: WatchStatus?): Boolean {
        if (status() == status) return false
        linkPrefs.edit().apply { if (status == null) remove(STATUS) else putString(STATUS, status.encode().toString(Charsets.UTF_8)) }.commit()
        return true
    }

    /** The watch's answer to its phone, or null on a watch that was never connected. */
    @Synchronized fun ack(): WatchAck? {
        val paired = prefs.contains("vault_id")
        if (!paired && !linkPrefs.getBoolean(ERASED, false)) return null
        val has = if (paired) digest() else null
        return WatchAck(has.orEmpty(), if (has == null) 0L else syncedAt().coerceAtLeast(0L), isSecure())
    }

    /** When the phone last delivered a new copy, or 0. Wall-clock time of this watch. */
    fun syncedAt(): Long = prefs.getLong(SYNCED_AT, 0L)

    /** Account ids opened recently on this watch, newest first. Ids only: names and secrets stay in the encrypted copy. */
    fun recentIds(): List<String> = prefs.getString(RECENT_IDS, null).orEmpty().split('\n').filter(String::isNotBlank)

    @Synchronized fun markUsed(id: String) {
        if (id.isBlank() || '\n' in id) return
        prefs.edit().putString(RECENT_IDS, WatchDisplay.recordRecent(recentIds(), id).joinToString("\n")).apply()
    }

    private val linkPrefs = context.getSharedPreferences("watch_link", Context.MODE_PRIVATE)
    private val appearancePrefs = context.getSharedPreferences("watch_appearance", Context.MODE_PRIVATE)

    /** The vault accent id sent by the phone, or null for the default green. Not secret, so not in the pairing file. */
    fun accent(): String? = appearancePrefs.getString("accent", null)

    /** The background id sent by the phone, or null for the default. */
    fun surface(): String? = appearancePrefs.getString("surface", null)

    /** Stores validated ids; null clears one. Returns true when something changed. */
    @Synchronized fun setAppearance(accent: String?, surface: String?): Boolean {
        if (accent() == accent && surface() == surface) return false
        appearancePrefs.edit().apply {
            if (accent == null) remove("accent") else putString("accent", accent)
            if (surface == null) remove("surface") else putString("surface", surface)
        }.commit()
        return true
    }

    @Synchronized fun clear() {
        // Remembered, so the phone can say why the watch has no codes ([ack]).
        val erased = linkPrefs.getBoolean(ERASED, false) || prefs.contains("vault_id")
        snapshotFile.delete()
        prefs.edit().clear().commit()
        linkPrefs.edit().clear().putBoolean(ERASED, erased).commit()
        keyStore.deleteEntry("nuvori_watch_wrap")
    }

    private fun readKey(): ByteArray? {
        val encoded = prefs.getString("wrapped_key", null) ?: return null
        return runCatching {
            val bytes = android.util.Base64.decode(encoded, android.util.Base64.NO_WRAP)
            require(bytes.size >= 29)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            cipher.doFinal(bytes, 12, bytes.size - 12)
        }.getOrNull()
    }

    // No setUnlockedDeviceRequired: WatchSyncService applies snapshots in the background, often while the watch is
    // locked or off the wrist. With that flag, a removal (empty snapshot) could not erase codes on a locked, lost watch.
    private fun wrappingKey(): SecretKey {
        (keyStore.getKey("nuvori_watch_wrap", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("nuvori_watch_wrap", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }

    companion object {
        private const val SYNCED_AT = "synced_at"
        private const val RECENT_IDS = "recent_ids"
        private const val PAIRED_NODE = "paired_node"
        private const val STATUS = "status"
        private const val ERASED = "erased"
        @Volatile private var instance: WatchStore? = null
        fun get(context: Context): WatchStore = instance ?: synchronized(this) {
            instance ?: WatchStore(context.applicationContext).also { instance = it }
        }
    }
}
