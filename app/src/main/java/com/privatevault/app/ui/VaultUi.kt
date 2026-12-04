@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.privatevault.app

import androidx.compose.ui.res.stringResource
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.FilledTonalButton
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.controls.TextButton
import com.privatevault.app.security.decodePhoto
import com.privatevault.app.security.PasswordColumnMapping
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRailItem
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.ContactPage
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import com.privatevault.app.search.SearchKind
import androidx.compose.material3.Switch
import androidx.compose.material.icons.outlined.AppShortcut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Watch
import com.privatevault.app.nfc.cardNetwork
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.data.EntryType
import com.privatevault.app.notes.LinkConfirmDialog
import com.privatevault.app.notes.RichNoteFallbackNotice
import com.privatevault.app.notes.RichNoteSource
import com.privatevault.app.notes.RichNoteToolbar
import com.privatevault.app.notes.RichNoteTooLargeException
import com.privatevault.app.notes.RichNotes
import com.privatevault.app.notes.rememberRichNotePalette
import com.privatevault.app.notes.richNoteEditorItems
import com.privatevault.app.notes.richNoteViewItems
import com.privatevault.app.notes.toggleCheck
import com.privatevault.app.data.CardKind
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.data.VaultPhoto
import com.privatevault.app.autofill.AutofillProfile
import com.privatevault.app.autofill.autofillProfile
import com.privatevault.app.security.PasswordCrypto
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.Calendar
import java.util.Locale

@Composable
private fun DeleteButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, label: String = "Delete") {
    Button(onClick = onClick, modifier = modifier, enabled = enabled,
        // The theme's danger colour, the same one the Settings delete actions use.
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) {
        Text(label)
    }
}

internal enum class VaultTab(val label: String, val type: EntryType?) {
    HOME("Home", null),
    CARDS("Cards", EntryType.CARD),
    QUESTIONS("Questions", EntryType.QUESTION),
    NOTES("Notes", EntryType.NOTE),
    PASSWORDS("Passwords", EntryType.PASSWORD),
    AUTHENTICATOR("Codes", EntryType.AUTHENTICATOR),
    MORE("More", null),
    AUTOFILL("Autofill details", EntryType.AUTOFILL)
}

/** Shared Lucide icon for each destination; the same glyphs as the Windows sidebar. */
internal val VaultTab.icon: androidx.compose.ui.graphics.vector.ImageVector get() = when (this) {
    VaultTab.HOME -> NuvoriIcons.Home
    VaultTab.MORE -> NuvoriIcons.More
    else -> type!!.icon
}

/** Destinations reached through More keep More selected in the bottom bar. */
private val VaultTab.navigationOwner: VaultTab get() = when (this) {
    VaultTab.QUESTIONS, VaultTab.NOTES, VaultTab.AUTOFILL -> VaultTab.MORE
    else -> this
}



@Composable
fun PrivateVaultApp(
    viewModel: VaultViewModel,
    biometricAvailable: Boolean,
    onBiometricUnlock: () -> Unit,
    onEnableDailyBiometric: () -> Unit,
    onBiometricAction: (() -> Unit) -> Unit,
    onCopySecret: (String, String) -> Unit,
    openSyncSettings: Boolean = false,
    onSyncSettingsOpened: () -> Unit = {},
) {
    val status by viewModel.status.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val requestDailyBiometric by viewModel.requestDailyBiometric.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var showPrivacy by remember { mutableStateOf(false) }
    var showSetup by rememberSaveable { mutableStateOf(false) }
    var firstRunChoice by rememberSaveable { mutableStateOf(FirstRunChoice.NEW) }
    // Back from the next screen returns to "My old phone is gone" when the person came from there.
    var fromPhoneGone by rememberSaveable { mutableStateOf(false) }
    val setupBack: () -> Unit = { if (fromPhoneGone) { firstRunChoice = FirstRunChoice.LOST_PHONE; fromPhoneGone = false } else showSetup = false }
    LaunchedEffect(notice) {
        notice?.let { shown ->
            // Errors stay until dismissed, warnings and long explanations stay longer; confirmations dismiss themselves.
            val result = snackbar.showSnackbar(shown.visuals())
            viewModel.clearNotice(shown)
            if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) shown.onAction?.invoke()
        }
    }
    // Acknowledge unlocking, unless something more important is already being said.
    var wasUnlocked by remember { mutableStateOf(status is VaultStatus.Unlocked) }
    LaunchedEffect(status) {
        val unlocked = status is VaultStatus.Unlocked
        if (unlocked && !wasUnlocked && viewModel.notice.value == null) viewModel.notify("Vault unlocked", StatusKind.SUCCESS)
        wasUnlocked = unlocked
    }
    LaunchedEffect(requestDailyBiometric) {
        if (requestDailyBiometric) onEnableDailyBiometric()
    }
    val lightMode by viewModel.lightMode.collectAsStateWithLifecycle()
    UpdateCheckEffects(viewModel)
    val updateReminder = rememberUpdateReminder(viewModel, status, taskWaiting = firstRunChoice != FirstRunChoice.NEW || openSyncSettings)
    NuvoriTheme(dark = !lightMode) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize().pointerInput(status) {
                awaitPointerEventScope { while (true) { awaitPointerEvent(); viewModel.touchFromUser() } }
            }) {
                when (val state = status) {
                        VaultStatus.NeedsSetup -> when {
                            !showSetup -> WelcomeScreen({ firstRunChoice = it; fromPhoneGone = false; showSetup = true }, { showPrivacy = true })
                            firstRunChoice == FirstRunChoice.LOST_PHONE -> PhoneGoneScreen({ firstRunChoice = it; fromPhoneGone = true },
                                { showSetup = false })
                            firstRunChoice == FirstRunChoice.JOIN -> JoinSetupScreen(viewModel, setupBack)
                            else -> SetupScreen(viewModel, firstRunChoice, setupBack)
                        }
                        is VaultStatus.Locked -> RecoveryKitLockGate(viewModel) {
                            UnlockScreen(
                                viewModel, state,
                                biometricAvailable && state.canUseBiometric,
                                onBiometricUnlock
                            )
                        }
                        VaultStatus.Unlocked -> PasskeyLoginsProvider(viewModel) {
                            // A new version on Google Play: once per version, after unlock and before Home.
                            if (updateReminder.code != 0L) UpdateReminderScreen(viewModel, updateReminder)
                            else VaultHome(viewModel, onCopySecret, onBiometricAction,
                                firstRunChoice, { firstRunChoice = FirstRunChoice.NEW },
                                openSyncSettings, onSyncSettingsOpened)
                        }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()
                    // Above the bottom bar when unlocked, and above the "Privacy policy" button on the lock screen.
                    .padding(bottom = when {
                        status !is VaultStatus.Unlocked -> 48.dp
                        // Wide windows use the side rail, so there is no bottom bar to clear.
                        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840 -> 16.dp
                        // Clears the 80dp bottom bar and its divider, and the round search button above it when it shows.
                        else -> if (SearchShortcut.buttonShown) 160.dp else 88.dp
                    })) { data ->
                    NoticeSnackbar(data)
                }
                if (status is VaultStatus.Locked || status is VaultStatus.NeedsSetup && showSetup)
                    TextButton(onClick = { showPrivacy = true }, modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding()) { Text(stringResource(R.string.privacy_policy)) }
                if (showPrivacy) PrivacyPolicyDialog { showPrivacy = false }
            }
        }
    }
}

@Composable
private fun SetupScreen(viewModel: VaultViewModel, firstRunChoice: FirstRunChoice, onBack: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var enableNfc by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf("") }
    val strength = rememberMasterPasswordCheck(password, remember { viewModel.masterPasswordContext() })
    val valid = password.length >= PasswordCrypto.MIN_PASSWORD_LENGTH && password == confirm && strength.acceptable
    val checking by viewModel.checkingPassword.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    val description = when (firstRunChoice) {
        FirstRunChoice.NEW, FirstRunChoice.LOST_PHONE -> "Your master password cannot be recovered. To pair this empty device with an existing vault, use that vault's master password."
        FirstRunChoice.JOIN -> "Use the same master password as your other phone or tablet. Next, you'll scan a QR code on that device to copy your vault here. If the passwords differ, you can change this one on the pairing screen."
        FirstRunChoice.RESTORE -> "Create a password for this phone. You will enter the backup's original password next."
        FirstRunChoice.BROWSER_IMPORT -> "Create your encrypted vault first. Then choose a password export from your browser or password manager."
        FirstRunChoice.FROM_PC -> stringResource(R.string.phone_gone_setup_pc)
    }
    CenteredAuthCard(stringResource(R.string.create_your_private_vault), description, onBack = onBack) {
        val create = { if (valid && !checking) { viewModel.setup(password.toCharArray(), enableNfc); password = ""; confirm = "" } }
        SecretField(stringResource(R.string.master_password), password, supporting = strength.hint) { password = it }
        SecretField(stringResource(R.string.confirm_password), confirm,
            error = if (confirm.isNotEmpty() && confirm != password) "Passwords don't match." else null, onDone = create) { confirm = it }
        Text(stringResource(R.string.master_password_check_rule, PasswordCrypto.MIN_PASSWORD_LENGTH), style = MaterialTheme.typography.bodySmall)
        NfcPreference(enableNfc, viewModel.nfcSupported) { enableNfc = it }
        Button(onClick = create, enabled = valid && !checking, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            if (checking) PasswordCheckProgress(stringResource(R.string.creating_vault))
            else Text(if (firstRunChoice == FirstRunChoice.JOIN || firstRunChoice == FirstRunChoice.FROM_PC) "Create and continue" else "Create vault")
        }
    }
}

@Composable
internal fun UnlockScreen(viewModel: VaultViewModel, state: VaultStatus.Locked, canUseBiometric: Boolean, biometric: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var usePassword by remember(canUseBiometric) { mutableStateOf(!canUseBiometric) }
    val checking by viewModel.checkingPassword.collectAsStateWithLifecycle()
    LaunchedEffect(canUseBiometric) { if (canUseBiometric) biometric() }
    val reason = when (state.reason) {
        LockReason.STARTUP -> if (state.canUseBiometric) "Use fingerprint or face, or enter the master password." else "Enter the master password to unlock."
        LockReason.INACTIVITY -> "The vault locked after inactivity. ${if (canUseBiometric) "Use fingerprint or face to continue." else "Enter the master password."}"
        LockReason.SCREEN_OFF -> "The vault locked when the screen turned off. ${if (canUseBiometric) "Use fingerprint or face to continue." else "Enter the master password."}"
        LockReason.BACKGROUND -> "The vault locked when you left the app. ${if (canUseBiometric) "Use fingerprint or face to continue." else "Enter the master password."}"
        LockReason.MANUAL -> "The vault locked. ${if (canUseBiometric) "Use fingerprint or face to continue." else "Enter the master password."}"
        LockReason.RESTORED -> "The backup was restored. Unlock with your current master password, not the backup's."
    }
    CenteredAuthCard(stringResource(R.string.unlock_vault), reason) {
        if (canUseBiometric) {
            OutlinedButton(onClick = { password = ""; biometric() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(stringResource(R.string.use_fingerprint_or_face))
            }
        }
        if (usePassword) {
            val unlock = { if (password.isNotEmpty() && !checking) { viewModel.unlock(password.toCharArray()); password = "" } }
            SecretField(stringResource(R.string.master_password), password, onDone = unlock) { password = it }
            Button(onClick = unlock, enabled = password.isNotEmpty() && !checking, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                if (checking) PasswordCheckProgress(stringResource(R.string.unlocking)) else Text(stringResource(R.string.unlock))
            }
            ForgotPasswordLink(canUseBiometric, onUseRecoveryKit = rememberRecoveryKitUnlock(viewModel)) {
                viewModel.requestForgotPasswordAfterUnlock(); password = ""; biometric()
            }
        } else {
            Text(stringResource(R.string.if_the_prompt_doesn_t_appear_tap_use_fin), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .72f))
            OutlinedButton(onClick = { usePassword = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(stringResource(R.string.use_master_password)) }
        }
    }
}

/**
 * The restore review: what the backup holds, then what the restore does to this device's sync group.
 * A managing device can move its role first, so the group keeps a manager.
 */
@Composable
internal fun RestoreReviewDialog(summary: String, impact: com.privatevault.app.backup.RestoreSyncImpact, canMoveRole: Boolean,
    onReplace: () -> Unit, onMoveRole: () -> Unit, onExportFirst: () -> Unit, onCancel: () -> Unit) {
    val manager = impact.role == com.privatevault.app.backup.RestoreGroupRole.MANAGER
    AlertDialog(modifier = wideDialogModifier, properties = wideDialogProperties, onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.replace_this_vault_with_the_backup)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(summary)
            // The sync warning sits right under the summary so it is on screen without scrolling.
            if (impact.role != com.privatevault.app.backup.RestoreGroupRole.NONE) StatusBanner(kind = StatusKind.WARNING,
                message = if (manager) "This device will leave its sync group without a managing device." else "This device will leave its sync group.")
            if (manager && canMoveRole) OutlinedButton(onClick = onMoveRole, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.move_managing_role_first))
            }
            Text(stringResource(R.string.everything_in_this_vault_now_is_replaced))
            // The restore re-encrypts the backup under this vault's key; the master password does not change.
            Text(stringResource(R.string.afterward_unlock_with_your_current_maste))
            OutlinedButton(onClick = onExportFirst, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.export_a_backup_first))
            }
        } },
        confirmButton = { Button(onClick = onReplace) { Text(if (manager) "Restore anyway" else "Replace vault") } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } })
}

/** Button content while Argon2id checks the master password (about one second). */
@Composable
internal fun PasswordCheckProgress(label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current)
        Text(label)
    }
}

@Composable
internal fun CenteredAuthCard(title: String, subtitle: String, onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    // The bottom padding keeps the card clear of the "Privacy policy" button drawn at the bottom of the screen.
    Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
        .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 56.dp), contentAlignment = Alignment.Center) {
        Card(Modifier.widthIn(max = 460.dp).fillMaxWidth(), shape = NuvoriShapes.Dialog, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (onBack != null) BackIcon(onBack)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    NuvoriLogo(Modifier.size(44.dp))
                    Column {
                        Text(stringResource(R.string.nuvori), color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.yours_by_design), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .7f))
                    }
                }
                Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
                Text(subtitle, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .7f))
                content()
            }
        }
    }
}

