package com.privatevault.app

import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.TextButton
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.pins.PinProblem
import com.privatevault.app.pins.PinRules
import com.privatevault.app.search.ListOrder
import com.privatevault.app.search.ListSort
import com.privatevault.app.search.OrderKeys
import com.privatevault.app.search.WordSearch
import kotlinx.coroutines.delay

/*
 * Adding and changing a PIN. The digits are typed on Nuvori's own keypad, so they don't pass through the keyboard app;
 * letters can use it, as a password. What is typed lives in memory only, while this page is open: not in the editors'
 * drafts, not in the saved state. A saved PIN is never loaded here.
 */

/** What the keys go to: the name, the PIN from Nuvori's keypad, or the PIN from the phone's keyboard. */
private enum class PinInput { NAME, KEYPAD, LETTERS }

/** Typing past the limit still shows, so "At most 16" makes sense, but not endlessly. */
private const val TYPED_MAX = 2 * PinRules.PIN_MAX

/** How long the character just typed shows before it turns into a dot. */
private const val PEEK_MS = 700L

@Composable
internal fun PinEditor(editing: PinEditing, entries: List<EntryWithDetails>, viewModel: VaultViewModel, desk: PinDesk) {
    val adding = editing.id == null
    var name by remember(editing) { mutableStateOf(editing.name) }
    // The name this page wrote itself: another link may replace it, a name someone typed stays.
    var ownName by remember(editing) { mutableStateOf(if (adding) editing.name else "") }
    var typed by remember(editing) { mutableStateOf("") }
    var linkedId by remember(editing) { mutableStateOf(editing.linkedId) }
    var input by remember(editing) { mutableStateOf(if (adding && editing.name.isBlank()) PinInput.NAME else PinInput.KEYPAD) }
    var showTyped by remember(editing) { mutableStateOf(false) }
    // The place of the character just typed, while it shows; [presses] restarts its time.
    var peek by remember(editing) { mutableIntStateOf(-1) }
    var presses by remember(editing) { mutableIntStateOf(0) }
    var picking by remember(editing) { mutableStateOf(false) }
    var discarding by remember(editing) { mutableStateOf(false) }
    var saving by remember(editing) { mutableStateOf(false) }

    // A locked PIN's editor waits for the code again once the app was left. What was typed stays in memory.
    val pins by viewModel.pins.collectAsStateWithLifecycle()
    val open = editing.id == null || viewModel.locks.isOpen(editing.id)
    val shut = !open && viewModel.pinNeedsCode(pins.firstOrNull { it.id == editing.id })

    val nameFocus = remember { FocusRequester() }
    val pinFocus = remember { FocusRequester() }
    val lettersFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    // The phone's own "Show passwords" setting also decides here whether a typed character shows for a moment.
    val peeks = remember { runCatching { Settings.System.getInt(context.contentResolver, Settings.System.TEXT_SHOW_PASSWORD, 1) }.getOrDefault(1) != 0 }

    val changed = name != editing.name || typed.isNotEmpty() || linkedId != editing.linkedId
    val pinFits = if (typed.isEmpty()) !adding else PinRules.problem(typed) == null
    // A longer name from another device may stay as it is.
    val nameFits = PinRules.nameFits(name) || (!adding && name == editing.name)
    val canSave = nameFits && pinFits && !saving

    val type: (String) -> Unit = { next ->
        val clean = PinRules.cleaned(next).take(TYPED_MAX)
        peek = if (peeks && clean.length == typed.length + 1 && clean.startsWith(typed)) clean.length - 1 else -1
        typed = clean
        presses++
        if (clean.isEmpty()) showTyped = false
    }
    val press: (Char) -> Unit = { type(typed + it); if (input == PinInput.NAME) input = PinInput.KEYPAD }
    val erase = { if (typed.isNotEmpty()) type(typed.dropLast(1)); if (input == PinInput.NAME) input = PinInput.KEYPAD }
    val close = { if (changed) { keyboard?.hide(); discarding = true } else { keyboard?.hide(); desk.editing = null } }
    val save = {
        if (canSave) {
            keyboard?.hide()
            if (!changed) desk.editing = null
            else {
                saving = true
                viewModel.savePin(editing.id, name, linkedId, typed.takeIf { it.isNotEmpty() }) {
                    if (desk.editing === editing) desk.editing = null
                    if (adding) desk.offerFingerprint()
                }.invokeOnCompletion { saving = false }
            }
        }
    }

    LaunchedEffect(presses) { if (peek >= 0) { delay(PEEK_MS); peek = -1 } }
    // Nothing typed stays readable once the app leaves the screen, and nothing stays at all once this page is gone.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, editing) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) { showTyped = false; peek = -1 }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); typed = "" }
    }

    // Android 14+: what is typed here reaches only services that are declared accessibility tools (TalkBack), as in the sheet.
    val page = LocalView.current
    DisposableEffect(page) {
        if (Build.VERSION.SDK_INT >= 34) page.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
        onDispose { if (Build.VERSION.SDK_INT >= 34) page.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_AUTO) }
    }

    // Side by side where the screen is wide but not tall (a phone on its side). From the screen's own size, so that the
    // keyboard opening never moves the fields.
    val screen = LocalConfiguration.current
    val sideBySide = screen.screenWidthDp >= 560 && screen.screenHeightDp < 520
    LaunchedEffect(input, picking, sideBySide, editing, shut) {
        if (picking || shut) return@LaunchedEffect
        runCatching {
            when (input) {
                PinInput.NAME -> { nameFocus.requestFocus(); keyboard?.show() }
                PinInput.KEYPAD -> { pinFocus.requestFocus(); keyboard?.hide() }
                PinInput.LETTERS -> { lettersFocus.requestFocus(); keyboard?.show() }
            }
        }
    }
    // Nuvori's keypad stands where the phone's keyboard isn't. In the other modes it waits a moment, for that one to open.
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var keyboardGone by remember(editing) { mutableStateOf(false) }
    LaunchedEffect(input, keyboardOpen) {
        keyboardGone = false
        if (!keyboardOpen) { delay(600); keyboardGone = true }
    }
    val keypad = !keyboardOpen && (input == PinInput.KEYPAD || keyboardGone)

    val title = stringResource(if (adding) R.string.pins_add else R.string.pins_edit)
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    val reduceMotion = rememberReduceMotion()
    val slide = slideDistancePx()

    val fields: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedTextField(name, { name = PinRules.clipName(it) }, Modifier.fillMaxWidth().focusRequester(nameFocus)
                .onFocusChanged { if (it.isFocused) input = PinInput.NAME },
                label = { Text(stringResource(R.string.pins_name)) }, placeholder = { Text(stringResource(R.string.pins_name_placeholder)) },
                singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { input = PinInput.KEYPAD }))
            PinEntry(typed, showTyped, peek, input, pinFocus, lettersFocus, editing.id != null, onType = type,
                onFocus = { if (input == PinInput.NAME) input = PinInput.KEYPAD else if (input == PinInput.LETTERS) keyboard?.show() },
                onDone = save, onShow = { showTyped = it; peek = -1 }, onKeypad = { input = PinInput.KEYPAD })
            PinLinkRow(linkedItem(linkedId, entries), onPick = { keyboard?.hide(); picking = true }, onUnlink = { linkedId = "" })
        }
    }

    AnimatedVisibility(visible, enter = NuvoriMotion.enter(true, slide, reduceMotion), exit = NuvoriMotion.exit(false, slide, reduceMotion)) {
        BackHandler(enabled = !picking, onBack = close)
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (shut) Box(Modifier.fillMaxSize().safeDrawingPadding()) { ShutEditor(viewModel, editing.id, close) }
            else Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().semantics { paneTitle = title }
                .onKeyEvent { event -> pinKey(event, press, erase, save) }) {
                EditorTopBar(title, stringResource(R.string.pins_save), canSave, save, close)
                if (sideBySide) Row(Modifier.fillMaxWidth().weight(1f)) {
                    Box(Modifier.weight(1f).fillMaxHeight()) { fields() }
                    if (keypad) BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        val key = ((maxHeight - 40.dp) / 4).coerceIn(48.dp, 64.dp)
                        PinKeypad(key, press, erase, { input = PinInput.LETTERS },
                            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp))
                    }
                } else Column(Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth().align(Alignment.CenterHorizontally),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().weight(1f)) { fields() }
                    if (keypad) PinKeypad(if (screen.screenHeightDp < 720) 52.dp else 64.dp, press, erase, { input = PinInput.LETTERS },
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp))
                }
            }
        }
    }

    if (picking && !shut) PinLinkPicker(entries, linkedItem(linkedId, entries)?.id, onClose = { picking = false; input = PinInput.KEYPAD }) { item ->
        linkedId = item?.id.orEmpty()
        if (item != null && (name.isBlank() || name == ownName)) {
            ownName = PinRules.nameFor(item.title)
            name = ownName
        }
        input = if (name.isBlank()) PinInput.NAME else PinInput.KEYPAD
        picking = false
    }

    if (discarding) AlertDialog(modifier = pinDialogModifier.countsAsUse(viewModel), properties = pinDialogProperties,
        onDismissRequest = { discarding = false },
        title = { Text(stringResource(R.string.pins_discard_title)) },
        text = { Text(stringResource(R.string.pins_discard_text)) },
        confirmButton = { DangerConfirmButton(stringResource(R.string.discard), onClick = { discarding = false; desk.editing = null }) },
        dismissButton = { TextButton(onClick = { discarding = false }) { Text(stringResource(R.string.keep_editing)) } })
}

