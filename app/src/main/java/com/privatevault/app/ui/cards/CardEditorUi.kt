@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.privatevault.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.cards.CardNetwork
import com.privatevault.app.cards.ExpiryCheck
import com.privatevault.app.cards.NfcMiss
import com.privatevault.app.cards.NumberCheck
import com.privatevault.app.cards.cardNetworkOf
import com.privatevault.app.cards.expiryCheck
import com.privatevault.app.cards.expiryMonth
import com.privatevault.app.cards.formatExpiryInput
import com.privatevault.app.cards.maskedNumber
import com.privatevault.app.cards.networkWord
import com.privatevault.app.cards.nfcMiss
import com.privatevault.app.cards.numberCheck
import com.privatevault.app.cards.securityCodeLength
import com.privatevault.app.cards.securityCodeLooksWrong
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.CardKind
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.data.VaultGroup
import com.privatevault.app.nfc.CardImport
import com.privatevault.app.nfc.cardNetwork
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/*
 * Add and edit a card in the calm wallet: a live preview face, the network found from the number (RuPay included),
 * and checks at each field. Mistakes that would lose the card (no name, no number, a bad month) stop Save; details
 * that only look wrong (the card check, a past date, the code's length) are named once, and a second Save keeps them.
 * Tap to fill reads a contactless card over NFC with the app's existing reader, inside a sheet that shows each step.
 */

