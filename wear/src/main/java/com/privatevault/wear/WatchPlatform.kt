package com.privatevault.wear

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The screen's width and height. Round screens clip their corners, so margins are parts of these. */
@Composable
internal fun watchWidth(): Dp = LocalConfiguration.current.screenWidthDp.dp

@Composable
internal fun watchHeight(): Dp = LocalConfiguration.current.screenHeightDp.dp

/** Holds the screen on, or lets the watch's own timeout apply again. */
@Composable
internal fun rememberKeepScreenOn(): (Boolean) -> Unit {
    val view = LocalView.current
    return remember(view) { { on -> view.keepScreenOn = on } }
}
