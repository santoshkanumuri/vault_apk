package com.privatevault.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.pins.PinIcon
import com.privatevault.app.pins.PinItem
import com.privatevault.app.pins.PinRules
import com.privatevault.app.security.loginIconSite

/*
 * What the PINs screens are drawn with: the icons, the keycap slots (the signature of a PIN, hidden or shown) and the
 * mark of what a PIN belongs to.
 */

/** Glyphs for PINs, drawn like the shared Lucide set (NuvoriIcons.kt). */
internal object PinGlyphs {
    /** The mark of PINs: a small number pad. */
    val Keypad: ImageVector by lazy { lucide("pin-keypad") {
        rect(4f, 2f, 16f, 20f, 3f)
        listOf("8.5", "12", "15.5").forEach { x -> listOf("7", "11", "15").forEach { y -> path("M$x ${y}h.01") } }
        path("M12 18.5h.01")
    } }
    val Door: ImageVector by lazy { lucide("pin-door") {
        path("M5 21V4a1 1 0 0 1 1-1h12a1 1 0 0 1 1 1v17")
        path("M3 21h18")
        path("M15 12h.01")
    } }
    val Sim: ImageVector by lazy { lucide("pin-sim") {
        path("M6 2h9l4 5v14a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V3a1 1 0 0 1 1-1z")
        rect(8.5f, 11f, 7f, 7f, 1f)
    } }
    val Padlock: ImageVector by lazy { lucide("lock") {
        rect(3f, 11f, 18f, 11f, 2f)
        path("M7 11V7a5 5 0 0 1 10 0v4")
    } }
    val Bank: ImageVector by lazy { lucide("pin-bank") {
        path("M3 21h18")
        path("M12 3l9 5v2H3V8z")
        path("M6 10v8")
        path("M10 10v8")
        path("M14 10v8")
        path("M18 10v8")
    } }
    val Tv: ImageVector by lazy { lucide("tv") {
        path("m17 2-5 5-5-5")
        rect(2f, 7f, 20f, 15f, 2f)
    } }
    val Car: ImageVector by lazy { lucide("car") {
        path("M19 17h2c.6 0 1-.4 1-1v-3c0-.9-.7-1.7-1.5-1.9C18.7 10.6 16 10 16 10s-1.3-1.4-2.2-2.3c-.5-.4-1.1-.7-1.8-.7H5c-.6 0-1.1.4-1.4.9l-1.4 2.9A3.7 3.7 0 0 0 2 12v4c0 .6.4 1 1 1h2")
        circle(7f, 17f, 2f)
        path("M9 17h6")
        circle(17f, 17f, 2f)
    } }
    val Laptop: ImageVector by lazy { lucide("laptop") {
        rect(4f, 5f, 16f, 11f, 2f)
        path("M2 20h20")
    } }
    val Link: ImageVector by lazy { lucide("link") {
        path("M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71")
        path("M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71")
    } }
    val Backspace: ImageVector by lazy { lucide("delete") {
        path("M21 5H9l-7 7 7 7h12a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1z")
        path("m12 9 6 6")
        path("m18 9-6 6")
    } }

    /** The drawing for a PIN's name ([PinRules.icon]); null for the brand's logo or the keypad. */
    fun of(name: String): ImageVector? = when (PinRules.icon(name)) {
        PinIcon.SIM -> Sim
        PinIcon.DOOR -> Door
        PinIcon.LOCK -> Padlock
        PinIcon.CAR -> Car
        PinIcon.TV -> Tv
        PinIcon.COMPUTER -> Laptop
        PinIcon.PHONE -> NuvoriIcons.Phone
        PinIcon.BANK -> Bank
        PinIcon.HOME -> NuvoriIcons.Home
        null -> null
    }
}

/** The card or login [pin] is linked to. An ID that isn't here, or is an item of another kind, reads as not linked. */
internal fun linkedItem(pin: PinItem, entries: List<EntryWithDetails>): VaultEntry? = linkedItem(pin.linkedId, entries)

internal fun linkedItem(linkedId: String, entries: List<EntryWithDetails>): VaultEntry? =
    if (linkedId.isBlank()) null
    else entries.firstOrNull { it.entry.id == linkedId && it.entry.type.name in PinRules.LINK_TYPES }?.entry

/**
 * The square mark of a PIN that isn't a card's: its login's logo, else the drawing for its name, else the logo of a brand
 * the app knows by that name, else the small keypad.
 */
