package com.privatevault.app.passkeys

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * PK-1 on this device: the [PasskeySiteIndex] file in `noBackupFilesDir` and its HMAC key in Android Keystore, which
 * can't be exported and needs no user authentication (Android's passkey sheet asks while the vault is locked).
 *
 * The unlocked vault writes the index ([refresh]) at every unlock and after every change of its passkeys: create,
 * delete, sync, transfer, restore. Leaving a sync group or a restore starts again under a new key. A write that fails
 * deletes the file, so Nuvori offers itself as before. The Settings switch turns it off and deletes file and key.
 */
internal object PasskeySiteIndexStore {
    private const val FILE = "passkey-site-index"
    private const val KEY_ALIAS = "nuvori_passkey_site_index_v1"
    private const val PREFERENCES = "vault_preferences"
    private const val ENABLED = "passkey_site_index"
    /** One writer at a time, and each reads the vault inside the lock, so the last write has the newest passkeys. */
    private val writes = Mutex()

    /** "Offer Nuvori only where it has a passkey". On by default. */
    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(ENABLED, true)

    /**
     * Off deletes the index and its key now. On writes nothing yet: call [refresh] next. The choice itself is saved in
     * memory at once, so quick taps keep their order: each [refresh] and [wipe] reads it inside the lock.
     */
    suspend fun setEnabled(context: Context, on: Boolean) {
        val app = context.applicationContext
        app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, on).apply()
        if (!on) wipe(app)
    }

    /**
     * Rewrites the index from [readRpIds] (one RP ID per passkey in the open vault). With [newKey], the file and the key
     * go first. Runs to the end even if the caller is cancelled, and never throws: a vault that can't be read or a
     * write that fails leaves no index.
     */
    suspend fun refresh(context: Context, newKey: Boolean = false, readRpIds: suspend () -> List<String>) {
        val app = context.applicationContext
        withContext(NonCancellable + Dispatchers.IO) {
            writes.withLock {
                if (newKey) erase(app, key = true)
                if (!enabled(app)) { erase(app, key = false); return@withLock }
                val rpIds = try { readRpIds() } catch (_: Exception) { null }
                if (rpIds == null) { erase(app, key = false); return@withLock }
                try { write(app, rpIds) } catch (_: Exception) { erase(app, key = false) }
            }
        }
    }

    /** Deletes the index and its key ("Leave the group", the Settings switch). */
    suspend fun wipe(context: Context) {
        val app = context.applicationContext
        withContext(NonCancellable + Dispatchers.IO) { writes.withLock { erase(app, key = true) } }
    }

    /**
     * What the index says about [rpId]. Blocking (Keystore and a small file): call it off the main thread.
     * [changesWaiting] says whether passkey changes from other devices wait to apply. Never throws.
     */
    fun answer(context: Context, rpId: String, changesWaiting: () -> Boolean): PasskeySiteIndex.Answer = try {
        val app = context.applicationContext
        val key = if (enabled(app)) existingKey() else null
        if (key == null) PasskeySiteIndex.Answer.UNKNOWN
        else macWith(key).let { mac -> PasskeySiteIndex.answer(read(app, mac), rpId, mac, changesWaiting) }
    } catch (_: Exception) { PasskeySiteIndex.Answer.UNKNOWN }

    private fun write(context: Context, rpIds: List<String>) {
        val mac = macWith(existingKey() ?: createKey())
        if (PasskeySiteIndex.unchanged(read(context, mac), rpIds, mac)) return
        val bytes = PasskeySiteIndex.encode(rpIds, mac) ?: run { erase(context, key = false); return }
        // A new file renamed over the old one: a lookup reads the old index or the new one, never half of one.
        val target = file(context)
        val temporary = File(target.path + ".new")
        try {
            FileOutputStream(temporary).use { it.write(bytes); it.fd.sync() }
            check(temporary.renameTo(target)) { "Couldn't replace the passkey site index" }
        } finally { temporary.delete() }
    }

    private fun read(context: Context, mac: (ByteArray) -> ByteArray): PasskeySiteIndex.Snapshot? {
        val file = file(context)
        if (!file.exists() || file.length() > PasskeySiteIndex.MAX_BYTES) return null
        return PasskeySiteIndex.decode(file.readBytes(), mac)
    }

    private fun erase(context: Context, key: Boolean) {
        val target = file(context)
        File(target.path + ".new").delete()
        target.delete()
        if (key) runCatching { keyStore().deleteEntry(KEY_ALIAS) }
    }

    private fun file(context: Context) = File(context.noBackupFilesDir, FILE)

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun existingKey(): SecretKey? = keyStore().getKey(KEY_ALIAS, null) as? SecretKey

    /** HMAC-SHA256, in the trusted execution environment: StrongBox would make every lookup slow. */
    private fun createKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN).build())
        generateKey()
    }

    private fun macWith(key: SecretKey): (ByteArray) -> ByteArray = { data ->
        Mac.getInstance("HmacSHA256").run { init(key); doFinal(data) }
    }
}
