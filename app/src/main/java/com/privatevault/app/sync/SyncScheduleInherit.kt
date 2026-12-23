package com.privatevault.app.sync

/**
 * `sync-schedule-v1`: the schedule outlives its managing device. Only the current managing device's change counts
 * ([SyncScheduleRules.current]), so after a handover or a takeover ([startGroupAfterLostManager]) no change counts until
 * the new managing device has written one. Each phone keeps the schedule it last followed ([Seen]); the new managing
 * device signs that one again by itself, once every other active device reads it and no handover is pending.
 *
 * Pure functions only, tested on the JVM. [SyncScheduleSync] reads and writes.
 */
internal object SyncScheduleInherit {
    /**
     * The schedule this phone last followed, in the group of [vaultId]. [setAtMs] is that of the managing device's
     * change it came from, or null when nobody ever chose one ([every] is then the default, and is never signed).
     */
    data class Seen(val vaultId: String, val every: Int, val setAtMs: Long?)

    /**
     * [Seen] as stored. Versions before this rule kept no [setAtMs] (null here): a value other than the default was
     * certainly chosen, at a time that isn't known (0).
     */
    fun stored(vaultId: String?, every: Int, setAtMs: Long?): Seen? {
        if (vaultId.isNullOrBlank() || every !in SyncWindows.EVERY_CHOICES) return null
        val known = setAtMs?.takeIf { it in 0..SyncScheduleRules.MAX_SET_AT_MS }
        return Seen(vaultId, every, known ?: 0L.takeIf { every != SyncScheduleRules.DEFAULT_EVERY })
    }

    /**
     * What this phone kept, when it holds for the group of [vaultId]: seen in that group, or, on the device that started
     * it ([manages]), in the group it came from ([cameFrom], saved in the same transaction that starts the new group). A
     * device that joins a group drops what it kept: the group's own schedule counts.
     */
    fun keptFor(vaultId: String, manages: Boolean, cameFrom: String?, seen: Seen?): Seen? = seen?.takeIf {
        it.vaultId == vaultId || manages && cameFrom != null && it.vaultId == cameFrom
    }

    /**
     * [every] is what this phone follows and [setAtMs] when it was chosen (null: never). [owed]: this phone manages the
     * group and still has to sign that value itself ([mayWrite]).
     */
    data class Following(val every: Int, val setAtMs: Long?, val owed: Boolean)

    /**
     * [current] is the managing device's change that counts, or null. [kept] ([keptFor]) stands in while there is none.
     * On the managing device itself, a later choice it followed wins over an older change of its own: the role went to
     * another device and came back, and that device's choice in between must not be undone.
     */
    fun follow(manages: Boolean, current: SyncScheduleRules.Schedule?, kept: Seen?): Following {
        val inherited = kept?.setAtMs
        if (kept != null && inherited != null && manages && (current == null || current.setAtMs < inherited))
            return Following(kept.every, inherited, owed = true)
        if (current != null) return Following(current.everyWindows, current.setAtMs, owed = false)
        return Following(kept?.every ?: SyncScheduleRules.DEFAULT_EVERY, inherited, owed = false)
    }

    /**
     * What to store after [following] was read at [nowMs]. A choice from a clock that runs ahead, or with a made-up time,
     * is stored with the time this phone saw it: taken over as it is, it would leave no later time for the choices this
     * phone makes once it manages ([SyncScheduleRules.nextSetAt]). [before] (what is stored now) stays when it says the
     * same already, so reading again changes nothing.
     */
    fun toStore(vaultId: String, following: Following, before: Seen?, nowMs: Long): Seen {
        val chosen = following.setAtMs
        if (chosen == null || chosen <= nowMs) return Seen(vaultId, following.every, chosen)
        val same = before?.takeIf { it.vaultId == vaultId && it.every == following.every && it.setAtMs != null }
        return same ?: Seen(vaultId, following.every, nowMs.coerceAtLeast(0))
    }

    /**
     * Whether the managing device writes the value it owes ([Following.owed]) now: no handover is pending
     * ([transferPending]), and it has other active members ([otherActive], by device ID), all of which announced that
     * they read the change ([announced], as in [SyncScheduleRules.devicesWithoutFeature]; null when that isn't known).
     * Until then it only keeps the value and asks again later.
     */
    fun mayWrite(owed: Boolean, transferPending: Boolean, otherActive: List<String>,
        announced: Map<String, List<String>>?): Boolean = owed && !transferPending && otherActive.isNotEmpty() &&
        announced != null && SyncScheduleRules.devicesWithoutFeature(otherActive, announced).isEmpty()
}