@Composable
internal fun PinMarkTile(name: String, login: VaultEntry?, size: Dp, modifier: Modifier = Modifier, tintOverride: Tint? = null) {
    if (login != null) NuvoriAvatar(login.title, modifier, size, tintOverride = tintOverride, site = loginIconSite(login))
    else {
        val glyph = PinGlyphs.of(name)
        NuvoriAvatar(name, modifier, size, icon = glyph ?: PinGlyphs.Keypad, tintOverride = tintOverride,
            brand = if (glyph == null) name else null)
    }
}

/** A PIN's mark in a row of a list (search): its card's small face, else [PinMarkTile]. */
@Composable
internal fun PinLeading(pin: PinItem, linked: VaultEntry?, size: Dp = 36.dp) {
    if (linked != null && linked.type == com.privatevault.app.data.EntryType.CARD) EntryLeading(linked, size)
    else PinMarkTile(pin.title, linked, size)
}

// Slots

/** One keycap: an outline still to fill, a hidden character, or a shown one. */
@Immutable
internal sealed interface PinSlot {
    data object Empty : PinSlot
    data object Hidden : PinSlot
    class Shown(val character: String) : PinSlot {
        override fun toString() = "Shown(redacted)"
    }
}

/** A hidden PIN: always the same number of slots, whatever its length. */
internal val hiddenPinSlots: List<PinSlot> = List(PinRules.MASKED_SLOTS) { PinSlot.Hidden }

/** Each slot turns up over [SLOT_TURN_MS], [SLOT_STEP_MS] after the one before it. */
internal const val SLOT_TURN_MS = 220
internal const val SLOT_STEP_MS = 60

/**
 * The keycap slots. They shrink to fit one row of up to 8, then two rows, and never follow the font size, so nothing is
 * cut off. [spoken] is all a screen reader hears. [current] is outlined, for typing. [turnMillis] is how long the slots
 * have been turning up (null: they are simply there), read only while drawing. [onCard]: white keys, for a card's back.
 */
