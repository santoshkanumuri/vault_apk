package com.privatevault.app

import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.privatevault.app.controls.Button
import com.privatevault.app.controls.OutlinedButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.pins.PinItem
import com.privatevault.app.pins.PinRules
import com.privatevault.app.pins.ShownPin
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/*
 * The PIN sheet: the only place that shows a PIN. It asks for the check as it opens. A card's PIN shows on the back of
 * that card, which turns over; any other PIN shows in the slots under its mark. It hides after 15 seconds, on Hide, when
 * the sheet closes, when Nuvori leaves the screen and when the vault locks. The sheet has its own window, always secure.
 */

/** The card turns first, then the slots turn up on it. */
private const val CARD_TURN_MS = 420
private const val SLOTS_AFTER_CARD_MS = 260

@Composable
internal fun PinSheet(pin: PinItem, linked: VaultEntry?, desk: PinDesk, viewModel: VaultViewModel, openItem: (String, EntryType) -> Unit) {
    val reduceMotion = rememberReduceMotion()
    val value = desk.shown
    var millisLeft by remember { mutableLongStateOf(PinRules.SHOWN_MILLIS) }
    // The countdown of this reveal. The time decides, not the ticks.
    LaunchedEffect(desk.shows, value == null) {
        if (value == null) { millisLeft = PinRules.SHOWN_MILLIS; return@LaunchedEffect }
        val end = SystemClock.elapsedRealtime() + PinRules.SHOWN_MILLIS
        while (true) {
            val left = end - SystemClock.elapsedRealtime()
            if (left <= 0) break
            millisLeft = left
            delay(minOf(250L, left))
        }
        desk.hide()
    }
    PinSheetWindow(desk::close, viewModel, reduceMotion) {
        PinSheetHeader(pin, linked, desk, openItem)
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (linked?.type == EntryType.CARD) CardPin(linked, value, desk.shows, reduceMotion)
            else {
                PinMarkTile(pin.title, linked, 56.dp)
                PinValue(value, desk.shows, reduceMotion, startAfter = 0)
            }
            PinStatus(desk, millisLeft)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (value != null) {
                    OutlinedButton(onClick = desk::hide, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        ButtonContent(NuvoriIcons.EyeOff, stringResource(R.string.pins_hide))
                    }
                    Button(onClick = desk::copyShown, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        ButtonContent(NuvoriIcons.Copy, stringResource(R.string.pins_copy))
                    }
                } else {
                    Button(onClick = { desk.ask(pin.id, copy = false) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        ButtonContent(NuvoriIcons.Eye, stringResource(R.string.pins_show))
                    }
                    OutlinedButton(onClick = { desk.ask(pin.id, copy = true) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        ButtonContent(NuvoriIcons.Copy, stringResource(R.string.pins_copy))
                    }
                }
            }
        }
    }
}

@Composable
private fun ButtonContent(icon: ImageVector, label: String) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(8.dp))
    Text(label, maxLines = 2, textAlign = TextAlign.Center)
}

/** The PIN's name, what it is for, and everything else one can do with it (Delete last, in red). */
@Composable
private fun PinSheetHeader(pin: PinItem, linked: VaultEntry?, desk: PinDesk, openItem: (String, EntryType) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(pin.title.ifBlank { stringResource(R.string.pins_pin) }, Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Only when the name doesn't already say it.
            if (linked != null && !pin.title.startsWith(linked.title, ignoreCase = true)) Text(linked.title,
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                Icon(NuvoriIcons.More, stringResource(R.string.pins_more_actions), tint = scheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.pins_edit)) }, onClick = { menu = false; desk.edit(pin) },
                    leadingIcon = { Icon(NuvoriIcons.Edit, null, Modifier.size(18.dp)) })
                if (linked != null) DropdownMenuItem(
                    text = { Text(stringResource(if (linked.type == EntryType.CARD) R.string.pins_open_card else R.string.pins_open_login)) },
                    onClick = { menu = false; desk.close(); openItem(linked.id, linked.type) },
                    leadingIcon = { Icon(linked.type.icon, null, Modifier.size(18.dp)) })
                HorizontalDivider(color = scheme.hairline)
                DropdownMenuItem(text = { Text(stringResource(R.string.pins_delete), color = scheme.error) },
                    onClick = { menu = false; desk.hide(); desk.deleting = pin },
                    leadingIcon = { Icon(NuvoriIcons.Delete, null, Modifier.size(18.dp), tint = scheme.error) })
            }
        }
        IconButton(onClick = desk::close, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Close, stringResource(R.string.pins_close), tint = scheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        }
    }
}