@Composable
internal fun CardEditor(
    existing: VaultEntry?,
    groups: List<VaultGroup>,
    initialGroups: Set<String>,
    viewModel: VaultViewModel,
    onDismiss: () -> Unit,
    onSave: (VaultEntry, Set<String>, List<DraftPhoto>) -> Unit,
) {
    val photoDraft = rememberPhotoDraftEditor(viewModel)
    val today = rememberWalletToday()
    val reduceMotion = rememberReduceMotion()
    val nfcEnabled by viewModel.nfcEnabled.collectAsStateWithLifecycle()
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var digits by remember { mutableStateOf(existing?.primaryValue.orEmpty().filter(Char::isDigit).take(19)) }
    var holder by remember { mutableStateOf(existing?.secondaryValue.orEmpty()) }
    // A saved expiry stays exactly as saved until it is edited.
    val savedExpiry = existing?.tertiaryValue.orEmpty()
    var expiryDigits by remember { mutableStateOf(expiryDigitsOf(savedExpiry)) }
    var expiryEdited by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf(existing?.fourthValue.orEmpty()) }
    var cardKind by remember { mutableStateOf(existing?.cardKind ?: CardKind.CREDIT) }
    // Empty means "use the network the number shows".
    var typedNetwork by remember { mutableStateOf(existing?.network.orEmpty().trim()) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }
    var tags by remember { mutableStateOf(existing?.tags.orEmpty()) }
    var selectedGroups by remember { mutableStateOf(initialGroups) }
    val colors = remember(existing?.id) {
        colorsByUsage(viewModel.entries.value.filter { it.entry.type == EntryType.CARD }.groupingBy { it.entry.color }.eachCount())
    }
    var color by remember { mutableStateOf(existing?.color ?: colors.first().value) }
    val usedCardColors = remember(existing?.id) {
        CardColorMath.usedColors(viewModel.entries.value.filter { it.entry.type == EntryType.CARD && it.entry.id != existing?.id }.map { it.entry.color })
    }
    var moreColors by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(false) }
    var warned by remember { mutableStateOf(false) }
    var tapToFill by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { viewModel.cancelNfcScan() } }

    val detected = cardNetwork(digits)
    val network = typedNetwork.ifEmpty { detected }
    val expiryText = if (expiryEdited) formatExpiryInput(expiryDigits) else savedExpiry
    val numberState = numberCheck(digits)
    val expiryState = if (expiryEdited) expiryCheck(expiryText, today) else ExpiryCheck.OK
    val fullLength = when (cardNetworkOf(network)) { CardNetwork.AMEX -> 15; CardNetwork.DINERS -> 14; else -> 16 }
    val codeLength = securityCodeLength(network)
    val titleError = tried && title.isBlank()
    val numberError = tried && numberState == NumberCheck.EMPTY
    val expiryError = expiryState == ExpiryCheck.BAD_MONTH || (tried && expiryState == ExpiryCheck.INCOMPLETE)
    val numberWarning = (numberState == NumberCheck.FAILS_CHECK && (tried || digits.length >= fullLength)) ||
        (numberState == NumberCheck.TOO_SHORT && tried)
    val codeWarning = securityCodeLooksWrong(code, network) && (tried || code.length > codeLength)
    val warnings = listOf(numberState == NumberCheck.FAILS_CHECK || numberState == NumberCheck.TOO_SHORT,
        expiryState == ExpiryCheck.PASSED, securityCodeLooksWrong(code, network)).count { it }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val save: () -> Unit = save@{
        tried = true
        val firstError = when {
            title.isBlank() -> TITLE_ITEM
            digits.isEmpty() -> NUMBER_ITEM
            expiryState == ExpiryCheck.BAD_MONTH || expiryState == ExpiryCheck.INCOMPLETE -> EXPIRY_ITEM
            else -> null
        }
        if (firstError != null) { scope.launch { listState.animateScrollToItem(firstError) }; return@save }
        if (warnings > 0 && !warned) { warned = true; scope.launch { listState.animateScrollToItem(0) }; return@save }
        val saved = (existing ?: VaultEntry(type = EntryType.CARD, title = title)).copy(title = title.trim(), primaryValue = digits,
            secondaryValue = holder.trim(), tertiaryValue = expiryText.trim(), fourthValue = code.trim(), cardKind = cardKind,
            network = network.trim(), notes = notes.trim(), tags = tags.trim(), color = color)
        onSave(saved, selectedGroups, photoDraft.takeForSave())
    }
    val face = FaceInfo(title, digits, holder, expiryText, network, cardKind, color, existing?.favorite ?: false)
    val largeText = LocalDensity.current.fontScale > 1.3f

    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().fillMaxHeight().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                BackIcon(onDismiss)
                Text(stringResource(if (existing == null) R.string.cw_add_card else R.string.cw_edit_card),
                    Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = save, enabled = !photoDraft.busy, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.Check, contentDescription = stringResource(R.string.cw_save_card))
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "preview") {
                    Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                        WalletCardFront(face, Modifier.widthIn(max = 360.dp).fillMaxWidth(),
                            description = stringResource(R.string.cw_preview_label))
                    }
                }
                item(key = "notice") {
                    if (warned && warnings > 0) StatusBanner(StatusKind.WARNING, stringResource(R.string.cw_warn_save_again),
                        title = walletPlural(R.plurals.cw_warn_details, warnings, warnings))
                    else if (tried && (titleError || numberError || expiryError)) StatusBanner(StatusKind.ERROR,
                        stringResource(R.string.cw_error_fields))
                }
                item(key = "title") {
                    OutlinedTextField(title, { title = it.take(300) }, label = { Text(stringResource(R.string.cw_field_name)) },
                        placeholder = { Text(stringResource(R.string.cw_field_name_placeholder)) }, singleLine = true,
                        isError = titleError, supportingText = if (titleError) {{ Text(stringResource(R.string.cw_error_name)) }} else null,
                        trailingIcon = if (nfcEnabled && viewModel.nfcSupported) {{
                            IconButton(onClick = { tapToFill = true }, modifier = Modifier.size(48.dp)) {
                                Icon(NuvoriIcons.Nfc, stringResource(R.string.cw_scan_nfc), tint = MaterialTheme.colorScheme.primary)
                            }
                        }} else null,
                        modifier = Modifier.fillMaxWidth())
                }
                item(key = "number") {
                    val amex = cardNetworkOf(detected) == CardNetwork.AMEX
                    val detectedNote = if (detected.isNotEmpty()) stringResource(R.string.cw_network_detected, networkWord(detected)) else null
                    val message = when {
                        numberError -> stringResource(R.string.cw_error_number)
                        numberWarning && numberState == NumberCheck.FAILS_CHECK -> stringResource(R.string.cw_warn_number_check)
                        numberWarning -> stringResource(R.string.cw_warn_number_short)
                        else -> detectedNote
                    }
                    OutlinedTextField(digits, { digits = it.filter(Char::isDigit).take(19) },
                        label = { Text(stringResource(R.string.cw_field_number)) }, singleLine = true,
                        isError = numberError, visualTransformation = remember(amex) { CardNumberTransformation(amex) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        supportingText = if (message != null) {{
                            Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                color = if (numberWarning) statusColors(StatusKind.WARNING).accent else Color.Unspecified)
                        }} else null,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth())
                }
                item(key = "type") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.cw_field_type), style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(CardKind.CREDIT to R.string.cw_kind_credit, CardKind.DEBIT to R.string.cw_kind_debit).forEach { (kind, label) ->
                                FilterChip(cardKind == kind, { cardKind = kind }, { Text(stringResource(label)) }, shape = NuvoriShapes.Chip,
                                    leadingIcon = if (cardKind == kind) {{ Icon(NuvoriIcons.Check, null, Modifier.size(16.dp)) }} else null)
                            }
                        }
                        val networkNote = when {
                            detected.isEmpty() -> null
                            typedNetwork.isEmpty() -> stringResource(R.string.cw_network_from_number)
                            cardNetworkOf(typedNetwork) != cardNetworkOf(detected) -> stringResource(R.string.cw_network_typed)
                            else -> null
                        }
                        OutlinedTextField(network, { typedNetwork = it.take(40).trimStart() },
                            label = { Text(stringResource(R.string.cw_field_network)) },
                            placeholder = { Text(stringResource(R.string.cw_network_placeholder)) }, singleLine = true,
                            supportingText = if (networkNote != null) {{ Text(networkNote) }} else null, modifier = Modifier.fillMaxWidth())
                    }
                }
                item(key = "holder") {
                    OutlinedTextField(holder, { holder = it.take(200) }, label = { Text(stringResource(R.string.cw_field_holder)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item(key = "expiry") {
                    val expiryMessage = when (expiryState) {
                        ExpiryCheck.BAD_MONTH -> stringResource(R.string.cw_error_month)
                        ExpiryCheck.INCOMPLETE -> if (tried) stringResource(R.string.cw_error_expiry) else null
                        ExpiryCheck.PASSED -> stringResource(R.string.cw_warn_expiry_passed)
                        ExpiryCheck.THIS_MONTH -> stringResource(R.string.cw_caption_this_month)
                        else -> null
                    }
                    val expiryField = @Composable { modifier: Modifier ->
                        OutlinedTextField(expiryDigits, { expiryDigits = it.filter(Char::isDigit).take(4); expiryEdited = true },
                            label = { Text(stringResource(R.string.cw_field_expiry)) },
                            placeholder = { Text(stringResource(R.string.cw_expiry_placeholder)) }, singleLine = true,
                            isError = expiryError, visualTransformation = if (expiryEdited || expiryMonth(savedExpiry) != null)
                                ExpiryVisualTransformation else VisualTransformation.None,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            supportingText = if (expiryMessage != null) {{
                                Text(expiryMessage, color = if (expiryState == ExpiryCheck.PASSED) statusColors(StatusKind.WARNING).accent
                                    else Color.Unspecified)
                            }} else null,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                            modifier = modifier)
                    }
                    val codeField = @Composable { modifier: Modifier ->
                        OutlinedTextField(code, { code = it.filter(Char::isDigit).take(4) },
                            label = { Text(stringResource(R.string.cw_security_code)) }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            supportingText = if (codeWarning) {{
                                Text(codeLengthWarning(network),
                                    color = statusColors(StatusKind.WARNING).accent)
                            }} else null,
                            modifier = modifier)
                    }
                    if (largeText) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        expiryField(Modifier.fillMaxWidth()); codeField(Modifier.fillMaxWidth())
                    } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        expiryField(Modifier.weight(1f)); codeField(Modifier.weight(1f))
                    }
                }
                item(key = "color") {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.cw_card_color), style = MaterialTheme.typography.labelLarge)
                        FlowRow(Modifier.selectableGroup()) {
                            colors.take(10).forEach { option -> Swatch(option, color == option.value) { color = option.value } }
                        }
                        TextButton(onClick = { moreColors = !moreColors }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(if (moreColors) R.string.cw_fewer_colors else R.string.cw_more_colors))
                        }
                        if (moreColors) CardColorPicker(color = color, onColor = { color = it }, used = usedCardColors,
                            title = title, lastDigits = digits.takeLast(4))
                    }
                }
                item(key = "notes") {
                    OutlinedTextField(notes, { notes = it }, label = { Text(stringResource(R.string.notes)) }, minLines = 2,
                        modifier = Modifier.fillMaxWidth())
                }
                item(key = "photos") { PhotoDraftControls(photoDraft, viewModel) }
                item(key = "tags") {
                    OutlinedTextField(tags, { tags = it }, label = { Text(stringResource(R.string.tags)) },
                        placeholder = { Text(stringResource(R.string.travel_business_banking)) }, modifier = Modifier.fillMaxWidth())
                }
                val plainGroups = groups.filter { it.folderType == null }
                if (plainGroups.isNotEmpty()) item(key = "groups") {
                    Column {
                        Text(stringResource(R.string.groups), style = MaterialTheme.typography.labelMedium)
                        plainGroups.forEach { group ->
                            val toggle = { selectedGroups = if (group.id in selectedGroups) selectedGroups - group.id else selectedGroups + group.id }
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = toggle),
                                verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(group.id in selectedGroups, { toggle() }); Text(group.name)
                            }
                        }
                    }
                }
                item(key = "save") {
                    Button(onClick = save, enabled = !photoDraft.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(NuvoriIcons.Check, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.cw_save_card))
                    }
                }
            }
        }
    }
    if (tapToFill) NfcTapSheet(viewModel, face, reduceMotion, onRead = { card ->
        // The same fields the editor has always filled from a scan; the security code is never read over NFC.
        digits = card.number.filter(Char::isDigit).take(19)
        holder = card.holder
        expiryDigits = expiryDigitsOf(card.expiry)
        expiryEdited = card.expiry.isNotBlank()
        code = ""
        typedNetwork = card.network.trim()
        if (title.isBlank()) title = card.network
    }) { tapToFill = false }
}

