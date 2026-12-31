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
import com.privatevault.app.groups.GroupPlace
import com.privatevault.app.notes.LinkConfirmDialog
import com.privatevault.app.notes.LocalNoteMentions
import com.privatevault.app.notes.RichNoteFallbackNotice
import com.privatevault.app.notes.RichNoteSource
import com.privatevault.app.notes.RichNoteToolbar
import com.privatevault.app.notes.RichNoteTooLargeException
import com.privatevault.app.notes.RichNotes
import com.privatevault.app.notes.rememberRichNotePalette
import com.privatevault.app.notes.richNoteEditorItems
import com.privatevault.app.notes.richNoteViewItems
import com.privatevault.app.notes.toggleCheck
import com.privatevault.app.notes.NoteTicks
import com.privatevault.app.notes.asTemplate
import com.privatevault.app.notes.untickAll
import com.privatevault.app.data.CardKind
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.data.VaultPhoto
import com.privatevault.app.lock.LockRules
import com.privatevault.app.lock.LockSelection
import com.privatevault.app.lock.LockState
import com.privatevault.app.lock.VaultLocks
import com.privatevault.app.lock.hasLockMark
import com.privatevault.app.autofill.AutofillProfile
import com.privatevault.app.autofill.autofillProfile
import com.privatevault.app.security.PasswordCrypto
import com.privatevault.app.security.LoginSource
import com.privatevault.app.security.SetupLinks
import com.privatevault.app.widget.WidgetButton
import com.privatevault.app.widget.WidgetRequest
import com.privatevault.app.widget.WidgetSettingsPage
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.Locale
import com.privatevault.app.cards.OtherCardRules

/** A dialog's delete confirm: the shared [DangerConfirmButton]. */
@Composable
private fun DeleteButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, label: String = "Delete") =
    DangerConfirmButton(label, onClick = onClick, modifier = modifier, enabled = enabled)

internal enum class VaultTab(val label: String, val type: EntryType?) {
    HOME("Home", null),
    CARDS("Cards", EntryType.CARD),
    QUESTIONS("Questions", EntryType.QUESTION),
    NOTES("Notes", EntryType.NOTE),
    PASSWORDS("Passwords", EntryType.PASSWORD),
    AUTHENTICATOR("Codes", EntryType.AUTHENTICATOR),
    MORE("More", null),
    AUTOFILL("Autofill details", EntryType.AUTOFILL),
    PINS("PINs", EntryType.PIN)
}

/** Shared Lucide icon for each destination; the same glyphs as the Windows sidebar. */
internal val VaultTab.icon: androidx.compose.ui.graphics.vector.ImageVector get() = when (this) {
    VaultTab.HOME -> NuvoriIcons.Home
    VaultTab.MORE -> NuvoriIcons.More
    else -> type!!.icon
}

/** Destinations reached through More, those the bottom bar or side rail doesn't [have], keep More selected there. */
private fun VaultTab.navigationOwner(have: List<HomePlace>): VaultTab =
    if (this == VaultTab.HOME || have.any { it.tab == this }) this else VaultTab.MORE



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
    // What Home shows is asked before the master password, but not after "My old phone is gone": first things first.
    var layoutChosen by rememberSaveable { mutableStateOf(false) }
    val setupBack: () -> Unit = { if (fromPhoneGone) { firstRunChoice = FirstRunChoice.LOST_PHONE; fromPhoneGone = false } else layoutChosen = false }
    val choosingLayout = showSetup && firstRunChoice != FirstRunChoice.LOST_PHONE && !fromPhoneGone && !layoutChosen
    val layoutContext = LocalContext.current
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
    // A button tapped on the home screen widget is a task too: the update reminder and the new-browser prompt wait. Without a
    // vault yet, it only opens Nuvori: after setting up, nobody expects it anymore.
    val widgetButton by WidgetRequest.waiting.collectAsStateWithLifecycle()
    LaunchedEffect(status, widgetButton) { if (status is VaultStatus.NeedsSetup) WidgetRequest.clear() }
    val updateReminder = rememberUpdateReminder(viewModel, status,
        taskWaiting = firstRunChoice != FirstRunChoice.NEW || openSyncSettings || widgetButton != null)
    // FILL-1's prompt also waits while Nuvori was opened to pick a login for another app.
    val pickWaiting by viewModel.pendingPick.collectAsStateWithLifecycle()
    NuvoriTheme(dark = !lightMode) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize().pointerInput(status) {
                awaitPointerEventScope { while (true) { awaitPointerEvent(); viewModel.touchFromUser() } }
            }) {
                when (val state = status) {
                        VaultStatus.NeedsSetup -> when {
                            !showSetup -> WelcomeScreen({ firstRunChoice = it; fromPhoneGone = false; layoutChosen = false; showSetup = true },
                                { showPrivacy = true })
                            choosingLayout -> HomeLayoutSetupScreen(HomeLayoutStore.layout(layoutContext), onBack = { showSetup = false }) {
                                HomeLayoutStore.set(layoutContext, it); layoutChosen = true
                            }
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
                        VaultStatus.Unlocked -> PasskeyLoginsProvider(viewModel) { CodeIconSitesProvider(viewModel) {
                            // A new version on Google Play: once per version, after unlock and before Home.
                            if (updateReminder.code != 0L) UpdateReminderScreen(viewModel, updateReminder)
                            else VaultHome(viewModel, onCopySecret, onBiometricAction,
                                firstRunChoice, { firstRunChoice = FirstRunChoice.NEW },
                                openSyncSettings, onSyncSettingsOpened)
                        } }
                }
                // FILL-1: a browser new on this phone, once, after unlock; never over the update reminder or a task.
                NewBrowserPromptHost(unlocked = status is VaultStatus.Unlocked,
                    allowed = updateReminder.code == 0L && firstRunChoice == FirstRunChoice.NEW && !openSyncSettings &&
                        pickWaiting == null && widgetButton == null && !requestDailyBiometric)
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
                if (status is VaultStatus.Locked || status is VaultStatus.NeedsSetup && showSetup && !choosingLayout)
                    TextButton(onClick = { showPrivacy = true }, modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding()) { Text(stringResource(R.string.privacy_policy)) }
                if (showPrivacy) PrivacyPolicyDialog { showPrivacy = false }
            }
        }
    }
}

@Composable
private fun SetupScreen(viewModel: VaultViewModel, firstRunChoice: FirstRunChoice, onBack: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val strength = rememberMasterPasswordCheck(password, remember { viewModel.masterPasswordContext() })
    val valid = password.length >= PasswordCrypto.MIN_PASSWORD_LENGTH && password == confirm && strength.acceptable
    val checking by viewModel.checkingPassword.collectAsStateWithLifecycle()
    BackHandler(onBack = onBack)
    val description = stringResource(when (firstRunChoice) {
        FirstRunChoice.NEW, FirstRunChoice.LOST_PHONE -> R.string.sc_setup_new
        FirstRunChoice.JOIN -> R.string.sc_setup_join
        FirstRunChoice.RESTORE -> R.string.sc_setup_restore
        FirstRunChoice.BROWSER_IMPORT -> R.string.sc_setup_import
        FirstRunChoice.FROM_PC -> R.string.phone_gone_setup_pc
    })
    // The rest of what used to be in the subtitle, one tap away.
    val more = when (firstRunChoice) {
        FirstRunChoice.NEW, FirstRunChoice.LOST_PHONE -> stringResource(R.string.sc_setup_new_info)
        FirstRunChoice.JOIN -> stringResource(R.string.sc_setup_join_info)
        else -> null
    }
    CenteredAuthCard(stringResource(R.string.create_your_private_vault), description, onBack = onBack) {
        // NFC card scanning stays off here, as the switch's default was; it is in Settings > Autofill.
        val create = { if (valid && !checking) { viewModel.setup(password.toCharArray(), false); password = ""; confirm = "" } }
        SecretField(stringResource(R.string.master_password), password, supporting = strength.hint) { password = it }
        SecretField(stringResource(R.string.confirm_password), confirm,
            error = if (confirm.isNotEmpty() && confirm != password) stringResource(R.string.forgot_password_mismatch) else null,
            onDone = create) { confirm = it }
        TextWithInfo(stringResource(R.string.sc_setup_rule, PasswordCrypto.MIN_PASSWORD_LENGTH),
            SettingsInfo(stringResource(R.string.sc_setup_rule_info_title),
                listOfNotNull(stringResource(R.string.sc_setup_rule_info), more).joinToString("\n\n")))
        Button(onClick = create, enabled = valid && !checking, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            if (checking) PasswordCheckProgress(stringResource(R.string.creating_vault))
            else Text(stringResource(if (firstRunChoice == FirstRunChoice.JOIN || firstRunChoice == FirstRunChoice.FROM_PC)
                R.string.sc_setup_create_continue else R.string.sc_setup_create))
        }
    }
}

