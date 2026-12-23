package com.privatevault.app

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.privatevault.app.lock.LockPad
import kotlinx.coroutines.delay
import java.security.SecureRandom

/*
 * The lock code's keypad. Its digits stand in new places each time it opens and after each wrong code, and stay where they
 * are while one types. A key looks the same pressed or not, and every key buzzes alike: only the slots show that a digit
 * went in.
 */

/** The digits typed so far, wiped as they are taken. Not a data class, never printed. */
@Stable
internal class LockTyped(val size: Int) {
    private val digits = CharArray(size)
    var count by mutableIntStateOf(0); private set

    /** True when that was the last digit. */
    fun add(digit: Char): Boolean {
        if (digit !in '0'..'9' || count >= size) return false
        digits[count] = digit
        count++
        return count == size
    }

    fun erase() {
        if (count == 0) return
        count--
        digits[count] = '\u0000'
    }

    /** The code, which the caller wipes. Nothing of it stays here. */
    fun take(): CharArray = digits.copyOf().also { clear() }

    fun clear() {
        digits.fill('\u0000')
        count = 0
    }
}

private val lockRandom = SecureRandom()

/** Where the digits stand for one opening of the keypad. */
internal fun newLockOrder(scramble: Boolean): List<Int> = LockPad.order(scramble) { lockRandom.nextInt(256) }

/** The key at the lower left: the way out of the code. */
internal class LockPadWay(val label: String, val spoken: String, val go: () -> Unit)

/**
 * The mark, what is asked, the slots and the keys. [bad] takes the place of [line] in red. [filled] of [size] slots are
 * full. [misses] counts the wrong codes, so the slots shake once for each.
 */
@Composable
internal fun LockPadBody(title: String, line: String, bad: String?, filled: Int, size: Int, order: List<Int>, misses: Int,
    enabled: Boolean, reduceMotion: Boolean, way: LockPadWay?, press: (Char) -> Unit, erase: () -> Unit, hint: String? = null) {
    val scheme = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    // A hardware keyboard's digits work too. The window needs a moment before it takes the keys.
    LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(misses) {
        if (misses == 0 || reduceMotion) return@LaunchedEffect
        listOf(9f, -7f, 5f, -3f, 0f).forEach { shake.animateTo(it, tween(45)) }
    }
    Column(Modifier.fillMaxWidth().focusRequester(focus).focusable().onKeyEvent { event ->
        val digit = event.utf16CodePoint
        when {
            event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed -> false
            event.key == Key.Backspace -> { if (enabled) erase(); true }
            digit in '0'.code..'9'.code -> { if (enabled) press(digit.toChar()); true }
            else -> false
        }
    }.padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LockHeading(title, bad ?: line, bad != null)
        val spoken = stringResource(R.string.lock_digits_entered, filled, size)
        PinSlots(List(size) { if (it < filled) PinSlot.Hidden else PinSlot.Empty }, spoken,
            Modifier.widthIn(max = 320.dp).graphicsLayer { translationX = shake.value.dp.toPx() }.semantics { liveRegion = LiveRegionMode.Polite },
            maxSlot = if (size > 4) 42.dp else 48.dp, current = if (enabled) filled else -1)
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        // New places fade in together, so nothing shows which digit went where.
        val dealt = remember(order) { Animatable(if (reduceMotion) 1f else 0f) }
        LaunchedEffect(order) { dealt.animateTo(1f, tween(if (reduceMotion) 0 else 180)) }
        Column(Modifier.widthIn(max = 340.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            order.take(9).chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { digit -> DigitKey(digit, enabled, { dealt.value }, Modifier.weight(1f), press) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (way == null) Box(Modifier.weight(1f))
                else LockKey(true, way.spoken, Modifier.weight(1f), quiet = true, onPress = way.go) {
                    Text(way.label, Modifier.clearAndSetSemantics { }, color = scheme.primary, style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                DigitKey(order[9], enabled, { dealt.value }, Modifier.weight(1f), press)
                LockKey(enabled, stringResource(R.string.lock_delete_last), Modifier.weight(1f), quiet = true, onPress = erase) {
                    Icon(PinGlyphs.Backspace, null, Modifier.size(24.dp), tint = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun DigitKey(digit: Int, enabled: Boolean, shown: () -> Float, modifier: Modifier, press: (Char) -> Unit) =
    LockKey(enabled, digit.toString(), modifier, onPress = { press('0' + digit) }) {
        Text(digit.toString(), Modifier.clearAndSetSemantics { }.graphicsLayer { alpha = shown() }, color = MaterialTheme.colorScheme.onSurface,
            fontSize = 24.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }

/** One key. It never changes when pressed, so nobody watching sees which one it was. [quiet] keys are flat, and grow with a large font. */
@Composable
private fun LockKey(enabled: Boolean, spoken: String, modifier: Modifier, height: Dp = 56.dp, quiet: Boolean = false,
    onPress: () -> Unit, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val light = scheme.isLight
    val view = LocalView.current
    val face = if (light) Color.White else scheme.surfaceContainerHighest
    val edge = lerp(scheme.surfaceContainerHighest, Color.Black, if (light) .16f else .6f)
    val hairline = scheme.hairline
    val lift = 2.dp
    Box(modifier.heightIn(min = height, max = if (quiet) Dp.Unspecified else height).drawBehind {
        if (quiet) return@drawBehind
        val corner = CornerRadius(8.dp.toPx())
        val cap = size.copy(height = size.height - lift.toPx())
        drawRoundRect(edge, Offset(0f, lift.toPx()), cap, corner)
        drawRoundRect(face, Offset.Zero, cap, corner)
        drawRoundRect(hairline, Offset.Zero, cap, corner, Stroke(1.dp.toPx()))
    }.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, role = Role.Button) {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        onPress()
    }.semantics { contentDescription = spoken }.padding(bottom = if (quiet) 0.dp else lift), contentAlignment = Alignment.Center) { content() }
}

/** The lock's mark, what is asked for, and one line under it. */
@Composable
internal fun LockHeading(title: String, line: String, bad: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LockBadge(PinGlyphs.Padlock)
        Text(title, Modifier.padding(top = 6.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(line, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium,
            color = if (bad) scheme.error else scheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun LockBadge(icon: ImageVector) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(48.dp).background(scheme.primaryContainer, NuvoriShapes.Card), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(24.dp), tint = scheme.onPrimaryContainer)
    }
}

/** A lock sheet's Close. */
@Composable
internal fun LockSheetClose(dismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(end = 8.dp), horizontalArrangement = Arrangement.End) {
        IconButton(onClick = dismiss, modifier = Modifier.size(48.dp)) {
            Icon(NuvoriIcons.Close, stringResource(R.string.lock_close), Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