// The editor's items, in order, for scrolling to the first field that needs attention.
private const val TITLE_ITEM = 2
private const val NUMBER_ITEM = 3
private const val EXPIRY_ITEM = 6

/** The digits of a saved expiry as MMYY, or the typed digits when it can't be read. */
private fun expiryDigitsOf(saved: String): String =
    com.privatevault.app.autofill.parseExpiry(saved.trim())?.let { (month, year) ->
        String.format(Locale.ROOT, "%02d%02d", month, year % 100)
    } ?: saved.filter(Char::isDigit).take(4)

/** One color to pick: a 48 dp target around a 32 dp swatch, read as its name. */
@Composable
private fun Swatch(option: CardColor, selected: Boolean, onClick: () -> Unit) {
    val swatch = Color(option.value)
    Box(Modifier.size(48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = option.name }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(swatch).border(1.dp, MaterialTheme.colorScheme.hairline, RoundedCornerShape(8.dp))
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp)) else Modifier),
            contentAlignment = Alignment.Center) {
            if (selected) Icon(NuvoriIcons.Check, null, Modifier.size(18.dp), tint = inkFor(swatch))
        }
    }
}

/** Groups a typed card number for reading (4-4-4-4, or 4-6-5 for Amex). The field keeps only the digits. */
private class CardNumberTransformation(private val amex: Boolean) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val digits = text.text
        // Where a space goes: 4-6-5 for Amex while it is typed, otherwise every four digits.
        val breaks = (if (amex) listOf(4, 10) else listOf(4, 8, 12, 16)).filter { it < digits.length }
        val shown = buildString {
            digits.forEachIndexed { index, char -> if (index in breaks) append(' '); append(char) }
        }
        return TransformedText(AnnotatedString(shown), object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = offset + breaks.count { it < offset }
            override fun transformedToOriginal(offset: Int): Int {
                var spaces = 0
                breaks.forEachIndexed { index, at -> if (at + index < offset) spaces++ }
                return (offset - spaces).coerceIn(0, digits.length)
            }
        })
    }

    override fun equals(other: Any?) = other is CardNumberTransformation && other.amex == amex
    override fun hashCode() = amex.hashCode()
}