/** One line under the PIN: the countdown, why it is hidden, or what was copied. Said once, never with the digits. */
@Composable
private fun PinStatus(desk: PinDesk, millisLeft: Long) {
    val shown = desk.step == PinStep.SHOWN
    val note = desk.note
    val text = stringResource(when {
        note != null -> note
        shown -> R.string.pins_hides_itself
        desk.step == PinStep.ASKING -> R.string.pins_asking
        else -> R.string.pins_hidden
    })
    val spoken = if (shown && note == null) stringResource(R.string.pins_shown_spoken) else text
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).clearAndSetSemantics { contentDescription = spoken; liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        if (shown) CountdownRing((millisLeft / PinRules.SHOWN_MILLIS.toFloat()).coerceIn(0f, 1f), (millisLeft + 999) / 1000,
            MaterialTheme.colorScheme.primary)
        else if (desk.step == PinStep.ASKING) Icon(CardWalletFingerprint, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The slots: four hidden ones, or the PIN, each slot turning up after the one before it. */
@Composable
private fun PinValue(value: ShownPin?, shows: Int, reduceMotion: Boolean, startAfter: Int, modifier: Modifier = Modifier, onCard: Boolean = false) {
    if (value == null) {
        PinSlots(hiddenPinSlots, stringResource(R.string.pins_hidden_spoken), modifier, onCard = onCard)
        return
    }
    val characters = remember(value) { PinRules.characters(value.text) }
    if (characters.isEmpty()) {
        Text(stringResource(R.string.pins_empty_value), modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium, color = if (onCard) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val slots = remember(value) { characters.map { PinSlot.Shown(it) } }
    val spoken = remember(value) { PinRules.spoken(value.text) }
    val total = SLOT_TURN_MS + SLOT_STEP_MS * (characters.size - 1).coerceAtMost(PinRules.PIN_MAX)
    val clock = remember(shows) { Animatable(0f) }
    if (!reduceMotion) LaunchedEffect(shows) {
        delay(startAfter.toLong())
        clock.animateTo(total.toFloat(), tween(total, easing = LinearEasing))
    }
    // A PIN longer than two rows has all its later slots turn with the last one.
    val turn: (() -> Float)? = if (reduceMotion) null else ({ if (clock.value >= total) Float.MAX_VALUE else clock.value })
    PinSlots(slots, spoken, modifier, onCard = onCard, turnMillis = turn)
}

/**
 * A card's PIN: the card's front while it is hidden, with four hidden slots under it, and its back with the PIN on it
 * once the check passed. The back is plain on purpose: it isn't the side with the security code.
 */
@Composable
private fun CardPin(card: VaultEntry, value: ShownPin?, shows: Int, reduceMotion: Boolean) {
    val face = remember(card) { card.faceInfo() }
    val turn by animateFloatAsState(if (value != null) 180f else 0f,
        if (reduceMotion) snap() else tween(CARD_TURN_MS, easing = FastOutSlowInEasing), label = "pin card turn")
    val front = stringResource(R.string.pins_for_card, card.title)
    Box(Modifier.widthIn(max = 260.dp).fillMaxWidth().graphicsLayer { rotationY = turn; cameraDistance = 12f * density }) {
        if (turn <= 90f) WalletCardFront(face, Modifier.fillMaxWidth(), description = front)
        else Box(Modifier.fillMaxWidth().aspectRatio(WALLET_CARD_RATIO).graphicsLayer { rotationY = 180f }) {
            WalletBlankFace(face, Modifier.fillMaxWidth()) { _, _ ->
                // The magnetic stripe, from the card's own color.
                Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.fillMaxWidth().fillMaxHeight(.10f))
                    Box(Modifier.fillMaxWidth().fillMaxHeight(.19f).background(lerp(Color(0xFF0D0D0D), Color(card.color).copy(alpha = 1f), .22f)))
                }
            }
            // Over the face, which hides its own print from screen readers; the PIN stays readable to them.
            if (value != null) BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                PinValue(value, shows, reduceMotion, SLOTS_AFTER_CARD_MS, Modifier.offset(y = maxHeight * .13f), onCard = true)
            }
        }
    }
    if (value == null) PinSlots(hiddenPinSlots, stringResource(R.string.pins_hidden_spoken))
}

/**
 * A bottom sheet in a window of its own that no screenshot, recording or cast shows. A tap outside, a drag down, Back and
 * Close all close it. On a wide screen it stays a sheet, no wider than a phone's.
 */
@Composable
private fun PinSheetWindow(onClose: () -> Unit, viewModel: VaultViewModel, reduceMotion: Boolean, content: @Composable () -> Unit) {
    // Read outside the dialog window: inside it the insets can read as zero (as in PasswordImportReviewPage).
    val insets: PaddingValues = WindowInsets.safeDrawing.asPaddingValues()
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = SecureFlagPolicy.SecureOn)) {
        // Android 14+: only services that are declared accessibility tools (TalkBack) can read this window.
        val view = LocalView.current
        DisposableEffect(view) {
            if (Build.VERSION.SDK_INT >= 34) view.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
            onDispose { }
        }
        val visible = remember { MutableTransitionState(false).apply { targetState = true } }
        var dragged by remember { mutableFloatStateOf(0f) }
        val closeAfter = with(LocalDensity.current) { 96.dp.toPx() }
        Box(Modifier.fillMaxSize().countsAsUse(viewModel).pointerInput(Unit) { detectTapGestures { onClose() } }
            .padding(top = insets.calculateTopPadding() + 8.dp), contentAlignment = Alignment.BottomCenter) {
            AnimatedVisibility(visible,
                enter = if (reduceMotion) fadeIn(snap()) else fadeIn(tween(NuvoriMotion.SCREEN_MS)) +
                    slideInVertically(tween(NuvoriMotion.SCREEN_MS + 40, easing = NuvoriMotion.EaseOut)) { it / 2 }) {
                Surface(Modifier.widthIn(max = 520.dp).fillMaxWidth().offset { IntOffset(0, dragged.roundToInt()) }
                    // A tap on the sheet itself doesn't close it.
                    .pointerInput(Unit) { detectTapGestures { } }, shape = NuvoriShapes.Sheet,
                    color = MaterialTheme.colorScheme.surfaceContainerLow, contentColor = MaterialTheme.colorScheme.onSurface) {
                    Column(Modifier.fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth().draggable(rememberDraggableState { delta -> dragged = (dragged + delta).coerceAtLeast(0f) },
                            Orientation.Vertical, onDragStopped = { velocity ->
                                if (dragged > closeAfter || velocity > 1_500f) onClose() else dragged = 0f
                            }).heightIn(min = 28.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(width = 32.dp, height = 4.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f)))
                        }
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(bottom = insets.calculateBottomPadding())) { content() }
                    }
                }
            }
        }
    }
}
