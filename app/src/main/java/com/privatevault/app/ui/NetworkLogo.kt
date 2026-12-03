package com.privatevault.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.privatevault.app.cards.CardNetwork
import com.privatevault.app.cards.cardNetworkOf

/**
 * The mark of a known network, or null. On light ink (a dark card) Discover and RuPay use their light marks, whose
 * dark letters would otherwise disappear.
 */
internal fun networkLogoResource(network: CardNetwork, ink: Color): Int? = when (network) {
    CardNetwork.VISA -> R.drawable.network_visa
    CardNetwork.MASTERCARD -> R.drawable.network_mastercard
    CardNetwork.DISCOVER -> if (ink.luminance() > .5f) R.drawable.network_discover_light else R.drawable.network_discover
    CardNetwork.AMEX -> R.drawable.network_amex
    CardNetwork.DINERS -> R.drawable.network_diners
    CardNetwork.JCB -> R.drawable.network_jcb
    CardNetwork.UNIONPAY -> R.drawable.network_unionpay
    CardNetwork.RUPAY -> if (ink.luminance() > .5f) R.drawable.network_rupay_light else R.drawable.network_rupay
    CardNetwork.OTHER -> null
}

/**
 * The Visa wordmark follows the card's ink for contrast on every card color. The other marks keep their own colors
 * (the Amex blue box its blue and white), which read on every card color; on a muted (expired) face they step back to
 * nearly gray with the face.
 */
private fun networkTint(resource: Int, ink: Color, muted: Boolean): ColorFilter? = when {
    resource == R.drawable.network_visa -> ColorFilter.tint(ink)
    muted -> ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.15f) })
    else -> null
}

@Composable
internal fun NetworkLogo(network: String, modifier: Modifier = Modifier) {
    val ink = LocalContentColor.current
    val resource = networkLogoResource(cardNetworkOf(network), ink)
    val logoModifier = modifier.width(64.dp).height(32.dp)
    if (resource != null) {
        Image(painterResource(resource), network, logoModifier,
            // The square Amex box sits at the right edge, where the wide marks end.
            alignment = if (resource == R.drawable.network_amex) Alignment.CenterEnd else Alignment.Center,
            contentScale = ContentScale.Fit, colorFilter = networkTint(resource, ink, muted = false))
    } else if (network.isNotBlank()) {
        Text(network, logoModifier, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A network's mark sized to a card face: [height] tall and as wide as the mark is, up to [maxWidth], drawn against
 * the end. Decorative: the face's own spoken label already names the network.
 */
@Composable
internal fun NetworkMark(resource: Int, ink: Color, height: Dp, maxWidth: Dp, modifier: Modifier = Modifier,
    muted: Boolean = false) {
    val painter = painterResource(resource)
    val intrinsic = painter.intrinsicSize
    val ratio = if (intrinsic.isSpecified && intrinsic.width > 0f && intrinsic.height > 0f) intrinsic.width / intrinsic.height
        else 1f
    Image(painter, contentDescription = null, modifier = modifier.size(minOf(height * ratio, maxWidth), height),
        alignment = Alignment.CenterEnd, contentScale = ContentScale.Fit, colorFilter = networkTint(resource, ink, muted))
}