// ---------------------------------------------------------------------------------------------
// Tap to fill
// ---------------------------------------------------------------------------------------------

private enum class TapStep { WAITING, MISSED, READ }

/**
 * Reads a card with the app's NFC reader, unchanged: the sheet only shows what happens. Waiting, the card face moves
 * gently toward the phone; a miss turns it back with a small shake and a plain reason, never a red flash; a read
 * settles the face and ticks off each field as it fills. With animations off, the states simply change.
 */
@Composable
private fun NfcTapSheet(viewModel: VaultViewModel, face: FaceInfo, reduceMotion: Boolean, onRead: (CardImport) -> Unit,
    onDismiss: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var step by remember { mutableStateOf(TapStep.WAITING) }
    var miss by remember { mutableStateOf<NfcMiss?>(null) }
    // What the read filled, for the ticks: masked number, name and expiry. Never the security code.
    var filled by remember { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    DisposableEffect(Unit) { onDispose { viewModel.cancelNfcScan() } }
    LaunchedEffect(attempt) {
        step = TapStep.WAITING
        miss = null
        viewModel.requestNfcScan()
        combine(viewModel.nfcScanning, viewModel.nfcResult) { scanning, result -> !scanning || result != null }.first { it }
        yield() // The reader reports a failure right after it stops.
        val result = viewModel.nfcResult.value
        if (result != null) {
            viewModel.consumeNfcResult()
            val last = result.number.filter(Char::isDigit)
            filled = listOfNotNull(
                last.takeIf { it.isNotEmpty() }?.let { R.string.cw_field_number to maskedNumber(it).let { (dots, end) -> dots.takeLast(5) + end } },
                result.holder.trim().takeIf { it.isNotEmpty() }?.let { R.string.cw_field_holder to it },
                result.expiry.trim().takeIf { it.isNotEmpty() }?.let { R.string.cw_field_expiry to displayExpiry(it) },
            )
            onRead(result)
            step = TapStep.READ
        } else {
            // The reader's message would show as an error snackbar; the sheet says it calmly instead.
            val notice = viewModel.notice.value
            val reason = notice?.let { nfcMiss(it.text) }
            if (reason != null) viewModel.clearNotice(notice)
            miss = reason
            step = TapStep.MISSED
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = NuvoriShapes.Sheet, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            TapPicture(step, attempt, face, reduceMotion)
            val (title, body) = when (step) {
                TapStep.WAITING -> stringResource(R.string.cw_tap_hold) to stringResource(R.string.cw_tap_hold_note)
                TapStep.READ -> stringResource(R.string.cw_tap_read) to stringResource(R.string.cw_tap_read_note)
                TapStep.MISSED -> when (miss) {
                    NfcMiss.TIMED_OUT -> stringResource(R.string.cw_tap_timed_out) to stringResource(R.string.cw_tap_timed_out_note)
                    NfcMiss.MOVED_AWAY -> stringResource(R.string.cw_tap_moved) to stringResource(R.string.cw_tap_moved_note)
                    NfcMiss.NOT_READABLE -> stringResource(R.string.cw_tap_unreadable) to stringResource(R.string.cw_tap_unreadable_note)
                    NfcMiss.NFC_OFF -> stringResource(R.string.cw_tap_nfc_off) to stringResource(R.string.cw_tap_nfc_off_note)
                    NfcMiss.NO_READER, NfcMiss.UNAVAILABLE -> stringResource(R.string.cw_tap_unavailable) to stringResource(R.string.cw_tap_unavailable_note)
                    null -> stringResource(R.string.cw_tap_stopped) to stringResource(R.string.cw_tap_stopped_note)
                }
            }
            // One live region, so TalkBack says each step once.
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() })
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center)
            }
            if (step == TapStep.READ) FilledTicks(filled, reduceMotion)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically) {
                when (step) {
                    TapStep.WAITING -> TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.cancel))
                    }
                    TapStep.MISSED -> {
                        TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cw_tap_by_hand)) }
                        if (miss != NfcMiss.NO_READER && miss != NfcMiss.UNAVAILABLE)
                            Button(onClick = { attempt++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cw_try_again)) }
                    }
                    TapStep.READ -> Button(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cw_tap_done)) }
                }
            }
        }
    }
}