@Composable
internal fun PinSlots(slots: List<PinSlot>, spoken: String, modifier: Modifier = Modifier, maxSlot: Dp = 56.dp, current: Int = -1,
    onCard: Boolean = false, turnMillis: (() -> Float)? = null) {
    val scheme = MaterialTheme.colorScheme
    val light = scheme.isLight
    val key = if (onCard || light) Color.White else scheme.surfaceContainerHighest
    val ink = if (onCard) Color(0xFF151815) else scheme.onSurface
    val edge = if (onCard) Color.Black.copy(alpha = .35f) else lerp(scheme.surfaceContainerHighest, Color.Black, if (light) .16f else .6f)
    val line = if (onCard) Color.White else scheme.hairline
    val outline = scheme.outline
    val focus = scheme.primary
    BoxWithConstraints(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }, contentAlignment = Alignment.Center) {
        val columns = PinRules.columns(slots.size)
        val gap = if (columns > 5) 5.dp else 8.dp
        val width = minOf(maxSlot, (maxWidth - gap * (columns - 1)) / columns).coerceAtLeast(16.dp)
        val height = width * (8f / 7f)
        val lift = if (width >= 36.dp) 3.dp else 2.dp
        val radius = width * .18f
        val fontSize = with(LocalDensity.current) { (width * .52f).toSp() }
        val style = LocalTextStyle.current.copy(fontFeatureSettings = "zero")
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
            slots.chunked(columns).forEachIndexed { row, cells ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    cells.forEachIndexed { column, slot ->
                        val index = row * columns + column
                        val turning = if (turnMillis == null) Modifier else Modifier.graphicsLayer {
                            val part = ((turnMillis() - index * SLOT_STEP_MS) / SLOT_TURN_MS).coerceIn(0f, 1f)
                            val eased = NuvoriMotion.EaseOut.transform(part)
                            rotationX = -88f * (1f - eased)
                            alpha = eased
                            cameraDistance = 10f * density
                        }
                        Box(turning.size(width, height + lift).drawBehind {
                            val corner = CornerRadius(radius.toPx())
                            val face = Size(size.width, size.height - lift.toPx())
                            if (slot is PinSlot.Empty) {
                                val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                                drawRoundRect(outline, size = face, cornerRadius = corner, style = Stroke(1.dp.toPx(), pathEffect = dash))
                            } else {
                                drawRoundRect(edge, topLeft = Offset(0f, lift.toPx()), size = face, cornerRadius = corner)
                                drawRoundRect(key, size = face, cornerRadius = corner)
                                drawRoundRect(line, size = face, cornerRadius = corner, style = Stroke(1.dp.toPx()))
                            }
                            if (index == current)
                                drawRoundRect(focus, size = face, cornerRadius = corner, style = Stroke(2.dp.toPx()))
                        }.padding(bottom = lift), contentAlignment = Alignment.Center) {
                            when (slot) {
                                PinSlot.Empty -> Unit
                                PinSlot.Hidden -> Box(Modifier.size(width * .2f).clip(CircleShape).background(ink))
                                is PinSlot.Shown -> Text(slot.character, color = ink, fontSize = fontSize, lineHeight = fontSize,
                                    fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, style = style,
                                    maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The four small keycaps on a PIN's plate, in the plate's own ink. */
@Composable
internal fun MiniPinSlots(ink: Color, modifier: Modifier = Modifier, slot: Dp = 22.dp) {
    Row(modifier.clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(slot * .22f)) {
        repeat(PinRules.MASKED_SLOTS) {
            Box(Modifier.size(slot, slot * 1.22f).drawBehind {
                val corner = CornerRadius(slot.toPx() * .22f)
                drawRoundRect(ink.copy(alpha = .16f), cornerRadius = corner)
                // The keycap's lower edge.
                drawLine(ink.copy(alpha = .22f), Offset(corner.x, size.height - 1.dp.toPx()),
                    Offset(size.width - corner.x, size.height - 1.dp.toPx()), 2.dp.toPx())
            }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(slot * .26f).clip(CircleShape).background(ink))
            }
        }
    }
}

/** The plate of a PIN on the page: its card's own face, or its item's calm tint with its mark. A picture only. */
@Composable
internal fun PinPlate(pin: PinItem, linked: VaultEntry?, modifier: Modifier = Modifier) {
    if (linked != null && linked.type == com.privatevault.app.data.EntryType.CARD) {
        val face = remember(linked) { linked.faceInfo() }
        WalletBlankFace(face, modifier, corner = NuvoriShapes.CardRadius) { ink, scale ->
            val unit = scale.unit
            Box(Modifier.fillMaxSize().padding(horizontal = unit * 8f, vertical = unit * 7.5f)) {
                Row(Modifier.fillMaxWidth().align(Alignment.TopCenter), verticalAlignment = Alignment.CenterVertically) {
                    // Sized by the card, like its other print, not by the phone's font size: nothing is cut off.
                    val digitSize = scale.text(7f, 12f, 16f)
                    val wordSize = scale.text(6.5f, 11f, 14f)
                    val digits = face.number.filter(Char::isDigit).takeLast(4)
                    Text(if (digits.isEmpty()) "" else "•• $digits", Modifier.weight(1f), color = ink,
                        fontSize = digitSize, lineHeight = digitSize * 1.3f, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace,
                        maxLines = 1, softWrap = false)
                    val network = com.privatevault.app.cards.cardNetworkOf(face.network)
                    val logo = networkLogoResource(network, ink)
                    if (logo != null) NetworkMark(logo, ink, unit * 12f, unit * 30f)
                    else Text(com.privatevault.app.cards.networkWord(face.network), color = ink, fontSize = wordSize, lineHeight = wordSize * 1.3f,
                        fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
                MiniPinSlots(ink, Modifier.align(Alignment.BottomCenter), slot = (unit * 14.5f).coerceIn(16.dp, 28.dp))
            }
        }
    } else {
        val title = linked?.title ?: pin.title
        val colors = tint(avatarTintIndex(title))
        val hairline = MaterialTheme.colorScheme.hairline
        BoxWithConstraints(modifier.clip(NuvoriShapes.Card).background(colors.container).drawBehind {
            // A quiet pattern of keys in the corner, and the same hairline every flat card has.
            val step = 26.dp.toPx()
            val dot = 2.6.dp.toPx()
            for (column in 0 until 3) for (row in 0 until 3)
                drawCircle(colors.content.copy(alpha = .10f), dot, Offset(size.width - 10.dp.toPx() - column * step, 12.dp.toPx() + row * step))
            drawRoundRect(hairline, cornerRadius = CornerRadius(NuvoriShapes.CardRadius.toPx()), style = Stroke(1.dp.toPx()))
        }) {
            val unit = maxWidth / 100f
            Box(Modifier.fillMaxSize().padding(horizontal = unit * 8f, vertical = unit * 7.5f)) {
                val mark = (unit * 22f).coerceIn(30.dp, 40.dp)
                Box(Modifier.align(Alignment.TopStart)) {
                    PinMarkTile(pin.title, linked, mark, tintOverride = Tint(colors.content.copy(alpha = .13f), colors.content))
                }
                MiniPinSlots(colors.content, Modifier.align(Alignment.BottomCenter), slot = (unit * 14.5f).coerceIn(16.dp, 28.dp))
            }
        }
    }
}

/** A round corner for tiles that press as one, plate and name together. */
internal val PinTileShape = RoundedCornerShape(NuvoriShapes.CardRadius)
