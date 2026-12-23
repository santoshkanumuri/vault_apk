package com.privatevault.app

import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.BiasAlignment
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
import androidx.compose.ui.unit.lerp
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

/** The card is wider while its back shows, for a long PIN. */
private val CARD_FRONT_WIDTH = 260.dp
private val CARD_BACK_WIDTH = 320.dp
private val CARD_SLOTS_GAP = 18.dp

/** Four slots of 56 dp at the most, each 8 to 7 high, with their 3 dp edge ([PinSlots]). */
private val HIDDEN_SLOTS_HEIGHT = 67.dp

private const val CLOSE_MS = 200

/** The copy button says "Copied" this long. */
private const val COPIED_MILLIS = 2_000L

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
    PinSheetWindow(desk::conceal, desk::close, viewModel, reduceMotion) { dismiss ->
        PinSheetHeader(pin, linked, desk, openItem, dismiss)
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
                    // The line above keeps counting down; the button says that it copied.
                    var copied by remember(desk.shows) { mutableStateOf(false) }
                    val before = remember(desk.shows) { desk.copies }
                    LaunchedEffect(desk.copies) {
                        if (desk.copies == before) return@LaunchedEffect
                        copied = true
                        delay(COPIED_MILLIS)
                        copied = false
                    }
                    Button(onClick = desk::copyShown, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .semantics { if (copied) liveRegion = LiveRegionMode.Polite }) {
                        ButtonContent(if (copied) NuvoriIcons.Check else NuvoriIcons.Copy,
                            stringResource(if (copied) R.string.pins_copied_short else R.string.pins_copy))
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
private fun PinSheetHeader(pin: PinItem, linked: VaultEntry?, desk: PinDesk, openItem: (String, EntryType) -> Unit, dismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(pin.title.ifBlank { stringResource(R.string.pins_pin) }, Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (desk.viewModel.pinNeedsCode(pin)) LockedLine()
            // Only when the name doesn't already say it.
            if (linked != null && !pin.title.startsWith(linked.title, ignoreCase = true)) Text(linked.title,
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                Icon(NuvoriIcons.More, stringResource(R.string.pins_more_actions), tint = scheme.onSurfaceVariant)
            }
            PinMenu(menu, { menu = false }, pin, linked, desk, openItem)
        }
        IconButton(onClick = dismiss, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Close, stringResource(R.string.pins_close), tint = scheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        }
    }
}

/** What else one can do with a PIN, from its sheet or a long press on its tile. None of it shows the PIN; a locked one asks for the code. */
@Composable
internal fun PinMenu(expanded: Boolean, onDismiss: () -> Unit, pin: PinItem, linked: VaultEntry?, desk: PinDesk, openItem: (String, EntryType) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text(stringResource(R.string.pins_edit)) }, onClick = { onDismiss(); desk.edit(pin) },
            leadingIcon = { Icon(NuvoriIcons.Edit, null, Modifier.size(18.dp)) })
        if (linked != null) DropdownMenuItem(
            text = { Text(stringResource(if (linked.type == EntryType.CARD) R.string.pins_open_card else R.string.pins_open_login)) },
            onClick = { onDismiss(); desk.close(); openItem(linked.id, linked.type) },
            leadingIcon = { Icon(linked.type.icon, null, Modifier.size(18.dp)) })
        LockMenuItem(pin, desk.viewModel, onDismiss)
        HorizontalDivider(color = scheme.hairline)
        DropdownMenuItem(text = { Text(stringResource(R.string.pins_delete), color = scheme.error) },
            onClick = { onDismiss(); desk.delete(pin) },
            leadingIcon = { Icon(NuvoriIcons.Delete, null, Modifier.size(18.dp), tint = scheme.error) })
    }
}