/** The phone and the card: the card eases toward the phone while waiting, shakes and backs off on a miss, settles on a read. */
@Composable
private fun TapPicture(step: TapStep, attempt: Int, face: FaceInfo, reduceMotion: Boolean) {
    val outline = MaterialTheme.colorScheme.outline
    val approach = if (reduceMotion || step != TapStep.WAITING) null else rememberInfiniteTransition(label = "tap wait")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "approach")
    val miss = remember { Animatable(0f) }
    LaunchedEffect(step, attempt) {
        if (step == TapStep.MISSED) { miss.snapTo(0f); if (reduceMotion) miss.snapTo(1f) else miss.animateTo(1f, tween(460)) }
        else miss.snapTo(0f)
    }
    val settle = remember { Animatable(1f) }
    LaunchedEffect(step) {
        if (step == TapStep.READ && !reduceMotion) {
            settle.snapTo(1.05f)
            settle.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
        } else settle.snapTo(1f)
    }
    Box(Modifier.fillMaxWidth().height(196.dp), contentAlignment = Alignment.TopCenter) {
        // The phone, seen from the front, with its top edge where the reader usually sits.
        Box(Modifier.padding(top = 4.dp).size(width = 108.dp, height = 168.dp)
            .border(2.dp, outline, RoundedCornerShape(20.dp))) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = 10.dp).size(width = 28.dp, height = 4.dp)
                .background(outline, RoundedCornerShape(2.dp)))
        }
        WalletCardFront(face, Modifier.align(Alignment.BottomCenter).width(208.dp).graphicsLayer {
            val toward = when (step) {
                TapStep.WAITING -> approach?.value ?: .6f
                TapStep.MISSED -> 1f - miss.value
                TapStep.READ -> 1f
            }
            // Waiting: up to 36 dp below its resting place. A miss slides it back down with a small side-to-side shake.
            translationY = (1f - toward) * 36.dp.toPx()
            if (step == TapStep.MISSED) translationX = (sin(miss.value * 3 * PI) * (1f - miss.value) * 6.dp.toPx()).toFloat()
            val grow = if (step == TapStep.WAITING) .96f + .04f * toward else settle.value
            scaleX = grow
            scaleY = grow
            alpha = if (step == TapStep.MISSED) 1f - .2f * miss.value else 1f
        })
    }
}

/** Each filled field appears with a check, one after another, the number masked. */
@Composable
private fun FilledTicks(filled: List<Pair<Int, String>>, reduceMotion: Boolean) {
    var shown by remember(filled) { mutableIntStateOf(if (reduceMotion) filled.size else 0) }
    LaunchedEffect(filled, reduceMotion) {
        if (reduceMotion) { shown = filled.size; return@LaunchedEffect }
        while (shown < filled.size) { delay(220); shown++ }
    }
    val green = statusColors(StatusKind.SUCCESS).accent
    Column(Modifier.fillMaxWidth()) {
        filled.forEachIndexed { index, (label, value) ->
            AnimatedVisibility(index < shown, enter = if (reduceMotion) fadeIn(snap()) else fadeIn(tween(180)) + expandVertically(tween(180))) {
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(NuvoriIcons.Check, null, Modifier.size(18.dp), tint = green)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        fontFamily = if (label == R.string.cw_field_holder) FontFamily.Default else FontFamily.Monospace,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
