package com.privatevault.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.privatevault.app.cards.CardNetwork
import com.privatevault.app.cards.bandDigits
import com.privatevault.app.cards.cardNetworkOf
import com.privatevault.app.cards.groupDigits
import com.privatevault.app.cards.maskedNumber
import com.privatevault.app.cards.networkWord
import com.privatevault.app.cards.spreadOnlyAlpha
import com.privatevault.app.cards.stackOnlyAlpha
import com.privatevault.app.data.CardKind
import com.privatevault.app.data.VaultEntry
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/*
 * The calm wallet's card face (Cards design, concept A): true proportions, the card's own color with one soft corner
 * of light and one of shade, a faint texture per network, the chip, the masked number, the holder, the expiry and
 * the network word. Sizes follow the card's width, like a picture of the card; the details screen carries the same
 * facts as ordinary text that follows the font size.
 */

internal const val WALLET_CARD_RATIO = 1.586f

/** What a face draws. Never the security code: the code reaches a face only through its slot. */
@Immutable
internal class FaceInfo(
    val title: String,
    val number: String,
    val holder: String,
    val expiry: String,
    val network: String,
    val kind: CardKind,
    val color: Long,
    val favorite: Boolean = false,
) {
    override fun toString() = "FaceInfo(redacted)"
}

internal fun VaultEntry.faceInfo(): FaceInfo =
    FaceInfo(title, primaryValue, secondaryValue, tertiaryValue, displayNetwork(this), cardKind, color, favorite)

/** The card's colors: an expired card steps back, mostly gray. Ink is black or white, whichever reads better. */
private class FacePalette(val base: Color, val ink: Color, val outlined: Boolean)

private fun facePalette(color: Long, muted: Boolean): FacePalette {
    val own = Color(color).copy(alpha = 1f)
    val base = if (muted) lerp(own, Color(own.luminance(), own.luminance(), own.luminance()), .85f) else own
    val luminance = base.luminance()
    return FacePalette(base, inkFor(base), luminance > .9f || luminance < .03f)
}

/** One card-width unit: 1% of the face's width, like the design's cqw. */
internal class FaceScale(val unit: Dp, private val textScale: Float) {
    /** A text size of [percent] of the card's width, kept between [min] and [max] (in dp) and then the font scale. */
    fun text(percent: Float, min: Float, max: Float): TextUnit = ((unit.value * percent).coerceIn(min, max) * textScale).sp
}

/** Large font grows face text a little, up to the card's width / 300 dp, as the older card face did. */
@Composable
private fun faceScale(width: Dp): FaceScale {
    val fontScale = LocalDensity.current.fontScale
    val allowed = minOf(fontScale, maxOf(1f, width.value / 300f))
    // sp is multiplied by the font scale when drawn: divide here so the face stays a picture of the card.
    return FaceScale(width / 100f, allowed / fontScale)
}

/**
 * The front of a card. [codeSlot] is the Amex security-code box, which Amex prints on the front. With [onClick] the
 * whole face is one button whose spoken label is [description]; [onLongClick] adds a long-press action.
 *
 * [bandSpread] is for a card behind another in a stack: its spread fraction, 0 while stacked and 1 when spread out.
 * While stacked only its band (the top slice) shows, and there the kind word gives way to the network's mark and the
 * last four digits, so two cards from one bank are told apart. [edgeSpread] is the same fraction for every card in a
 * stack, the front one too: while stacked a thin edge parts cards of one color. Both are read only while drawing, so
 * the face never recomposes as the stack moves.
 */
