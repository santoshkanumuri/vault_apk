package com.privatevault.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.autofill.AutofillManager
import androidx.biometric.BiometricManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.backup.BackupHealthRules
import com.privatevault.app.backup.BackupNudgeStore
import com.privatevault.app.backup.DriveBackupRunner
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.passkeys.VaultCredentialService
import com.privatevault.app.security.BiometricGate
import com.privatevault.app.setup.BiometricReadiness
import com.privatevault.app.setup.FinishSetupAction
import com.privatevault.app.setup.FinishSetupFacts
import com.privatevault.app.setup.FinishSetupRow
import com.privatevault.app.setup.FinishSetupRules
import com.privatevault.app.setup.FinishSetupSaved
import com.privatevault.app.setup.FinishSetupStep
import com.privatevault.app.setup.FinishSetupStore
import com.privatevault.app.sync.MemberStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Finish setting up on Home (AND-5): live state for autofill, passkeys, fingerprint unlock, the
 * Quick copy tile and a backup, one action per step. The rules are in FinishSetupRules; this file
 * reads the facts and draws the card. The backup step is the "Protect against a lost phone" nudge
 * (BackupHealthUi.kt): while the card asks for a backup, that card stays away, and dismissing
 * either one dismisses both.
 */

/** The settings page the backup step opens (see SettingsDialog). */
private const val BACKUP_PAGE = "Backup and import"

/** Home's setup and backup notices: the backup warning or nudge (SYNC-1), then Finish setting up. */
@Composable
internal fun HomeSetupNotices(viewModel: VaultViewModel, itemCount: Int, openSettings: (String?) -> Unit) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val facts = rememberFinishSetupFacts(viewModel)
    val store by FinishSetupStore.state.collectAsStateWithLifecycle()
    val view = FinishSetupRules.view(facts, if (store.loaded) FinishSetupSaved(store.dismissed, store.completed) else null)
    LaunchedEffect(view.nowComplete) { if (view.nowComplete) FinishSetupStore.complete(appContext) }
    BackupHealthHome(viewModel, itemCount, openSettings, showProtectNudge = view.separateBackupNudgeAllowed)
    if (view.cardVisible) FinishSetupCard(viewModel, view.rows, openBackup = { openSettings(BACKUP_PAGE) }, onDismiss = {
        if (FinishSetupRules.dismissEndsBackupNudge(view)) BackupNudgeStore.dismiss(appContext)
        FinishSetupStore.dismiss(appContext)
        viewModel.notify(context.getString(R.string.finish_setup_dismissed), StatusKind.INFO)
    })
}

/** What Android says about this phone's setup. [readDeviceSetup] reads all but [fingerprintOn], off the main thread. */
private data class DeviceSetup(val autofillOn: Boolean, val passkeysOn: Boolean?, val biometric: BiometricReadiness,
    val fingerprintOn: Boolean = false)

private fun readDeviceSetup(context: Context): DeviceSetup {
    val autofill = runCatching { context.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() == true }
        .getOrDefault(false)
    // Null when Android can't say: the step then stays off the card rather than show a guess.
    val passkeys = if (Build.VERSION.SDK_INT >= 34) runCatching {
        context.getSystemService(android.credentials.CredentialManager::class.java)
            ?.isEnabledCredentialProviderService(ComponentName(context, VaultCredentialService::class.java))
    }.getOrNull() else null
    val biometric = when (runCatching { BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) }
        .getOrDefault(BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE)) {
        BiometricManager.BIOMETRIC_SUCCESS -> BiometricReadiness.READY
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricReadiness.NOT_ENROLLED
        else -> BiometricReadiness.UNAVAILABLE
    }
    return DeviceSetup(autofill, passkeys, biometric)
}

/**
 * The facts for [FinishSetupRules], or null until all are known. Android's part is read again each
 * time Nuvori resumes (back from Android's settings, say) and after the fingerprint prompt closes.
 */
