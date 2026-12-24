package com.privatevault.app

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.watch.WatchConnection
import com.privatevault.app.watch.WatchDelivery
import com.privatevault.app.watch.WatchDisplay

/** Call once in the unlocked vault. Opens the Watch page once the watch asked for it ([WatchLinkActivity]). */
@Composable
internal fun WatchLinkEffects(openWatchSettings: () -> Unit) {
    val requested by WatchSettingsRequest.requested.collectAsStateWithLifecycle()
    val latest by rememberUpdatedState(openWatchSettings)
    LaunchedEffect(requested) { if (requested) { WatchSettingsRequest.consume(); latest() } }
}

/** Whether the watch lost its pairing, so the page's button connects it again instead of sending the codes. */
internal val WatchConnection.needsConnect get() = delivery == WatchDelivery.ERASED || delivery == WatchDelivery.RECONNECT

/** The line at the top of the Watch page while watch codes are on: what the watch confirmed, else what was sent. */
@Composable
internal fun WatchStatusBanner(watch: WatchConnection) {
    val near = !watch.names.isNullOrEmpty()
    when (watch.delivery) {
        WatchDelivery.CURRENT -> StatusBanner(kind = StatusKind.SUCCESS, title = stringResource(R.string.watch_status_current),
            message = if (near) stringResource(R.string.watch_status_current_named, watch.names.orEmpty().joinToString())
                else stringResource(R.string.watch_status_current_away))
        WatchDelivery.ON_ITS_WAY -> StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.watch_status_on_its_way),
            message = listOfNotNull(stringResource(R.string.watch_status_on_its_way_why),
                watch.arrivedAt.takeIf { it > 0 }?.let { stringResource(R.string.watch_status_has_from, arrived(it)) }).joinToString(" "))
        WatchDelivery.ERASED -> StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.watch_status_no_lock),
            message = stringResource(R.string.watch_status_erased))
        WatchDelivery.HIDDEN -> StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.watch_status_no_lock),
            message = stringResource(R.string.watch_status_hidden))
        WatchDelivery.RECONNECT -> StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.watch_status_reconnect),
            message = stringResource(R.string.watch_status_reconnect_why))
        WatchDelivery.UNCONFIRMED -> WatchSentBanner(watch)
    }
}

/** For a watch app that doesn't confirm: whether a watch is connected and when codes were last sent. */
@Composable
private fun WatchSentBanner(watch: WatchConnection) {
    val watches = watch.names
    val lastSent = WatchDisplay.syncedLabel(System.currentTimeMillis(), watch.lastSentAt, prefix = "Last update sent")?.let { "$it." }
    when {
        watches == null -> StatusBanner(kind = StatusKind.INFO, title = stringResource(R.string.watch_sync_is_on),
            message = lastSent ?: stringResource(R.string.pages_watch_sent_after_change))
        watches.isEmpty() -> StatusBanner(kind = StatusKind.WARNING, title = stringResource(R.string.no_watch_connected_right_now),
            message = listOfNotNull(stringResource(R.string.pages_watch_arrive_on_reconnect), lastSent).joinToString(" "))
        else -> StatusBanner(kind = StatusKind.SUCCESS, title = stringResource(R.string.connected_to, watches.joinToString()),
            message = lastSent ?: stringResource(R.string.pages_watch_sent_after_change))
    }
}

/** "9:12 AM" for today, else "Dec 12". */
@Composable
private fun arrived(at: Long): String = DateUtils.formatDateTime(LocalContext.current, at,
    if (DateUtils.isToday(at)) DateUtils.FORMAT_SHOW_TIME
    else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR)
