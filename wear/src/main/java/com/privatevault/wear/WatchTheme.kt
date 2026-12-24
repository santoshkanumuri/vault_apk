package com.privatevault.wear

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme
import com.privatevault.app.appearance.AppearancePalette
import com.privatevault.app.watch.CodeUrgency
import com.privatevault.app.watch.WatchDisplay

/**
 * The colors chosen on the phone: its accent, and its background's tones on the rows. The screen itself is always
 * black, as Wear OS asks, so the edge of the display disappears and an OLED screen uses less power.
 */
@Immutable
internal class WatchColors(accentId: String?, surfaceId: String?) {
    private val accent = AppearancePalette.accent(accentId).dark
    private val surface = AppearancePalette.surface(surfaceId).dark
    val primary = Color(accent.primary)
    val onPrimary = Color(accent.onPrimary)
    val container = Color(accent.primaryContainer)
    val onContainer = Color(accent.onPrimaryContainer)
    val row = Color(surface.containerHighest)
    val track = Color(surface.hover)
    val text = Color(surface.text)
    val muted = Color(surface.muted)

    /** The countdown's color: the accent, then amber, then red, as on the phone. */
    fun countdown(remaining: Int): Color = when (WatchDisplay.urgency(remaining)) {
        CodeUrgency.CALM -> primary
        CodeUrgency.SOON -> Color(0xFFFFC94D)
        CodeUrgency.EXPIRING -> Color(0xFFFFB4AB)
    }

    companion object {
        /** A line that asks for something: the phone's dark amber container and its text. */
        val notice = Color(0xFF3A2A00)
        val onNotice = Color(0xFFFFDF99)
    }
}

internal val LocalWatchColors = staticCompositionLocalOf { WatchColors(null, null) }

@Composable
internal fun WatchTheme(accentId: String? = null, surfaceId: String? = null, content: @Composable () -> Unit) {
    val colors = remember(accentId, surfaceId) { WatchColors(accentId, surfaceId) }
    MaterialTheme(colors = Colors(
        primary = colors.primary, primaryVariant = colors.container, onPrimary = colors.onPrimary,
        background = Color.Black, surface = colors.row,
        onBackground = colors.text, onSurface = colors.text, onSurfaceVariant = colors.muted,
    )) { CompositionLocalProvider(LocalWatchColors provides colors, content = content) }
}