@Composable
internal fun VaultHome(viewModel: VaultViewModel, onCopySecret: (String, String) -> Unit,
    onBiometricAction: (() -> Unit) -> Unit, firstRunChoice: FirstRunChoice,
    onFirstRunChoiceHandled: () -> Unit, openSyncSettings: Boolean = false,
    onSyncSettingsOpened: () -> Unit = {}) {
    val restoreSummary by viewModel.restoreSummary.collectAsStateWithLifecycle()
    val importPreview by viewModel.importPreview.collectAsStateWithLifecycle()
    val importMapping by viewModel.importMapping.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val passkeys by viewModel.passkeys.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    // Search everything (search design A): open or not, what's typed, the chosen type chip, the screen it was opened
    // from (its group comes first) and whether the field sits at the top (Ctrl+K on a wide layout).
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf("") }
    var searchType by rememberSaveable { mutableStateOf<SearchKind?>(null) }
    var searchFrom by rememberSaveable { mutableStateOf<SearchKind?>(null) }
    var searchAtTop by rememberSaveable { mutableStateOf(false) }
    val searchButtonFocus = remember { FocusRequester() }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    // In the view model, with what the editor holds, so a rebuilt screen reopens the editor as it was.
    var editing by viewModel.editorDrafts.editing
    var addType by viewModel.editorDrafts.adding
    var pendingNavigation by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showGroups by remember { mutableStateOf(false) }
    var initialImportChoice by remember { mutableStateOf(firstRunChoice.takeIf { it != FirstRunChoice.NEW }) }
    var showSettings by remember { mutableStateOf(initialImportChoice != null) }
    var settingsPage by remember { mutableStateOf<String?>(null) }
    var settingsOpenToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(firstRunChoice) { if (firstRunChoice != FirstRunChoice.NEW) onFirstRunChoiceHandled() }
    var showQuickAdd by remember { mutableStateOf(false) }
    var selectedFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    var showFolderEditor by remember { mutableStateOf(false) }
    var folderName by remember { mutableStateOf("") }
    var folderToEdit by remember { mutableStateOf<VaultGroup?>(null) }
    var folderToDelete by remember { mutableStateOf<VaultGroup?>(null) }
    val listSorts = rememberListSorts()
    val searchQuery = search.trim()
    val tab = VaultTab.entries[tabIndex]
    val categoryFolders = if (tab == VaultTab.CARDS) emptyList() else groups.filter { it.folderType == tab.type }
    val selectedFolder = categoryFolders.firstOrNull { it.id == selectedFolderId }
    val screenTitle = when (tab) {
        VaultTab.HOME -> "Home"
        VaultTab.CARDS -> "Cards"
        VaultTab.QUESTIONS -> "Security questions"
        VaultTab.PASSWORDS -> "Passwords"
        VaultTab.NOTES -> "Notes"
        VaultTab.AUTHENTICATOR -> "Codes"
        VaultTab.MORE -> "More"
        VaultTab.AUTOFILL -> "Autofill details"
    }
    val selected = entries.firstOrNull { it.entry.id == selectedId }
    val editorOpen = addType != null || editing != null
    // Scroll positions live here, one per destination, so switching tabs or opening an item and coming back
    // returns to the same place. Expanded state inside each tab survives through the saveable state holder.
    val listStates = rememberTabListStates()
    val cardScroll = rememberSaveable(saver = androidx.compose.foundation.ScrollState.Saver) { androidx.compose.foundation.ScrollState(0) }
    val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val reduceMotion = rememberReduceMotion()
    val slide = slideDistancePx()
    val homeSync = rememberHomeSync(viewModel)
    val membershipNotice = rememberMembershipNotice(viewModel)
    var showScanImport by remember { mutableStateOf(false) }
    val appContext = LocalContext.current
    SyncAcknowledgementEffect(viewModel)
    MembershipNoticesEffect(viewModel)
    MasterPasswordSwitchPrompt(viewModel)
    ForgotMasterPasswordHost(viewModel)
    RecoveryKitOffers(viewModel)
    val navigate: (() -> Unit) -> Unit = { action ->
        if (editorOpen) pendingNavigation = action else action()
    }
    val openSettings: (String?) -> Unit = { page -> navigate {
        settingsPage = page; settingsOpenToken++; showSettings = true
    } }
    BackupHealthEffects { openSettings("Backup and import") }
    WeakMasterPasswordPrompt(viewModel) { openSettings("Security") }
    val pendingPick by viewModel.pendingPick.collectAsStateWithLifecycle()
    LaunchedEffect(pendingPick) {
        // A file chosen while the vault locked: its page continues the action (see SettingsDialog).
        val page = pendingPick?.let { PickerResults.settingsPage(it.action) } ?: return@LaunchedEffect
        if (!showSettings) openSettings(page)
    }
    LaunchedEffect(openSyncSettings) {
        if (openSyncSettings) {
            navigate {
                settingsPage = "Android devices"
                settingsOpenToken++
                showSettings = true
            }
            onSyncSettingsOpened()
        }
    }
    val selectEntry: (String) -> Unit = { id -> navigate { selectedId = id; viewModel.markOpened(id) } }
    val selectTab: (Int) -> Unit = { index -> navigate {
        val target = VaultTab.entries[index]
        if (target == tab && selectedId == null) {
            // Tapping the current destination again goes back to its top.
            when {
                search.isNotEmpty() -> search = ""
                selectedFolderId != null -> selectedFolderId = null
                else -> scope.launch {
                    listStates.getValue(tab).animateScrollToItem(0)
                    if (tab == VaultTab.CARDS) cardScroll.animateScrollTo(0)
                }
            }
        } else {
            tabIndex = index; selectedId = null; selectedFolderId = null; search = ""
        }
    } }
    val lockVault: () -> Unit = {
        viewModel.notify("Vault locked", StatusKind.NEUTRAL)
        viewModel.lock(LockReason.MANUAL)
    }
    val syncNow: () -> Unit = {
        if (homeSync.pairedDevices == 0) {
            viewModel.notify("Pair a phone or PC to sync.", StatusKind.INFO)
            openSettings("Android devices")
        } else { SyncRequests.request(); viewModel.syncDevicesNow() }
    }
    BackHandler(enabled = !showSettings && !showGroups && !editorOpen &&
        (selectedId != null || search.isNotEmpty() || tab != VaultTab.HOME)) {
        if (selectedId != null) selectedId = null
        else if (search.isNotEmpty()) search = ""
        else selectTab(VaultTab.HOME.ordinal)
    }
    val editorContent: @Composable () -> Unit = {
        if (editorOpen) key(addType, editing?.id) {
            val editorType = addType ?: editing!!.type
            val editorGroups = entries.firstOrNull { it.entry.id == editing?.id }?.groups?.map { it.id }?.toSet()
                ?: setOfNotNull(selectedFolder?.id)
            val dismiss = { navigate {} }
            val save: (VaultEntry, Set<String>, List<DraftPhoto>) -> Unit = { entry, ids, photos ->
                viewModel.saveEntryWithPhotos(entry, ids, photos)
                selectedId = entry.id
                editing = null; addType = null
            }
            if (editorType == EntryType.AUTHENTICATOR)
                AuthenticatorEditor(editing, groups.filter { it.folderType == null }, editorGroups, viewModel, dismiss, save)
            else if (editorType == EntryType.CARD) CardEditor(editing, groups, editorGroups, viewModel, dismiss, save)
            else EntryEditor(editing, editorType, groups, editorGroups, viewModel, dismiss, save)
        }
    }
    // Keep the draft when resizing moves the editor between the pane and the full screen.
    val movableEditor = remember { movableContentOf<@Composable () -> Unit> { content -> content() } }
    val openCategory: (EntryType) -> Unit = { type -> navigate {
        tabIndex = VaultTab.entries.first { it.type == type }.ordinal
        selectedId = null
        selectedFolderId = null
    } }
    val signInMethods by viewModel.signInMethods.collectAsStateWithLifecycle()
    val homeContent: @Composable (Modifier) -> Unit = { modifier ->
        AnimatedContent(searchQuery.isBlank(), modifier, label = "home search",
            transitionSpec = { NuvoriMotion.fadeThrough(this, reduceMotion) }) { browsing ->
            if (browsing) HomeScreen(entries, selectEntry, openCategory, Modifier.fillMaxSize(),
                passkeyCount = passkeys.size, openPasskeys = { openSettings("Passkeys") },
                groupCount = groups.count { it.folderType == null }, openGroups = { showGroups = true },
                signInCount = signInMethods.size, openSignIns = { openSettings("Sign-ins") },
                sync = homeSync, membershipNotice = membershipNotice,
                dismissMembershipNotice = { membershipNotice?.let { dismissMembershipNotice(viewModel, it, appContext) } }, listState = listStates.getValue(VaultTab.HOME),
                openDevices = { openSettings("Android devices") },
                onAdd = { navigate { showQuickAdd = true } }, onSyncNow = syncNow, onScanImport = { showScanImport = true },
                switchBanner = { MasterPasswordSwitchBanner(viewModel); HomeSetupNotices(viewModel, entries.size, openSettings) })
            else {
                val searchIndex = remember(entries) { VaultSearchIndex(entries) }
                val results = remember(searchIndex, searchQuery) { searchVault(searchIndex, searchQuery) }
                GlobalSearchResults(results, groups.filter { it.folderType != null && folderMatches(it, searchQuery) }, searchQuery,
                    { folder -> navigate { tabIndex = VaultTab.entries.first { it.type == folder.folderType }.ordinal; selectedFolderId = folder.id; search = "" } },
                    selectEntry, Modifier.fillMaxSize())
            }
        }
    }
    var showPasswordHealth by rememberSaveable { mutableStateOf(false) }
    // Each open starts empty, with "Recently opened" and "Go to"; a second Ctrl+K only moves the field.
    val openSearch: (Boolean) -> Unit = { atTop ->
        if (!searchOpen) { searchText = ""; searchType = null }
        searchFrom = tab.searchKind
        searchAtTop = atTop
        searchOpen = true
    }
    // Back, Escape or the back arrow: focus returns to the search button once it shows again.
    var focusSearchButton by remember { mutableStateOf(false) }
    val closeSearch: () -> Unit = { searchOpen = false; focusSearchButton = true }
    // One navigate {} per target: a nested one would ask about an open draft twice.
    val openSearchTarget: (SearchTarget) -> Unit = { target ->
        searchOpen = false
        when (target) {
            is SearchTarget.Item -> navigate {
                val itemTab = VaultTab.entries.first { it.type == target.type }.ordinal
                if (itemTab != tabIndex) { tabIndex = itemTab; selectedFolderId = null; search = "" }
                selectedId = target.id
                viewModel.markOpened(target.id)
            }
            is SearchTarget.Folder -> navigate {
                tabIndex = VaultTab.entries.first { it.type == target.type }.ordinal
                selectedId = null; selectedFolderId = target.id; search = ""
            }
            is SearchTarget.Passkey, is SearchTarget.SignIn, is SearchTarget.Help -> navigate {
                SearchReveal.target = target
                settingsPage = when (target) {
                    is SearchTarget.Passkey -> "Passkeys"
                    is SearchTarget.SignIn -> "Sign-ins"
                    else -> "Help"
                }
                settingsOpenToken++; showSettings = true
            }
            is SearchTarget.Page ->
                if (target.page == PASSWORD_HEALTH_PAGE) navigate { selectedId = null; showPasswordHealth = true }
                else openSettings(target.page)
        }
    }
    val searchGoTo: (SearchGoTo) -> Unit = { place ->
        searchOpen = false
        when (place) {
            SearchGoTo.CARDS -> selectTab(VaultTab.CARDS.ordinal)
            SearchGoTo.CODES -> selectTab(VaultTab.AUTHENTICATOR.ordinal)
            SearchGoTo.NOTES -> selectTab(VaultTab.NOTES.ordinal)
            SearchGoTo.SIGN_INS -> openSettings("Sign-ins")
            SearchGoTo.PASSKEYS -> openSettings("Passkeys")
            SearchGoTo.SETTINGS -> openSettings(null)
        }
    }
    // The index is built only while search is open, from what the vault already holds in memory.
    val searchPanel: @Composable (Boolean, Modifier) -> Unit = { atTop, modifier ->
        val resources = LocalContext.current.resources
        val configuration = androidx.compose.ui.platform.LocalConfiguration.current
        val index = remember(entries, groups, passkeys, signInMethods, configuration) {
            buildSearchIndex(resources, entries, groups, passkeys, signInMethods, helpSearchAnswers(resources))
        }
        SearchEverythingPanel(index, searchText, { searchText = it }, searchType, { searchType = it }, searchFrom, atTop,
            onOpen = openSearchTarget, onGoTo = searchGoTo, onClose = closeSearch, modifier = modifier)
    }
    // Leaving Settings, however it closes, drops a passkey, site or answer search was about to show there.
    LaunchedEffect(showSettings) { if (!showSettings) SearchReveal.target = null }
    // A locked vault forgets it too, and the keys stop opening search.
    DisposableEffect(Unit) {
        onDispose {
            SearchReveal.target = null
            SearchShortcut.available = false
            SearchShortcut.buttonShown = false
        }
    }
    val tabContent: @Composable (VaultTab) -> Unit = { shownTab ->
        when (shownTab) {
            VaultTab.HOME -> homeContent(Modifier.fillMaxSize())
            VaultTab.CARDS -> CardsWallet(
                remember(entries) { entries.filter { it.entry.type == EntryType.CARD }.sortedBy { it.entry.sortOrder } },
                listStates.getValue(VaultTab.CARDS), selectedId, selectEntry, onCopySecret, onBiometricAction,
                { navigate { addType = EntryType.CARD } }, Modifier.fillMaxSize()
            )
            VaultTab.MORE -> MoreScreen(groups.count { it.folderType == null }, entries, { showGroups = true },
                { selectTab(VaultTab.QUESTIONS.ordinal) }, { selectTab(VaultTab.NOTES.ordinal) },
                { selectTab(VaultTab.AUTOFILL.ordinal) }, { openSettings(null) },
                devices = { openSettings("Android devices") }, passkeys = { openSettings("Passkeys") },
                help = { openSettings("Help") }, lock = lockVault, passkeyCount = passkeys.size,
                listState = listStates.getValue(VaultTab.MORE),
                signIns = { openSettings("Sign-ins") }, signInCount = signInMethods.size,
                devicesSubtitle = devicesSubtitle(homeSync))
            else -> {
                // Each tab computes its own list (TypeListUi.kt) so an outgoing tab never shows the incoming tab's items.
                val tabFolders = if (shownTab == VaultTab.CARDS) emptyList() else groups.filter { it.folderType == shownTab.type }
                val tabFolder = if (shownTab == tab) selectedFolder else null
                TypeCollection(shownTab, entries, tabFolders, tabFolder,
                    if (shownTab == VaultTab.CARDS || shownTab != tab) "" else searchQuery, listSorts,
                    { id -> navigate { selectedFolderId = id; selectedId = null } },
                    { folderToEdit = it; folderName = it?.name.orEmpty(); showFolderEditor = true },
                    { folderToDelete = it }, selectedId, selectEntry, onCopySecret, onBiometricAction, Modifier.fillMaxSize(),
                    listState = listStates.getValue(shownTab), cardScroll = cardScroll,
                    onAdd = { navigate { addType = shownTab.type } },
                    onPasswordHealth = { navigate { selectedId = null; showPasswordHealth = true } })
            }
        }
    }
    val collectionContent: @Composable (Modifier) -> Unit = { modifier ->
        AnimatedContent(tab, modifier, label = "destination",
            transitionSpec = { NuvoriMotion.fadeThrough(this, reduceMotion) }) { shownTab ->
            tabStates.SaveableStateProvider(shownTab.name) {
                Box(Modifier.fillMaxSize()) { tabContent(shownTab) }
            }
        }
    }
    var lastSelected by remember { mutableStateOf<EntryWithDetails?>(null) }
    if (selected != null) lastSelected = selected
    var backProgress by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        val covered = !wide && (editorOpen || selected != null || searchOpen) || showPasswordHealth
        // The round search button shows on the narrow layout's screens; wide layouts have search in the rail.
        val searchButton = !wide && !covered && !showSettings && !showGroups
        SideEffect {
            SearchShortcut.available = (wide || !editorOpen && selected == null) && !showPasswordHealth && !showSettings && !showGroups
            SearchShortcut.buttonShown = searchButton
        }
        val openSearchNow by rememberUpdatedState(openSearch)
        // Ctrl+K and "/" (MainActivity): on a wide layout the field opens at the top, next to the keyboard's hands.
        LaunchedEffect(wide) { SearchShortcut.opens.collect { openSearchNow(wide) } }
        Scaffold(
            modifier = if (covered) Modifier.clearAndSetSemantics { } else Modifier,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = { if (!wide) NuvoriBottomBar(tab, selectTab) }
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                // While the search sheet is open, Search is the rail's one selected item and the others close it.
                if (wide) VaultRail(if (searchOpen) -1 else tabIndex, { searchOpen = false; selectTab(it) },
                    { searchOpen = false; openSettings(it) }, lockVault,
                    onSearch = { if (searchOpen) closeSearch() else openSearch(false) }, searching = searchOpen)
                Box(Modifier.weight(1f).fillMaxHeight().searchTraversalGroup()) {
                    CompositionLocalProvider(LocalSearchButtonRoom provides (if (wide) 0.dp else SEARCH_BUTTON_ROOM)) {
                        Column(Modifier.fillMaxSize().then(if (searchOpen && wide) Modifier.clearAndSetSemantics { } else Modifier)) {
                            if (tab == VaultTab.HOME) HomeHeader(entries.size, search, { search = it }, lockVault, Modifier.titleRowOrder())
                            else VaultToolbar(
                                screenTitle, search, { search = it },
                                showSearch = tab != VaultTab.MORE && tab != VaultTab.CARDS,
                                addDescription = "Add ${tab.type?.label() ?: "entry"}",
                                onAdd = if (tab.type == null) null else {{ navigate { addType = tab.type!! } }},
                                onLock = lockVault,
                                modifier = Modifier.titleRowOrder()
                            )
                            if (wide && (tab != VaultTab.MORE || editorOpen)) {
                                Row(Modifier.fillMaxSize()) {
                                    collectionContent(Modifier.weight(.9f).fillMaxHeight().testTag("entryListPane"))
                                    VerticalDivider(Modifier.fillMaxHeight().width(1.dp), color = MaterialTheme.colorScheme.hairline)
                                    Box(Modifier.weight(1.1f).fillMaxHeight().testTag("entryDetailPane")) {
                                        if (editorOpen) movableEditor(editorContent)
                                        else AnimatedContent(selected?.entry?.id, Modifier.fillMaxSize(), label = "wide detail",
                                            transitionSpec = { NuvoriMotion.sharedAxis(this, true, slide, reduceMotion) }) { id ->
                                            val item = entries.firstOrNull { it.entry.id == id }
                                            if (item != null) EntryDetail(item, viewModel, onCopySecret, onBiometricAction,
                                                { editing = item.entry }, { selectedId = null }, Modifier.fillMaxSize(), widePane = true, openEntry = selectEntry)
                                            else EmptyDetail(Modifier.fillMaxSize())
                                        }
                                    }
                                }
                            } else collectionContent(Modifier.fillMaxSize())
                        }
                    }
                    if (searchButton) SearchEverythingButton({ openSearch(false) }, searchButtonFocus,
                        Modifier.align(Alignment.BottomEnd).padding(16.dp))
                    LaunchedEffect(focusSearchButton, searchButton) {
                        if (!focusSearchButton) return@LaunchedEffect
                        focusSearchButton = false
                        if (searchButton) runCatching { searchButtonFocus.requestFocus() }
                    }
                    SearchEverythingSheet(searchOpen && wide, onDismiss = closeSearch) {
                        searchPanel(searchAtTop, Modifier.fillMaxSize().imePadding())
                    }
                }
            }
        }
        SearchEverythingOverlay(searchOpen && !wide) { searchPanel(false, Modifier.fillMaxSize().safeDrawingPadding()) }
        // Password health opens over the list; a login opened from it slides in on top (in the pane when wide).
        PasswordHealthOverlay(showPasswordHealth, covered = !wide && (editorOpen || selected != null), viewModel,
            openLogin = { id -> selectEntry(id); if (wide) showPasswordHealth = false }, close = { showPasswordHealth = false })
        // Item details slide in over the list; the list underneath keeps its scroll position.
        androidx.compose.animation.AnimatedVisibility(!wide && selected != null && !editorOpen,
            enter = NuvoriMotion.enter(true, slide, reduceMotion), exit = NuvoriMotion.exit(false, slide, reduceMotion)) {
            androidx.activity.compose.PredictiveBackHandler(enabled = !wide && selected != null && !editorOpen) { progress ->
                try {
                    progress.collect { backProgress = it.progress }
                    selectedId = null
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    backProgress = 0f
                    throw cancelled
                }
            }
            LaunchedEffect(Unit) { backProgress = 0f }
            Surface(Modifier.fillMaxSize().graphicsLayer {
                val p = backProgress
                translationX = p * 48.dp.toPx()
                scaleX = 1f - p * .06f; scaleY = 1f - p * .06f
                if (p > 0f) { clip = true; shape = RoundedCornerShape(16.dp * p) }
            }, color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    lastSelected?.let { item ->
                        val current = entries.firstOrNull { it.entry.id == item.entry.id } ?: item
                        EntryDetail(current, viewModel, onCopySecret, onBiometricAction, { editing = current.entry }, { selectedId = null }, Modifier.fillMaxSize(), openEntry = selectEntry)
                    }
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(!wide && editorOpen,
            enter = NuvoriMotion.enter(true, slide, reduceMotion), exit = NuvoriMotion.exit(false, slide, reduceMotion)) {
            movableEditor(editorContent)
        }
    }
    pendingNavigation?.let { action ->
        AlertDialog(onDismissRequest = { pendingNavigation = null },
            title = { Text(stringResource(R.string.discard_this_draft)) },
            text = { Text(stringResource(R.string.your_unsaved_changes_will_be_lost)) },
            confirmButton = { TextButton(onClick = {
                editing = null; addType = null; pendingNavigation = null; action()
            }) { Text(stringResource(R.string.discard)) } },
            dismissButton = { TextButton(onClick = { pendingNavigation = null }) { Text(stringResource(R.string.keep_editing)) } })
    }
    EditorDraftPrompts(viewModel)
    androidx.compose.animation.AnimatedVisibility(showGroups,
        enter = NuvoriMotion.enter(true, slide, reduceMotion), exit = NuvoriMotion.exit(false, slide, reduceMotion)) {
        GroupManager(
            groups = groups.filter { it.folderType == null },
            entries = entries,
            viewModel = viewModel,
            copy = onCopySecret,
            authenticate = onBiometricAction,
            openEntry = { id -> showGroups = false; selectEntry(id) },
            close = { showGroups = false }
        )
    }
    androidx.compose.animation.AnimatedVisibility(showSettings,
        enter = NuvoriMotion.enter(true, slide, reduceMotion), exit = NuvoriMotion.exit(false, slide, reduceMotion)) {
        key(settingsOpenToken) {
            SettingsDialog(viewModel, initialImportChoice,
                copyPairingLink = { value -> onCopySecret("Pairing link", value) }, initialPage = settingsPage,
                openPasswordHealth = {
                    showSettings = false; initialImportChoice = null; settingsPage = null
                    selectedId = null; showPasswordHealth = true
                }) {
                showSettings = false; initialImportChoice = null; settingsPage = null
            }
        }
    }
    if (showScanImport) ScanImportSheet(onDismiss = { showScanImport = false },
        scanCode = { showScanImport = false; navigate { addType = EntryType.AUTHENTICATOR } },
        importCodes = { showScanImport = false; openSettings("Import authenticator codes") },
        importPasswords = { showScanImport = false; openSettings("Backup and import") },
        restoreBackup = { showScanImport = false; openSettings("Backup and import") })
    if (showFolderEditor && tab.type != null && tab.type != EntryType.CARD) AlertDialog(properties = wideDialogProperties,
        onDismissRequest = { showFolderEditor = false },
        title = { Text(if (folderToEdit == null) "New folder" else "Rename folder") },
        text = { OutlinedTextField(folderName, { folderName = it }, label = { Text(stringResource(R.string.folder_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { Button(enabled = folderName.isNotBlank(), onClick = {
            if (folderToEdit == null) viewModel.addFolder(folderName, tab.type!!)
            else viewModel.renameFolder(folderToEdit!!, folderName)
            showFolderEditor = false
        }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = { showFolderEditor = false }) { Text(stringResource(R.string.cancel)) } })
    folderToDelete?.let { folder -> AlertDialog(properties = wideDialogProperties,
        onDismissRequest = { folderToDelete = null },
        title = { Text(stringResource(R.string.delete_2, folder.name.toString())) },
        text = { Text(stringResource(R.string.the_entries_in_this_folder_will_remain_i)) },
        confirmButton = { DeleteButton(onClick = { viewModel.deleteGroup(folder); selectedFolderId = null; folderToDelete = null }, label = stringResource(R.string.delete_folder)) },
        dismissButton = { TextButton(onClick = { folderToDelete = null }) { Text(stringResource(R.string.cancel)) } }) }
    importPreview?.let { preview ->
        var importFilter by remember { mutableStateOf(PasswordImportFilter.ALL) }
        val visibleImportItems = preview.items.filter { importFilter.matches(it.status) }
        AlertDialog(properties = wideDialogProperties,
            onDismissRequest = viewModel::cancelPasswordImport,
            title = { Text(stringResource(R.string.review_imported_logins, preview.incomingRows.toString())) },
            text = { LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(buildList {
                        add("${preview.newCount} new")
                        add("${preview.alreadySavedCount} already saved")
                        add("${preview.conflictCount} password changes")
                        if (preview.ambiguousCount > 0) add("${preview.ambiguousCount} ambiguous")
                        if (preview.duplicateRows > 0) add("${preview.duplicateRows} repeated export rows consolidated")
                    }.joinToString(" · "))
                }
                importExtrasItems(preview.extras)
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        PasswordImportFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = importFilter == filter,
                                onClick = { importFilter = filter },
                                label = { Text(filter.label) }
                            )
                        }
                    }
                }
                if (preview.conflictCount > 0) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.changed_passwords_default_to_keeping_the), fontWeight = FontWeight.SemiBold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { viewModel.setAllPasswordImportDecisions(PasswordImportDecision.KEEP_SAVED) }) { Text(stringResource(R.string.keep_all_saved)) }
                                OutlinedButton(onClick = { viewModel.setAllPasswordImportDecisions(PasswordImportDecision.USE_IMPORTED) }) { Text(stringResource(R.string.use_all_imported)) }
                            }
                        }
                    }
                }
                if (preview.ambiguousCount > 0) item {
                    Text(stringResource(R.string.ambiguous_accounts_match_more_than_one_s), style = MaterialTheme.typography.bodySmall)
                }
                item { HorizontalDivider() }
                items(visibleImportItems, key = { it.rowId }) { item ->
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (item.status == PasswordImportStatus.NEW) Checkbox(
                                checked = item.selected,
                                onCheckedChange = { viewModel.setPasswordImportSelected(item.rowId, it) },
                                modifier = Modifier.semantics { contentDescription = "Import ${item.label}" }
                            )
                            Text(item.label, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(when (item.status) {
                                PasswordImportStatus.NEW -> "New"
                                PasswordImportStatus.ALREADY_SAVED -> "Already saved"
                                PasswordImportStatus.PASSWORD_DIFFERS -> "Password differs"
                                PasswordImportStatus.AMBIGUOUS -> "Multiple matches"
                            }, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        ImportedLoginExtras(item)
                        if (item.status == PasswordImportStatus.PASSWORD_DIFFERS) {
                            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(
                                    PasswordImportDecision.KEEP_SAVED to "Keep saved",
                                    PasswordImportDecision.USE_IMPORTED to "Use imported"
                                ).forEach { (decision, label) ->
                                    Row(Modifier.weight(1f).heightIn(min = 48.dp)
                                        .selectable(selected = item.decision == decision, role = Role.RadioButton,
                                            onClick = { viewModel.setPasswordImportDecision(item.rowId, decision) })
                                        .padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(selected = item.decision == decision, onClick = null)
                                        Text(label, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
                importedCardItems(preview.extras.cards, viewModel::setImportedCardSelected)
                item { Text(stringResource(R.string.the_export_file_contains_readable_passwo), style = MaterialTheme.typography.bodySmall) }
            } },
            confirmButton = { Button(
                enabled = preview.items.filter { it.status == PasswordImportStatus.PASSWORD_DIFFERS }.all { it.decision != null },
                onClick = viewModel::confirmPasswordImport) { Text(stringResource(R.string.continue_action)) } },
            dismissButton = { TextButton(onClick = viewModel::cancelPasswordImport) { Text(stringResource(R.string.cancel)) } })
    }
    importMapping?.let { request ->
        var title by remember(request) { mutableStateOf(request.suggested.title) }
        var website by remember(request) { mutableStateOf(request.suggested.website) }
        var username by remember(request) { mutableStateOf(request.suggested.username) }
        var password by remember(request) { mutableStateOf(request.suggested.password) }
        var notes by remember(request) { mutableStateOf(request.suggested.notes) }
        val selected = listOfNotNull(title, website, username, password, notes)
        val valid = website != null && username != null && password != null && selected.distinct().size == selected.size
        AlertDialog(
            properties = wideDialogProperties,
            onDismissRequest = viewModel::cancelPasswordImport,
            title = { Text(stringResource(R.string.match_password_columns)) },
            text = {
                Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.match_each_heading_samples_are_masked_an))
                    PasswordColumnPicker(stringResource(R.string.website), website, request.columns, required = true) { website = it }
                    PasswordColumnPicker(stringResource(R.string.username), username, request.columns, required = true) { username = it }
                    PasswordColumnPicker(stringResource(R.string.password), password, request.columns, required = true) { password = it }
                    PasswordColumnPicker(stringResource(R.string.title), title, request.columns, required = false) { title = it }
                    PasswordColumnPicker(stringResource(R.string.notes), notes, request.columns, required = false) { notes = it }
                    if (!valid) Text(stringResource(R.string.choose_three_different_required_columns), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(enabled = valid, onClick = {
                    viewModel.retryPasswordImport(PasswordColumnMapping(title, website, username, password, notes))
                }) { Text(stringResource(R.string.review_import)) }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelPasswordImport) { Text(stringResource(R.string.cancel)) } }
        )
    }
    restoreSummary?.let { summary ->
        val restoreImpact by viewModel.restoreSyncImpact.collectAsStateWithLifecycle()
        val canMoveRole by viewModel.restoreCanMoveRole.collectAsStateWithLifecycle()
        RestoreReviewDialog(summary, restoreImpact, canMoveRole, onReplace = viewModel::confirmRestore,
            onMoveRole = { viewModel.cancelRestore(); openSettings("Android devices") },
            onExportFirst = { viewModel.cancelRestore(); openSettings("Backup and import") }, onCancel = viewModel::cancelRestore)
    }
    if (showQuickAdd) AddTypeSheet(onDismiss = { showQuickAdd = false }) { type ->
        showQuickAdd = false
        navigate { addType = type }
    }
}