@Composable
internal fun UnlockScreen(viewModel: VaultViewModel, state: VaultStatus.Locked, canUseBiometric: Boolean, biometric: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var usePassword by remember(canUseBiometric) { mutableStateOf(!canUseBiometric) }
    val checking by viewModel.checkingPassword.collectAsStateWithLifecycle()
    LaunchedEffect(canUseBiometric) { if (canUseBiometric) biometric() }
    // One short line: why it locked. The buttons below say how to unlock.
    val reason = stringResource(when (state.reason) {
        LockReason.STARTUP -> if (state.canUseBiometric) R.string.sc_lock_startup_biometric else R.string.sc_lock_startup
        LockReason.INACTIVITY -> R.string.sc_lock_inactivity
        LockReason.SCREEN_OFF -> R.string.sc_lock_screen_off
        LockReason.BACKGROUND -> R.string.sc_lock_background
        LockReason.MANUAL -> R.string.sc_lock_manual
        LockReason.RESTORED -> R.string.sc_lock_restored
    })
    CenteredAuthCard(stringResource(R.string.unlock_vault), reason, tagline = false) {
        // One filled button: fingerprint or face until the password field is open, then Unlock.
        if (canUseBiometric) {
            val useBiometric = { password = ""; biometric() }
            if (usePassword) OutlinedButton(onClick = useBiometric, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.use_fingerprint_or_face))
            } else Button(onClick = useBiometric, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                Text(stringResource(R.string.use_fingerprint_or_face))
            }
        }
        if (usePassword) {
            val unlock = { if (password.isNotEmpty() && !checking) { viewModel.unlock(password.toCharArray()); password = "" } }
            SecretField(stringResource(R.string.master_password), password, onDone = unlock) { password = it }
            Button(onClick = unlock, enabled = password.isNotEmpty() && !checking, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                if (checking) PasswordCheckProgress(stringResource(R.string.unlocking)) else Text(stringResource(R.string.unlock))
            }
            ForgotPasswordLink(canUseBiometric, onUseRecoveryKit = rememberRecoveryKitUnlock(viewModel)) {
                viewModel.requestForgotPasswordAfterUnlock(); password = ""; biometric()
            }
        } else {
            TextButton(onClick = { usePassword = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.use_master_password)) }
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
            StatusBanner(kind = StatusKind.ERROR, message = stringResource(R.string.everything_in_this_vault_now_is_replaced))
            // The restore re-encrypts the backup under this vault's key; the master password does not change.
            Text(stringResource(R.string.afterward_unlock_with_your_current_maste), style = MaterialTheme.typography.bodySmall)
            // Optional steps before replacing, as rows (each closes this review and opens its page).
            SettingsGroup(stringResource(R.string.sc_restore_before)) {
                if (manager && canMoveRole) {
                    SettingsRow(stringResource(R.string.move_managing_role_first), onClick = onMoveRole, icon = NuvoriIcons.Devices)
                    SettingsRowDivider()
                }
                SettingsRow(stringResource(R.string.export_a_backup_first), onClick = onExportFirst, icon = NuvoriIcons.Download)
            }
        } },
        confirmButton = { DeleteButton(onClick = onReplace,
            label = stringResource(if (manager) R.string.sc_restore_anyway else R.string.sc_restore_replace)) },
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
internal fun CenteredAuthCard(title: String, subtitle: String, onBack: (() -> Unit)? = null, tagline: Boolean = true,
    content: @Composable ColumnScope.() -> Unit) {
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
                        // The lock screen leaves the tagline out, so the card is mostly what it asks for.
                        if (tagline) Text(stringResource(R.string.yours_by_design), style = MaterialTheme.typography.labelSmall,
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
    val vaultLoaded by viewModel.loaded.collectAsStateWithLifecycle()
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    // Passwords: websites, Android apps or both. Here, so the count beside the title follows it.
    var loginSource by rememberSaveable { mutableStateOf(LoginSource.ALL) }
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
    // The Groups pages: where the user is in them, and the way back. Their scroll places outlive the pages (GroupsUi.kt).
    val groupNav = rememberGroupNav()
    val groupPages = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val plainGroups = remember(groups) { groups.filter { it.folderType == null } }
    val membersOfGroups = remember(entries) { lazy { groupMembers(entries) } }
    var initialImportChoice by remember { mutableStateOf(firstRunChoice.takeIf { it != FirstRunChoice.NEW }) }
    var showSettings by remember { mutableStateOf(initialImportChoice != null) }
    var settingsPage by remember { mutableStateOf<String?>(null) }
    var settingsOpenToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(firstRunChoice) { if (firstRunChoice != FirstRunChoice.NEW) onFirstRunChoiceHandled() }
    var showQuickAdd by remember { mutableStateOf(false) }
    var selectedFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    // Notes' Tag filter, like the folder: cleared when another destination opens.
    var selectedTag by rememberSaveable { mutableStateOf<String?>(null) }
    var showFolderEditor by remember { mutableStateOf(false) }
    var folderName by remember { mutableStateOf("") }
    var folderToEdit by remember { mutableStateOf<VaultGroup?>(null) }
    var folderToDelete by remember { mutableStateOf<VaultGroup?>(null) }
    val listSorts = rememberListSorts()
    val pins by viewModel.pins.collectAsStateWithLifecycle()
    val lockDesk = rememberLockDesk(viewModel)
    val pinDesk = rememberPinDesk(viewModel, lockDesk)
    val lockView by viewModel.locks.view.collectAsStateWithLifecycle()
    // Select, in the notes, questions and PINs: what is ticked, null while the list opens its items.
    var selecting by remember { mutableStateOf<LockSelection?>(null) }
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
        VaultTab.PINS -> "PINs"
    }
    val selected = entries.firstOrNull { it.entry.id == selectedId }
    val editorOpen = addType != null || editing != null
    var showPasswordHealth by rememberSaveable { mutableStateOf(false) }
    // A locked item stays open only while it, or its editor, is what is on screen.
    val overItem = groupNav.showsGroups || showSettings || showPasswordHealth
    LaunchedEffect(selectedId, editing?.id, overItem) {
        viewModel.locks.showing(setOfNotNull(selectedId.takeUnless { overItem }, editing?.id))
    }
    LaunchedEffect(addType) { if (addType == null) viewModel.locks.close(VaultLocks.NEW_ITEM) }
    val canSelect = lockView.state == LockState.ON && tab.type?.let { LockRules.canLock(it.name) } == true
    LaunchedEffect(tabIndex, canSelect) { selecting = null }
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
    val homeLayout = HomeLayoutStore.layout(appContext)
    SyncAcknowledgementEffect(viewModel)
    MembershipNoticesEffect(viewModel)
    RecoveryKitOffers(viewModel)
    val navigate: (() -> Unit) -> Unit = { action ->
        if (editorOpen) pendingNavigation = action else action()
    }
    val openSettings: (String?) -> Unit = { page -> navigate {
        settingsPage = page; settingsOpenToken++; showSettings = true
    } }
    val openDevices = { openSettings(SettingsPages.DEVICES) }
    MasterPasswordSwitchPrompt(viewModel, openDevices)
    ForgotMasterPasswordHost(viewModel, openDevices)
    BackupHealthEffects { openSettings("Backup and import") }
    WatchLinkEffects { openSettings(SettingsPages.WATCH) }
    // A site's "Open in authenticator app" link (SetupLinkActivity) opens Add code, which fills itself from it. It waits
    // until a draft kept at the last lock was offered and answered for, and until the PIN editor, which is over it, closes.
    val setupLink by SetupLinks.requested.collectAsStateWithLifecycle()
    val draftsSettled = viewModel.editorDrafts.settled
    val addsPin = pinDesk.editing != null
    LaunchedEffect(setupLink, draftsSettled, addsPin) {
        if (setupLink != SetupLinks.NONE && draftsSettled && !addsPin && !(addType == EntryType.AUTHENTICATOR && editing == null) &&
            SetupLinks.pickUp(android.os.SystemClock.elapsedRealtime()) != null)
            navigate {
                showSettings = false; searchOpen = false; groupNav.clear(); showQuickAdd = false; showScanImport = false
                selectedId = null; addType = EntryType.AUTHENTICATOR
            }
    }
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
                selectedFolderId != null || selectedTag != null -> { selectedFolderId = null; selectedTag = null }
                else -> scope.launch {
                    listStates.getValue(tab).animateScrollToItem(0)
                    if (tab == VaultTab.CARDS) cardScroll.animateScrollTo(0)
                }
            }
        } else {
            tabIndex = index; selectedId = null; selectedFolderId = null; selectedTag = null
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
    // Groups can be opened over any destination, and an item opened from one shows in its own destination, where wide
    // layouts have its list. One step back leads to the group again, and out of groups to where they were opened.
    val showTab: (Int) -> Unit = { index ->
        if (index != tabIndex) { tabIndex = index; selectedFolderId = null; selectedTag = null }
    }
    val groupsBack: () -> Unit = {
        groupNav.back { place ->
            when (place) {
                GroupPlace.All -> true
                is GroupPlace.Group -> plainGroups.any { it.id == place.id }
                is GroupPlace.Item -> entries.any { it.entry.id == place.id }
            }
        }?.let(showTab)
        selectedId = (groupNav.place as? GroupPlace.Item)?.id
        // Still inside groups, an item shows in its own destination, as when it was opened.
        if (groupNav.inGroups) entries.firstOrNull { it.entry.id == selectedId }?.let { showTab(tabFor(it.entry.type).ordinal) }
    }
    val closeItem: () -> Unit = {
        if (selectedId != null && (groupNav.place as? GroupPlace.Item)?.id == selectedId) groupsBack() else selectedId = null
    }
    val openGroups: () -> Unit = { navigate { groupNav.openAll(selectedId, tabIndex) } }
    val openGroup: (String) -> Unit = { id -> navigate { groupNav.openGroup(id, selectedId, tabIndex) } }
    val openGroupItem: (String) -> Unit = { id ->
        // The page can still be tapped while it slides away: only the first tap counts.
        if (groupNav.showsGroups) entries.firstOrNull { it.entry.id == id }?.let { item ->
            groupNav.openItem(id, tabIndex)
            showTab(tabFor(item.entry.type).ordinal)
            selectedId = id
            viewModel.markOpened(id)
        }
    }
    // An item opened from another item's page (a mention): Back still leads to the group.
    val openFromItem: (String) -> Unit = { id -> navigate { groupNav.switchItem(id); selectedId = id; viewModel.markOpened(id) } }
    // Another item or destination on screen leaves groups, however it was opened.
    LaunchedEffect(selectedId, groupNav.trail) {
        (groupNav.place as? GroupPlace.Item)?.let { if (it.id != selectedId) groupNav.clear() }
    }
    // An item opened from a group and then deleted elsewhere: back to the group, not to a list the user never opened.
    LaunchedEffect(entries, vaultLoaded, groupNav.trail) {
        val item = groupNav.place as? GroupPlace.Item ?: return@LaunchedEffect
        if (vaultLoaded && item.id == selectedId && entries.none { it.entry.id == item.id }) groupsBack()
    }
    val keptPages = remember { HashSet<String>() }
    LaunchedEffect(groupNav.trail) {
        val keys = groupNav.pageKeys
        (keptPages - keys).forEach(groupPages::removeState)
        keptPages.clear()
        keptPages += keys
    }
    BackHandler(enabled = !showSettings && !groupNav.showsGroups && !editorOpen && (selectedId != null || tab != VaultTab.HOME)) {
        if (selectedId != null) closeItem()
        else selectTab(VaultTab.HOME.ordinal)
    }
    val editorContent: @Composable () -> Unit = {
        if (editorOpen) key(addType, editing?.id, viewModel.editorDrafts.restores) {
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
                AuthenticatorEditor(editing, plainGroups, editorGroups, viewModel, dismiss, save)
            else if (editorType == EntryType.CARD) CardEditor(editing, groups, editorGroups, viewModel, dismiss, save)
            else EntryEditor(editing, editorType, groups, editorGroups, viewModel, dismiss, save)
        }
    }
    // Keep the draft when resizing moves the editor between the pane and the full screen.
    val movableEditor = remember { movableContentOf<@Composable () -> Unit> { content -> content() } }
    val openCategory: (EntryType) -> Unit = { type -> navigate {
        tabIndex = tabFor(type).ordinal
        selectedId = null
        selectedFolderId = null
        selectedTag = null
    } }
    val signInMethods by viewModel.signInMethods.collectAsStateWithLifecycle()
    val mostUsedPlace = rememberMostUsedPlace(homeLayout.mostUsed, tab == VaultTab.HOME && !showSettings, entries, passkeys)
    val homeContent: @Composable (Modifier) -> Unit = { modifier ->
        HomeScreen(entries, selectEntry, openCategory, modifier,
            passkeyCount = passkeys.size, openPasskeys = { openSettings("Passkeys") },
            groupCount = plainGroups.size, openGroups = openGroups,
            signInCount = signInMethods.size, openSignIns = { openSettings("Sign-ins") },
            pinCount = pins.size,
            layout = homeLayout, mostUsed = mostUsedPlace, onEdit = { openSettings(SettingsPages.HOME_LAYOUT) }, openMore = { selectTab(VaultTab.MORE.ordinal) },
            sync = homeSync, membershipNotice = membershipNotice,
            dismissMembershipNotice = { membershipNotice?.let { dismissMembershipNotice(viewModel, it, appContext) } }, listState = listStates.getValue(VaultTab.HOME),
            openDevices = { openSettings("Android devices") },
            onAdd = { navigate { showQuickAdd = true } }, onSyncNow = syncNow, onScanImport = { showScanImport = true },
            switchBanner = { MasterPasswordSwitchBanner(viewModel, openDevices = openDevices); HomeSetupNotices(viewModel, entries.size + pins.size, openSettings) })
    }
    // Each open starts empty, with "Recently opened" and "Go to"; a second Ctrl+K only moves the field.
    val openSearch: (Boolean) -> Unit = { atTop ->
        if (!searchOpen) { searchText = ""; searchType = null }
        searchFrom = tab.searchKind
        searchAtTop = atTop
        searchOpen = true
    }
    // A button on the home screen widget (widget/). It waits as a setup link does, and until an import or a restore that
    // is being reviewed is done. Only unsaved work asks before it goes; a new note still empty stays as it is.
    val widgetButton by WidgetRequest.waiting.collectAsStateWithLifecycle()
    val reviewing = restoreSummary != null || importPreview != null || importMapping != null
    LaunchedEffect(widgetButton, draftsSettled, addsPin, reviewing) {
        if (widgetButton == null || !draftsSettled || addsPin || reviewing) return@LaunchedEffect
        val button = WidgetRequest.take(android.os.SystemClock.elapsedRealtime()) ?: return@LaunchedEffect
        val unsaved = viewModel.editorDrafts.openHasUnsavedWork
        if (button == WidgetButton.NOTE && addType == EntryType.NOTE && !unsaved) return@LaunchedEffect
        val open: () -> Unit = {
            showSettings = false; searchOpen = false; groupNav.clear(); showQuickAdd = false; showScanImport = false
            showPasswordHealth = false; selecting = null; selectedId = null
            pinDesk.close(); lockDesk.clear()
            when (button) {
                WidgetButton.NOTE -> {
                    // Notes is behind it, also when it is hidden from Home, and no folder or tag is chosen for it.
                    tabIndex = VaultTab.NOTES.ordinal; selectedFolderId = null; selectedTag = null
                    viewModel.editorDrafts.addBlankNote()
                }
                WidgetButton.SEARCH -> openSearch(false)
                WidgetButton.ADD -> showQuickAdd = true
                WidgetButton.QUICK_COPY, WidgetButton.LOCK -> Unit
            }
        }
        if (unsaved) navigate(open) else { editing = null; addType = null; open() }
    }
    // A tag chip on an item's page: search everything for that tag, as typed (one rule for every item's tags).
    val searchForTag: (String) -> Unit = { tagName ->
        searchText = tagName; searchType = null
        searchFrom = tab.searchKind
        searchAtTop = false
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
                groupNav.clear()
                showTab(tabFor(target.type).ordinal)
                selectedId = target.id
                viewModel.markOpened(target.id)
            }
            is SearchTarget.Group -> navigate {
                groupNav.clear()
                groupNav.openGroup(target.id, selectedId, tabIndex)
            }
            is SearchTarget.Folder -> navigate {
                tabIndex = tabFor(target.type).ordinal
                selectedId = null; selectedFolderId = target.id; selectedTag = null
                // Search opened from a tag can lie over a login opened from Password health.
                showPasswordHealth = false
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
            is SearchTarget.Pin -> pinDesk.open(target.id)
        }
    }
    val searchGoTo: (SearchGoTo) -> Unit = { place ->
        searchOpen = false
        val goToTab: (VaultTab) -> Unit = { showPasswordHealth = false; selectTab(it.ordinal) }
        when (place) {
            SearchGoTo.CARDS -> goToTab(VaultTab.CARDS)
            SearchGoTo.CODES -> goToTab(VaultTab.AUTHENTICATOR)
            SearchGoTo.NOTES -> goToTab(VaultTab.NOTES)
            SearchGoTo.SIGN_INS -> openSettings("Sign-ins")
            SearchGoTo.PASSKEYS -> openSettings("Passkeys")
            SearchGoTo.SETTINGS -> openSettings(null)
            SearchGoTo.PINS -> { showPasswordHealth = false; selectTab(VaultTab.PINS.ordinal) }
        }
    }
    // The index is built only while search is open, from what the vault already holds in memory.
    val searchPanel: @Composable (Boolean, Modifier) -> Unit = { atTop, modifier ->
        val resources = LocalContext.current.resources
        val configuration = androidx.compose.ui.platform.LocalConfiguration.current
        val passkeyLogins = LocalPasskeyLogins.current
        val context = LocalContext.current
        // The flame, from every synced device's counts, as on the Passwords list.
        val mostUsed by androidx.compose.runtime.produceState(emptySet<String>(), entries) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    com.privatevault.app.security.mostUsedLogins(entries.map { it.entry },
                        com.privatevault.app.security.ItemUsageStore.snapshot(context))
                }.getOrDefault(emptySet())
            }
        }
        val index = remember(entries, groups, passkeys, signInMethods, configuration, mostUsed, passkeyLogins, pins) {
            buildSearchIndex(resources, entries, groups, passkeys, signInMethods, helpSearchAnswers(resources), mostUsed, passkeyLogins, pins)
        }
        SearchEverythingPanel(index, searchText, { searchText = it }, searchType, { searchType = it }, searchFrom, atTop,
            onOpen = openSearchTarget, onGoTo = searchGoTo, onClose = closeSearch, modifier = modifier, copy = onCopySecret)
    }
    // A folder on an item's page opens its list with the folder chosen, as search does.
    val openFolder: (VaultGroup) -> Unit = { folder -> folder.folderType?.let { openSearchTarget(SearchTarget.Folder(folder.id, it)) } }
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
                { navigate { addType = EntryType.CARD } }, Modifier.fillMaxSize(),
                others = remember(entries) { entries.filter { it.entry.type == EntryType.PASS }
                    .sortedBy { it.entry.title.lowercase(Locale.ROOT) } },
                otherCardsWaiting = remember(entries) { OtherCardRules.waitingLine(viewModel.devicesWithoutOtherCards()) },
                onAddOther = { navigate { addType = EntryType.PASS } },
            )
            VaultTab.MORE -> MoreScreen(plainGroups.size, entries, openGroups,
                { selectTab(VaultTab.QUESTIONS.ordinal) }, { selectTab(VaultTab.NOTES.ordinal) },
                { selectTab(VaultTab.AUTOFILL.ordinal) }, { openSettings(null) },
                devices = { openSettings("Android devices") }, passkeys = { openSettings("Passkeys") },
                help = { openSettings("Help") }, lock = lockVault, passkeyCount = passkeys.size,
                listState = listStates.getValue(VaultTab.MORE),
                signIns = { openSettings("Sign-ins") }, signInCount = signInMethods.size,
                devicesSubtitle = devicesSubtitle(homeSync),
                pins = { selectTab(VaultTab.PINS.ordinal) }, pinCount = pins.size,
                bar = homeLayout.bar, openPlace = { place -> place.tab?.let { selectTab(it.ordinal) } })
            VaultTab.PINS -> PinsPage(pins, entries, pinDesk, rememberPinsWaiting(viewModel),
                { id, type -> openSearchTarget(SearchTarget.Item(id, type)) }, Modifier.fillMaxSize())
            else -> {
                // Each tab computes its own list (TypeListUi.kt) so an outgoing tab never shows the incoming tab's items.
                val tabFolders = if (shownTab == VaultTab.CARDS) emptyList() else groups.filter { it.folderType == shownTab.type }
                val tabFolder = if (shownTab == tab) selectedFolder else null
                TypeCollection(shownTab, entries, tabFolders, tabFolder, listSorts,
                    { id -> navigate { selectedFolderId = id; selectedId = null } },
                    { folderToEdit = it; folderName = it?.name.orEmpty(); showFolderEditor = true },
                    { folderToDelete = it }, selectedId, selectEntry, onCopySecret, onBiometricAction, Modifier.fillMaxSize(),
                    listState = listStates.getValue(shownTab), cardScroll = cardScroll,
                    onAdd = { navigate { addType = shownTab.type } },
                    source = loginSource, onSource = { loginSource = it },
                    tag = if (shownTab == tab) selectedTag else null, onTag = { selectedTag = it })
            }
        }
    }
    // The count beside a list's title ("Passwords 16", "12 of 16" in a folder); none on an empty list.
    val titleCount = if (tab == VaultTab.PINS) (pins.size to pins.size).takeIf { pins.isNotEmpty() } else tab.type?.let { type ->
        remember(entries, type, selectedFolder?.id, loginSource, selectedTag) {
            typeListCount(entries, type, selectedFolder?.id, loginSource, selectedTag)
        }
    }?.takeIf { it.second > 0 }
    val collectionContent: @Composable (Modifier) -> Unit = { modifier ->
        val ticks = selecting?.let { ticked -> LockTicks(ticked) { id -> selecting = selecting?.toggle(id) } }
        CompositionLocalProvider(LocalLockTicks provides ticks) {
            AnimatedContent(tab, modifier, label = "destination",
                transitionSpec = { NuvoriMotion.fadeThrough(this, reduceMotion) }) { shownTab ->
                tabStates.SaveableStateProvider(shownTab.name) {
                    Box(Modifier.fillMaxSize()) { tabContent(shownTab) }
                }
            }
        }
    }
    var lastSelected by remember { mutableStateOf<EntryWithDetails?>(null) }
    if (selected != null) lastSelected = selected
    var backProgress by remember { mutableFloatStateOf(0f) }

    // Lists, search and item pages draw the covers the owner chose (CoverPhotosUi.kt); Home's own rows don't.
    // Only covers chosen since covers in lists came, or chosen again here (CoverRules.listed).
    val coverSince = remember { CoverListSetting.since(appContext) }
    val coverChosen = CoverListSetting.chosen(appContext)
    val coverSource = remember(entries, coverChosen) {
        CoverSource(coverPhotos(entries) { photo ->
            com.privatevault.app.photos.CoverRules.listed(photo.addedAt, coverSince, photo.id in coverChosen)
        }, viewModel::loadThumbnail)
    }
    CompositionLocalProvider(LocalCoverPhotos provides coverSource, LocalPinDesk provides pinDesk, LocalLockDesk provides lockDesk) { BoxWithConstraints(Modifier.fillMaxSize().underPinEditor(pinDesk)) {
        val wide = maxWidth >= 840.dp
        val layers = VaultLayers(wide, item = selected != null, editor = editorOpen, search = searchOpen, health = showPasswordHealth)
        val covered = layers.listCovered || groupNav.showsGroups
        // The round search button shows on the narrow layout's screens; wide layouts have search in the rail.
        val searchButton = !wide && !covered && !showSettings && selecting == null
        SideEffect {
            SearchShortcut.available = (wide || !editorOpen && selected == null) && !showPasswordHealth && !showSettings && !groupNav.showsGroups
            SearchShortcut.buttonShown = searchButton
            if (pinDesk.editing != null) SearchShortcut.available = false
        }
        val openSearchNow by rememberUpdatedState(openSearch)
        // Ctrl+K and "/" (MainActivity): on a wide layout the field opens at the top, next to the keyboard's hands.
        LaunchedEffect(wide) { SearchShortcut.opens.collect { openSearchNow(wide) } }
        Scaffold(
            modifier = if (covered) Modifier.clearAndSetSemantics { } else Modifier,
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                val ticked = selecting
                if (ticked != null) LockSelectActions(ticked, lockMarks(entries, pins, tab.type), lockDesk, viewModel) { selecting = null }
                else if (!wide) NuvoriBottomBar(tab, homeLayout.bar, selectTab)
            }
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                // While the search sheet is open, Search is the rail's one selected item and the others close it.
                if (wide) VaultRail(tab.takeUnless { searchOpen }, HomeLayoutRules.inRail(homeLayout), { searchOpen = false; selectTab(it) },
                    { searchOpen = false; openSettings(it) }, lockVault,
                    onSearch = { if (searchOpen) closeSearch() else openSearch(false) }, searching = searchOpen)
                Box(Modifier.weight(1f).fillMaxHeight().searchTraversalGroup()) {
                    CompositionLocalProvider(LocalSearchButtonRoom provides (if (wide) 0.dp else SEARCH_BUTTON_ROOM)) {
                        Column(Modifier.fillMaxSize().then(if (searchOpen && wide) Modifier.clearAndSetSemantics { } else Modifier)) {
                            val ticked = selecting
                            if (tab == VaultTab.HOME) HomeHeader(entries.size + pins.size, lockVault, Modifier.titleRowOrder())
                            else if (ticked != null) LockSelectTitle(ticked.count(lockMarks(entries, pins, tab.type)), Modifier.titleRowOrder()) { selecting = null }
                            else VaultToolbar(
                                screenTitle, tab.type, titleCount,
                                addDescription = "Add ${tab.type?.label() ?: "entry"}",
                                onAdd = if (tab.type == null) null else if (tab == VaultTab.PINS) {{ navigate { pinDesk.add() } }}
                                    else {{ navigate { addType = tab.type!! } }},
                                onPasswordHealth = if (tab == VaultTab.PASSWORDS) {{ navigate { selectedId = null; showPasswordHealth = true } }} else null,
                                onLock = lockVault,
                                modifier = Modifier.titleRowOrder(),
                                onSelect = if (canSelect && (titleCount?.first ?: 0) > 0) {{ selecting = LockSelection() }} else null,
                                info = if (tab == VaultTab.PINS) SettingsInfo(stringResource(R.string.pins_title), stringResource(R.string.pins_info)) else null
                            )
                            if (wide && (tab != VaultTab.MORE && tab != VaultTab.PINS || editorOpen)) {
                                Row(Modifier.fillMaxSize()) {
                                    collectionContent(Modifier.weight(.9f).fillMaxHeight().testTag("entryListPane"))
                                    VerticalDivider(Modifier.fillMaxHeight().width(1.dp), color = MaterialTheme.colorScheme.hairline)
                                    Box(Modifier.weight(1.1f).fillMaxHeight().testTag("entryDetailPane")) {
                                        if (editorOpen) movableEditor(editorContent)
                                        else AnimatedContent(selected?.entry?.id, Modifier.fillMaxSize(), label = "wide detail",
                                            transitionSpec = { NuvoriMotion.sharedAxis(this, true, slide, reduceMotion) }) { id ->
                                            val item = entries.firstOrNull { it.entry.id == id }
                                            if (item != null) ItemOrLock(item, viewModel, active = id == selectedId, close = closeItem) { shown ->
                                                EntryDetail(shown, viewModel, onCopySecret, onBiometricAction,
                                                    { editing = shown.entry }, closeItem, Modifier.fillMaxSize(), widePane = true, openEntry = openFromItem,
                                                    openTag = searchForTag, openGroup = openGroup, openFolder = openFolder)
                                            }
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
        // Password health opens over the list; a login opened from it slides in on top (in the pane when wide).
        PasswordHealthOverlay(showPasswordHealth, covered = layers.healthCovered || groupNav.showsGroups, viewModel,
            openLogin = { id -> selectEntry(id); if (wide) showPasswordHealth = false }, close = { showPasswordHealth = false })
        // Item details slide in over the list; the list underneath keeps its scroll position.
        androidx.compose.animation.AnimatedVisibility(layers.itemShown,
            enter = NuvoriMotion.enter(true, slide, reduceMotion), exit = NuvoriMotion.exit(false, slide, reduceMotion)) {
            androidx.activity.compose.PredictiveBackHandler(enabled = layers.itemTakesBack && !groupNav.showsGroups) { progress ->
                try {
                    progress.collect { backProgress = it.progress }
                    closeItem()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    backProgress = 0f
                    throw cancelled
                }
            }
            LaunchedEffect(Unit) { backProgress = 0f }
            Surface(Modifier.fillMaxSize().then(if (layers.itemCovered || groupNav.showsGroups) Modifier.clearAndSetSemantics { } else Modifier).graphicsLayer {
                val p = backProgress
                translationX = p * 48.dp.toPx()
                scaleX = 1f - p * .06f; scaleY = 1f - p * .06f
                if (p > 0f) { clip = true; shape = RoundedCornerShape(16.dp * p) }
            }, color = MaterialTheme.colorScheme.background) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    lastSelected?.let { item ->
                        val current = entries.firstOrNull { it.entry.id == item.entry.id } ?: item
                        // Another item opened from this one (a search result, a mention) starts at its top, as in the wide pane.
                        key(current.entry.id) {
                            ItemOrLock(current, viewModel, active = current.entry.id == selectedId, close = closeItem) { shown ->
                                EntryDetail(shown, viewModel, onCopySecret, onBiometricAction, { editing = shown.entry }, closeItem, Modifier.fillMaxSize(), openEntry = openFromItem,
                                    openTag = searchForTag, openGroup = openGroup, openFolder = openFolder)
                            }
                        }
                    }
                }
            }
        }
        // Over the item page: a tag there opens search, and Back returns to the item (VaultLayers).
        SearchEverythingOverlay(layers.searchShown) { searchPanel(false, Modifier.fillMaxSize().safeDrawingPadding()) }
        androidx.compose.animation.AnimatedVisibility(!wide && editorOpen,
            enter = NuvoriMotion.enter(true, slide, reduceMotion), exit = NuvoriMotion.exit(false, slide, reduceMotion)) {
            movableEditor(editorContent)
        }
        androidx.compose.animation.AnimatedVisibility(groupNav.showsGroups,
            enter = NuvoriMotion.enter(!groupNav.steppedBack, slide, reduceMotion),
            exit = NuvoriMotion.exit(!groupNav.steppedBack, slide, reduceMotion)) {
            GroupPages(groupNav, tabIndex, plainGroups, entries, membersOfGroups.value, groupPages, viewModel, onCopySecret,
                onBiometricAction, openGroupItem, groupsBack)
        }
    } }
    pendingNavigation?.let { action ->
        // Drops a setup link that asked, too: it must not fill a later Add code. Tapping it on the site again asks again.
        val keepEditing = { pendingNavigation = null; SetupLinks.clear() }
        AlertDialog(onDismissRequest = keepEditing,
            title = { Text(stringResource(R.string.discard_this_draft)) },
            text = { Text(stringResource(R.string.your_unsaved_changes_will_be_lost)) },
            confirmButton = { DeleteButton(onClick = {
                editing = null; addType = null; pendingNavigation = null; action()
            }, label = stringResource(R.string.discard)) },
            dismissButton = { TextButton(onClick = keepEditing) { Text(stringResource(R.string.keep_editing)) } })
    }
    EditorDraftPrompts(viewModel, lockDesk, navigate)
    androidx.compose.animation.AnimatedVisibility(showSettings, Modifier.underLockItems(lockDesk),
        enter = NuvoriMotion.enter(true, slide, reduceMotion), exit = NuvoriMotion.exit(false, slide, reduceMotion)) {
        CompositionLocalProvider(LocalLockDesk provides lockDesk) { key(settingsOpenToken) {
            SettingsDialog(viewModel, initialImportChoice, lockDesk = lockDesk,
                copyPairingLink = { value -> onCopySecret("Pairing link", value) }, initialPage = settingsPage,
                openPasswordHealth = {
                    showSettings = false; initialImportChoice = null; settingsPage = null
                    selectedId = null; showPasswordHealth = true
                }) {
                showSettings = false; initialImportChoice = null; settingsPage = null
            }
        } }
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
        text = { Text(stringResource(R.string.sc_folder_delete_text)) },
        confirmButton = { DeleteButton(onClick = { viewModel.deleteGroup(folder); selectedFolderId = null; folderToDelete = null }, label = stringResource(R.string.delete_folder)) },
        dismissButton = { TextButton(onClick = { folderToDelete = null }) { Text(stringResource(R.string.cancel)) } }) }
    // A full page over the app (ImportReviewUi.kt): counts as rows, warnings in view, one Import button at the bottom.
    importPreview?.let { preview -> PasswordImportReviewPage(preview, viewModel) }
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
                    Text(stringResource(R.string.sc_import_match_columns))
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
    if (showQuickAdd) AddTypeSheet(onDismiss = { showQuickAdd = false },
        otherCardsWaiting = remember { OtherCardRules.waitingLine(viewModel.devicesWithoutOtherCards()) },
        pinsWaiting = remember { com.privatevault.app.pins.PinRules.waitingLine(viewModel.devicesWithoutPins()) }) { type ->
        showQuickAdd = false
        navigate { if (type == EntryType.PIN) pinDesk.add() else addType = type }
    }
    // The PIN sheet, the PIN editor and their questions, over everything else (ui/pins).
    CompositionLocalProvider(LocalLockDesk provides lockDesk) {
        PinDeskWindows(pinDesk, viewModel) { id, type -> openSearchTarget(SearchTarget.Item(id, type)) }
        // After the PINs' own windows, so the keypad for a locked PIN opens over its sheet (ui/lock).
        LockDeskWindows(lockDesk, viewModel)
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

/**
 * A screen's title row: its name with the count beside it ([count]: shown and in all, as "16" or "12 of 16"), then
 * Password health (a shield, on Passwords), Add and Lock. Search everything finds items, so there is no field here.
 */
@Composable
private fun VaultToolbar(title: String, type: EntryType?, count: Pair<Int, Int>?, addDescription: String,
    onAdd: (() -> Unit)?, onPasswordHealth: (() -> Unit)?, onLock: () -> Unit, modifier: Modifier = Modifier, info: SettingsInfo? = null,
    onSelect: (() -> Unit)? = null) {
    Row(modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f, fill = false).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (count != null && type != null) {
                val (shown, total) = count
                val spoken = listCountSpoken(type, shown, total)
                Text(if (shown == total) total.toString() else stringResource(R.string.filter_count_of, shown, total),
                    Modifier.padding(start = 8.dp, end = 4.dp).semantics { contentDescription = spoken },
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            if (info != null) InfoButton(info)
        }
        if (onPasswordHealth != null) IconButton(onClick = onPasswordHealth, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Shield, contentDescription = stringResource(R.string.password_health_title), modifier = Modifier.size(22.dp))
        }
        // With a large font the word would leave no room for the list's name.
        if (onSelect != null && androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f)
            IconButton(onClick = onSelect, modifier = Modifier.size(48.dp)) {
                Icon(TemplateIcons.Untick, contentDescription = stringResource(R.string.lock_select), modifier = Modifier.size(22.dp))
            }
        else if (onSelect != null) TextButton(onClick = onSelect, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.lock_select), maxLines = 1)
        }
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
}

/** What screen readers hear for the count beside a title: "16 passwords", or "12 of 16 passwords" with a filter on. */
@Composable
private fun listCountSpoken(type: EntryType, shown: Int, total: Int): String {
    if (type == EntryType.CARD) return quantityText(R.plurals.cw_card_count, total, total)
    val (all, part) = countPlurals(type)
    return if (shown == total) quantityText(all, total, total) else quantityText(part, total, shown, total)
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

/**
 * Home, the sections of [bar] and More. Unless changed in Settings > Home & bottom bar: Home · Cards · Passwords · Codes ·
 * More, the same order, labels and glyphs as the Windows narrow layout.
 */
@Composable
private fun NuvoriBottomBar(current: VaultTab, bar: List<HomePlace>, onSelect: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column {
        HorizontalDivider(color = scheme.hairline)
        NavigationBar(containerColor = scheme.background, tonalElevation = 0.dp) {
            // The short names, as on Home: "Autofill" rather than "Autofill details".
            val tabs = (listOf(VaultTab.HOME) + bar.mapNotNull { it.tab } + VaultTab.MORE).map { it to (it.type?.sectionLabel ?: it.label) }
            tabs.forEachIndexed { index, (tab, name) ->
                val selected = current.navigationOwner(bar) == tab
                // Two long names side by side would run into each other, so only one with short neighbours gets part of the gap.
                val gap = if (name.length <= 5 || listOfNotNull(tabs.getOrNull(index - 1), tabs.getOrNull(index + 1)).all { it.second.length <= 5 })
                    16.dp else 0.dp
                NavigationBarItem(selected, { onSelect(tab.ordinal) },
                    icon = { Icon(tab.icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
                    label = {
                        // Large font sizes or narrow screens clipped "Passwords" to "Passwor". The label may use part of
                        // the gap beside its short neighbours ("Cards", "Codes"), and shrinks only as far as it must.
                        val style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
                        androidx.compose.foundation.layout.BoxWithConstraints(contentAlignment = Alignment.Center) {
                            val natural = remember(name, style) { measurer.measure(name, style, softWrap = false, maxLines = 1).size.width }
                            val room = constraints.maxWidth + with(androidx.compose.ui.platform.LocalDensity.current) { gap.roundToPx() }
                            val labelScale = if (natural <= room) 1f else (room.toFloat() / natural).coerceAtLeast(0.6f)
                            Text(name, Modifier.wrapContentWidth(unbounded = true), maxLines = 1, softWrap = false,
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
private fun VaultRail(current: VaultTab?, places: List<HomePlace>, onSelect: (Int) -> Unit, openSettings: (String?) -> Unit, lock: () -> Unit,
    onSearch: () -> Unit, searching: Boolean) {
    Column(Modifier.width(120.dp).fillMaxHeight().safeDrawingPadding()
        .verticalScroll(rememberScrollState()).padding(horizontal = 8.dp).testTag("vaultSidebar"),
        verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = { onSelect(VaultTab.HOME.ordinal) }, modifier = Modifier.size(56.dp)) {
            NuvoriLogo(Modifier.size(40.dp))
        }
        // Search everything comes first on wide layouts, where there is no round search button.
        VaultRailDestination(selected = searching, onClick = onSearch, icon = NuvoriIcons.Search, label = stringResource(R.string.search_rail_label))
        val selected = current?.navigationOwner(places)
        VaultRailDestination(selected = selected == VaultTab.HOME, onClick = { onSelect(VaultTab.HOME.ordinal) },
            icon = VaultTab.HOME.icon, label = VaultTab.HOME.label)
        places.forEach { place ->
            val tab = place.tab
            if (tab == null) VaultRailDestination(selected = false, onClick = { openSettings(SettingsPages.PASSKEYS) }, icon = place.icon,
                label = place.label())
            else VaultRailDestination(selected = selected == tab, onClick = { onSelect(tab.ordinal) }, icon = tab.icon,
                label = when (tab) { VaultTab.QUESTIONS -> "Security questions"; VaultTab.AUTOFILL -> "Autofill details"; else -> tab.label })
        }
        VaultRailDestination(selected = selected == VaultTab.MORE, onClick = { onSelect(VaultTab.MORE.ordinal) },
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
        // No count line: the count sits beside the screen's title.
        LazyColumn(modifier, state = listState, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)) {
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
    val locks = LocalLockDesk.current?.viewModel?.takeIf { hasLockChoice(item.entry, it) }
    Box(modifier) {
        EntryListRow(item, index, count, open, selected = selected, includeType = includeType,
            onLongClick = if (actions.isEmpty() && locks == null) null else {{ menu = true }})
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            actions.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; action() },
                    leadingIcon = { Icon(NuvoriIcons.Copy, null, Modifier.size(18.dp)) })
            }
            if (locks != null) LockMenuItem(item.entry, locks) { menu = false }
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

/** Calm empty state: tinted icon, one line, and the action that fills it. Lists pass no [body]; keep it for a rare case. */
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
                    // Red like the item menu's Delete, so it stands apart from Rename.
                    val danger = MaterialTheme.colorScheme.error
                    DropdownMenuItem(text = { Text(stringResource(R.string.delete), color = danger) }, onClick = {
                        folderMenuExpanded = false
                        onDeleteFolder(selectedFolder)
                    }, leadingIcon = { Icon(NuvoriIcons.Delete, null, Modifier.size(18.dp), tint = danger) })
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
            }, null, Modifier.weight(1f).fillMaxWidth(),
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
internal fun EntryDetail(item: EntryWithDetails, viewModel: VaultViewModel, copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit, edit: () -> Unit, close: () -> Unit, modifier: Modifier, widePane: Boolean = false, openEntry: (String) -> Unit = {},
    openTag: ((String) -> Unit)? = null, openGroup: ((String) -> Unit)? = null, openFolder: ((VaultGroup) -> Unit)? = null) {
    val vaultEntries by viewModel.entries.collectAsStateWithLifecycle()
    var revealed by remember(item.entry.id) { mutableStateOf(setOf<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    // Only the open photo's id: Rotate, Crop, Set as cover and sync change its record, so the viewer gets the current one.
    var openPhotoId by remember(item.entry.id) { mutableStateOf<String?>(null) }
    var showingPhotos by remember(item.entry.id) { mutableStateOf(false) }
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
    // Mentions: what a note's chips open, and the notes that mention this item (NoteMentionsDetailUi.kt).
    val mentionLinks = rememberNoteMentionLinks(vaultEntries, viewModel, openEntry)
    val mentionedIn = rememberMentionedIn(item.entry.id, vaultEntries)
    val itemGroups = remember(item.groups) { groupsByName(item.groups.filter { it.folderType == null }) }
    var choosingGroups by rememberSaveable(item.entry.id) { mutableStateOf(false) }
    val detailContent: @Composable (PaddingValues) -> Unit = { contentPadding ->
    pendingLink?.let { link -> LinkConfirmDialog(link) { pendingLink = null } }
    Column(Modifier.fillMaxSize().padding(contentPadding).background(MaterialTheme.colorScheme.background)) {
        // The top bar: back, the item (icon, name, kind), Edit, and one menu for everything else (Delete last, in red).
        val favoriteAccent = statusColors(StatusKind.WARNING).accent
        // Notes say "Pin" where other items say "favorite".
        val isNote = item.entry.type == EntryType.NOTE
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            BackIcon(close)
            EntryLeading(item.entry, size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.entry.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // A favourite shows as a small star here (a pinned note as a pin); adding or removing it is in the menu.
                    if (item.entry.favorite && isNote) Icon(NuvoriIcons.Pin, contentDescription = stringResource(R.string.notebook_pinned),
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    else if (item.entry.favorite) Icon(NuvoriIcons.StarFilled, contentDescription = stringResource(R.string.p2e_favorite),
                        tint = favoriteAccent, modifier = Modifier.size(14.dp))
                    Text(listOfNotNull(item.entry.type.itemLabel,
                        if (item.entry.type == EntryType.PASSWORD) accountSiteLabel(item.entry) else null).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // A note's calm "Expires in 3 months" line, from its Expires row (note templates).
                if (note != null) NoteExpiryLine(item.entry.notes)
            }
            IconButton(onClick = edit, modifier = Modifier.size(48.dp)) {
                Icon(NuvoriIcons.Edit, contentDescription = stringResource(R.string.edit), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { actionsMenuExpanded = !actionsMenuExpanded }, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.More,
                        contentDescription = stringResource(if (actionsMenuExpanded) R.string.p2e_close_entry_actions else R.string.p2e_open_entry_actions),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = actionsMenuExpanded, onDismissRequest = { actionsMenuExpanded = false }) {
                    OpenWebsiteMenuItem(item.entry, viewModel) { actionsMenuExpanded = false }
                    // A note's Copy text lives here, not as a button in the middle of the note.
                    if (note != null) DropdownMenuItem(text = { Text(stringResource(R.string.copy_text)) },
                        onClick = { actionsMenuExpanded = false; copy("Note", RichNotes.plainText(note.document)) },
                        leadingIcon = { Icon(NuvoriIcons.Copy, null, Modifier.size(18.dp)) })
                    if (isNote) DropdownMenuItem(
                        text = { Text(stringResource(if (item.entry.favorite) R.string.notebook_unpin else R.string.notebook_pin)) },
                        onClick = { actionsMenuExpanded = false; viewModel.toggleFavorite(item.entry) },
                        leadingIcon = { Icon(if (item.entry.favorite) NuvoriIcons.PinOff else NuvoriIcons.Pin, null, Modifier.size(18.dp)) })
                    else DropdownMenuItem(
                        text = { Text(stringResource(if (item.entry.favorite) R.string.p2e_remove_favorite else R.string.p2e_add_favorite)) },
                        onClick = { actionsMenuExpanded = false; viewModel.toggleFavorite(item.entry) },
                        leadingIcon = {
                            if (item.entry.favorite) Icon(NuvoriIcons.StarFilled, null, Modifier.size(18.dp), tint = favoriteAccent)
                            else Icon(NuvoriIcons.Star, null, Modifier.size(18.dp))
                        })
                    DropdownMenuItem(text = { Text(stringResource(R.string.add_photo)) }, onClick = { actionsMenuExpanded = false; addPhoto() },
                        leadingIcon = { Icon(NuvoriIcons.AddPhoto, null, Modifier.size(18.dp)) })
                    DropdownMenuItem(text = { Text(stringResource(R.string.camera)) }, onClick = { actionsMenuExpanded = false; openCamera() },
                        leadingIcon = { Icon(NuvoriIcons.Camera, null, Modifier.size(18.dp)) })
                    if (item.entry.type != EntryType.AUTHENTICATOR) DropdownMenuItem(text = { Text(stringResource(R.string.duplicate)) },
                        onClick = { actionsMenuExpanded = false; viewModel.duplicateEntry(item); close() },
                        leadingIcon = { Icon(NuvoriIcons.Duplicate, null, Modifier.size(18.dp)) })
                    DropdownMenuItem(text = { Text(stringResource(if (itemGroups.isEmpty()) R.string.groups_add_to_group else R.string.groups_title)) },
                        onClick = { actionsMenuExpanded = false; choosingGroups = true },
                        leadingIcon = { Icon(NuvoriIcons.Layers, null, Modifier.size(18.dp)) })
                    // A new note like this one, every box unticked and without its photos; nothing saves until Save.
                    if (note != null) DropdownMenuItem(text = { Text(stringResource(R.string.nt_use_as_template)) },
                        onClick = {
                            actionsMenuExpanded = false
                            // The copy of a locked note is locked, also while the lock code is off, and open with it.
                            if (viewModel.locks.guards(item.entry.id, item.entry.type, item.entry.network)) viewModel.locks.copyOpened(item.entry.id)
                            viewModel.editorDrafts.addNoteFrom(item.entry.title, note.document.asTemplate(), item.entry.hasLockMark)
                        },
                        leadingIcon = { Icon(TemplateIcons.Template, null, Modifier.size(18.dp)) })
                    // Offered when a line counts as ticked in the Notes list's "4 of 12"; a normal note save.
                    val untickedNotice = stringResource(R.string.nt_all_unticked)
                    if (note != null && (note.source == RichNoteSource.RICH || note.source == RichNoteSource.PLAIN) &&
                        NoteTicks.hasTicked(item.entry.notes)) DropdownMenuItem(text = { Text(stringResource(R.string.nt_untick_all)) },
                        onClick = {
                            actionsMenuExpanded = false
                            viewModel.saveEntry(RichNotes.applyTo(item.entry, note.document.untickAll()), item.groups.map { it.id }.toSet(),
                                untickedNotice)
                        },
                        leadingIcon = { Icon(TemplateIcons.Untick, null, Modifier.size(18.dp)) })
                    AddPinMenuItem(item.entry) { actionsMenuExpanded = false }
                    LockMenuItem(item.entry, viewModel) { actionsMenuExpanded = false }
                    HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
                    val danger = MaterialTheme.colorScheme.error
                    DropdownMenuItem(text = { Text(stringResource(R.string.delete), color = danger) },
                        onClick = { actionsMenuExpanded = false; confirmDelete = true },
                        leadingIcon = { Icon(NuvoriIcons.Delete, null, Modifier.size(18.dp), tint = danger) })
                }
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (item.entry.hasLockMark) item(key = "locked") { LockedAgainChip(item.entry, viewModel) }
            // Cards use the calm wallet details (ui/cards); other cards turn over to their barcode (OtherCardsUi.kt).
            if (item.entry.type == EntryType.CARD) item(key = "wallet-card") {
                CardWalletDetails(item, viewModel, copy, authenticate, edit, close, openEntry)
            } else if (item.entry.type == EntryType.PASS) item(key = "other-card") {
                OtherCardDetails(item, viewModel, copy)
            } else if (item.entry.type == EntryType.AUTHENTICATOR) {
                item { TotpTile(item.entry, copy, {}) }
                item {
                    FieldGroup {
                        PlainRow(stringResource(R.string.account), item.entry.primaryValue, inGroup = true)
                        FieldDivider()
                        PlainRow(stringResource(R.string.code_settings), stringResource(R.string.digits_seconds, item.entry.totpDigits.toString(), item.entry.totpPeriod.toString(), item.entry.totpAlgorithm.toString()), inGroup = true)
                    }
                }
            } else if (item.entry.type == EntryType.PASSWORD) {
                item { SectionTitle(stringResource(R.string.login)) }
                item {
                    // One card for the sign-in fields: username, website and password, each copied from its own row.
                    FieldGroup {
                        PlainRow(stringResource(R.string.username), item.entry.primaryValue, copy, emptyText = stringResource(R.string.no_username), inGroup = true)
                        if (item.entry.tertiaryValue.isNotBlank()) {
                            FieldDivider()
                            PlainRow(stringResource(R.string.website), item.entry.tertiaryValue, copy, inGroup = true)
                        }
                        FieldDivider()
                        SecretRow(stringResource(R.string.password), item.entry.secondaryValue, revealed.contains("secondary"), { revealed = toggle(revealed, "secondary") }, copy, inGroup = true)
                        LocalPinDesk.current?.let { desk ->
                            rememberLinkedPins(viewModel, item.entry).forEach { pin ->
                                FieldDivider()
                                PinRow(pin, item.entry.title, desk, Modifier.heightIn(min = 60.dp))
                            }
                        }
                    }
                }
                // "Used 11 times · 2 on this phone, 9 on your other devices", unless "Show use counts" is off here.
                item { UseCountRow(item.entry.id) }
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
                item {
                    FieldGroup {
                        PlainRow(stringResource(R.string.question), item.entry.primaryValue, inGroup = true)
                        FieldDivider()
                        SecretRow(stringResource(R.string.answer), item.entry.secondaryValue, revealed.contains("secondary"), { revealed = toggle(revealed, "secondary") }, copy, inGroup = true)
                    }
                }
            } else if (item.entry.type == EntryType.AUTOFILL) {
                val profile = item.entry.autofillProfile()
                item { SectionTitle(stringResource(R.string.contact_details)) }
                if (profile != null) {
                    val fields = listOf("Full name" to profile.name, "Email" to profile.email,
                        "Mobile number" to profile.phone, "Birth date" to com.privatevault.app.autofill.birthDateLabel(profile.birthDate),
                        "Address line 1" to profile.address1,
                        "Address line 2" to profile.address2, "Flat or unit" to profile.unit,
                        "City" to profile.city, "State or region" to profile.state,
                        "PIN or postal code" to profile.postalCode, "Country" to profile.country)
                        .filter { it.second.isNotBlank() }
                    if (fields.isNotEmpty()) item {
                        FieldGroup {
                            fields.forEachIndexed { index, (label, value) ->
                                if (index > 0) FieldDivider()
                                PlainRow(label, value, copy, inGroup = true)
                            }
                        }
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
                    onLink = { pendingLink = it },
                    photo = { id -> NoteInlinePhoto(item.photos.firstOrNull { it.id == id }, viewModel) { openPhotoId = it.id } })
            }
            // Photos placed in a note's text show there; the strip keeps the rest.
            val placed = if (note?.source == RichNoteSource.RICH) RichNotes.placedPhotoIds(note.document).toSet() else emptySet()
            val stripPhotos = item.photos.filter { it.id !in placed }
            // Show: the photos full screen and bright, for a desk or a gate (ShowPhotosUi.kt).
            if (item.photos.isNotEmpty()) item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionTitle(stringResource(R.string.photos)) }
                    val showDescription = stringResource(R.string.show_button_description)
                    TextButton(onClick = { showingPhotos = true }, modifier = Modifier.semantics { contentDescription = showDescription }) {
                        Text(stringResource(R.string.show_button))
                    }
                }
            }
            if (stripPhotos.isNotEmpty()) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(stripPhotos.sortedByDescending { it.isCover }, key = { it.id }) { photo ->
                            EncryptedPhoto(photo, viewModel) { openPhotoId = photo.id }
                        }
                    }
                }
            }
            mentionedInItems(mentionedIn, openEntry) { SectionTitle(it) }
            if (item.entry.type != EntryType.NOTE && item.entry.notes.isNotBlank()) {
                item { SectionTitle(stringResource(R.string.notes)) }
                item { PlainRow(stringResource(R.string.additional_details), item.entry.notes) }
            }
            // A group opens its page, a folder its list, and a tag opens search with the tag typed in.
            if (itemGroups.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.groups_title)) }
                item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemGroups.forEach { group -> GroupChip(group.name, openGroup?.let { open -> { open(group.id) } }) }
                    ChangeGroupsChip { choosingGroups = true }
                } }
            }
            val folders = item.groups.filter { it.folderType != null }
            if (folders.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.groups_folder)) }
                item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    folders.forEach { folder -> FolderChip(folder.name, openFolder?.let { open -> { open(folder) } }) }
                } }
            }
            val tagLabels = com.privatevault.app.notes.NotebookList.tags(item.entry.tags)
            if (tagLabels.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.tags)) }
                item { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tagLabels.forEach { tagName -> TagChip(tagName, openTag?.let { open -> { open(tagName) } }) }
                } }
            }
            item(key = "on-your-devices") { OnYourDevicesLine(item.entry.id, item.entry.updatedAt, viewModel) }
        }
    }
    }
    Box(modifier.background(MaterialTheme.colorScheme.background)) {
        CompositionLocalProvider(LocalNoteMentions provides mentionLinks) { detailContent(PaddingValues()) }
    }
    if (confirmDelete) AlertDialog(
        modifier = wideDialogModifier,
        properties = wideDialogProperties,
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.delete_2, item.entry.title.toString())) },
        text = { Text(deleteItemText(viewModel, item.entry)) },
        confirmButton = { DeleteButton(onClick = { viewModel.deleteEntry(item); confirmDelete = false; close() }) },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } }
    )
    val openPhoto = com.privatevault.app.photos.ViewerRules.shown(item.photos, openPhotoId) { it.id }
    if (openPhoto != null) PhotoViewer(openPhoto, viewModel, { openPhotoId = null })
    // A photo deleted elsewhere closes the viewer for good, so it can't open by itself later.
    else if (openPhotoId != null) LaunchedEffect(openPhotoId) { openPhotoId = null }
    if (showingPhotos) ShowPhotos(item.photos, viewModel) { showingPhotos = false }
    if (choosingGroups) ItemGroupsSheet(item, viewModel) { choosingGroups = false }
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
    // A new picture (its file name changes with every Rotate and Crop) starts fitted, with cropping over.
    var cropping by remember(photo.encryptedFileName) { mutableStateOf(false) }
    var crop by remember { mutableStateOf(com.privatevault.app.security.PhotoCrop()) }
    var edgeControls by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    // A cover from before covers in lists, on a note, contact details or a security question: Show in lists.
    val viewerEntries by viewModel.entries.collectAsStateWithLifecycle()
    val viewerContext = LocalContext.current
    val coverType = viewerEntries.firstOrNull { it.entry.id == photo.entryId }?.entry?.type
    val coverWaits = coverType != null && com.privatevault.app.photos.CoverRules.showsCover(coverType.name) &&
        CoverListSetting.waits(viewerContext, photo)
    val bytes = remember(photo.id, photo.encryptedFileName) { viewModel.loadPhoto(photo) }
    val bitmap = remember(bytes) { bytes?.let { runCatching { decodePhoto(it, 4096) }.getOrNull() } }
    DisposableEffect(bytes) { onDispose { bytes?.fill(0) } }
    var scale by remember(photo.encryptedFileName) { mutableFloatStateOf(1f) }
    var offset by remember(photo.encryptedFileName) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val transformState = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        offset += pan
    }
    val scope = rememberCoroutineScope()
    // The photo's record as the vault holds it now, which a tap can see a moment before this screen redraws.
    fun newest(): VaultPhoto? = viewModel.photoNow(photo)
    // One edit at a time, each starting from the picture on screen.
    fun edit(start: (VaultPhoto) -> kotlinx.coroutines.Job) {
        val current = newest() ?: return
        if (!com.privatevault.app.photos.ViewerRules.mayEdit(busy, photo.encryptedFileName, current.encryptedFileName)) return
        busy = true
        val job = start(current)
        scope.launch { job.join(); cropping = false; busy = false }
    }
    fun transform(rotation: Float = 0f, region: com.privatevault.app.security.PhotoCrop? = null) =
        edit { viewModel.transformPhoto(it, rotation, region) }
    val back: () -> Unit = { if (!busy) { if (cropping) cropping = false else close() } }
    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
    Dialog(onDismissRequest = back, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        BackHandler { back() }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(safeInsets)) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = back, enabled = !busy, modifier = Modifier.size(48.dp)) { Icon(NuvoriIcons.Back, stringResource(R.string.back), Modifier.size(22.dp)) }
                    Text(stringResource(if (cropping) R.string.p2e_crop_photo else R.string.p2e_photo), style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).semantics { heading() })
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
                // One row of same-size buttons: the edits, then Delete last and in red. Cropping has one main action, Save crop.
                FlowRow(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (cropping) {
                        SettingsSecondaryButton(stringResource(R.string.reset), { crop = com.privatevault.app.security.PhotoCrop() }, enabled = !busy, fill = false)
                        SettingsSecondaryButton(stringResource(if (edgeControls) R.string.p2e_hide_sliders else R.string.p2e_adjust_edges),
                            { edgeControls = !edgeControls }, enabled = !busy, fill = false)
                        SettingsPrimaryButton(stringResource(if (busy) R.string.p2e_saving else R.string.p2e_save_crop), { transform(region = crop) },
                            enabled = !busy, fill = false)
                    } else {
                        SettingsSecondaryButton(stringResource(R.string.rotate), { transform(rotation = 90f) }, enabled = !busy && bitmap != null, fill = false)
                        SettingsSecondaryButton(stringResource(R.string.crop), { crop = com.privatevault.app.security.PhotoCrop(); cropping = true },
                            enabled = !busy && bitmap != null, fill = false)
                        // A cover from before covers in lists waits for Show in lists (CoverRules.listed).
                        if (coverWaits) SettingsSecondaryButton(stringResource(R.string.covers_show_in_lists),
                            { viewModel.showCoverInLists(photo) }, enabled = !busy, fill = false)
                        else SettingsSecondaryButton(stringResource(if (photo.isCover) R.string.p2e_cover_photo else R.string.p2e_set_as_cover),
                            { edit { viewModel.setCoverPhoto(it) } }, enabled = !busy && !photo.isCover, fill = false)
                        SettingsDangerButton(stringResource(R.string.delete), { confirmDelete = true }, enabled = !busy, fill = false)
                    }
                }
            }
        }
        if (confirmDelete) PhotoDeleteDialog(photo.id, viewerEntries.firstOrNull { it.entry.id == photo.entryId }?.entry,
            enabled = !busy, onCancel = { confirmDelete = false }, onDelete = {
                // Once, even when tapped twice.
                if (confirmDelete) { confirmDelete = false; newest()?.let { viewModel.deletePhoto(it) }; close() }
            })
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text.uppercase(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold, letterSpacing = .8.sp, modifier = Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() })
}

