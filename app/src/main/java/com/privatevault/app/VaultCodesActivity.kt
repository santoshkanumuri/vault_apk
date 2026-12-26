package com.privatevault.app

import androidx.compose.ui.res.stringResource
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.FilledTonalButton
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.controls.TextButton
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.privatevault.app.data.VaultDatabase
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultPasskey
import com.privatevault.app.sync.AndroidDeviceIdentityStore
import com.privatevault.app.sync.captureEntryUpserts
import com.privatevault.app.security.BiometricGate
import com.privatevault.app.security.CodeToCopy
import com.privatevault.app.security.Totp
import com.privatevault.app.security.VaultKeyManager
import com.privatevault.app.security.recentCodeApp
import com.privatevault.app.security.appSigningIdentity
import com.privatevault.app.security.loginAuthorizedForDestination
import com.privatevault.app.security.possibleLoginMatches
import com.privatevault.app.security.pickerBrowsing
import com.privatevault.app.security.LoginMatchTier
import com.privatevault.app.security.PickerFillGrant
import com.privatevault.app.security.pickerFillAllowed
import com.privatevault.app.security.rankLoginSearch
import com.privatevault.app.security.sortedByUse
import com.privatevault.app.data.logPasskeyEvents
import com.privatevault.app.security.registrableDomain
import com.privatevault.app.security.sameSiteSavedOrigin
import com.privatevault.app.autofill.AutofillPreferences
import com.privatevault.app.autofill.LoginFillRequest
import com.privatevault.app.autofill.PendingLoginFills
import com.privatevault.app.autofill.PendingProfileFills
import com.privatevault.app.autofill.CARD_FILL_TOKEN
import com.privatevault.app.autofill.CardDetails
import com.privatevault.app.autofill.CardFillRequest
import com.privatevault.app.autofill.CardValue
import com.privatevault.app.autofill.PendingCardFills
import com.privatevault.app.autofill.cardFillValues
import com.privatevault.app.autofill.PROFILE_FILL_TOKEN
import com.privatevault.app.autofill.ProfileFillRequest
import com.privatevault.app.autofill.autofillProfile
import com.privatevault.app.autofill.profileFillValues
import com.privatevault.app.autofill.PendingLoginSaves
import com.privatevault.app.autofill.CODE_AFTER_LOGIN_MS
import com.privatevault.app.autofill.RecentLoginFill
import com.privatevault.app.autofill.RecentLoginFills
import com.privatevault.app.autofill.SealedVaultKey
import com.privatevault.app.autofill.SignInUnlock
import com.privatevault.app.autofill.signInScope
import com.privatevault.app.security.codeAfterLoginMatches
import com.privatevault.app.autofill.LoginSaveRequest
import com.privatevault.app.autofill.passwordSuggestions
import com.privatevault.app.autofill.saveInfo
import com.privatevault.app.autofill.saveClientState
import com.privatevault.app.autofill.delayedUsernameSave
import com.privatevault.app.passkeys.PasskeyOperation
import com.privatevault.app.security.trustedBrowser
import com.privatevault.app.security.httpsOrigin
import com.privatevault.app.data.EntryType
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.service.autofill.Dataset
import android.widget.RemoteViews
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.crypto.Cipher
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Who is asking: a website (lock icon and host) or an app (its icon, label and package). [claim] is the host an app's
 * WebView says it shows: secondary text only, because the app (not the site) receives what is filled.
 */
private class PickerDestination(val name: String, val detail: String?, val packageName: String?, val claim: String? = null)

/** The picker's hold on the synced website icons in memory. */
private const val SITE_ICON_CACHE_OWNER = "picker"

/**
 * A separate authenticated session. Never borrows the main activity's unlocked state. A login fill may reuse the unlock
 * of the last one in the same app or site for 30 seconds ([SignInUnlock]); everything else asks each time.
 */
class VaultCodesActivity : FragmentActivity() {
    private val gate by lazy { BiometricGate(this) }
    private val keyManager by lazy { VaultKeyManager(this) }
    private var entries by mutableStateOf<List<VaultEntry>>(emptyList())
    /** "Last time: GitHub · octocat" for this login's site (SignInReminders). Null when none or the notice is off. */
    private var signInReminder by mutableStateOf<com.privatevault.app.data.SignInMethod?>(null)
    private var unlocked by mutableStateOf(false)
    private var pickerVisible by mutableStateOf(true)
    private var busy by mutableStateOf(false)
    private var message by mutableStateOf<String?>(null)
    /** A code was chosen just before it expired: it fills when the next one starts ([CodeToCopy.waitBeforeFillMs]). */
    private var waitingForNextCode by mutableStateOf(false)
    private var unlockFailed by mutableStateOf(false)
    private var savingId by mutableStateOf<String?>(null)
    private var authentication: Job? = null
    private var suggestedApp: String? = null
    /** The app's name for Quick copy's "For Splitwise" group; in memory only, like [suggestedApp]. */
    private var suggestedAppLabel: String? = null
    /** Codes tile: the login just filled with a linked code (RecentLoginFills), so its code is suggested first. Id only. */
    private var justFilledLogin: String? = null
    private var loginFill: LoginFillRequest? = null
    /** Profile mode: a contact form's field ids and destination. Only contact-details entries are loaded. */
    private var profileFill: ProfileFillRequest? = null
    /** Card mode: a payment form's field ids and destination. Only card entries are loaded. */
    private var cardFill: CardFillRequest? = null
    /** Details review: contact details a form submitted. Only contact-details entries are loaded. */
    private var profileSave: com.privatevault.app.autofill.ProfileSaveRequest? = null
    /** Whether the picked card's security code is filled too (shown only when the form asks for one). */
    private var includeSecurityCode by mutableStateOf(true)
    /** When this picker was unlocked: a fresh unlock is the consent for the security code for one minute. */
    private var unlockedAt = 0L
    /** The key for a sign-in window, sealed at this picker's own unlock. Null when the window itself unlocked it. */
    private var windowKey: SealedVaultKey? = null
    /** No fingerprint or password for this picker: it may fill, but a change to the vault asks first ([linkAndFill]). */
    private var openedByWindow = false
    private var loginSave: LoginSaveRequest? = null
    private var saveKey: ByteArray? = null
    private var saving: Job? = null
    private var saveMode = false
    /** Host an app's WebView claimed when its login was submitted: the default name of a new login, nothing more. */
    private var saveSite: String? = null
    private var passkeyOperation: com.privatevault.app.passkeys.PasskeyOperation? = null
    private var passwordCredentialOperation: com.privatevault.app.passkeys.PasswordCredentialOperation? = null
    private var passkeys by mutableStateOf<List<com.privatevault.app.data.VaultPasskey>>(emptyList())
    /** "passkey_mark": logins with a passkey for the same account, for the keyboard suggestions. */
    private var passkeyLogins: Set<String> = emptySet()
    /** This device's usage record, read at unlock: orders lists and picks each site's "Most used" item. */
    private var usage by mutableStateOf(com.privatevault.app.security.UsageSnapshot.EMPTY)
    private var selectedUpdate by mutableStateOf<VaultEntry?>(null)
    private var pendingLoginLink by mutableStateOf<VaultEntry?>(null)
    private var generating by mutableStateOf(false)
    private var generationEntry by mutableStateOf<VaultEntry?>(null)
    private var generationUsername by mutableStateOf("")
    /** Length limits and passwordrules of this form's password fields, from the screen Android sent with the request. */
    private val passwordLimits by lazy {
        loginFill?.let { com.privatevault.app.autofill.passwordFieldLimits(intent, it.password, it.newPasswords) }
            ?: com.privatevault.app.autofill.PasswordFieldLimits.NONE
    }
    /** A saved password longer than its field, waiting for "Fill anyway"; [lengthConfirmedFor] is the login the user confirmed. */
    private var longPasswordFill by mutableStateOf<Pair<VaultEntry, () -> Unit>?>(null)
    private var lengthConfirmedFor: String? = null
    private var autofillMode = false
    /** Set when a "Just signed in" tap came too late: the section hides and the normal list remains. */
    private var codeAfterLoginRefused by mutableStateOf(false)
    /** AF-4: set at unlock; the first moment this window is in front, the only matching login fills. */
    private var singleMatchPending = false
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { dismissPicker() }
    private var inactivityTimeoutMs = 60_000L
    private val screenOff = object : BroadcastReceiver() {
        // The phone locks: a later code screen must not count as "just signed in".
        override fun onReceive(context: Context?, intent: Intent?) { RecentLoginFills.clear(); SignInUnlock.end(); dismissPicker() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Draw behind transparent system bars on every API level; NuvoriTheme sets the icon colour from the palette.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        saveMode = intent.hasExtra("login_save_token") || intent.hasExtra("credential_password_create")
        autofillMode = intent.hasExtra("login_fill_token") || saveMode || intent.hasExtra("passkey_create") || intent.hasExtra("credential_password_get") ||
            intent.hasExtra(PROFILE_FILL_TOKEN) || intent.hasExtra(CARD_FILL_TOKEN) ||
            intent.hasExtra(com.privatevault.app.autofill.PROFILE_SAVE_TOKEN)
        if (intent.hasExtra(com.privatevault.app.autofill.PROFILE_SAVE_TOKEN)) {
            profileSave = com.privatevault.app.autofill.PendingProfileSaves.take(intent.getStringExtra(com.privatevault.app.autofill.PROFILE_SAVE_TOKEN))
            val request = profileSave
            if (request == null) { dismissPicker(); return }
            handler.postDelayed({ dismissPicker() }, (request.expiresAt - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0))
        } else if (intent.hasExtra(CARD_FILL_TOKEN)) {
            cardFill = PendingCardFills.take(intent.getStringExtra(CARD_FILL_TOKEN))
            if (cardFill == null) { dismissPicker(); return }
        } else if (intent.hasExtra(PROFILE_FILL_TOKEN)) {
            profileFill = PendingProfileFills.take(intent.getStringExtra(PROFILE_FILL_TOKEN))
            if (profileFill == null) { dismissPicker(); return }
        } else if (intent.hasExtra("passkey_create")) {
            if (Build.VERSION.SDK_INT < 34) { dismissPicker(); return }
            passkeyOperation = runCatching { com.privatevault.app.passkeys.PasskeyOperation.from(this, intent) }.getOrNull()
            if (passkeyOperation == null) { dismissPicker(); return }
            handler.postDelayed({ dismissPicker() }, 120_000)
        } else if (intent.hasExtra("credential_password_get") || intent.hasExtra("credential_password_create")) {
            if (Build.VERSION.SDK_INT < 34) { dismissPicker(); return }
            passwordCredentialOperation = runCatching {
                com.privatevault.app.passkeys.PasswordCredentialOperation.from(this, intent)
            }.getOrNull()
            val operation = passwordCredentialOperation
            if (operation == null) { dismissPicker(); return }
            if (operation.create) {
                loginSave = LoginSaveRequest(
                    operation.destination.packageName,
                    operation.destination.identity,
                    operation.destination.origin,
                    operation.username,
                    operation.password.toCharArray(),
                    android.os.SystemClock.elapsedRealtime() + 120_000,
                )
            } else {
                loginFill = LoginFillRequest(
                    operation.destination.packageName,
                    operation.destination.identity,
                    null,
                    null,
                    null,
                    android.os.SystemClock.elapsedRealtime() + 120_000,
                    operation.destination.origin,
                )
            }
            handler.postDelayed({ dismissPicker() }, 120_000)
        } else if (saveMode) {
            loginSave = PendingLoginSaves.take(intent.getStringExtra("login_save_token"))
            if (loginSave == null) { dismissPicker(); return }
            saveSite = intent.getStringExtra(com.privatevault.app.autofill.SAVE_EMBEDDED_SITE)
                ?.takeIf { loginSave?.origin == null }?.let(::httpsOrigin)?.removePrefix("https://")
            handler.postDelayed({ dismissPicker() }, (requireNotNull(loginSave).expiresAt - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0))
        } else if (autofillMode) {
            loginFill = PendingLoginFills.take(intent.getStringExtra("login_fill_token"))
            if (loginFill == null) { dismissPicker(); return }
        } else {
            suggestedApp = recentCodeApp(this)
            suggestedAppLabel = suggestedApp?.let(::appLabel)?.trim()?.takeIf { it.isNotEmpty() }
            justFilledLogin = RecentLoginFills.peek(android.os.SystemClock.elapsedRealtime())?.entryId
        }
        setContent {
            val preferences = getSharedPreferences("vault_preferences", MODE_PRIVATE)
            val light = preferences.getBoolean("light_mode", false)
            // Device-only convenience: the tab index says nothing about the vault.
            val tabStore = remember {
                QuickAccessTabStore(preferences.getInt("quick_access_tab", 1)) { tab ->
                    preferences.edit().putInt("quick_access_tab", tab).apply()
                }
            }
            NuvoriTheme(dark = !light) {
                CompositionLocalProvider(LocalQuickAccessTabStore provides tabStore) {
                    if (pickerVisible) Picker()
                }
            }
        }
        val sameSignIn = signInWindowScope()?.let { SignInUnlock.mayClaim(this, it) } == true
        if (sameSignIn || (gate.hasValidDailySession && biometricAvailable())) authenticate(null, sameSignIn)
    }

    /** Where this login fill may share one unlock, or null: a code, a new password, a card, a save or Credential Manager. */
    private fun signInWindowScope(): com.privatevault.app.autofill.SignInScope? {
        val request = loginFill?.takeIf { intent.hasExtra("login_fill_token") && passwordCredentialOperation == null && !saveMode } ?: return null
        return signInScope(request.packageName, request.identity, request.origin, request.unverified, request.embeddedWebView,
            codeOrNewPassword = request.otp != null || request.newPasswords.isNotEmpty())
    }

    /** A login went out: the next page of this sign-in, or "Choose another login", needs no new fingerprint for 30 s. */
    private fun openSignInWindow() {
        val sealed = windowKey ?: return
        val scope = signInWindowScope() ?: return
        SignInUnlock.open(this, scope, sealed, unlockedAt)
    }

    private fun biometricAvailable() = BiometricManager.from(this).canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_STRONG
    ) == BiometricManager.BIOMETRIC_SUCCESS