/** Items for one destination: filtered by type and search, sorted as chosen. Cards keep their wallet order. */
internal fun entriesForTab(entries: List<EntryWithDetails>, tab: VaultTab, searchQuery: String, sortBy: String): List<EntryWithDetails> =
    entries
        .filter { item -> tab.type == null || item.entry.type == tab.type }
        .filter { item -> tab == VaultTab.CARDS || searchQuery.isBlank() || searchableText(item).contains(searchQuery, true) }
        .let { list -> if (tab == VaultTab.CARDS) list.sortedBy { it.entry.sortOrder } else when (sortBy) {
            "Name" -> list.sortedBy { it.entry.title.lowercase(Locale.ROOT) }
            "Oldest" -> list.sortedBy { it.entry.createdAt }
            else -> list.sortedByDescending { it.entry.updatedAt }
        } }

/** One saved scroll position per destination. Called in a fixed order, so it is safe to use in composition. */
@Composable
private fun rememberTabListStates(): Map<VaultTab, androidx.compose.foundation.lazy.LazyListState> =
    VaultTab.entries.associateWith { tab ->
        key(tab) { rememberSaveable(saver = androidx.compose.foundation.lazy.LazyListState.Saver) { androidx.compose.foundation.lazy.LazyListState() } }
    }

@Composable
private fun VaultToolbar(title: String, search: String, onSearch: (String) -> Unit, showSearch: Boolean,
    addDescription: String, onAdd: (() -> Unit)?, onLock: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (onAdd != null) FilledTonalButton(onClick = onAdd, shape = NuvoriShapes.Control,
                contentPadding = PaddingValues(start = 12.dp, end = 16.dp),
                modifier = Modifier.heightIn(min = 40.dp).semantics { contentDescription = addDescription }) {
                Icon(NuvoriIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.add))
            }
            IconButton(onClick = onLock, modifier = Modifier.size(48.dp)) {
                Icon(NuvoriIcons.Lock, contentDescription = stringResource(R.string.lock_vault), modifier = Modifier.size(22.dp))
            }
        }
        if (showSearch) NuvoriSearchField(search, onSearch, stringResource(R.string.search, (title.lowercase(Locale.ROOT)).toString()), Modifier.padding(end = 8.dp))
    }
}

@Composable
private fun PasswordColumnPicker(
    label: String,
    selected: String?,
    columns: List<com.privatevault.app.security.PasswordColumnPreview>,
    required: Boolean,
    onSelected: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text("$label: ${selected ?: "Do not import"}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(NuvoriIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (!required) DropdownMenuItem(text = { Text(stringResource(R.string.do_not_import)) }, onClick = { onSelected(null); expanded = false })
            columns.forEach { column ->
                DropdownMenuItem(text = {
                    Column {
                        Text(column.header, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(column.sampleShape, style = MaterialTheme.typography.bodySmall)
                    }
                }, onClick = {
                    onSelected(column.header)
                    expanded = false
                })
            }
        }
    }
}

private val navigationTabs = listOf(VaultTab.HOME, VaultTab.CARDS, VaultTab.PASSWORDS, VaultTab.AUTHENTICATOR, VaultTab.MORE)

/** Home · Cards · Passwords · Codes · More, the same order, labels and glyphs as the Windows narrow layout. */
@Composable
private fun NuvoriBottomBar(current: VaultTab, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column {
        HorizontalDivider(color = scheme.hairline)
        NavigationBar(containerColor = scheme.background, tonalElevation = 0.dp) {
            navigationTabs.forEach { tab ->
                val selected = current.navigationOwner == tab
                NavigationBarItem(selected, { onSelect(tab.ordinal) },
                    icon = { Icon(tab.icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
                    label = {
                        // Large font sizes or narrow screens clipped "Passwords" to "Passwor". The label may use part of
                        // the gap beside its short neighbours ("Cards", "Codes"), and shrinks only as far as it must.
                        val style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                        androidx.compose.foundation.layout.BoxWithConstraints(contentAlignment = Alignment.Center) {
                            val natural = remember(tab.label, style) { measurer.measure(tab.label, style, softWrap = false, maxLines = 1).size.width }
                            val room = constraints.maxWidth + with(androidx.compose.ui.platform.LocalDensity.current) { 16.dp.roundToPx() }
                            val labelScale = if (natural <= room) 1f else (room.toFloat() / natural).coerceAtLeast(0.6f)
                            Text(tab.label, Modifier.wrapContentWidth(unbounded = true), maxLines = 1, softWrap = false,
                                style = style.copy(fontSize = style.fontSize * labelScale, letterSpacing = style.letterSpacing * labelScale))
                        }
                    },
                    colors = NavigationBarItemDefaults.colors(
                        // The pill must stand out 3:1 from the bar (primaryContainer was 1.2:1): primary is 5.6:1 or more.
                        indicatorColor = scheme.primary,
                        selectedIconColor = scheme.onPrimary,
                        selectedTextColor = scheme.onSurface,
                        unselectedIconColor = scheme.onSurfaceVariant,
                        unselectedTextColor = scheme.onSurfaceVariant))
            }
        }
    }
}

@Composable
private fun VaultRail(selected: Int, onSelect: (Int) -> Unit, openSettings: (String?) -> Unit, lock: () -> Unit,
    onSearch: () -> Unit, searching: Boolean) {
    Column(Modifier.width(120.dp).fillMaxHeight().safeDrawingPadding()
        .verticalScroll(rememberScrollState()).padding(horizontal = 8.dp).testTag("vaultSidebar"),
        verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = { onSelect(VaultTab.HOME.ordinal) }, modifier = Modifier.size(56.dp)) {
            NuvoriLogo(Modifier.size(40.dp))
        }
        // Search everything comes first on wide layouts, where there is no round search button.
        VaultRailDestination(selected = searching, onClick = onSearch, icon = NuvoriIcons.Search, label = stringResource(R.string.search_rail_label))
        listOf(VaultTab.HOME, VaultTab.CARDS, VaultTab.PASSWORDS, VaultTab.AUTHENTICATOR,
            VaultTab.NOTES, VaultTab.QUESTIONS, VaultTab.AUTOFILL).forEach { tab ->
            VaultRailDestination(selected = selected == tab.ordinal, onClick = { onSelect(tab.ordinal) },
                icon = tab.icon,
                label = when (tab) { VaultTab.QUESTIONS -> "Security questions"; VaultTab.AUTOFILL -> "Autofill details"; else -> tab.label })
        }
        VaultRailDestination(selected = false, onClick = { openSettings("Passkeys") }, icon = NuvoriIcons.Passkey, label = stringResource(R.string.passkeys))
        VaultRailDestination(selected = selected == VaultTab.MORE.ordinal, onClick = { onSelect(VaultTab.MORE.ordinal) },
            icon = NuvoriIcons.More, label = stringResource(R.string.more))
        HorizontalDivider(Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.hairline)
        VaultRailDestination(selected = false, onClick = { openSettings("Android devices") },
            icon = NuvoriIcons.Devices, label = stringResource(R.string.devices_sync))
        VaultRailDestination(selected = false, onClick = { openSettings(null) }, icon = NuvoriIcons.Settings, label = stringResource(R.string.settings))
        VaultRailDestination(selected = false, onClick = lock, icon = NuvoriIcons.Lock, label = stringResource(R.string.lock_vault))
    }
}

@Composable
private fun VaultRailDestination(selected: Boolean, onClick: () -> Unit, label: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val scheme = MaterialTheme.colorScheme
    NavigationRailItem(selected = selected, onClick = onClick,
        icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp)) }, modifier = Modifier.fillMaxWidth(),
        colors = NavigationRailItemDefaults.colors(indicatorColor = scheme.primary,
            selectedIconColor = scheme.onPrimary, selectedTextColor = scheme.onSurface,
            unselectedIconColor = scheme.onSurfaceVariant, unselectedTextColor = scheme.onSurfaceVariant),
        label = { Text(label, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 2,
            textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis) })
}

@Composable
private fun EntryCollection(
    tab: VaultTab,
    entries: List<EntryWithDetails>,
    selectedId: String?,
    select: (String) -> Unit,
    copy: (String, String) -> Unit,
    authenticate: (() -> Unit) -> Unit,
    modifier: Modifier,
    listState: androidx.compose.foundation.lazy.LazyListState,
    cardScroll: androidx.compose.foundation.ScrollState,
) {
    if (tab.type == EntryType.CARD) {
        CardStack(entries, select, copy, authenticate, modifier, cardScroll)
    } else if (tab.type == EntryType.AUTHENTICATOR) {
        LazyColumn(modifier, state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(entries, key = { it.entry.id }) { item ->
                Box(Modifier.animateItemPlacement()) { TotpTile(item.entry, copy, { select(item.entry.id) }) }
            }
        }
    } else {
        LazyColumn(modifier, state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)) {
            item(key = "count") {
                Text("${entries.size} ${if (entries.size == 1) tab.type?.itemLabel?.lowercase(Locale.ROOT) ?: "item" else tab.label.lowercase(Locale.ROOT)}",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 2.dp, bottom = 8.dp))
            }
            itemsIndexed(entries, key = { _, item -> item.entry.id }) { index, item ->
                EntryRowWithActions(item, index, entries.size, item.entry.id == selectedId, false, copy, authenticate,
                    Modifier.animateItemPlacement()) { select(item.entry.id) }
            }
        }
    }
}

/** A list row whose long-press offers the same copy shortcuts as Home. */
@Composable
internal fun EntryRowWithActions(item: EntryWithDetails, index: Int, count: Int, selected: Boolean, includeType: Boolean,
    copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit, modifier: Modifier = Modifier, open: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val actions = remember(item.entry) { copyActions(item.entry, copy, authenticate) }
    Box(modifier) {
        EntryListRow(item, index, count, open, selected = selected, includeType = includeType,
            onLongClick = if (actions.isEmpty()) null else {{ menu = true }})
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            actions.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; action() },
                    leadingIcon = { Icon(NuvoriIcons.Copy, null, Modifier.size(18.dp)) })
            }
        }
    }
}

/**
 * The wallet: a stack of full card faces that spreads out on Expand. One animated fraction drives every card,
 * read only in layout, so the stack moves without recomposing the cards.
 */
