@file:OptIn(ExperimentalLayoutApi::class)

package com.privatevault.app

import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.cards.CardGroup
import com.privatevault.app.cards.ExpiryCheck
import com.privatevault.app.cards.cardGroup
import com.privatevault.app.cards.expiryCheck
import com.privatevault.app.cards.expiryMonth
import com.privatevault.app.cards.expiresThisMonth
import com.privatevault.app.cards.formatExpiryInput
import com.privatevault.app.cards.groupDigits
import com.privatevault.app.cards.maskedNumber
import com.privatevault.app.cards.networkWord
import com.privatevault.app.cards.renewalOf
import com.privatevault.app.cards.renewedFrom
import com.privatevault.app.cards.securityCodeLength
import com.privatevault.app.cards.securityCodeLooksWrong
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.CardKind
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/*
 * A card's details in the calm wallet: the face, which turns to its back for the security code; what to do about an
 * expired or expiring card; and the fields with their copy buttons. Shown full screen on a phone, inside the item
 * details that already slide over the list, with the shared photos, notes, tags and groups below.
 */

/** The security-code moment. Only the step is kept here, never the code: the code is read from the card to draw it. */
private enum class CodeStep { HIDDEN, WAITING, SHOWN, COPIED }

@Stable
private class CodeMoment {
    var step by mutableStateOf(CodeStep.HIDDEN)
    /** Android's check ended without confirming it (cancelled or failed). */
    var declined by mutableStateOf(false)
    /** Counts the asks, so each one gets its own watch. */
    var asks by mutableIntStateOf(0)
    /** Counts the reveals, so each one gets its own countdown. */
    var shows by mutableIntStateOf(0)
    var millisLeft by mutableLongStateOf(0L)
    /** What the moment line says once the code is hidden again. */
    var note by mutableStateOf<Int?>(null)
}

/** How long a revealed code or card number stays on screen: 15 seconds, as on the card's other screens. */
private const val SHOWN_MS = 15_000L