@Composable
internal fun WalletCardFront(
    face: FaceInfo,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    numberShown: Boolean = false,
    selected: Boolean = false,
    description: String? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    bandSpread: (() -> Float)? = null,
    edgeSpread: (() -> Float)? = null,
    codeSlot: (@Composable () -> Unit)? = null,
) {
    BoxWithConstraints(modifier.aspectRatio(WALLET_CARD_RATIO)) {
        val scale = faceScale(maxWidth)
        val unit = scale.unit
        val palette = facePalette(face.color, muted)
        val network = cardNetworkOf(face.network)
        val logo = networkLogoResource(network, palette.ink)
        CardSurface(palette, network, unit, muted, selected, description, onClick, onLongClick = onLongClick,
            onLongClickLabel = onLongClickLabel, edgeSpread = edgeSpread) {
            Column(Modifier.fillMaxSize().padding(start = unit * 6.4f, end = unit * 6.4f, top = unit * 5.8f, bottom = unit * 5.4f)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                    val titleSize = scale.text(5.6f, 13f, 24f)
                    Text(face.title.ifBlank { stringResource(R.string.cw_face_untitled) }, Modifier.weight(1f),
                        color = palette.ink, fontSize = titleSize, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(unit * 3f))
                    val kindSize = scale.text(3.4f, 11f, 14f)
                    val kind = stringResource(if (face.kind == CardKind.DEBIT) R.string.cw_kind_debit else R.string.cw_kind_credit)
                    val digits = bandDigits(face.number)
                    if (bandSpread == null || (digits.isEmpty() && logo == null)) {
                        Row(Modifier.padding(top = unit * .6f).alpha(.78f), verticalAlignment = Alignment.CenterVertically) {
                            if (face.favorite) {
                                Icon(NuvoriIcons.StarFilled, contentDescription = null, tint = palette.ink,
                                    modifier = Modifier.size(unit * 3.6f).padding(end = unit * .4f))
                            }
                            Text(kind, color = palette.ink, fontSize = kindSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    } else {
                        // Both are always laid out, so the title keeps its width while one fades into the other.
                        Row(Modifier.padding(top = unit * .6f), verticalAlignment = Alignment.CenterVertically) {
                            if (face.favorite) {
                                Icon(NuvoriIcons.StarFilled, contentDescription = null, tint = palette.ink,
                                    modifier = Modifier.size(unit * 3.6f).padding(end = unit * .4f).alpha(.78f))
                            }
                            Box(contentAlignment = Alignment.CenterEnd) {
                                Text(kind, Modifier.graphicsLayer { alpha = .78f * spreadOnlyAlpha(bandSpread()) },
                                    color = palette.ink, fontSize = kindSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Row(Modifier.graphicsLayer { alpha = stackOnlyAlpha(bandSpread()) },
                                    verticalAlignment = Alignment.CenterVertically) {
                                    val markHeight = with(LocalDensity.current) { titleSize.toDp() }
                                    if (logo != null) NetworkMark(logo, palette.ink, markHeight, markHeight * 3.4f, muted = muted)
                                    if (logo != null && digits.isNotEmpty()) Spacer(Modifier.width(unit * 1.6f))
                                    if (digits.isNotEmpty()) Text(digits, color = palette.ink.copy(alpha = .85f), fontSize = kindSize,
                                        fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, maxLines = 1,
                                        softWrap = false)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    CardChip(palette.base, unit)
                    Spacer(Modifier.width(unit * 3f))
                    Icon(NuvoriIcons.Nfc, contentDescription = null, tint = palette.ink.copy(alpha = .6f),
                        modifier = Modifier.size(unit * 5.2f))
                    if (codeSlot != null) {
                        Spacer(Modifier.weight(1f))
                        codeSlot()
                    }
                }
                Spacer(Modifier.height(unit * 3f))
                val digits = face.number.filter(Char::isDigit)
                val numberText = if (numberShown && digits.isNotEmpty()) buildAnnotatedString { append(groupDigits(digits)) }
                    else {
                        val (dots, last) = maskedNumber(face.number)
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = palette.ink.copy(alpha = .5f))) { append(dots) }
                            append(last)
                        }
                    }
                FittedLine(numberText, Modifier.fillMaxWidth(), palette.ink, scale.text(6f, 12f, 26f))
                Spacer(Modifier.height(unit * 3f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Text(face.holder.trim(), Modifier.weight(1f), color = palette.ink, fontSize = scale.text(3.5f, 11f, 15f),
                        fontWeight = FontWeight.SemiBold, letterSpacing = .03.em, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(unit * 4.5f))
                    Column {
                        Text(stringResource(R.string.cw_face_expires), color = palette.ink.copy(alpha = .7f),
                            fontSize = scale.text(2.6f, 11f, 12f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(face.expiry.trim().ifEmpty { null }?.let(::displayExpiry) ?: "--/--", color = palette.ink,
                            fontSize = scale.text(3.5f, 11f, 15f), fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
                    }
                    Spacer(Modifier.width(unit * 4.5f))
                    if (logo != null) NetworkMark(logo, palette.ink, faceMarkHeight(unit), unit * 17f, muted = muted)
                    else Text(networkWord(face.network), Modifier.widthIn(min = unit * 10f), color = palette.ink,
                        fontSize = scale.text(4f, 11f, 17f), fontWeight = FontWeight.Bold, textAlign = TextAlign.End,
                        maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** A network's mark on a full face: 8.5% of the card's width tall (at least 14 dp), like the Windows faces. */
private fun faceMarkHeight(unit: Dp): Dp = maxOf(unit * 8.5f, 14.dp)

/**
 * How much of a face must show behind another card for its title to fit: the face's top padding, its title line at
 * the current font size, and 8 dp under it. A stack's band is never less than this.
 */
@Composable
internal fun faceTitleBand(width: Dp): Dp {
    val scale = faceScale(width)
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current
    val fontSize = scale.text(5.6f, 13f, 24f)
    val line = remember(measurer, style, fontSize) {
        measurer.measure("Ag", style.copy(fontSize = fontSize, fontWeight = FontWeight.SemiBold), maxLines = 1).size.height
    }
    return scale.unit * 5.8f + with(LocalDensity.current) { line.toDp() } + 8.dp
}

/** The back of a card for the security-code moment: the stripe, the signature panel and the code box. */
@Composable
internal fun WalletCardBack(face: FaceInfo, modifier: Modifier = Modifier, muted: Boolean = false,
    codeSlot: @Composable () -> Unit) {
    BoxWithConstraints(modifier.aspectRatio(WALLET_CARD_RATIO)) {
        val scale = faceScale(maxWidth)
        val unit = scale.unit
        val height = maxHeight
        val palette = facePalette(face.color, muted)
        val network = cardNetworkOf(face.network)
        CardSurface(palette, network, unit, muted, false, null, null) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().offset(y = height * .10f).height(height * .19f)
                    .background(lerp(Color(0xFF0D0D0D), palette.base, .22f)))
                Row(Modifier.fillMaxWidth().offset(y = height * .41f).height(height * .17f).padding(horizontal = unit * 6.4f)
                    .clip(RoundedCornerShape(unit * 1.2f))) {
                    Canvas(Modifier.weight(1f).fillMaxHeight()) {
                        drawRect(Color(0xFFF3F1EA))
                        drawStripes(70f, unit.toPx() * 1.2f, unit.toPx() * 2.4f, Color(0xFFE5E1D5))
                    }
                    Box(Modifier.width(unit * 26f).fillMaxHeight().background(Color.White), contentAlignment = Alignment.Center) {
                        codeSlot()
                    }
                }
                Text(stringResource(R.string.cw_security_code), Modifier.align(Alignment.TopEnd)
                    .offset(y = height * .58f + unit * 1.8f).padding(end = unit * 6.4f),
                    color = palette.ink.copy(alpha = .8f), fontSize = scale.text(2.8f, 11f, 12f), fontWeight = FontWeight.SemiBold)
                val last = face.number.filter(Char::isDigit).takeLast(4)
                Text(if (last.isEmpty()) face.title else stringResource(R.string.cw_back_note, face.title, last),
                    Modifier.align(Alignment.BottomStart).padding(start = unit * 6.4f, bottom = unit * 5.4f).fillMaxWidth(.55f),
                    color = palette.ink.copy(alpha = .75f), fontSize = scale.text(2.8f, 11f, 12f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val corner = Modifier.align(Alignment.BottomEnd).padding(end = unit * 6.4f, bottom = unit * 5.4f)
                val logo = networkLogoResource(network, palette.ink)
                if (logo != null) NetworkMark(logo, palette.ink, faceMarkHeight(unit), unit * 17f, corner, muted)
                else Text(networkWord(face.network), corner, color = palette.ink, fontSize = scale.text(4f, 11f, 17f),
                    fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** A small face for the renewed-card link and the details: the name, the last four digits and the network's mark. */
@Composable
internal fun WalletMiniFace(face: FaceInfo, modifier: Modifier = Modifier, muted: Boolean = false, showText: Boolean = true,
    description: String? = null, onClick: (() -> Unit)? = null) {
    BoxWithConstraints(modifier.aspectRatio(WALLET_CARD_RATIO)) {
        val unit = maxWidth / 100f
        val palette = facePalette(face.color, muted)
        val network = cardNetworkOf(face.network)
        // A tiny swatch keeps a fixed corner; larger mini faces round like the full face.
        CardSurface(palette, network, unit, muted, false, description, onClick,
            corner = if (showText) unit * 6f else 6.dp) {
            if (showText) Column(Modifier.fillMaxSize().padding(horizontal = unit * 8f, vertical = unit * 7f),
                verticalArrangement = Arrangement.SpaceBetween) {
                Text(face.title.ifBlank { stringResource(R.string.cw_face_untitled) }, color = palette.ink,
                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                    Text(face.number.filter(Char::isDigit).takeLast(4), Modifier.weight(1f), color = palette.ink,
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, maxLines = 1)
                    val logo = networkLogoResource(network, palette.ink)
                    if (logo != null) NetworkMark(logo, palette.ink, unit * 15f, unit * 30f, muted = muted)
                    else Text(networkWord(face.network), color = palette.ink.copy(alpha = .85f), fontSize = 12.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}

/**
 * A card's color, light and texture with nothing printed on it, for the PINs of that card (ui/pins). [content] gets the
 * ink that reads on it and the face's own sizes; it is a picture only, hidden from screen readers.
 */
@Composable
internal fun WalletBlankFace(face: FaceInfo, modifier: Modifier = Modifier, corner: Dp? = null,
    content: @Composable (ink: Color, scale: FaceScale) -> Unit) {
    BoxWithConstraints(modifier.aspectRatio(WALLET_CARD_RATIO)) {
        val scale = faceScale(maxWidth)
        val unit = scale.unit
        val palette = facePalette(face.color, muted = false)
        CardSurface(palette, cardNetworkOf(face.network), unit, false, false, null, null, corner = corner ?: (unit * 4.4f)) {
            content(palette.ink, scale)
        }
    }
}

/** How strongly the thin edge of a stacked card shows, in the card's ink; more on an expired face, which is see-through. */
private const val STACK_EDGE_ALPHA = .16f
private const val STACK_EDGE_ALPHA_MUTED = .23f

/** The face's background, light, texture, outline and click target. */
@Composable
private fun CardSurface(
    palette: FacePalette,
    network: CardNetwork,
    unit: Dp,
    muted: Boolean,
    selected: Boolean,
    description: String?,
    onClick: (() -> Unit)?,
    corner: Dp = unit * 4.4f,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    edgeSpread: (() -> Float)? = null,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(corner)
    val outline = MaterialTheme.colorScheme.hairline
    val focus = MaterialTheme.colorScheme.primary
    var surface = Modifier.fillMaxSize()
        .then(if (selected) Modifier.border(2.dp, focus, shape).padding(4.dp) else Modifier)
        .graphicsLayer { alpha = if (muted) .7f else 1f }
        .shadow(if (muted) 0.dp else 2.dp, shape, clip = false)
        .clip(shape)
        .background(palette.base)
        .drawBehind { drawLight() }
    if (onClick != null) surface = surface.tappable(pressedScale = .98f, onLongClick = onLongClick,
        onLongClickLabel = if (onLongClick != null) onLongClickLabel else null, onClick = onClick)
    // The face speaks as one label; its printed text below is hidden from accessibility services.
    if (description != null) surface = surface.semantics { contentDescription = description }
    Box(surface) {
        if (network != CardNetwork.OTHER) {
            val line = palette.ink.copy(alpha = .10f)
            Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                drawTexture(network, line, unit.toPx())
                drawRect(textureMask(network, size), blendMode = BlendMode.DstIn)
            }
        }
        if (palette.outlined) Box(Modifier.fillMaxSize().border(1.dp, outline, shape))
        // Light on a dark card, dark on a light one: the shadow alone is too faint between two cards of one color.
        else if (edgeSpread != null) Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - edgeSpread() }
            .border(1.dp, palette.ink.copy(alpha = if (muted) STACK_EDGE_ALPHA_MUTED else STACK_EDGE_ALPHA), shape))
        Box(Modifier.fillMaxSize().clearAndSetSemantics { }) { content() }
    }
}

/** One soft corner of light at the top left and one of shade at the bottom right, from the card's own color. */
private fun DrawScope.drawLight() {
    drawEllipseGlow(Color.White.copy(alpha = .16f), Offset.Zero, size.width * 1.2f, size.height * .95f, .55f)
    drawEllipseGlow(Color.Black.copy(alpha = .2f), Offset(size.width, size.height * 1.12f), size.width * .9f,
        size.height * 1.1f, .6f)
}

private fun DrawScope.drawEllipseGlow(color: Color, center: Offset, radiusX: Float, radiusY: Float, stop: Float) {
    if (radiusX <= 0f || radiusY <= 0f) return
    val brush = Brush.radialGradient(0f to color, stop to color.copy(alpha = 0f), center = center, radius = radiusX)
    val squash = radiusY / radiusX
    // Draw a circle's gradient in a space squashed vertically, so it lands as an ellipse over the whole card.
    withTransform({ scale(1f, squash, pivot = center) }) {
        drawRect(brush, topLeft = Offset(0f, center.y - center.y / squash), size = Size(size.width, size.height / squash))
    }
}

/** A quiet pattern per network, drawn in the card's ink at 10%. */
private fun DrawScope.drawTexture(network: CardNetwork, line: Color, unit: Float) {
    when (network) {
        CardNetwork.VISA -> drawStripes(22f, unit * .35f, unit * 3.1f, line)
        CardNetwork.UNIONPAY, CardNetwork.DINERS -> drawStripes(-22f, unit * .35f, unit * 4f, line)
        CardNetwork.MASTERCARD -> {
            val center = Offset(size.width * 1.08f, size.height * .44f)
            val reach = hypot(center.x, maxOf(center.y, size.height - center.y))
            var radius = unit * .175f
            while (radius < reach) {
                drawCircle(line, radius, center, style = Stroke(unit * .35f))
                radius += unit * 3.6f
            }
        }
        CardNetwork.AMEX -> {
            val period = unit * 4.2f
            var at = 0f
            while (at < size.width || at < size.height) {
                if (at < size.height) drawRect(line, Offset(0f, at), Size(size.width, unit * .3f))
                if (at < size.width) drawRect(line, Offset(at, 0f), Size(unit * .3f, size.height))
                at += period
            }
        }
        CardNetwork.RUPAY -> {
            // Bands from the bottom edge up.
            var bottom = size.height
            while (bottom > 0f) {
                drawRect(line, Offset(0f, bottom - unit * 1.3f), Size(size.width, unit * 1.3f))
                bottom -= unit * 3.6f
            }
        }
        CardNetwork.DISCOVER -> {
            // Thin rays from just past the bottom-right corner.
            val center = Offset(size.width * 1.04f, size.height * 1.08f)
            val reach = hypot(center.x, center.y) + unit
            var angle = 180f
            while (angle < 540f) {
                val start = Math.toRadians(angle.toDouble())
                val end = Math.toRadians((angle + 1.1f).toDouble())
                val ray = Path().apply {
                    moveTo(center.x, center.y)
                    lineTo(center.x + reach * sin(start).toFloat(), center.y - reach * cos(start).toFloat())
                    lineTo(center.x + reach * sin(end).toFloat(), center.y - reach * cos(end).toFloat())
                    close()
                }
                drawPath(ray, line)
                angle += 5.5f
            }
        }
        CardNetwork.JCB -> {
            val period = unit * 3.4f
            // Read here: inside buildList, `size` is the list's size.
            val area = size
            val points = buildList {
                var y = period / 2
                while (y < area.height) {
                    var x = period / 2
                    while (x < area.width) { add(Offset(x, y)); x += period }
                    y += period
                }
            }
            drawPoints(points, PointMode.Points, line, strokeWidth = unit * 1.08f, cap = StrokeCap.Round)
        }
        CardNetwork.OTHER -> Unit
    }
}

/** Parallel lines [width] wide every [period], turned [angle] degrees clockwise from vertical. */
private fun DrawScope.drawStripes(angle: Float, width: Float, period: Float, color: Color) {
    if (period <= 0f) return
    val reach = hypot(size.width, size.height)
    rotate(angle, pivot = center) {
        var x = center.x - reach
        while (x < center.x + reach) {
            drawRect(color, Offset(x, center.y - reach), Size(width, reach * 2))
            x += period
        }
    }
}

/** The texture fades toward the text: clear at the left, full at the right. RuPay's bands fade downward instead. */
private fun textureMask(network: CardNetwork, size: Size): Brush =
    if (network == CardNetwork.RUPAY) cssLinearGradient(160f, size, .1f to Color.Black, .7f to Color.Transparent)
    else cssLinearGradient(100f, size, .22f to Color.Transparent, .78f to Color.Black)

/** A CSS linear-gradient at [angle] degrees (0 points up, 90 to the right) across [size]. */
private fun cssLinearGradient(angle: Float, size: Size, vararg stops: Pair<Float, Color>): Brush {
    val radians = Math.toRadians(angle.toDouble())
    val direction = Offset(sin(radians).toFloat(), -cos(radians).toFloat())
    val half = (abs(size.width * direction.x) + abs(size.height * direction.y)) / 2f
    val middle = Offset(size.width / 2f, size.height / 2f)
    return Brush.linearGradient(*stops, start = middle - direction * half, end = middle + direction * half)
}

/** The gold contact chip, tinted a little by the card's color. */
@Composable
private fun CardChip(base: Color, unit: Dp) {
    Canvas(Modifier.size(width = unit * 10.5f, height = unit * 10.5f / 1.3f)) {
        val corner = CornerRadius(unit.toPx() * 1.6f)
        drawRoundRect(cssLinearGradient(135f, size,
            0f to lerp(Color(0xFFEADCAE), base, .30f),
            .55f to lerp(Color(0xFFB59850), base, .22f),
            1f to lerp(Color(0xFFEFE3B9), base, .28f)), cornerRadius = corner)
        drawRoundRect(Color.Black.copy(alpha = .18f), cornerRadius = corner, style = Stroke(1.dp.toPx()))
        val left = size.width * .12f
        val top = size.height * .18f
        val innerWidth = size.width * .76f
        val innerHeight = size.height * .64f
        val contact = Color.Black.copy(alpha = .2f)
        drawRect(contact, Offset(left + innerWidth * .30f, top), Size(innerWidth * .04f, innerHeight))
        drawRect(contact, Offset(left + innerWidth * .66f, top), Size(innerWidth * .04f, innerHeight))
        drawRect(contact, Offset(left, top + innerHeight * .45f), Size(innerWidth, innerHeight * .10f))
    }
}

/** One line that shrinks (to 60 %) instead of clipping, for a long number on a narrow card. */
@Composable
private fun FittedLine(text: AnnotatedString, modifier: Modifier, color: Color, fontSize: TextUnit) {
    var shrink by remember(text.text, fontSize) { mutableFloatStateOf(1f) }
    Text(text, modifier, color = color, fontSize = fontSize * shrink, fontWeight = FontWeight.Medium,
        fontFamily = FontFamily.Monospace, letterSpacing = .08.em, maxLines = 1, softWrap = false,
        onTextLayout = { if (it.hasVisualOverflow && shrink > .6f) shrink -= .05f })
}

/** The fingerprint glyph (Lucide "fingerprint") for the code box while Android asks. */
internal val CardWalletFingerprint by lazy { lucide("fingerprint") {
    path("M12 10a2 2 0 0 0-2 2c0 1.02-.1 2.51-.26 4")
    path("M14 13.12c0 2.38 0 6.38-1 8.88")
    path("M17.29 21.02c.12-.6.43-2.3.5-3.02")
    path("M2 12a10 10 0 0 1 18-6")
    path("M2 16h.01")
    path("M21.8 16c.2-2 .131-5.354 0-6")
    path("M5 19.5C5.5 18 6 15 6 12a6 6 0 0 1 .34-2")
    path("M8.65 22c.21-.66.45-1.32.57-2")
    path("M9 6.8a6 6 0 0 1 9 5.2v2")
} }

/** The security-code box's content: dots, a breathing fingerprint while Android asks, the digits, or a check. */
internal enum class CodeSlotState { MASKED, WAITING, SHOWN, COPIED }

@Composable
internal fun CardCodeSlot(state: CodeSlotState, code: () -> String, length: Int, unit: Dp, reduceMotion: Boolean,
    onWhite: Boolean = true) {
    val ink = if (onWhite) Color(0xFF151515) else MaterialTheme.colorScheme.onSurface
    val green = Color(0xFF1E7A33)
    val size = (unit.value * 5.6f).coerceIn(13f, 24f).sp
    when (state) {
        CodeSlotState.WAITING -> {
            val breath = if (reduceMotion) null else rememberInfiniteTransition(label = "code wait")
                .animateFloat(.4f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "breath")
            Icon(CardWalletFingerprint, contentDescription = null, tint = green,
                modifier = Modifier.size(maxOf(unit * 7f, 16.dp)).graphicsLayer {
                    val value = breath?.value ?: 1f
                    alpha = value
                    scaleX = .92f + .08f * value
                    scaleY = .92f + .08f * value
                })
        }
        CodeSlotState.SHOWN -> Text(code(), color = ink, fontSize = size, fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace, letterSpacing = .14.em, maxLines = 1, softWrap = false)
        CodeSlotState.COPIED -> Icon(NuvoriIcons.Check, contentDescription = null, tint = green,
            modifier = Modifier.size(maxOf(unit * 7f, 16.dp)))
        CodeSlotState.MASKED -> Text("•".repeat(length), color = ink, fontSize = size, fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace, letterSpacing = .14.em, maxLines = 1, softWrap = false)
    }
}

/** Amex's code box on the front of the card. */
@Composable
internal fun AmexFrontCode(width: Dp, content: @Composable () -> Unit) {
    val unit = width / 100f
    Box(Modifier.widthIn(min = unit * 17f).clip(RoundedCornerShape(unit * 1.2f)).background(Color.White)
        .padding(horizontal = unit * 2f, vertical = unit * .8f), contentAlignment = Alignment.Center) { content() }
}
