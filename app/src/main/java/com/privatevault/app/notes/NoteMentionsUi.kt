package com.privatevault.app.notes

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import com.privatevault.app.EntryLeading
import com.privatevault.app.R
import com.privatevault.app.data.VaultEntry

/*
 * Mention chips in a note's view (nuvori-build spec note-mentions.md, section 3): the item's avatar as its lists draw
 * it, then the name kept in the note, on an 8dp tinted chip. A tap opens the item's normal details, where every
 * reveal and lock rule still applies; a chip whose item isn't on this device is grey and opens nothing.
 */

/** What a note's view needs for its mentions. Provided by the item details screen; without it chips open nothing. */
internal class NoteMentionLinks(
    /** The item behind an id on this device, or null (deleted, or not synced yet). */
    val itemFor: (String) -> VaultEntry?,
    /** Opens an item's details. */
    val open: (String) -> Unit,
    /** A tap on a chip whose item isn't on this device. */
    val gone: () -> Unit,
)

internal val LocalNoteMentions = staticCompositionLocalOf<NoteMentionLinks?> { null }

private const val LINK_TAG = "link"
private const val MENTION_TAG = "item"
private const val MENTION_PAD = "\u2009"
private val MENTION_ICON = 18.dp

/** A line of a note, read-only: its marks, links that call [onLink] (which asks first), and mention chips. */
@Composable
internal fun RichSpansText(spans: List<RichSpan>, style: TextStyle, palette: RichNotePalette, onLink: (String) -> Unit, modifier: Modifier) {
    val links = LocalNoteMentions.current
    if (spans.none { it.marks.link != null || it.marks.item != null }) {
        Text(spansToAnnotated(spans, palette), modifier, style = style)
        return
    }
    val items = spans.mapNotNull { it.marks.item }.distinct().associateWith { links?.itemFor?.invoke(it) }
    val inline = HashMap<String, InlineTextContent>()
    val density = LocalDensity.current
    val placeholder = with(density) { Placeholder((MENTION_ICON + 4.dp).toSp(), MENTION_ICON.toSp(), PlaceholderVerticalAlign.TextCenter) }
    val text = buildAnnotatedString {
        spans.forEachIndexed { index, span ->
            val start = length
            val id = span.marks.item
            if (id == null) {
                append(span.text)
                addStyle(markStyle(span.marks, palette), start, length)
                span.marks.link?.let { addStringAnnotation(LINK_TAG, it, start, length) }
                return@forEachIndexed
            }
            val entry = items[id]
            // Without links (a preview elsewhere) a chip is drawn as present, with no avatar and no tap.
            val gone = links != null && entry == null
            append(MENTION_PAD)
            if (entry != null) {
                val key = "mention-$index"
                appendInlineContent(key, " ")
                inline[key] = InlineTextContent(placeholder) { EntryLeading(entry, size = MENTION_ICON) }
            }
            append(span.text)
            append(MENTION_PAD)
            // The chip's tint is drawn behind the text with rounded corners, so the style carries none.
            addStyle(mentionStyle(palette, gone).copy(background = Color.Unspecified), start, length)
            addStringAnnotation(MENTION_TAG, id, start, length)
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val resources = LocalContext.current.resources
    val actions = text.getStringAnnotations(MENTION_TAG, 0, text.length).filter { items[it.item] != null }.map { range ->
        CustomAccessibilityAction(resources.getString(R.string.mention_open, text.substring(range.start, range.end).trim())) {
            links?.open?.invoke(range.item); true
        }
    } + text.getStringAnnotations(LINK_TAG, 0, text.length).map { range ->
        CustomAccessibilityAction(resources.getString(R.string.mention_open, text.substring(range.start, range.end))) { onLink(range.item); true }
    }
    val chip = palette.mention
    val chipGone = palette.mentionGone
    Text(text, modifier
        .semantics { customActions = actions }
        .drawBehind {
            val result = layout ?: return@drawBehind
            val radius = CornerRadius(8.dp.toPx())
            text.getStringAnnotations(MENTION_TAG, 0, text.length).forEach { range ->
                val color = if (links == null || items[range.item] != null) chip else chipGone
                chipRects(result, range.start, range.end, 1.dp.toPx()).forEach { (topLeft, size) ->
                    drawRoundRect(color, topLeft, size, radius)
                }
            }
        }
        .pointerInput(text, items, links) {
            detectTapGestures { position ->
                val result = layout ?: return@detectTapGestures
                val offset = mentionOffsetAt(result, position) ?: return@detectTapGestures
                val mention = text.getStringAnnotations(MENTION_TAG, offset, offset + 1).firstOrNull()
                if (mention != null) {
                    if (items[mention.item] != null) links?.open?.invoke(mention.item) else links?.gone?.invoke()
                    return@detectTapGestures
                }
                text.getStringAnnotations(LINK_TAG, offset, offset + 1).firstOrNull()?.let { onLink(it.item) }
            }
        },
        style = style, inlineContent = inline, onTextLayout = { layout = it })
}

/** The character under [position], or null when the tap is beside the text of its line. */
private fun mentionOffsetAt(layout: TextLayoutResult, position: Offset): Int? {
    if (layout.layoutInput.text.isEmpty()) return null
    val line = layout.getLineForVerticalPosition(position.y)
    if (position.x < layout.getLineLeft(line) || position.x > layout.getLineRight(line)) return null
    return layout.getOffsetForPosition(position).coerceIn(0, layout.layoutInput.text.length - 1)
}

/** One rounded rectangle per line the chip from [start] to [end] spans, [inset] in from the line's top and bottom. */
private fun chipRects(layout: TextLayoutResult, start: Int, end: Int, inset: Float): List<Pair<Offset, Size>> {
    if (end <= start) return emptyList()
    val first = layout.getLineForOffset(start)
    val last = layout.getLineForOffset(end - 1)
    return (first..last).map { line ->
        val a = if (line == first) layout.getBoundingBox(start).left else layout.getLineLeft(line)
        val b = if (line == last) layout.getBoundingBox(end - 1).right else layout.getLineRight(line)
        val left = minOf(a, b)
        val top = layout.getLineTop(line) + inset
        Offset(left, top) to Size(maxOf(a, b) - left, layout.getLineBottom(line) - inset - top)
    }
}