@Composable
internal fun CardWalletDetails(
    item: EntryWithDetails,
    viewModel: VaultViewModel,
    copy: (String, String) -> Unit,
    authenticate: (() -> Unit) -> Unit,
    edit: () -> Unit,
    close: () -> Unit,
    openEntry: (String) -> Unit,
) {
    val entry = item.entry
    val prefs = rememberCardWalletPrefs()
    val today = rememberWalletToday()
    val reduceMotion = rememberReduceMotion()
    val all by viewModel.entries.collectAsStateWithLifecycle()
    val cards = remember(all) { all.filter { it.entry.type == EntryType.CARD }.map { it.entry.walletCard() } }
    val notReplacement = prefs.notReplacement
    val renewal = remember(entry, cards, today, notReplacement) { renewalOf(entry.walletCard(), cards, today, notReplacement) }
    val replaces = remember(entry, cards, today, notReplacement) { renewedFrom(cards, today, notReplacement)[entry.id] }
    val renewed = renewal?.let { found -> all.firstOrNull { it.entry.id == found.card.id } }
    val group = cardGroup(entry.tertiaryValue, today)
    val expired = group == CardGroup.EXPIRED
    val amex = securityCodeLength(displayNetwork(entry)) == 4
    val kept = entry.id in prefs.kept

    var numberShown by remember(entry.id) { mutableStateOf(false) }
    LaunchedEffect(numberShown) { if (numberShown) { delay(SHOWN_MS); numberShown = false } }
    val moment = remember(entry.id) { CodeMoment() }
    var confirmDelete by remember(entry.id) { mutableStateOf(false) }

    // Leaving the app hides whatever is shown.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, moment) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                numberShown = false
                if (moment.step == CodeStep.SHOWN || moment.step == CodeStep.COPIED) moment.step = CodeStep.HIDDEN
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // The fingerprint gate calls back only on a proven success. To turn the card back when the check is cancelled or
    // fails, watch the window: the system prompt takes focus while it asks. No prompt within 1.5 s (the gate said
    // why) or focus back for a second without success means the code stays hidden. A late success still shows it.
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(moment.asks) {
        if (moment.asks == 0 || moment.step != CodeStep.WAITING) return@LaunchedEffect
        val focused = snapshotFlow { windowInfo.isWindowFocused }
        val prompted = withTimeoutOrNull(1_500) { focused.first { !it } } != null
        if (!prompted) {
            if (moment.step == CodeStep.WAITING) moment.step = CodeStep.HIDDEN
            return@LaunchedEffect
        }
        while (moment.step == CodeStep.WAITING) {
            focused.first { it }
            // A screen-lock fallback can take focus again right away; wait until focus stays.
            val promptedAgain = withTimeoutOrNull(1_000) { focused.first { !it } } != null
            if (!promptedAgain) {
                if (moment.step == CodeStep.WAITING) { moment.step = CodeStep.HIDDEN; moment.declined = true }
                break
            }
        }
    }
    LaunchedEffect(moment.step, moment.shows) {
        when (moment.step) {
            CodeStep.SHOWN -> {
                val end = SystemClock.elapsedRealtime() + SHOWN_MS
                while (true) {
                    val left = end - SystemClock.elapsedRealtime()
                    if (left <= 0) break
                    moment.millisLeft = left
                    delay(minOf(250L, left))
                }
                moment.step = CodeStep.HIDDEN
                moment.note = R.string.cw_moment_hidden
            }
            CodeStep.COPIED -> { delay(2_500); if (moment.step == CodeStep.COPIED) moment.step = CodeStep.HIDDEN }
            else -> Unit
        }
    }
    val askForCode: (Boolean) -> Unit = { copyOnly ->
        moment.declined = false
        moment.note = null
        moment.step = CodeStep.WAITING
        moment.asks++
        authenticate {
            moment.declined = false
            if (copyOnly) {
                copy(SECURITY_CODE_COPY_LABEL, entry.fourthValue)
                moment.step = CodeStep.COPIED
            } else {
                moment.millisLeft = SHOWN_MS
                moment.step = CodeStep.SHOWN
                moment.shows++
            }
        }
    }
    val hideCode: () -> Unit = { moment.step = CodeStep.HIDDEN; moment.note = R.string.cw_moment_hidden }
    val slotState = when (moment.step) {
        CodeStep.HIDDEN -> CodeSlotState.MASKED
        CodeStep.WAITING -> CodeSlotState.WAITING
        CodeStep.SHOWN -> CodeSlotState.SHOWN
        CodeStep.COPIED -> CodeSlotState.COPIED
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // The face, turned to its back while the code is asked for, shown or copied. Amex prints the code on the front.
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val showBack = !amex && moment.step != CodeStep.HIDDEN
            val turn by animateFloatAsState(if (showBack) 180f else 0f,
                if (reduceMotion) snap() else tween(420, easing = FastOutSlowInEasing), label = "card turn")
            val face = entry.faceInfo()
            val label = walletCardLabel(entry, today, renewal, replaces, kept)
            BoxWithConstraints(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                val width = maxWidth
                val unit = width / 100f
                val code = @Composable { CardCodeSlot(slotState, { entry.fourthValue }, securityCodeLength(displayNetwork(entry)), unit, reduceMotion) }
                Box(Modifier.fillMaxWidth().graphicsLayer { rotationY = turn; cameraDistance = 12f * density }) {
                    if (turn <= 90f) WalletCardFront(face, Modifier.fillMaxWidth(), muted = expired, numberShown = numberShown,
                        description = label,
                        codeSlot = if (amex && entry.fourthValue.isNotEmpty()) {{ AmexFrontCode(width) { code() } }} else null)
                    else WalletCardBack(face, Modifier.fillMaxWidth().graphicsLayer { rotationY = 180f }, muted = expired) { code() }
                }
            }
            val momentText = when (moment.step) {
                CodeStep.WAITING -> R.string.cw_moment_waiting
                CodeStep.SHOWN -> if (amex) R.string.cw_moment_shown_amex else R.string.cw_moment_shown
                CodeStep.COPIED -> R.string.cw_moment_copied
                CodeStep.HIDDEN -> if (moment.declined) R.string.cw_moment_declined else moment.note
            }
            Text(momentText?.let { stringResource(it) }.orEmpty(),
                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center)
        }

        StatusBlock(item, group, today, renewal?.let { renewalReason(it) }, renewed, kept, prefs, viewModel, edit, openEntry) {
            confirmDelete = true
        }

        WalletSectionTitle(stringResource(R.string.cw_details_card))
        Column(Modifier.fillMaxWidth()) {
            val digits = entry.primaryValue.filter(Char::isDigit)
            FieldRow(0, 5, stringResource(R.string.cw_field_number), {
                if (digits.isEmpty()) NotSet()
                else if (numberShown) Text(groupDigits(digits), fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyLarge)
                else {
                    val (dots, last) = maskedNumber(entry.primaryValue)
                    val masked = buildAnnotatedString {
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(dots) }
                        append(last)
                    }
                    val spoken = stringResource(R.string.cw_ending, last)
                    Text(masked, Modifier.semantics { contentDescription = spoken }, fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyLarge)
                }
            }) {
                if (digits.isNotEmpty()) {
                    IconButton(onClick = { numberShown = !numberShown }, modifier = Modifier.size(48.dp)) {
                        Icon(if (numberShown) NuvoriIcons.EyeOff else NuvoriIcons.Eye,
                            stringResource(if (numberShown) R.string.cw_hide_number else R.string.cw_show_number), Modifier.size(20.dp))
                    }
                    CopyButton(stringResource(R.string.cw_copy_number)) { copy(CARD_NUMBER_COPY_LABEL, entry.primaryValue) }
                }
            }
            FieldRow(1, 5, stringResource(R.string.cw_field_holder), {
                if (entry.secondaryValue.isBlank()) NotSet() else Text(entry.secondaryValue, style = MaterialTheme.typography.bodyLarge)
            }) {
                if (entry.secondaryValue.isNotBlank())
                    CopyButton(stringResource(R.string.cw_copy_holder)) { copy("Name on card", entry.secondaryValue) }
            }
            FieldRow(2, 5, stringResource(R.string.cw_field_expiry), {
                if (entry.tertiaryValue.isBlank()) NotSet()
                else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(displayExpiry(entry.tertiaryValue), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyLarge)
                    when {
                        expired -> StatusChip(StatusKind.ERROR, stringResource(R.string.cw_chip_expired))
                        group == CardGroup.EXPIRING_SOON && expiresThisMonth(entry.tertiaryValue, today) ->
                            StatusChip(StatusKind.WARNING, stringResource(R.string.cw_chip_this_month))
                        group == CardGroup.EXPIRING_SOON -> StatusChip(StatusKind.WARNING, stringResource(R.string.cw_chip_soon))
                    }
                }
            }) {
                if (entry.tertiaryValue.isNotBlank()) CopyButton(stringResource(R.string.cw_copy_expiry)) { copy("Expiry", entry.tertiaryValue) }
            }
            SecurityCodeRow(entry, moment.step, moment.declined, moment.millisLeft, askForCode, hideCode, copy, authenticate)
            FieldRow(4, 5, stringResource(R.string.cw_field_type), {
                Text(listOf(stringResource(if (entry.cardKind == CardKind.DEBIT) R.string.cw_kind_debit else R.string.cw_kind_credit),
                    displayNetwork(entry).ifBlank { stringResource(R.string.cw_network_not_set) }).joinToString(", "),
                    style = MaterialTheme.typography.bodyLarge)
            }) {}
        }
    }

    if (confirmDelete) AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.cw_delete_title, entry.title)) },
        text = { Text(stringResource(R.string.sc_delete_item_text)) },
        confirmButton = {
            Button(onClick = { confirmDelete = false; viewModel.deleteEntry(item); close() },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError)) { Text(stringResource(R.string.delete)) }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * What to do about the card's date: hand off from an expired card to its replacement, keep an old card for records,
 * or enter the new expiry and code when the renewed card arrives.
 */
