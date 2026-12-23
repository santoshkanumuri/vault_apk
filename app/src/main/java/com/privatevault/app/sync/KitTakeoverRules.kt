package com.privatevault.app.sync

/**
 * After a Recovery Kit opened this device's vault and the person said that the managing device is gone, or that only
 * this device counts: what [startOwnGroupAfterRecoveryKit] does, from the signed membership this device holds. Pure.
 */
internal object KitTakeoverRules {
    enum class Step {
        /** Another device manages: mark it as lost, then start this device's own group, in one transaction. */
        LOST_MANAGER,
        /** This device manages, and something its group waits for can't be settled: it starts a separate group. */
        SEPARATE,
        /** The group removed this device: it only finishes leaving. */
        REMOVED,
        /** Nothing left to do: this device is alone already, also when an earlier try stopped after its transaction. */
        ALREADY_ALONE,
    }

    /**
     * [active] are the group's active members and [removed] says that the signed history holds a REMOVE of [self].
     * Throws when [self] was never a member: then this isn't its group to leave.
     */
    fun step(self: String, manager: String, active: Set<String>, removed: Boolean): Step = when {
        self !in active -> { require(removed) { "This device is not in the sync group" }; Step.REMOVED }
        active.size < 2 -> Step.ALREADY_ALONE
        manager == self -> Step.SEPARATE
        else -> Step.LOST_MANAGER
    }
}