@Composable
private fun CardStack(cards: List<EntryWithDetails>, select: (String) -> Unit, copy: (String, String) -> Unit,
    authenticate: (() -> Unit) -> Unit, modifier: Modifier, scroll: androidx.compose.foundation.ScrollState) {
    var spread by rememberSaveable { mutableStateOf(false) }
    val reduce = rememberReduceMotion()
    val progress = androidx.compose.animation.core.animateFloatAsState(if (spread) 1f else 0f,
        if (reduce) androidx.compose.animation.core.snap()
        else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow), label = "wallet")
    var firstRun by remember { mutableStateOf(true) }
    LaunchedEffect(spread) { if (firstRun) firstRun = false else scroll.animateScrollTo(0) }
    Column(modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${cards.size} ${if (cards.size == 1) "card" else "cards"}", Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (cards.size > 1) TextButton(onClick = { spread = !spread }, modifier = Modifier.heightIn(min = 40.dp)) {
                Text(if (spread) "Collapse" else "Expand")
                Spacer(Modifier.width(4.dp))
                Icon(if (spread) NuvoriIcons.ChevronUp else NuvoriIcons.ChevronDown, contentDescription = null, modifier = Modifier.size(16.dp))
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val cardWidth = maxWidth.coerceAtMost(560.dp)
            val cardHeight = cardWidth / CARD_ASPECT_RATIO
            val stacked = 46.dp
            val expanded = cardHeight + 12.dp
            val count = cards.size
            Box(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().padding(bottom = 24.dp).layout { measurable, constraints ->
                    val spacing = (stacked + (expanded - stacked) * progress.value).toPx()
                    val height = (cardHeight.toPx() + spacing * (count - 1).coerceAtLeast(0)).roundToInt()
                    val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                }) {
                    cards.forEachIndexed { index, card ->
                        key(card.entry.id) {
                            CardFace(
                                card.entry,
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .offset {
                                        val spacing = (stacked + (expanded - stacked) * progress.value).toPx()
                                        IntOffset(0, (spacing * index).roundToInt())
                                    }
                                    .width(cardWidth)
                                    .aspectRatio(CARD_ASPECT_RATIO),
                                copy,
                                authenticate
                            ) { select(card.entry.id) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardFace(
    entry: VaultEntry,
    modifier: Modifier,
    copy: ((String, String) -> Unit)? = null,
    authenticate: ((() -> Unit) -> Unit)? = null,
    onClick: () -> Unit
) {
    val base = Color(entry.color)
    val ink = cardInk(base)
    // The face masks the number like the field below it. "View" shows the number for 15 seconds, as the field's
    // eye does, and the CVV too after the fingerprint check.
    var cvvVisible by remember(entry.id) { mutableStateOf(false) }
    var numberVisible by remember(entry.id) { mutableStateOf(false) }
    LaunchedEffect(cvvVisible) { if (cvvVisible) { kotlinx.coroutines.delay(15_000); cvvVisible = false } }
    LaunchedEffect(numberVisible) { if (numberVisible) { kotlinx.coroutines.delay(15_000); numberVisible = false } }
    Card(modifier.clip(NuvoriShapes.Card).tappable(pressedScale = .98f, onClick = onClick)
        .semantics { contentDescription = "Open ${entry.title} ${entry.cardKind.label()} card" },
        shape = NuvoriShapes.Card, colors = CardDefaults.cardColors(containerColor = base, contentColor = ink),
        border = if (base.luminance() < .03f || base.luminance() > .9f) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.hairline) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)) {
        // A card keeps its shape, so its text follows the card's size: large font on a narrow card clipped the name,
        // the expiry and the CVV row. The font scale is at most (card width / 300 dp). Below 320 dp the face is laid
        // out at 320 dp and drawn smaller as a whole, like a picture of the card.
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val system = androidx.compose.ui.platform.LocalDensity.current
        val design = maxOf(maxWidth, 320.dp)
        val shrink = maxWidth / design
        val cardScale = minOf(system.fontScale, maxOf(0.8f, design.value / 300f))
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(system.density, cardScale)) {
        Column(
            Modifier.requiredSize(design, design / CARD_ASPECT_RATIO).graphicsLayer { scaleX = shrink; scaleY = shrink }.padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(entry.title, modifier = Modifier.weight(1f).padding(end = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(entry.cardKind.label().uppercase(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // Large font on a narrow card clipped the number and the expiry: shrink to fit instead.
                    FittedCardText(if (numberVisible || entry.primaryValue.isBlank()) formatCardNumber(entry.primaryValue) else maskCard(entry.primaryValue),
                        Modifier.weight(1f).then(if (numberVisible || entry.primaryValue.isBlank()) Modifier
                            else Modifier.semantics { contentDescription = "Card number ending ${entry.primaryValue.filter(Char::isDigit).takeLast(4)}" }),
                        fontSize = 19.sp, letterSpacing = 1.2.sp, fontWeight = FontWeight.Medium)
                    if (copy != null && entry.primaryValue.isNotBlank()) CardCopyAction(stringResource(R.string.copy_card_number)) { copy("Card number", entry.primaryValue) }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.cardholder), style = MaterialTheme.typography.labelSmall, color = ink, letterSpacing = .8.sp)
                        Text(entry.secondaryValue.ifBlank { "Name on card" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(stringResource(R.string.expires), style = MaterialTheme.typography.labelSmall, color = ink, letterSpacing = .8.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.tertiaryValue.ifBlank { null }?.let(::displayExpiry) ?: "MM/YY", maxLines = 1, softWrap = false)
                            if (copy != null && entry.tertiaryValue.isNotBlank()) CardCopyAction(stringResource(R.string.copy_expiry_date)) { copy("Expiry", entry.tertiaryValue) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.cvv), style = MaterialTheme.typography.labelSmall, color = ink, letterSpacing = .8.sp)
                    Spacer(Modifier.width(8.dp))
                    AnimatedContent(cvvVisible, label = "cvv") { visible ->
                        Text(if (visible) entry.fourthValue.ifBlank { "—" } else "•••", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.weight(1f))
                    if (authenticate != null && (entry.fourthValue.isNotBlank() || entry.primaryValue.isNotBlank())) {
                        val shown = cvvVisible || numberVisible
                        val hasCvv = entry.fourthValue.isNotBlank()
                        CompactCardAction(if (shown) "Hide" else "Show",
                            accessibleLabel = (if (shown) "Hide " else "Show ") + if (hasCvv) "card number and CVV" else "card number") {
                            if (cvvVisible || numberVisible) { cvvVisible = false; numberVisible = false }
                            else {
                                numberVisible = true
                                if (entry.fourthValue.isNotBlank()) authenticate { cvvVisible = true }
                            }
                        }
                        if (entry.fourthValue.isNotBlank())
                            CardCopyAction(stringResource(R.string.authenticate_to_copy_cvv)) { authenticate { copy?.invoke("CVV", entry.fourthValue) } }
                    }
                    NetworkLogo(entry.network.ifBlank { cardNetwork(entry.primaryValue) }, Modifier.padding(start = 6.dp))
                }
            }
        }
    }
        }
    }
}

@Composable
private fun CardCopyAction(description: String, action: () -> Unit) {
    // No fixed size: IconButton keeps its 48dp touch target, with the icon still 16dp.
    IconButton(onClick = action) {
        Icon(NuvoriIcons.Copy, contentDescription = description, modifier = Modifier.size(16.dp), tint = LocalContentColor.current)
    }
}

@Composable
internal fun BackIcon(onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(NuvoriIcons.Back, contentDescription = stringResource(R.string.back), modifier = Modifier.size(22.dp))
    }
}

/** Calm empty state: tinted icon, one line, and the action that fills it. */
@Composable
internal fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String?, modifier: Modifier,
    actionLabel: String? = null, onAction: (() -> Unit)? = null, tintIndex: Int = 0) {
    Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TintedIcon(icon, tint(tintIndex), size = 48.dp)
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (actionLabel != null && onAction != null) FilledTonalButton(onClick = onAction, shape = NuvoriShapes.Control) {
                Icon(NuvoriIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun GlobalSearchResults(entries: List<EntryWithDetails>, folders: List<VaultGroup>, query: String,
    openFolder: (VaultGroup) -> Unit, openEntry: (String) -> Unit, modifier: Modifier) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    if (folders.isEmpty() && entries.isEmpty()) {
        EmptyState(NuvoriIcons.Search, stringResource(R.string.no_results_for, query.toString()), stringResource(R.string.try_a_different_name_or_keyword), modifier.fillMaxSize())
        return
    }
    LazyColumn(modifier, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = searchButtonPadding(12.dp))) {
        val count = folders.size + entries.size
        item { Text("$count ${if (count == 1) "result" else "results"}",
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)) }
        if (folders.isNotEmpty()) item { SectionHeader(stringResource(R.string.folders)) }
        itemsIndexed(folders, key = { _, folder -> "folder-${folder.id}" }) { index, folder ->
            val folderType = folder.folderType!!.label()
            val scheme = MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth().groupedSegment(index, folders.size, scheme.raised, scheme.hairline)
                .clip(segmentShape(index, folders.size))
                .tappable(pressedScale = .985f) { focus.clearFocus(); keyboard?.hide(); openFolder(folder) }
                .semantics { contentDescription = "Open $folderType folder: ${folder.name}" }
                .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TintedIcon(NuvoriIcons.Folder, tint(folder.folderType.tintIndex), size = 32.dp)
                Text(folder.name, Modifier.weight(1f).padding(start = 12.dp), fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(folderType.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant, maxLines = 1)
            }
        }
        if (folders.isNotEmpty() && entries.isNotEmpty()) item { Spacer(Modifier.height(16.dp)) }
        if (entries.isNotEmpty()) item { SectionHeader(stringResource(R.string.items)) }
        itemsIndexed(entries, key = { _, item -> item.entry.id }) { index, entry ->
            EntryListRow(entry, index, entries.size, {
                focus.clearFocus(); keyboard?.hide(); openEntry(entry.entry.id)
            }, includeType = true)
        }
    }
}

@Composable
internal fun CategoryCollection(
    tab: VaultTab, entries: List<EntryWithDetails>, folders: List<VaultGroup>, selectedFolder: VaultGroup?,
    search: String, sortBy: String, onSort: (String) -> Unit, onFolder: (String?) -> Unit,
    onEditFolder: (VaultGroup?) -> Unit, onDeleteFolder: (VaultGroup) -> Unit,
    selectedId: String?, select: (String) -> Unit, copy: (String, String) -> Unit,
    authenticate: (() -> Unit) -> Unit, modifier: Modifier,
    listState: androidx.compose.foundation.lazy.LazyListState? = null,
    cardScroll: androidx.compose.foundation.ScrollState? = null,
    onAdd: (() -> Unit)? = null,
) {
    val visible = when {
        tab == VaultTab.CARDS -> entries
        selectedFolder != null -> entries.filter { item -> item.groups.any { it.id == selectedFolder.id } }
        search.isNotBlank() -> entries
        else -> entries.filter { item -> item.groups.none { it.folderType != null } }
    }
    val matchingFolders = if (search.isBlank()) folders else folders.filter { it.name.contains(search, true) || it.notes.contains(search, true) }
    var folderMenuExpanded by remember(selectedFolder?.id) { mutableStateOf(false) }
    val lazyState = listState ?: androidx.compose.foundation.lazy.rememberLazyListState()
    val scrollState = cardScroll ?: rememberScrollState()
    Column(modifier) {
        if (selectedFolder != null) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackIcon { onFolder(null) }
            Icon(NuvoriIcons.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(selectedFolder.name, Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box {
                IconButton(onClick = { folderMenuExpanded = true }, modifier = Modifier.size(48.dp)) { Icon(NuvoriIcons.More, stringResource(R.string.folder_actions)) }
                DropdownMenu(expanded = folderMenuExpanded, onDismissRequest = { folderMenuExpanded = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, onClick = {
                        folderMenuExpanded = false
                        onEditFolder(selectedFolder)
                    }, leadingIcon = { Icon(NuvoriIcons.Edit, null, Modifier.size(18.dp)) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = {
                        folderMenuExpanded = false
                        onDeleteFolder(selectedFolder)
                    }, leadingIcon = { Icon(NuvoriIcons.Delete, null, Modifier.size(18.dp)) })
                }
            }
        }
        else if (tab != VaultTab.CARDS && (matchingFolders.isNotEmpty() || (search.isBlank() && tab.type != EntryType.AUTHENTICATOR))) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.folders), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (search.isBlank() && tab.type != EntryType.AUTHENTICATOR) IconButton(onClick = { onEditFolder(null) }, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.Add, stringResource(R.string.add_folder), modifier = Modifier.size(20.dp))
                }
            }
            if (matchingFolders.isNotEmpty()) CompactFolders(matchingFolders, entries, onFolder)
        }
        if (tab != VaultTab.CARDS) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Default" to "Recent first", "Name" to "Name", "Oldest" to "Oldest").forEach { (option, label) ->
                FilterChip(sortBy == option, { onSort(option) }, { Text(label) }, shape = NuvoriShapes.Chip,
                    leadingIcon = if (sortBy == option) {{ Icon(NuvoriIcons.Check, null, Modifier.size(16.dp)) }} else null)
            }
        }
        val type = tab.type
        if (visible.isEmpty()) EmptyState(type?.icon ?: NuvoriIcons.Search, when {
                selectedFolder != null -> "This folder is empty"
                search.isNotBlank() -> "No matching ${tab.label.lowercase()}"
                folders.isNotEmpty() -> "No unfiled ${tab.label.lowercase()}"
                else -> "No ${tab.label.lowercase()} yet"
            }, when {
                selectedFolder != null -> "Edit an item to move it here."
                search.isNotBlank() -> "Try a different name or keyword."
                folders.isNotEmpty() -> "Open a folder above."
                else -> null
            }, Modifier.weight(1f).fillMaxWidth(),
            actionLabel = if (onAdd != null && search.isBlank() && selectedFolder == null && type != null) "Add ${type.itemLabel.lowercase()}" else null,
            onAction = onAdd, tintIndex = type?.tintIndex ?: 0)
        else EntryCollection(tab, visible, selectedId, select, copy, authenticate, Modifier.weight(1f).fillMaxWidth(), lazyState, scrollState)
    }
}

@Composable
private fun CompactFolders(folders: List<VaultGroup>, entries: List<EntryWithDetails>, onFolder: (String?) -> Unit) {
    val sorted = folders.sortedBy { it.name.lowercase(Locale.ROOT) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 600.dp) {
            FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sorted.forEach { folder -> FolderRow(folder, entries, onFolder, Modifier.width(180.dp)) }
            }
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(sorted, key = { it.id }) { folder -> FolderRow(folder, entries, onFolder, Modifier.width(160.dp)) }
            }
        }
    }
}

@Composable
private fun FolderRow(folder: VaultGroup, entries: List<EntryWithDetails>, onFolder: (String?) -> Unit, modifier: Modifier) {
    val count = entries.count { item -> item.groups.any { it.id == folder.id } }
    val scheme = MaterialTheme.colorScheme
    Surface(modifier.heightIn(min = 52.dp).clip(NuvoriShapes.Card).tappable { onFolder(folder.id) }
        .semantics { contentDescription = "Open folder ${folder.name}, $count ${if (count == 1) "item" else "items"}" },
        shape = NuvoriShapes.Card, color = scheme.raised, border = androidx.compose.foundation.BorderStroke(1.dp, scheme.hairline)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TintedIcon(NuvoriIcons.Folder, tint(folder.folderType?.tintIndex ?: 0), size = 30.dp)
            Text(folder.name, Modifier.weight(1f).padding(start = 8.dp), maxLines = 1,
                overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(count.toString(), modifier = Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CompactCardAction(label: String, accessibleLabel: String? = null, action: () -> Unit) {
    TextButton(onClick = action, colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current), contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp),
        modifier = Modifier.height(36.dp).then(if (accessibleLabel != null) Modifier.semantics { contentDescription = accessibleLabel } else Modifier)) {
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun EntryDetail(item: EntryWithDetails, viewModel: VaultViewModel, copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit, edit: () -> Unit, close: () -> Unit, modifier: Modifier, widePane: Boolean = false, openEntry: (String) -> Unit = {}) {
    val vaultEntries by viewModel.entries.collectAsStateWithLifecycle()
    var revealed by remember(item.entry.id) { mutableStateOf(setOf<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var selectedPhoto by remember { mutableStateOf<VaultPhoto?>(null) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (viewModel.pickerReturned(PickerAction.PHOTO, uri) && uri != null) viewModel.addPhoto(item.entry.id, uri) else viewModel.touch()
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        viewModel.finishCamera(item.entry.id, success)
    }
    fun launchCamera() {
        viewModel.prepareCamera()?.let { uri ->
            runCatching { takePhoto.launch(uri) }.onFailure { viewModel.externalFlowActive = false; viewModel.clearCamera() }
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) launchCamera() }
    val cameraContext = androidx.compose.ui.platform.LocalContext.current
    val addPhoto: () -> Unit = {
        viewModel.externalFlowActive = true
        pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val openCamera: () -> Unit = {
        if (androidx.core.content.ContextCompat.checkSelfPermission(cameraContext, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) launchCamera()
        else cameraPermission.launch(android.Manifest.permission.CAMERA)
    }
    // Phone and wide layouts share one action model: Edit in the top bar, everything else in its overflow menu.
    var actionsMenuExpanded by remember(item.entry.id) { mutableStateOf(false) }
    val note = remember(item.entry.type, item.entry.notes, item.entry.fourthValue) {
        if (item.entry.type == EntryType.NOTE) RichNotes.load(item.entry) else null
    }
    val notePalette = rememberRichNotePalette()
    var pendingLink by remember(item.entry.id) { mutableStateOf<String?>(null) }
    val detailContent: @Composable (PaddingValues) -> Unit = { contentPadding ->
    pendingLink?.let { link -> LinkConfirmDialog(link) { pendingLink = null } }
    Column(Modifier.fillMaxSize().padding(contentPadding).background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            BackIcon(close)
            EntryLeading(item.entry, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.entry.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                Text(listOfNotNull(item.entry.type.itemLabel,
                    if (item.entry.type == EntryType.PASSWORD) accountSiteLabel(item.entry) else null).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = edit, modifier = Modifier.size(48.dp)) {
                Icon(NuvoriIcons.Edit, contentDescription = stringResource(R.string.edit), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { actionsMenuExpanded = !actionsMenuExpanded }, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.More,
                        contentDescription = if (actionsMenuExpanded) "Close entry actions" else "Open entry actions",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = actionsMenuExpanded, onDismissRequest = { actionsMenuExpanded = false }) {
                    OpenWebsiteMenuItem(item.entry, viewModel) { actionsMenuExpanded = false }
                    DropdownMenuItem(text = { Text(stringResource(R.string.add_photo)) }, onClick = { actionsMenuExpanded = false; addPhoto() },
                        leadingIcon = { Icon(NuvoriIcons.AddPhoto, null, Modifier.size(18.dp)) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.camera)) }, onClick = { actionsMenuExpanded = false; openCamera() },
                        leadingIcon = { Icon(NuvoriIcons.Camera, null, Modifier.size(18.dp)) })
                    if (item.entry.type != EntryType.AUTHENTICATOR) DropdownMenuItem(text = { Text(stringResource(R.string.duplicate)) },
                        onClick = { actionsMenuExpanded = false; viewModel.duplicateEntry(item); close() },
                        leadingIcon = { Icon(NuvoriIcons.Duplicate, null, Modifier.size(18.dp)) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = { actionsMenuExpanded = false; confirmDelete = true },
                        leadingIcon = { Icon(NuvoriIcons.Delete, null, Modifier.size(18.dp)) })
                }
            }
            IconButton(onClick = { viewModel.toggleFavorite(item.entry) }, modifier = Modifier.size(48.dp)) {
                AnimatedContent(item.entry.favorite, label = "favorite") { favorite ->
                    Icon(if (favorite) NuvoriIcons.StarFilled else NuvoriIcons.Star,
                        contentDescription = if (favorite) "Remove from favorites" else "Add to favorites",
                        tint = if (favorite) statusColors(StatusKind.WARNING).accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp))
                }
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Cards use the calm wallet details (ui/cards); the older card rows below are no longer reached.
            if (item.entry.type == EntryType.CARD) item(key = "wallet-card") {
                CardWalletDetails(item, viewModel, copy, authenticate, edit, close, openEntry)
            } else if (item.entry.type == EntryType.CARD) {
                item {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CardFace(item.entry, Modifier.widthIn(max = 560.dp).fillMaxWidth().aspectRatio(CARD_ASPECT_RATIO), copy, authenticate) {}
                    }
                }
                val expiry = expiryState(item.entry.tertiaryValue)
                if (expiry != ExpiryState.OK) item {
                    StatusBanner(kind = if (expiry == ExpiryState.EXPIRED) StatusKind.ERROR else StatusKind.WARNING, message = expiry.label)
                }
                item { SectionTitle(stringResource(R.string.card)) }
                item { PlainRow(stringResource(R.string.card_type), item.entry.cardKind.label()) }
                item { SecretRow(stringResource(R.string.card_number), item.entry.primaryValue, revealed.contains("primary"), { revealed = toggle(revealed, "primary") }, copy) }
                item { PlainRow(stringResource(R.string.name_on_card), item.entry.secondaryValue, copy) }
                item { PlainRow(stringResource(R.string.expiry), item.entry.tertiaryValue, copy) }
                item { SectionTitle(stringResource(R.string.security)) }
                item {
                    SecretRow(
                        stringResource(R.string.cvv),
                        item.entry.fourthValue,
                        revealed.contains("fourth"),
                        {
                            if ("fourth" in revealed) revealed = revealed - "fourth"
                            else authenticate { revealed = revealed + "fourth" }
                        },
                        { label, value -> authenticate { copy(label, value) } }
                    )
                }
            } else if (item.entry.type == EntryType.AUTHENTICATOR) {
                item { TotpTile(item.entry, copy, {}) }
                item { PlainRow(stringResource(R.string.account), item.entry.primaryValue) }
                item { PlainRow(stringResource(R.string.code_settings), stringResource(R.string.digits_seconds, item.entry.totpDigits.toString(), item.entry.totpPeriod.toString(), item.entry.totpAlgorithm.toString())) }
            } else if (item.entry.type == EntryType.PASSWORD) {
                item { SectionTitle(stringResource(R.string.login)) }
                item { PlainRow(stringResource(R.string.username), item.entry.primaryValue, copy, emptyText = stringResource(R.string.no_username)) }
                if (item.entry.tertiaryValue.isNotBlank()) item { PlainRow(stringResource(R.string.website), item.entry.tertiaryValue, copy) }
                item { SectionTitle(stringResource(R.string.security)) }
                item { SecretRow(stringResource(R.string.password), item.entry.secondaryValue, revealed.contains("secondary"), { revealed = toggle(revealed, "secondary") }, copy) }
                item { PreviousPasswords(viewModel, item.entry.id, item.entry.updatedAt, copy) }
                linkedWebsiteItems(item.entry, viewModel) { SectionTitle(it) }
                val linked = vaultEntries.firstOrNull { it.entry.id == item.entry.linkedAuthenticatorId && it.entry.type == EntryType.AUTHENTICATOR }?.entry
                if (linked != null) item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionTitle(stringResource(R.string.linked_code))
                        TotpTile(linked, copy, {}, initiallyMasked = true)
                    }
                }
                // "Continue with GitHub · octocat" remembered for this login's site (SignInMethodsUi.kt). Nothing when none.
                if (item.entry.tertiaryValue.isNotBlank()) item { LoginSignInMethods(viewModel, item.entry.tertiaryValue) }
            } else if (item.entry.type == EntryType.QUESTION) {
                item { SectionTitle(stringResource(R.string.security_question)) }
                item { PlainRow(stringResource(R.string.question), item.entry.primaryValue) }
                item { SecretRow(stringResource(R.string.answer), item.entry.secondaryValue, revealed.contains("secondary"), { revealed = toggle(revealed, "secondary") }, copy) }
            } else if (item.entry.type == EntryType.AUTOFILL) {
                val profile = item.entry.autofillProfile()
                item { SectionTitle(stringResource(R.string.contact_details)) }
                if (profile != null) {
                    listOf("Full name" to profile.name, "Email" to profile.email,
                        "Mobile number" to profile.phone, "Address line 1" to profile.address1,
                        "Address line 2" to profile.address2, "Flat or unit" to profile.unit,
                        "City" to profile.city, "State or region" to profile.state,
                        "PIN or postal code" to profile.postalCode, "Country" to profile.country)
                        .filter { it.second.isNotBlank() }.forEach { (label, value) ->
                            item { PlainRow(label, value, copy) }
                        }
                }
                item { AutofillFormAvailability(viewModel::refreshAutofillCopy) }
            } else if (note != null) {
                item { SectionTitle(stringResource(R.string.note)) }
                if (note.source == RichNoteSource.DIVERGED || note.source == RichNoteSource.NEWER_VERSION)
                    item { RichNoteFallbackNotice(note.source) }
                richNoteViewItems(note.document, notePalette,
                    onToggleCheck = { index ->
                        viewModel.saveEntry(RichNotes.applyTo(item.entry, note.document.toggleCheck(index)),
                            item.groups.map { it.id }.toSet())
                    },
                    onLink = { pendingLink = it })
                item {
                    TextButton(onClick = { copy("Note", RichNotes.plainText(note.document)) }) {
                        Icon(NuvoriIcons.Copy, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.copy_text))
                    }
                }
            }
            if (item.groups.isNotEmpty()) {
                item { SectionTitle(if (item.entry.type == EntryType.CARD) "Groups" else "Folders and groups") }
                item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { item.groups.forEach { GroupLabel(it.name) } } }
            }
            if (item.photos.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.photos)) }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(item.photos.sortedByDescending { it.isCover }, key = { it.id }) { photo ->
                            EncryptedPhoto(photo, viewModel) { selectedPhoto = photo }
                        }
                    }
                }
            }
            if (item.entry.type != EntryType.NOTE && item.entry.notes.isNotBlank()) {
                item { SectionTitle(stringResource(R.string.notes)) }
                item { PlainRow(stringResource(R.string.additional_details), item.entry.notes) }
            }
            if (item.entry.tags.isNotBlank()) {
                item { SectionTitle(stringResource(R.string.tags)) }
                item { Text(item.entry.tags, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .8f)) }
            }
        }
    }
    }
    Box(modifier.background(MaterialTheme.colorScheme.background)) { detailContent(PaddingValues()) }
    if (confirmDelete) AlertDialog(
        modifier = wideDialogModifier,
        properties = wideDialogProperties,
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.delete_2, item.entry.title.toString())) },
        text = { Text(stringResource(R.string.this_removes_the_item_from_this_phone_an)) },
        confirmButton = { DeleteButton(onClick = { viewModel.deleteEntry(item); confirmDelete = false; close() }) },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } }
    )
    selectedPhoto?.let { photo -> PhotoViewer(photo, viewModel, { selectedPhoto = null }) }
}

