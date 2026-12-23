package com.privatevault.app

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.CodeWindow
import com.privatevault.app.security.ItemUsageStore
import com.privatevault.app.security.Totp
import kotlinx.coroutines.delay

/*
 * One-tap copy in search results (FIND-2): a login copies its password, a card its number, a question its answer
 * and a code its code, through the same copy helper as every list (marked sensitive and cleared later). A code's
 * result shows the live code with its ring, as the Codes list does; nothing else is ever shown in a row. A card's
 * security code is never offered here: it keeps its fingerprint check on the card itself.
 */

/** The value a search result copies in one tap. */
internal enum class SearchCopy { PASSWORD, CARD_NUMBER, ANSWER, CODE }

/** What [entry]'s result copies, or null when it has nothing to copy (an empty field, a note, a profile). */
internal fun searchCopyFor(entry: VaultEntry): SearchCopy? = when (entry.type) {
    EntryType.PASSWORD -> SearchCopy.PASSWORD.takeIf { entry.secondaryValue.isNotEmpty() }
    EntryType.CARD -> SearchCopy.CARD_NUMBER.takeIf { entry.primaryValue.isNotBlank() }
    EntryType.QUESTION -> SearchCopy.ANSWER.takeIf { entry.secondaryValue.isNotEmpty() }
    EntryType.AUTHENTICATOR -> SearchCopy.CODE.takeIf { entry.secondaryValue.isNotBlank() }
    EntryType.NOTE, EntryType.AUTOFILL, EntryType.PASS, EntryType.PIN -> null
}

/** A code as a result shows it: the code, the next one in the last seconds, and where the ring is. */
internal class SearchLiveCode(val code: String?, val next: String?, val seconds: Long?, val fraction: Float)

/** [entry]'s live code, worked out only while the screen is in front (as [CodeTile] does). */
@Composable
internal fun rememberSearchLiveCode(entry: VaultEntry): SearchLiveCode {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var nowMs by remember { mutableStateOf<Long?>(null) }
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
    return SearchLiveCode(code, next, seconds, remainingMs?.let { it.toFloat() / (period * 1000L) } ?: 0f)
}

/** Copies what [kind] names from [entry]. A code is worked out again at the tap, so it is never stale. */
@Composable
internal fun rememberSearchCopy(entry: VaultEntry, kind: SearchCopy, copy: (String, String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val codeLabel = stringResource(R.string.codes_tile_clip_label)
    return remember(entry, kind, copy, codeLabel) {
        {
            when (kind) {
                SearchCopy.PASSWORD -> copy("Password", entry.secondaryValue)
                SearchCopy.CARD_NUMBER -> copy(CARD_NUMBER_COPY_LABEL, entry.primaryValue)
                SearchCopy.ANSWER -> copy("Answer", entry.secondaryValue)
                SearchCopy.CODE -> if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    runCatching { Totp.code(entry.secondaryValue, entry.totpAlgorithm, entry.totpDigits, entry.totpPeriod.coerceAtLeast(1)) }
                        .onSuccess { value ->
                            copy(codeLabel, value)
                            view.performHapticFeedback(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
                                else HapticFeedbackConstants.VIRTUAL_KEY)
                            ItemUsageStore.record(context, entry.id)
                        }
                }
            }
            Unit
        }
    }
}

/**
 * A code result's second line: the code (a tap copies it), its ring, the next code in the last seconds, then the
 * account. TalkBack hears the code in the copy button's name ("Copy code for GitHub, 482 913"), so the code, its
 * ring and the next code are quiet here.
 */
@Composable
internal fun SearchCodeLine(live: SearchLiveCode, account: AnnotatedString, onCopy: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val seconds = live.seconds
    val accent = when {
        seconds == null -> scheme.primary
        seconds <= 2 -> statusColors(StatusKind.ERROR).accent
        seconds <= CodeWindow.NEXT_CODE_SECONDS -> statusColors(StatusKind.WARNING).accent
        else -> scheme.primary
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(live.code?.let(::formatTotp) ?: "••• •••",
            Modifier.clip(NuvoriShapes.Control).clickable(enabled = live.code != null, onClick = onCopy)
                .clearAndSetSemantics { }.padding(horizontal = 2.dp),
            fontSize = 17.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, letterSpacing = .5.sp,
            maxLines = 1, color = if (seconds != null && seconds <= CodeWindow.NEXT_CODE_SECONDS) accent else scheme.onSurface)
        if (live.code != null && seconds != null) CountdownRing(live.fraction, seconds, accent, Modifier.clearAndSetSemantics { }, size = 18.dp)
        live.next?.let { next ->
            Text(stringResource(R.string.codes_tile_next, formatTotp(next)), Modifier.clearAndSetSemantics { },
                style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace,
                color = scheme.onSurfaceVariant, maxLines = 1)
        }
        if (account.isNotBlank()) Text(account, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The trailing one-tap copy, in place of the row's chevron. */
@Composable
internal fun SearchCopyButton(title: String, kind: SearchCopy, live: SearchLiveCode?, onCopy: () -> Unit) {
    val label = when (kind) {
        SearchCopy.PASSWORD -> stringResource(R.string.search_copy_password, title)
        SearchCopy.CARD_NUMBER -> stringResource(R.string.search_copy_card_number, title)
        SearchCopy.ANSWER -> stringResource(R.string.search_copy_answer, title)
        SearchCopy.CODE -> live?.code?.let { stringResource(R.string.search_copy_code_value, title, formatTotp(it)) }
            ?: stringResource(R.string.search_copy_code, title)
    }
    IconButton(onClick = onCopy, modifier = Modifier.size(48.dp)) {
        Icon(NuvoriIcons.Copy, contentDescription = label, tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp))
    }
}
