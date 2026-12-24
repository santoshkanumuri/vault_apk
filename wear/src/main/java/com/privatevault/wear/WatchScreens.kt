package com.privatevault.wear

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Text
import com.privatevault.app.security.Totp
import com.privatevault.app.watch.WatchAccount
import com.privatevault.app.watch.WatchDisplay
import com.privatevault.app.watch.WatchFreshness
import com.privatevault.app.watch.WatchHome
import com.privatevault.app.watch.WatchMarks
import com.privatevault.app.watch.WatchRow
import com.privatevault.app.watch.WatchSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Whether the watch may show codes now. */
internal enum class WatchLock { NO_SCREEN_LOCK, LOCKED, OPEN }

/**
 * Everything the screens show. [connected] is false when no phone vouches for the copy: an older phone, or one that
 * removed its codes from this watch. [made] is when the phone made this copy, such as "Dec 12" or "9:12 AM", and [arrived] the
 * whole line for a phone that doesn't say, such as "Synced 3 h ago".
 */
internal data class WatchUi(
    val lock: WatchLock,
    val snapshot: WatchSnapshot? = null,
    val recentIds: List<String> = emptyList(),
    val freshness: WatchFreshness = WatchFreshness.ARRIVED,
    val connected: Boolean = false,
    val made: String = "",
    val arrived: String = "",
)

/** What the screens ask for. [copy] returns whether it took the next code, or null when nothing was copied. */
internal class WatchActions(
    val opened: (WatchAccount) -> Unit = {},
    val copy: (WatchAccount) -> Boolean? = { null },
    val unlock: () -> Unit = {},
    val openLockSettings: () -> Unit = {},
    /** Opens Nuvori on the phone: on its Watch page to connect, else where it was. Returns once the phone answered. */
    val openPhone: suspend (toConnect: Boolean) -> Boolean = { false },
)

private const val FIND = "find"

/** The whole app: one list, the letters of a long one, and the open code. [startId] opens one code at once (the Tile). */
@Composable
internal fun WatchApp(ui: WatchUi, actions: WatchActions, startId: String? = null, onStarted: () -> Unit = {}) {
    val accounts = ui.snapshot?.accounts.orEmpty()
    if (ui.lock != WatchLock.OPEN || accounts.isEmpty()) {
        WatchMessage(ui, actions)
        return
    }
    val vault = ui.snapshot?.vaultId
    // "find", "code:" and an id, or null for the list.
    var screen by remember(vault) { mutableStateOf<String?>(null) }
    // Kept here, so going back finds the list where it was.
    val listState = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val scope = rememberCoroutineScope()
    val rows = remember(accounts, ui.recentIds) { WatchHome.rows(accounts, ui.recentIds) }
    val marks = remember(accounts) { WatchMarks.resolve(accounts) }
    val notice = ui.freshness == WatchFreshness.WAITING || ui.freshness == WatchFreshness.OLD
    fun open(account: WatchAccount) { actions.opened(account); screen = "code:" + account.id }
    LaunchedEffect(startId, accounts) {
        if (startId == null) return@LaunchedEffect
        accounts.firstOrNull { it.id == startId }?.let(::open)
        onStarted()
    }
    val openCode = screen?.takeIf { it != FIND }?.let { key -> accounts.firstOrNull { "code:" + it.id == key } }
    val list: @Composable () -> Unit = {
        WatchCodeList(rows, listState, ui, notice, actions, find = { screen = FIND }, open = ::open)
    }
    CompositionLocalProvider(LocalWatchMarks provides marks) {
        when {
            openCode != null -> SwipeBack("code:" + openCode.id, onBack = { screen = null }, background = list) {
                WatchCode(openCode, actions.copy)
            }
            screen == FIND && accounts.size > WatchHome.SHORT_LIST -> SwipeBack(FIND, onBack = { screen = null }, background = list) {
                WatchLetters(WatchHome.letters(accounts)) { letter ->
                    screen = null
                    WatchHome.indexOf(rows, letter)?.let { index ->
                        scope.launch { listState.scrollToItem(index + if (notice) 1 else 0) }
                    }
                }
            }
            else -> list()
        }
    }
}