@Composable
private fun StatusBlock(
    item: EntryWithDetails,
    group: CardGroup,
    today: LocalDate,
    reason: String?,
    renewed: EntryWithDetails?,
    kept: Boolean,
    prefs: CardWalletPrefs,
    viewModel: VaultViewModel,
    edit: () -> Unit,
    openEntry: (String) -> Unit,
    delete: () -> Unit,
) {
    val entry = item.entry
    var renewOpen by remember(entry.id) { mutableStateOf(false) }
    val month = expiryMonth(entry.tertiaryValue)
    val unlinkedNote = stringResource(R.string.cw_unlinked)
    val keptNote = stringResource(R.string.cw_kept_note)
    val undo = stringResource(R.string.cw_undo)
    when {
        group == CardGroup.EXPIRED && renewed != null -> HairlineCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WalletMiniFace(renewed.entry.faceInfo(), Modifier.width(88.dp), showText = false)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                        val last = renewed.entry.primaryValue.filter(Char::isDigit).takeLast(4)
                        Text(if (last.isEmpty()) stringResource(R.string.cw_replaced_by, renewed.entry.title)
                            else stringResource(R.string.cw_replaced_by_ending, renewed.entry.title, last),
                            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (reason != null) Text(reason, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { openEntry(renewed.entry.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.cw_open_new_card))
                    }
                    TextButton(onClick = {
                        val oldId = entry.id
                        val newId = renewed.entry.id
                        prefs.markNotReplacement(oldId, newId, true)
                        viewModel.notify(unlinkedNote, StatusKind.INFO, undo) { prefs.markNotReplacement(oldId, newId, false) }
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cw_not_the_replacement)) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.hairline)
                KeepRow(entry.id, kept, prefs, viewModel, keptNote, undo, delete)
            }
        }
        group == CardGroup.EXPIRED -> {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // One banner with Update card; the form opens under it, as it does for a card that expires soon.
                StatusBanner(StatusKind.ERROR, stringResource(R.string.sc_card_expired_note),
                    title = month?.let { stringResource(R.string.cw_expired_title, monthName(it, today, always = true)) },
                    actionLabel = if (renewOpen) null else stringResource(R.string.sc_card_update),
                    onAction = { renewOpen = true })
                if (renewOpen) RenewForm(item, today, viewModel, prefs, edit)
                HairlineCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) { KeepRow(entry.id, kept, prefs, viewModel, keptNote, undo, delete) }
                }
            }
        }
        group == CardGroup.EXPIRING_SOON && renewed != null -> StatusBanner(StatusKind.SUCCESS,
            stringResource(R.string.cw_replacement_ready, renewed.entry.title, displayExpiry(renewed.entry.tertiaryValue)),
            title = stringResource(R.string.cw_replacement_ready_title),
            actionLabel = stringResource(R.string.cw_open_new_card), onAction = { openEntry(renewed.entry.id) })
        group == CardGroup.EXPIRING_SOON -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StatusBanner(StatusKind.WARNING, stringResource(R.string.cw_soon_note),
                title = month?.let { stringResource(R.string.cw_soon_title, monthName(it, today, always = false)) },
                actionLabel = if (renewOpen) null else stringResource(R.string.cw_update),
                onAction = { renewOpen = true })
            if (renewOpen) RenewForm(item, today, viewModel, prefs, edit)
        }
    }
}