/** A hardware keyboard types the PIN too, wherever no text field takes the key first. */
private fun pinKey(event: KeyEvent, press: (Char) -> Unit, erase: () -> Unit, save: () -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return false
    if (event.key == Key.Backspace) { erase(); return true }
    if (event.key == Key.Enter || event.key == Key.NumPadEnter) { save(); return true }
    val code = event.utf16CodePoint
    val char = if (code in 0x21..0x7E) code.toChar() else return false
    if (PinRules.problem(char.toString()) == PinProblem.CHARACTER || char == '-') return false
    press(char)
    return true
}

/** The slots as the field: tap them to type. Under them, what is wrong with it, or how to see what was typed. */
@Composable
private fun PinEntry(typed: String, showTyped: Boolean, peek: Int, input: PinInput, pinFocus: FocusRequester, lettersFocus: FocusRequester,
    saved: Boolean, onType: (String) -> Unit, onFocus: () -> Unit, onDone: () -> Unit, onShow: (Boolean) -> Unit, onKeypad: () -> Unit) {
    val characters = PinRules.characters(typed)
    val slots = List(maxOf(PinRules.MASKED_SLOTS, characters.size)) { index ->
        when {
            index >= characters.size -> PinSlot.Empty
            showTyped || index == peek -> PinSlot.Shown(characters[index])
            else -> PinSlot.Hidden
        }
    }
    val typeLabel = stringResource(R.string.pins_type_label)
    val spoken = when {
        characters.isEmpty() -> typeLabel
        showTyped -> PinRules.spoken(typed)
        else -> quantityText(R.plurals.pins_typed_spoken, characters.size, characters.size)
    }
    val problem = if (typed.isEmpty()) null else PinRules.problem(typed)
    val tapped by rememberUpdatedState(onFocus)
    val reduceMotion = rememberReduceMotion()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().focusRequester(pinFocus).focusable()
            .pointerInput(Unit) { detectTapGestures { tapped() } }
            .semantics(mergeDescendants = true) {
                onClick(typeLabel) { onFocus(); true }
                // How many are typed, never which ones.
                if (!showTyped) liveRegion = LiveRegionMode.Polite
            }, contentAlignment = Alignment.Center) {
            PinSlots(slots, spoken, Modifier.padding(vertical = 8.dp), current = if (input == PinInput.NAME) -1 else characters.size)
            // The phone's keyboard, for letters, as a password field: no suggestions, and nothing for it to learn. Its own
            // text isn't drawn; the slots are.
            if (input == PinInput.LETTERS) BasicTextField(TextFieldValue(typed, TextRange(typed.length)), { onType(it.text) },
                Modifier.matchParentSize().focusRequester(lettersFocus), singleLine = true,
                textStyle = TextStyle(color = Color.Transparent, fontSize = 16.sp), cursorBrush = SolidColor(Color.Transparent),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(autoCorrect = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone() }))
        }
        val hint = stringResource(when (problem) {
            PinProblem.CHARACTER -> R.string.pins_problem_character
            PinProblem.LONG -> R.string.pins_problem_long
            PinProblem.SHORT -> R.string.pins_problem_short
            PinProblem.EMPTY, null -> if (saved && typed.isEmpty()) R.string.pins_saved_hint else R.string.pins_type_hint
        })
        val wrong = problem == PinProblem.CHARACTER || problem == PinProblem.LONG
        Text(hint, Modifier.semantics { if (wrong) liveRegion = LiveRegionMode.Polite }, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall, color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        // Its height is always there, so typing doesn't move what is below.
        Row(Modifier.heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnimatedVisibility(typed.isNotEmpty(), enter = if (reduceMotion) EnterTransition.None else fadeIn(tween(120)), exit = ExitTransition.None) {
                TextButton(onClick = { onShow(!showTyped) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(if (showTyped) NuvoriIcons.EyeOff else NuvoriIcons.Eye, null, Modifier.size(18.dp))
                    Text(stringResource(if (showTyped) R.string.pins_hide_digits else R.string.pins_show_digits), Modifier.padding(start = 8.dp))
                }
            }
            if (input == PinInput.LETTERS) TextButton(onClick = onKeypad, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(PinGlyphs.Keypad, null, Modifier.size(18.dp))
                Text(stringResource(R.string.pins_number_pad), Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** What the PIN is linked to, or the way to link it. */
@Composable
private fun PinLinkRow(linked: VaultEntry?, onPick: () -> Unit, onUnlink: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(NuvoriShapes.Card).groupedSegment(0, 1, scheme.raised, scheme.hairline),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(role = Role.Button, onClick = onPick).heightIn(min = 60.dp)
            .padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (linked != null) {
                EntryLeading(linked)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.pins_linked_to), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    Text(linked.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    Icon(PinGlyphs.Link, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                }
                Text(stringResource(R.string.pins_link), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Icon(NuvoriIcons.ChevronRight, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
            }
        }
        if (linked != null) IconButton(onClick = onUnlink, modifier = Modifier.padding(end = 4.dp).size(48.dp)) {
            Icon(NuvoriIcons.Close, stringResource(R.string.pins_unlink), Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
        }
    }
}

/** Nuvori's own number pad: keycaps like the slots they fill. */
@Composable
private fun PinKeypad(keyHeight: Dp, press: (Char) -> Unit, erase: () -> Unit, letters: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("123", "456", "789").forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { digit -> PinPadKey(keyHeight, Modifier.weight(1f), text = digit.toString()) { press(digit) } }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PinPadKey(keyHeight, Modifier.weight(1f), text = stringResource(R.string.pins_letters),
                label = stringResource(R.string.pins_letters_spoken), quiet = true, onPress = letters)
            PinPadKey(keyHeight, Modifier.weight(1f), text = "0") { press('0') }
            PinPadKey(keyHeight, Modifier.weight(1f), icon = PinGlyphs.Backspace,
                label = stringResource(R.string.pins_delete_last), quiet = true, onPress = erase)
        }
    }
}

/** One key. It goes down on its own edge when pressed; [quiet] keys (letters, delete) are flat. */
@Composable
private fun PinPadKey(height: Dp, modifier: Modifier, text: String = "", icon: ImageVector? = null, label: String? = null,
    quiet: Boolean = false, onPress: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val light = scheme.isLight
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val face = if (light) Color.White else scheme.surfaceContainerHighest
    val edge = lerp(scheme.surfaceContainerHighest, Color.Black, if (light) .16f else .6f)
    val hairline = scheme.hairline
    val travel = 2.dp
    Box(modifier.height(height).drawBehind {
        if (quiet) return@drawBehind
        val corner = CornerRadius(8.dp.toPx())
        val lift = travel.toPx()
        val cap = size.copy(height = size.height - lift)
        val top = Offset(0f, if (pressed) lift else 0f)
        if (!pressed) drawRoundRect(edge, Offset(0f, lift), cap, corner)
        drawRoundRect(face, top, cap, corner)
        drawRoundRect(hairline, top, cap, corner, Stroke(1.dp.toPx()))
    }.clip(NuvoriShapes.Control).clickable(interactionSource = interaction, indication = LocalIndication.current, role = Role.Button) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        onPress()
    }.then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier), contentAlignment = Alignment.Center) {
        val moved = Modifier.offset(y = if (pressed && !quiet) travel else 0.dp).padding(bottom = if (quiet) 0.dp else travel)
        if (icon != null) Icon(icon, null, moved.size(24.dp), tint = scheme.onSurfaceVariant)
        // A key's name is its label when it has one.
        else Text(text, if (label != null) moved.clearAndSetSemantics { } else moved, color = if (quiet) scheme.onSurfaceVariant else scheme.onSurface,
            fontSize = if (quiet) 17.sp else 24.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

/** The app's searchable single-choice list of cards and logins, with "Not linked" on top. */
@Composable
private fun PinLinkPicker(entries: List<EntryWithDetails>, selectedId: String?, onClose: () -> Unit, onPick: (VaultEntry?) -> Unit) {
    var query by remember { mutableStateOf("") }
    val all = remember(entries) {
        ListOrder.sorted(entries.filter { it.entry.type.name in PinRules.LINK_TYPES }, ListSort.NAME) {
            OrderKeys(it.entry.title, it.entry.updatedAt, it.entry.favorite)
        }.map { it to entrySubtitle(it) }
    }
    val shown = remember(all, query) {
        val words = WordSearch.tokenize(query)
        if (words.isEmpty()) all else all.filter { (item, subtitle) ->
            val text = WordSearch.fold(item.entry.title + " " + subtitle)
            words.all { it in text }
        }
    }
    val cards = shown.filter { it.first.entry.type == EntryType.CARD }
    val logins = shown.filter { it.first.entry.type == EntryType.PASSWORD }
    val title = stringResource(R.string.pins_link)
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().semantics { paneTitle = title },
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                BackIcon(onClose)
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(Modifier.weight(1f).widthIn(max = 640.dp).fillMaxWidth()) {
                OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    singleLine = true, label = { Text(stringResource(R.string.pins_link_search)) },
                    leadingIcon = { Icon(NuvoriIcons.Search, null) },
                    keyboardOptions = KeyboardOptions(autoCorrect = false, imeAction = ImeAction.Search))
                LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                    if (query.isBlank()) item(key = "none") {
                        PinLinkChoice(0, 1, stringResource(R.string.pins_not_linked), stringResource(R.string.pins_not_linked_hint),
                            selectedId == null, { onPick(null) }) {
                            Icon(NuvoriIcons.Close, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    else if (shown.isEmpty()) item(key = "empty") {
                        Text(stringResource(R.string.pins_link_none), Modifier.fillMaxWidth().padding(vertical = 24.dp), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    linkGroup("cards", R.string.pins_group_cards, cards, selectedId, onPick)
                    linkGroup("logins", R.string.pins_link_logins, logins, selectedId, onPick)
                }
            }
        }
    }
}

private fun LazyListScope.linkGroup(key: String, title: Int, items: List<Pair<EntryWithDetails, String>>, selectedId: String?,
    onPick: (VaultEntry?) -> Unit) {
    if (items.isEmpty()) return
    item(key = "$key-head") {
        Text(stringResource(title), Modifier.padding(top = 20.dp, bottom = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    itemsIndexed(items, key = { _, (item, _) -> item.entry.id }) { index, (item, subtitle) ->
        PinLinkChoice(index, items.size, item.entry.title, subtitle, item.entry.id == selectedId, { onPick(item.entry) }) {
            EntryLeading(item.entry)
        }
    }
}

@Composable
private fun PinLinkChoice(index: Int, count: Int, title: String, subtitle: String, selected: Boolean, onPick: () -> Unit,
    leading: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(segmentShape(index, count)).groupedSegment(index, count, scheme.raised, scheme.hairline)
        .selectable(selected, role = Role.RadioButton, onClick = onPick).heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { leading() }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(NuvoriIcons.Check, null, Modifier.size(20.dp), tint = scheme.primary)
    }
}
