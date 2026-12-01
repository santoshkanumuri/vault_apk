package com.privatevault.app.sync

/**
 * "Mark ‹phone› as lost" on the managing device's card in Devices & sync. Only the managing device
 * can remove a device, so a device that doesn't manage the group never gets Remove on the managing
 * device's card. Once the managing device has been silent for more than [SILENT_AFTER_MS] (no Wi-Fi
 * contact and no Google Drive progress report, [LockedSyncStore.recordPeerContact] and
 * [LockedSyncStore.recordPeerSeen]), its card offers the existing Mark as lost flow there instead.
 *
 * A managing device this device has never heard from (time 0) doesn't count as silent, so a device
 * that just paired never sees it. Leave the group still offers Mark as lost at any time. Display
 * only: nothing is marked until the user confirms, and the user can undo it.
 */
internal object SilentManagerRules {
    /** More than 7 days without contact. */
    const val SILENT_AFTER_MS = 7L * 24 * 60 * 60 * 1000

    /** True when [lastSeen] (0 = never) is more than [SILENT_AFTER_MS] before [now]. A time after [now] isn't silent. */
    fun silent(lastSeen: Long, now: Long): Boolean = lastSeen > 0L && now - lastSeen > SILENT_AFTER_MS

    /**
     * True when the card of [deviceId] offers Mark as lost: it is the managing device, this device
     * ([localDeviceId]) is not, the managing device isn't marked as lost yet ([markedLost]), and it is
     * [silent] by the later of its last contact and its last exchange.
     */
    fun offerMarkLost(deviceId: String, localDeviceId: String?, managerDeviceId: String?, markedLost: Boolean,
        lastContact: Long, lastExchange: Long, now: Long): Boolean =
        managerDeviceId != null && deviceId == managerDeviceId && localDeviceId != null &&
            localDeviceId != managerDeviceId && !markedLost && silent(maxOf(lastContact, lastExchange), now)
}