@Composable
private fun rememberFinishSetupFacts(viewModel: VaultViewModel): FinishSetupFacts? {
    val appContext = LocalContext.current.applicationContext
    val backup by viewModel.driveBackupStatus.collectAsStateWithLifecycle()
    val nudge by BackupNudgeStore.facts.collectAsStateWithLifecycle()
    val members by viewModel.pairedDevices.collectAsStateWithLifecycle()
    // Set by the same refresh that reads the paired devices, so it tells that they are known.
    val local by viewModel.localSyncDevice.collectAsStateWithLifecycle()
    val security by viewModel.securitySettings.collectAsStateWithLifecycle()
    val store by FinishSetupStore.state.collectAsStateWithLifecycle()
    val askingFingerprint by viewModel.requestDailyBiometric.collectAsStateWithLifecycle()
    var resumes by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumes++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching {
                // Drive backup's state before the nudge's facts, as for the nudge: the backup step waits until it is known.
                DriveBackupRunner.load(appContext)
                BackupNudgeStore.load(appContext)
            }
            runCatching { FinishSetupStore.load(appContext) }
        }
    }
    var device by remember { mutableStateOf<DeviceSetup?>(null) }
    LaunchedEffect(resumes, askingFingerprint) {
        if (askingFingerprint) return@LaunchedEffect
        val fromAndroid = withContext(Dispatchers.IO) { readDeviceSetup(appContext) }
        // On the main thread, and never while the fingerprint prompt is up: this check clears a session that is no
        // longer valid, Keystore key included, and the prompt's new key must not go with it.
        if (viewModel.requestDailyBiometric.value) return@LaunchedEffect
        device = fromAndroid.copy(fingerprintOn = runCatching { BiometricGate(appContext).hasValidDailySession }.getOrDefault(false))
    }
    val read = device
    if (!nudge.loaded || !store.loaded || local == null || read == null) return null
    // The nudge's own rule, for any item count: protected means Drive backup on, a paired device, or a recent backup or export.
    val backupProtected = !BackupHealthRules.protectNudge(BackupHealthRules.NUDGE_MIN_ITEMS,
        members.count { it.status == MemberStatus.ACTIVE.name }, backup.enabled, backup.lastBackupAt, nudge.lastExportAt,
        dismissed = false, now = System.currentTimeMillis())
    return FinishSetupFacts(sdk = Build.VERSION.SDK_INT, autofillOn = read.autofillOn, passkeysOn = read.passkeysOn,
        biometric = read.biometric, masterPasswordEveryUnlock = security.masterPasswordIntervalMs == 0L,
        fingerprintOn = read.fingerprintOn, tileAdded = store.tileAdded, backupProtected = backupProtected,
        backupNudgeDismissed = nudge.dismissed)
}

@Composable
private fun FinishSetupCard(viewModel: VaultViewModel, rows: List<FinishSetupRow>, openBackup: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var askPassword by remember { mutableStateOf(false) }
    var showTileSteps by remember { mutableStateOf(false) }
    val manual: (Int) -> Unit = { text -> viewModel.notify(context.getString(text), StatusKind.INFO) }
    val run: (FinishSetupAction) -> Unit = { action ->
        when (action) {
            FinishSetupAction.OPEN_AUTOFILL_SETTINGS -> runCatching {
                context.startActivity(Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE, Uri.parse("package:${context.packageName}")))
            }.onFailure { manual(R.string.finish_setup_autofill_manual) }
            // The step shows only from Android 14 (FinishSetupRules.PASSKEYS_FROM_SDK).
            FinishSetupAction.OPEN_PASSKEY_SETTINGS -> runCatching {
                if (Build.VERSION.SDK_INT >= 34) androidx.credentials.CredentialManager.create(context).createSettingsPendingIntent().send()
                else throw UnsupportedOperationException("Passkeys need Android 14 or newer")
            }.onFailure { manual(R.string.finish_setup_passkeys_manual) }
            FinishSetupAction.TURN_ON_FINGERPRINT -> { askPassword = true }
            FinishSetupAction.ADD_FINGERPRINT -> runCatching { context.startActivity(fingerprintEnrollIntent()) }
                .recoverCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                .onFailure { manual(R.string.finish_setup_fingerprint_enroll_manual) }
            FinishSetupAction.ADD_TILE -> requestVaultCodesTile(context)
            FinishSetupAction.SHOW_TILE_STEPS -> { showTileSteps = true }
            FinishSetupAction.OPEN_BACKUP_SETTINGS -> openBackup()
        }
    }
    HairlineCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsIconBadge(NuvoriIcons.Check)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.finish_setup_title), Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.finish_setup_progress, rows.count { it.done }, rows.size),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.finish_setup_dismiss), modifier = Modifier.size(20.dp))
                }
            }
            rows.forEachIndexed { index, row ->
                if (index > 0) HorizontalDivider()
                FinishSetupStepRow(row, onAction = { run(row.action) })
            }
        }
    }
    if (askPassword) FingerprintPasswordDialog(viewModel, onClose = { askPassword = false })
    if (showTileSteps) AlertDialog(onDismissRequest = { showTileSteps = false },
        title = { Text(stringResource(R.string.finish_setup_tile_steps_title)) },
        text = { Text(stringResource(R.string.finish_setup_tile_steps_text)) },
        confirmButton = { TextButton(onClick = { showTileSteps = false }) { Text(stringResource(R.string.finish_setup_ok)) } })
}

