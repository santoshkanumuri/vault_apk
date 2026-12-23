package com.privatevault.app.sync

/**
 * Item types (an entry's `type`, a folder's `folderType`) across app versions. Shared with Windows
 * (`item_types.rs`).
 *
 * - An item of a type this version doesn't know is set aside, never refused: its change joins its
 *   author's chain unapplied, so that device's later changes still apply here; it is kept as it came,
 *   isn't shown, and applies after an update to a version that knows the type (`IncomingResult.DEFERRED`).
 *   A backup or a pairing copy keeps such items too ([com.privatevault.app.backup.SetAsideBackup]).
 *   Released builds before this one refused such a change and held back that device's later changes.
 * - Each device announces the item types it reads beyond [BASE] as sync features ([FEATURES]). A build
 *   offers a newer type only while every other active device announced it ([devicesWithout]).
 *
 * Pure Kotlin, so the rules are unit-tested on the JVM.
 */
internal object ItemTypes {
    /** This build sets aside items of an unknown type instead of refusing them. */
    const val UNKNOWN_TYPES_FEATURE = "unknown-types-v1"

    /** The types every Nuvori version reads. */
    val BASE: Set<String> = setOf("CARD", "QUESTION", "PASSWORD", "NOTE", "AUTHENTICATOR", "AUTOFILL")

    /** Newer item types, each with the sync feature a device announces when it reads that type. */
    val FEATURES: Map<String, String> = mapOf("PASS" to "wallet-passes-v1", "PIN" to "pins-v1")

    /** What this build announces about item types (part of `SyncFeatures.ANNOUNCED`). */
    val ANNOUNCED: List<String> get() = listOf(UNKNOWN_TYPES_FEATURE) + FEATURES.values.sorted()

    private val TOKEN = Regex("[A-Z][A-Z0-9_]{0,31}")

    /** A type name a newer version could have written: set aside when unknown. Anything else is invalid. */
    fun isWellFormed(type: String?): Boolean = type != null && TOKEN.matches(type)

    /** True for a well-formed type that [known] doesn't hold: the item is set aside here. */
    fun isSetAside(type: String?, known: Set<String>): Boolean = isWellFormed(type) && type !in known

    /**
     * The other active devices (by ID) that did not announce they read [type]. Empty when every device
     * reads it, so this device may add items of that type. A [BASE] type is read everywhere; a type
     * without a feature is read nowhere else.
     */
    fun devicesWithout(type: String, otherActiveDeviceIds: Collection<String>,
        announcedBy: Map<String, List<String>>): List<String> {
        if (type in BASE) return emptyList()
        val feature = FEATURES[type] ?: return otherActiveDeviceIds.toList()
        return otherActiveDeviceIds.filter { feature !in announcedBy[it].orEmpty() }
    }

    /** "Do all my devices support [type]": true when [devicesWithout] is empty. Alone (no other device) it is true. */
    fun allDevicesSupport(type: String, otherActiveDeviceIds: Collection<String>,
        announcedBy: Map<String, List<String>>): Boolean = devicesWithout(type, otherActiveDeviceIds, announcedBy).isEmpty()
}
