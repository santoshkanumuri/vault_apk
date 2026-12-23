package com.privatevault.app

/*
 * The new master password screen after a Recovery Kit unlock (RecoveryKitLockUi.kt) when this device can't set one yet
 * because of its sync group: the way out when the managing device is gone. Only that screen offers it, so only someone
 * whose kit just opened this vault gets it; the lock screen never does. Pure, so JVM tests cover it.
 */

/** The third choice beside Try again and Lock. */
internal enum class KitWayOut {
    /** Nothing to get out of: the new password can be set, or the check still runs. */
    NONE,
    /** Another device manages the group: "I no longer have [name]". */
    NO_LONGER_HAVE,
    /** This device's group waits for something only another device can settle: "Use only this phone". */
    ONLY_THIS_PHONE,
}

internal fun kitWayOut(stage: KitResetStage): KitWayOut = when (stage) {
    KitResetStage.NOT_MANAGING, KitResetStage.SWITCH -> KitWayOut.NO_LONGER_HAVE
    KitResetStage.WAITING -> KitWayOut.ONLY_THIS_PHONE
    KitResetStage.CHECKING, KitResetStage.NEW_PASSWORD -> KitWayOut.NONE
}

/**
 * Whether the way out the person confirmed on [asked] still answers what is [found] once the changes that had arrived
 * were applied. When the group moved on meanwhile (the managing device sent a new password, this device was handed the
 * role, another device manages), nothing is changed and the screen shows what was found instead.
 */
internal fun kitWayOutStillAsked(asked: KitResetView, found: KitResetView): Boolean =
    kitWayOut(asked.stage) != KitWayOut.NONE && asked.stage == found.stage && asked.name == found.name
