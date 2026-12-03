package com.privatevault.app.sync

/*
 * SYNC-2 part 4: "Replace this phone" in Devices & sync. A checklist for moving to a new phone: pair
 * it, hand it the managing role, set up Google Drive sync, Drive backup and the watch on it, then
 * leave and empty the old phone. Every step reads state the devices already have (the signed
 * membership history, and each phone's own Drive and watch settings), so nothing new syncs: a step
 * that happens on the other phone shows as "on <phone>" until this phone can see its result. Pure,
 * so the unit tests cover it.
 */

/** Which side of the move this phone is on. */
internal enum class ReplaceRole { OLD_PHONE, NEW_PHONE }

internal enum class ReplaceStep { PAIR, MANAGE, DRIVE_SYNC, DRIVE_BACKUP, WATCH, LEAVE }

/** [UNKNOWN]: the step happens on the other phone, which doesn't share whether it's done. */
internal enum class ReplaceStepState { DONE, PENDING, UNKNOWN }

/** Where the handoff of the managing role stands. */
internal enum class ReplaceHandoff { NOT_OFFERED, OFFERED, ACCEPTED, DONE }

/** One step, and whether it is done on this phone ([onThisPhone]) or on the other one. */
internal data class ReplaceStepStatus(val step: ReplaceStep, val state: ReplaceStepState, val onThisPhone: Boolean)

/** Another member of the group. [canManage]: an active Android phone or tablet that can take the managing role. */
internal data class ReplaceDevice(val id: String, val name: String, val canManage: Boolean, val active: Boolean,
    val addedSequence: Long)

/** A completed handoff of the managing role in the membership history: [fromId] handed it to [toId]. */
internal data class ReplaceTransfer(val fromId: String, val toId: String)

/**
 * What this phone knows. [localId] and [localActive] are null and false before the first pairing;
 * [devices] are the other members in any status; [pendingTargetId] and [transferAccepted] are the
 * handoff under way; [lastTransfer] is the newest completed one. The last three are this phone's own settings.
 */
internal data class ReplaceFacts(
    val localId: String?,
    val localActive: Boolean,
    val managerId: String?,
    val devices: List<ReplaceDevice>,
    val pendingTargetId: String?,
    val transferAccepted: Boolean,
    val lastTransfer: ReplaceTransfer?,
    val driveSyncOn: Boolean,
    val driveBackupOn: Boolean,
    val watchOn: Boolean,
)

/**
 * The checklist for this phone. [otherPhone] is the new phone on the old one (null until one is
 * paired) and the old phone on the new one. [automatic]: shown without being opened, because a
 * handoff is under way or the old phone hasn't left yet; [hideKey] is what Hide remembers then.
 */
internal data class ReplacePlan(val role: ReplaceRole, val otherPhone: ReplaceDevice?, val handoff: ReplaceHandoff,
    val steps: List<ReplaceStepStatus>, val automatic: Boolean, val hideKey: String?)

internal object ReplacePhoneRules {
    fun hideKey(oldId: String, newId: String) = "$oldId>$newId"

