package com.privatevault.app

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.privatevault.app.sync.ItemDevicesRules
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** The words of "On your devices", from `strings_on_your_devices.xml`. */
private class ResourceItemDeviceWords(private val resources: Resources) : ItemDevicesRules.Words {
    override fun allDevices() = resources.getString(R.string.oyd_all_devices)
    override fun on(names: String) = resources.getString(R.string.oyd_on, names)
    override fun notYet(names: String, count: Int) = resources.getQuantityString(R.plurals.oyd_not_yet, count, names)
    override fun notChecked(names: String) = resources.getString(R.string.oyd_not_checked, names)
    override fun two(first: String, second: String) = resources.getString(R.string.oyd_two_names, first, second)
    override fun devices(count: Int) = resources.getQuantityString(R.plurals.oyd_device_count, count, count)
}

/** "4 min ago", "3 h ago", or "on 20 Dec" (with the year when it isn't this year), to read inside the line. */
private fun changedWhen(resources: Resources, at: Long, now: Long): String {
    val seconds = ((now - at) / 1000).coerceAtLeast(0)
    return when {
        seconds < 60 -> resources.getString(R.string.oyd_just_now)
        seconds < 3_600 -> resources.getString(R.string.oyd_minutes_ago, (seconds / 60).toInt())
        seconds < 86_400 -> resources.getString(R.string.oyd_hours_ago, (seconds / 3_600).toInt())
        else -> {
            val year = Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR)
            val thisYear = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.YEAR)
            val format = SimpleDateFormat(if (year == thisYear) "d MMM" else "d MMM yyyy", Locale.getDefault())
            resources.getString(R.string.oyd_on_date, format.format(Date(at)))
        }
    }
}

/**
 * One quiet line at the end of an item's details: "Changed here 4 min ago · on Laptop", or "… · Laptop hasn't got
 * it yet" in the info tone, with (i). It follows sync while the page is open (each Wi-Fi or Drive step, and
 * every 15 seconds), and shows nothing outside a sync group or when it can't tell ([ItemDevicesRules]).
 */
@Composable
internal fun OnYourDevicesLine(entryId: String, updatedAt: Long, viewModel: VaultViewModel) {
    val resources = LocalContext.current.resources
    val unnamed = stringResource(R.string.oyd_unnamed)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lan by viewModel.deviceSyncStatus.collectAsStateWithLifecycle()
    val cloud by viewModel.cloudSyncStatus.collectAsStateWithLifecycle()
    val paired by viewModel.pairedDevices.collectAsStateWithLifecycle()
    var result by remember(entryId) { mutableStateOf<ItemDevicesRules.Result?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // Read again when a sync step ends, not on every progress message it shows meanwhile.
    val lanPhase = lan.phase
    val cloudPass = cloud.syncing to cloud.lastSyncAt
    LaunchedEffect(lifecycle, entryId, updatedAt, lanPhase, cloudPass, paired) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                result = viewModel.itemDevices(entryId, unnamed)
                now = System.currentTimeMillis()
                delay(15_000)
            }
        }
    }
    val line = result ?: return
    val words = remember(resources) { ResourceItemDeviceWords(resources) }
    val whenText = changedWhen(resources, line.at, now)
    val changed = when {
        line.changedHere -> stringResource(R.string.oyd_changed_here, whenText)
        line.changedBy != null -> stringResource(R.string.oyd_changed_on, line.changedBy, whenText)
        else -> stringResource(R.string.oyd_changed_elsewhere, whenText)
    }
    val text = "$changed · ${ItemDevicesRules.clause(line, words)}"
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            // The info accent reads on the page itself; `content` is meant for an info container.
            color = if (line.waiting) statusColors(StatusKind.INFO).accent else MaterialTheme.colorScheme.onSurfaceVariant)
        InfoButton(SettingsInfo(stringResource(R.string.oyd_info_title), stringResource(R.string.oyd_info_text)))
    }
}
