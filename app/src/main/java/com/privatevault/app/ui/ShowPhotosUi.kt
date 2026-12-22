package com.privatevault.app

import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.privatevault.app.data.VaultPhoto
import com.privatevault.app.photos.ShowRules
import com.privatevault.app.security.decodePhoto
import kotlinx.coroutines.delay

/**
 * Show it: an item's photos full screen at full brightness with the screen kept on, for a desk or a gate.
 * Swipe to the next photo (the back of a card), tap to turn it sideways. Back, Home, the screen turning off,
 * the vault locking or two minutes without a touch close it, and that puts brightness and the screen timeout
 * back: both belong to this screen's own window, which goes with it. The screen stays secure (no screenshots).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShowPhotos(photos: List<VaultPhoto>, viewModel: VaultViewModel, close: () -> Unit) {
    val ordered = remember(photos) { ShowRules.coverFirst(photos) { it.isCover } }
    if (ordered.isEmpty()) return
    val onClose by rememberUpdatedState(close)
    // The last touch, kept outside Compose state so a swipe doesn't redraw the screen.
    val lastTouch = remember { longArrayOf(android.os.SystemClock.uptimeMillis()) }
    // Two minutes without a touch puts everything back.
    LaunchedEffect(Unit) {
        while (true) {
            val left = ShowRules.idleLeft(lastTouch[0], android.os.SystemClock.uptimeMillis())
            if (left == 0L) { onClose(); break }
            delay(left)
        }
    }
    // Home, the recent apps or the screen turning off: leave Show, so nothing stays bright in the background.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) onClose() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
        securePolicy = SecureFlagPolicy.SecureOn)) {
        BackHandler { close() }
        BrightWindow()
        val pager = rememberPagerState(pageCount = { ordered.size })
        Box(Modifier.fillMaxSize().background(Color.Black)
            // Any touch counts as use; nothing is taken from the pager.
            // A touch here is also use of the app for the inactivity lock (a dialog's touches don't reach the
            // activity), so the vault still locks on its own timer after the last touch, never later.
            .pointerInput(Unit) {
                var reported = 0L
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        val now = android.os.SystemClock.uptimeMillis()
                        lastTouch[0] = now
                        if (now - reported >= 5_000L) { reported = now; viewModel.touch() }
                    }
                }
            }) {
            HorizontalPager(pager, Modifier.fillMaxSize(), key = { ordered[it].id }) { page ->
                ShownPhoto(ordered[page], viewModel)
            }
            if (ordered.size > 1) Text(stringResource(R.string.show_photo_count, pager.currentPage + 1, ordered.size),
                color = Color.White.copy(alpha = .7f), modifier = Modifier.align(Alignment.BottomCenter).padding(safeInsets).padding(16.dp))
            Surface(Modifier.align(Alignment.TopEnd).padding(safeInsets).padding(8.dp), shape = RoundedCornerShape(8.dp),
                color = Color.Black.copy(alpha = .5f), contentColor = Color.White) {
                IconButton(onClick = close, modifier = Modifier.size(48.dp)) {
                    Icon(NuvoriIcons.Close, contentDescription = stringResource(R.string.show_close), modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

/** Full brightness and the screen kept on, for this dialog's own window only. */
@Composable
private fun BrightWindow() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window
        fun brightness(value: Float) {
            if (window == null) return
            val attributes = window.attributes
            attributes.screenBrightness = value
            window.attributes = attributes
        }
        brightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            brightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/** One photo, fitted to the screen; a tap turns it a quarter turn (a wide ticket fills a tall phone) and back. */
@Composable
private fun ShownPhoto(photo: VaultPhoto, viewModel: VaultViewModel) {
    val bytes = remember(photo.id, photo.encryptedFileName) { viewModel.loadPhoto(photo) }
    val bitmap = remember(bytes) { bytes?.let { runCatching { decodePhoto(it, 4096) }.getOrNull() } }
    DisposableEffect(bytes) { onDispose { bytes?.fill(0) } }
    var turned by remember(photo.id) { mutableStateOf(false) }
    val label = stringResource(if (turned) R.string.show_turn_back else R.string.show_turn)
    BoxWithConstraints(Modifier.fillMaxSize()
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClickLabel = label) { turned = !turned },
        contentAlignment = Alignment.Center) {
        if (bitmap == null) return@BoxWithConstraints
        val density = LocalDensity.current
        val scale = if (!turned) 1f else with(density) {
            ShowRules.quarterTurnScale(maxWidth.toPx(), maxHeight.toPx(), bitmap.width.toFloat(), bitmap.height.toFloat())
        }
        val description = stringResource(R.string.p2e_photo)
        Image(bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().semantics { contentDescription = description }
                .graphicsLayer { rotationZ = if (turned) 90f else 0f; scaleX = scale; scaleY = scale })
    }
}
