package com.privatevault.app.autofill

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Date
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "One fingerprint per sign-in": after the account picker fills a login, the same app or website can open the picker
 * again for up to [SIGN_IN_WINDOW_MS] without a new fingerprint. That covers a password asked on the next page and
 * "Choose another login". The rules are in [signInScope] and [SignInWindowStore].
 *
 * Only a sealed copy of the vault key waits in memory ([SealedVaultKey]). The window ends when its time is up, when the
 * screen turns off, when Autofill is used in another app or site, when Nuvori locks, and with the process. Every doubt
 * leads back to the fingerprint prompt.
 */
internal object SignInUnlock {
    private val store = SignInWindowStore<SealedVaultKey>()
    private val handler = Handler(Looper.getMainLooper())
    private var screen: BroadcastReceiver? = null
    private var app: Context? = null

    /** Opens the window as a login fill closes the picker. Main thread. */
    fun open(context: Context, scope: SignInScope, sealed: SealedVaultKey, unlockedAt: Long) {
        end()
        if (!AutofillPreferences.signInWindow(context)) return
        val now = SystemClock.elapsedRealtime()
        val application = context.applicationContext
        // Screen on counts too: for an app in the background, Android 14 and newer may drop the screen-off notice once
        // the screen is on again and deliver only the newer one.
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = end()
        }
        val listening = runCatching {
            application.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) })
        }.isSuccess
        if (!listening) return
        app = application
        screen = receiver
        val window = store.open(scope, sealed, unlockedAt, now) ?: return end()
        handler.postDelayed(::end, window.endsAt - now)
    }

    /** Whether the picker may try [claim] for [scope] before it asks for a fingerprint. */
    fun mayClaim(context: Context, scope: SignInScope): Boolean =
        AutofillPreferences.signInWindow(context) && store.peek(scope, SystemClock.elapsedRealtime()) != null

    /**
     * The open window for [scope], or null to ask for a fingerprint. Android can hold back notices for an app in the
     * background, so this first waits until every earlier one has arrived ([passedEarlierNotices]): a screen that went
     * off in the meantime has ended the window by then. Main thread.
     */
    suspend fun claim(context: Context, scope: SignInScope): SignInWindowStore.Window<SealedVaultKey>? {
        if (!mayClaim(context, scope)) return null
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        if (keyguard == null || keyguard.isKeyguardLocked || keyguard.isDeviceLocked || !passedEarlierNotices(context.applicationContext)) {
            end()
            return null
        }
        return store.peek(scope, SystemClock.elapsedRealtime())
    }

    /** Autofill was asked for a field: anywhere but the window's own app or site ends it. Any thread. */
    fun leave(packageName: String, identity: String, origin: String?) {
        if (store.leave(packageName, identity, origin)) handler.post { if (!store.isOpen) end() }
    }

    /** Nuvori locked, the screen went off or the time is up. Any thread; the key copy goes at once. */
    fun end() {
        store.end()
        if (Looper.myLooper() != Looper.getMainLooper()) { handler.post { if (!store.isOpen) end() }; return }
        handler.removeCallbacksAndMessages(null)
        screen?.let { receiver -> runCatching { app?.unregisterReceiver(receiver) } }
        screen = null
        app = null
    }

    /**
     * Sends this app one notice of its own and waits for it. Android delivers an app's foreground notices in order, so
     * a waiting screen notice arrives first. The action is random: no other app can send it. False when it doesn't
     * arrive within a second.
     */
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private suspend fun passedEarlierNotices(application: Context): Boolean {
        val arrived = CompletableDeferred<Unit>()
        val action = "vault.autofill.window.${UUID.randomUUID()}"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { arrived.complete(Unit) }
        }
        return try {
            val filter = IntentFilter(action)
            if (android.os.Build.VERSION.SDK_INT >= 33) application.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else application.registerReceiver(receiver, filter)
            application.sendBroadcast(Intent(action).setPackage(application.packageName).addFlags(Intent.FLAG_RECEIVER_FOREGROUND))
            withTimeoutOrNull(1_000) { arrived.await() } != null
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { false }
        finally { runCatching { application.unregisterReceiver(receiver) } }
    }
}

/**
 * The vault key, encrypted with a key that stays in the phone's Keystore, works only while the phone is unlocked and
 * expires with the longest possible window. Each [seal] replaces that key, so an older copy can't be opened again.
 */
internal class SealedVaultKey private constructor(private val iv: ByteArray, private val ciphertext: ByteArray) {
    /** The vault key; the caller wipes it. Throws when the phone refuses. */
    fun open(): ByteArray {
        val key = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(ALIAS, null) as? SecretKey
            ?: error("No window key")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    companion object {
        private const val ALIAS = "nuvori_autofill_sign_in_window"

        /** Blocking: call off the main thread. Null when this phone can't, and the next fill then asks as before. */
        fun seal(vaultKey: ByteArray): SealedVaultKey? = runCatching {
            val end = Date(System.currentTimeMillis() + SIGN_IN_WINDOW_MAX_MS)
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeyValidityForOriginationEnd(end)
                .setKeyValidityForConsumptionEnd(end)
                .setUnlockedDeviceRequired(true)
                .build())
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, generator.generateKey())
            val ciphertext = cipher.doFinal(vaultKey)
            SealedVaultKey(cipher.iv, ciphertext)
        }.getOrNull()
    }
}