/** One line under the PIN: the countdown, why it is hidden, or what was copied. Said once, never with the digits. */
@Composable
private fun PinStatus(desk: PinDesk, millisLeft: Long) {
    val shown = desk.step == PinStep.SHOWN
    val note = desk.note
    val seconds = (millisLeft + 999) / 1000
    val text = when {
        note != null -> stringResource(note)
        shown -> quantityText(R.plurals.pins_hides_in, seconds.toInt(), seconds.toInt())
        desk.step == PinStep.ASKING -> stringResource(if (desk.asksToCopy) R.string.pins_asking_copy else R.string.pins_asking)
        else -> stringResource(R.string.pins_hidden)
    }
    val spoken = if (shown && note == null) stringResource(R.string.pins_shown_spoken) else text
    Row(Modifier.fillMaxWidth().heightIn(min = 32.dp).clearAndSetSemantics { contentDescription = spoken; liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        if (shown) CountdownRing((millisLeft / PinRules.SHOWN_MILLIS.toFloat()).coerceIn(0f, 1f), seconds, MaterialTheme.colorScheme.primary)
        else if (desk.step == PinStep.ASKING) Icon(CardWalletFingerprint, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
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
 * once the check passed. As it turns, the card grows and moves to the middle of the space that both take, so the PIN reads
 * well and the sheet keeps its height. The back is plain on purpose: it isn't the side with the security code.
 */
@Composable
private fun CardPin(card: VaultEntry, value: ShownPin?, shows: Int, reduceMotion: Boolean) {
    val face = remember(card) { card.faceInfo() }
    val turn by animateFloatAsState(if (value != null) 180f else 0f,
        if (reduceMotion) snap() else tween(CARD_TURN_MS, easing = FastOutSlowInEasing), label = "pin card turn")
    val turned = turn / 180f
    val front = stringResource(R.string.pins_for_card, card.title)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val small = minOf(CARD_FRONT_WIDTH, maxWidth)
        val width = lerp(small, minOf(CARD_BACK_WIDTH, maxWidth), turned)
        Box(Modifier.fillMaxWidth().height(small / WALLET_CARD_RATIO + CARD_SLOTS_GAP + HIDDEN_SLOTS_HEIGHT)) {
            Box(Modifier.align(BiasAlignment(0f, turned - 1f)).width(width).graphicsLayer { rotationY = turn; cameraDistance = 12f * density }) {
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
            // Back again once the card has turned far enough to make room for them.
            if (value == null) PinSlots(hiddenPinSlots, stringResource(R.string.pins_hidden_spoken),
                Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = (1f - 2f * turned).coerceIn(0f, 1f) })
        }
    }
}

/**
 * A bottom sheet in a window of its own that no screenshot, recording or cast shows. A tap outside, a drag down, Back and
 * Close all close it: [conceal] runs at once, then the sheet slides away and [close] ends it. On a wide screen it stays a
 * sheet, no wider than a phone's. [content] gets what closes it.
 */
@Composable
internal fun PinSheetWindow(conceal: () -> Unit, close: () -> Unit, viewModel: VaultViewModel, reduceMotion: Boolean,
    content: @Composable (dismiss: () -> Unit) -> Unit) {
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    val dismiss: () -> Unit = {
        conceal()
        if (reduceMotion) close() else { visible.targetState = false }
    }
    LaunchedEffect(visible.isIdle, visible.currentState) { if (visible.isIdle && !visible.currentState) close() }
    // Read outside the dialog window: inside it the insets can read as zero (as in PasswordImportReviewPage).
    val insets: PaddingValues = WindowInsets.safeDrawing.asPaddingValues()
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = SecureFlagPolicy.SecureOn)) {
        // Android 14+: only services that are declared accessibility tools (TalkBack) can read this window.
        val view = LocalView.current
        DisposableEffect(view) {
            if (Build.VERSION.SDK_INT >= 34) view.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
            onDispose { }
        }
        var dragged by remember { mutableFloatStateOf(0f) }
        val closeAfter = with(LocalDensity.current) { 96.dp.toPx() }
        Box(Modifier.fillMaxSize().countsAsUse(viewModel).pointerInput(Unit) { detectTapGestures { dismiss() } }
            .padding(top = insets.calculateTopPadding() + 8.dp), contentAlignment = Alignment.BottomCenter) {
            AnimatedVisibility(visible,
                enter = if (reduceMotion) fadeIn(snap()) else fadeIn(tween(NuvoriMotion.SCREEN_MS)) +
                    slideInVertically(tween(NuvoriMotion.SCREEN_MS + 40, easing = NuvoriMotion.EaseOut)) { it / 2 },
                exit = fadeOut(tween(CLOSE_MS)) + slideOutVertically(tween(CLOSE_MS, easing = FastOutLinearInEasing)) { it / 2 }) {
                Surface(Modifier.widthIn(max = 520.dp).fillMaxWidth().offset { IntOffset(0, dragged.roundToInt()) }
                    // A tap on the sheet itself doesn't close it.
                    .pointerInput(Unit) { detectTapGestures { } }, shape = NuvoriShapes.Sheet,
                    color = MaterialTheme.colorScheme.surfaceContainerLow, contentColor = MaterialTheme.colorScheme.onSurface) {
                    Column(Modifier.fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth().draggable(rememberDraggableState { delta -> dragged = (dragged + delta).coerceAtLeast(0f) },
                            Orientation.Vertical, onDragStopped = { velocity ->
                                if (dragged > closeAfter || velocity > 1_500f) dismiss() else dragged = 0f
                            }).heightIn(min = 28.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(width = 32.dp, height = 4.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .4f)))
                        }
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                            .padding(bottom = insets.calculateBottomPadding())) { content(dismiss) }
                    }
                }
            }
        }
    }
}
