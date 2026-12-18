package com.privatevault.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.privatevault.app.controls.Button
import com.privatevault.app.setup.PhoneGoneNext
import com.privatevault.app.setup.PhoneGoneRules
import com.privatevault.app.setup.PhoneGoneSurvivor
import com.privatevault.app.setup.RestoreReconnectStore
import com.privatevault.app.sync.PairingHotspotRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * SYNC-2 part 3 and SYNC-6a: "My old phone is gone" on the welcome screen, the Devices & sync hint
 * for a PC after that branch, the one-time "Reconnect your other devices" card after a restore, and
 * the hotspot hint when pairing can't connect. The rules are in [PhoneGoneRules] and [PairingHotspotRules].
 */

private fun PhoneGoneNext.firstRunChoice() = when (this) {
    PhoneGoneNext.JOIN -> FirstRunChoice.JOIN
    PhoneGoneNext.NEW_VAULT_FOR_PC -> FirstRunChoice.FROM_PC
    PhoneGoneNext.RESTORE -> FirstRunChoice.RESTORE
}

/** Asks what still has the vault, shows what to do for that answer, and continues to that path with [onChoose]. */
@Composable
internal fun PhoneGoneScreen(onChoose: (FirstRunChoice) -> Unit, onBack: () -> Unit) {
    var survivor by rememberSaveable { mutableStateOf(PhoneGoneSurvivor.PHONE_OR_TABLET) }
    BackHandler(onBack = onBack)
    CenteredAuthCard(stringResource(R.string.phone_gone_title), stringResource(R.string.sc_phone_gone_text), onBack = onBack) {
        Text(stringResource(R.string.phone_gone_ask), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() })
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val selected = PhoneGoneRules.next(survivor).firstRunChoice()
            listOf(
                Triple(PhoneGoneSurvivor.PHONE_OR_TABLET, R.string.phone_gone_device_title, R.string.phone_gone_device_text),
                Triple(PhoneGoneSurvivor.PC_ONLY, R.string.phone_gone_pc_title, R.string.phone_gone_pc_text),
                Triple(PhoneGoneSurvivor.NOTHING, R.string.phone_gone_nothing_title, R.string.phone_gone_nothing_text),
            ).forEach { (option, title, text) ->
                val icon = when (option) {
                    PhoneGoneSurvivor.PHONE_OR_TABLET -> NuvoriIcons.Phone
                    PhoneGoneSurvivor.PC_ONLY -> NuvoriIcons.Monitor
                    PhoneGoneSurvivor.NOTHING -> NuvoriIcons.History
                }
                ChoiceRow(PhoneGoneRules.next(option).firstRunChoice(), selected, icon, stringResource(title),
                    stringResource(text)) { survivor = option }
            }
        }
        Text(stringResource(R.string.phone_gone_steps), style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() })
        // One short line per step; a step with more to it has the full text behind (i).
        val (steps, note) = when (survivor) {
            PhoneGoneSurvivor.PHONE_OR_TABLET -> listOf(R.string.phone_gone_device_step_1 to null,
                R.string.p2m_gone_device_step_2 to R.string.phone_gone_device_step_2,
                R.string.p2m_gone_device_step_3 to R.string.phone_gone_device_step_3) to R.string.phone_gone_device_note
            PhoneGoneSurvivor.PC_ONLY -> listOf(R.string.phone_gone_pc_step_1 to null,
                R.string.p2m_gone_pc_step_2 to R.string.phone_gone_pc_step_2,
                R.string.p2m_gone_pc_step_3 to R.string.phone_gone_pc_step_3) to R.string.phone_gone_pc_note
            PhoneGoneSurvivor.NOTHING -> listOf(R.string.phone_gone_nothing_step_1 to null,
                R.string.p2m_gone_nothing_step_2 to R.string.phone_gone_nothing_step_2,
                R.string.p2m_gone_nothing_step_3 to R.string.phone_gone_nothing_step_3) to R.string.phone_gone_nothing_note
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            steps.forEachIndexed { index, (step, more) ->
                PhoneGoneStep(index + 1, stringResource(step), more?.let { stringResource(it) })
            }
        }
        Text(stringResource(note), style = MaterialTheme.typography.bodySmall)
        Button(onClick = { onChoose(PhoneGoneRules.next(survivor).firstRunChoice()) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(stringResource(R.string.phone_gone_continue))
        }
    }
}

/** A numbered step: the number in a circle, one short line, and an (i) with the full step when there is more. */
@Composable
private fun PhoneGoneStep(number: Int, text: String, more: String?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Text("$number", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (more != null) InfoButton(SettingsInfo(text, more))
    }
}

/** Devices & sync right after "Only a Windows PC": the PC's side of pairing. */
@Composable
internal fun PairPcAfterPhoneGone() {
    // One line in the banner; the steps are behind (i).
    StatusBanner(kind = StatusKind.INFO, title = stringResource(R.string.phone_gone_pair_pc_title),
        message = stringResource(R.string.sc_pair_pc_short),
        info = SettingsInfo(stringResource(R.string.phone_gone_pair_pc_title), stringResource(R.string.sc_pair_pc_steps)))
}

/** Devices & sync after a restore, until it is dismissed or a device pairs ([PhoneGoneRules.showReconnect]). */
@Composable
internal fun RestoreReconnectNotice(pairedDevices: Int) {
    val context = LocalContext.current
    val state by RestoreReconnectStore.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { RestoreReconnectStore.load(context.applicationContext) } }
    // Once a device is paired, the card has done its job and stays away.
    LaunchedEffect(state.pending, pairedDevices) {
        if (state.loaded && state.pending && pairedDevices > 0) RestoreReconnectStore.done(context.applicationContext)
    }
    if (!state.loaded || !PhoneGoneRules.showReconnect(state.pending, pairedDevices)) return
    // One line in the banner; the steps for each kind of device are behind (i).
    StatusBanner(kind = StatusKind.INFO, title = stringResource(R.string.restore_reconnect_title),
        message = stringResource(R.string.sc_reconnect_short),
        info = SettingsInfo(stringResource(R.string.restore_reconnect_title), stringResource(R.string.sc_reconnect_steps)),
        actionLabel = stringResource(R.string.restore_reconnect_done),
        onAction = { RestoreReconnectStore.done(context.applicationContext) })
}

/** Under a pairing failure where the devices likely couldn't reach each other. */
@Composable
internal fun PairingHotspotHint() {
    val context = LocalContext.current
    StatusBanner(kind = StatusKind.INFO, title = stringResource(R.string.pairing_hotspot_title),
        message = stringResource(R.string.sc_hotspot_text),
        actionLabel = stringResource(R.string.pairing_hotspot_open), onAction = { openHotspotSettings(context) })
}

/** Opens the first Settings screen of [PairingHotspotRules.hotspotScreens] that this phone has. */
private fun openHotspotSettings(context: Context) {
    for (screen in PairingHotspotRules.hotspotScreens) {
        val intent = Intent(screen.action).apply {
            if (screen.packageName != null && screen.className != null) setClassName(screen.packageName, screen.className)
        }
        try {
            context.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // Not on this phone: try the next screen.
        } catch (_: SecurityException) {
            // Present but not open to apps: try the next screen.
        }
    }
}
