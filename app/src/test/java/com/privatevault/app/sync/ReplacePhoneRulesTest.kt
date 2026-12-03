package com.privatevault.app.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** SYNC-2 part 4: when "Replace this phone" shows, on which phone, and which steps read as done. */
class ReplacePhoneRulesTest {
    private val old = "old-phone"
    private val new = "new-phone"
    private val tablet = "tablet"
    private val pc = "pc"

    private fun device(id: String, sequence: Long, canManage: Boolean = true, active: Boolean = true) =
        ReplaceDevice(id, id.replace('-', ' '), canManage, active, sequence)

    private fun facts(local: String?, manager: String?, devices: List<ReplaceDevice>, pending: String? = null,
        accepted: Boolean = false, last: ReplaceTransfer? = null, driveSync: Boolean = false, backup: Boolean = false,
        watch: Boolean = false, localActive: Boolean = local != null) =
        ReplaceFacts(local, localActive, manager, devices, pending, accepted, last, driveSync, backup, watch)

    private fun ReplacePlan.state(step: ReplaceStep) = steps.single { it.step == step }.state

    @Test fun theManagingDeviceOffersTheChecklistOnlyWhenOpened() {
        val plan = ReplacePhoneRules.plan(facts(old, old, listOf(device(pc, 2, canManage = false))), null)!!
        assertEquals(ReplaceRole.OLD_PHONE, plan.role)
        assertFalse(plan.automatic)
        assertNull("a PC can't be the new phone", plan.otherPhone)
        assertEquals(ReplaceStepState.PENDING, plan.state(ReplaceStep.PAIR))
        assertEquals(ReplaceHandoff.NOT_OFFERED, plan.handoff)
    }

    @Test fun aPhoneThatIsNotPairedYetCanStartToo() {
        val plan = ReplacePhoneRules.plan(facts(null, null, emptyList()), null)!!
        assertEquals(ReplaceRole.OLD_PHONE, plan.role)
        assertEquals(ReplaceStepState.PENDING, plan.state(ReplaceStep.PAIR))
    }

    @Test fun aDeviceThatDoesNotManageHasNoChecklistWithoutAHandoff() {
        assertNull(ReplacePhoneRules.plan(facts(tablet, old, listOf(device(old, 1))), null))
    }

    @Test fun theNewestPhoneOrTabletIsTheLikelyNewPhone() {
        val plan = ReplacePhoneRules.plan(facts(old, old, listOf(device(tablet, 2), device(new, 4),
            device(pc, 5, canManage = false), device("gone", 6, active = false))), null)!!
        assertEquals(new, plan.otherPhone?.id)
        assertEquals(ReplaceStepState.DONE, plan.state(ReplaceStep.PAIR))
        assertEquals(ReplaceStepState.PENDING, plan.state(ReplaceStep.MANAGE))
    }

    @Test fun duringTheHandoffBothPhonesShowTheChecklist() {
        val devicesOnOld = listOf(device(new, 3))
        val onOld = ReplacePhoneRules.plan(facts(old, old, devicesOnOld, pending = new), null)!!
        assertEquals(ReplaceRole.OLD_PHONE, onOld.role)
        assertTrue(onOld.automatic)
        assertEquals(ReplaceHandoff.OFFERED, onOld.handoff)
        assertEquals(new, onOld.otherPhone?.id)
        assertEquals("old-phone>new-phone", onOld.hideKey)

        val onNew = ReplacePhoneRules.plan(facts(new, old, listOf(device(old, 1)), pending = new, accepted = true), null)!!
        assertEquals(ReplaceRole.NEW_PHONE, onNew.role)
        assertEquals(ReplaceHandoff.ACCEPTED, onNew.handoff)
        assertEquals(old, onNew.otherPhone?.id)
        assertEquals(ReplaceStepState.DONE, onNew.state(ReplaceStep.PAIR))
        assertEquals(ReplaceStepState.PENDING, onNew.state(ReplaceStep.MANAGE))

        assertNull("a third device", ReplacePhoneRules.plan(facts(tablet, old, listOf(device(old, 1), device(new, 3)), pending = new), null))
    }