/** The fields of one section in a single flat card; put [FieldDivider] between them. */
@Composable
private fun FieldGroup(content: @Composable ColumnScope.() -> Unit) {
    HairlineCard(Modifier.fillMaxWidth()) { Column(content = content) }
}

/** The line between two fields of a [FieldGroup]. */
@Composable
private fun FieldDivider() {
    HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.hairline)
}

/**
 * One labelled field, with a copy button when copying makes sense. On its own it is a flat card; [inGroup] draws
 * just the row, for a [FieldGroup].
 */
@Composable
private fun PlainRow(label: String, value: String, copy: ((String, String) -> Unit)? = null, emptyText: String = "Not set",
    inGroup: Boolean = false) {
    val row: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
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
    if (inGroup) row() else HairlineCard(Modifier.fillMaxWidth()) { row() }
}

/** A hidden field. Hold or tap the eye to reveal; copy never reveals. [inGroup] draws just the row, for a [FieldGroup]. */
@Composable
private fun SecretRow(label: String, value: String, revealed: Boolean, toggle: () -> Unit, copy: (String, String) -> Unit,
    inGroup: Boolean = false) {
    val row: @Composable () -> Unit = {
        // A tap copies (copy never reveals); a long press reveals.
        Row(Modifier.fillMaxWidth().clip(if (inGroup) androidx.compose.ui.graphics.RectangleShape else NuvoriShapes.Card)
            .combinedClickable(onClick = { if (value.isNotBlank()) copy(label, value) }, onLongClick = toggle)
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
    if (inGroup) row() else HairlineCard(Modifier.fillMaxWidth()) { row() }
}

@Composable
private fun AutofillFormAvailability(refreshCopy: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("vault_preferences", android.content.Context.MODE_PRIVATE) }
    var enabled by remember { mutableStateOf(preferences.getBoolean("autofill_unlocked_profiles", false)) }
    var offerLocked by remember { mutableStateOf(com.privatevault.app.autofill.AutofillPreferences.offerLockedProfiles(context)) }
    // The same two settings as Settings > Autofill, for every saved profile; their explanations are behind (i).
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SettingsGroup(stringResource(R.string.form_filling)) {
            SettingsToggleRow(stringResource(R.string.offer_to_fill_contact_details), offerLocked, { selected ->
                offerLocked = selected
                com.privatevault.app.autofill.AutofillPreferences.setOfferLockedProfiles(context, selected)
            }, info = SettingsInfo(stringResource(R.string.offer_to_fill_contact_details),
                stringResource(R.string.forms_show_unlock_to_fill_your_details_a)))
            SettingsRowDivider(inset = false)
            SettingsToggleRow(stringResource(R.string.fill_without_vault_unlock), enabled, { selected ->
                enabled = selected
                preferences.edit().putBoolean("autofill_unlocked_profiles", selected).apply()
                if (selected) refreshCopy()
                else com.privatevault.app.autofill.UnlockedProfileStore(context).clear()
            }, info = SettingsInfo(stringResource(R.string.fill_without_vault_unlock),
                stringResource(R.string.on_forms_fill_these_details_from_an_encr)))
            SettingsRowDivider(inset = false)
            SettingsRow(stringResource(R.string.choose_nuvori_for_autofill), onClick = {
                runCatching {
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                        android.net.Uri.parse("package:${context.packageName}")))
                }
            }, end = RowEnd.External)
        }
        // Kept in view while it's on: these details then fill without the master password.
        if (enabled) SettingsNote(stringResource(R.string.sc_profile_unlocked_warning), warning = true)
    }
}

