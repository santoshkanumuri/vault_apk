package com.privatevault.app

import android.Manifest
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.ContextCompat
import com.privatevault.app.cards.BarcodeMatrix
import com.privatevault.app.cards.BarcodeReading
import com.privatevault.app.cards.BarcodeModules
import com.privatevault.app.cards.CardGroup
import com.privatevault.app.cards.OtherCardBarcode
import com.privatevault.app.cards.OtherCardRules
import com.privatevault.app.cards.cardGroup
import com.privatevault.app.cards.formatExpiryInput
import com.privatevault.app.controls.FilledTonalButton
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.floor
import kotlin.math.min

/*
 * Other cards (WALL-1): library, gym, loyalty and transit cards in the wallet. Each has a face in its own color and a
 * back with its barcode on a white panel, drawn here from zxing's modules, offline. "Show at the counter" puts the
 * barcode full screen at full brightness with the screen kept on, the same way Show it does for photos: brightness and
 * keep-on belong to the dialog's own window, the screen stays secure, and Back, Home, the screen turning off or two
 * minutes without a touch put everything back. Never offered at checkout, for autofill or in Quick copy's card fields.
 */

/** Lucide "barcode", the mark of an other card. */
internal val OtherCardIcon: ImageVector by lazy { lucide("barcode") {
    path("M3 5v14")
    path("M8 5v14")
    path("M12 5v14")
    path("M17 5v14")
    path("M21 5v14")
} }

/** Show at the counter puts everything back after this long without a touch, as Show it does for photos. */
private const val SHOW_IDLE_STOP_MILLIS = 2 * 60 * 1000L

/** The destination that lists [type]: other cards live in the Cards wallet. */
internal fun tabFor(type: EntryType): VaultTab =
    if (type == EntryType.PASS) VaultTab.CARDS else VaultTab.entries.first { it.type == type }

/** An other card's barcode format, or null when it shows its number only. */
internal val VaultEntry.otherCardBarcode: OtherCardBarcode? get() = OtherCardBarcode.of(fourthValue)

/**
 * The fourth group of the wallet, after the payment cards: every other card as a face, two or three side by side when
 * they fit, and a dashed slot that adds one while every paired device can show them ([waiting] is null).
 */