/** "August 2025", or "December" within this year. */
private fun monthName(month: YearMonth, today: LocalDate, always: Boolean): String =
    month.format(DateTimeFormatter.ofPattern(if (always || month.year != today.year) "MMMM yyyy" else "MMMM", Locale.getDefault()))

/** Keep an old card for records, or delete it. Kept cards sit apart under Expired, on this phone only. */
@Composable
private fun KeepRow(cardId: String, kept: Boolean, prefs: CardWalletPrefs, viewModel: VaultViewModel, keptNote: String,
    undo: String, delete: () -> Unit) {
    if (kept) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusIcon(StatusKind.NEUTRAL, MaterialTheme.colorScheme.onSurfaceVariant, size = 18.dp)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.cw_kept_here), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { prefs.keepForRecords(cardId, false) }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.cw_stop_keeping))
            }
        }
    } else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.sc_card_keep_question), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                prefs.keepForRecords(cardId, true)
                viewModel.notify(keptNote, StatusKind.SUCCESS, undo) { prefs.keepForRecords(cardId, false) }
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cw_keep_for_records)) }
            TextButton(onClick = delete, modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.cw_delete_old_card))
            }
        }
    }
}

/** Most renewals keep the number: enter the new expiry and security code, and the card moves out of Expired. */
@Composable
private fun RenewForm(item: EntryWithDetails, today: LocalDate, viewModel: VaultViewModel, prefs: CardWalletPrefs, edit: () -> Unit) {
    val entry = item.entry
    var expiryDigits by remember(entry.id) { mutableStateOf("") }
    var code by remember(entry.id) { mutableStateOf("") }
    var tried by remember(entry.id) { mutableStateOf(false) }
    val check = expiryCheck(formatExpiryInput(expiryDigits), today)
    val network = displayNetwork(entry)
    val error = when {
        check == ExpiryCheck.BAD_MONTH -> stringResource(R.string.cw_error_month)
        check == ExpiryCheck.PASSED -> stringResource(R.string.cw_error_new_expiry_passed)
        tried && (check == ExpiryCheck.EMPTY || check == ExpiryCheck.INCOMPLETE) -> stringResource(R.string.cw_error_new_expiry)
        else -> null
    }
    HairlineCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.cw_got_new_card), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(expiryDigits, { expiryDigits = it.filter(Char::isDigit).take(4) },
                label = { Text(stringResource(R.string.cw_new_expiry)) }, placeholder = { Text(stringResource(R.string.cw_expiry_placeholder)) },
                isError = error != null, supportingText = if (error != null) {{ Text(error) }} else null, singleLine = true,
                visualTransformation = ExpiryVisualTransformation, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(code, { code = it.filter(Char::isDigit).take(4) },
                label = { Text(stringResource(R.string.cw_new_code)) },
                supportingText = {
                    Text(if (securityCodeLooksWrong(code, network)) codeLengthWarning(network)
                        else stringResource(R.string.cw_new_code_note))
                },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    tried = true
                    if (check == ExpiryCheck.OK || check == ExpiryCheck.THIS_MONTH) {
                        val updated = entry.copy(tertiaryValue = formatExpiryInput(expiryDigits),
                            fourthValue = code.ifEmpty { entry.fourthValue })
                        viewModel.saveEntry(updated, item.groups.map { it.id }.toSet())
                        prefs.keepForRecords(entry.id, false)
                        expiryDigits = ""
                        code = ""
                        tried = false
                    }
                }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(NuvoriIcons.Check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.cw_update_card))
                }
                TextButton(onClick = edit, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cw_number_changed)) }
            }
        }
    }
}