@Composable private fun EmptyDetail(modifier: Modifier) = Box(modifier, contentAlignment = Alignment.Center) { Text(stringResource(R.string.select_an_entry_to_see_its_details), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f)) }

@Composable
internal fun SettingsDialog(viewModel: VaultViewModel, initialImportChoice: FirstRunChoice? = null,
    copyPairingLink: (String) -> Unit = {}, initialPage: String? = null, openPasswordHealth: (() -> Unit)? = null,
    lockDesk: LockDesk? = null, close: () -> Unit) {
    val passkeys by viewModel.passkeys.collectAsStateWithLifecycle()
    val pairedDevices by viewModel.pairedDevices.collectAsStateWithLifecycle()
    val recoveryKit by viewModel.recoveryKit.collectAsStateWithLifecycle()
    val savedAuthenticatorEntries by viewModel.entries.collectAsStateWithLifecycle()
    val passkeyTransfer by viewModel.passkeyTransferPreview.collectAsStateWithLifecycle()
    val passwordDuplicateReview by viewModel.passwordDuplicateReview.collectAsStateWithLifecycle()
    var deletePasskey by remember { mutableStateOf<com.privatevault.app.data.PasskeySummary?>(null) }
    var confirmPasswordDuplicateDelete by remember { mutableStateOf(false) }
    // Old page names (from Help, search or a saved link) open the page that holds their settings now.
    val startPage = SettingsPages.canonical(initialPage)
    var page by remember { mutableStateOf<String?>(when (initialImportChoice) {
        FirstRunChoice.JOIN, FirstRunChoice.FROM_PC -> SettingsPages.DEVICES
        FirstRunChoice.RESTORE -> SettingsPages.BACKUP
        FirstRunChoice.BROWSER_IMPORT -> SettingsPages.IMPORT
        else -> startPage
    }) }
    var pendingInterval by remember { mutableStateOf<Long?>(null) }
    var confirmRemoveWatchCodes by remember { mutableStateOf(false) }
    // A page opened from a link on another page (Import > Restore a backup) goes back to that page.
    var returnTo by remember { mutableStateOf<String?>(null) }
    // Set by a page that has its own sub-pages (Devices & sync), so the top bar's arrow closes the sub-page first.
    var innerBack by remember { mutableStateOf<(() -> Unit)?>(null) }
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
    LaunchedEffect(page) { if (page == SettingsPages.WATCH) viewModel.followWatch() }
    LaunchedEffect(page) {
        if (page == SettingsPages.PASSKEYS) viewModel.refreshPasskeys()
        if (page != SettingsPages.IMPORT_CODES) {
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
    val chooseExport = {
        viewModel.externalFlowActive = true
        importPasswords.launch(arrayOf("text/*", "application/csv", "application/json", "application/vnd.ms-excel", "application/octet-stream"))
    }
    val importPasskeys: () -> Unit = {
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
    }

    // Back goes one level up: a sub-page to its page, a page to the Settings list. A page that
    // Settings was opened on (from Home, search or a banner) closes Settings again.
    val back: () -> Unit = {
        val inner = innerBack
        if (inner != null) inner()
        else if (page == null || page == startPage && startPage != null) close()
        else {
            val up = SettingsPages.parent(page)
            page = up ?: returnTo
            if (up == null) returnTo = null
        }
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
                    recoveryKitOn = when (recoveryKit) {
                        is RecoveryKitInfo.On -> true
                        RecoveryKitInfo.None -> false
                        else -> null
                    },
                    pairedDevices = pairedDevices.count { it.status == com.privatevault.app.sync.MemberStatus.ACTIVE.name },
                    lockCodeOn = when (viewModel.locks.view.collectAsStateWithLifecycle().value.state) {
                        LockState.ON -> true
                        LockState.OFF -> false
                        LockState.UNKNOWN -> null
                    },
                )) { returnTo = null; page = it }
            }
            if (page == SettingsPages.APPEARANCE) {
                val siteIconContext = androidx.compose.ui.platform.LocalContext.current
                SettingsGroup(null) {
                    SettingsChoiceRow(stringResource(R.string.theme), lightMode, listOf(
                        SettingsChoice(false, stringResource(R.string.settings_value_dark)),
                        SettingsChoice(true, stringResource(R.string.settings_value_light)),
                    ), onSelect = { on ->
                        viewModel.setLightMode(on)
                        viewModel.notify(context.getString(if (on) R.string.pages_light_on else R.string.pages_dark_on), StatusKind.SUCCESS)
                    }, icon = if (lightMode) NuvoriIcons.Sun else NuvoriIcons.Moon)
                    SettingsRowDivider()
                    val iconsTitle = stringResource(R.string.website_icons)
                    SettingsToggleRow(iconsTitle, SiteIconSettings.enabled(siteIconContext), { on ->
                        SiteIconSettings.set(siteIconContext, on)
                    }, icon = NuvoriIcons.Palette,
                        info = SettingsInfo(iconsTitle, stringResource(R.string.logos_for_popular_sites_are_built_in_ico)))
                    SettingsRowDivider()
                    val coversTitle = stringResource(R.string.covers_in_lists)
                    SettingsToggleRow(coversTitle, CoverListSetting.enabled(siteIconContext), { on ->
                        CoverListSetting.set(siteIconContext, on)
                    }, icon = NuvoriIcons.Photo, info = SettingsInfo(coversTitle, stringResource(R.string.covers_in_lists_info)))
                }
                val storedAppearance by viewModel.appearance.collectAsStateWithLifecycle()
                AppearanceColorSections(storedAppearance.appearance.accent, storedAppearance.appearance.surface,
                    pendingSyncNote = storedAppearance.pendingSync && pairedDevices.any { it.status == com.privatevault.app.sync.MemberStatus.ACTIVE.name }) { accent, surface ->
                    viewModel.setAppearance(accent, surface)
                }
                // Use counts moved here from Autofill; Reset use counts is red and last on the page.
                UseCountsSettings(onUsageCleared = {
                    viewModel.notify(context.getString(R.string.pages_use_counts_reset_done), StatusKind.SUCCESS)
                })
            }
            if (page == SettingsPages.HOME_LAYOUT) HomeLayoutPage(HomeLayoutStore.layout(context), onReset = {
                HomeLayoutStore.set(context, HomeLayout())
                viewModel.notify(context.getString(R.string.hl_reset_done), StatusKind.SUCCESS)
            }) { HomeLayoutStore.set(context, it) }
            if (page == SettingsPages.RECENTLY_DELETED) RecentlyDeletedPage(viewModel)
            if (page == SettingsPages.SIGN_INS) SignInMethodsPage(viewModel)
            if (page == SettingsPages.LOCK_CODE) LockCodePage(viewModel, lockDesk) { returnTo = page; page = SettingsPages.DEVICES }
            if (page == "Android devices" && initialImportChoice == FirstRunChoice.FROM_PC) PairPcAfterPhoneGone()
            if (page == "Android devices") DeviceSyncSettings(viewModel, copyPairingLink,
                joiningExisting = initialImportChoice == FirstRunChoice.JOIN, setBack = { innerBack = it })
            if (page == SettingsPages.HELP) HelpPage { destination ->
                if (destination == "Vault") close() else page = SettingsPages.canonical(destination)
            }
            if (page == SettingsPages.PASSKEYS) {
                val useTitle = stringResource(R.string.pages_passkeys_use_nuvori)
                val useInfo = SettingsInfo(useTitle, infoText(stringResource(R.string.create_passkeys_from_a_supported_website),
                    stringResource(R.string.supports_es256_passkeys_for_websites_and)))
                SettingsGroup(null) {
                    // The same Android screen as Autofill's Passwords & passkeys in apps. Before Android 14 the row is
                    // off and says why.
                    if (android.os.Build.VERSION.SDK_INT >= 34) {
                        SettingsRow(useTitle, icon = NuvoriIcons.Passkey, end = RowEnd.External, info = useInfo, onClick = {
                            runCatching { androidx.credentials.CredentialManager.create(context).createSettingsPendingIntent().send() }
                        })
                        SettingsRowDivider()
                        PasskeySheetSection { viewModel.refreshPasskeys() }
                    } else SettingsRow(useTitle, onClick = null, icon = NuvoriIcons.Passkey, enabled = false, end = RowEnd.Action,
                        supporting = stringResource(R.string.pages_passkeys_needs_14), info = useInfo)
                    SettingsRowDivider()
                    SettingsRow(stringResource(R.string.settings_passkeys_import_row), { returnTo = page; page = SettingsPages.IMPORT },
                        icon = NuvoriIcons.Import)
                }
                // Manager view: icon, site and account per passkey, details on tap; then, folded away, the ledger and the requests.
                val passkeyPage by viewModel.passkeyPage.collectAsStateWithLifecycle()
                SavedPasskeysSection(passkeyPage) { info ->
                    deletePasskey = com.privatevault.app.data.PasskeySummary(info.id, info.rpId, info.username, info.createdAt)
                }
                var troubleshooting by rememberSaveable { mutableStateOf(false) }
                SettingsGroup(null) {
                    SettingsExpanderRow(stringResource(R.string.pages_passkeys_troubleshooting), troubleshooting,
                        { troubleshooting = !troubleshooting }, icon = NuvoriIcons.Wrench,
                        supporting = stringResource(R.string.pages_passkeys_troubleshooting_supporting))
                }
                if (troubleshooting) {
                    PasskeyHistorySection(passkeyPage.history, viewModel::clearPasskeyHistory)
                    if (android.os.Build.VERSION.SDK_INT >= 34) PasskeyRequestsSection()
                }
            }
            if (page == SettingsPages.IMPORT_CODES) {
                val exportTitle = stringResource(R.string.choose_an_export)
                SettingsGroup(exportTitle, info = SettingsInfo(exportTitle, infoText(stringResource(R.string.in_google_authenticator_choose_transfer),
                    stringResource(R.string.you_can_also_scan_a_standard_totp_setup)))) {
                    SettingsRow(stringResource(R.string.scan_transfer_qr), icon = NuvoriIcons.Scan, end = RowEnd.Action,
                        supporting = stringResource(R.string.pages_import_codes_scan_supporting), onClick = {
                            if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) authenticatorScanner = true
                            else authenticatorPermission.launch(android.Manifest.permission.CAMERA)
                        })
                    SettingsRowDivider()
                    SettingsRow(stringResource(R.string.choose_qr_image), icon = Icons.Outlined.PhotoLibrary, end = RowEnd.Action,
                        onClick = { viewModel.externalFlowActive = true; authenticatorImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
                    SettingsRowDivider()
                    SettingsRow(stringResource(R.string.choose_oneauth_json_or_totp_text_file), icon = Icons.Outlined.Description, end = RowEnd.Action,
                        onClick = { viewModel.externalFlowActive = true; authenticatorFile.launch(arrayOf("application/json", "text/plain", "text/*", "application/octet-stream")) })
                }
                // A security warning about plaintext files: kept in view.
                SettingsNote(stringResource(R.string.plaintext_totp_files_contain_readable_se), warning = true)
                authenticatorError?.let { StatusBanner(kind = StatusKind.ERROR, message = it) }
                SkippedCodesList(authenticatorSkipped)
                if (authenticatorPages.isNotEmpty()) {
                    val expected = authenticatorPages.values.first().batchSize
                    val accounts = authenticatorPages.toSortedMap().values.flatMap { it.accounts }
                    val statuses = remember(authenticatorPages, savedAuthenticatorEntries) {
                        com.privatevault.app.security.authenticatorImportStatuses(savedAuthenticatorEntries.map { it.entry }, accounts)
                    }
                    val newLabel = stringResource(R.string.pages_import_status_new)
                    val savedLabel = stringResource(R.string.pages_import_status_saved)
                    val conflictLabel = stringResource(R.string.pages_import_status_conflict)
                    // The review: one row per account with its status, then the note, what's left out, Clear, and Import last.
                    // A file or single QR is one complete batch: "1 of 1 QR page scanned" would be wrong for a file.
                    SettingsGroup(if (expected == 1) stringResource(R.string.pages_import_codes_accounts)
                        else stringResource(R.string.pages_import_codes_pages, authenticatorPages.size, expected),
                        info = SettingsInfo(stringResource(R.string.import_codes), stringResource(R.string.review_these_accounts_before_saving_impo))) {
                        // Up to 1,000 codes: list the first 200, then a count, so the page stays quick.
                        accounts.zip(statuses).take(200).forEachIndexed { index, (account, status) ->
                            val chip = when (status) {
                                com.privatevault.app.security.AuthenticatorImportStatus.NEW -> RowEnd.Chip(StatusKind.SUCCESS, newLabel, chevron = false)
                                com.privatevault.app.security.AuthenticatorImportStatus.ALREADY_SAVED -> RowEnd.Chip(StatusKind.NEUTRAL, savedLabel, chevron = false)
                                com.privatevault.app.security.AuthenticatorImportStatus.CONFLICT -> RowEnd.Chip(StatusKind.WARNING, conflictLabel, chevron = false)
                            }
                            if (index > 0) SettingsRowDivider(inset = false)
                            SettingsRow(account.issuer.ifBlank { account.account }, onClick = null,
                                modifier = Modifier.semantics(mergeDescendants = true) {},
                                supporting = account.account.takeIf { account.issuer.isNotBlank() && it.isNotBlank() }, end = chip)
                        }
                    }
                    SettingsNote(stringResource(R.string.pages_import_codes_review))
                    ImportCodesFooter(accounts.size - 200, authenticatorPages.values.flatMap { it.skipped })
                    if (authenticatorPages.size < expected)
                        StatusBanner(kind = StatusKind.INFO, message = stringResource(R.string.scan_the_remaining_qr_pages_to_continue))
                    SettingsGroup(null) {
                        SettingsRow(stringResource(R.string.clear_scanned_pages), { authenticatorPages = emptyMap(); authenticatorError = null },
                            icon = NuvoriIcons.Close, end = RowEnd.Action)
                    }
                    SettingsPrimaryButton(stringResource(R.string.import_codes), icon = NuvoriIcons.Check, enabled = authenticatorPages.size == expected && accounts.isNotEmpty(), onClick = {
                        viewModel.importAuthenticatorAccounts(accounts)
                        authenticatorPages = emptyMap()
                    })
                }
            }
            if (page == SettingsPages.AUTOFILL) {
                AutofillPreference(viewModel::refreshAutofillCopy,
                    openSignIns = { returnTo = page; page = SettingsPages.SIGN_INS },
                    nfc = {
                        NfcPreference(nfcEnabled, viewModel.nfcSupported) { on ->
                            viewModel.setNfcEnabled(on)
                            viewModel.notify(context.getString(if (on) R.string.pages_nfc_on else R.string.pages_nfc_off), StatusKind.SUCCESS)
                        }
                    })
            }
            if (page == SettingsPages.WIDGET) WidgetSettingsPage()
            if (page == SettingsPages.QUICK_COPY) {
                SettingsGroup(null) {
                    val tileTitle = stringResource(R.string.add_quick_copy_tile)
                    SettingsRow(tileTitle, { requestVaultCodesTile(context) }, icon = Icons.Outlined.AppShortcut, end = RowEnd.Action,
                        supporting = stringResource(R.string.pages_quick_copy_tile_supporting),
                        info = SettingsInfo(stringResource(R.string.quick_copy_tile), stringResource(R.string.copy_passwords_codes_card_details_and_se)))
                    SettingsRowDivider()
                    CodeAppDetectionPreference()
                }
            }
            if (page == SettingsPages.WATCH) {
                val watches = watchConnection.names
                // Live status: kept in view.
                if (security.watchSyncEnabled) WatchStatusBanner(watchConnection)
                else StatusBanner(kind = StatusKind.INFO, title = stringResource(R.string.watch_sync_is_off),
                    message = if (watchConnection.erasing) stringResource(R.string.watch_group_erasing)
                        else if (!watches.isNullOrEmpty()) stringResource(R.string.pages_watch_connected_off, watches.joinToString())
                        else stringResource(R.string.pages_watch_connect_hint))
                SettingsPrimaryButton(stringResource(if (security.watchSyncEnabled && !watchConnection.needsConnect) R.string.pages_watch_sync_now
                    else R.string.pages_watch_connect),
                    icon = Icons.Outlined.Watch, onClick = viewModel::connectWatch)
                if (security.watchSyncEnabled && watchConnection.legacyKey)
                    SettingsNote(stringResource(R.string.tap_sync_codes_now_once_with_the_watch_c))
                SettingsGroup(null) {
                    SettingsInfoRow(SettingsInfo(stringResource(R.string.how_watch_sync_works), infoText(
                        stringResource(R.string.install_nuvori_on_the_watch_and_connect),
                        stringResource(R.string.nuvori_sends_updated_accounts_after_you),
                        stringResource(R.string.watch_status_info),
                        stringResource(R.string.on_the_watch_tap_a_code_to_show_it_full),
                        stringResource(R.string.watch_tile_and_shortcut_info),
                        stringResource(R.string.watch_codes_logos_and_order),
                        stringResource(R.string.sync_may_use_google_s_encrypted_wear_os))),
                        supporting = stringResource(R.string.pages_watch_requirements))
                }
                if (security.watchSyncEnabled) SettingsGroup(null) {
                    SettingsRow(stringResource(R.string.remove_codes_from_watch), { confirmRemoveWatchCodes = true },
                        icon = Icons.Outlined.DeleteOutline, end = RowEnd.Action, danger = true)
                }
            }
            if (page == SettingsPages.BACKUP) {
                // A fixed order. After setup with "Restore a backup", a banner and the one main button come first.
                val restoreFirst = initialImportChoice == FirstRunChoice.RESTORE
                if (restoreFirst) {
                    StatusBanner(kind = StatusKind.INFO, message = stringResource(R.string.pages_backup_restore_first))
                    DriveRestoreSection(viewModel, primary = true)
                }
                DriveBackupCard(viewModel, primary = !restoreFirst)
                val fileTitle = stringResource(R.string.encrypted_backup)
                SettingsGroup(fileTitle, info = SettingsInfo(fileTitle, infoText(stringResource(R.string.save_your_vault_to_a_pvault_file_protect),
                    stringResource(R.string.a_cloud_file_provider_may_upload_an_encr)))) {
                    SettingsRow(stringResource(R.string.pages_backup_file_export), { action = "export" }, icon = NuvoriIcons.Upload,
                        end = RowEnd.Action)
                    SettingsRowDivider()
                    SettingsRow(stringResource(R.string.pages_backup_file_restore), { action = "restore" }, icon = NuvoriIcons.History,
                        end = RowEnd.Action)
                }
                if (!restoreFirst) DriveRestoreSection(viewModel, primary = false)
                DriveBackupTurnOffRow(viewModel)
            }
            if (page == SettingsPages.IMPORT) {
                // After setup with "Import passwords": a banner and the one main button come first.
                val firstRun = initialImportChoice == FirstRunChoice.BROWSER_IMPORT
                if (firstRun) {
                    StatusBanner(kind = StatusKind.INFO, message = stringResource(R.string.pages_import_first))
                    SettingsPrimaryButton(stringResource(R.string.choose_password_export), onClick = chooseExport, icon = NuvoriIcons.Import)
                }
                SettingsGroup(null) {
                    if (!firstRun) {
                        val passwordsTitle = stringResource(R.string.pages_import_passwords_row)
                        SettingsRow(passwordsTitle, chooseExport, icon = NuvoriIcons.Password, end = RowEnd.Action,
                            supporting = stringResource(R.string.pages_import_passwords_supporting),
                            info = SettingsInfo(passwordsTitle, stringResource(R.string.choose_a_password_csv_from_a_browser_or)))
                        SettingsRowDivider()
                    }
                    SettingsRow(stringResource(R.string.settings_page_import_codes), { page = SettingsPages.IMPORT_CODES },
                        icon = NuvoriIcons.Code, supporting = stringResource(R.string.settings_import_codes_row))
                    SettingsRowDivider()
                    val passkeysTitle = stringResource(R.string.pages_import_passkeys_row)
                    SettingsRow(if (transferBusy) stringResource(R.string.pages_import_passkeys_waiting) else passkeysTitle, importPasskeys,
                        icon = NuvoriIcons.Passkey, enabled = !transferBusy, end = RowEnd.Action,
                        info = SettingsInfo(passkeysTitle, infoText(stringResource(R.string.android_will_show_managers_that_support),
                            stringResource(R.string.supports_es256_passkeys_for_websites_and))))
                    SettingsRowDivider()
                    SettingsRow(stringResource(R.string.settings_import_restore_row), { returnTo = page; page = SettingsPages.BACKUP },
                        icon = NuvoriIcons.History, supporting = stringResource(R.string.settings_import_restore_supporting))
                }
                // A security warning about the files being imported: kept in view.
                SettingsNote(stringResource(R.string.export_files_contain_readable_passwords), warning = true)
            }
            if (page == SettingsPages.EXPORT) PlainExportSection(viewModel)
            if (page == SettingsPages.PASSWORD_TOOLS) SettingsGroup(null) {
                openPasswordHealth?.let {
                    PasswordHealthSettingsSection(it)
                    SettingsRowDivider()
                }
                val duplicatesTitle = stringResource(R.string.pages_tools_duplicates)
                SettingsRow(duplicatesTitle, { viewModel.checkPasswordDuplicates() }, icon = NuvoriIcons.Duplicate, end = RowEnd.Action,
                    info = SettingsInfo(duplicatesTitle, stringResource(R.string.find_password_entries_whose_saved_fields)))
            }
            if (page == SettingsPages.SECURITY) {
                val hasPairedDevices = pairedDevices.any { it.status == com.privatevault.app.sync.MemberStatus.ACTIVE.name }
                // While paired, Change master password follows the group's rules (VaultViewModel.changePassword): the
                // managing phone changes the shared password and the other devices switch to it; any other device is
                // told which device can. The same check decides what Forgot it? offers.
                var group by remember(hasPairedDevices) { mutableStateOf<ForgotPasswordCheck?>(null) }
                LaunchedEffect(hasPairedDevices) { if (hasPairedDevices) group = viewModel.forgotPasswordCheck() }
                val canChange = canChangeMasterPassword(hasPairedDevices, group?.role)
                val afterLeaving = stringResource(R.string.pages_lock_after_leaving)
                val whileOpen = stringResource(R.string.pages_lock_while_open)
                val askPassword = stringResource(R.string.pages_lock_ask_password)
                SettingsGroup(null) {
                    SettingsRow(stringResource(R.string.lock_now), icon = NuvoriIcons.Lock, end = RowEnd.Action, onClick = {
                        viewModel.notify(context.getString(R.string.pages_vault_locked), StatusKind.NEUTRAL)
                        viewModel.lock(LockReason.MANUAL); close()
                    })
                    SettingsRowDivider()
                    SettingsChoiceRow(afterLeaving, security.backgroundTimeoutMs, listOf(
                        SettingsChoice(0L, stringResource(R.string.pages_lock_immediately)),
                        SettingsChoice(10_000L, stringResource(R.string.pages_lock_10_seconds)),
                        SettingsChoice(30_000L, stringResource(R.string.pages_lock_30_seconds)),
                        SettingsChoice(60_000L, stringResource(R.string.pages_lock_1_minute)),
                        SettingsChoice(300_000L, stringResource(R.string.pages_lock_5_minutes)),
                    ), onSelect = { viewModel.setBackgroundTimeout(it) }, icon = NuvoriIcons.LogOut,
                        supporting = stringResource(R.string.pages_lock_after_leaving_supporting))
                    SettingsRowDivider()
                    SettingsChoiceRow(whileOpen, security.inactivityTimeoutMs, listOf(
                        SettingsChoice(60_000L, stringResource(R.string.pages_lock_1_minute)),
                        SettingsChoice(300_000L, stringResource(R.string.pages_lock_5_minutes)),
                        SettingsChoice(900_000L, stringResource(R.string.pages_lock_15_minutes)),
                        SettingsChoice(1_800_000L, stringResource(R.string.pages_lock_30_minutes)),
                    ), onSelect = { viewModel.setInactivityTimeout(it) }, icon = NuvoriIcons.History,
                        info = SettingsInfo(whileOpen, stringResource(R.string.the_countdown_starts_after_your_last_int)))
                }
                SettingsGroup(stringResource(R.string.master_password)) {
                    // 1 week asks first (the dialog below); the shorter ones apply at once, as before.
                    SettingsChoiceRow(askPassword, security.masterPasswordIntervalMs, listOf(
                        SettingsChoice(0L, stringResource(R.string.pages_ask_every_unlock)),
                        SettingsChoice(86_400_000L, stringResource(R.string.pages_ask_after_day)),
                        SettingsChoice(604_800_000L, stringResource(R.string.pages_ask_after_week)),
                    ), onSelect = { value ->
                        if (value >= 604_800_000L) pendingInterval = value
                        else viewModel.setMasterPasswordInterval(value)
                    }, icon = NuvoriIcons.Shield, note = stringResource(R.string.pages_lock_ask_note),
                        info = SettingsInfo(askPassword, stringResource(R.string.how_often_nuvori_asks_for_your_master_pa)))
                    SettingsRowDivider()
                    val changeTitle = stringResource(R.string.change_master_password)
                    SettingsRow(changeTitle, { action = "password" }, icon = NuvoriIcons.Password, enabled = canChange,
                        end = RowEnd.Action,
                        supporting = if (hasPairedDevices && group == null) stringResource(R.string.forgot_password_checking) else null,
                        info = SettingsInfo(changeTitle, stringResource(R.string.existing_backup_files_keep_their_origina)))
                    if (hasPairedDevices) {
                        SettingsRowDivider()
                        val forgotTitle = stringResource(R.string.pages_forgot_password_row)
                        SettingsRow(forgotTitle, { action = "forgot" }, icon = NuvoriIcons.Question, end = RowEnd.Action,
                            info = SettingsInfo(forgotTitle, stringResource(R.string.forgot_password_paired_note)))
                    }
                }
                // Why Change master password works the way it does while paired, or why it is off: kept in view.
                if (hasPairedDevices) when (group?.role) {
                    null -> Unit
                    ForgotPasswordRole.MANAGING, ForgotPasswordRole.ALONE -> StatusBanner(kind = StatusKind.INFO,
                        message = stringResource(R.string.pages_change_password_managing))
                    ForgotPasswordRole.NOT_MANAGING -> {
                        val changeThere = group?.detail?.let { stringResource(R.string.pages_change_password_other, it) }
                            ?: stringResource(R.string.pages_change_password_other_unnamed)
                        val lostLine = lostManagerLine(viewModel)
                        // Once the managing device is marked as lost, only the way out is true.
                        StatusBanner(kind = StatusKind.WARNING, message = if (lostLine == null) changeThere
                                else if (managerMarkedLost(viewModel)) lostLine else "$changeThere $lostLine",
                            actionLabel = if (lostLine == null) null else stringResource(R.string.lost_open_devices),
                            onAction = { returnTo = page; page = SettingsPages.DEVICES })
                    }
                    ForgotPasswordRole.WAITING -> StatusBanner(kind = StatusKind.WARNING,
                        message = group?.detail ?: stringResource(R.string.forgot_password_check_failed))
                }
            }
            if (page == SettingsPages.RECOVERY_KIT) RecoveryKitSection(viewModel)
            if (page == SettingsPages.WAYS_BACK_IN) WaysBackInPage(viewModel) { returnTo = page; page = it }
            if (page == SettingsPages.ABOUT) {
                // Header: the app and its version.
                Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsIconBadge(NuvoriIcons.Shield)
                    Text(stringResource(R.string.nuvori_2), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() })
                    Text(stringResource(R.string.pages_about_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SettingsGroup(null) {
                    CheckForUpdatesRow { page = CHECK_FOR_UPDATES_PAGE }
                    SettingsRowDivider()
                    SettingsRow(stringResource(R.string.privacy_policy), { showPrivacy = true }, icon = NuvoriIcons.Note)
                    SettingsRowDivider()
                    SettingsInfoRow(SettingsInfo(stringResource(R.string.pages_about_protects),
                        stringResource(R.string.your_vault_is_encrypted_on_this_device_t)), icon = NuvoriIcons.Lock)
                }
                // Kept in view: a limit of the app's security.
                SettingsNote(stringResource(R.string.pages_about_audit))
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
                if (action == "export") export.launch(com.privatevault.app.backup.backupFileName(java.time.LocalDate.now())) else restore.launch(arrayOf("application/octet-stream", "application/zip", "*/*"))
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

    if (confirmRemoveWatchCodes) AlertDialog(onDismissRequest = { confirmRemoveWatchCodes = false },
        title = { Text(stringResource(R.string.pages_watch_remove_title)) },
        text = { Text(stringResource(R.string.a_disconnected_watch_keeps_its_current_c)) },
        confirmButton = { DangerConfirmButton(stringResource(R.string.pages_remove),
            onClick = { confirmRemoveWatchCodes = false; viewModel.removeWatchCodes() }) },
        dismissButton = { TextButton(onClick = { confirmRemoveWatchCodes = false }) { Text(stringResource(R.string.cancel)) } })
    // Asking for the master password only once a week: the same two warnings as before, and nothing changes until Confirm.
    pendingInterval?.let { interval ->
        AlertDialog(onDismissRequest = { pendingInterval = null },
            title = { Text(stringResource(R.string.ask_for_the_master_password_less_often)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusBanner(kind = StatusKind.WARNING, message = stringResource(R.string.you_ll_type_your_master_password_less_of))
                if (interval == 604_800_000L) StatusBanner(kind = StatusKind.WARNING,
                    message = stringResource(R.string.for_up_to_7_days_anyone_whose_fingerprin))
            } },
            confirmButton = { Button(onClick = { viewModel.setMasterPasswordInterval(interval); pendingInterval = null }) {
                Text(stringResource(R.string.confirm))
            } },
            dismissButton = { TextButton(onClick = { pendingInterval = null }) { Text(stringResource(R.string.cancel)) } })
    }
    if (action == "forgot") ForgotMasterPasswordDialog(viewModel,
        openDevices = { returnTo = page; page = SettingsPages.DEVICES }, onClose = { action = null })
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
    onDone: (() -> Unit)? = null, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null,
    onValue: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    val name = label.replaceFirstChar { it.lowercase() }
    val helper = error ?: supporting
    OutlinedTextField(
        value, onValue, label = { Text(label) }, singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        // [action] is an extra icon button before Show, such as Generate in the password editor.
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                action?.invoke()
                IconButton(onClick = { visible = !visible }) {
                    Icon(if (visible) NuvoriIcons.EyeOff else NuvoriIcons.Eye,
                        contentDescription = if (visible) "Hide $name" else "Show $name")
                }
            }
        },
        isError = error != null,
        supportingText = if (helper != null) { { Text(helper) } } else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = modifier.fillMaxWidth()
    )
}

/** A field label inside a sentence ("Copy card number"); acronyms such as "CVV" keep their capitals. */
private fun spokenLabel(label: String): String =
    if (label.length > 1 && label.all { it.isUpperCase() }) label else label.lowercase(Locale.ROOT)

/** Settings pages keep their internal names (see [SettingsPages]); the title is the name the Settings list shows. */
@Composable
private fun settingsPageTitle(page: String?): String = when (page) {
    null -> stringResource(R.string.settings)
    SettingsPages.SECURITY -> stringResource(R.string.settings_page_lock)
    SettingsPages.LOCK_CODE -> stringResource(R.string.lock_settings_title)
    SettingsPages.RECOVERY_KIT -> stringResource(R.string.recovery_kit_title)
    SettingsPages.WAYS_BACK_IN -> stringResource(R.string.wbi_title)
    SettingsPages.AUTOFILL -> stringResource(R.string.settings_page_autofill)
    SettingsPages.QUICK_COPY -> stringResource(R.string.settings_page_quick_copy)
    SettingsPages.WIDGET -> stringResource(R.string.widget_title)
    SettingsPages.DEVICES -> stringResource(R.string.devices_sync)
    SettingsPages.WATCH -> stringResource(R.string.watch)
    SettingsPages.BACKUP -> stringResource(R.string.settings_page_backup)
    SettingsPages.IMPORT -> stringResource(R.string.settings_page_import)
    SettingsPages.IMPORT_CODES -> stringResource(R.string.settings_page_import_codes)
    SettingsPages.EXPORT -> stringResource(R.string.settings_page_export)
    SettingsPages.PASSWORD_TOOLS -> stringResource(R.string.settings_page_password_tools)
    SettingsPages.CHECK_FOR_UPDATES -> stringResource(R.string.settings_page_check_for_updates)
    SettingsPages.HOME_LAYOUT -> stringResource(R.string.hl_title)
    else -> page
}

private fun EntryType.label() = when (this) { EntryType.CARD -> "card"; EntryType.QUESTION -> "security question"; EntryType.PASSWORD -> "password"; EntryType.NOTE -> "note"; EntryType.AUTHENTICATOR -> "authenticator"; EntryType.AUTOFILL -> "autofill profile"; EntryType.PASS -> "other card"; EntryType.PIN -> "PIN" }
private fun CardKind.label() = when (this) { CardKind.CREDIT -> "Credit"; CardKind.DEBIT -> "Debit" }
internal val wideDialogModifier = Modifier.imePadding().widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp)
internal val wideDialogProperties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)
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

