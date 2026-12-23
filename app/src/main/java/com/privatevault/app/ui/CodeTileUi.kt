package com.privatevault.app

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.CodeWindow
import com.privatevault.app.security.ItemUsageStore
import com.privatevault.app.security.Totp
import kotlinx.coroutines.delay

/**
 * A code in the Codes list, as on Nuvori for Windows: a tap copies the code (marked sensitive and cleared from the
 * clipboard like every copied secret, through [copy]), with a haptic tick, and counts one use on this phone for
 * the Most used order. In its last [CodeWindow.NEXT_CODE_SECONDS] seconds the tile shows the next code too.
 * [open] opens the item: the chevron, a long press, and TalkBack's actions all offer it. Without [open] the tile
 * only copies. A group's page gives the long press a menu instead ([onLongClick], [onLongClickLabel]).
 */
@Composable
internal fun CodeTile(entry: VaultEntry, copy: (String, String) -> Unit, open: (() -> Unit)?, modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = open, onLongClickLabel: String? = null) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var nowMs by remember { mutableStateOf<Long?>(null) }
    // Codes are worked out only while the screen is in front, and the tile ticks four times a second for the ring.
    LaunchedEffect(lifecycle, entry.id) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try { while (true) { nowMs = System.currentTimeMillis(); delay(250) } } finally { nowMs = null }
        }
    }
    val period = entry.totpPeriod.coerceAtLeast(1)
    val step = nowMs?.let { CodeWindow.step(it, period) }
    val code = remember(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, period, step) {
        step?.let { runCatching { Totp.code(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, period, CodeWindow.stepStartSeconds(it, period)) }.getOrNull() }
    }
    val remainingMs = nowMs?.let { CodeWindow.remainingMs(it, period) }
    val seconds = remainingMs?.let(CodeWindow::secondsLeft)
    val showNext = code != null && seconds != null && CodeWindow.showsNext(seconds)
    val next = remember(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, period, step, showNext) {
        if (!showNext || step == null) null
        else runCatching { Totp.code(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, period, CodeWindow.stepStartSeconds(step + 1, period)) }.getOrNull()
    }
    val clipLabel = stringResource(R.string.codes_tile_clip_label)
    // Worked out again on tap, so a code at a step boundary isn't copied stale.
    val copyCurrent: () -> Unit = {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            runCatching { Totp.code(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, period) }.onSuccess { value ->
                copy(clipLabel, value)
                view.performHapticFeedback(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
                    else HapticFeedbackConstants.VIRTUAL_KEY)
                ItemUsageStore.record(context, entry.id)
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val accent = when {
        seconds == null -> scheme.primary
        seconds <= 2 -> statusColors(StatusKind.ERROR).accent
        seconds <= CodeWindow.NEXT_CODE_SECONDS -> statusColors(StatusKind.WARNING).accent
        else -> scheme.primary
    }
    val openLabel = stringResource(R.string.codes_tile_open, entry.title.ifBlank { stringResource(R.string.codes_tile_untitled) })
    Surface(modifier.fillMaxWidth().clip(NuvoriShapes.Card)
        .tappable(onClickLabel = stringResource(R.string.codes_tile_copy_action), pressedScale = .985f,
            onLongClick = onLongClick, onLongClickLabel = if (onLongClick != null) onLongClickLabel ?: openLabel else null, onClick = copyCurrent),
        shape = NuvoriShapes.Card, color = scheme.raised, border = BorderStroke(1.dp, scheme.hairline)) {
        Row(Modifier.padding(start = 14.dp, end = if (open != null) 2.dp else 10.dp, top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            CodeAvatar(entry, size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(entry.title.ifBlank { stringResource(R.string.codes_tile_untitled) }, Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (entry.favorite) FavoriteMark()
                }
                if (entry.primaryValue.isNotBlank()) Text(entry.primaryValue, style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(code?.let(::formatTotp) ?: "••• •••", fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace, letterSpacing = 1.sp, maxLines = 1,
                        color = if (seconds != null && seconds <= CodeWindow.NEXT_CODE_SECONDS) accent else scheme.onSurface)
                    // A quiet hint that the tile copies; the tile itself is the button.
                    if (code != null) Icon(NuvoriIcons.Copy, contentDescription = null, tint = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp).size(16.dp))
                }
                // The line is always there, empty outside the last seconds, so tiles don't change height as codes roll.
                Text(next?.let { stringResource(R.string.codes_tile_next, formatTotp(it)) }.orEmpty(),
                    style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace,
                    color = scheme.onSurfaceVariant, maxLines = 1)
                if (step != null && code == null)
                    Text(stringResource(R.string.check_this_authenticator_s_setup_key_and), color = scheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (remainingMs != null && seconds != null && code != null)
                CountdownRing(remainingMs.toFloat() / (period * 1000L), seconds, accent, Modifier.padding(horizontal = 4.dp))
            if (open != null) IconButton(onClick = open, modifier = Modifier.size(48.dp)) {
                Icon(NuvoriIcons.ChevronRight, contentDescription = openLabel, tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp))
            }
        }
    }
}