/** The list of codes. It shows no code, so nobody reads one over a shoulder and nothing redraws every second. */
@Composable
private fun WatchCodeList(rows: List<WatchRow>, state: ScalingLazyListState, ui: WatchUi, notice: Boolean, actions: WatchActions,
    find: () -> Unit, open: (WatchAccount) -> Unit) {
    val colors = LocalWatchColors.current
    val scope = rememberCoroutineScope()
    var silent by remember(ui.freshness) { mutableStateOf(false) }
    val passing = rememberPassingLetter(state, rows, if (notice) 1 else 0)
    Box(Modifier.fillMaxSize()) {
        WatchList(state, Modifier.testTag("codeList")) {
            if (notice) item(key = "notice") {
                val waiting = ui.freshness == WatchFreshness.WAITING
                // An old copy is only said while the phone is out of reach, so there is nothing to open.
                val openPhone = { scope.launch { silent = !actions.openPhone(false) }; Unit }
                WatchPill(openPhone.takeIf { waiting }, WatchColors.notice, leading = {
                    WatchIcon(painterResource(if (waiting) R.drawable.ic_watch_phone else R.drawable.ic_watch_clock), 22.dp, WatchColors.onNotice)
                }) {
                    Text(if (waiting) stringResource(if (silent) R.string.watch_waiting_no_answer else R.string.watch_waiting) else stringResource(R.string.watch_old_copy, ui.made),
                        fontSize = 13.sp, color = WatchColors.onNotice)
                }
            }
            items(rows, key = { it.key }) { row ->
                when (row) {
                    WatchRow.Find -> WatchFind(find)
                    is WatchRow.Letter -> Text(row.letter, color = colors.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp).semantics { heading() })
                    is WatchRow.Code -> WatchPill({ open(row.account) }, colors.row, leading = { WatchLogo(row.account, 34.dp) }) {
                        WatchLine(row.account.name, 15, colors.text, FontWeight.SemiBold)
                        if (row.account.account.isNotBlank()) WatchLine(row.account.account, 12, colors.muted)
                    }
                }
            }
            item(key = "copy") {
                Text(when (ui.freshness) {
                    WatchFreshness.CURRENT -> stringResource(R.string.watch_up_to_date)
                    WatchFreshness.ARRIVED -> ui.arrived
                    else -> stringResource(R.string.watch_codes_from, ui.made)
                }, color = colors.muted, fontSize = 12.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp))
            }
        }
        // Decorative: a screen reader reads the rows and their letters.
        if (passing != null) Box(Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).size(40.dp).clip(CircleShape)
            .background(colors.container).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
            Text(passing, color = colors.onContainer, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun WatchFind(find: () -> Unit) {
    val colors = LocalWatchColors.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // 48 dp to touch, 34 dp to see.
        Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).clickable(role = Role.Button, onClick = find),
            contentAlignment = Alignment.Center) {
            Row(Modifier.clip(RoundedCornerShape(17.dp)).background(colors.container).heightIn(min = 34.dp).padding(horizontal = 15.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WatchIcon(painterResource(R.drawable.ic_watch_find), 16.dp, colors.onContainer)
                Text(stringResource(R.string.watch_find), color = colors.onContainer, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** The letter in the middle of a long list while it moves fast, so a turn of the crown can stop at the right one. */
@Composable
private fun rememberPassingLetter(state: ScalingLazyListState, rows: List<WatchRow>, before: Int): String? {
    var letter by remember(rows) { mutableStateOf<String?>(null) }
    if (rows.firstOrNull() != WatchRow.Find) return null
    LaunchedEffect(state, rows, before) {
        val passed = ArrayDeque<Pair<Long, Int>>()
        launch {
            snapshotFlow { state.centerItemIndex }.collect { index ->
                val now = System.nanoTime() / 1_000_000
                passed += now to index
                while (passed.first().first < now - FAST_WITHIN_MS) passed.removeFirst()
                if (letter != null || passed.maxOf { it.second } - passed.minOf { it.second } >= FAST_ROWS)
                    letter = WatchHome.letterAt(rows, index - before)
            }
        }
        snapshotFlow { state.isScrollInProgress }.collect { moving -> if (!moving) { delay(600); letter = null } }
    }
    return letter
}

private const val FAST_WITHIN_MS = 500L
private const val FAST_ROWS = 4

/** The letters that have codes. A tap goes to the first code of that letter. */
@Composable
private fun WatchLetters(letters: List<String>, jump: (String) -> Unit) {
    val colors = LocalWatchColors.current
    WatchList(rememberScalingLazyListState(initialCenterItemIndex = 0), Modifier.testTag("letters")) {
        item(key = "title") {
            Text(stringResource(R.string.watch_jump_to), color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp).semantics { heading() })
        }
        items(letters.chunked(3), key = { it.first() }) { three ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                three.forEach { letter ->
                    val label = if (letter == "#") stringResource(R.string.watch_other_letters) else letter
                    Box(Modifier.size(48.dp).clip(CircleShape).background(colors.row)
                        .clickable(role = Role.Button) { jump(letter) }.semantics { contentDescription = label },
                        contentAlignment = Alignment.Center) {
                        val size = with(LocalDensity.current) { 19.dp.toSp() }
                        Text(letter, color = colors.primary, fontSize = size, fontWeight = FontWeight.SemiBold, modifier = Modifier.clearAndSetSemantics { })
                    }
                }
                // The last row lines up with the ones above it.
                repeat(3 - three.size) { Box(Modifier.size(48.dp)) }
            }
        }
    }
}

/** Seconds since the epoch, ticking only while the screen is in front. */
@Composable
private fun rememberEpochSeconds(): Long {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var seconds by remember { mutableLongStateOf(System.currentTimeMillis() / 1_000) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val now = System.currentTimeMillis()
                seconds = now / 1_000
                // To the next whole second, so the digits change when the code does.
                delay(1_000 - Math.floorMod(now, 1_000L))
            }
        }
    }
    return seconds
}

