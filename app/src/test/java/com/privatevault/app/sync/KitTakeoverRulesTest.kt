package com.privatevault.app.sync

import com.privatevault.app.sync.KitTakeoverRules.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a device does with its old group after a Recovery Kit unlock, once the person said it goes on alone. */
class KitTakeoverRulesTest {
    @Test fun anotherDeviceManages() =
        assertEquals(Step.LOST_MANAGER, KitTakeoverRules.step("me", "lost", setOf("me", "lost"), removed = false))

    @Test fun thisDeviceManagesAndWaits() =
        assertEquals(Step.SEPARATE, KitTakeoverRules.step("me", "me", setOf("me", "tablet", "pc"), removed = false))

    @Test fun aRemovedDeviceOnlyFinishesLeaving() =
        assertEquals(Step.REMOVED, KitTakeoverRules.step("me", "manager", setOf("manager", "tablet"), removed = true))

    @Test fun runningItAgainAfterAStopChangesNothing() =
        assertEquals(Step.ALREADY_ALONE, KitTakeoverRules.step("me", "me", setOf("me"), removed = false))

    @Test fun aGroupThisDeviceWasNeverInIsLeftAlone() =
        assertTrue(runCatching { KitTakeoverRules.step("me", "other", setOf("other", "tablet"), removed = false) }.isFailure)
}