internal fun LazyListScope.otherCardsSection(others: List<EntryWithDetails>, columns: Int, selectedId: String?,
    select: (String) -> Unit, waiting: String?, onAdd: () -> Unit) {
    if (others.isEmpty()) return
    item(key = "head-other") { WalletGroupHead(R.string.oc_group, others.size) }
    val cells: List<EntryWithDetails?> = if (waiting == null) others + null else others
    cells.chunked(columns.coerceAtLeast(1)).forEachIndexed { row, chunk ->
        item(key = "other-row-$row-${chunk.firstOrNull()?.entry?.id ?: "add"}") {
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                chunk.forEach { item ->
                    Box(Modifier.weight(1f).widthIn(max = 420.dp)) {
                        if (item == null) DashedSlot(stringResource(R.string.oc_add_slot),
                            Modifier.fillMaxWidth().aspectRatio(WALLET_CARD_RATIO), small = true, description = null, onClick = onAdd)
                        else Column {
                            OtherCardFace(item.entry, Modifier.fillMaxWidth(), selected = item.entry.id == selectedId) { select(item.entry.id) }
                            OtherCardCaption(item.entry)
                        }
                    }
                }
                repeat(columns - chunk.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Under a face, only when the card has an expiry that matters: soon or past. */
@Composable
private fun OtherCardCaption(entry: VaultEntry) {
    if (entry.tertiaryValue.isBlank()) return
    val group = cardGroup(entry.tertiaryValue, LocalDate.now())
    if (group == CardGroup.IN_USE) return
    val kind = if (group == CardGroup.EXPIRED) StatusKind.ERROR else StatusKind.WARNING
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusChip(kind, stringResource(if (group == CardGroup.EXPIRED) R.string.cw_chip_expired else R.string.cw_chip_soon))
        Spacer(Modifier.width(8.dp))
        Text(displayExpiry(entry.tertiaryValue), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The front: the card's color, its issuer, its name and the last four of its number. Never the whole number. */
@Composable
internal fun OtherCardFace(entry: VaultEntry, modifier: Modifier, selected: Boolean = false, onClick: (() -> Unit)? = null) {
    val background = Color(entry.color or 0xFF000000L)
    val ink = inkFor(background)
    val ending = OtherCardRules.lastFour(entry.primaryValue)
    val title = entry.title.ifBlank { entry.network }
    val label = if (ending.isEmpty()) stringResource(R.string.oc_face_label, title)
        else stringResource(R.string.oc_face_label_ending, title, ending)
    BoxWithConstraints(modifier.aspectRatio(WALLET_CARD_RATIO)) {
        val width = maxWidth
        val shape = RoundedCornerShape(width * .044f)
        val unit = width / 100f
        Box(Modifier.fillMaxSize().clip(shape).background(background)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .then(if (onClick != null) Modifier.tappable(onClick = onClick) else Modifier)
            .semantics { contentDescription = label }
            .padding(unit * 6)) {
            if (entry.network.isNotBlank() && entry.network != title) Text(entry.network.uppercase(), Modifier.align(Alignment.TopStart),
                color = ink.copy(alpha = .8f), style = MaterialTheme.typography.labelMedium, letterSpacing = 1.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(OtherCardIcon, null, Modifier.align(Alignment.TopEnd).size(unit * 9), tint = ink.copy(alpha = .8f))
            Text(title, Modifier.align(Alignment.CenterStart).padding(end = unit * 6), color = ink,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            if (ending.isNotEmpty()) Text(stringResource(R.string.oc_ending, ending), Modifier.align(Alignment.BottomStart),
                color = ink.copy(alpha = .85f), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
            if (entry.secondaryValue.isNotBlank()) Text(entry.secondaryValue, Modifier.align(Alignment.BottomEnd).widthIn(max = width * .5f),
                color = ink.copy(alpha = .85f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The back: the barcode on a white panel with the number in large digits under it, or the number alone. */
@Composable
internal fun OtherCardBack(entry: VaultEntry, modifier: Modifier) {
    BoxWithConstraints(modifier.aspectRatio(WALLET_CARD_RATIO)) {
        val shape = RoundedCornerShape(maxWidth * .044f)
        Box(Modifier.fillMaxSize().clip(shape).background(Color.White)
            .border(1.dp, MaterialTheme.colorScheme.hairline, shape).padding(maxWidth * .06f), contentAlignment = Alignment.Center) {
            BarcodeAndNumber(entry, Modifier.fillMaxWidth(), large = false)
        }
    }
}

/** The barcode, then the number read the way it is printed. Dark on white, whatever the theme, so scanners read it. */
@Composable
private fun BarcodeAndNumber(entry: VaultEntry, modifier: Modifier, large: Boolean) {
    val format = entry.otherCardBarcode
    val modules = remember(entry.primaryValue, entry.fourthValue) { format?.let { BarcodeMatrix.modules(it, entry.primaryValue) } }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (large) 16.dp else 8.dp)) {
        if (modules != null && format != null) {
            val spoken = stringResource(R.string.oc_barcode_description, format.label, entry.title)
            BarcodeCanvas(modules, Modifier.semantics { contentDescription = spoken }
                .then(if (modules.isSquare) Modifier.fillMaxWidth(if (large) .7f else .45f).aspectRatio(1f)
                    else Modifier.fillMaxWidth().aspectRatio(if (large) 2.6f else 3.4f)))
        } else if (!large) Text(stringResource(R.string.oc_number_only), color = Color(0xFF5F6368),
            style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        if (entry.primaryValue.isNotBlank()) Text(OtherCardRules.groupedNumber(entry.primaryValue), color = Color(0xFF111111),
            fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center,
            style = if (large) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium)
    }
}

/** Bars (or QR modules) drawn to whole pixels, so the edges stay sharp for a scanner. */
@Composable
private fun BarcodeCanvas(modules: BarcodeModules, modifier: Modifier) {
    Canvas(modifier) {
        // The quiet zone scanners need is part of the module count: 10 modules each side of a 1D code, 4 around a QR code.
        val quiet = if (modules.isSquare) BarcodeModules.QR_QUIET else BarcodeModules.LINEAR_QUIET
        val module = floor(min(size.width / (modules.width + 2 * quiet),
            if (modules.isSquare) size.height / (modules.height + 2 * quiet) else Float.MAX_VALUE)).coerceAtLeast(1f)
        val width = module * modules.width
        val height = if (modules.isSquare) module * modules.height else size.height
        val left = floor((size.width - width) / 2)
        val top = floor((size.height - height) / 2)
        for (y in 0 until modules.height) {
            var x = 0
            while (x < modules.width) {
                if (!modules[x, y]) { x++; continue }
                var end = x
                while (end < modules.width && modules[end, y]) end++
                drawRect(Color.Black, topLeft = Offset(left + x * module, top + if (modules.isSquare) y * module else 0f),
                    size = Size((end - x) * module, if (modules.isSquare) module else height))
                x = end
            }
        }
    }
}

/**
 * An other card's details: the face, which turns over to its barcode on a tap, "Show at the counter", and its
 * fields. Notes, photos (front and back), tags and groups follow as for any item.
 */
@Composable
internal fun OtherCardDetails(item: EntryWithDetails, viewModel: VaultViewModel, copy: (String, String) -> Unit) {
    val entry = item.entry
    val reduceMotion = rememberReduceMotion()
    var back by remember(entry.id) { mutableStateOf(false) }
    var showing by remember(entry.id) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (back) 180f else 0f,
        if (reduceMotion) snap() else tween(420, easing = FastOutSlowInEasing), label = "other card turn")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val turnLabel = stringResource(if (back) R.string.oc_turn_back else R.string.oc_turn_over)
            Box(Modifier.widthIn(max = 420.dp).fillMaxWidth()
                .clickable(onClickLabel = turnLabel, role = Role.Button) { back = !back }
                .graphicsLayer { rotationY = turn; cameraDistance = 12f * density }) {
                if (turn <= 90f) OtherCardFace(entry, Modifier.fillMaxWidth())
                else OtherCardBack(entry, Modifier.fillMaxWidth().graphicsLayer { rotationY = 180f })
            }
            Text(stringResource(R.string.oc_turn_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            if (entry.primaryValue.isNotBlank()) FilledTonalButton(onClick = { showing = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(OtherCardIcon, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.oc_show))
            }
        }
        WalletSectionTitle(stringResource(R.string.oc_details))
        HairlineCard(Modifier.fillMaxWidth()) {
            Column {
                OtherCardRow(stringResource(R.string.oc_field_number), OtherCardRules.groupedNumber(entry.primaryValue), monospace = true,
                    copyLabel = stringResource(R.string.oc_copy_number)) { copy("Card number", entry.primaryValue.trim()) }
                RowDivider()
                OtherCardRow(stringResource(R.string.oc_field_member), entry.secondaryValue,
                    copyLabel = stringResource(R.string.oc_copy_member)) { copy("Member name", entry.secondaryValue) }
                RowDivider()
                OtherCardRow(stringResource(R.string.oc_field_issuer), entry.network)
                if (entry.tertiaryValue.isNotBlank()) {
                    RowDivider()
                    OtherCardRow(stringResource(R.string.oc_field_expiry), displayExpiry(entry.tertiaryValue), monospace = true)
                }
                RowDivider()
                OtherCardRow(stringResource(R.string.oc_field_format),
                    entry.otherCardBarcode?.label ?: stringResource(R.string.oc_format_none))
            }
        }
    }
    if (showing) OtherCardShow(entry, viewModel) { showing = false }
}

@Composable
private fun RowDivider() = HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.hairline)

@Composable
private fun OtherCardRow(label: String, value: String, monospace: Boolean = false, copyLabel: String? = null, onCopy: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value.ifBlank { stringResource(R.string.oc_not_set) }, style = MaterialTheme.typography.bodyLarge,
                fontFamily = if (monospace && value.isNotBlank()) FontFamily.Monospace else null,
                color = if (value.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
        }
        if (onCopy != null && value.isNotBlank()) IconButton(onClick = onCopy, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Copy, contentDescription = copyLabel, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Show at the counter: the barcode and number full screen on white, at full brightness with the screen kept on, for
 * this dialog's own window only. Back, the close button, Home, the screen turning off or two minutes without a touch
 * close it and put brightness and the screen timeout back. The window stays secure (no screenshots).
 */
@Composable
private fun OtherCardShow(entry: VaultEntry, viewModel: VaultViewModel, close: () -> Unit) {
    val onClose by rememberUpdatedState(close)
    val lastTouch = remember { longArrayOf(android.os.SystemClock.uptimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            val left = (lastTouch[0] + SHOW_IDLE_STOP_MILLIS - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0L)
            if (left == 0L) { onClose(); break }
            delay(left)
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) onClose() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = SecureFlagPolicy.SecureOn)) {
        BackHandler { close() }
        BrightCounterWindow()
        Box(Modifier.fillMaxSize().background(Color.White)
            .pointerInput(Unit) {
                var reported = 0L
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        val now = android.os.SystemClock.uptimeMillis()
                        lastTouch[0] = now
                        // A dialog's touches don't reach the activity: report them so the inactivity lock keeps its timer.
                        if (now - reported >= 5_000L) { reported = now; viewModel.touch() }
                    }
                }
            }
            .padding(safeInsets).padding(24.dp)) {
            Column(Modifier.align(Alignment.Center).widthIn(max = 640.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Text(entry.title, color = Color(0xFF111111), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
                BarcodeAndNumber(entry, Modifier.fillMaxWidth(), large = true)
                Text(stringResource(R.string.oc_show_hint), color = Color(0xFF5F6368), style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center)
            }
            Surface(Modifier.align(Alignment.TopEnd), shape = NuvoriShapes.Control, color = Color(0x14000000), contentColor = Color(0xFF111111)) {
                IconButton(onClick = close, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.oc_close), modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

/** Full brightness and the screen kept on, for the Show dialog's own window only (as Show it does for photos). */
@Composable
private fun BrightCounterWindow() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        fun brightness(value: Float) {
            if (window == null) return
            val attributes = window.attributes
            attributes.screenBrightness = value
            window.attributes = attributes
        }
        brightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            brightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/**
 * The editor's fields for an other card (EntryEditor): its number and barcode, member name and expiry, then its name,
 * issuer and color. [formatError] names a number that doesn't fit the chosen barcode.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OtherCardEditorFields(
    title: String, onTitle: (String) -> Unit,
    issuer: String, onIssuer: (String) -> Unit,
    number: String, onNumber: (String) -> Unit,
    format: String, onFormat: (String) -> Unit,
    member: String, onMember: (String) -> Unit,
    expiry: String, onExpiry: (String) -> Unit,
    color: Long, onColor: (Long) -> Unit,
    titleError: Boolean, formatError: Boolean, titleFocus: FocusRequester,
) {
    val fieldShape = NuvoriShapes.Control
    val chosen = OtherCardBarcode.of(format)
    // Scan its barcode: the camera fills the number and the format. Nothing from the camera is kept.
    val context = LocalContext.current
    var scanning by remember { mutableStateOf(false) }
    var scanNote by remember { mutableStateOf<String?>(null) }
    val cameraNeeded = stringResource(R.string.oc_camera_needed)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { scanNote = null; scanning = true } else scanNote = cameraNeeded
    }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        EditorSection(stringResource(R.string.oc_section_card),
            info = SettingsInfo(stringResource(R.string.oc_info_title), stringResource(R.string.oc_info_text))) {
            TextButton(onClick = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanning = true
                else permission.launch(Manifest.permission.CAMERA)
            }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(NuvoriIcons.Scan, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.oc_scan))
            }
            scanNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            OutlinedTextField(number, { onNumber(it.take(OtherCardRules.MAX_NUMBER)) },
                label = { Text(stringResource(R.string.oc_field_number)) }, singleLine = true, shape = fieldShape,
                isError = formatError,
                supportingText = if (formatError && chosen != null) {{ Text(stringResource(R.string.oc_error_format, chosen.label)) }} else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrect = false, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth())
            BarcodeFormatField(chosen) { onFormat(it?.token.orEmpty()) }
            OutlinedTextField(member, onMember, label = { Text(stringResource(R.string.oc_field_member)) }, singleLine = true, shape = fieldShape,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(expiry, { onExpiry(formatExpiryInput(it)) }, label = { Text(stringResource(R.string.oc_field_expiry)) },
                placeholder = { Text(stringResource(R.string.oc_expiry_placeholder)) }, singleLine = true, shape = fieldShape,
                supportingText = { Text(stringResource(R.string.oc_expiry_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth())
        }
        EditorSection(stringResource(R.string.oc_section_look)) {
            OutlinedTextField(title, onTitle, label = { Text(stringResource(R.string.ef_name)) },
                placeholder = { Text(issuer.ifBlank { stringResource(R.string.oc_name_placeholder) }) }, singleLine = true, shape = fieldShape,
                isError = titleError, supportingText = if (titleError) {{ Text(stringResource(R.string.oc_error_name)) }} else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth().focusRequester(titleFocus))
            OutlinedTextField(issuer, { onIssuer(it.take(60)) }, label = { Text(stringResource(R.string.oc_field_issuer)) },
                placeholder = { Text(stringResource(R.string.oc_issuer_placeholder)) }, singleLine = true, shape = fieldShape,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth())
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.oc_color), style = MaterialTheme.typography.labelLarge)
                FlowRow(Modifier.selectableGroup()) {
                    cardColors.take(10).forEach { option ->
                        val selected = color == option.value
                        Box(Modifier.size(48.dp).selectable(selected, role = Role.RadioButton) { onColor(option.value) }
                            .semantics { contentDescription = option.name }, contentAlignment = Alignment.Center) {
                            val swatch = Color(option.value)
                            Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(swatch)
                                .border(if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                    else BorderStroke(1.dp, MaterialTheme.colorScheme.hairline), RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center) {
                                if (selected) Icon(NuvoriIcons.Check, null, Modifier.size(18.dp), tint = inkFor(swatch))
                            }
                        }
                    }
                }
            }
        }
    }
    if (scanning) QrScanner(
        onResult = { line ->
            scanning = false
            BarcodeReading.decode(line)?.let { (read, number) -> onNumber(number); onFormat(read.token) }
        },
        close = { scanning = false },
        title = stringResource(R.string.oc_scan),
        help = stringResource(R.string.oc_scan_help),
        read = { source -> BarcodeReading.read(source)?.let(BarcodeReading::encode) },
    )
}

/** The barcode format, as a field that opens a short menu. "Number only" shows the number without a barcode. */
@Composable
private fun BarcodeFormatField(chosen: OtherCardBarcode?, onChoose: (OtherCardBarcode?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.oc_field_format)
    val value = chosen?.label ?: stringResource(R.string.oc_format_none)
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(value, {}, readOnly = true, label = { Text(label) }, singleLine = true, shape = NuvoriShapes.Control,
            trailingIcon = { Icon(NuvoriIcons.ChevronDown, null, Modifier.size(18.dp)) }, modifier = Modifier.fillMaxWidth())
        // The field is read-only: the whole box opens the menu.
        Box(Modifier.matchParentSize().clip(NuvoriShapes.Control)
            .clickable(onClickLabel = label, role = Role.Button) { open = true }
            .semantics { contentDescription = "$label, $value" })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            OtherCardBarcode.entries.forEach { option ->
                DropdownMenuItem(text = { Text(option.label) }, onClick = { open = false; onChoose(option) },
                    trailingIcon = if (option == chosen) {{ Icon(NuvoriIcons.Check, null, Modifier.size(18.dp)) }} else null)
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.oc_format_none)) }, onClick = { open = false; onChoose(null) },
                trailingIcon = if (chosen == null) {{ Icon(NuvoriIcons.Check, null, Modifier.size(18.dp)) }} else null)
        }
    }
}
