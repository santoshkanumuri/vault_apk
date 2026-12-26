@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.privatevault.app

import androidx.compose.ui.res.stringResource
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.controls.TextButton
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContactPage
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.privatevault.app.data.*
import com.privatevault.app.security.SetupKey
import com.privatevault.app.security.SetupLinks
import com.privatevault.app.security.Totp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.privatevault.app.forms.codeAlgorithms
import com.privatevault.app.forms.digitsUnusable
import com.privatevault.app.forms.periodUnusable
import com.privatevault.app.forms.replacesTypedCode
import com.privatevault.app.forms.usualCodeSettings
import kotlinx.coroutines.yield

@Composable
internal fun TotpTile(entry: VaultEntry, copy: (String, String) -> Unit, open: () -> Unit, initiallyMasked: Boolean = false) {
    var revealed by remember(entry.id) { mutableStateOf(!initiallyMasked) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var nowMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(lifecycle, entry.id) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try { while (true) { nowMs = System.currentTimeMillis(); delay(250) } }
            finally { nowMs = null; if (initiallyMasked) revealed = false }
        }
    }
    val current = nowMs?.div(1000)
    val period = entry.totpPeriod.coerceAtLeast(1)
    val code = remember(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, period, current?.div(period)) {
        if (current == null) null else runCatching { Totp.code(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, period, current) }.getOrNull()
    }
    // Worked out again on tap, so a code at a time-step boundary isn't copied stale (copyCode).
    val copyCurrent: () -> Unit = {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) copyCode(entry, copy)
    }
    val scheme = MaterialTheme.colorScheme
    val periodMs = period * 1000L
    val remainingMs = nowMs?.let { periodMs - it % periodMs }
    val seconds = remainingMs?.let { (it + 999) / 1000 }
    // Warn before the code rolls over so a slow paste doesn't fail.
    val accent = when {
        seconds == null -> scheme.primary
        seconds <= 2 -> statusColors(StatusKind.ERROR).accent
        seconds <= 5 -> statusColors(StatusKind.WARNING).accent
        else -> scheme.primary
    }
    // The masked card copies without revealing the code; the plain card opens its entry.
    Surface(Modifier.fillMaxWidth().clip(NuvoriShapes.Card)
        .tappable(onClickLabel = if (initiallyMasked) "Copy code" else null, pressedScale = .985f,
            onClick = if (initiallyMasked) copyCurrent else open),
        shape = NuvoriShapes.Card, color = scheme.raised, border = BorderStroke(1.dp, scheme.hairline)) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CodeAvatar(entry, size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (entry.favorite) FavoriteMark()
                }
                if (entry.primaryValue.isNotBlank()) Text(entry.primaryValue, style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (revealed) code?.let(::formatTotp) ?: "••• •••" else "••• •••",
                    fontSize = 26.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp,
                    color = if (revealed && seconds != null && seconds <= 5) accent else scheme.onSurface)
                if (current != null && code == null)
                    Text(stringResource(R.string.check_this_authenticator_s_setup_key_and), color = scheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (remainingMs != null && seconds != null && code != null)
                    CountdownRing(remainingMs.toFloat() / periodMs, seconds, accent, Modifier.padding(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // An eye, as on every other hidden value, instead of a Show / Hide text button.
                    if (initiallyMasked) IconButton(onClick = { revealed = !revealed }) {
                        Icon(if (revealed) NuvoriIcons.EyeOff else NuvoriIcons.Eye,
                            stringResource(if (revealed) R.string.p2s_code_hide else R.string.p2s_code_show), Modifier.size(20.dp))
                    }
                    IconButton(enabled = code != null, onClick = copyCurrent) {
                        Icon(NuvoriIcons.Copy, stringResource(R.string.copy_authenticator_code), Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun MoreScreen(groupCount: Int, entries: List<EntryWithDetails>, groups: () -> Unit, questions: () -> Unit, notes: () -> Unit,
    autofill: () -> Unit, settings: () -> Unit, devices: () -> Unit = {}, passkeys: () -> Unit = {}, help: () -> Unit = {},
    lock: (() -> Unit)? = null, passkeyCount: Int = 0, listState: LazyListState? = null,
    signIns: () -> Unit = {}, signInCount: Int = 0, devicesSubtitle: String? = null,
    pins: () -> Unit = {}, pinCount: Int = 0,
    /** The bottom bar's own sections: More lists every other one, also those hidden from Home. */
    bar: List<HomePlace> = HomeLayoutRules.STANDARD_BAR, openPlace: (HomePlace) -> Unit = {}) {
    val state = listState ?: rememberLazyListState()
    // One line per row: the name and how many are saved, as on Home. Only Devices & sync keeps a second line (live status).
    fun count(type: EntryType) = entries.count { it.entry.type.homeTile == type }.toString()
    val vault = HomeLayoutRules.inMore(bar).map { place ->
        when (place) {
            HomePlace.PASSWORDS, HomePlace.CARDS, HomePlace.CODES -> {
                val type = place.type!!
                MoreRow(type.sectionLabel, null, count(type), type.icon, tint(type.tintIndex)) { openPlace(place) }
            }
            HomePlace.PINS -> MoreRow("PINs", null, pinCount.toString(), EntryType.PIN.icon, tint(EntryType.PIN.tintIndex), pins)
            HomePlace.NOTES -> MoreRow("Notes", null, count(EntryType.NOTE), EntryType.NOTE.icon, tint(EntryType.NOTE.tintIndex), notes)
            HomePlace.QUESTIONS -> MoreRow("Security questions", null, count(EntryType.QUESTION), EntryType.QUESTION.icon,
                tint(EntryType.QUESTION.tintIndex), questions)
            HomePlace.AUTOFILL -> MoreRow("Autofill details", null, count(EntryType.AUTOFILL), EntryType.AUTOFILL.icon,
                tint(EntryType.AUTOFILL.tintIndex), autofill)
            HomePlace.PASSKEYS -> MoreRow("Passkeys", null, passkeyCount.toString(), NuvoriIcons.Passkey, tint(0), passkeys)
            HomePlace.SIGN_INS -> MoreRow("Sign-ins", null, signInCount.toString(), NuvoriIcons.LogIn, tint(0), signIns)
            HomePlace.GROUPS -> MoreRow("Groups", null, groupCount.toString(), NuvoriIcons.Layers, tint(1), groups)
        }
    }
    val manage = listOfNotNull(
        MoreRow("Devices & sync", devicesSubtitle ?: stringResource(R.string.p2s_more_not_paired), null, NuvoriIcons.Devices, tint(0), devices),
        MoreRow("Settings", null, null, NuvoriIcons.Settings, tint(0), settings),
        MoreRow("Help", null, null, NuvoriIcons.Question, tint(0), help),
        // The title says it all.
        lock?.let { MoreRow("Lock vault", null, null, NuvoriIcons.Lock, tint(0), it) },
    )
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), state = state,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = searchButtonPadding(24.dp))) {
            item { MoreCaption(stringResource(R.string.your_vault)) }
            itemsIndexed(vault, key = { _, row -> row.title }) { index, row -> MoreItem(row, index, vault.size) }
            item { Spacer(Modifier.height(20.dp)) }
            item { MoreCaption(stringResource(R.string.manage_nuvori)) }
            itemsIndexed(manage, key = { _, row -> "manage-" + row.title }) { index, row -> MoreItem(row, index, manage.size) }
        }
    }
}

/** The More page's Devices & sync line: "2 devices paired" or "… · needs attention"; null when nothing is paired. */
internal fun devicesSubtitle(sync: HomeSync): String? = when {
    sync.pairedDevices == 0 -> null
    else -> "${sync.pairedDevices} ${if (sync.pairedDevices == 1) "device" else "devices"} paired" +
        if (sync.conflicts > 0 || sync.rejected > 0) " · needs attention" else ""
}

private data class MoreRow(val title: String, val subtitle: String?, val value: String?, val icon: ImageVector, val tint: Tint,
    val open: () -> Unit)

/** The same small primary label over a group as Settings uses. */
@Composable
private fun MoreCaption(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp).semantics { heading() })
}