    @Test fun afterTheHandoffTheOldPhoneStillHasToLeave() {
        val last = ReplaceTransfer(old, new)
        val onOld = ReplacePhoneRules.plan(facts(old, new, listOf(device(new, 3)), last = last), null)!!
        assertEquals(ReplaceRole.OLD_PHONE, onOld.role)
        assertEquals(ReplaceStepState.DONE, onOld.state(ReplaceStep.MANAGE))
        assertEquals(ReplaceStepState.PENDING, onOld.state(ReplaceStep.LEAVE))
        assertTrue(onOld.steps.single { it.step == ReplaceStep.LEAVE }.onThisPhone)

        val onNew = ReplacePhoneRules.plan(facts(new, new, listOf(device(old, 1)), last = last), null)!!
        assertEquals(ReplaceRole.NEW_PHONE, onNew.role)
        assertTrue(onNew.automatic)
        assertFalse(onNew.steps.single { it.step == ReplaceStep.LEAVE }.onThisPhone)
    }

    @Test fun onceTheOldPhoneLeftTheNewPhoneOnlyOffersItsOwnChecklist() {
        val plan = ReplacePhoneRules.plan(facts(new, new, listOf(device(old, 1, active = false)),
            last = ReplaceTransfer(old, new)), null)!!
        assertFalse(plan.automatic)
        assertEquals(ReplaceRole.OLD_PHONE, plan.role)
    }

    @Test fun theNewPhonesOwnStepsComeFromItsOwnSettings() {
        val last = ReplaceTransfer(old, new)
        val none = ReplacePhoneRules.plan(facts(new, new, listOf(device(old, 1)), last = last), null)!!
        listOf(ReplaceStep.DRIVE_SYNC, ReplaceStep.DRIVE_BACKUP, ReplaceStep.WATCH).forEach {
            assertEquals(it.name, ReplaceStepState.PENDING, none.state(it))
        }
        val all = ReplacePhoneRules.plan(facts(new, new, listOf(device(old, 1)), last = last,
            driveSync = true, backup = true, watch = true), null)!!
        listOf(ReplaceStep.DRIVE_SYNC, ReplaceStep.DRIVE_BACKUP, ReplaceStep.WATCH).forEach {
            assertEquals(it.name, ReplaceStepState.DONE, all.state(it))
        }
    }

    @Test fun theOldPhoneDoesNotGuessTheNewPhonesSettings() {
        // The old phone's own Drive and watch settings say nothing about the new phone's.
        val plan = ReplacePhoneRules.plan(facts(old, old, listOf(device(new, 3)), pending = new,
            driveSync = true, backup = true, watch = true), null)!!
        listOf(ReplaceStep.DRIVE_SYNC, ReplaceStep.DRIVE_BACKUP, ReplaceStep.WATCH).forEach {
            assertEquals(it.name, ReplaceStepState.UNKNOWN, plan.state(it))
            assertFalse(plan.steps.single { status -> status.step == it }.onThisPhone)
        }
    }

    @Test fun hidingAHandoffThatWasNotAReplacementStopsIt() {
        val last = ReplaceTransfer(old, tablet)
        val key = ReplacePhoneRules.hideKey(old, tablet)
        assertNull("the old device", ReplacePhoneRules.plan(facts(old, tablet, listOf(device(tablet, 2)), last = last), key))
        val onTablet = ReplacePhoneRules.plan(facts(tablet, tablet, listOf(device(old, 1)), last = last), key)!!
        assertFalse("the manager is back to the closed card", onTablet.automatic)
        assertNull(ReplacePhoneRules.plan(facts(old, old, listOf(device(tablet, 2)), pending = tablet), key))
        assertTrue("another handoff shows again", ReplacePhoneRules.plan(facts(old, old,
            listOf(device(tablet, 2), device(new, 3)), pending = new), key)!!.automatic)
    }

    @Test fun anOlderHandoffDoesNotCount() {
        // old handed the role to the tablet, and the tablet later to the new phone: the old device isn't being replaced.
        assertNull(ReplacePhoneRules.plan(facts(old, new, listOf(device(tablet, 2), device(new, 3)),
            last = ReplaceTransfer(tablet, new)), null))
    }

    @Test fun aDeviceOutsideTheGroupShowsNoHandoff() {
        assertNull(ReplacePhoneRules.plan(facts(old, new, listOf(device(new, 3)), last = ReplaceTransfer(old, new),
            localActive = false), null))
    }
}
