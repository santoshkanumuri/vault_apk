package com.privatevault.app.pins

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.privatevault.app.R
import com.privatevault.app.security.VaultKeyManager
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/*
 * The gate in front of every PIN: a fresh fingerprint or face proven by a key of its own, or the master password. It
 * guards the app's own reading of a PIN; the PIN itself is protected by the vault's encryption like every item.
 */

/**
 * The key behind the fingerprint check. It encrypts nothing kept: only a real Class 3 check lets it encrypt. Android
 * drops it for good when a fingerprint or face is added or all are removed, and nothing here makes a new one by itself:
 * only [prepareAfterMasterPassword] does, so call that only right after the master password was right.
 */
internal object PinKey {
    private const val ALIAS = "nuvori_pin_gate"
    private const val PREFERENCES = "pin_gate"
    private const val MADE = "key_made"

    /** The phone has a Class 3 fingerprint or face set up. */
    fun strongBiometric(context: Context): Boolean = BiometricManager.from(context)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    /** A cipher that waits for its check, or why there is none. */
    fun start(context: Context): Pair<PinKeyState, Cipher?> = try {
        val key = keyStore().getKey(ALIAS, null) as? SecretKey
        if (key == null) PinCheckRules.withoutKey(preferences(context).getBoolean(MADE, false)) to null
        else PinKeyState.READY to Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
    } catch (failure: Exception) {
        PinCheckRules.stateAfter(failure) to null
    }

    /** Why the master password is needed before the fingerprint or face shows PINs, or null. */
    fun waitsForPassword(context: Context): PinPasswordReason? =
        PinCheckRules.waitsForPassword(strongBiometric(context), start(context).first)

    /**
     * Makes the key when there is no usable one and a strong fingerprint or face is set up ([PinCheckRules.makesKey]).
     * [inPinCheck]: the password was asked for by the PIN check. Never throws.
     */
    fun prepareAfterMasterPassword(context: Context, inPinCheck: Boolean) {
        runCatching {
            if (!PinCheckRules.makesKey(strongBiometric(context), start(context).first, inPinCheck)) return
            keyStore().deleteEntry(ALIAS)
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setUserAuthenticationRequired(true)
                    .apply {
                        // A check for each use, and never the screen lock.
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                        } else {
                            @Suppress("DEPRECATION")
                            setUserAuthenticationValidityDurationSeconds(-1)
                        }
                    }
                    .setInvalidatedByBiometricEnrollment(true)
                    .build()
            )
            generator.generateKey()
            preferences(context).edit().putBoolean(MADE, true).commit()
        }
    }

    private fun preferences(context: Context) = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
}

/**
 * Proof that the check for one PIN passed, moments ago, while this vault was open. Only a cipher that really encrypted
 * after the prompt, or the right master password, makes one. It opens its PIN once ([open]).
 */
internal class PinProof private constructor(private val pinId: String, private val session: ByteArray, private val madeAt: Long) {
    private var used = false

    /** True once, for this PIN, in the unlock it was made in ([session] is that unlock's key array), within 20 seconds. */
    @Synchronized
    fun open(pinId: String, session: ByteArray, now: Long = SystemClock.elapsedRealtime()): Boolean {
        val opens = !used && this.session === session && PinCheckRules.opens(this.pinId, madeAt, pinId, now)
        used = true
        return opens
    }

    override fun toString() = "PinProof"

    /** A fingerprint or face check of one PIN, ready to ask. */
    internal class Fingerprint private constructor(private val pinId: String, private val session: ByteArray, private val cipher: Cipher) {
        fun cryptoObject() = BiometricPrompt.CryptoObject(cipher)

        /**
         * After the prompt reported success. The key needs a fresh check for each use, so the cipher only encrypts when
         * Android really checked: a faked callback makes no proof.
         */
        fun passed(): PinProof? = runCatching { cipher.doFinal(ByteArray(16)).isNotEmpty() }.getOrDefault(false)
            .let { proven -> if (proven) PinProof(pinId, session, SystemClock.elapsedRealtime()) else null }