/** 56 dp for one line, 72 dp with a status line; the count sits before the chevron. */
@Composable
private fun MoreItem(row: MoreRow, index: Int, count: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().groupedSegment(index, count, scheme.raised, scheme.hairline, dividerInset = 62.dp)
        .clip(segmentShape(index, count)).tappable(pressedScale = .985f, onClick = row.open)
        .heightIn(min = if (row.subtitle == null) 56.dp else 72.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        TintedIcon(row.icon, row.tint, size = 34.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            row.subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2) }
        }
        row.value?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1) }
        Icon(NuvoriIcons.ChevronRight, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

/*
 * Add and edit an authenticator code, in the same shape as the other add screens: scanning or a QR image first,
 * then the code's details, the rarely changed code settings folded away, and the extras under More details. Save is
 * always there to press; a missing service or a key that can't be used is named beside its field, and focus moves
 * there. The fields live in the view model's draft (EditorDrafts), and the saved fields are the ones it always saved.
 */
@Composable
internal fun AuthenticatorEditor(existing: VaultEntry?, groups: List<VaultGroup>, initialGroups: Set<String>, viewModel: VaultViewModel, onDismiss: () -> Unit, onSave: (VaultEntry, Set<String>, List<DraftPhoto>) -> Unit) {
    val photoDraft = rememberPhotoDraftEditor(viewModel)
    val reduceMotion = rememberReduceMotion()
    // The fields live in the view model's draft, not in the screen (EditorDrafts).
    val draft = viewModel.editorDrafts.draftFor(existing, EntryType.AUTHENTICATOR)
    KeepDraftEffects(draft, photoDraft)
    var issuer by draft.text("title") { existing?.title.orEmpty() }
    var account by draft.text("account") { existing?.primaryValue.orEmpty() }
    var secret by draft.text("secret") { existing?.secondaryValue.orEmpty() }
    var algorithm by draft.text("algorithm") { existing?.totpAlgorithm ?: "SHA1" }
    var digits by draft.text("digits") { (existing?.totpDigits ?: 6).toString() }
    var period by draft.text("period") { (existing?.totpPeriod ?: 30).toString() }
    var notes by draft.text("notes") { existing?.notes.orEmpty() }
    var linkedApps by draft.text("linkedApps") { existing?.linkedApps.orEmpty() }
    var linkApps by remember { mutableStateOf(false) }
    var selectedGroups by draft.ids("groups", groups.mapTo(HashSet()) { it.id }) { initialGroups }
    var error by remember { mutableStateOf<String?>(null) }
    var scanner by remember { mutableStateOf(false) }
    // Set once a QR image was read, so the warning to delete that image shows when it applies.
    var imageImported by rememberSaveable { mutableStateOf(false) }
    // Screen state only: nothing typed. Kept when the phone turns.
    var tried by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(!usualCodeSettings(algorithm, digits, period)) }
    var moreOpen by rememberSaveable {
        mutableStateOf(existing != null && (existing.notes.isNotBlank() || initialGroups.isNotEmpty() || existing.linkedApps.isNotBlank()))
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun acceptQr(text: String) {
        runCatching { Totp.parse(text) }.onSuccess {
            issuer = it.issuer.ifBlank { it.account }; account = it.account; secret = it.secret
            algorithm = it.algorithm; digits = it.digits.toString(); period = it.period.toString(); error = null
        }.onFailure { error = "This is not a supported TOTP setup QR. You can enter the setup key manually." }
        scanner = false
    }
    // A site's setup link (SetupLinkActivity) or one pasted into the key field fills the fields as a QR does.
    var linkFilled by rememberSaveable { mutableStateOf(false) }
    fun acceptLink(text: String) {
        runCatching { Totp.parse(text) }.onSuccess {
            issuer = it.issuer.ifBlank { it.account }; account = it.account; secret = it.secret
            algorithm = it.algorithm; digits = it.digits.toString(); period = it.period.toString(); error = null
            // A link with unusual settings (8 digits, SHA256, 60 s) shows them, so the owner sees what was filled.
            if (!usualCodeSettings(algorithm, digits, period)) settingsOpen = true
            linkFilled = true
        }.onFailure { error = context.getString(R.string.setup_link_unusable) }
    }
    val setupLink by SetupLinks.requested.collectAsStateWithLifecycle()
    val draftsSettled = viewModel.editorDrafts.settled
    // The link that asks before it replaces what was typed here. It stays in SetupLinks until the answer.
    var askingLink by remember { mutableLongStateOf(SetupLinks.NONE) }
    LaunchedEffect(setupLink, draftsSettled) {
        if (setupLink == SetupLinks.NONE || existing != null || !draftsSettled) return@LaunchedEffect
        val link = SetupLinks.pickUp(android.os.SystemClock.elapsedRealtime()) ?: return@LaunchedEffect
        val setup = runCatching { Totp.parse(link) }.getOrNull()
        if (setup != null && replacesTypedCode(setup, issuer, account, secret, algorithm, digits, period)) askingLink = setupLink
        else SetupLinks.take(android.os.SystemClock.elapsedRealtime())?.let(::acceptLink)
    }
    if (askingLink != SetupLinks.NONE && askingLink == setupLink) UseSetupLinkDialog(
        use = { SetupLinks.take(android.os.SystemClock.elapsedRealtime())?.let(::acceptLink) },
        keep = SetupLinks::clear)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanner = true else error = "Camera permission is needed to scan. You can import a QR image or enter the key."
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (viewModel.pickerReturned(com.privatevault.app.PickerAction.PHOTO, uri) && uri != null) scope.launch {
            runCatching { readQrImage(context, uri) }
                .onSuccess { acceptQr(it); imageImported = true }.onFailure { error = "Couldn't read that QR image. Try scanning it or entering the setup key." }
        }
    }

    // The key the code already has isn't checked again, so an older code with an unusual one can still be edited.
    val keyKept = secret.isNotBlank() && secret == existing?.secondaryValue
    val keyProblem = if (keyKept) null else SetupKey.problem(secret)
    val keyUsable = keyProblem == null
    val issuerError = tried && issuer.isBlank()
    val keyError = tried && !keyUsable
    val digitsError = tried && digitsUnusable(digits)
    val periodError = tried && periodUnusable(period)
    val anyError = issuerError || keyError || digitsError || periodError
    val listState = rememberLazyListState()
    val issuerFocus = remember { FocusRequester() }
    val keyFocus = remember { FocusRequester() }
    val digitsFocus = remember { FocusRequester() }
    val periodFocus = remember { FocusRequester() }
    val save: () -> Unit = save@{
        tried = true
        val first = when {
            issuer.isBlank() -> issuerFocus
            !keyUsable -> keyFocus
            digitsUnusable(digits) -> digitsFocus
            periodUnusable(period) -> periodFocus
            else -> null
        }
        if (first == null && runCatching { Totp.validate(secret, algorithm, digits.trim().toInt(), period.trim().toInt()) }.isSuccess) {
            onSave((existing ?: VaultEntry(type = EntryType.AUTHENTICATOR, title = issuer)).copy(title = issuer.trim(), primaryValue = account.trim(),
                secondaryValue = if (keyKept) secret else Totp.normalizeSecret(secret), totpAlgorithm = algorithm, totpDigits = digits.trim().toInt(),
                totpPeriod = period.trim().toInt(), notes = notes, linkedApps = linkedApps), selectedGroups, photoDraft.takeForSave())
            secret = ""
            return@save
        }
        if (first === digitsFocus || first === periodFocus) settingsOpen = true
        scope.launch {
            listState.animateScrollToItem(0)
            yield()
            if (first != null) runCatching { first.requestFocus() }
        }
    }
    val saveText = stringResource(if (existing == null) R.string.ef_save_code else R.string.ef_save_changes)
    val largeText = LocalDensity.current.fontScale > 1.3f

    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().fillMaxHeight()) {
            EditorTopBar(stringResource(if (existing == null) R.string.ef_add_code else R.string.ef_edit_code), saveText,
                !photoDraft.busy, save, onDismiss)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)) {
                if (anyError) item(key = "problems") { StatusBanner(StatusKind.ERROR, stringResource(R.string.ef_error_fields)) }
                error?.let { message -> item(key = "qr-error") { StatusBanner(StatusKind.ERROR, message) } }
                if (linkFilled && error == null) item(key = "link-filled") { StatusBanner(StatusKind.INFO, stringResource(R.string.setup_link_filled)) }
                item(key = "scan") {
                    EditorSection(stringResource(R.string.ef_section_scan)) {
                        TextWithInfo(stringResource(R.string.sc_auth_scan), SettingsInfo(stringResource(R.string.ef_section_scan),
                            stringResource(R.string.scan_the_setup_qr_then_enter_a_generated)))
                        val scan = @Composable { modifier: Modifier ->
                            OutlinedButton(onClick = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanner = true
                                else permission.launch(Manifest.permission.CAMERA)
                            }, modifier = modifier.heightIn(min = 48.dp)) {
                                Icon(NuvoriIcons.Scan, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.ef_scan_qr))
                            }
                        }
                        val image = @Composable { modifier: Modifier ->
                            OutlinedButton(onClick = { viewModel.externalFlowActive = true; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                modifier = modifier.heightIn(min = 48.dp)) {
                                Icon(NuvoriIcons.AddPhoto, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.ef_import_qr))
                            }
                        }
                        if (largeText) { scan(Modifier.fillMaxWidth()); image(Modifier.fillMaxWidth()) }
                        else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { scan(Modifier.weight(1f)); image(Modifier.weight(1f)) }
                        // The imported image still holds the setup key: say so once it applies, as a warning.
                        if (imageImported) StatusBanner(StatusKind.WARNING, stringResource(R.string.sc_auth_qr_image_warning))
                    }
                }
                item(key = "details") {
                    EditorSection(stringResource(R.string.ef_section_code)) {
                        OutlinedTextField(issuer, { issuer = it.take(300) }, label = { Text(stringResource(R.string.service)) },
                            placeholder = { Text(stringResource(R.string.ef_service_placeholder)) }, singleLine = true, isError = issuerError,
                            supportingText = if (issuerError) {{ Text(stringResource(R.string.ef_error_name)) }} else null,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth().focusRequester(issuerFocus))
                        OutlinedTextField(account, { account = it }, label = { Text(stringResource(R.string.account)) },
                            placeholder = { Text(stringResource(R.string.ef_account_placeholder)) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrect = false, imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth())
                        SecretField(stringResource(R.string.setup_key), secret,
                            error = if (keyError) stringResource(if (keyProblem == SetupKey.Problem.INCOMPLETE) R.string.setup_key_incomplete
                                else R.string.ef_error_setup_key) else null,
                            supporting = stringResource(R.string.sc_auth_key_hint),
                            modifier = Modifier.focusRequester(keyFocus)) { value -> if (SetupLinks.isSetupLink(value)) acceptLink(value) else secret = value }
                        Column {
                            FoldRow(stringResource(R.string.ef_code_settings), stringResource(R.string.ef_code_settings_hint), settingsOpen,
                                stringResource(R.string.ef_code_settings_open), stringResource(R.string.ef_code_settings_closed)) { settingsOpen = !settingsOpen }
                            FoldBody(settingsOpen, reduceMotion) {
                                Text(stringResource(R.string.ef_algorithm), style = MaterialTheme.typography.labelLarge)
                                FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    codeAlgorithms.forEach { option ->
                                        FilterChip(selected = algorithm.equals(option, ignoreCase = true), onClick = { algorithm = option },
                                            label = { Text(option) })
                                    }
                                }
                                val number = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
                                OutlinedTextField(digits, { digits = it.filter(Char::isDigit).take(1) }, label = { Text(stringResource(R.string.ef_digits)) },
                                    singleLine = true, isError = digitsError, keyboardOptions = number,
                                    supportingText = if (digitsError) {{ Text(stringResource(R.string.ef_error_digits)) }} else null,
                                    modifier = Modifier.fillMaxWidth().focusRequester(digitsFocus))
                                OutlinedTextField(period, { period = it.filter(Char::isDigit).take(3) }, label = { Text(stringResource(R.string.ef_period)) },
                                    singleLine = true, isError = periodError, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                                    supportingText = if (periodError) {{ Text(stringResource(R.string.ef_error_period)) }} else null,
                                    modifier = Modifier.fillMaxWidth().focusRequester(periodFocus))
                            }
                        }
                    }
                }
                item(key = "more") {
                    MoreDetails(moreOpen, stringResource(R.string.ef_more_hint_code), reduceMotion, onToggle = { moreOpen = !moreOpen }) {
                        OutlinedTextField(notes, { notes = it }, label = { Text(stringResource(R.string.notes)) }, minLines = 2,
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.fillMaxWidth())
                        PhotoDraftControls(photoDraft, viewModel)
                        OutlinedButton(onClick = { linkApps = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.linked_apps_2, (com.privatevault.app.security.linkedAppPackages(linkedApps).size).toString()))
                        }
                        GroupsField(groups, selectedGroups, issuer, viewModel) { selectedGroups = it }
                    }
                }
            }
        }
    }
    if (scanner) QrScanner(onResult = ::acceptQr, close = { scanner = false })
    if (linkApps) CodeAppLinksPicker(linkedApps, dismiss = { linkApps = false }) { linkedApps = it; linkApps = false }
}
