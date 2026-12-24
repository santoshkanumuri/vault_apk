package com.privatevault.wear

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.rememberSwipeToDismissBoxState
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.SwipeToDismissBox
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.activity.compose.BackHandler
import com.privatevault.app.watch.WatchAccount
import com.privatevault.app.watch.WatchMark
import com.privatevault.app.watch.WatchMarks

/** Each code's logo ([WatchMarks.resolve]), for the rows and the open code. */
internal val LocalWatchMarks = staticCompositionLocalOf<Map<String, WatchMark>> { emptyMap() }

/** The phone's dark letter-avatar tints (container to letter), in the same order as its avatarTintIndex. */
internal val LetterTints = listOf(
    0xFF173B1B to 0xFFB9F3B9, 0xFF152D43 to 0xFFBFE0FF, 0xFF3A2A00 to 0xFFFFDF99,
    0xFF2E2440 to 0xFFDCCBFF, 0xFF3B1E2C to 0xFFFFC4DD, 0xFF13332F to 0xFFA8EEE0,
).map { (container, letter) -> Color(container) to Color(letter) }

/** The color of a glyph on a light brand color ([WatchMarks.glyphIsWhite]). */
internal val DarkGlyph = Color(0xFF111111)

/**
 * A code's logo in a circle: the brand glyph on its brand color, else the first letter on its tint, both as on the
 * phone. Decorative: the row already says the name.
 */
@Composable
internal fun WatchLogo(account: WatchAccount, size: Dp) {
    val mark = LocalWatchMarks.current[account.id]
    val glyph = remember(mark) { mark?.d?.let { d -> runCatching { PathParser().parsePathString(d).toPath() }.getOrNull() } }
    val rgb = mark?.rgb
    if (glyph != null && rgb != null) {
        var box = Modifier.size(size).clip(CircleShape).background(Color(0xFF000000.toInt() or rgb))
        if (WatchMarks.needsOutline(rgb)) box = box.border(1.dp, LocalWatchColors.current.text.copy(alpha = .24f), CircleShape)
        val fill = if (WatchMarks.glyphIsWhite(rgb)) Color.White else DarkGlyph
        Box(box.clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(size * .54f)) {
                // The glyph's path is drawn in a 24x24 box, as on the phone.
                val k = this.size.minDimension / 24f
                withTransform({ scale(k, k, pivot = Offset.Zero) }) { drawPath(glyph, fill) }
            }
        }
    } else {
        val (container, letter) = LetterTints[WatchMarks.tintIndex(account.name)]
        Box(Modifier.size(size).clip(CircleShape).background(container).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
            Text(WatchMarks.monogram(account.name), color = letter, fontWeight = FontWeight.SemiBold,
                fontSize = (size.value * .42f).sp, maxLines = 1)
        }
    }
}

/** A whole-width row with round ends, at least 52 dp high. It grows with the text size. Without [onClick] it only says something. */
@Composable
internal fun WatchPill(onClick: (() -> Unit)?, color: Color, modifier: Modifier = Modifier, leading: @Composable () -> Unit,
    content: @Composable () -> Unit) {
    val press = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(26.dp)).background(color)
        .then(press).padding(start = 9.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        leading()
        Column(Modifier.weight(1f)) { content() }
    }
}

/** The one button of a screen that has nothing else to do. */
@Composable
internal fun WatchMainButton(text: String, onClick: () -> Unit) {
    val colors = LocalWatchColors.current
    Box(Modifier.padding(top = 4.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(colors.primary)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center) {
        Text(text, color = colors.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun WatchIcon(painter: Painter, size: Dp, tint: Color) =
    Icon(painter, contentDescription = null, tint = tint, modifier = Modifier.size(size))

/** One line that ends in dots when it doesn't fit. */
@Composable
internal fun WatchLine(text: String, size: Int, color: Color, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start) =
    Text(text, color = color, fontSize = size.sp, fontWeight = weight, maxLines = 1, overflow = TextOverflow.Ellipsis,
        textAlign = align, modifier = modifier)

/**
 * A scrolling screen: black, the time above the first row until the list moves, and the scroll position at the edge.
 * The crown scrolls it. Margins are parts of the screen, so round edges don't cut the rows.
 */
@Composable
internal fun WatchList(state: ScalingLazyListState, modifier: Modifier = Modifier, content: ScalingLazyListScope.() -> Unit) {
    val atTop by remember(state) {
        derivedStateOf {
            val layout = state.layoutInfo
            // An item's offset is its middle, counted from the middle of the screen.
            val first = layout.visibleItemsInfo.firstOrNull() ?: return@derivedStateOf true
            first.index == 0 && layout.viewportSize.height / 2 + first.offset - first.size / 2 > layout.viewportSize.height / 9
        }
    }
    Scaffold(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        timeText = { if (atTop) TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = state) },
    ) {
        ScalingLazyColumn(
            modifier.fillMaxSize(), state = state, autoCentering = null,
            contentPadding = PaddingValues(start = watchWidth() * .052f, end = watchWidth() * .052f,
                top = watchHeight() * .19f, bottom = watchHeight() * .24f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content,
        )
    }
}

/**
 * Swipe right (or the back button) returns to [background]. Without this the system swipe closes the
 * whole app instead of going back one screen.
 */
@Composable
internal fun SwipeBack(contentKey: String, onBack: () -> Unit, background: @Composable () -> Unit, content: @Composable () -> Unit) {
    key(contentKey) {
        val state = rememberSwipeToDismissBoxState()
        SwipeToDismissBox(onDismissed = onBack, state = state, backgroundKey = "$contentKey:background", contentKey = contentKey) { isBackground ->
            if (isBackground) background() else content()
        }
    }
    // Registered after the background so the screen in front owns the back button.
    BackHandler(onBack = onBack)
}