@Composable
private fun EncryptedPhoto(photo: VaultPhoto, viewModel: VaultViewModel, open: () -> Unit) {
    val bytes = remember(photo.id, photo.encryptedThumbnailFileName) { viewModel.loadThumbnail(photo) }
    val bitmap = remember(bytes) { bytes?.let { runCatching { decodePhoto(it, 480) }.getOrNull() } }
    DisposableEffect(bytes) { onDispose { bytes?.fill(0) } }
    if (bitmap != null) {
        Box(Modifier.size(150.dp, 112.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = open)) {
            androidx.compose.foundation.Image(bitmap.asImageBitmap(), "Open attached vault photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (photo.isCover) Surface(Modifier.align(Alignment.TopStart).padding(6.dp), color = Color.Black.copy(alpha = .72f), contentColor = Color.White, shape = RoundedCornerShape(8.dp)) {
                Text(stringResource(R.string.cover), Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
internal fun PhotoViewer(photo: VaultPhoto, viewModel: VaultViewModel, close: () -> Unit) {
    var revision by remember { mutableIntStateOf(0) }
    var cropping by remember { mutableStateOf(false) }
    var crop by remember { mutableStateOf(com.privatevault.app.security.PhotoCrop()) }
    var edgeControls by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val bytes = remember(photo.id, revision) { viewModel.loadPhoto(photo) }
    val bitmap = remember(bytes) { bytes?.let { runCatching { decodePhoto(it, 4096) }.getOrNull() } }
    DisposableEffect(bytes) { onDispose { bytes?.fill(0) } }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val transformState = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        offset += pan
    }
    val scope = rememberCoroutineScope()
    fun transform(rotation: Float = 0f, region: com.privatevault.app.security.PhotoCrop? = null) {
        busy = true
        val job = viewModel.transformPhoto(photo, rotation, region)
        scope.launch { job.join(); revision++; scale = 1f; offset = androidx.compose.ui.geometry.Offset.Zero; cropping = false; busy = false }
    }
    val back: () -> Unit = { if (!busy) { if (cropping) cropping = false else close() } }
    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        BackHandler { back() }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(safeInsets)) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = back, enabled = !busy, modifier = Modifier.size(48.dp)) { Icon(NuvoriIcons.Back, stringResource(R.string.back), Modifier.size(22.dp)) }
                    Text(if (cropping) "Crop photo" else "Photo", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                }
                if (cropping) Text(stringResource(R.string.drag_the_edges_or_corners_drag_inside_to), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    if (bitmap != null && cropping) PhotoCropEditor(bitmap, crop, { if (!busy) crop = it }, Modifier.fillMaxSize().padding(20.dp))
                    else if (bitmap != null) androidx.compose.foundation.Image(
                        bitmap.asImageBitmap(),
                        "Vault photo",
                        Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y).transformable(transformState),
                        contentScale = ContentScale.Fit
                    )
                }
                if (cropping && edgeControls) CropEdgeControls(crop) { if (!busy) crop = it }
                FlowRow(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (cropping) {
                        TextButton(onClick = { crop = com.privatevault.app.security.PhotoCrop() }, enabled = !busy, modifier = Modifier.height(48.dp)) { Text(stringResource(R.string.reset)) }
                        TextButton(onClick = { edgeControls = !edgeControls }, enabled = !busy, modifier = Modifier.height(48.dp)) { Text(if (edgeControls) "Hide sliders" else "Adjust edges") }
                        Button(onClick = { transform(region = crop) }, enabled = !busy, modifier = Modifier.height(48.dp)) { Text(if (busy) "Saving…" else "Save crop") }
                    } else {
                        OutlinedButton(onClick = { transform(rotation = 90f) }, enabled = !busy && bitmap != null, modifier = Modifier.height(48.dp)) { Text(stringResource(R.string.rotate)) }
                        OutlinedButton(onClick = { crop = com.privatevault.app.security.PhotoCrop(); cropping = true }, enabled = !busy && bitmap != null, modifier = Modifier.height(48.dp)) { Text(stringResource(R.string.crop)) }
                        FilledTonalButton(onClick = { viewModel.setCoverPhoto(photo) }, enabled = !busy && !photo.isCover, modifier = Modifier.height(48.dp)) { Text(if (photo.isCover) "Cover photo" else "Set as cover") }
                        DeleteButton(onClick = { viewModel.deletePhoto(photo); close() }, enabled = !busy, modifier = Modifier.height(48.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text.uppercase(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold, letterSpacing = .8.sp, modifier = Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() })
}

/** One labelled field in a flat card, with a copy button when copying makes sense. */
@Composable
private fun PlainRow(label: String, value: String, copy: ((String, String) -> Unit)? = null, emptyText: String = "Not set") {
    HairlineCard(Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value.ifBlank { emptyText }, style = MaterialTheme.typography.bodyLarge,
                    color = if (value.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            }
            if (copy != null && value.isNotBlank()) IconButton(onClick = { copy(label, value) }, modifier = Modifier.size(48.dp)) {
                Icon(NuvoriIcons.Copy, contentDescription = stringResource(R.string.copy, (spokenLabel(label)).toString()), modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** A group or folder the entry is in: a plain label, since it opens nothing. */
@Composable
private fun GroupLabel(name: String) {
    Surface(shape = NuvoriShapes.Chip, color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
        Text(name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

/** A hidden field. Hold or tap the eye to reveal; copy never reveals. */
@Composable
private fun SecretRow(label: String, value: String, revealed: Boolean, toggle: () -> Unit, copy: (String, String) -> Unit) {
    HairlineCard(Modifier.fillMaxWidth()) {
        // A tap copies (copy never reveals); a long press reveals.
        Row(Modifier.clip(NuvoriShapes.Card).combinedClickable(onClick = { if (value.isNotBlank()) copy(label, value) }, onLongClick = toggle)
            .semantics { contentDescription = "$label. Hold to reveal." }
            .heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AnimatedContent(revealed, label = "reveal") { shown ->
                    Text(if (shown) value.ifEmpty { "Not set" } else "••••••••", style = MaterialTheme.typography.bodyLarge,
                        fontFamily = if (shown) androidx.compose.ui.text.font.FontFamily.Monospace else null)
                }
            }
            IconButton(onClick = toggle, modifier = Modifier.size(48.dp)) {
                Icon(if (revealed) NuvoriIcons.EyeOff else NuvoriIcons.Eye,
                    contentDescription = if (revealed) "Hide ${spokenLabel(label)}" else "Reveal ${spokenLabel(label)}",
                    modifier = Modifier.size(20.dp))
            }
            if (value.isNotBlank()) IconButton(onClick = { copy(label, value) }, modifier = Modifier.size(48.dp)) {
                Icon(NuvoriIcons.Copy, contentDescription = stringResource(R.string.copy, (spokenLabel(label)).toString()), modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun AutofillFormAvailability(refreshCopy: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("vault_preferences", android.content.Context.MODE_PRIVATE) }
    var enabled by remember { mutableStateOf(preferences.getBoolean("autofill_unlocked_profiles", false)) }
    var offerLocked by remember { mutableStateOf(com.privatevault.app.autofill.AutofillPreferences.offerLockedProfiles(context)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.form_filling))
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.offer_to_fill_contact_details), Modifier.weight(1f))
            Switch(checked = offerLocked, onCheckedChange = { selected ->
                offerLocked = selected
                com.privatevault.app.autofill.AutofillPreferences.setOfferLockedProfiles(context, selected)
            })
        }
        Text(stringResource(R.string.forms_show_unlock_to_fill_your_details_a),
            style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.fill_without_vault_unlock), Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = { selected ->
                enabled = selected
                preferences.edit().putBoolean("autofill_unlocked_profiles", selected).apply()
                if (selected) refreshCopy()
                else com.privatevault.app.autofill.UnlockedProfileStore(context).clear()
            })
        }
        Text(stringResource(R.string.on_forms_fill_these_details_from_an_encr),
            style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                android.net.Uri.parse("package:${context.packageName}")))
        }) { Text(stringResource(R.string.choose_nuvori_for_autofill)) }
    }
}

@Composable private fun EmptyDetail(modifier: Modifier) = Box(modifier, contentAlignment = Alignment.Center) { Text(stringResource(R.string.select_an_entry_to_see_its_details), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f)) }

@Composable
internal fun EntryEditor(existing: VaultEntry?, type: EntryType, groups: List<VaultGroup>, initialGroups: Set<String>, viewModel: VaultViewModel, onDismiss: () -> Unit, onSave: (VaultEntry, Set<String>, List<DraftPhoto>) -> Unit) {
    val photoDraft = rememberPhotoDraftEditor(viewModel)
    val vaultEntries by viewModel.entries.collectAsStateWithLifecycle()
    // The fields live in the view model's draft, not in the screen (EditorDrafts).
    val draft = viewModel.editorDrafts.draftFor(existing, type)
    var title by draft.text("title") { existing?.title.orEmpty() }
    var primary by draft.text("primary") { existing?.primaryValue.orEmpty() }
    var secondary by draft.text("secondary") { existing?.secondaryValue.orEmpty() }
    var tertiary by draft.text("tertiary") { existing?.tertiaryValue.orEmpty() }
    var fourth by draft.text("fourth") { existing?.fourthValue.orEmpty() }
    var cardKind by draft.cardKind { existing?.cardKind ?: CardKind.CREDIT }
    var network by draft.text("network") { existing?.network.orEmpty() }
    // Linked apps and their signing certificates are kept and restored as a pair.
    draft.together("linkedApps", "autofillSignatures")
    var loginApps by draft.text("linkedApps") { existing?.linkedApps.orEmpty() }
    var loginSignatures by draft.text("autofillSignatures") { existing?.autofillSignatures.orEmpty() }
    var loginOrigins by draft.text("autofillOrigins") { existing?.autofillOrigins.orEmpty() }
    // A restored link to an authenticator deleted meanwhile is dropped, so the login still saves.
    var linkedCode by draft.text("linkedCode", accept = { id -> id.isBlank() ||
        vaultEntries.any { it.entry.id == id && it.entry.type == EntryType.AUTHENTICATOR } }) { existing?.linkedAuthenticatorId.orEmpty() }
    val nfcEnabled by viewModel.nfcEnabled.collectAsStateWithLifecycle()
    val scanning by viewModel.nfcScanning.collectAsStateWithLifecycle()
    val scanned by viewModel.nfcResult.collectAsStateWithLifecycle()
    DisposableEffect(Unit) { onDispose { viewModel.cancelNfcScan() } }
    LaunchedEffect(scanned) {
        scanned?.let { card ->
            primary = card.number
            secondary = card.holder
            tertiary = card.expiry
            fourth = ""
            network = card.network
            if (title.isBlank()) title = card.network
            viewModel.consumeNfcResult()
        }
    }
    var notes by draft.text("notes") { existing?.notes.orEmpty() }
    // Notes are edited as rich text: formatting in fourthValue, plain text in notes (docs/RICH-NOTES-PLAN.md).
    val noteState = draft.note(type == EntryType.NOTE, existing?.notes.orEmpty(), existing?.fourthValue.orEmpty())
    KeepDraftEffects(draft, photoDraft, noteState)
    val noteEmpty by remember(noteState) { derivedStateOf { noteState?.isEmpty ?: true } }
    val notePalette = rememberRichNotePalette()
    var noteError by remember { mutableStateOf<String?>(null) }
    var profile by draft.profile { existing?.autofillProfile() ?: AutofillProfile() }
    var tags by draft.text("tags") { existing?.tags.orEmpty() }
    var selectedGroups by draft.ids("groups", groups.mapTo(HashSet()) { it.id }) { initialGroups }
    val colors = remember(existing?.id) {
        val counts = viewModel.entries.value.filter { it.entry.type == EntryType.CARD }.groupingBy { it.entry.color }.eachCount()
        colorsByUsage(counts)
    }
    var color by draft.color { existing?.color ?: colors.first().value }
    val usedCardColors = remember(existing?.id) {
        CardColorMath.usedColors(viewModel.entries.value.filter { it.entry.type == EntryType.CARD && it.entry.id != existing?.id }.map { it.entry.color })
    }
    val valid = title.isNotBlank() && when (type) { EntryType.CARD -> primary.isNotBlank(); EntryType.QUESTION -> primary.isNotBlank() && secondary.isNotBlank(); EntryType.PASSWORD -> secondary.isNotBlank(); EntryType.NOTE -> !noteEmpty; EntryType.AUTHENTICATOR -> false; EntryType.AUTOFILL -> profile.hasValue }

    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().fillMaxHeight().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    BackIcon(onDismiss)
                    Text(if (existing == null) "Add ${type.label()}" else "Edit ${type.label()}",
                        Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = {
                    val edited = (existing ?: VaultEntry(type = type, title = title)).copy(title = title.trim(), primaryValue = if (type == EntryType.AUTOFILL) profile.encode() else primary.trim(), secondaryValue = if (type == EntryType.CARD) secondary.trim() else secondary, tertiaryValue = tertiary.trim(), fourthValue = fourth.trim(), cardKind = cardKind, network = network.trim(), notes = notes.trim(), tags = tags.trim(), color = color, linkedApps = loginApps, autofillSignatures = loginSignatures, autofillOrigins = loginOrigins, linkedAuthenticatorId = linkedCode)
                    val saved = if (noteState == null) edited else try { RichNotes.applyTo(edited, noteState.document()) }
                        catch (error: RichNoteTooLargeException) { noteError = error.message; null }
                    if (saved != null) onSave(saved, selectedGroups, photoDraft.takeForSave())
                    }, enabled = valid && !photoDraft.busy, modifier = Modifier.size(48.dp)) {
                        Icon(NuvoriIcons.Check, contentDescription = stringResource(R.string.save_entry))
                    }
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                OutlinedTextField(
                    title,
                    { title = it },
                    label = { Text(when (type) { EntryType.CARD -> "Card label"; EntryType.NOTE -> "Note title"; EntryType.AUTOFILL -> "Profile label"; else -> "Service" }) },
                    trailingIcon = if (type == EntryType.CARD && nfcEnabled) {{
                        IconButton(onClick = viewModel::requestNfcScan, modifier = Modifier.size(48.dp)) {
                            Icon(NuvoriIcons.Nfc, contentDescription = stringResource(R.string.scan_card_with_nfc), tint = MaterialTheme.colorScheme.primary)
                        }
                    }} else null,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            when (type) {
                EntryType.CARD -> {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.card_type), style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CardKind.entries.forEach { kind ->
                                    FilterChip(selected = cardKind == kind, onClick = { cardKind = kind }, label = { Text(kind.label()) })
                                }
                            }
                        }
                    }
                    item { OutlinedTextField(primary, { primary = it.filter(Char::isDigit).take(19); network = cardNetwork(primary) }, label = { Text(stringResource(R.string.card_number)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(network, { network = it.take(40) }, label = { Text(stringResource(R.string.network)) }, placeholder = { Text(stringResource(R.string.visa_mastercard_rupay)) }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(secondary, { secondary = it }, label = { Text(stringResource(R.string.name_on_card)) }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(tertiary, { tertiary = it.take(7) }, label = { Text(stringResource(R.string.expiry_date)) }, placeholder = { Text(stringResource(R.string.mm_yy)) }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(fourth, { fourth = it.filter(Char::isDigit).take(4) }, label = { Text(stringResource(R.string.cvv)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth()) }
                    item {
                        CardColorPicker(color = color, onColor = { color = it }, used = usedCardColors,
                            title = title, lastDigits = primary.takeLast(4))
                    }
                }
                EntryType.PASSWORD -> {
                    item { OutlinedTextField(primary, { primary = it }, label = { Text(stringResource(R.string.username)) }, modifier = Modifier.fillMaxWidth()) }
                    item { SecretField(stringResource(R.string.password), secondary,
                        supporting = passwordReuseHint(existing?.id, secondary, tertiary, title, vaultEntries)) { secondary = it } }
                    item { OutlinedTextField(tertiary, { tertiary = it }, label = { Text(stringResource(R.string.website_url)) }, supportingText = { Text(stringResource(R.string.use_the_exact_https_website_for_browser)) }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                    item { LinkedWebsitesEditor(tertiary, loginOrigins) { loginOrigins = it } }
                    item { LoginOptions(loginApps, loginSignatures, linkedCode,
                        vaultEntries.map { it.entry }.filter { it.type == EntryType.AUTHENTICATOR },
                        onApps = { apps, signatures -> loginApps = apps; loginSignatures = signatures },
                        onCode = { linkedCode = it }, onGenerated = { secondary = it }) }
                }
                EntryType.QUESTION -> {
                    item { OutlinedTextField(primary, { primary = it }, label = { Text(stringResource(R.string.security_question)) }, modifier = Modifier.fillMaxWidth()) }
                    item { SecretField(stringResource(R.string.answer), secondary) { secondary = it } }
                }
                EntryType.AUTOFILL -> {
                    item { Text(stringResource(R.string.choose_which_details_to_save_nuvori_fill), style = MaterialTheme.typography.bodySmall) }
                    item { OutlinedTextField(profile.name, { profile = profile.copy(name = it) }, label = { Text(stringResource(R.string.full_name)) }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(profile.email, { profile = profile.copy(email = it) }, label = { Text(stringResource(R.string.email)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(profile.phone, { profile = profile.copy(phone = it) }, label = { Text(stringResource(R.string.mobile_number)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(profile.address1, { profile = profile.copy(address1 = it) }, label = { Text(stringResource(R.string.address_line_1)) }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(profile.address2, { profile = profile.copy(address2 = it) }, label = { Text(stringResource(R.string.address_line_2)) }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(profile.unit, { profile = profile.copy(unit = it) }, label = { Text(stringResource(R.string.flat_or_unit_number)) }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(profile.city, { profile = profile.copy(city = it) }, label = { Text(stringResource(R.string.city)) }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(profile.state, { profile = profile.copy(state = it) }, label = { Text(stringResource(R.string.state_or_region)) }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(profile.postalCode, { profile = profile.copy(postalCode = it) }, label = { Text(stringResource(R.string.pin_or_postal_code)) }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(profile.country, { profile = profile.copy(country = it) }, label = { Text(stringResource(R.string.country)) }, modifier = Modifier.fillMaxWidth()) }
                }
                EntryType.NOTE, EntryType.AUTHENTICATOR -> Unit
            }
            if (noteState != null) {
                if (noteState.source == RichNoteSource.DIVERGED || noteState.source == RichNoteSource.NEWER_VERSION)
                    item(key = "note-notice") { RichNoteFallbackNotice(noteState.source) }
                richNoteEditorItems(noteState, notePalette)
            } else item { OutlinedTextField(notes, { notes = it }, label = { Text(stringResource(R.string.notes)) }, minLines = 2, modifier = Modifier.fillMaxWidth()) }
            item { PhotoDraftControls(photoDraft, viewModel) }
            item { OutlinedTextField(tags, { tags = it }, label = { Text(stringResource(R.string.tags)) }, placeholder = { Text(stringResource(R.string.travel_business_banking)) }, modifier = Modifier.fillMaxWidth()) }
            if (type != EntryType.CARD && groups.any { it.folderType == type }) item {
                Column { Text(stringResource(R.string.folder), style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { FilterChip(selectedGroups.none { id -> groups.any { it.id == id && it.folderType != null } },
                            { selectedGroups = selectedGroups.filterNot { id -> groups.any { it.id == id && it.folderType != null } }.toSet() }, { Text(stringResource(R.string.none)) }) }
                        items(groups.filter { it.folderType == type }, key = { it.id }) { folder ->
                            FilterChip(folder.id in selectedGroups, {
                                selectedGroups = selectedGroups.filterNot { id -> groups.any { it.id == id && it.folderType != null } }.toSet() + folder.id
                            }, { Text(folder.name) }, leadingIcon = { Icon(NuvoriIcons.Folder, null, modifier = Modifier.size(16.dp)) })
                        }
                    }
                }
            }
            if (groups.any { it.folderType == null }) item {
                Column { Text(stringResource(R.string.groups), style = MaterialTheme.typography.labelMedium); groups.filter { it.folderType == null }.forEach { group ->
                    Row(Modifier.fillMaxWidth().clickable { selectedGroups = toggle(selectedGroups, group.id) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(group.id in selectedGroups, { selectedGroups = toggle(selectedGroups, group.id) }); Text(group.name)
                    }
                } }
            }
                }
                if (noteState != null) RichNoteToolbar(noteState)
            }
    }
    noteError?.let { message ->
        AlertDialog(onDismissRequest = { noteError = null }, title = { Text(stringResource(R.string.note_not_saved)) }, text = { Text(message) },
            confirmButton = { TextButton(onClick = { noteError = null }) { Text(stringResource(R.string.ok)) } })
    }
    if (scanning) AlertDialog(
        properties = wideDialogProperties,
        onDismissRequest = viewModel::cancelNfcScan,
        title = { Text(stringResource(R.string.hold_your_card_against_the_phone)) },
        text = { Text(stringResource(R.string.keep_the_contactless_card_still_against)) },
        confirmButton = { TextButton(onClick = viewModel::cancelNfcScan) { Text(stringResource(R.string.cancel_scan)) } }
    )
}

@Composable
internal fun GroupManager(
    groups: List<VaultGroup>, entries: List<EntryWithDetails>, viewModel: VaultViewModel,
    copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit,
    openEntry: (String) -> Unit, close: () -> Unit
) {
    var selectedId by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var managingLinks by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var links by remember { mutableStateOf(setOf<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val selected = groups.firstOrNull { it.id == selectedId }
    val linked = entries.filter { item -> item.groups.any { it.id == selectedId } }
    val back: () -> Unit = { if (selectedId != null) selectedId = null else close() }
    BackHandler { back() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    BackIcon(back)
                    Text(selected?.name ?: "Groups", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2)
                    IconButton(onClick = { name = selected?.name.orEmpty(); notes = selected?.notes.orEmpty(); editing = true }) {
                        Icon(if (selected == null) NuvoriIcons.Add else NuvoriIcons.Edit, if (selected == null) "Add group" else "Edit group")
                    }
                }
                if (selected == null) {
                    OutlinedTextField(search, { search = it }, label = { Text(stringResource(R.string.find_a_group)) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true)
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item { Text(stringResource(R.string.keep_each_bank_or_service_together_cards), style = MaterialTheme.typography.bodyMedium) }
                        if (groups.isEmpty()) item { Text(stringResource(R.string.tap_to_create_your_first_group)) }
                        items(groups.filter { it.name.contains(search, true) || it.notes.contains(search, true) }, key = { it.id }) { group ->
                            val members = entries.filter { item -> item.groups.any { it.id == group.id } }
                            Card(Modifier.fillMaxWidth().clickable { selectedId = group.id }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(NuvoriIcons.Folder, null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(12.dp))
                                        Text(group.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                        Text(members.size.toString(), color = MaterialTheme.colorScheme.primary)
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        EntryType.entries.forEach { type ->
                                            val count = members.count { it.entry.type == type }
                                            if (count > 0) Text("$count " + type.label(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                    if (group.notes.isNotBlank()) Text(group.notes, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        members.filter { it.entry.type == EntryType.CARD }.take(6).forEach {
                                            Box(Modifier.size(width = 36.dp, height = 18.dp).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(3.dp)).background(Color(it.entry.color), RoundedCornerShape(3.dp)))
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item {
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(stringResource(R.string.linked_entries, linked.size.toString()), style = MaterialTheme.typography.titleMedium)
                                    if (selected.notes.isNotBlank()) Text(selected.notes)
                                    OutlinedButton(onClick = { links = linked.map { it.entry.id }.toSet(); managingLinks = true }) { Text(stringResource(R.string.manage_linked_entries)) }
                                }
                            }
                        }
                        if (linked.isEmpty()) item { Text(stringResource(R.string.link_entries_to_bring_this_group_s_detai)) }
                        EntryType.entries.forEach { type ->
                            val matching = linked.filter { it.entry.type == type }
                            if (matching.isNotEmpty()) {
                                item { SectionTitle(type.label() + " · " + matching.size) }
                                items(matching, key = { it.entry.id }) { item -> GroupEntryDetails(item, copy, authenticate) { openEntry(item.entry.id) } }
                            }
                        }
                    }
                    HorizontalDivider()
                    Surface(tonalElevation = 8.dp) {
                        DeleteButton(onClick = { confirmDelete = true }, label = stringResource(R.string.delete_group),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).heightIn(min = 48.dp))
                    }
            }
        }
    }
    if (editing) AlertDialog(properties = wideDialogProperties, onDismissRequest = { editing = false },
        title = { Text(if (selected == null) "New group" else "Edit group") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(notes, { notes = it }, label = { Text(stringResource(R.string.group_notes)) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        } },
        confirmButton = { Button(enabled = name.isNotBlank(), onClick = {
            if (selected == null) viewModel.addGroup(name, notes) else viewModel.editGroup(selected, name, notes)
            editing = false
        }) { Text(stringResource(R.string.save)) } }, dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.cancel)) } })
    if (managingLinks && selected != null) AlertDialog(properties = wideDialogProperties, onDismissRequest = { managingLinks = false },
        title = { Text(stringResource(R.string.link_entries)) },
        text = { LazyColumn {
            items(entries, key = { it.entry.id }) { item ->
                Row(Modifier.fillMaxWidth().clickable { links = toggle(links, item.entry.id) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(item.entry.id in links, null)
                    Column { Text(item.entry.title); Text(item.entry.type.label(), style = MaterialTheme.typography.labelSmall) }
                }
            }
        } },
        confirmButton = { Button(onClick = { viewModel.setGroupEntries(selected, links); managingLinks = false }) { Text(stringResource(R.string.save_links)) } },
        dismissButton = { TextButton(onClick = { managingLinks = false }) { Text(stringResource(R.string.cancel)) } })
    if (confirmDelete && selected != null) AlertDialog(properties = wideDialogProperties, onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.delete_2, selected.name.toString())) }, text = { Text(stringResource(R.string.only_this_group_and_its_notes_are_delete)) },
        confirmButton = { DeleteButton(onClick = { viewModel.deleteGroup(selected); selectedId = null; confirmDelete = false }) },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun GroupEntryDetails(
    item: EntryWithDetails,
    copy: (String, String) -> Unit,
    authenticate: (() -> Unit) -> Unit,
    open: () -> Unit
) {
    var revealed by remember(item.entry.id) { mutableStateOf(setOf<String>()) }
    val entry = item.entry

    if (entry.type == EntryType.CARD) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CardFace(
                    entry,
                    Modifier.widthIn(max = 560.dp).fillMaxWidth().aspectRatio(CARD_ASPECT_RATIO),
                    copy,
                    authenticate
                ) { open() }
            }
            if (entry.notes.isNotBlank()) PlainRow(stringResource(R.string.notes), entry.notes)
            if (entry.tags.isNotBlank()) PlainRow(stringResource(R.string.tags), entry.tags)
            TextButton(onClick = open, modifier = Modifier.align(Alignment.End).height(44.dp)) { Text(stringResource(R.string.open_full_details)) }
        }
        return
    }

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(entry.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            when (entry.type) {
                EntryType.PASSWORD -> {
                    PlainRow(stringResource(R.string.username), entry.primaryValue, copy)
                    SecretRow(stringResource(R.string.password), entry.secondaryValue, "password" in revealed, { revealed = toggle(revealed, "password") }, copy)
                }
                EntryType.QUESTION -> {
                    PlainRow(stringResource(R.string.question), entry.primaryValue)
                    SecretRow(stringResource(R.string.answer), entry.secondaryValue, "answer" in revealed, { revealed = toggle(revealed, "answer") }, copy)
                }
                EntryType.NOTE -> PlainRow(stringResource(R.string.contents), entry.notes)
                EntryType.AUTOFILL -> entry.autofillProfile()?.let { profile ->
                    listOf("Name" to profile.name, "Email" to profile.email, "Mobile number" to profile.phone,
                        "Address line 1" to profile.address1, "Address line 2" to profile.address2,
                        "Flat or unit" to profile.unit, "City" to profile.city, "State" to profile.state,
                        "PIN or postal code" to profile.postalCode, "Country" to profile.country)
                        .filter { it.second.isNotBlank() }.forEach { (label, value) -> PlainRow(label, value, copy) }
                }
                EntryType.AUTHENTICATOR -> CodeTile(entry, copy, open = null)
                EntryType.CARD -> Unit
            }
            if (entry.type != EntryType.NOTE && entry.notes.isNotBlank()) PlainRow(stringResource(R.string.notes), entry.notes)
            if (entry.tags.isNotBlank()) PlainRow(stringResource(R.string.tags), entry.tags)
            if (item.photos.isNotEmpty()) Text("${item.photos.size} ${if (item.photos.size == 1) "photo" else "photos"}", color = MaterialTheme.colorScheme.primary)
            TextButton(onClick = open, modifier = Modifier.align(Alignment.End).height(44.dp)) { Text(stringResource(R.string.open_full_details)) }
        }
    }
}

@Composable
private fun SecurityChoices(title: String, explanation: String, selected: Long, choices: List<Pair<Long, String>>,
    footnote: String? = null, onSelect: (Long) -> Unit) {
    SettingsSection(title, description = explanation) {
        Column(Modifier.fillMaxWidth().selectableGroup()) {
            choices.forEach { (value, label) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected == value, role = Role.RadioButton, onClick = { onSelect(value) }), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = selected == value, onClick = null)
                    Text(label, Modifier.padding(start = 12.dp))
                }
            }
        }
        if (footnote != null) Text(footnote, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun SettingsDialog(viewModel: VaultViewModel, initialImportChoice: FirstRunChoice? = null,
    copyPairingLink: (String) -> Unit = {}, initialPage: String? = null, openPasswordHealth: (() -> Unit)? = null,
    close: () -> Unit) {
    val passkeys by viewModel.passkeys.collectAsStateWithLifecycle()
    val pairedDevices by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val savedAuthenticatorEntries by viewModel.entries.collectAsStateWithLifecycle()
    val passkeyTransfer by viewModel.passkeyTransferPreview.collectAsStateWithLifecycle()
    val passwordDuplicateReview by viewModel.passwordDuplicateReview.collectAsStateWithLifecycle()
    var deletePasskey by remember { mutableStateOf<com.privatevault.app.data.PasskeySummary?>(null) }
    var confirmPasswordDuplicateDelete by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf<String?>(when (initialImportChoice) {
        FirstRunChoice.JOIN, FirstRunChoice.FROM_PC -> "Android devices"
        FirstRunChoice.RESTORE, FirstRunChoice.BROWSER_IMPORT -> "Backup and import"
        else -> initialPage
    }) }
    var pendingInterval by remember { mutableStateOf<Long?>(null) }
    var authenticatorPages by remember { mutableStateOf<Map<Int, com.privatevault.app.security.AuthenticatorTransferPage>>(emptyMap()) }
    var authenticatorBatchId by remember { mutableIntStateOf(0) }
    var authenticatorScanner by remember { mutableStateOf(false) }
    var authenticatorError by remember { mutableStateOf<String?>(null) }
    // Accounts of a file or QR that had none to import, listed with why under the error.
    var authenticatorSkipped by remember { mutableStateOf<List<com.privatevault.app.security.SkippedCode>>(emptyList()) }
    var oneAuthUri by remember { mutableStateOf<Uri?>(null) }
    var oneAuthPassword by remember { mutableStateOf("") }
    val hubScroll = rememberSaveable(saver = androidx.compose.foundation.ScrollState.Saver) { androidx.compose.foundation.ScrollState(0) }
    val subpageScroll = remember(page) { androidx.compose.foundation.ScrollState(0) }
    val pageScroll = if (page == null) hubScroll else subpageScroll
    // Shared-axis motion between the hub and its pages: forward into a page, back to the hub.
    val pageMotion = remember { androidx.compose.animation.core.Animatable(1f) }
    var pageDirection by remember { mutableFloatStateOf(1f) }
    var shownPage by remember { mutableStateOf(page) }
    val settingsReduceMotion = rememberReduceMotion()
    LaunchedEffect(page) {
        if (page != shownPage) {
            pageDirection = if (page == null) -1f else 1f
            shownPage = page
            if (!settingsReduceMotion) {
                pageMotion.snapTo(0f)
                pageMotion.animateTo(1f, androidx.compose.animation.core.tween(NuvoriMotion.SCREEN_MS, easing = NuvoriMotion.EaseOut))
            }
        }
    }
    LaunchedEffect(page) {
        if (page == "Passkeys") viewModel.refreshPasskeys()
        if (page == "Watch codes") viewModel.refreshWatchConnection()
        if (page != "Import authenticator codes") {
            authenticatorPages = emptyMap(); authenticatorError = null; authenticatorSkipped = emptyList()
            oneAuthUri = null; oneAuthPassword = ""
        }
    }
    var showPrivacy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val transferScope = rememberCoroutineScope()
    fun acceptAuthenticatorPage(transfer: com.privatevault.app.security.AuthenticatorTransferPage) {
        authenticatorSkipped = emptyList()
        if (authenticatorPages.isNotEmpty() && (transfer.batchId != authenticatorBatchId || transfer.batchSize != authenticatorPages.values.first().batchSize)) {
            authenticatorError = "This import belongs to a different transfer. Clear the current batch first."
        } else if (authenticatorPages.filterKeys { it != transfer.batchIndex }.values.sumOf { it.accounts.size } + transfer.accounts.size >
            com.privatevault.app.security.MAX_IMPORTED_CODES) {
            authenticatorError = context.getString(R.string.import_codes_too_many)
        } else if (transfer.batchSize == 1 && transfer.accounts.isEmpty()) {
            authenticatorError = context.getString(R.string.import_codes_none_usable)
            authenticatorSkipped = transfer.skipped
        } else {
            authenticatorBatchId = transfer.batchId
            authenticatorPages = authenticatorPages + (transfer.batchIndex to transfer)
            authenticatorError = null
        }
    }
    fun acceptAuthenticatorQr(text: String) {
        runCatching { com.privatevault.app.security.parseAuthenticatorTransferQr(text) }
            .onSuccess(::acceptAuthenticatorPage)
            .onFailure { authenticatorError = "Couldn't read this transfer QR. HOTP and unsupported code formats cannot be imported." }
        authenticatorScanner = false
    }
    val authenticatorPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) authenticatorScanner = true else authenticatorError = "Camera permission is needed to scan a transfer QR."
    }
    fun importAuthenticatorImage(uri: Uri) = transferScope.launch {
        runCatching { readQrImage(context, uri) }.onSuccess(::acceptAuthenticatorQr)
            .onFailure { authenticatorError = "Couldn't read that QR image." }
    }
    val authenticatorImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (viewModel.pickerReturned(PickerAction.AUTHENTICATOR_IMAGE, uri) && uri != null) importAuthenticatorImage(uri)
    }
    suspend fun readAuthenticatorFile(uri: Uri): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)!!.use { input ->
            val output = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            try {
                while (true) {
                    val count = input.read(chunk)
                    if (count < 0) break
                    require(output.size() + count <= 1_048_576)
                    output.write(chunk, 0, count)
                }
                output.toByteArray()
            } finally { chunk.fill(0) }
        }
        try { bytes.toString(Charsets.UTF_8) } finally { bytes.fill(0) }
    }
    fun importAuthenticatorFile(uri: Uri) = transferScope.launch {
        runCatching { readAuthenticatorFile(uri) }.onSuccess { content ->
            if (com.privatevault.app.security.isEncryptedOneAuthExport(content)) oneAuthUri = uri
            else runCatching { com.privatevault.app.security.parseAuthenticatorTransferText(content) }
                .onSuccess(::acceptAuthenticatorPage)
                .onFailure { authenticatorError = context.getString(R.string.import_codes_file_hint) }
        }.onFailure { authenticatorError = "Couldn't read that authenticator export file." }
    }
    val authenticatorFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (viewModel.pickerReturned(PickerAction.AUTHENTICATOR_FILE, uri) && uri != null) importAuthenticatorFile(uri)
    }
    var transferBusy by remember { mutableStateOf(false) }
    val lightMode by viewModel.lightMode.collectAsStateWithLifecycle()
    val nfcEnabled by viewModel.nfcEnabled.collectAsStateWithLifecycle()
    val security by viewModel.securitySettings.collectAsStateWithLifecycle()
    val watchConnection by viewModel.watchConnection.collectAsStateWithLifecycle()
    var action by remember { mutableStateOf<String?>(null) }
    var password by remember { mutableStateOf("") }
    var current by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var replacementConfirm by remember { mutableStateOf("") }
    var pendingBackupPassword by remember { mutableStateOf<CharArray?>(null) }
    // Restore with the Recovery Kit (SPEC 5.3): the key field replaces the password field, and the key goes where the password would.
    var restoreWithKit by remember { mutableStateOf(false) }
    var pendingBackupKit by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { pendingBackupPassword?.fill('\u0000'); pendingBackupPassword = null } }
    LaunchedEffect(passwordDuplicateReview) {
        if (passwordDuplicateReview == null) confirmPasswordDuplicateDelete = false
    }

    // A password typed before the picker never outlives a lock: after unlock, the backup dialog asks again.
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pass = pendingBackupPassword
        pendingBackupPassword = null
        if (viewModel.pickerReturned(PickerAction.EXPORT_BACKUP, uri) && uri != null && pass != null) viewModel.exportBackup(uri, pass)
        else { pass?.fill('\u0000'); viewModel.touch() }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pass = pendingBackupPassword
        pendingBackupPassword = null
        if (viewModel.pickerReturned(PickerAction.RESTORE_BACKUP, uri) && uri != null && pass != null) viewModel.restoreBackup(uri, pass, pendingBackupKit)
        else { pass?.fill('\u0000'); viewModel.touch() }
    }
    val importPasswords = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (viewModel.pickerReturned(PickerAction.IMPORT_PASSWORDS, uri) && uri != null) viewModel.previewPasswordImport(uri) else viewModel.touch()
    }
    // A file chosen while the vault locked continues here after unlock (see VaultViewModel.pickerReturned).
    var resumeBackupUri by remember { mutableStateOf<Uri?>(null) }
    val pendingPick by viewModel.pendingPick.collectAsStateWithLifecycle()
    LaunchedEffect(pendingPick, page) {
        val waiting = pendingPick ?: return@LaunchedEffect
        if (PickerResults.settingsPage(waiting.action) != page) return@LaunchedEffect
        val pick = viewModel.takePendingPick() ?: return@LaunchedEffect
        when (pick.action) {
            PickerAction.EXPORT_BACKUP -> { resumeBackupUri = pick.uri; action = "export" }
            PickerAction.RESTORE_BACKUP -> { resumeBackupUri = pick.uri; action = "restore" }
            PickerAction.IMPORT_PASSWORDS -> viewModel.previewPasswordImport(pick.uri)
            PickerAction.AUTHENTICATOR_IMAGE -> importAuthenticatorImage(pick.uri)
            PickerAction.AUTHENTICATOR_FILE -> importAuthenticatorFile(pick.uri)
            PickerAction.PHOTO, PickerAction.OTHER -> Unit
        }
    }
    val browserImportContent: @Composable () -> Unit = {
        SettingsSection(stringResource(R.string.import_passwords),
            description = stringResource(R.string.choose_a_password_csv_from_a_browser_or)) {
            StatusBanner(kind = StatusKind.WARNING, message = stringResource(R.string.export_files_contain_readable_passwords))
            val chooseExport = {
                viewModel.externalFlowActive = true
                importPasswords.launch(arrayOf("text/*", "application/csv", "application/json", "application/vnd.ms-excel", "application/octet-stream"))
            }
            if (initialImportChoice == FirstRunChoice.BROWSER_IMPORT)
                SettingsPrimaryButton(stringResource(R.string.choose_password_export), onClick = chooseExport, icon = NuvoriIcons.Import)
            else SettingsSecondaryButton(stringResource(R.string.choose_password_export), onClick = chooseExport, icon = NuvoriIcons.Import)
        }
    }

    val back: () -> Unit = {
        if (page == "Confirm interval") { page = "Security"; pendingInterval = null }
        else if (page == CHECK_FOR_UPDATES_PAGE && initialPage != CHECK_FOR_UPDATES_PAGE) page = "About"
        else if (page == null || page == initialPage && initialPage != null) close()
        else page = null
    }
    BackHandler(onBack = back)
      Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
          Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            BackIcon(back)
            Text(settingsPageTitle(page), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).semantics { heading() })
          }
          Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().align(Alignment.CenterHorizontally).weight(1f)
              .graphicsLayer { val v = pageMotion.value; alpha = v; translationX = (1f - v) * NuvoriMotion.SlideDistance.toPx() * pageDirection }
              .verticalScroll(pageScroll).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (page == null) {
                UpdateSettingsCard(viewModel)
                SettingsHub(SettingsHubSummary(
                    backgroundTimeoutMs = security.backgroundTimeoutMs,
                    watchSyncEnabled = security.watchSyncEnabled,
                    passkeys = passkeys.size,
                    lightMode = lightMode,
                    nfcEnabled = nfcEnabled,
                    nfcSupported = viewModel.nfcSupported,
                )) { page = it }
            }
            if (page == "Appearance") {
                SettingsSection(stringResource(R.string.theme), description = stringResource(R.string.choose_how_nuvori_looks_on_this_device)) {
                    SettingsSwitchRow(stringResource(R.string.light_mode), lightMode, { on ->
                        viewModel.setLightMode(on)
                        viewModel.notify(if (on) "Light mode on" else "Dark mode on", StatusKind.SUCCESS)
                    },
                        description = stringResource(R.string.turn_off_for_a_black_background))
                }
                val siteIconContext = androidx.compose.ui.platform.LocalContext.current
                SettingsSection(stringResource(R.string.icons)) {
                    SettingsSwitchRow(stringResource(R.string.website_icons), SiteIconSettings.enabled(siteIconContext), { on ->
                        SiteIconSettings.set(siteIconContext, on)
                    },
                        description = stringResource(R.string.logos_for_popular_sites_are_built_in_ico))
                }
                val storedAppearance by viewModel.appearance.collectAsStateWithLifecycle()
                AppearanceColorSections(storedAppearance.appearance.accent, storedAppearance.appearance.surface,
                    pendingSyncNote = storedAppearance.pendingSync && pairedDevices.any { it.status == com.privatevault.app.sync.MemberStatus.ACTIVE.name }) { accent, surface ->
                    viewModel.setAppearance(accent, surface)
                }
            }
            if (page == "Recently deleted") RecentlyDeletedPage(viewModel)
            if (page == "Sign-ins") SignInMethodsPage(viewModel)
            if (page == "Android devices" && initialImportChoice == FirstRunChoice.FROM_PC) PairPcAfterPhoneGone()
            if (page == "Android devices") DeviceSyncSettings(viewModel, copyPairingLink,
                joiningExisting = initialImportChoice == FirstRunChoice.JOIN)
            if (page == "Help") HelpPage { destination ->
                if (destination == "Vault") close() else page = destination
            }
            if (page == "Passkeys") {
                SettingsSection(stringResource(R.string.set_up_passkeys),
                    description = stringResource(R.string.create_passkeys_from_a_supported_website)) {
                    if (android.os.Build.VERSION.SDK_INT >= 34) {
                        SettingsPrimaryButton(stringResource(R.string.enable_nuvori_for_passwords_and_passkeys), icon = NuvoriIcons.Passkey, onClick = {
                            runCatching { androidx.credentials.CredentialManager.create(context).createSettingsPendingIntent().send() }
                        })
                    } else StatusBanner(kind = StatusKind.INFO,
                        message = stringResource(R.string.creating_and_using_passkeys_requires_and))
                }
                SettingsSection(stringResource(R.string.import_from_another_manager),
                    description = stringResource(R.string.android_will_show_managers_that_support)) {
                    SettingsSecondaryButton(if (transferBusy) "Waiting for password manager…" else "Import passkeys from another manager",
                        icon = NuvoriIcons.Import, enabled = !transferBusy, onClick = {
                            transferBusy = true
                            viewModel.externalFlowActive = true
                            transferScope.launch {
                                try {
                                    val manager = androidx.credentials.providerevents.ProviderEventsManager.create(context)
                                    val request = androidx.credentials.providerevents.transfer.ImportCredentialsRequest(
                                        credentialTypes = setOf(androidx.credentials.providerevents.transfer.CredentialTypes.CREDENTIAL_TYPE_PUBLIC_KEY),
                                        knownExtensions = emptySet()
                                    )
                                    val response = manager.importCredentials(context, request)
                                    // The vault may have locked while the other manager was open: say so.
                                    if (viewModel.externalScreenReturned()) viewModel.previewCredentialTransfer(
                                        response.response.responseJson,
                                        response.callingAppInfo.packageName
                                    )
                                } catch (error: androidx.credentials.providerevents.exception.ImportCredentialsException) {
                                    viewModel.credentialTransferFailed(
                                        error is androidx.credentials.providerevents.exception.ImportCredentialsCancellationException
                                    )
                                } catch (_: Exception) {
                                    viewModel.credentialTransferFailed(false)
                                } finally {
                                    viewModel.externalFlowActive = false
                                    transferBusy = false
                                    viewModel.touch()
                                }
                            }
                        })
                    Text(stringResource(R.string.supports_es256_passkeys_for_websites_and), style = MaterialTheme.typography.bodySmall)
                }
                // Manager view: icon, site and account per passkey, details on tap; then the ledger and the requests.
                val passkeyPage by viewModel.passkeyPage.collectAsStateWithLifecycle()
                SavedPasskeysSection(passkeyPage) { info ->
                    deletePasskey = com.privatevault.app.data.PasskeySummary(info.id, info.rpId, info.username, info.createdAt)
                }
                PasskeyHistorySection(passkeyPage.history, viewModel::clearPasskeyHistory)
                if (android.os.Build.VERSION.SDK_INT >= 34) PasskeySheetSection { viewModel.refreshPasskeys() }
                if (android.os.Build.VERSION.SDK_INT >= 34) PasskeyRequestsSection()
            }
            if (page == "Cards and NFC") SettingsSection(stringResource(R.string.contactless_cards)) {
                NfcPreference(nfcEnabled, viewModel.nfcSupported) { on ->
                    viewModel.setNfcEnabled(on)
                    viewModel.notify(if (on) "NFC card import on" else "NFC card import off", StatusKind.SUCCESS)
                }
            }
            if (page == "Import authenticator codes") {
                SettingsSection(stringResource(R.string.choose_an_export),
                    description = stringResource(R.string.in_google_authenticator_choose_transfer)) {
                    SettingsPrimaryButton(stringResource(R.string.scan_transfer_qr), icon = NuvoriIcons.Scan, onClick = {
                        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) authenticatorScanner = true
                        else authenticatorPermission.launch(android.Manifest.permission.CAMERA)
                    })
                    SettingsSecondaryButton(stringResource(R.string.choose_qr_image), icon = Icons.Outlined.PhotoLibrary,
                        onClick = { viewModel.externalFlowActive = true; authenticatorImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
                    SettingsSecondaryButton(stringResource(R.string.choose_oneauth_json_or_totp_text_file), icon = Icons.Outlined.Description,
                        onClick = { viewModel.externalFlowActive = true; authenticatorFile.launch(arrayOf("application/json", "text/plain", "text/*", "application/octet-stream")) })
                    Text(stringResource(R.string.you_can_also_scan_a_standard_totp_setup), style = MaterialTheme.typography.bodySmall)
                    StatusBanner(kind = StatusKind.WARNING, message = stringResource(R.string.plaintext_totp_files_contain_readable_se))
                    authenticatorError?.let { StatusBanner(kind = StatusKind.ERROR, message = it) }
                    SkippedCodesList(authenticatorSkipped)
                }
                if (authenticatorPages.isNotEmpty()) {
                    val expected = authenticatorPages.values.first().batchSize
                    // A file or single QR is one complete batch: "1 of 1 QR page scanned" would be wrong for a file.
                    SettingsSection(if (expected == 1) "Accounts to import" else "${authenticatorPages.size} of $expected QR pages scanned") {
                        val accounts = authenticatorPages.toSortedMap().values.flatMap { it.accounts }
                        val statuses = remember(authenticatorPages, savedAuthenticatorEntries) {
                            com.privatevault.app.security.authenticatorImportStatuses(savedAuthenticatorEntries.map { it.entry }, accounts)
                        }
                        // Up to 1,000 codes: list the first 200, then a count, so the page stays quick.
                        accounts.zip(statuses).take(200).forEach { (account, status) ->
                            val label = when (status) {
                                com.privatevault.app.security.AuthenticatorImportStatus.NEW -> "New"
                                com.privatevault.app.security.AuthenticatorImportStatus.ALREADY_SAVED -> "Already saved"
                                com.privatevault.app.security.AuthenticatorImportStatus.CONFLICT -> "Different setup key, skipped"
                            }
                            Text("${account.issuer.ifBlank { account.account }} · ${account.account} · $label")
                        }
                        ImportCodesFooter(accounts.size - 200, authenticatorPages.values.flatMap { it.skipped })
                        if (authenticatorPages.size < expected)
                            StatusBanner(kind = StatusKind.INFO, message = stringResource(R.string.scan_the_remaining_qr_pages_to_continue))
                        Text(stringResource(R.string.review_these_accounts_before_saving_impo), style = MaterialTheme.typography.bodySmall)
                        SettingsPrimaryButton(stringResource(R.string.import_codes), icon = NuvoriIcons.Check, enabled = authenticatorPages.size == expected && accounts.isNotEmpty(), onClick = {
                            viewModel.importAuthenticatorAccounts(accounts)
                            authenticatorPages = emptyMap()
                        })
                        TextButton(onClick = { authenticatorPages = emptyMap(); authenticatorError = null },
                            modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.clear_scanned_pages)) }
                    }
                }
            }
            if (page == "Autofill and codes") {
                AutofillPreference(viewModel::refreshAutofillCopy,
                    onUsageCleared = { viewModel.notify("Most used cleared. Counting starts again.", StatusKind.SUCCESS) })
                SettingsSection(stringResource(R.string.quick_copy_tile),
                    description = stringResource(R.string.copy_passwords_codes_card_details_and_se)) {
                    SettingsSecondaryButton(stringResource(R.string.add_quick_copy_tile), icon = Icons.Outlined.AppShortcut,
                        onClick = { requestVaultCodesTile(context) })
                }
                SettingsSection(stringResource(R.string.suggested_codes),
                    description = stringResource(R.string.when_you_open_the_tile_nuvori_can_put_co)) {
                    CodeAppDetectionPreference()
                }
            }
            if (page == "Watch codes") {
                SettingsSection(stringResource(R.string.codes_on_your_watch),
                    description = stringResource(R.string.install_nuvori_on_the_watch_and_connect)) {
                    val watches = watchConnection.names
                    val lastSent = com.privatevault.app.watch.WatchDisplay.syncedLabel(System.currentTimeMillis(),
                        watchConnection.lastSentAt, prefix = "Last update sent")
                    if (security.watchSyncEnabled) when {
                        watches == null -> StatusBanner(kind = StatusKind.INFO, title = stringResource(R.string.watch_sync_is_on),
                            message = listOfNotNull("Codes are sent after you add, edit, or delete one.", lastSent?.let { "$it." }).joinToString(" "))
                        watches.isEmpty() -> StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.no_watch_connected_right_now),
                            message = listOfNotNull("Codes reach your watch when it reconnects to this phone.", lastSent?.let { "$it." }).joinToString(" "))
                        else -> StatusBanner(kind = StatusKind.SUCCESS, title = stringResource(R.string.connected_to, (watches.joinToString()).toString()),
                            message = listOfNotNull("Codes are sent after you add, edit, or delete one.", lastSent?.let { "$it." }).joinToString(" "))
                    }
                    else StatusBanner(kind = StatusKind.INFO, title = stringResource(R.string.watch_sync_is_off),
                        message = if (!watches.isNullOrEmpty()) "${watches.joinToString()} is connected. Connect it to see your authenticator codes there."
                            else "Connect a Wear OS watch to see your authenticator codes there.")
                    SettingsPrimaryButton(if (security.watchSyncEnabled) "Sync codes now" else "Connect watch and sync codes",
                        icon = Icons.Outlined.Watch, onClick = viewModel::connectWatch)
                    if (security.watchSyncEnabled) {
                        if (watchConnection.legacyKey) Text(stringResource(R.string.tap_sync_codes_now_once_with_the_watch_c),
                            style = MaterialTheme.typography.bodySmall)
                        SettingsDangerButton(stringResource(R.string.remove_codes_from_watch), icon = Icons.Outlined.DeleteOutline,
                            onClick = viewModel::removeWatchCodes)
                        Text(stringResource(R.string.a_disconnected_watch_keeps_its_current_c), style = MaterialTheme.typography.bodySmall)
                    }
                }
                SettingsSection(stringResource(R.string.how_watch_sync_works)) {
                    Text(stringResource(R.string.nuvori_sends_updated_accounts_after_you), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.on_the_watch_tap_a_code_to_show_it_full), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.sync_may_use_google_s_encrypted_wear_os), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (page == "Backup and import") {
                val restoreFirst = initialImportChoice == FirstRunChoice.RESTORE
                if (restoreFirst) StatusBanner(kind = StatusKind.INFO,
                    message = stringResource(R.string.next_restore_your_backup_find_it_in_goog))
                if (initialImportChoice == FirstRunChoice.BROWSER_IMPORT) {
                    StatusBanner(kind = StatusKind.INFO,
                        message = stringResource(R.string.next_choose_a_password_csv_or_an_unencry))
                    browserImportContent()
                }
                if (restoreFirst) DriveRestoreSection(viewModel, primary = true)
                else DriveBackupCard(viewModel)
                SettingsSection(stringResource(R.string.encrypted_backup),
                    description = stringResource(R.string.save_your_vault_to_a_pvault_file_protect)) {
                    (if (restoreFirst) listOf("restore", "export") else listOf("export", "restore")).forEach { kind ->
                        val isExport = kind == "export"
                        val label = if (isExport) "Export encrypted backup" else "Restore encrypted backup"
                        val icon = if (isExport) NuvoriIcons.Upload else NuvoriIcons.History
                        if (isExport != restoreFirst) SettingsPrimaryButton(label, icon = icon, onClick = { action = kind })
                        else SettingsSecondaryButton(label, icon = icon, onClick = { action = kind })
                    }
                    Text(stringResource(R.string.a_cloud_file_provider_may_upload_an_encr), style = MaterialTheme.typography.bodySmall)
                }
                if (restoreFirst) DriveBackupCard(viewModel)
                else DriveRestoreSection(viewModel, primary = false)
                if (initialImportChoice != FirstRunChoice.BROWSER_IMPORT) browserImportContent()
                PlainExportSection(viewModel)
                SettingsSection(stringResource(R.string.exact_duplicate_passwords),
                    description = stringResource(R.string.find_password_entries_whose_saved_fields)) {
                    SettingsSecondaryButton(stringResource(R.string.check_for_exact_duplicates), icon = NuvoriIcons.Copy,
                        onClick = viewModel::checkPasswordDuplicates)
                }
                openPasswordHealth?.let { PasswordHealthSettingsSection(it) }
            }
            if (page == "Security") {
                SettingsPrimaryButton(stringResource(R.string.lock_now), icon = NuvoriIcons.Lock,
                    onClick = { viewModel.notify("Vault locked", StatusKind.NEUTRAL); viewModel.lock(LockReason.MANUAL); close() })
                SecurityChoices(stringResource(R.string.auto_lock_after_leaving_the_app), stringResource(R.string.the_vault_locks_after_you_switch_apps_sc),
                    security.backgroundTimeoutMs, backgroundLockChoices, onSelect = viewModel::setBackgroundTimeout)
                SecurityChoices(stringResource(R.string.auto_lock_after_inactivity_while_open), stringResource(R.string.the_countdown_starts_after_your_last_int),
                    security.inactivityTimeoutMs, listOf(60_000L to "1 minute", 300_000L to "5 minutes", 900_000L to "15 minutes", 1_800_000L to "30 minutes"),
                    onSelect = viewModel::setInactivityTimeout)
                SecurityChoices(stringResource(R.string.require_the_master_password_again), stringResource(R.string.how_often_nuvori_asks_for_your_master_pa),
                    security.masterPasswordIntervalMs, listOf(0L to "Every unlock", 86_400_000L to "After 1 day", 604_800_000L to "After 1 week"),
                    footnote = stringResource(R.string.changing_this_ends_the_current_fingerpri)) { value ->
                    if (value >= 604_800_000L) { pendingInterval = value; page = "Confirm interval" }
                    else viewModel.setMasterPasswordInterval(value)
                }
                val hasPairedDevices = pairedDevices.any { it.status == com.privatevault.app.sync.MemberStatus.ACTIVE.name }
                // While paired, Change master password follows the group's rules (VaultViewModel.changePassword): the
                // managing phone changes the shared password and the other devices switch to it; any other device is
                // told which device can. The same check decides what Forgot it? offers.
                var group by remember(hasPairedDevices) { mutableStateOf<ForgotPasswordCheck?>(null) }
                LaunchedEffect(hasPairedDevices) { if (hasPairedDevices) group = viewModel.forgotPasswordCheck() }
                val canChange = canChangeMasterPassword(hasPairedDevices, group?.role)
                SettingsSection(stringResource(R.string.master_password), description = stringResource(R.string.existing_backup_files_keep_their_origina)) {
                    if (hasPairedDevices) when (group?.role) {
                        null -> Text(stringResource(R.string.forgot_password_checking), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        ForgotPasswordRole.MANAGING, ForgotPasswordRole.ALONE -> StatusBanner(kind = StatusKind.INFO,
                            message = stringResource(R.string.change_password_managing))
                        ForgotPasswordRole.NOT_MANAGING -> StatusBanner(kind = StatusKind.WARNING,
                            message = group?.detail?.let { stringResource(R.string.change_password_other_device, it) }
                                ?: stringResource(R.string.change_password_other_device_unnamed))
                        ForgotPasswordRole.WAITING -> StatusBanner(kind = StatusKind.WARNING,
                            message = group?.detail ?: stringResource(R.string.forgot_password_check_failed))
                    }
                    SettingsSecondaryButton(stringResource(R.string.change_master_password), icon = NuvoriIcons.Password, enabled = canChange,
                        onClick = { action = "password" })
                    if (hasPairedDevices) {
                        TextButton(onClick = { action = "forgot" }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.forgot_password_title))
                        }
                        Text(stringResource(R.string.forgot_password_paired_note), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                RecoveryKitSection(viewModel)
            }
            if (page == "Confirm interval") {
                SettingsSection(stringResource(R.string.ask_for_the_master_password_less_often)) {
                    StatusBanner(kind = StatusKind.WARNING,
                        message = stringResource(R.string.you_ll_type_your_master_password_less_of))
                    if (pendingInterval == 604_800_000L) StatusBanner(kind = StatusKind.WARNING,
                        message = stringResource(R.string.for_up_to_7_days_anyone_whose_fingerprin))
                    SettingsPrimaryButton(stringResource(R.string.confirm), onClick = { pendingInterval?.let(viewModel::setMasterPasswordInterval); pendingInterval = null; page = "Security" })
                    SettingsSecondaryButton(stringResource(R.string.cancel), onClick = { pendingInterval = null; page = "Security" })
                }
            }
            if (page == "About") {
                SettingsSection(stringResource(R.string.nuvori_2)) {
                    Text(stringResource(R.string.yours_by_design), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.your_vault_is_encrypted_on_this_device_t))
                    TextButton(onClick = { showPrivacy = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.privacy_policy)) }
                }
                CheckForUpdatesRow { page = CHECK_FOR_UPDATES_PAGE }
            }
            if (page == CHECK_FOR_UPDATES_PAGE) CheckForUpdatesPage(viewModel)
          }
        }
      }

    if (showPrivacy) PrivacyPolicyDialog { showPrivacy = false }
    passwordDuplicateReview?.let { review ->
        val allIds = review.groups.flatMap { it.duplicates }.mapTo(linkedSetOf()) { it.entry.id }
        val allSelected = allIds.isNotEmpty() && review.selectedIds == allIds
        if (confirmPasswordDuplicateDelete) {
            AlertDialog(
                onDismissRequest = { confirmPasswordDuplicateDelete = false },
                title = { Text(stringResource(R.string.delete_selected_duplicates)) },
                text = { Text("Delete ${review.selectedIds.size} selected password ${if (review.selectedIds.size == 1) "duplicate" else "duplicates"}? The oldest matching copy in each set will remain. This cannot be undone, although older backups may still contain deleted copies.") },
                confirmButton = { DeleteButton(onClick = {
                    viewModel.deleteSelectedPasswordDuplicates()
                    confirmPasswordDuplicateDelete = false
                }, label = stringResource(R.string.delete_selected)) },
                dismissButton = { TextButton(onClick = { confirmPasswordDuplicateDelete = false }) { Text(stringResource(R.string.back)) } }
            )
        } else {
            AlertDialog(
                modifier = wideDialogModifier,
                properties = wideDialogProperties,
                onDismissRequest = viewModel::cancelPasswordDuplicateReview,
                title = { Text(stringResource(R.string.review_exact_duplicates)) },
                text = {
                    LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            Text("Found ${review.duplicateCount} removable ${if (review.duplicateCount == 1) "copy" else "copies"} in ${review.groups.size} matching ${if (review.groups.size == 1) "set" else "sets"}. Nothing is selected by default.")
                        }
                        item {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .toggleable(value = allSelected, role = Role.Checkbox,
                                        onValueChange = viewModel::setAllPasswordDuplicatesSelected),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = allSelected, onCheckedChange = null)
                                Text(if (review.selectedIds.isEmpty()) "Select all duplicates" else "Select all duplicates (${review.selectedIds.size} selected)")
                            }
                        }
                        items(review.groups, key = { it.keeper.entry.id }) { group ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(group.keeper.entry.title, style = MaterialTheme.typography.titleMedium)
                                    if (group.keeper.entry.primaryValue.isNotBlank()) Text(group.keeper.entry.primaryValue)
                                    if (group.keeper.entry.tertiaryValue.isNotBlank()) Text(group.keeper.entry.tertiaryValue,
                                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(stringResource(R.string.oldest_copy_kept_all_saved_fields_and_re),
                                        style = MaterialTheme.typography.bodySmall)
                                    group.duplicates.forEachIndexed { index, item ->
                                        val selected = item.entry.id in review.selectedIds
                                        Row(
                                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                                .toggleable(value = selected, role = Role.Checkbox,
                                                    onValueChange = { viewModel.setPasswordDuplicateSelected(item.entry.id, it) }),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(checked = selected, onCheckedChange = null)
                                            Text(stringResource(R.string.delete_duplicate_copy, (index + 1).toString()))
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { DeleteButton(
                    onClick = { confirmPasswordDuplicateDelete = true },
                    enabled = review.selectedIds.isNotEmpty(),
                    label = stringResource(R.string.delete_selected)
                ) },
                dismissButton = { TextButton(onClick = viewModel::cancelPasswordDuplicateReview) { Text(stringResource(R.string.cancel)) } }
            )
        }
    }
    deletePasskey?.let { key ->
        AlertDialog(onDismissRequest = { deletePasskey = null }, title = { Text(stringResource(R.string.delete_passkey_2)) },
            text = { Text(stringResource(R.string.passkey_trash_delete_message, key.username, key.rpId,
                com.privatevault.app.sync.PasskeyTrashRules.DAYS)) },
            confirmButton = { DeleteButton(onClick = { viewModel.deletePasskey(key.id); deletePasskey = null }) },
            dismissButton = { TextButton(onClick = { deletePasskey = null }) { Text(stringResource(R.string.cancel)) } })
    }
    passkeyTransfer?.let { preview ->
        val newCount = preview.items.count { it.status == PasskeyTransferStatus.NEW }
        val savedCount = preview.items.count { it.status == PasskeyTransferStatus.ALREADY_SAVED }
        val conflictCount = preview.items.count { it.status == PasskeyTransferStatus.CONFLICT }
        AlertDialog(
            onDismissRequest = viewModel::cancelCredentialTransfer,
            title = { Text(stringResource(R.string.import_passkeys_from, preview.exporter.toString())) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Text(stringResource(R.string.new_already_saved_conflicts, newCount.toString(), savedCount.toString(), conflictCount.toString()))
                        Text(preview.sourcePackage, style = MaterialTheme.typography.bodySmall)
                    }
                    if (preview.unsupported > 0) item {
                        Text(if (preview.unsupported == 1) "1 passkey uses a key type Nuvori can't use. It will not be imported."
                            else "${preview.unsupported} passkeys use a key type Nuvori can't use. They will not be imported.")
                    }
                    if (preview.extensionDataDropped > 0) item {
                        Text((if (preview.extensionDataDropped == 1) "1 passkey also has" else "${preview.extensionDataDropped} passkeys also have") +
                            " extra data, such as a PRF secret that a few sites use for encryption. Nuvori imports them for signing in " +
                            "but does not keep that data. Those sites may ask for another way to unlock.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    items(preview.items, key = { it.id }) { item ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(item.rpId, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.username, style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(when (item.status) {
                                PasskeyTransferStatus.NEW -> "New"
                                PasskeyTransferStatus.ALREADY_SAVED -> "Already saved"
                                PasskeyTransferStatus.CONFLICT -> "Conflict"
                            }, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if (conflictCount > 0) item {
                        Text(stringResource(R.string.a_conflicting_credential_id_cannot_be_ov), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(enabled = conflictCount == 0 && preview.items.isNotEmpty(),
                    onClick = viewModel::confirmCredentialTransfer) { Text(stringResource(R.string.import_action)) }
            },
            dismissButton = { TextButton(onClick = viewModel::cancelCredentialTransfer) { Text(stringResource(R.string.cancel)) } }
        )
    }
    if (action == "export" || action == "restore") AlertDialog(
        modifier = wideDialogModifier,
        properties = wideDialogProperties,
        onDismissRequest = { action = null; password = ""; resumeBackupUri = null; restoreWithKit = false },
        title = { Text(if (action == "export") "Protect backup" else "Restore a backup") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (resumeBackupUri != null) StatusBanner(kind = StatusKind.INFO, message = if (action == "export")
                "The vault locked while you chose where to save. Enter the password again to finish the backup."
                else "The vault locked while you chose the backup. Enter its password again to continue.")
            val withKit = action == "restore" && restoreWithKit
            Text(when {
                action == "export" -> "This backup will always require the current master password."
                withKit -> stringResource(R.string.recovery_kit_restore_body)
                else -> "Enter the password the backup was made with. You'll see what it holds before anything is replaced."
            })
            if (action == "export") RecoveryKitExportNote(viewModel)
            else RecoveryKitRestoreSwitch(restoreWithKit) { restoreWithKit = it; password = "" }
            if (withKit) RecoveryKitKeyField(password, { password = it })
            else SecretField(if (action == "export") "Current master password" else "Backup password", password) { password = it }
        } },
        confirmButton = { Button(onClick = {
            val resume = resumeBackupUri
            resumeBackupUri = null
            val withKit = action == "restore" && restoreWithKit
            restoreWithKit = false
            if (resume != null) {
                // The file was chosen before the vault locked.
                val pass = password.toCharArray(); password = ""
                if (action == "export") viewModel.exportBackup(resume, pass) else viewModel.restoreBackup(resume, pass, withKit)
            } else {
                pendingBackupPassword = password.toCharArray(); password = ""
                pendingBackupKit = withKit
                viewModel.externalFlowActive = true
                if (action == "export") export.launch("nuvori.pvault") else restore.launch(arrayOf("application/octet-stream", "application/zip", "*/*"))
            }
            action = null
        }, enabled = if (action == "restore" && restoreWithKit) recoveryKitTypingReady(password) else password.isNotEmpty()) { Text(when {
            resumeBackupUri != null && action == "export" -> "Save backup"
            resumeBackupUri != null -> "Check backup"
            action == "export" -> "Choose location"
            else -> "Choose backup"
        }) } },
        dismissButton = { TextButton(onClick = { action = null; password = ""; resumeBackupUri = null; restoreWithKit = false }) { Text(stringResource(R.string.cancel)) } }
    )

    if (action == "forgot") ForgotMasterPasswordDialog(viewModel, onClose = { action = null })
    if (action == "password") {
        val clearPasswordFields = { current = ""; replacement = ""; replacementConfirm = ""; action = null }
        val mismatch = replacementConfirm.isNotEmpty() && replacement != replacementConfirm
        val strength = rememberMasterPasswordCheck(replacement, remember { viewModel.masterPasswordContext() })
        val canChange = current.isNotEmpty() && replacement.length >= PasswordCrypto.MIN_PASSWORD_LENGTH && replacement == replacementConfirm &&
            strength.acceptable
        val submit = {
            if (canChange) {
                viewModel.changePassword(current.toCharArray(), replacement.toCharArray())
                clearPasswordFields()
            }
        }
        AlertDialog(
            modifier = wideDialogModifier,
            properties = wideDialogProperties,
            onDismissRequest = clearPasswordFields, title = { Text(stringResource(R.string.change_master_password)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SecretField(stringResource(R.string.current_password), current) { current = it }
                SecretField(stringResource(R.string.new_password), replacement, supporting = strength.hint) { replacement = it }
                SecretField(stringResource(R.string.confirm_new_password), replacementConfirm,
                    error = if (mismatch) "Passwords don't match." else null, onDone = submit) { replacementConfirm = it }
                StatusBanner(kind = StatusKind.WARNING,
                    message = stringResource(R.string.nuvori_can_t_reset_this_password_if_you))
                Text(stringResource(R.string.backup_files_you_saved_yourself_still_op), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { clearPasswordFields(); action = "forgot" }) { Text(stringResource(R.string.forgot_password_change_link)) }
            } },
            confirmButton = { Button(onClick = submit, enabled = canChange) { Text(stringResource(R.string.change_password)) } },
            dismissButton = { TextButton(onClick = clearPasswordFields) { Text(stringResource(R.string.cancel)) } }
        )
    }
    oneAuthUri?.let { uri ->
        AlertDialog(
            modifier = wideDialogModifier,
            properties = wideDialogProperties,
            onDismissRequest = { oneAuthUri = null; oneAuthPassword = "" },
            title = { Text(stringResource(R.string.unlock_oneauth_export)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.enter_the_password_you_set_when_you_expo))
                SecretField(stringResource(R.string.export_password), oneAuthPassword) { oneAuthPassword = it }
            } },
            confirmButton = { Button(enabled = oneAuthPassword.isNotEmpty(), onClick = {
                val pass = oneAuthPassword.toCharArray()
                oneAuthPassword = ""
                oneAuthUri = null
                transferScope.launch {
                    try {
                        val transfer = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            com.privatevault.app.security.parseEncryptedOneAuthExport(readAuthenticatorFile(uri), pass)
                        }
                        acceptAuthenticatorPage(transfer)
                    } catch (_: Exception) {
                        authenticatorError = "Couldn't decrypt this OneAuth export. Check its password and format."
                    } finally { pass.fill('\u0000') }
                }
            }) { Text(stringResource(R.string.review_codes)) } },
            dismissButton = { TextButton(onClick = { oneAuthUri = null; oneAuthPassword = "" }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    if (authenticatorScanner) QrScanner(::acceptAuthenticatorQr, { authenticatorScanner = false },
        stringResource(R.string.scan_authenticator_transfer_qr), stringResource(R.string.scan_every_page_from_google_authenticato))
}

@Composable
internal fun SecretField(label: String, value: String, error: String? = null, supporting: String? = null,
    onDone: (() -> Unit)? = null, onValue: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    val name = label.replaceFirstChar { it.lowercase() }
    val helper = error ?: supporting
    OutlinedTextField(
        value, onValue, label = { Text(label) }, singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(if (visible) NuvoriIcons.EyeOff else NuvoriIcons.Eye,
                    contentDescription = if (visible) "Hide $name" else "Show $name")
            }
        },
        isError = error != null,
        supportingText = if (helper != null) { { Text(helper) } } else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = Modifier.fillMaxWidth()
    )
}

/** A field label inside a sentence ("Copy card number"); acronyms such as "CVV" keep their capitals. */
private fun spokenLabel(label: String): String =
    if (label.length > 1 && label.all { it.isUpperCase() }) label else label.lowercase(Locale.ROOT)

/** Settings pages keep their internal names; a few show the name shared with Windows. */
private fun settingsPageTitle(page: String?): String = when (page) {
    null -> "Settings"
    "Android devices" -> "Devices & sync"
    else -> page
}

private fun EntryType.label() = when (this) { EntryType.CARD -> "card"; EntryType.QUESTION -> "security question"; EntryType.PASSWORD -> "password"; EntryType.NOTE -> "note"; EntryType.AUTHENTICATOR -> "authenticator"; EntryType.AUTOFILL -> "autofill profile" }
private fun CardKind.label() = when (this) { CardKind.CREDIT -> "Credit"; CardKind.DEBIT -> "Debit" }
private val wideDialogModifier = Modifier.imePadding().widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp)
private val wideDialogProperties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)
internal data class CardColor(val name: String, val value: Long)
// Selected from https://colorhunt.co/palettes/retro, with pure white added.
internal val cardColors = listOf(
    CardColor("White", 0xFFFFFFFFL),
    CardColor("Cream", 0xFFF5EBDDL),
    CardColor("Coral", 0xFFF2765EL),
    CardColor("Denim", 0xFF315B8CL),
    CardColor("Cocoa", 0xFF413333L),
    CardColor("Salmon", 0xFFFF7F50L),
    CardColor("Gold", 0xFFFFD166L),
    CardColor("Mint", 0xFF06D6A0L),
    CardColor("Ocean", 0xFF118AB2L),
    CardColor("Lilac", 0xFF9564DDL),
    CardColor("Lemon", 0xFFE4DA72L),
    CardColor("Pearl", 0xFFEEEEEEL),
    CardColor("Plum", 0xFF722F99L),
    CardColor("Silver", 0xFFC5C1C1L),
    CardColor("Sand", 0xFFFEE7C8L),
    CardColor("Rose", 0xFFFF9292L),
    CardColor("Vermilion", 0xFFDF301CL),
    CardColor("Amber", 0xFFFF9100L),
    CardColor("Ivory", 0xFFFFF1D1L),
    CardColor("Aqua", 0xFF00B7CDL),
    CardColor("Azure", 0xFF007DCCL),
    CardColor("Saffron", 0xFFFFB900L),
    CardColor("Berry", 0xFFD10056L),
    CardColor("Honey", 0xFFFFEA93L),
    CardColor("Moss", 0xFF8DB355L),
    CardColor("Midnight", 0xFF0B1849L),
    CardColor("Forest", 0xFF124D1CL),
    CardColor("Mustard", 0xFFE4B028L),
    CardColor("Linen", 0xFFEBEDE3L),
    CardColor("Teal", 0xFF215E61L),
    CardColor("Black", 0xFF000000L),
    CardColor("Charcoal", 0xFF202020L),
    CardColor("Graphite", 0xFF484848L),
    CardColor("Gray", 0xFF808080L)
)

internal fun colorsByUsage(counts: Map<Long, Int>): List<CardColor> =
    cardColors.sortedBy { counts[it.value] ?: 0 }

private fun cardInk(background: Color): Color = inkFor(background)

@Composable
private fun NfcPreference(enabled: Boolean, supported: Boolean, change: (Boolean) -> Unit) {
    SettingsSwitchRow(stringResource(R.string.nfc_card_import), enabled, change, enabled = supported,
        description = if (supported) "Optional. Off means no card scanning. When on, tap the NFC icon in the Card label field. No CVV or payments."
            else "This phone has no NFC reader. You can still enter cards manually.")
}
private const val CARD_ASPECT_RATIO = 1.586f

/** One line of card text that shrinks (to 60 %) instead of clipping on a narrow card or with large font. */
@Composable
private fun FittedCardText(text: String, modifier: Modifier, fontSize: androidx.compose.ui.unit.TextUnit,
    letterSpacing: androidx.compose.ui.unit.TextUnit, fontWeight: FontWeight) {
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    var scale by remember(text, config.fontScale, config.screenWidthDp) { androidx.compose.runtime.mutableFloatStateOf(1f) }
    Text(text, modifier, fontSize = fontSize * scale, letterSpacing = letterSpacing * scale, fontWeight = fontWeight,
        maxLines = 1, softWrap = false, onTextLayout = { if (it.hasVisualOverflow && scale > 0.6f) scale -= 0.05f })
}
private fun maskCard(number: String): String {
    val digits = number.filter(Char::isDigit)
    return if (digits.length <= 4) "•••• ${digits}" else "•••• •••• •••• ${digits.takeLast(4)}"
}
private fun formatCardNumber(number: String): String {
    val digits = number.filter(Char::isDigit)
    return if (digits.isBlank()) "Card number" else digits.chunked(4).joinToString(" ")
}
private fun <T> toggle(values: Set<T>, value: T): Set<T> = if (value in values) values - value else values + value

internal fun searchableText(item: EntryWithDetails): String = buildString {
    append(item.entry.title)
    append(' ')
    append(item.entry.tags)
    append(' ')
    append(item.entry.notes)
    append(' ')
    when (item.entry.type) {
        EntryType.CARD -> { append(item.entry.secondaryValue); append(' '); append(item.entry.tertiaryValue); append(' '); append(item.entry.network); append(' '); append(item.entry.primaryValue.filter(Char::isDigit).takeLast(4)) }
        EntryType.PASSWORD -> { append(item.entry.primaryValue); append(' '); append(item.entry.tertiaryValue) }
        EntryType.QUESTION -> append(item.entry.primaryValue)
        EntryType.NOTE -> Unit
        EntryType.AUTHENTICATOR -> append(item.entry.primaryValue)
        EntryType.AUTOFILL -> item.entry.autofillProfile()?.let { profile ->
            append(profile.name); append(' '); append(profile.email); append(' ')
            append(profile.phone); append(' '); append(profile.city)
        }
    }
    item.groups.forEach { append(' '); append(it.name) }
}

private fun groupSummary(entries: List<EntryWithDetails>): String {
    val cards = entries.count { it.entry.type == EntryType.CARD }
    val questions = entries.count { it.entry.type == EntryType.QUESTION }
    val passwords = entries.count { it.entry.type == EntryType.PASSWORD }
    val notes = entries.count { it.entry.type == EntryType.NOTE }
    return "$cards ${if (cards == 1) "card" else "cards"} · $questions ${if (questions == 1) "question" else "questions"} · $passwords ${if (passwords == 1) "password" else "passwords"} · $notes ${if (notes == 1) "note" else "notes"}"
}

private enum class ExpiryState(val label: String) {
    OK("Valid"), SOON("Expires soon"), EXPIRED("Expired")
}

private fun expirySortKey(value: String): Long {
    val parts = value.trim().split('/', '-', ' ')
    val month = parts.getOrNull(0)?.toIntOrNull() ?: return Long.MAX_VALUE
    var year = parts.getOrNull(1)?.toIntOrNull() ?: return Long.MAX_VALUE
    if (year < 100) year += 2000
    if (month !in 1..12) return Long.MAX_VALUE
    return Calendar.getInstance(Locale.US).apply {
        clear()
        set(year, month, 1)
        add(Calendar.MILLISECOND, -1)
    }.timeInMillis
}

private fun expiryState(value: String): ExpiryState {
    val expiry = expirySortKey(value)
    if (expiry == Long.MAX_VALUE) return ExpiryState.OK
    val now = System.currentTimeMillis()
    return when {
        expiry < now -> ExpiryState.EXPIRED
        expiry - now <= 90L * 24 * 60 * 60 * 1000 -> ExpiryState.SOON
        else -> ExpiryState.OK
    }
}