/** The security code row: masked, waiting for the fingerprint, shown with its countdown, or copied without showing. */
@Composable
private fun SecurityCodeRow(entry: VaultEntry, step: CodeStep, declined: Boolean, millisLeft: Long, ask: (Boolean) -> Unit,
    hide: () -> Unit, copy: (String, String) -> Unit, authenticate: (() -> Unit) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val dots = "•".repeat(securityCodeLength(displayNetwork(entry)))
    val label = stringResource(R.string.cw_security_code)
    val hidden = stringResource(R.string.cw_code_hidden_spoken)
    FieldRow(3, 5, label, {
        when {
            entry.fourthValue.isEmpty() -> NotSet()
            step == CodeStep.WAITING -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(CardWalletFingerprint, null, Modifier.size(18.dp), tint = statusColors(StatusKind.SUCCESS).accent)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.cw_code_waiting), style = MaterialTheme.typography.bodyMedium)
            }
            step == CodeStep.SHOWN -> Column {
                Text(entry.fourthValue, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.cw_code_hides_in, ((millisLeft + 999) / 1000).toInt()),
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            else -> Column {
                Text(dots, Modifier.semantics { contentDescription = hidden }, fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyLarge)
                when {
                    step == CodeStep.COPIED -> HintLine(NuvoriIcons.Check, statusColors(StatusKind.SUCCESS).accent,
                        stringResource(R.string.cw_code_copied))
                    declined -> HintLine(NuvoriIcons.Error, scheme.error, stringResource(R.string.cw_code_declined))
                    else -> HintLine(NuvoriIcons.Shield, scheme.onSurfaceVariant, stringResource(R.string.cw_code_asks_first))
                }
            }
        }
    }) {
        if (entry.fourthValue.isNotEmpty()) when (step) {
            CodeStep.WAITING -> Unit
            CodeStep.SHOWN -> {
                CountdownRing((millisLeft / SHOWN_MS.toFloat()).coerceIn(0f, 1f), (millisLeft + 999) / 1000,
                    MaterialTheme.colorScheme.primary, Modifier.padding(horizontal = 6.dp))
                IconButton(onClick = hide, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.EyeOff, stringResource(R.string.cw_hide_code), Modifier.size(20.dp))
                }
                // Copying goes through the gate every time, as on the card's other screens.
                CopyButton(stringResource(R.string.cw_copy_code_asks)) { authenticate { copy(SECURITY_CODE_COPY_LABEL, entry.fourthValue) } }
            }
            else -> {
                if (declined) TextButton(onClick = { ask(false) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.cw_try_again))
                } else IconButton(onClick = { ask(false) }, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.Eye, stringResource(R.string.cw_show_code_asks), Modifier.size(20.dp))
                }
                CopyButton(stringResource(R.string.cw_copy_code_asks)) { ask(true) }
            }
        }
    }
}