        companion object {
            /** Only with the gate's own key ([PinKey]); otherwise why there is no fingerprint check. */
            fun start(context: Context, pinId: String, session: ByteArray): Pair<PinKeyState, Fingerprint?> {
                val (state, cipher) = PinKey.start(context)
                return state to cipher?.let { Fingerprint(pinId, session, it) }
            }
        }
    }

    companion object {
        /**
         * Checks [password] against the open vault's key. Slow on purpose (about a second): call it off the main thread.
         * Null for a wrong password; throws when the check couldn't run. The caller wipes [password].
         */
        fun fromMasterPassword(pinId: String, session: ByteArray, password: CharArray, keys: VaultKeyManager): PinProof? {
            val opened = try { keys.unlock(password) } catch (_: GeneralSecurityException) { return null }
            val right = try { MessageDigest.isEqual(opened, session) } finally { opened.fill(0) }
            return if (right) PinProof(pinId, session, SystemClock.elapsedRealtime()) else null
        }
    }
}

/** How a check starts: with [fingerprint], or, when that is null, with the master password because of [reason]. */
internal class PinStart(val fingerprint: PinProof.Fingerprint?, val reason: PinPasswordReason) {
    companion object {
        fun of(context: Context, pinId: String, session: ByteArray): PinStart {
            val strong = PinKey.strongBiometric(context)
            val (state, ready) = PinProof.Fingerprint.start(context, pinId, session)
            val asksFingerprint = PinCheckRules.check(strong, state) == PinCheck.FINGERPRINT_OR_FACE
            return PinStart(ready.takeIf { asksFingerprint }, PinCheckRules.passwordReason(strong, state))
        }
    }
}

/** What the master password check answered. */
internal sealed interface PinPasswordResult {
    class Passed(val proof: PinProof) : PinPasswordResult
    /** The vault locks after [left] more. */
    class Wrong(val left: Int) : PinPasswordResult
    /** One wrong password too many: the vault is locked. */
    data object Locked : PinPasswordResult
    /** Too many wrong passwords here or on the lock screen: [time] left before the next try ("30 seconds"). */
    class Wait(val time: String) : PinPasswordResult
    /** The check couldn't run, or the vault locked meanwhile. */
    data object NotChecked : PinPasswordResult
}

/** How Android's prompt ended. */
internal sealed interface PinPromptResult {
    class Passed(val proof: PinProof) : PinPromptResult
    /** "Use master password", the prompt's own button. */
    data object UsePassword : PinPromptResult
    data object Cancelled : PinPromptResult
    /** Locked out, no longer set up, or not proven: the master password is asked for instead. */
    data object NotRead : PinPromptResult
}

/**
 * Asks for the fingerprint or face. The prompt never names the PIN. Its negative button is the master password, for a
 * finger that won't read. [onResult] runs once, on the main thread.
 */
internal fun askPinFingerprint(activity: FragmentActivity, check: PinProof.Fingerprint, copy: Boolean,
    onResult: (PinPromptResult) -> Unit): BiometricPrompt {
    var ended = false
    fun end(result: PinPromptResult) { if (!ended) { ended = true; onResult(result) } }
    val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val proof = check.passed()
                end(if (proof != null) PinPromptResult.Passed(proof) else PinPromptResult.NotRead)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = end(when (errorCode) {
                BiometricPrompt.ERROR_NEGATIVE_BUTTON -> PinPromptResult.UsePassword
                BiometricPrompt.ERROR_USER_CANCELED, BiometricPrompt.ERROR_CANCELED, BiometricPrompt.ERROR_TIMEOUT -> PinPromptResult.Cancelled
                else -> PinPromptResult.NotRead
            })
        })
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(activity.getString(R.string.pins_check_title))
        .setSubtitle(activity.getString(if (copy) R.string.pins_check_copy else R.string.pins_check_show))
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .setNegativeButtonText(activity.getString(R.string.use_master_password))
        .build()
    prompt.authenticate(info, check.cryptoObject())
    return prompt
}