    /**
     * The checklist this phone shows, or null for none. [hiddenKey] is the handoff whose checklist
     * the person hid here: a handoff that wasn't a phone replacement (the role moved to a tablet
     * that stays) doesn't keep asking the old device to leave.
     */
    fun plan(facts: ReplaceFacts, hiddenKey: String?): ReplacePlan? {
        val local = facts.localId
        val active = facts.devices.filter { it.active }
        val solo = facts.managerId == null && active.isEmpty()
        val isManager = solo || (local != null && facts.localActive && facts.managerId == local)
        fun device(id: String?) = facts.devices.firstOrNull { it.id == id }

        // 1. A handoff under way: the managing device is the old phone, the one it offered the role to is the new one.
        val target = facts.pendingTargetId
        if (target != null) {
            val manager = facts.managerId ?: return null
            val key = hideKey(manager, target)
            if (key == hiddenKey || !facts.localActive) return null
            val handoff = if (facts.transferAccepted) ReplaceHandoff.ACCEPTED else ReplaceHandoff.OFFERED
            return when (local) {
                manager -> build(ReplaceRole.OLD_PHONE, device(target), handoff, facts, automatic = true, key)
                target -> build(ReplaceRole.NEW_PHONE, device(manager), handoff, facts, automatic = true, key)
                else -> null
            }
        }
        // 2. The handoff is done, and the old phone is still in the group: it has to leave and empty last.
        val last = facts.lastTransfer
        if (last != null && last.toId == facts.managerId && facts.localActive && hideKey(last.fromId, last.toId) != hiddenKey) {
            val key = hideKey(last.fromId, last.toId)
            if (local == last.fromId)
                return build(ReplaceRole.OLD_PHONE, device(last.toId), ReplaceHandoff.DONE, facts, automatic = true, key)
            if (local == last.toId && active.any { it.id == last.fromId })
                return build(ReplaceRole.NEW_PHONE, device(last.fromId), ReplaceHandoff.DONE, facts, automatic = true, key)
        }
        // 3. Otherwise the managing device (or a phone not paired yet) offers the checklist when opened.
        // The newest phone or tablet that can manage is the likely new phone; Managing role lists them all.
        if (!isManager) return null
        val newest = active.filter { it.canManage }.maxByOrNull { it.addedSequence }
        return build(ReplaceRole.OLD_PHONE, newest, ReplaceHandoff.NOT_OFFERED, facts, automatic = false, null)
    }

    private fun build(role: ReplaceRole, other: ReplaceDevice?, handoff: ReplaceHandoff, facts: ReplaceFacts,
        automatic: Boolean, key: String?): ReplacePlan {
        fun state(done: Boolean) = if (done) ReplaceStepState.DONE else ReplaceStepState.PENDING
        val managed = state(handoff == ReplaceHandoff.DONE)
        val steps = when (role) {
            ReplaceRole.OLD_PHONE -> listOf(
                ReplaceStepStatus(ReplaceStep.PAIR, state(other != null), onThisPhone = true),
                ReplaceStepStatus(ReplaceStep.MANAGE, managed, onThisPhone = true),
                ReplaceStepStatus(ReplaceStep.DRIVE_SYNC, ReplaceStepState.UNKNOWN, onThisPhone = false),
                ReplaceStepStatus(ReplaceStep.DRIVE_BACKUP, ReplaceStepState.UNKNOWN, onThisPhone = false),
                ReplaceStepStatus(ReplaceStep.WATCH, ReplaceStepState.UNKNOWN, onThisPhone = false),
                // Shown only while this phone is still in the group, so leaving is always still to do.
                ReplaceStepStatus(ReplaceStep.LEAVE, ReplaceStepState.PENDING, onThisPhone = true),
            )
            ReplaceRole.NEW_PHONE -> listOf(
                ReplaceStepStatus(ReplaceStep.PAIR, ReplaceStepState.DONE, onThisPhone = true),
                ReplaceStepStatus(ReplaceStep.MANAGE, managed, onThisPhone = true),
                ReplaceStepStatus(ReplaceStep.DRIVE_SYNC, state(facts.driveSyncOn), onThisPhone = true),
                ReplaceStepStatus(ReplaceStep.DRIVE_BACKUP, state(facts.driveBackupOn), onThisPhone = true),
                ReplaceStepStatus(ReplaceStep.WATCH, state(facts.watchOn), onThisPhone = true),
                // Shown only while the old phone is still in the group (once it leaves, the checklist is done).
                ReplaceStepStatus(ReplaceStep.LEAVE, ReplaceStepState.PENDING, onThisPhone = false),
            )
        }
        return ReplacePlan(role, other, handoff, steps, automatic, key)
    }
}