/** Android's screen for adding a strong fingerprint or face. */
@Suppress("DEPRECATION") // ACTION_FINGERPRINT_ENROLL is the screen on Android 10, before ACTION_BIOMETRIC_ENROLL.
private fun fingerprintEnrollIntent(): Intent =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Intent(Settings.ACTION_BIOMETRIC_ENROLL)
        .putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)
    else Intent(Settings.ACTION_FINGERPRINT_ENROLL)

private data class StepText(val icon: ImageVector, val title: Int, val text: Int, val action: Int)

private fun stepText(row: FinishSetupRow): StepText = when (row.step) {
    FinishSetupStep.AUTOFILL -> StepText(NuvoriIcons.Password, R.string.finish_setup_autofill_title,
        R.string.finish_setup_autofill_text, R.string.finish_setup_autofill_action)
    FinishSetupStep.PASSKEYS -> StepText(NuvoriIcons.Passkey, R.string.finish_setup_passkeys_title,
        R.string.finish_setup_passkeys_text, R.string.finish_setup_passkeys_action)
    FinishSetupStep.FINGERPRINT -> if (row.action == FinishSetupAction.ADD_FINGERPRINT)
        StepText(Icons.Outlined.Fingerprint, R.string.finish_setup_fingerprint_title,
            R.string.finish_setup_fingerprint_enroll_text, R.string.finish_setup_fingerprint_enroll_action)
        else StepText(Icons.Outlined.Fingerprint, R.string.finish_setup_fingerprint_title,
            R.string.finish_setup_fingerprint_text, R.string.finish_setup_fingerprint_action)
    FinishSetupStep.QUICK_COPY_TILE -> StepText(NuvoriIcons.Copy, R.string.finish_setup_tile_title, R.string.finish_setup_tile_text,
        if (row.action == FinishSetupAction.ADD_TILE) R.string.finish_setup_tile_action else R.string.finish_setup_tile_steps_action)
    FinishSetupStep.BACKUP -> StepText(NuvoriIcons.Cloud, R.string.finish_setup_backup_title,
        R.string.sc_finish_backup_text, R.string.finish_setup_backup_action)
}

/** One step: what it is, whether it's done, and its one action while it isn't. */
@Composable
private fun FinishSetupStepRow(row: FinishSetupRow, onAction: () -> Unit) {
    val text = stepText(row)
    val state = stringResource(if (row.done) R.string.finish_setup_state_done else R.string.finish_setup_state_todo)
    val success = statusColors(StatusKind.SUCCESS).accent
    val actionLabel = stringResource(text.action)
    // A step still to do is one tappable row with a chevron; its action ("Choose Nuvori", "Add tile") is the click label.
    val tap = if (row.done) Modifier
        else Modifier.tappable(onClickLabel = actionLabel, pressedScale = .99f, onClick = onAction).semantics { stateDescription = state }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).then(tap).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(if (row.done) NuvoriIcons.Success else text.icon, contentDescription = null, modifier = Modifier.size(22.dp),
            tint = if (row.done) success else MaterialTheme.colorScheme.onSurfaceVariant)
        // A done step already says "Done" in its text.
        // A row to do merges into its click target above; a done row reads as one line here.
        Column(if (row.done) Modifier.weight(1f).semantics(mergeDescendants = true) {} else Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(text.title), style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (row.done) FontWeight.Normal else FontWeight.SemiBold)
            Text(if (row.done) state else stringResource(text.text), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!row.done) Icon(NuvoriIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp))
    }
}

/** Fingerprint unlock starts after the master password, as it does after a password unlock. */
@Composable
private fun FingerprintPasswordDialog(viewModel: VaultViewModel, onClose: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    val checking by viewModel.checkingPassword.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val submit = {
        if (password.isNotEmpty() && !checking) {
            val typed = password.toCharArray()
            password = ""
            error = null
            scope.launch {
                // On a match the fingerprint prompt follows (PrivateVaultApp), and this dialog closes.
                val matched = try { viewModel.turnOnFingerprintUnlock(typed) }
                    catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { error = R.string.finish_setup_fingerprint_dialog_failed; return@launch }
                if (matched) onClose() else { error = R.string.finish_setup_fingerprint_dialog_wrong }
            }
        }
    }
    AlertDialog(onDismissRequest = { if (!checking) onClose() },
        title = { Text(stringResource(R.string.finish_setup_fingerprint_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.finish_setup_fingerprint_dialog_text))
                SecretField(stringResource(R.string.finish_setup_fingerprint_dialog_password), password,
                    error = error?.let { stringResource(it) }, onDone = submit) { password = it; error = null }
            }
        },
        confirmButton = {
            Button(onClick = submit, enabled = password.isNotEmpty() && !checking) {
                Text(stringResource(if (checking) R.string.finish_setup_fingerprint_dialog_checking else R.string.finish_setup_fingerprint_dialog_continue))
            }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !checking) { Text(stringResource(R.string.finish_setup_cancel)) } })
}