    private suspend fun confirm(cipher: Cipher, title: String): Cipher = suspendCancellableCoroutine { continuation ->
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (!continuation.isActive) return
                    val authenticated = result.cryptoObject?.cipher
                    if (authenticated != null) continuation.resume(authenticated)
                    else continuation.resumeWithException(IllegalStateException())
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException())
                }
            })
        continuation.invokeOnCancellation { prompt.cancelAuthentication() }
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButtonText("Cancel").build(), BiometricPrompt.CryptoObject(cipher))
    }

    /** [sameSignIn]: a sign-in window is open here, so try it before the fingerprint prompt. */
    private fun authenticate(password: CharArray?, sameSignIn: Boolean = false) {
        if (busy || !pickerVisible) { password?.fill('\u0000'); return }
        busy = true
        message = null
        unlockFailed = false
        authentication = lifecycleScope.launch {
            var key: ByteArray? = null
            var windowUnlockedAt: Long? = null
            try {
                val scope = signInWindowScope()
                if (password == null && sameSignIn && scope != null) SignInUnlock.claim(this@VaultCodesActivity, scope)?.let { window ->
                    // Keep ownership here so cancellation still wipes the key.
                    withContext(Dispatchers.IO) { key = runCatching { window.value.open() }.getOrNull() }
                    if (key != null) windowUnlockedAt = window.unlockedAt
                }
                if (key != null) Unit
                else if (password == null) {
                    // No window after all, and no fingerprint session: the master password field is ready.
                    if (sameSignIn && !(gate.hasValidDailySession && biometricAvailable())) return@launch
                    val cipher = gate.dailyDecryptionCipher() ?: error("Expired")
                    key = gate.finishDailyUnlock(confirm(cipher, if (autofillMode) "Unlock autofill" else "Unlock Quick copy"))
                } else {
                    // Keep ownership here so cancellation during derivation still wipes the key.
                    withContext(Dispatchers.IO) { key = keyManager.unlock(password) }
                }
                var loadedPasskeys = emptyList<com.privatevault.app.data.VaultPasskey>()
                var loadedPasskeyLogins = emptySet<String>()
                var loadedUsage = com.privatevault.app.security.UsageSnapshot.EMPTY
                var loadedIcons = emptyList<com.privatevault.app.data.SyncedSiteIcon>()
                var loadedReminder: com.privatevault.app.data.SignInMethod? = null
                var masterInterval = 86_400_000L
                val loaded = withContext(Dispatchers.IO) {
                    // Read the bundled Public Suffix List off the main thread before the picker groups same-site logins
                    // and picks the "Most used" logins (one per site), also where the request names no website.
                    runCatching { com.privatevault.app.security.PublicSuffixList.bundled }
                    loadedUsage = com.privatevault.app.security.ItemUsageStore.snapshot(applicationContext)
                    val database = VaultDatabase.open(applicationContext, requireNotNull(key))
                    try {
                        // H5: changes another device made while Nuvori was locked apply before anything
                        // is shown, so a fill never uses a password that was already changed elsewhere.
                        // Profile and card fills skip it: they never read passwords.
                        if (profileFill == null && cardFill == null)
                            com.privatevault.app.sync.UnlockedSyncApply.applyWaiting(applicationContext, database, requireNotNull(key))
                        // PK-1: the passkey sheet's site index follows this unlock and what it just applied.
                        if (profileFill == null && cardFill == null) com.privatevault.app.passkeys.PasskeySiteIndexStore
                            .refresh(applicationContext) { database.dao().passkeySummaries().map { it.rpId } }
                        loadedIcons = runCatching { database.syncedSiteIcons().all() }.getOrDefault(emptyList())
                        // FILL-2: keyboard chips draw built-in brand icons outside Compose, so the set is read now.
                        if (loginFill != null && SiteIconSettings.enabled(applicationContext)) SiteIcons.load(applicationContext)
                        val settings = database.dao().settings()
                        // Recovery Kit (SPEC 3.5): a record that doesn't match the vault the database just opened goes.
                        runCatching { com.privatevault.app.security.RecoveryKitStore(applicationContext).checkAtUnlock(requireNotNull(key)) }
                        masterInterval = com.privatevault.app.security.capMasterPasswordInterval(settings?.masterPasswordIntervalMs ?: 86_400_000L)
                        inactivityTimeoutMs = settings?.inactivityTimeoutMs ?: 60_000L
                        if (passkeyOperation != null) { loadedPasskeys = database.dao().allPasskeys(); emptyList() }
                        // Profile mode never reads passwords or authenticator secrets.
                        else if (profileFill != null || profileSave != null) database.dao().autofillProfileEntries()
                        // Card mode never reads passwords or authenticator secrets.
                        else if (cardFill != null) database.dao().cardEntries()
                        // The Quick copy tile: the four categories it shows, nothing else.
                        else if (!autofillMode) database.dao().quickCopyEntries(withLocked = runCatching {
                            com.privatevault.app.sync.LockCodeSync.read(applicationContext, database, requireNotNull(key)).state
                        }.getOrNull() == com.privatevault.app.lock.LockState.OFF)
                        else database.dao().loginAndCodeEntries().also { logins ->
                            // "passkey_mark": reads only RP IDs and usernames, never passkey keys.
                            if (loginFill != null) loadedPasskeyLogins = com.privatevault.app.security.loginsWithPasskeys(
                                logins, database.dao().passkeySummaries())
                            // A sign-in reminder reads only site, provider and account rows, never a secret.
                            val fill = loginFill
                            if (fill != null && com.privatevault.app.autofill.AutofillPreferences.signInReminders(applicationContext)) {
                                val sites = com.privatevault.app.autofill.SignInReminders.sites(fill, logins)
                                if (sites.isNotEmpty()) loadedReminder = runCatching {
                                    com.privatevault.app.autofill.SignInReminders.pick(database.signInMethods().forSites(sites.toList()), sites)
                                }.getOrNull()
                            }
                        }
                    } finally { database.close() }
                }
                // SYNC-1: a due Google Drive backup starts from this unlock too and finishes after the picker closes.
                com.privatevault.app.backup.DriveBackupRunner.requestAfterUnlock(applicationContext, requireNotNull(key).copyOf())
                if (password != null && masterInterval > 0 && biometricAvailable()) {
                    try {
                        val cipher = confirm(gate.dailyEncryptionCipher(masterInterval), "Enable fingerprint unlock")
                        gate.enableDailySession(cipher, requireNotNull(key), masterInterval)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* Password authentication still permits this visit. */ }
                }
                // "Every unlock" for the master password means every unlock: no window then.
                val sealed = if (windowUnlockedAt == null && masterInterval > 0 && scope != null && AutofillPreferences.signInWindow(this@VaultCodesActivity))
                    withContext(Dispatchers.IO) { SealedVaultKey.seal(requireNotNull(key)) } else null
                if (pickerVisible) {
                    windowKey = sealed
                    openedByWindow = windowUnlockedAt != null
                    if ((autofillMode && profileFill == null && cardFill == null) || passkeyOperation != null) saveKey = requireNotNull(key).copyOf()
                    unlockedAt = windowUnlockedAt ?: android.os.SystemClock.elapsedRealtime()
                    passkeys = loadedPasskeys
                    passkeyLogins = loadedPasskeyLogins
                    usage = loadedUsage
                    signInReminder = loadedReminder
                    com.privatevault.app.sync.SyncedSiteIconCache.open(SITE_ICON_CACHE_OWNER, loadedIcons)
                    entries = loaded; unlocked = true; onUserInteraction()
                    if (intent.getBooleanExtra("keyboard_suggestions", false)) returnKeyboardSuggestions()
                    singleMatchPending = loginFill != null
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (pickerVisible) {
                    unlockFailed = password != null
                    message = if (password == null) "Fingerprint was cancelled or unavailable. Try again or use your master password."
                        else "Couldn't unlock. Check your master password and try again."
                }
            } finally {
                key?.fill(0)
                password?.fill('\u0000')
                busy = false
                // Without a fingerprint prompt the window is already in front, so no focus change follows.
                fillSingleMatchWhenFocused()
            }
        }
    }

    private fun returnKeyboardSuggestions() {
        val request = loginFill ?: return
        if (request.otp != null || request.newPasswords.isNotEmpty()) return
        if (request.expiresAt <= android.os.SystemClock.elapsedRealtime() ||
            appSigningIdentity(this, request.packageName) != request.identity ||
            (request.origin != null && !trustedBrowser(request.packageName, request.identity))) {
            dismissPicker(); return
        }
        val response = runCatching {
            val inlineRequest = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(
                AutofillManager.EXTRA_INLINE_SUGGESTIONS_REQUEST, android.view.inputmethod.InlineSuggestionsRequest::class.java)
            else if (Build.VERSION.SDK_INT >= 31) {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra<android.view.inputmethod.InlineSuggestionsRequest>(AutofillManager.EXTRA_INLINE_SUGGESTIONS_REQUEST)
            } else null
            // A login whose password is longer than the field fills from the list instead, after a warning.
            passwordSuggestions(this, request, entries.filter { it.type != EntryType.PASSWORD || passwordLimits.current.fits(it.secondaryValue) },
                inlineRequest, passkeyLogins, usage, signInReminder)
        }.getOrElse { message = "Couldn't show keyboard suggestions. Choose a login here."; return }
        setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, response))
        openSignInWindow()
        dismissPicker()
    }

    /** The vault already holds this exact password. A Credential Manager caller still needs a success result. */
    private fun finishAlreadySaved() {
        val request = loginSave
        val operation = passwordCredentialOperation
        if (operation?.create == true && Build.VERSION.SDK_INT >= 34 && request != null && pickerVisible && unlocked &&
            request.expiresAt > android.os.SystemClock.elapsedRealtime()) {
            runCatching {
                operation.revalidate(this)
                Intent().also {
                    androidx.credentials.provider.PendingIntentHandler.setCreateCredentialResponse(it, androidx.credentials.CreatePasswordResponse())
                }
            }.getOrNull()?.let { setResult(RESULT_OK, it) }
        }
        dismissPicker()
    }

    /** Toasts name what happened and never include the copied value. */
    private fun toast(text: String, long: Boolean = false) {
        Toast.makeText(applicationContext, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }

    private fun copySensitive(label: String, value: String) = com.privatevault.app.copySensitive(applicationContext, label, value)

    /**
     * Quick copy: copies one field and closes the picker. When the item has more fields and notifications are on,
     * they stay in a notification for 2 minutes. The CVV follows the card picker's rule: within a minute of
     * unlocking it copies at once; later it needs a fresh fingerprint.
     */
    private fun copy(entry: VaultEntry, field: QuickField) {
        if (busy || !pickerVisible || !unlocked || !hasWindowFocus()) return
        if (entries.none { it.id == entry.id }) return
        val fresh = android.os.SystemClock.elapsedRealtime() - unlockedAt <= 60_000
        if (field == QuickField.CVV && !fresh) {
            if (!biometricAvailable()) { message = "Unlock again to copy the CVV."; return }
            busy = true
            message = null
            lifecycleScope.launch {
                val confirmed = try { confirmPresence("Copy the CVV"); true }
                    catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
                busy = false
                if (confirmed) finishCopy(entry, field) else message = "The CVV was not copied. Try again."
            }
            return
        }
        finishCopy(entry, field)
    }

    private fun finishCopy(entry: VaultEntry, field: QuickField) {
        if (!pickerVisible || !unlocked) return
        val values = quickCopyValues(entry, entries)
        val value = values[field]?.let { runCatching { it.resolve() }.getOrNull() }
            ?: run { message = "Couldn't copy this field. Check it in Nuvori."; return }
        copySensitive(field.clipLabel, value.text)
        com.privatevault.app.security.ItemUsageStore.record(applicationContext, entry.id)
        val more = QuickCopySession.start(applicationContext, entry.title, values, field, value.nextCode)
        if (value.nextCode) toast(getString(if (more) R.string.next_code_copied_more else R.string.next_code_copied), long = true)
        else toast(if (more) "${field.done}. The other fields are in your notifications." else field.done, long = more)
        dismissPicker()
    }

    /**
     * Remembers where [entry] was just filled, so the code screen that follows can offer its linked code first.
     * Process memory only, 3 minutes, ids and destination only. Any other fill replaces or clears it.
     */
    private fun rememberForCodeStep(entry: VaultEntry?, request: LoginFillRequest): Boolean {
        RecentLoginFills.clear()
        if (entry == null || entry.linkedAuthenticatorId.isEmpty() ||
            entries.none { it.type == EntryType.AUTHENTICATOR && it.id == entry.linkedAuthenticatorId }) return false
        RecentLoginFills.remember(RecentLoginFill(entry.id, request.packageName, request.identity, request.origin,
            request.embeddedWebView, android.os.SystemClock.elapsedRealtime() + CODE_AFTER_LOGIN_MS))
        return true
    }

    /** Optional fallback (off by default): copy the linked code for a code field Nuvori cannot fill. Returns the code's account name, and whether the next code was copied ([CodeToCopy]). */
    private fun copyLinkedCode(entry: VaultEntry): Pair<String, Boolean>? {
        if (entry.linkedAuthenticatorId.isEmpty() || !AutofillPreferences.copyLinkedCode(this)) return null
        val authenticator = entries.firstOrNull { it.type == EntryType.AUTHENTICATOR && it.id == entry.linkedAuthenticatorId } ?: return null
        return runCatching {
            val code = CodeToCopy.at(authenticator.secondaryValue, authenticator.totpAlgorithm, authenticator.totpDigits, authenticator.totpPeriod)
            copySensitive(CODE_COPY_LABEL, code.value)
            authenticator.title.ifBlank { "linked authenticator" } to code.isNext
        }.getOrNull()
    }

    private fun dismissPicker() {
        // Lifecycle callbacks can follow finish(); an Autofill result must only be sent once.
        if (!pickerVisible) return
        pickerVisible = false
        unlocked = false
        entries = emptyList()
        signInReminder = null
        suggestedApp = null
        suggestedAppLabel = null
        justFilledLogin = null
        loginFill = null
        profileFill = null
        profileSave = null
        cardFill = null
        loginSave?.clear()
        loginSave = null
        saveKey?.fill(0)
        saveKey = null
        windowKey = null
        selectedUpdate = null
        pendingLoginLink = null
        generating = false
        generationEntry = null
        generationUsername = ""
        passkeys = emptyList()
        usage = com.privatevault.app.security.UsageSnapshot.EMPTY
        com.privatevault.app.sync.SyncedSiteIconCache.close(SITE_ICON_CACHE_OWNER)
        passkeyOperation = null
        passwordCredentialOperation = null
        saving?.cancel()
        authentication?.cancel()
        handler.removeCallbacksAndMessages(null)
        if (autofillMode) finish() else finishAndRemoveTask()
    }

    private fun appLabel(packageName: String): String? = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    }.getOrNull()

    private fun appIcon(packageName: String): ImageBitmap? = runCatching {
        val px = (32 * resources.displayMetrics.density).toInt().coerceAtLeast(1)
        packageManager.getApplicationIcon(packageName).toBitmap(px, px).asImageBitmap()
    }.getOrNull()

    /** The app's icon as a 96 px PNG for the passkeys page, or null when it can't be read or is too large. */
    private fun appIconPng(packageName: String): ByteArray? = runCatching {
        val bitmap = packageManager.getApplicationIcon(packageName).toBitmap(96, 96)
        java.io.ByteArrayOutputStream().use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
    }.getOrNull()?.takeIf { it.size <= com.privatevault.app.data.PasskeyOrigins.MAX_ICON_BYTES }

    private fun saveDestination(request: LoginSaveRequest): String = request.origin ?: appLabel(request.packageName) ?: request.packageName

    private fun fillDestination(request: LoginFillRequest): String = request.origin ?: appLabel(request.packageName) ?: request.packageName

    private fun destinationFor(packageName: String, origin: String?, claimedHost: String? = null): PickerDestination {
        if (origin != null) return PickerDestination(origin.removePrefix("https://"), null, null)
        val label = appLabel(packageName)
        return PickerDestination(label ?: packageName, if (label != null) packageName else null, packageName, claimedHost)
    }

    /** The host an app's WebView claims to show, for display and ranking only. Never for a website request. */
    private fun claimedHost(request: LoginFillRequest): String? =
        request.embeddedSite?.takeIf { request.origin == null && request.embeddedWebView }?.removePrefix("https://")

    private fun pickerDestination(): PickerDestination? {
        loginSave?.let { return destinationFor(it.packageName, it.origin, saveSite) }
        loginFill?.let { return destinationFor(it.packageName, it.origin, claimedHost(it)) }
        profileFill?.let { return destinationFor(it.packageName, it.origin) }
        profileSave?.let { return destinationFor(it.packageName, it.origin) }
        cardFill?.let { return destinationFor(it.packageName, it.origin) }
        if (Build.VERSION.SDK_INT >= 34) passkeyOperation?.let { operation ->
            return destinationFor(operation.callerPackage, operation.origin.takeIf { it.startsWith("https://") })
        }
        return null
    }

    private fun linkAndFill(entry: VaultEntry) {
        val request = loginFill ?: return
        // An unverified page is never linked: what it claimed to be cannot be trusted later.
        if (request.unverified) return
        if (busy || !pickerVisible || !unlocked ||
            !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        if (request.expiresAt <= android.os.SystemClock.elapsedRealtime() ||
            appSigningIdentity(this, request.packageName) != request.identity ||
            (request.origin != null && !trustedBrowser(request.packageName, request.identity))) {
            dismissPicker(); return
        }
        val key = saveKey?.copyOf() ?: return
        busy = true
        message = null
        saving = lifecycleScope.launch {
            try {
                if (openedByWindow) {
                    val confirmed = try { confirmPresence(getString(R.string.fill_and_link)); true }
                        catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
                    if (!confirmed) {
                        pendingLoginLink = null
                        message = getString(R.string.sign_in_window_link_asks)
                        return@launch
                    }
                    openedByWindow = false
                }
                val linked = withContext(Dispatchers.IO) {
                    val database = VaultDatabase.open(applicationContext, key)
                    try {
                        val current = requireNotNull(database.dao().entry(entry.id))
                        val updated = com.privatevault.app.security.linkLoginToDestination(
                            current.entry,
                            request.packageName,
                            request.identity,
                            request.origin,
                        )
                        com.privatevault.app.sync.LocalEntryChangeWriter(
                            database,
                            com.privatevault.app.sync.AndroidDeviceIdentityStore(applicationContext),
                        ).save(updated, current.groups.map { it.id }.toSet(), key)
                        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(applicationContext, database)
                        updated
                    } finally { database.close() }
                }
                entries = entries.map { if (it.id == linked.id) linked else it }
                pendingLoginLink = null
                fillLogin(linked, confirmedDialogAction = true)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "Couldn't link this login. Nothing was filled." }
            finally { key.fill(0); busy = false }
        }
    }

    /** "Fill once" in the confirmation dialog: fills this time only and leaves the saved login unchanged. */
    private fun fillOnce(entry: VaultEntry) {
        if (busy || pendingLoginLink?.id != entry.id) return
        fillLogin(entry, confirmedDialogAction = true, grant = PickerFillGrant.CONFIRMED_ONCE)
        // If the picker is still open, nothing was filled. Close the dialog so any error is visible.
        pendingLoginLink = null
    }

    /**
     * [expected] is the saved login to update, or null to add a new one. A new login uses [typedUsername]
     * when the form had no username, and [title] as its name. An update keeps the saved login's own username.
     */
    private fun saveLogin(expected: VaultEntry?, typedUsername: String = "", title: String? = null) {
        val request = loginSave ?: return
        if (busy || !pickerVisible || !unlocked || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        if (request.expiresAt <= android.os.SystemClock.elapsedRealtime() ||
            appSigningIdentity(this, request.packageName) != request.identity ||
            (request.origin != null && !trustedBrowser(request.packageName, request.identity))) {
            dismissPicker(); return
        }
        val formAccount = request.username.takeIf { it.isNotBlank() && request.usernameConfirmed }
        // An update must belong to the account the form submitted, when the form named one for certain.
        if (expected != null && formAccount != null && !com.privatevault.app.security.sameAccount(expected.primaryValue, formAccount)) return
        val username = expected?.primaryValue ?: formAccount ?: typedUsername.trim()
        if (username.isBlank() || username.length > 1024) return
        val key = saveKey?.copyOf() ?: return
        val secret = request.password.copyOf()
        busy = true
        message = null
        savingId = expected?.id ?: "new"
        saving = lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val database = VaultDatabase.open(applicationContext, key)
                    try {
                        database.captureEntryUpserts(AndroidDeviceIdentityStore(applicationContext), key) {
                            if (request.origin != null) saveBrowserLogin(request.origin, username, secret.concatToString(), expected, title)
                            else saveNativeLogin(request.packageName, request.identity, saveDestination(request), username, secret.concatToString(), expected, title)
                        }
                        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(applicationContext, database)
                    }
                    finally { database.close() }
                }
                if (passwordCredentialOperation?.create == true) {
                    if (Build.VERSION.SDK_INT >= 34) passwordCredentialOperation?.revalidate(this@VaultCodesActivity)
                    val result = Intent().also {
                        androidx.credentials.provider.PendingIntentHandler.setCreateCredentialResponse(
                            it,
                            androidx.credentials.CreatePasswordResponse(),
                        )
                    }
                    setResult(RESULT_OK, result)
                }
                toast(if (expected != null) "Password updated in Nuvori" else "Login saved to Nuvori")
                dismissPicker()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "Couldn't save. The login may have changed. Cancel and try again." }
            finally { key.fill(0); secret.fill('\u0000'); busy = false; savingId = null }
        }
    }

    @androidx.annotation.RequiresApi(34)
    private fun usePasskey(selected: com.privatevault.app.data.VaultPasskey?) {
        val operation = passkeyOperation ?: return
        if (busy || !pickerVisible || !unlocked || !hasWindowFocus()) return
        val key = saveKey?.copyOf() ?: return
        busy = true
        message = null
        saving = lifecycleScope.launch {
            var passkeyLogins = emptyList<String>()
            try {
                operation.revalidate(this@VaultCodesActivity)
                val result = withContext(Dispatchers.IO) {
                    val db = VaultDatabase.open(applicationContext, key)
                    try {
                        if (operation.create) {
                            check(db.dao().allPasskeys().none { com.privatevault.app.passkeys.PasskeyCrypto.excluded(it, operation.input) })
                            val (created, response) = com.privatevault.app.passkeys.PasskeyCrypto.create(operation.input, operation.origin, operation.clientHash)
                            val caller = operation.callerPackage
                            val origin = com.privatevault.app.data.PasskeyOrigin(created.id, caller,
                                appLabel(caller) ?: caller, appIconPng(caller))
                            com.privatevault.app.sync.LocalPasskeyChangeWriter(db,
                                com.privatevault.app.sync.AndroidDeviceIdentityStore(applicationContext)).save(created, key, origin)
                            // PK-1: the passkey sheet offers Nuvori for this site from now on.
                            com.privatevault.app.passkeys.PasskeySiteIndexStore.refresh(applicationContext) { db.dao().passkeySummaries().map { it.rpId } }
                            com.privatevault.app.sync.LanSyncService.publishCredentialChanges(applicationContext, db)
                            Intent().also { androidx.credentials.provider.PendingIntentHandler.setCreateCredentialResponse(it, androidx.credentials.CreatePublicKeyCredentialResponse(response)) }
                        } else {
                            val current = db.dao().allPasskeys().single { it.id == requireNotNull(selected).id }
                            val response = com.privatevault.app.passkeys.PasskeyCrypto.sign(current, operation.input, operation.origin, operation.clientHash)
                            // A passkey sign-in is a use of the logins of the same account too ("passkey_mark"), so
                            // a login used mostly by passkey still earns Most used. A hint only: never blocks the sign-in.
                            passkeyLogins = runCatching {
                                db.dao().loginAndCodeEntries().filter {
                                    com.privatevault.app.security.passkeyMatchesLogin(current.rpId, current.username, it)
                                }.map { it.id }
                            }.getOrDefault(emptyList())
                            // A ledger line only: a failure here never blocks the sign-in.
                            runCatching {
                                val caller = operation.callerPackage
                                db.logPasskeyEvents(listOf(current), com.privatevault.app.data.PasskeyEventKind.USED,
                                    appPackage = caller, appLabel = appLabel(caller) ?: caller,
                                    detail = operation.origin.takeIf { it.startsWith("https://") }.orEmpty())
                            }
                            Intent().also { androidx.credentials.provider.PendingIntentHandler.setGetCredentialResponse(it, androidx.credentials.GetCredentialResponse(androidx.credentials.PublicKeyCredential(response))) }
                        }
                    } finally { db.close() }
                }
                if (pickerVisible && unlocked) {
                    setResult(RESULT_OK, result)
                    if (operation.create) toast("Passkey saved to Nuvori")
                    else selected?.let { com.privatevault.app.security.ItemUsageStore.recordAll(applicationContext, listOf(it.id) + passkeyLogins) }
                }
                dismissPicker()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "Couldn't complete this passkey request. It may be unsupported or already registered." }
            finally { key.fill(0); busy = false }
        }
    }

    private fun prepareGeneration(entry: VaultEntry?) {
        generationEntry = entry
        generationUsername = entry?.primaryValue.orEmpty()
        generating = true
    }

    private fun saveGeneratedLogin() {
        val request = loginFill ?: return
        if (busy || !pickerVisible || !unlocked || !generating) return
        if (request.expiresAt <= android.os.SystemClock.elapsedRealtime() || request.newPasswords.isEmpty() ||
            appSigningIdentity(this, request.packageName) != request.identity || !trustedBrowser(request.packageName, request.identity)) { dismissPicker(); return }
        val origin = request.origin ?: return
        val username = generationUsername
        if (username.isBlank() || username.length > 1024) return
        val entry = generationEntry
        val key = saveKey?.copyOf() ?: return
        // The settings last chosen in the password generator on this device, within the field's length and rules.
        val generated = runCatching {
            com.privatevault.app.security.PasswordGenerator.generateForField(applicationContext, passwordLimits.fresh)
        }.getOrElse {
            key.fill(0)
            generating = false
            message = "Couldn't make a password this website accepts. Nothing was saved or filled."
            return
        }
        busy = true
        message = null
        saving = lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val db = VaultDatabase.open(applicationContext, key)
                    try {
                        db.captureEntryUpserts(AndroidDeviceIdentityStore(applicationContext), key) {
                            saveGeneratedLogin(origin, username, generated, entry)
                        }
                        com.privatevault.app.sync.LanSyncService.publishCredentialChanges(applicationContext, db)
                    } finally { db.close() }
                }
                generating = false
                fillLogin(entry, generated, username)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "Couldn't save the generated login. Nothing was filled. Cancel and try again." }
            finally { key.fill(0); busy = false }
        }
    }

    @Suppress("DEPRECATION")
    private fun fillLogin(
        entry: VaultEntry?,
        generated: String? = null,
        generatedUsername: String? = null,
        confirmedDialogAction: Boolean = false,
        grant: PickerFillGrant = PickerFillGrant.LINKED,
        announce: Boolean = false,
        waitedForNextCode: Boolean = false,
    ) {
        val request = loginFill ?: return
        // Another tap during the wait changes nothing; Cancel still closes the picker.
        if (waitingForNextCode) return
        if (!pickerVisible || !unlocked || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ||
            !com.privatevault.app.security.trustedFillFocus(hasWindowFocus(), confirmedDialogAction, generated != null)) return
        // A one-time fill writes no link, so nothing later can catch a mistake: it is for a plain login request only,
        // and "Fill once" only from the open confirmation dialog. A code request accepts no one-time grant except
        // the code-after-login one, and that grant never fills anything but a code field.
        if (grant == PickerFillGrant.CODE_AFTER_LOGIN) {
            if (entry == null || generated != null || request.otp == null || request.password != null || request.newPasswords.isNotEmpty()) return
        } else if (grant != PickerFillGrant.LINKED && (entry == null || generated != null || request.otp != null ||
                request.newPasswords.isNotEmpty() || (grant == PickerFillGrant.CONFIRMED_ONCE && !confirmedDialogAction))) return
        val now = android.os.SystemClock.elapsedRealtime()
        // Re-read the remembered sign-in at tap time: the list on screen can be older than its 3-minute window.
        val remembered = if (grant == PickerFillGrant.CODE_AFTER_LOGIN) RecentLoginFills.peek(now) else null
        if (grant == PickerFillGrant.CODE_AFTER_LOGIN && remembered?.entryId != entry?.id) {
            codeAfterLoginRefused = true
            message = "That sign-in was too long ago. Choose a login to fill its code."
            return
        }
        val linkedCodeExists = entry != null && entry.linkedAuthenticatorId.isNotEmpty() &&
            entries.any { it.type == EntryType.AUTHENTICATOR && it.id == entry.linkedAuthenticatorId }
        if (request.expiresAt <= now ||
            appSigningIdentity(this, request.packageName) != request.identity ||
            (if (entry != null) !pickerFillAllowed(entry, request.packageName, request.identity, request.origin,
                    request.embeddedWebView, grant, pendingLoginLink?.id, otpRequest = request.otp != null,
                    rememberedLogin = remembered, now = now, linkedCodeExists = linkedCodeExists)
             else request.newPasswords.isEmpty() || request.password != null || request.origin == null || !trustedBrowser(request.packageName, request.identity))) {
            dismissPicker(); return
        }
        if (passwordCredentialOperation?.create == false) {
            val selected = entry ?: return
            val result = runCatching {
                if (Build.VERSION.SDK_INT >= 34) passwordCredentialOperation?.revalidate(this)
                require(selected.secondaryValue.isNotEmpty())
                Intent().also {
                    androidx.credentials.provider.PendingIntentHandler.setGetCredentialResponse(
                        it,
                        androidx.credentials.GetCredentialResponse(
                            androidx.credentials.PasswordCredential(selected.primaryValue, selected.secondaryValue),
                        ),
                    )
                }
            }.getOrElse { message = "Couldn't return this login to the app."; return }
            setResult(RESULT_OK, result)
            com.privatevault.app.security.ItemUsageStore.record(applicationContext, selected.id)
            rememberForCodeStep(selected, request)
            dismissPicker()
            return
        }
        // The field would cut off a longer saved password: say so first, and fill only after "Fill anyway".
        if (entry != null && request.password != null && request.otp == null && generated == null && lengthConfirmedFor != entry.id &&
            !passwordLimits.current.fits(entry.secondaryValue)) {
            longPasswordFill = entry to { fillLogin(entry, null, null, confirmedDialogAction = true, grant = grant, announce = announce) }
            return
        }
        // A code about to expire: wait for the next one, then make every check above again and fill it. It is never
        // filled early, because many pages send a code at once and some sites refuse one before its time.
        if (request.otp != null && !waitedForNextCode) {
            val wait = entries.firstOrNull { it.type == EntryType.AUTHENTICATOR && it.id == entry?.linkedAuthenticatorId }
                ?.let { CodeToCopy.waitBeforeFillMs(System.currentTimeMillis(), it.totpPeriod) } ?: 0L
            if (wait > 0) {
                message = null
                waitingForNextCode = true
                // Closing the picker, also by locking or leaving it, removes this (dismissPicker).
                handler.postDelayed({
                    waitingForNextCode = false
                    fillLogin(entry, grant = grant, announce = announce, waitedForNextCode = true)
                    // Still open, for example with the notification shade pulled down: say that nothing was filled.
                    if (pickerVisible && message == null) message = getString(R.string.next_code_not_filled)
                }, wait)
                return
            }
        }
        val result = runCatching {
            val presentation = RemoteViews(packageName, R.layout.autofill_suggestion)
            val dataset = Dataset.Builder(presentation)
            if (request.otp != null) {
                val code = entries.single { it.type == EntryType.AUTHENTICATOR && it.id == requireNotNull(entry).linkedAuthenticatorId }
                dataset.setValue(request.otp, AutofillValue.forText(Totp.code(code.secondaryValue, code.totpAlgorithm, code.totpDigits, code.totpPeriod)))
            } else {
                if (entry != null) {
                    require(entry.secondaryValue.isNotEmpty())
                    request.username?.let { dataset.setValue(it, AutofillValue.forText(entry.primaryValue)) }
                    request.password?.let { dataset.setValue(it, AutofillValue.forText(entry.secondaryValue)) }
                }
                if (request.newPasswords.isNotEmpty()) {
                    requireNotNull(generated)
                    request.username?.let { dataset.setValue(it, AutofillValue.forText(requireNotNull(generatedUsername))) }
                    request.newPasswords.forEach { dataset.setValue(it, AutofillValue.forText(generated)) }
                }
            }
            dataset.build()
        }.getOrElse { message = "Couldn't fill this account. Check its password or linked authenticator."; return }
        val authenticationResult = if (intent.getBooleanExtra("keyboard_suggestions", false)) {
            android.service.autofill.FillResponse.Builder().addDataset(result).apply {
                (request.saveInfo() ?: request.delayedUsernameSave())?.let(::setSaveInfo)
                request.saveClientState()?.let(::setClientState)
            }.build()
        } else result
        setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, authenticationResult)
            .putExtra(AutofillManager.EXTRA_CLIENT_STATE, (request.saveClientState() ?: Bundle()).apply {
                if (entry != null && request.newPasswords.isNotEmpty()) {
                    putString("selected_username", entry.primaryValue)
                    putString("selected_origin", request.origin)
                    putString("selected_browser", request.packageName)
                }
            })
            .putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT_EPHEMERAL_DATASET, true))
        openSignInWindow()
        // A login fill counts as a use of that login. A code fill and a generated password do not.
        if (entry != null && request.otp == null && generated == null)
            com.privatevault.app.security.ItemUsageStore.record(applicationContext, entry.id)
        if (request.otp != null) {
            // Single use: this sign-in's code step is done.
            entry?.let { RecentLoginFills.consume(it.id) }
            if (waitedForNextCode) toast(getString(R.string.next_code_filled), long = true)
        } else if (request.password != null && request.newPasswords.isEmpty() && entry != null && generated == null) {
            // The next sign-in screen usually asks for the linked code: Nuvori offers it there after unlock.
            val codeNext = rememberForCodeStep(entry, request)
            // The optional clipboard fallback runs while this window is still in front.
            val copied = copyLinkedCode(entry)
            // AF-4: a fill nobody tapped names the account it used.
            val account = entry.primaryValue.ifBlank { entry.title }
            if (copied != null) {
                val (codeAccount, nextCode) = copied
                toast(when {
                    nextCode && announce -> getString(R.string.next_code_filled_account, account, codeAccount)
                    nextCode -> getString(R.string.next_code_login_filled, codeAccount)
                    announce -> getString(R.string.fewer_taps_filled_code_copied, account, codeAccount)
                    else -> "Login filled. Code for $codeAccount copied."
                }, long = true)
            }
            else if (codeNext) toast(if (announce) getString(R.string.fewer_taps_filled_code_next, account) else "Login filled. If the next screen asks for a code, choose Nuvori there.", long = true)
            else if (announce) toast(getString(R.string.fewer_taps_filled, account))
        } else {
            RecentLoginFills.clear()
            if (announce && entry != null) toast(getString(R.string.fewer_taps_filled, entry.primaryValue.ifBlank { entry.title }))
        }
        dismissPicker()
    }

    /**
     * AF-4 ([singleMatchLogin]): once after unlock, as soon as this window is in front again, fill the only login the
     * list would show. Everything else (two or more logins, codes, new passwords, pages Nuvori can't confirm, in-app
     * pages, a sign-in reminder, the setting off) keeps the list. [fillLogin] makes every check a tap would.
     */
    private fun fillSingleMatchWhenFocused() {
        if (!singleMatchPending || busy || !hasWindowFocus() || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        singleMatchPending = false
        val request = loginFill ?: return
        if (!pickerVisible || !unlocked || pendingLoginLink != null || generating) return
        val rules = com.privatevault.app.autofill.SingleMatchRequest(
            enabled = com.privatevault.app.autofill.SingleMatchFill.enabled(this),
            accountPicker = intent.hasExtra("login_fill_token") && passwordCredentialOperation == null &&
                !intent.getBooleanExtra("keyboard_suggestions", false) &&
                !intent.getBooleanExtra(com.privatevault.app.autofill.CHOOSE_LOGIN, false),
            codeRequest = request.otp != null,
            newPassword = request.newPasswords.isNotEmpty(),
            unverified = request.unverified,
            embeddedWebView = request.embeddedWebView,
            signInReminder = signInReminder != null,
        )
        com.privatevault.app.autofill.singleMatchLogin(request, entries, rules)?.let { fillLogin(it, announce = true) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) fillSingleMatchWhenFocused()
    }

    /**
     * Profile mode: fills the picked details into the requested fields only, after the same checks as [fillLogin]:
     * an unexpired request, this window in front, the app's signing identity unchanged, and a website request still
     * in a trusted browser at a canonical https origin. Contact details are not credentials, so an app's WebView may
     * receive them; the picker warns first.
     */
    @Suppress("DEPRECATION")
    private fun fillProfile(entry: VaultEntry) {
        val request = profileFill ?: return
        if (busy || !pickerVisible || !unlocked || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ||
            !hasWindowFocus()) return
        val browser = trustedBrowser(request.packageName, request.identity)
        if (request.expiresAt <= android.os.SystemClock.elapsedRealtime() ||
            appSigningIdentity(this, request.packageName) != request.identity ||
            (request.origin == null && browser) || (request.origin != null && (!browser || httpsOrigin(request.origin) != request.origin))) {
            dismissPicker(); return
        }
        val profile = entries.firstOrNull { it.id == entry.id }?.autofillProfile() ?: return
        // Text fields get the saved text; a state or country drop-down gets its matching entry, or is left alone.
        val values = com.privatevault.app.autofill.profileAutofillValues(profile, request.fields, request.options, request.formats)
        if (values.isEmpty()) { message = "These details have nothing this form asks for."; return }
        val dataset = runCatching {
            Dataset.Builder(RemoteViews(packageName, R.layout.autofill_suggestion)).apply {
                values.forEach { (id, value) -> setValue(id, value) }
            }.build()
        }.getOrElse { message = "Couldn't fill these details."; return }
        setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset)
            .putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT_EPHEMERAL_DATASET, true))
        dismissPicker()
    }

    /** An app's WebView asks for a card: the app, not the page it shows, receives it. */
    private fun cardWarning(request: CardFillRequest): String? =
        if (!request.embeddedWebView || request.origin != null) null
        else "${appLabel(request.packageName) ?: request.packageName} (${request.packageName}) receives the card you fill and can read it. Choose a card only if you trust this app."

    /**
     * Card mode: fills the picked card into the requested fields only, after the same checks as [fillProfile]: an
     * unexpired request, this window in front, the app's signing identity unchanged, and a website request still in a
     * trusted browser at a canonical https origin. The security code is added only while its switch is on, and only
     * within a minute of unlocking; later it needs a fresh fingerprint, as revealing it in Nuvori does.
     */
    private fun fillCard(entry: VaultEntry) {
        val request = cardFill ?: return
        if (busy || !pickerVisible || !unlocked || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) ||
            !hasWindowFocus()) return
        val browser = trustedBrowser(request.packageName, request.identity)
        if (request.expiresAt <= android.os.SystemClock.elapsedRealtime() ||
            appSigningIdentity(this, request.packageName) != request.identity ||
            (request.origin == null && browser && !request.unverified) ||
            (request.origin != null && (!browser || httpsOrigin(request.origin) != request.origin))) {
            dismissPicker(); return
        }
        val card = entries.firstOrNull { it.id == entry.id && it.type == com.privatevault.app.data.EntryType.CARD } ?: return
        val withCode = includeSecurityCode && request.asksForSecurityCode && card.fourthValue.isNotBlank()
        val fresh = android.os.SystemClock.elapsedRealtime() - unlockedAt <= 60_000
        if (withCode && !fresh) {
            if (!biometricAvailable()) { message = "Unlock again to include the security code, or turn that switch off."; return }
            busy = true
            lifecycleScope.launch {
                val confirmed = try { confirmPresence("Fill the security code"); true }
                    catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }
                busy = false
                if (confirmed) finishCardFill(request, card, true)
                else message = "The security code was not filled. Try again, or turn that switch off."
            }
            return
        }
        finishCardFill(request, card, withCode)
    }

    @Suppress("DEPRECATION")
    private fun finishCardFill(request: CardFillRequest, card: VaultEntry, withCode: Boolean) {
        if (!pickerVisible || cardFill !== request) return
        val details = CardDetails(card.primaryValue, card.secondaryValue, card.tertiaryValue, card.fourthValue, card.network)
        val values = cardFillValues(details, request.fields, withCode)
        if (values.isEmpty()) { message = "This card has nothing this form asks for."; return }
        val dataset = runCatching {
            Dataset.Builder(RemoteViews(packageName, R.layout.autofill_suggestion)).apply {
                values.forEach { (id, value) ->
                    setValue(id, when (value) {
                        is CardValue.Text -> AutofillValue.forText(value.text)
                        is CardValue.Choice -> AutofillValue.forList(value.index)
                    })
                }
            }.build()
        }.getOrElse { message = "Couldn't fill this card."; return }
        setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset)
            .putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT_EPHEMERAL_DATASET, true))
        dismissPicker()
    }

    /** A fingerprint check with no key behind it: proof that the owner is here, for the security code. */
    private suspend fun confirmPresence(title: String): Unit = suspendCancellableCoroutine { continuation ->
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (continuation.isActive) continuation.resume(Unit)
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException())
                }
            })
        continuation.invokeOnCancellation { prompt.cancelAuthentication() }
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButtonText("Cancel").build())
    }

    /** An app's WebView asks for details: the app, not the page it shows, receives them. */
    private fun profileWarning(request: ProfileFillRequest): String? =
        if (!request.embeddedWebView || request.origin != null) null
        else "${appLabel(request.packageName) ?: request.packageName} (${request.packageName}) receives what you fill and can read it. Choose details only if you trust this app."

    override fun onUserInteraction() {
        super.onUserInteraction()
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, inactivityTimeoutMs)
    }

    override fun onStop() {
        super.onStop()
        dismissPicker()
    }

    override fun onPause() {
        // Do not leave account names or codes visible behind another window.
        if (unlocked) dismissPicker()
        super.onPause()
    }

    override fun onDestroy() {
        com.privatevault.app.sync.SyncedSiteIconCache.close(SITE_ICON_CACHE_OWNER)
        authentication?.cancel()
        entries = emptyList()
        saving?.cancel()
        loginSave?.clear()
        saveKey?.fill(0)
        selectedUpdate = null
        pendingLoginLink = null
        passkeys = emptyList()
        passkeyOperation = null
        passwordCredentialOperation = null
        handler.removeCallbacksAndMessages(null)
        unregisterReceiver(screenOff)
        super.onDestroy()
    }

    @Composable
    private fun Picker() {
        var password by remember { mutableStateOf("") }
        val title = if (passkeyOperation != null) "Passkeys" else if (cardFill != null) "Fill a card" else if (profileFill != null) "Fill your details" else if (profileSave != null) "Save your details" else if (saveMode) "Save login" else if (passwordCredentialOperation != null) "Sign in" else if (autofillMode) "Nuvori passwords" else "Quick copy"
        val destination = remember { pickerDestination() }
        // Short screens hug their content; lists use the full height.
        val compact = !unlocked || saveMode || profileFill != null || profileSave != null || cardFill != null || (Build.VERSION.SDK_INT >= 34 && passkeyOperation?.create == true)
        val submit: () -> Unit = {
            if (!busy && password.isNotEmpty()) { val value = password.toCharArray(); password = ""; authenticate(value) }
        }
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(8.dp), contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth().then(if (compact) Modifier else Modifier.fillMaxHeight()),
                shape = NuvoriShapes.Dialog) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NuvoriLogo(Modifier.size(28.dp))
                        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    destination?.let { DestinationRow(it) }
                    val operation = passkeyOperation
                    if (unlocked && operation != null && Build.VERSION.SDK_INT >= 34) {
                        PasskeyContent(operation)
                    } else if (unlocked && cardFill != null) {
                        CardContent()
                    } else if (unlocked && profileFill != null) {
                        ProfileContent()
                    } else if (unlocked && profileSave != null) {
                        ProfileSaveContent()
                    } else if (unlocked && saveMode) {
                        SaveContent()
                    } else if (unlocked && autofillMode) {
                        FillContent()
                    } else if (unlocked) {
                        val notificationsOn = remember { QuickCopySession.canNotify(applicationContext) }
                        VaultQuickAccessContent(entries, suggestedApp, notificationsOn, usage, justFilledLogin, suggestedAppLabel, ::copy)
                    } else {
                        UnlockContent(password, { password = it }, submit) { password = ""; authenticate(null) }
                    }
                    if (unlocked && waitingForNextCode) StatusBanner(StatusKind.PROGRESS, stringResource(R.string.next_code_waiting))
                    if (unlocked) message?.let { StatusBanner(StatusKind.ERROR, it) }
                    TextButton(onClick = ::dismissPicker, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
        if (generating) AlertDialog(onDismissRequest = { if (!busy) generating = false },
            title = { Text(stringResource(R.string.save_generated_password)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.save_the_username_or_email_generated_pas, (loginFill?.origin.orEmpty()).toString()))
                OutlinedTextField(generationUsername, { generationUsername = it }, label = { Text(stringResource(R.string.username_or_email)) },
                    enabled = !busy && generationEntry == null, singleLine = true, modifier = Modifier.fillMaxWidth())
            } },
            confirmButton = { Button(enabled = !busy && generationUsername.isNotBlank() && generationUsername.length <= 1024,
                onClick = ::saveGeneratedLogin) { PickerButtonLabel(stringResource(R.string.save_new_login_and_fill), busy) } },
            dismissButton = { TextButton(enabled = !busy, onClick = { generating = false }) { Text(stringResource(R.string.cancel)) } })
        selectedUpdate?.let { entry ->
            AlertDialog(onDismissRequest = { selectedUpdate = null }, title = { Text(stringResource(R.string.update_saved_password)) },
                text = { LoginUpdateMessage(entry, loginSave?.let(::saveDestination).orEmpty(), loginSave?.origin) },
                confirmButton = { Button(enabled = !busy, onClick = { selectedUpdate = null; saveLogin(entry) }) { Text(stringResource(R.string.replace_password)) } },
                dismissButton = { TextButton(onClick = { selectedUpdate = null }) { Text(stringResource(R.string.cancel)) } })
        }
        longPasswordFill?.let { (entry, fill) ->
            LongPasswordDialog(entry.primaryValue.ifBlank { entry.title }, entry.secondaryValue.length, passwordLimits.current.maxLength, busy,
                onFill = { longPasswordFill = null; lengthConfirmedFor = entry.id; fill() }, onCancel = { longPasswordFill = null })
        }
        pendingLoginLink?.let { entry ->
            val request = loginFill
            val destinationName = request?.let(::fillDestination).orEmpty()
            val account = entry.primaryValue.ifBlank { entry.title }
            val savedFor = (httpsOrigin(entry.tertiaryValue) ?: httpsOrigin("https://${entry.tertiaryValue.trim()}"))?.removePrefix("https://")
            // Names can be copied by any app or site. Make a mismatch visible before the link becomes permanent.
            val caution = when {
                savedFor != null && savedFor != request?.origin?.removePrefix("https://") ->
                    "This login is saved for $savedFor. Link it only if $destinationName belongs to the same service."
                request?.origin == null -> "Link it only if this is the official app for this login."
                else -> null
            }
            if (request?.unverified == true) {
                AlertDialog(
                    onDismissRequest = { if (!busy) pendingLoginLink = null },
                    title = { Text(stringResource(R.string.fill_this_login_here)) },
                    text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatusBanner(StatusKind.WARNING, "Nuvori can't confirm which site this is." +
                            (savedFor?.let { " This login is saved for $it." } ?: ""))
                        Text("Fill $account in $destinationName (${request.packageName})? It receives the login and can read it. " +
                            "Nothing in your vault changes.")
                    } },
                    confirmButton = { Button(enabled = !busy, onClick = { fillOnce(entry) }) { Text(stringResource(R.string.fill_once)) } },
                    dismissButton = { TextButton(enabled = !busy, onClick = { pendingLoginLink = null }) { Text(stringResource(R.string.cancel)) } },
                )
                return@let
            }
            AlertDialog(
                onDismissRequest = { if (!busy) pendingLoginLink = null },
                title = { Text(stringResource(R.string.fill_this_login_here)) },
                text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    caution?.let { StatusBanner(StatusKind.WARNING, it) }
                    val claimed = request?.let(::claimedHost)
                    Text(if (request?.embeddedWebView == true && claimed != null)
                    "Fill $account in the embedded browser of $destinationName (${request.packageName})? The app says it shows $claimed, but the app, not $claimed, receives the credentials and can read them. Linking authorizes this app's signing identity for future suggestions, not $claimed."
                else if (request?.embeddedWebView == true)
                    "Fill $account in the embedded browser of $destinationName (${request.packageName})? This app can read the credentials. Linking authorizes this app's signing identity for future suggestions, not the website shown inside it."
                else if (request?.origin != null)
                    "Fill $account and link it to the exact website $destinationName. Nuvori can suggest it there next time."
                else "Fill $account and link it to $destinationName (${request?.packageName.orEmpty()}). Nuvori will also bind the link to the app's current signing certificate.")
                    Text(stringResource(R.string.fill_once_uses_it_this_time_only_nothing),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } },
                confirmButton = { Button(enabled = !busy, onClick = { linkAndFill(entry) }) { PickerButtonLabel(stringResource(R.string.fill_and_link), busy) } },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled = !busy, onClick = { pendingLoginLink = null }) { Text(stringResource(R.string.cancel)) }
                        OutlinedButton(enabled = !busy, onClick = { fillOnce(entry) }) { Text(stringResource(R.string.fill_once)) }
                    }
                },
            )
        }
    }

    @Composable
    private fun DestinationRow(destination: PickerDestination) {
        val icon = remember(destination.packageName) { destination.packageName?.let { appIcon(it) } }
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)))
            else if (destination.packageName != null) AccountLetterAvatar(destination.name, size = 32.dp)
            else Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(NuvoriIcons.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(destination.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                destination.detail?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // The app's own claim about its WebView: shown to help find the login, below the app that receives it.
                destination.claim?.let {
                    Text(stringResource(R.string.showing, it.toString()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    @Composable
    private fun ColumnScope.CardContent() {
        val request = cardFill ?: return
        CardFillContent(entries, request.asksForSecurityCode && entries.any { it.fourthValue.isNotBlank() }, includeSecurityCode,
            { includeSecurityCode = it }, busy, cardWarning(request), ::fillCard) {
            dismissPicker()
            startActivity(Intent(this@VaultCodesActivity, MainActivity::class.java))
        }
    }

    @Composable
    private fun ColumnScope.ProfileContent() {
        val request = profileFill ?: return
        val choices = remember(entries) { profileChoices(entries, request.fields.values) }
        ProfileFillContent(choices, entries.isNotEmpty(), busy, profileWarning(request), ::fillProfile) {
            dismissPicker()
            startActivity(Intent(this@VaultCodesActivity, MainActivity::class.java))
        }
    }

    @Composable
    private fun UnverifiedWarning(request: LoginFillRequest) {
        StatusBanner(StatusKind.WARNING, title = stringResource(R.string.nuvori_can_t_confirm_this_page),
            message = "${fillDestination(request)} (${request.packageName}) receives what you fill and can read it." +
                (claimedHost(request)?.let { " It says it shows $it." } ?: "") +
                " Search for the login you want, and fill it only if you trust this page.")
    }

    @Composable
    private fun EmbeddedBrowserWarning(request: LoginFillRequest) {
        StatusBanner(StatusKind.WARNING, title = stringResource(R.string.embedded_browser),
            message = "${fillDestination(request)} (${request.packageName}) can read what you fill." +
                (claimedHost(request)?.let { " It says it shows $it; the app, not that site, receives the login." } ?: "") +
                " Choose a login only if you trust this app. Website links do not authorize this app.")
    }

    @Composable
    private fun ColumnScope.UnlockContent(password: String, onPasswordChange: (String) -> Unit, onSubmit: () -> Unit, onFingerprint: () -> Unit) {
        val keyboard = LocalSoftwareKeyboardController.current
        val focus = remember { FocusRequester() }
        var shown by remember { mutableStateOf(false) }
        val fingerprint = remember(busy) { gate.hasValidDailySession && biometricAvailable() }
        // With a usable fingerprint session the prompt comes first; otherwise go straight to typing.
        LaunchedEffect(busy, fingerprint) {
            if (!busy && !fingerprint && keyManager.isInitialized) {
                runCatching { focus.requestFocus() }
                keyboard?.show()
            }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!keyManager.isInitialized) {
                StatusBanner(StatusKind.INFO, stringResource(R.string.open_nuvori_to_create_your_vault_first))
            } else {
                Text(if (passkeyOperation != null) "Unlock to review this passkey request. Creation and sign-in require your confirmation."
                    else if (cardFill != null) "Unlock to choose a card. Nothing is filled until you pick one."
                    else if (profileFill != null) "Unlock to choose your details. Nothing is filled until you select them."
                    else if (profileSave != null) "Unlock to review these details. Nothing is saved until you confirm."
                    else if (saveMode) "Unlock to review this login. Nothing is saved until you confirm."
                    else if (autofillMode) "Unlock to choose a login. Nothing is filled until you select an account."
                    else "Unlock to copy passwords, codes, card details or security answers.", style = MaterialTheme.typography.bodyMedium)
                loginFill?.takeIf { it.embeddedWebView }?.let { EmbeddedBrowserWarning(it) }
                profileFill?.let(::profileWarning)?.let { StatusBanner(StatusKind.WARNING, it, title = stringResource(R.string.embedded_browser)) }
                cardFill?.let(::cardWarning)?.let { StatusBanner(StatusKind.WARNING, it, title = stringResource(R.string.embedded_browser)) }
                if (fingerprint) FilledTonalButton(onClick = onFingerprint, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(NuvoriIcons.Passkey, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.use_fingerprint))
                }
                OutlinedTextField(password, onPasswordChange, label = { Text(stringResource(R.string.master_password)) },
                    singleLine = true, enabled = !busy, isError = unlockFailed,
                    visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); onSubmit() }),
                    trailingIcon = {
                        IconButton(onClick = { shown = !shown }) {
                            Icon(if (shown) NuvoriIcons.EyeOff else NuvoriIcons.Eye,
                                contentDescription = if (shown) "Hide master password" else "Show master password")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus))
                message?.let { StatusBanner(StatusKind.ERROR, it) }
                Button(onClick = { keyboard?.hide(); onSubmit() }, enabled = !busy && password.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { PickerButtonLabel(stringResource(R.string.unlock), busy) }
                Text(stringResource(R.string.a_master_password_starts_a_new_fingerpri),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    @Composable
    private fun ColumnScope.FillContent() {
        val request = loginFill ?: return
        var search by remember { mutableStateOf("") }
        val keyboard = LocalSoftwareKeyboardController.current
        val searchFocus = remember { FocusRequester() }
        val otp = request.otp != null
        val generation = request.newPasswords.isNotEmpty()
        val searchable = !otp && !generation
        val destination = request.origin?.removePrefix("https://") ?: appLabel(request.packageName) ?: request.packageName
        val authenticatorIds = remember(entries) { entries.filter { it.type == EntryType.AUTHENTICATOR }.map { it.id }.toSet() }
        fun authorized(entry: VaultEntry) = loginAuthorizedForDestination(entry, request.packageName, request.identity, request.origin)
        fun codeLinked(entry: VaultEntry) = entry.linkedAuthenticatorId.isNotEmpty() && entry.linkedAuthenticatorId in authenticatorIds
        val eligible = remember(entries) {
            entries.filter { it.type == EntryType.PASSWORD && it.secondaryValue.isNotEmpty() && (!otp || it.linkedAuthenticatorId in authenticatorIds) }
        }
        // The login just filled at this app or site, offered first on its code screen. fillLogin re-checks it at tap time.
        val justSignedIn = remember(entries, codeAfterLoginRefused) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (!otp || codeAfterLoginRefused) null
            else RecentLoginFills.peek(now)?.takeIf {
                codeAfterLoginMatches(it, request.packageName, request.identity, request.origin, request.embeddedWebView, now)
            }?.let { remembered -> eligible.firstOrNull { it.id == remembered.entryId } }
        }
        // Favorites first, then the logins this device fills most.
        val matches = eligible.filter { entry -> authorized(entry) &&
            (!otp || search.isBlank() || listOf(entry.title, entry.primaryValue).any { it.contains(search, true) }) }
            .sortedWith(compareByDescending<VaultEntry> { it.favorite }.thenByDescending { usage.score(it.id) })
        val noMatches = matches.isEmpty()
        val suggested = matches.filter { it.id != justSignedIn?.id }
        // Entry id to the saved origin on the same site. Verified browsers only; filled once, by an explicit tap here.
        val sameSite = remember(entries) {
            if (!searchable) emptyMap() else eligible.mapNotNull { entry ->
                sameSiteSavedOrigin(entry, request.packageName, request.identity, request.origin, request.embeddedWebView)?.let { entry.id to it }
            }.toMap()
        }
        fun tier(entry: VaultEntry) = when {
            authorized(entry) -> LoginMatchTier.EXACT
            entry.id in sameSite -> LoginMatchTier.SAME_SITE
            else -> LoginMatchTier.OTHER
        }
        val sameSiteLogins = remember(entries, usage) { rankLoginSearch(eligible.filter { it.id in sameSite }, "", usage) { LoginMatchTier.SAME_SITE } }
        // "Most used" (MostUsedRule): chosen from every saved login, as on the Passwords page, so a login alone for its
        // site earns it too.
        val mostUsedIds = remember(entries, usage) { com.privatevault.app.security.mostUsedLogins(entries, usage) }
        val browsing = pickerBrowsing(request.unverified, request.embeddedWebView)
        // Heuristic hints only: every one still goes through the confirmation dialog.
        val possible = remember(entries, noMatches, usage) {
            // A page Nuvori can't confirm, or a site an app's WebView claims, never picks a login for the user.
            if (searchable && noMatches && browsing.suggestions) possibleLoginMatches(eligible, request.packageName, appLabel(request.packageName), request.origin,
                embeddedSite = request.embeddedSite.takeIf { browsing.claimedSite && claimedHost(request) != null }, usage = usage) {
                authorized(it) || it.id in sameSite
            } else emptyList()
        }
        val searching = searchable && search.isNotBlank()
        val results = if (searching) rankLoginSearch(eligible, search, usage, ::tier) else emptyList()
        // Nothing is linked yet: list the rest too, so any login is one scroll away before typing.
        val others = remember(entries, noMatches, possible, usage) {
            if (searchable && noMatches && browsing.everyLogin) rankLoginSearch(eligible.filter { entry -> entry.id !in sameSite && possible.none { it.id == entry.id } }, "", usage, ::tier)
            else emptyList()
        }
        // Open the keyboard only when there is nothing better than searching. Exact or same-site logins stay one tap away.
        LaunchedEffect(Unit) {
            if (searchable && noMatches && sameSite.isEmpty() && eligible.isNotEmpty()) {
                runCatching { searchFocus.requestFocus() }
                keyboard?.show()
            }
        }
        @Composable
        fun LoginRow(entry: VaultEntry, matched: LoginMatchTier, action: String = "Fill") = when (matched) {
            LoginMatchTier.EXACT -> AutofillAccountRow(entry, action, codeLinked(entry), mostUsed = entry.id in mostUsedIds) { fillLogin(entry) }
            LoginMatchTier.SAME_SITE -> AutofillAccountRow(entry, stringResource(R.string.fill), codeLinked(entry), moreAction = stringResource(R.string.fill_and_link_2),
                onMore = { pendingLoginLink = entry }, mostUsed = entry.id in mostUsedIds) { fillLogin(entry, grant = PickerFillGrant.SAME_SITE_ONCE) }
            LoginMatchTier.OTHER -> AutofillAccountRow(entry, if (request.unverified) "Fill…" else "Fill and link", codeLinked(entry)) { pendingLoginLink = entry }
        }
        if (searchable) OutlinedTextField(
            search,
            { search = it },
            label = { Text(stringResource(R.string.search_saved_logins)) },
            leadingIcon = { Icon(NuvoriIcons.Search, contentDescription = null) },
            trailingIcon = if (search.isEmpty()) null else {
                { IconButton(onClick = { search = "" }) { Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.clear_search)) } }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            modifier = Modifier.fillMaxWidth().focusRequester(searchFocus),
        )
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (request.unverified) item(key = "unverified") { UnverifiedWarning(request) }
            else if (request.embeddedWebView) item(key = "embedded-browser") { EmbeddedBrowserWarning(request) }
            signInReminder?.takeIf { !otp && !generation }?.let { reminder ->
                item(key = "sign-in-reminder") { SignInReminderNote(reminder) }
            }
            if (otp) item(key = "code-search") {
                OutlinedTextField(search, { search = it }, label = { Text(stringResource(R.string.search_linked_codes)) },
                    singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }), modifier = Modifier.fillMaxWidth())
            }
            if (generation && request.password == null) item(key = "generate-new") {
                Button(onClick = { prepareGeneration(null) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.generate_for_a_new_account)) }
            }
            if (searching) {
                // One ranked list across every eligible login: exact, same site, then name matches.
                if (results.isEmpty()) item(key = "no-search-results") { PickerHint(stringResource(R.string.no_saved_logins_match_this_search)) }
                items(results, key = { "search-${it.id}" }) { entry -> LoginRow(entry, tier(entry)) }
            } else {
                if (justSignedIn != null) {
                    item(key = "just-signed-in-header") {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            PickerSectionHeader(stringResource(R.string.just_signed_in))
                            PickerHint(stringResource(R.string.you_filled_this_login_here_a_moment_ago))
                        }
                    }
                    item(key = "just-signed-in-${justSignedIn.id}") {
                        AutofillAccountRow(justSignedIn, stringResource(R.string.fill_code), codeLinked = true) {
                            fillLogin(justSignedIn, grant = PickerFillGrant.CODE_AFTER_LOGIN)
                        }
                    }
                }
                if (noMatches) {
                    // Under "Just signed in" a missing link is not a problem worth a message.
                    if (justSignedIn == null) item(key = "no-matches") {
                        PickerHint(if (otp) {
                            if (search.isBlank()) "No saved login for $destination has a linked authenticator code. Link a code to its login in Nuvori first."
                            else "No linked codes match this search."
                        } else if (eligible.isEmpty()) "You have no saved logins yet. Open Nuvori to add one."
                        else if (searchable) "No saved login is linked to $destination yet. Pick one below or search your logins. Nuvori asks before it links anything."
                        else "No saved login is linked to $destination yet.")
                    }
                } else if (suggested.isNotEmpty()) {
                    item(key = "suggested-header") { PickerSectionHeader(if (justSignedIn != null) "Other logins for $destination" else "Suggested for $destination") }
                    items(suggested, key = { "matched-${it.id}" }) { entry ->
                        if (generation) GenerationCard(entry, codeLinked(entry))
                        else LoginRow(entry, LoginMatchTier.EXACT, if (otp) "Fill code" else "Fill login")
                    }
                }
                if (sameSiteLogins.isNotEmpty()) {
                    item(key = "same-site-header") {
                        val savedHosts = sameSiteLogins.mapNotNull { sameSite[it.id]?.removePrefix("https://") }.distinct()
                        val site = request.origin?.let(::registrableDomain)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            PickerSectionHeader(stringResource(R.string.same_site_different_page))
                            PickerHint(if (savedHosts.size == 1) "Saved for ${savedHosts.single()}. Fill uses it here once, without linking."
                                else "Saved for other pages of ${site ?: destination}. Fill uses one here once, without linking.")
                        }
                    }
                    items(sameSiteLogins, key = { "same-site-${it.id}" }) { entry -> LoginRow(entry, LoginMatchTier.SAME_SITE) }
                }
                if (possible.isNotEmpty()) {
                    item(key = "possible-header") {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            PickerSectionHeader(stringResource(R.string.possible_matches))
                            PickerHint(claimedHost(request)?.let { "These look related to $destination or to $it, the site it says it shows. You confirm before one is filled or linked." }
                                ?: "These look related to $destination. You confirm before one is filled or linked.")
                        }
                    }
                    items(possible, key = { "possible-${it.id}" }) { entry -> LoginRow(entry, LoginMatchTier.OTHER) }
                }
                if (others.isNotEmpty()) {
                    item(key = "others-header") { PickerSectionHeader(stringResource(R.string.all_saved_logins)) }
                    items(others, key = { "other-${it.id}" }) { entry -> LoginRow(entry, LoginMatchTier.OTHER) }
                }
            }
            item(key = "hint") {
                PickerHint(if (generation) "Generate a 24-character password and save a separate login before filling. Your current login stays available until you confirm the website accepted the change."
                    else if (otp) "Choose a login to fill its linked authenticator code."
                    else if (passwordCredentialOperation != null) "Choose a login to return through Android Credential Manager."
                    else if (request.password == null) "Choose an account to fill its username. The next screen requires a separate selection."
                    else "Choose a login to fill its username and password.")
            }
            item(key = "open-nuvori") {
                TextButton(onClick = {
                    dismissPicker()
                    startActivity(Intent(this@VaultCodesActivity, MainActivity::class.java))
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.open_nuvori_to_manage_passwords)) }
            }
        }
    }

    @Composable
    private fun GenerationCard(entry: VaultEntry, codeLinked: Boolean) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AccountLetterAvatar(entry.title, site = com.privatevault.app.security.loginIconSite(entry))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(entry.primaryValue.ifBlank { entry.title }, style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (entry.primaryValue.isNotBlank() && entry.title != entry.primaryValue) Text(entry.title,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (codeLinked) StatusChip(StatusKind.INFO, stringResource(R.string.code_linked), Modifier.padding(top = 4.dp))
                    }
                }
                Button(onClick = { prepareGeneration(entry) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.generate_new_password_for_this_account))
                }
            }
        }
    }

    @Composable
    private fun ColumnScope.SaveContent() {
        val request = loginSave ?: return
        // An embedded WebView's claimed site only names the login, so it is easy to find. It is never saved as its website.
        val defaultTitle = remember(request) { request.origin?.removePrefix("https://") ?: saveSite ?: appLabel(request.packageName) ?: request.packageName }
        var name by remember(request) { mutableStateOf(defaultTitle) }
        var typedUsername by remember(request) { mutableStateOf(if (request.usernameConfirmed) "" else request.username) }
        var showPassword by remember(request) { mutableStateOf(false) }
        // Some forms have no username field, or only a guessed one. Then the user types or confirms it, or updates a login that has one.
        val needsUsername = request.username.isBlank() || !request.usernameConfirmed
        // The same account at this website, a linked one or another page of the same site, or linked to this app.
        val candidates = com.privatevault.app.security.loginSaveCandidates(entries, request.origin, request.packageName,
            request.identity, request.username, anyAccount = needsUsername)
        val identical = candidates.filter { samePassword(it, request.password) }
        val different = candidates.filter { candidate -> identical.none { it.id == candidate.id } }
        val canCreate = !needsUsername || (typedUsername.isNotBlank() && typedUsername.length <= 1024)
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (needsUsername) OutlinedTextField(typedUsername, { typedUsername = it.take(1024) },
                        label = { Text(stringResource(R.string.username_or_email)) }, singleLine = true,
                        supportingText = { Text(if (request.usernameConfirmed) "Required to save a new login."
                            else "Check this is your account name, not a server or workspace.") }, modifier = Modifier.fillMaxWidth())
                    else PickerLabeledValue(stringResource(R.string.username), request.username)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(R.string.password), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Fixed length when hidden: neither the password nor its length belongs on screen.
                            if (showPassword) Text(request.password.concatToString(), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            else Text("••••••••", Modifier.weight(1f).clearAndSetSemantics { contentDescription = "Password hidden" },
                                style = MaterialTheme.typography.bodyLarge)
                            TextButton(onClick = { showPassword = !showPassword }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(if (showPassword) "Hide" else "Show")
                            }
                        }
                    }
                    OutlinedTextField(name, { name = it.take(200) }, label = { Text(stringResource(R.string.name)) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                }
            }
            if (identical.isNotEmpty()) {
                StatusBanner(StatusKind.SUCCESS, stringResource(R.string.this_password_is_already_saved_in_nuvori))
                Button(onClick = ::finishAlreadySaved, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.done)) }
                OutlinedButton(enabled = !busy && canCreate, onClick = { saveLogin(null, typedUsername, name) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { PickerButtonLabel(stringResource(R.string.save_as_new_login), busy && savingId == "new") }
            } else {
                if (different.isNotEmpty()) {
                    StatusBanner(StatusKind.INFO, if (different.size == 1) "This account is already saved with a different password. Update it, or keep both."
                        else "These logins for this account have a different password. Update one, or keep both.")
                    different.forEach { entry ->
                        key(entry.id) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (different.size == 1) Button(enabled = !busy, onClick = { selectedUpdate = entry },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { PickerButtonLabel(stringResource(R.string.update, entry.title.toString()), busy && savingId == entry.id) }
                                else FilledTonalButton(enabled = !busy, onClick = { selectedUpdate = entry },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { PickerButtonLabel(stringResource(R.string.update, entry.title.toString()), busy && savingId == entry.id) }
                                if (needsUsername) PickerHint(stringResource(R.string.username_2, entry.primaryValue.toString()))
                            }
                        }
                    }
                }
                if (different.isEmpty()) Button(enabled = !busy && canCreate, onClick = { saveLogin(null, typedUsername, name) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { PickerButtonLabel(stringResource(R.string.save_as_new_login), busy && savingId == "new") }
                else OutlinedButton(enabled = !busy && canCreate, onClick = { saveLogin(null, typedUsername, name) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { PickerButtonLabel(stringResource(R.string.save_as_new_login), busy && savingId == "new") }
            }
        }
    }

    /**
     * The details review (shared rule, SPEC 3): already saved (nothing to do), an update of the one matching profile
     * (adding only what it lacks, or replacing the parts shown here old and new), or new. "Save as new" stays offered.
     */
    @Composable
    private fun ColumnScope.ProfileSaveContent() {
        val request = profileSave ?: return
        val saved = remember(entries) { entries.mapNotNull { com.privatevault.app.autofill.ProfileMerge.savedOf(it.id, it.primaryValue) } }
        val capture = remember(saved) { com.privatevault.app.autofill.ProfileMerge.readLine2(request.capture, saved, request.formHasUnit) }
        val shown = remember(saved, capture) { com.privatevault.app.autofill.ProfileMerge.classify(capture, saved) }
        val target = entries.firstOrNull { it.id == shown.target }
        val current = saved.firstOrNull { it.id == shown.target }?.values.orEmpty()
        val defaultName = remember(request) { capture["name"].orEmpty().ifBlank { capture["email"].orEmpty() }.ifBlank { "Contact details" }.take(200) }
        var name by remember(request) { mutableStateOf(defaultName) }
        val canCreate = name.isNotBlank() && name.length <= 200
        val update = shown.result == com.privatevault.app.autofill.ProfileMerge.Result.UPDATE ||
            shown.result == com.privatevault.app.autofill.ProfileMerge.Result.CONFLICT_UPDATE
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    com.privatevault.app.autofill.ProfileMerge.PARTS.forEach { part ->
                        capture[part]?.takeIf { it.isNotBlank() }?.let { PickerLabeledValue(profilePartLabel(part), it) }
                    }
                }
            }
            when {
                shown.result == com.privatevault.app.autofill.ProfileMerge.Result.ALREADY_SAVED -> {
                    StatusBanner(StatusKind.SUCCESS, "These details are already saved in Nuvori.")
                    Button(onClick = ::dismissPicker, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.done)) }
                }
                update && target != null -> {
                    val title = target.title.ifBlank { "Contact details" }
                    val adds = shown.add.joinToString(", ") { profilePartLabel(it).lowercase() }
                    StatusBanner(StatusKind.INFO, if (shown.replace.isEmpty()) "Adds the $adds to $title. Nothing saved there changes."
                        else "These details differ from $title. Updating changes only what is listed below" +
                            (if (adds.isNotEmpty()) " and adds the $adds." else "."))
                    shown.replace.forEach { part ->
                        PickerLabeledValue(profilePartLabel(part), "${current[part].orEmpty().trim()} → ${capture[part].orEmpty().trim()}")
                    }
                    Button(enabled = !busy, onClick = { saveProfileDetails(shown, null) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        PickerButtonLabel("Update $title", busy && savingId == target.id)
                    }
                    OutlinedTextField(name, { name = it.take(200) }, label = { Text(stringResource(R.string.name)) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    OutlinedButton(enabled = !busy && canCreate, onClick = { saveProfileDetails(shown, name) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { PickerButtonLabel("Save as new", busy && savingId == "new") }
                }
                else -> {
                    OutlinedTextField(name, { name = it.take(200) }, label = { Text(stringResource(R.string.name)) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth())
                    Button(enabled = !busy && canCreate, onClick = { saveProfileDetails(shown, name) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { PickerButtonLabel("Save to Nuvori", busy && savingId == "new") }
                }
            }
        }
    }

    private fun profilePartLabel(part: String): String = when (part) {
        "name" -> "Name"; "email" -> "Email"; "phone" -> "Phone"; "address1" -> "Address"; "address2" -> "Address line 2"
        "unit" -> "Unit"; "city" -> "City"; "state" -> "State"; "postalCode" -> "Postal code"; "country" -> "Country"
        "birthDate" -> "Birth date"
        else -> part
    }

    /**
     * Writes the reviewed details: with [newTitle] null, the update the review showed ([shown]) to its profile, which
     * keeps its id, title and folders and syncs as an ordinary edit (new modified time); otherwise a new profile named
     * [newTitle]. An update is written only if the vault, read again here, still gives exactly [shown]; otherwise the
     * review shows the new comparison and nothing changes.
     */
    private fun saveProfileDetails(shown: com.privatevault.app.autofill.ProfileMerge.Classification, newTitle: String?) {
        val request = profileSave ?: return
        if (busy || !pickerVisible || !unlocked || !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        if (request.expiresAt <= android.os.SystemClock.elapsedRealtime() ||
            appSigningIdentity(this, request.packageName) != request.identity ||
            (request.origin != null && !trustedBrowser(request.packageName, request.identity))) {
            dismissPicker(); return
        }
        if (newTitle != null && (newTitle.isBlank() || newTitle.length > 200)) return
        if (newTitle == null && shown.target == null) return
        val key = saveKey?.copyOf() ?: return
        busy = true
        message = null
        savingId = if (newTitle == null) shown.target else "new"
        saving = lifecycleScope.launch {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    val database = VaultDatabase.open(applicationContext, key)
                    try {
                        val written = database.captureEntryUpserts(AndroidDeviceIdentityStore(applicationContext), key) {
                            val current = autofillProfileEntries()
                            val saved = current.mapNotNull { com.privatevault.app.autofill.ProfileMerge.savedOf(it.id, it.primaryValue) }
                            val capture = com.privatevault.app.autofill.ProfileMerge.readLine2(request.capture, saved, request.formHasUnit)
                            if (newTitle == null) {
                                val merged = com.privatevault.app.autofill.ProfileMerge.mergedValue(capture,
                                    current.map { it.id to it.primaryValue }, shown) ?: return@captureEntryUpserts false
                                val entry = current.first { it.id == shown.target }
                                updateEntry(entry.copy(primaryValue = merged, updatedAt = System.currentTimeMillis()))
                            } else {
                                val profile = com.privatevault.app.autofill.AutofillProfile(capture["name"].orEmpty(), capture["email"].orEmpty(),
                                    capture["phone"].orEmpty(), capture["address1"].orEmpty(), capture["address2"].orEmpty(),
                                    capture["unit"].orEmpty(), capture["city"].orEmpty(), capture["state"].orEmpty(),
                                    capture["postalCode"].orEmpty(), capture["country"].orEmpty())
                                insertEntry(VaultEntry(type = EntryType.AUTOFILL, title = newTitle.trim(), primaryValue = profile.encode()))
                            }
                            true
                        }
                        if (written) {
                            com.privatevault.app.sync.LanSyncService.publishCredentialChanges(applicationContext, database)
                            // The device copy (when on) offers the new details at once, and its save check knows them.
                            runCatching {
                                database.dao().settings()?.vaultId?.takeIf { it.isNotBlank() }?.let { vaultId ->
                                    com.privatevault.app.autofill.UnlockedProfileStore(applicationContext).publish(vaultId, database.dao().autofillProfileEntries())
                                }
                            }
                            null
                        } else database.dao().autofillProfileEntries()
                    } finally { database.close() }
                }
                if (outcome == null) {
                    toast(if (newTitle == null) "Details updated in Nuvori" else "Details saved to Nuvori")
                    dismissPicker()
                } else {
                    entries = outcome
                    message = "Your saved details changed since this opened. Check the comparison again."
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "Couldn't save these details. Cancel and add them in Nuvori." }
            finally { key.fill(0); busy = false; savingId = null }
        }
    }

    private fun samePassword(entry: VaultEntry, password: CharArray): Boolean =
        entry.secondaryValue.length == password.size && password.indices.all { entry.secondaryValue[it] == password[it] }

    @androidx.annotation.RequiresApi(34)
    @Composable
    private fun ColumnScope.PasskeyContent(operation: PasskeyOperation) {
        val source = remember(operation) { operation.displaySource(this@VaultCodesActivity) }
        if (operation.create) {
            val rp = remember(operation) { runCatching { operation.input.getJSONObject("rp") }.getOrNull() }
            val user = remember(operation) { runCatching { operation.input.getJSONObject("user") }.getOrNull() }
            val rpId = rp?.optString("id").orEmpty()
            val rpName = rp?.optString("name").orEmpty()
            val userName = user?.optString("name").orEmpty()
            val displayName = user?.optString("displayName").orEmpty()
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            PickerKeyBadge()
                            Text(stringResource(R.string.new_passkey), style = MaterialTheme.typography.titleMedium)
                        }
                        PickerLabeledValue(stringResource(R.string.website_or_app), if (rpName.isNotBlank() && rpName != rpId) "$rpName ($rpId)" else rpId)
                        PickerLabeledValue(stringResource(R.string.account), if (displayName.isNotBlank() && displayName != userName) "$displayName ($userName)" else userName)
                        PickerHint(source)
                    }
                }
                PickerHint(stringResource(R.string.keep_an_encrypted_backup_to_transfer_it))
                Button(enabled = !busy, onClick = { usePasskey(null) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    PickerButtonLabel(stringResource(R.string.create_passkey), busy)
                }
            }
        } else {
            // Several accounts on one site: the one this device signs in with most comes first and carries the badge.
            val matches = remember(passkeys, operation, usage) {
                passkeys.filter { com.privatevault.app.passkeys.PasskeyCrypto.matches(it, operation.input) }.sortedByUse(usage) { it.id }
            }
            val mostUsedId = remember(matches, usage) { usage.mostUsed(matches.map { it.id }) }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { PickerHint(source) }
                if (matches.isEmpty()) item { Text(stringResource(R.string.no_matching_passkeys_in_this_vault)) }
                items(matches, key = { it.id }) { passkey ->
                    PickerPasskeyRow(passkey, !busy, mostUsed = passkey.id == mostUsedId) { usePasskey(passkey) }
                }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
        }
    }
}

@Composable
private fun PickerKeyBadge() {
    Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer).clearAndSetSemantics { },
        contentAlignment = Alignment.Center) {
        Icon(NuvoriIcons.Password, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

@Composable
private fun PickerPasskeyRow(passkey: VaultPasskey, enabled: Boolean, mostUsed: Boolean = false, onClick: () -> Unit) {
    val account = passkey.username.ifBlank { passkey.displayName.ifBlank { passkey.rpId } }
    val description = "Sign in as $account on ${passkey.rpId}" + if (mostUsed) ", $MOST_USED_SPOKEN" else ""
    Card(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()
        .semantics { role = Role.Button; contentDescription = description }) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PickerKeyBadge()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TextWithMostUsed(account, mostUsed, MaterialTheme.typography.titleMedium, maxLines = 2)
                Text(passkey.rpId, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(stringResource(R.string.sign_in), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        }
    }
}

@Composable
private fun PickerLabeledValue(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun PickerSectionHeader(text: String) {
    Text(text, Modifier.padding(top = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun PickerHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Button label that shows a small spinner while that button's action is running. */
@Composable
private fun RowScope.PickerButtonLabel(text: String, spinning: Boolean) {
    if (spinning) {
        CircularProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
    }
    Text(text)
}
