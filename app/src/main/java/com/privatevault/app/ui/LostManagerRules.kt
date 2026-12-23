package com.privatevault.app

/*
 * The managing device is lost: which way out a text tells, wherever only that device can do something. Pure, so JVM
 * tests cover it; the words and the screens are in LostManagerUi.kt and strings_lost.xml.
 */

internal enum class LostManagerHint {
    /** This device manages, or isn't paired: nothing to tell. */
    NONE,
    /** Another device manages: "Lost [name]? Mark it as lost, then make this the managing device." */
    MARK_AS_LOST,
    /** It is marked as lost here already: only making this the managing device is left. */
    TAKE_OVER,
}

/** [managerId] and [lostId] are device IDs, null when unknown and when none is marked as lost. */
internal fun lostManagerHint(paired: Boolean, selfId: String?, managerId: String?, lostId: String?): LostManagerHint = when {
    !paired || selfId == null || managerId == null || managerId == selfId -> LostManagerHint.NONE
    lostId == managerId -> LostManagerHint.TAKE_OVER
    else -> LostManagerHint.MARK_AS_LOST
}

/** What Add a device says when this device can't create a QR ([paired], and it can't host). */
internal enum class AddDeviceNote {
    NONE,
    /** Another device manages: start there; if it is lost, mark it as lost first, with a row that does it. */
    ASK_MANAGER,
    /** This device manages but a handover is pending: pairing starts from the device that manages, as before. */
    PLAIN,
}

internal fun addDeviceNote(paired: Boolean, canHost: Boolean, hint: LostManagerHint): AddDeviceNote = when {
    !paired || canHost -> AddDeviceNote.NONE
    hint == LostManagerHint.MARK_AS_LOST -> AddDeviceNote.ASK_MANAGER
    // Marked as lost: naming the lost device as the place to start would be wrong. Scan QR is offered instead.
    hint == LostManagerHint.TAKE_OVER -> AddDeviceNote.NONE
    else -> AddDeviceNote.PLAIN
}

/** Where a device that wants to join, but has another master password than the managing device, can change it. */
internal enum class JoinPasswordHelp {
    /** An empty vault that isn't paired: right in the join dialog. */
    CHANGE_HERE,
    /** It has items and is alone: Settings > Lock & unlock. */
    CHANGE_IN_SETTINGS,
    /** It is still in the lost device's group, where only the managing device changes the password. */
    TAKE_OVER_FIRST,
}

internal fun joinPasswordHelp(paired: Boolean, empty: Boolean): JoinPasswordHelp = when {
    paired -> JoinPasswordHelp.TAKE_OVER_FIRST
    empty -> JoinPasswordHelp.CHANGE_HERE
    else -> JoinPasswordHelp.CHANGE_IN_SETTINGS
}

/** A device name inside a sentence that must stay short (a notice drops longer ones): at most 30 characters. */
internal fun shortDeviceName(name: String): String = name.trim().let {
    if (it.length <= 30) it else {
        // Not between the two halves of an emoji.
        val end = if (Character.isHighSurrogate(it[28])) 28 else 29
        it.substring(0, end).trimEnd() + "…"
    }
}