@Composable
private fun HintLine(icon: androidx.compose.ui.graphics.vector.ImageVector, tint: androidx.compose.ui.graphics.Color, text: String) {
    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(14.dp), tint = tint)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One labelled field in the grouped card, read as one item, with its buttons after it. */
@Composable
private fun FieldRow(index: Int, count: Int, label: String, value: @Composable () -> Unit, actions: @Composable RowScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().groupedSegment(index, count, scheme.raised, scheme.hairline).heightIn(min = 64.dp)
        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            value()
        }
        actions()
    }
}

@Composable
private fun NotSet() {
    Text(stringResource(R.string.cw_not_set), style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun CopyButton(description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(NuvoriIcons.Copy, description, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Section titles in the details' own style: small capitals above each group of fields. */
@Composable
internal fun WalletSectionTitle(text: String) {
    Text(text.uppercase(Locale.getDefault()), color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() })
}

/** Shows up to four typed expiry digits as MM/YY. The field keeps only the digits, so the cursor never jumps. */
internal object ExpiryVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val digits = text.text
        val shown = formatExpiryInput(digits)
        val slash = digits.length > 2
        return TransformedText(AnnotatedString(shown), object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = if (slash && offset > 2) offset + 1 else offset
            override fun transformedToOriginal(offset: Int): Int =
                (if (slash && offset > 2) offset - 1 else offset).coerceIn(0, digits.length)
        })
    }
}

/** "Visa codes have 3 digits." */
@Composable
internal fun codeLengthWarning(network: String): String {
    val word = networkWord(network)
    val length = securityCodeLength(network)
    return if (word.isBlank()) stringResource(R.string.cw_warn_code_length_plain, length)
        else stringResource(R.string.cw_warn_code_length, word, length)
}
