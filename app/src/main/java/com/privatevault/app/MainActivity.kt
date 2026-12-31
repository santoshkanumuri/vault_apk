package com.privatevault.app

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.service.quicksettings.TileService
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.combine
import com.privatevault.app.nfc.NfcCardReader
import com.privatevault.app.notes.rememberSensitiveClipboard
import com.privatevault.app.security.BiometricGate
import com.privatevault.app.security.BiometricActionGate
import com.privatevault.app.security.CvvCheck
import com.privatevault.app.security.cvvCheck
import com.privatevault.app.widget.WidgetRequest

class MainActivity : FragmentActivity() {
    companion object {
        const val ACTION_OPEN_SYNC_SETTINGS = "com.privatevault.app.OPEN_SYNC_SETTINGS"
        /** The stale-backup notification: opens Backup and import ([BackupSettingsRequest]). */
        const val ACTION_OPEN_BACKUP_SETTINGS = "com.privatevault.app.OPEN_BACKUP_SETTINGS"
        /** A site's setup link was kept in memory (SetupLinkActivity); the unlocked vault opens Add code with it. */
        const val ACTION_OPEN_SETUP_LINK = "com.privatevault.app.OPEN_SETUP_LINK"
    }

    private lateinit var viewModel: VaultViewModel
    private var syncSettingsRequested by mutableStateOf(false)
    private var screenOffReceiver: BroadcastReceiver? = null
    private val biometricGate by lazy { BiometricGate(applicationContext) }
    private val nfcReader by lazy { NfcCardReader(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Draw behind transparent system bars on every API level; NuvoriTheme sets the icon colour from the palette.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        syncSettingsRequested = opensSyncSettings(intent)
        if (savedInstanceState == null && intent?.action == ACTION_OPEN_BACKUP_SETTINGS) BackupSettingsRequest.request()
        val emulatorDebug = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0 &&
            Build.FINGERPRINT.contains("sdk_gphone")
        if (!emulatorDebug) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        viewModel = ViewModelProvider(this)[VaultViewModel::class.java]
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                combine(viewModel.nfcScanning, viewModel.nfcEnabled, viewModel.status) { scanning, enabled, state ->
                    scanning && enabled && state is VaultStatus.Unlocked
                }.collect { active ->
                    if (active) nfcReader.start(viewModel::canReadNfc, viewModel::finishNfcScan, viewModel::failNfcScan)
                    else nfcReader.stop()
                }
            }
        }
        screenOffReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                viewModel.lock(LockReason.SCREEN_OFF)
            }
        }.also { registerReceiver(it, IntentFilter(Intent.ACTION_SCREEN_OFF)) }
        setContent {
            // Copy or cut in any text field (a shown password or answer, a card number, the master password) goes
            // through ClipboardGuard too, like the copy buttons.
            CompositionLocalProvider(LocalClipboardManager provides rememberSensitiveClipboard("Text")) {
                PrivateVaultApp(
                    viewModel = viewModel,
                    biometricAvailable = biometricAvailable(),
                    onBiometricUnlock = ::showBiometricPrompt,
                    onEnableDailyBiometric = ::enableDailyBiometric,
                    onBiometricAction = ::showBiometricAction,
                    onCopySecret = ::copySecret,
                    openSyncSettings = syncSettingsRequested,
                    onSyncSettingsOpened = { syncSettingsRequested = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (opensSyncSettings(intent)) syncSettingsRequested = true
        if (intent.action == ACTION_OPEN_BACKUP_SETTINGS) BackupSettingsRequest.request()
    }

    @Suppress("DEPRECATION")
    private fun opensSyncSettings(intent: Intent?): Boolean {
        if (intent?.action == ACTION_OPEN_SYNC_SETTINGS) return true
        if (intent?.action != TileService.ACTION_QS_TILE_PREFERENCES) return false
        val source = intent.getParcelableExtra<ComponentName>(Intent.EXTRA_COMPONENT_NAME)
        return source == null || source.className == AutoSyncTileService::class.java.name
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            // Left before the unlock: a button tapped on the home screen widget is off again.
            WidgetRequest.left()
            viewModel.onAppBackgrounded()
        }
    }

    override fun onResume() {
        super.onResume()
        WidgetRequest.shown()
    }

    override fun onPause() {
        nfcReader.stop()
        viewModel.cancelNfcScan()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        viewModel.onAppForegrounded()
    }

    /** Keys on a hardware keyboard count as activity for the inactivity lock, as touches do (review AND-3). */
    override fun onUserInteraction() {
        super.onUserInteraction()
        viewModel.touchFromUser()
    }

    /**
     * Ctrl+K, or "/" alone, opens Search everything from a hardware keyboard while the vault shows a screen that has it.
     * Keys a text field takes, such as "/" while typing, never get here.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val search = event != null && event.repeatCount == 0 && when (keyCode) {
            KeyEvent.KEYCODE_K -> event.hasModifiers(KeyEvent.META_CTRL_ON)
            KeyEvent.KEYCODE_SLASH -> event.hasNoModifiers()
            else -> false
        }
        return search && SearchShortcut.request() || super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        nfcReader.stop()
        screenOffReceiver?.let { unregisterReceiver(it) }
        super.onDestroy()
    }

    private fun biometricDismissed(errorCode: Int) = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
        errorCode == BiometricPrompt.ERROR_USER_CANCELED || errorCode == BiometricPrompt.ERROR_CANCELED

    private fun biometricAvailable(): Boolean = BiometricManager.from(this)
        .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    private fun showBiometricPrompt() {
        val cipher = biometricGate.dailyDecryptionCipher() ?: run {
            viewModel.requireMasterPasswordForBiometric()
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val authenticatedCipher = result.cryptoObject?.cipher ?: return
                    runCatching { biometricGate.finishDailyUnlock(authenticatedCipher) }
                        .onSuccess(viewModel::unlockWithBiometric)
                        .onFailure { biometricGate.clearDailySession(); viewModel.requireMasterPasswordForBiometric() }
                }
            })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Nuvori")
            .setSubtitle("Confirm it's you")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButtonText("Use master password")
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    private fun enableDailyBiometric() {
        if (!biometricAvailable()) {
            viewModel.skipDailyBiometric()
            return
        }
        val cipher = viewModel.dailyBiometricEncryptionCipher() ?: run {
            viewModel.skipDailyBiometric()
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    result.cryptoObject?.cipher?.let(viewModel::enableDailyBiometric)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    viewModel.skipDailyBiometric()
                    if (!biometricDismissed(errorCode))
                        viewModel.notify("Fingerprint or face unlock wasn't turned on. Use the master password next time.", StatusKind.INFO)
                }
            })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Turn on fingerprint or face unlock")
            .setSubtitle("Confirm it's you to protect the vault key")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButtonText("Not now")
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    /**
     * Shows or copies a CVV after a fresh check (card review CARD-1): a Class 3 fingerprint or face when one is
     * enrolled, otherwise the screen lock on Android 11+. A key that a new fingerprint invalidated is replaced, and the
     * new key still needs the check. Without any way to check, the CVV stays hidden.
     */
    private fun showBiometricAction(onSuccess: () -> Unit) {
        val gate = BiometricActionGate()
        val strongEnrolled = biometricAvailable()
        val strongCipher = if (strongEnrolled) runCatching { gate.encryptionCipher() }.getOrNull() else null
        val screenLockSet = getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        val check = cvvCheck(strongEnrolled, strongCipher != null, screenLockSet, Build.VERSION.SDK_INT)
        val cipher = when (check) {
            CvvCheck.STRONG_BIOMETRIC -> strongCipher
            CvvCheck.SCREEN_LOCK -> runCatching { gate.screenLockCipher() }.getOrNull()
            else -> null
        }
        if (cipher == null) {
            viewModel.notify(getString(when (check) {
                CvvCheck.SET_UP_SCREEN_LOCK -> R.string.cvv_check_set_up_screen_lock
                CvvCheck.SET_UP_FINGERPRINT -> R.string.cvv_check_set_up_fingerprint
                else -> R.string.cvv_check_try_again
            }), StatusKind.WARNING)
            return
        }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    // Security review L-08: the action key needs a fresh check for each use (strong biometric, or the
                    // screen lock without one), so only a real check lets this cipher encrypt. A faked callback can't pass.
                    val proven = runCatching { result.cryptoObject?.cipher?.doFinal(ByteArray(16))?.isNotEmpty() == true }.getOrDefault(false)
                    if (proven) onSuccess()
                    else viewModel.notify(if (check == CvvCheck.SCREEN_LOCK) getString(R.string.cvv_check_screen_lock_incomplete)
                        else "Fingerprint check did not complete.", StatusKind.WARNING)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (!biometricDismissed(errorCode))
                        viewModel.notify(errString.toString().ifBlank {
                            if (check == CvvCheck.SCREEN_LOCK) getString(R.string.cvv_check_screen_lock_unfinished)
                            else "Fingerprint or face check didn't finish."
                        }, StatusKind.WARNING)
                }
            })
        val info = BiometricPrompt.PromptInfo.Builder().setTitle("Reveal CVV")
        if (check == CvvCheck.SCREEN_LOCK) {
            // Android shows its own Cancel on the screen lock prompt and refuses a second one.
            info.setSubtitle(getString(R.string.cvv_check_screen_lock_subtitle))
                .setAllowedAuthenticators(BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            info.setSubtitle("Confirm it's you")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButtonText("Cancel")
        }
        prompt.authenticate(info.build(), BiometricPrompt.CryptoObject(cipher))
    }

    private fun copySecret(label: String, value: String) {
        val nextCode = label == NEXT_CODE_COPY_LABEL
        val name = if (nextCode) CODE_COPY_LABEL else label
        if (runCatching { com.privatevault.app.security.ClipboardGuard.copy(this, name, value) }.isFailure) {
            viewModel.notify("Couldn't copy $name.", StatusKind.ERROR)
            return
        }
        viewModel.notify(if (nextCode) getString(R.string.next_code_copied) else "$name copied", StatusKind.SUCCESS)
    }
}
