package com.privatevault.app.sync

import java.time.Instant
import java.time.ZoneId

/**
 * What the Wi-Fi sync settings say about background checks ([SyncWindowScheduler]) in the Google Play build: when the
 * next one is, how the last one went, and a note when the clock isn't set automatically. Plain text without Android,
 * so it is tested on the JVM; the times come in already formatted the way the phone shows times (12 or 24 hours).
 * Nuvori for Windows says the same things in the same words where it can (src/strings.ts, `syncWindowText`).
 */
internal object SyncWindowStatusText {
    /** "Next background check at 3:47 PM, on Wi-Fi." When alarms can come late, "about" in place of "at". */
    fun nextCheck(time: String, exact: Boolean): String =
        "Next background check ${if (exact) "at" else "about"} $time, on Wi-Fi."

    /**
     * Shown in place of [nextCheck] on a Wi-Fi where background windows are skipped: no paired device proved itself
     * here yet ([KnownSyncNetworks]).
     */
    const val UNKNOWN_NETWORK =
        "Background checks start on this Wi-Fi after your devices sync here once. Open Nuvori near your other device or tap Sync now."

    /**
     * The line about the next check: [nextCheck] where the window will run or the phone is off Wi-Fi (the line already
     * says "on Wi-Fi"), [UNKNOWN_NETWORK] on a network where windows are skipped, nothing when no check is set.
     */
    fun nextLine(time: String?, exact: Boolean, run: KnownSyncNetworks.WindowRun): String? = when {
        time == null -> null
        run == KnownSyncNetworks.WindowRun.UNKNOWN_NETWORK -> UNKNOWN_NETWORK
        else -> nextCheck(time, exact)
    }

    /** "Last background check 3:32 PM, reached Office PC." or "..., no device answered." */
    fun lastCheck(time: String, reachedNames: List<String>): String =
        "Last background check $time, " +
            if (reachedNames.isEmpty()) "no device answered." else "reached ${joinNames(reachedNames)}."

    const val CLOCK_WARNING =
        "Turn on Set time automatically in Android settings so background checks line up with your other devices."
    const val CLOCK_ACTION = "Open Date & time"

    /** One name, two joined with "and", or the first and how many others. */
    fun joinNames(names: List<String>): String = when (names.size) {
        0 -> ""
        1 -> names[0]
        2 -> "${names[0]} and ${names[1]}"
        else -> "${names[0]} and ${names.size - 1} other devices"
    }

    /**
     * The names of the devices a check reached, in the order recorded. A device that is no longer known (removed since)
     * is "a device", once.
     */
    fun reachedNames(deviceIds: List<String>, nameOf: (String) -> String?): List<String> {
        val names = deviceIds.map { id -> nameOf(id)?.trim()?.takeIf { it.isNotEmpty() } ?: UNKNOWN }
        return names.filter { it != UNKNOWN }.distinct() + listOfNotNull(UNKNOWN.takeIf { it in names })
    }

    private const val UNKNOWN = "a device"

    /** True when [atMs] is on the same calendar day as [nowMs] in [zone]: then the time alone says when. */
    fun sameDay(atMs: Long, nowMs: Long, zone: ZoneId): Boolean =
        Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate() == Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()

    /** The devices a check reached, as kept in preferences: device IDs, one per line. */
    fun encodeReached(deviceIds: Collection<String>): String =
        deviceIds.map { it.trim() }.filter { it.isNotEmpty() && '\n' !in it }.distinct().joinToString("\n")

    fun decodeReached(stored: String?): List<String> =
        stored.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}
