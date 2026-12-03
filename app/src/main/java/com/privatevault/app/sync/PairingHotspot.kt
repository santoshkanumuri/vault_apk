package com.privatevault.app.sync

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException

/*
 * SYNC-6a: when pairing can't connect, the failure suggests a phone's hotspot. Guest, hotel and
 * office Wi-Fi often stop devices from reaching each other; a hotspot is a network the person
 * controls, and pairing already picks the hotspot's route ("Wi-Fi and hotspot connections" in
 * PERSONAL-DEVICE-SYNC.md). Pure, so the unit tests cover it.
 */

/** One Settings screen to try: an [action], and for an explicit screen its [packageName] and [className]. */
internal data class SettingsScreen(val action: String, val packageName: String? = null, val className: String? = null)

internal object PairingHotspotRules {
    /**
     * True when the devices most likely couldn't reach each other: the connection timed out (a
     * timeout while connecting arrives wrapped, with the timeout as its cause), had no route, or
     * failed for a reason other than a refusal (a refusal means the other device answered); or the
     * device showing the QR waited out its two minutes with nobody connecting.
     */
    fun suggest(failure: Throwable, stage: String): Boolean = when {
        failure is SocketTimeoutException -> stage == "offering"
        failure is NoRouteToHostException -> true
        failure is ConnectException -> failure.message?.contains("ECONNREFUSED") != true
        failure is IOException && failure.cause is SocketTimeoutException -> stage == "connecting"
        failure is IllegalArgumentException && failure.message == "Pairing expired" -> stage == "offering"
        else -> false
    }

    /**
     * Where "Open hotspot settings" goes, first that opens wins. Android has no public action for the
     * hotspot screen: `android.settings.TETHER_SETTINGS` is a system API since Android 11, so it is
     * written out, and AOSP's exported `TetherSettings` screen covers Android 10 and builds that don't
     * answer the action. Then the network page that lists Hotspot and tethering on most phones, and
     * Wi-Fi settings last.
     */
    val hotspotScreens: List<SettingsScreen> = listOf(
        SettingsScreen("android.settings.TETHER_SETTINGS"),
        SettingsScreen("android.intent.action.MAIN", "com.android.settings", "com.android.settings.TetherSettings"),
        SettingsScreen("android.settings.WIRELESS_SETTINGS"),
        SettingsScreen("android.settings.WIFI_SETTINGS"),
    )
}