/** One code, as wide as the screen allows, with the time left around the edge. A tap anywhere copies it. */
@Composable
private fun WatchCode(account: WatchAccount, copy: (WatchAccount) -> Boolean?) {
    val colors = LocalWatchColors.current
    val seconds = rememberEpochSeconds()
    val haptics = LocalHapticFeedback.current
    val remaining = WatchDisplay.remainingSeconds(account.period, seconds)
    val step = seconds / account.period
    val code = remember(account, step) { Totp.code(account.secret, account.algorithm, account.digits, account.period, seconds) }
    val next = if (WatchDisplay.showNextCode(remaining)) remember(account, step) {
        Totp.code(account.secret, account.algorithm, account.digits, account.period, seconds + account.period)
    } else null
    // The display stays on while the code is read and typed: until it changes once, plus 10 s (WatchDisplay.keepAwakeSeconds).
    // Then the watch's own screen timeout applies again. Leaving the screen lets it go at once.
    val keepScreenOn = rememberKeepScreenOn()
    var held by remember(account.id) { mutableStateOf(true) }
    DisposableEffect(keepScreenOn, account.id) {
        keepScreenOn(true)
        onDispose { keepScreenOn(false) }
    }
    LaunchedEffect(keepScreenOn, account.id) {
        val left = WatchDisplay.remainingSeconds(account.period, System.currentTimeMillis() / 1_000)
        delay(WatchDisplay.keepAwakeSeconds(account.period, left) * 1_000L)
        held = false
        keepScreenOn(false)
    }
    // A light tick when a new code appears, only while the screen is held on for typing.
    val shownStep = remember(account.id) { longArrayOf(step) }
    LaunchedEffect(account.id, step) {
        if (step != shownStep[0]) {
            shownStep[0] = step
            if (held) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    var copied by remember(account.id) { mutableStateOf<Copied?>(null) }
    LaunchedEffect(copied) { copied?.let { delay(if (it.next) 2_400 else 1_300); copied = null } }

    val grouped = WatchDisplay.groupCode(code)
    val spoken = stringResource(R.string.watch_code_spoken, grouped)
    // The digits already fill the width, so the text around them grows only a little with the text size.
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.12f))) {
        Box(Modifier.fillMaxSize().background(Color.Black).testTag("codeDetail")
            .clickable(onClickLabel = stringResource(R.string.copy_code), role = Role.Button) {
                // A second tap takes the message away, so a brush of the screen doesn't keep the digits hidden.
                if (copied != null) copied = null
                else copy(account)?.let { haptics.performHapticFeedback(HapticFeedbackType.LongPress); copied = Copied(it) }
            }, contentAlignment = Alignment.Center) {
            CircularProgressIndicator(progress = remaining.toFloat() / account.period, indicatorColor = colors.countdown(remaining),
                trackColor = colors.track, strokeWidth = 6.dp, startAngle = 270f,
                modifier = Modifier.fillMaxSize().padding(3.dp).clearAndSetSemantics { })
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(bottom = 5.dp)) {
                WatchLogo(account, 28.dp)
                WatchLine(account.name, 15, colors.text, FontWeight.SemiBold, Modifier.width(watchWidth() * .58f).padding(top = 3.dp), TextAlign.Center)
                if (account.account.isNotBlank())
                    WatchLine(account.account, 12, colors.muted, FontWeight.Normal, Modifier.width(watchWidth() * .66f), TextAlign.Center)
                WatchDigits(grouped, watchWidth() * .82f, watchWidth() * if (account.digits == 8) .164f else .226f,
                    Modifier.padding(vertical = 3.dp).semantics { contentDescription = spoken })
                Text(if (next != null) stringResource(R.string.watch_next_code, WatchDisplay.groupCode(next))
                    else stringResource(R.string.watch_seconds, remaining), color = if (next != null) colors.text else colors.muted,
                    fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, style = TextStyle(fontFeatureSettings = "tnum"))
                Row(Modifier.padding(top = 3.dp).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    WatchIcon(painterResource(R.drawable.ic_watch_copy), 14.dp, colors.primary)
                    Text(stringResource(R.string.watch_copy), color = colors.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            copied?.let { WatchCopied(it) }
        }
    }
}

/** A finished copy; [next] when it took the next code (CodeToCopy). Each copy is a new one, so a second tap shows it again. */
private class Copied(val next: Boolean)

/** The digits as large as [most] allows on one line of [width], whatever the watch's typeface and text size. */
@Composable
private fun WatchDigits(text: String, width: Dp, most: Dp, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = TextStyle(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum", color = LocalWatchColors.current.text)
    val size = remember(text.length, width, most, density) {
        with(density) {
            val wanted = most.toSp()
            // Eights, the widest digits, so the size stays the same as codes change.
            val taken = measurer.measure(text.map { if (it == ' ') ' ' else '8' }.joinToString(""), style.copy(fontSize = wanted),
                softWrap = false, maxLines = 1).size.width
            wanted * (width.toPx() / taken).coerceAtMost(1f)
        }
    }
    Text(text, style = style, color = style.color, fontSize = size, maxLines = 1, softWrap = false, modifier = modifier)
}

@Composable
private fun WatchCopied(copied: Copied) {
    val colors = LocalWatchColors.current
    Column(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = 24.dp).testTag("copied")
        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(colors.primary), contentAlignment = Alignment.Center) {
            WatchIcon(painterResource(R.drawable.ic_watch_check), 32.dp, colors.onPrimary)
        }
        Text(stringResource(if (copied.next) R.string.watch_copied_next else R.string.watch_copied), color = colors.text,
            fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (copied.next) Text(stringResource(R.string.watch_copied_next_why), color = colors.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

/** A watch with no codes to show: why, and the one thing that helps. */
@Composable
private fun WatchMessage(ui: WatchUi, actions: WatchActions) {
    val colors = LocalWatchColors.current
    val scope = rememberCoroutineScope()
    var phone by remember { mutableStateOf<Int?>(null) }
    val connect = ui.lock == WatchLock.OPEN && (ui.snapshot == null || !ui.connected)
    // The button counts most: a small screen or large text gives it the picture's place.
    val roomy = watchHeight() >= 210.dp && LocalDensity.current.fontScale <= 1.1f
    val title = when {
        ui.lock == WatchLock.NO_SCREEN_LOCK -> R.string.watch_add_lock
        ui.lock == WatchLock.LOCKED -> R.string.watch_locked
        connect -> R.string.watch_connect
        else -> R.string.watch_no_codes
    }
    val text = when {
        ui.lock == WatchLock.NO_SCREEN_LOCK -> R.string.watch_add_lock_why
        ui.lock == WatchLock.LOCKED -> null
        connect -> phone ?: R.string.watch_connect_where
        else -> R.string.watch_no_codes_yet
    }
    WatchList(rememberScalingLazyListState(initialCenterItemIndex = 0), Modifier.testTag("message")) {
        if (roomy || ui.lock == WatchLock.OPEN && !connect) item(key = "icon") {
            if (connect) Image(painterResource(R.drawable.nuvori_logo_transparent), contentDescription = null, modifier = Modifier.size(38.dp))
            else Box(Modifier.size(40.dp).clip(CircleShape).background(colors.container), contentAlignment = Alignment.Center) {
                WatchIcon(painterResource(if (ui.lock == WatchLock.OPEN) R.drawable.ic_watch_plus else R.drawable.ic_watch_codes), 22.dp,
                    colors.onContainer)
            }
        }
        item(key = "title") {
            Text(stringResource(title), color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp).semantics { heading() })
        }
        if (text != null) item(key = "text") {
            Text(stringResource(text), color = colors.muted, fontSize = 13.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
        }
        when {
            ui.lock == WatchLock.NO_SCREEN_LOCK -> item(key = "do") { WatchMainButton(stringResource(R.string.watch_open_settings), actions.openLockSettings) }
            ui.lock == WatchLock.LOCKED -> item(key = "do") { WatchMainButton(stringResource(R.string.watch_unlock), actions.unlock) }
            connect -> item(key = "do") {
                WatchMainButton(stringResource(R.string.watch_open_on_phone)) {
                    scope.launch { phone = if (actions.openPhone(true)) R.string.watch_look_at_phone else R.string.watch_phone_no_answer }
                }
            }
        }
    }
}