/** NFC card import, a row in Autofill > Cards & details. Without a reader the row is off and says why. */
@Composable
private fun NfcPreference(enabled: Boolean, supported: Boolean, change: (Boolean) -> Unit) {
    val title = stringResource(R.string.nfc_card_import)
    SettingsToggleRow(title, enabled, change, enabled = supported, icon = NuvoriIcons.Nfc,
        supporting = stringResource(if (supported) R.string.pages_nfc_supporting else R.string.pages_nfc_no_reader),
        info = SettingsInfo(title, stringResource(R.string.pages_nfc_info)))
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
        // Other cards: name and issuer only, never the number.
        EntryType.PASS -> append(item.entry.network)
        // The name only.
        EntryType.PIN -> Unit
    }
    item.groups.forEach { append(' '); append(it.name) }
}

/** How often every synced device used this login, and how many of those uses were on this phone. Nothing when 0. */
@Composable
private fun UseCountRow(id: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var counts by remember(id) { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(id) {
        counts = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            if (!com.privatevault.app.security.UseCountsPreference.show(context)) null
            else runCatching { com.privatevault.app.security.ItemUsageStore.snapshot(context).let { it.count(id) to it.localCount(id) } }.getOrNull()
        }
    }
    val (total, here) = counts ?: return
    if (total <= 0) return
    val others = total - here
    val split = when {
        others <= 0 -> "all on this phone"
        here <= 0 -> "all on your other devices"
        else -> "$here on this phone, $others on your other devices"
    }
    PlainRow("Uses", "${if (total == 1) "Used once" else "Used $total times"} · $split")
}
