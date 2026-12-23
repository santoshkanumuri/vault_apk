package com.privatevault.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which way out is told, and what the Recovery Kit screen offers, when the managing device is lost. */
class LostManagerRulesTest {
    @Test fun onlyADeviceThatDoesntManageIsToldAWayOut() {
        assertEquals(LostManagerHint.MARK_AS_LOST, lostManagerHint(true, "me", "phone", null))
        assertEquals(LostManagerHint.TAKE_OVER, lostManagerHint(true, "me", "phone", "phone"))
        // A mark for a device that no longer manages doesn't count.
        assertEquals(LostManagerHint.MARK_AS_LOST, lostManagerHint(true, "me", "phone", "older"))
        assertEquals(LostManagerHint.NONE, lostManagerHint(true, "me", "me", null))
        assertEquals(LostManagerHint.NONE, lostManagerHint(false, "me", "phone", null))
        assertEquals(LostManagerHint.NONE, lostManagerHint(true, "me", null, null))
        assertEquals(LostManagerHint.NONE, lostManagerHint(true, null, "phone", null))
    }

    @Test fun addADeviceSaysToMarkItAsLostFirstAndNeverNamesALostDeviceAsTheStart() {
        assertEquals(AddDeviceNote.ASK_MANAGER, addDeviceNote(true, false, LostManagerHint.MARK_AS_LOST))
        assertEquals(AddDeviceNote.NONE, addDeviceNote(true, false, LostManagerHint.TAKE_OVER))
        assertEquals(AddDeviceNote.PLAIN, addDeviceNote(true, false, LostManagerHint.NONE))
        LostManagerHint.entries.forEach {
            assertEquals(AddDeviceNote.NONE, addDeviceNote(true, true, it))
            assertEquals(AddDeviceNote.NONE, addDeviceNote(false, false, it))
        }
    }

    @Test fun aDifferentPasswordIsChangedWhereThisDeviceMayChangeIt() {
        assertEquals(JoinPasswordHelp.CHANGE_HERE, joinPasswordHelp(paired = false, empty = true))
        assertEquals(JoinPasswordHelp.CHANGE_IN_SETTINGS, joinPasswordHelp(paired = false, empty = false))
        assertEquals(JoinPasswordHelp.TAKE_OVER_FIRST, joinPasswordHelp(paired = true, empty = false))
        assertEquals(JoinPasswordHelp.TAKE_OVER_FIRST, joinPasswordHelp(paired = true, empty = true))
    }

    @Test fun theKitScreenOffersAWayOutExactlyWhereItWouldBeStuck() {
        assertEquals(mapOf(
            KitResetStage.CHECKING to KitWayOut.NONE,
            KitResetStage.NEW_PASSWORD to KitWayOut.NONE,
            KitResetStage.SWITCH to KitWayOut.NO_LONGER_HAVE,
            KitResetStage.NOT_MANAGING to KitWayOut.NO_LONGER_HAVE,
            KitResetStage.WAITING to KitWayOut.ONLY_THIS_PHONE,
        ), KitResetStage.entries.associateWith(::kitWayOut))
    }

    @Test fun anAnswerCountsOnlyForTheGroupItWasGivenFor() {
        val asked = KitResetView(KitResetStage.NOT_MANAGING, name = "Pixel", busy = true)
        assertTrue(kitWayOutStillAsked(asked, KitResetView(KitResetStage.NOT_MANAGING, name = "Pixel")))
        // The lost device turns up: its new password arrived meanwhile, or the role moved, here or elsewhere.
        assertFalse(kitWayOutStillAsked(asked, KitResetView(KitResetStage.SWITCH, name = "Pixel")))
        assertFalse(kitWayOutStillAsked(asked, KitResetView(KitResetStage.NOT_MANAGING, name = "Tablet")))
        assertFalse(kitWayOutStillAsked(asked, KitResetView(KitResetStage.NEW_PASSWORD)))
        // Waiting: the reason's words may differ, the choice is the same.
        assertTrue(kitWayOutStillAsked(KitResetView(KitResetStage.WAITING, reason = "a"), KitResetView(KitResetStage.WAITING, reason = "b")))
        // A screen that offers nothing can't be answered.
        assertFalse(kitWayOutStillAsked(KitResetView(KitResetStage.NEW_PASSWORD), KitResetView(KitResetStage.NEW_PASSWORD)))
        assertFalse(kitWayOutStillAsked(KitResetView(KitResetStage.CHECKING), KitResetView(KitResetStage.CHECKING)))
    }

    @Test fun longNamesAreCutInAShortNotice() {
        assertEquals("Pixel 9", shortDeviceName(" Pixel 9 "))
        assertEquals("a".repeat(30), shortDeviceName("a".repeat(30)))
        assertEquals("a".repeat(29) + "…", shortDeviceName("a".repeat(64)))
        val emoji = shortDeviceName("a".repeat(28) + "\uD83D\uDE00\uD83D\uDE00")
        assertFalse(emoji.any { Character.isHighSurrogate(it) })
        assertTrue(emoji.length <= 30)
    }

    /** The refusal to leave is shown only while it stays under 160 characters (VaultViewModel.userMessage). */
    @Test fun theRefusalToLeaveStaysShortEnoughToShow() {
        val text = java.io.File("src/main/res/values/strings_lost.xml").readText()
        fun string(name: String) = Regex("<string name=\"$name\">(.*?)</string>").find(text)!!.groupValues[1].replace("\\'", "'")
        assertTrue(string("lost_leave_refused").replace("%1\$s", shortDeviceName("a".repeat(64))).length < 160)
        assertTrue(string("lost_leave_refused_unnamed").length < 160)
        assertTrue(string("lost_separate_refused").length < 160)
    }

    /**
     * Only a vault that a Recovery Kit just opened reaches the way out: one function opens such a session, after the
     * kit's key opened the vault, the way out needs that session, and only that session's screen calls it.
     */
    @Test fun onlyTheRecoveryKitSessionReachesTheWayOut() {
        val sources = java.io.File("src/main/java").walkTopDown().filter { it.extension == "kt" }.associate { it.name to it.readText() }
        fun users(name: String) = sources.filterValues { name in it }.keys
        assertEquals(setOf("VaultViewModel.kt", "RecoveryKitLockUi.kt"), users("useOnlyThisDeviceAfterKit"))
        assertEquals(setOf("VaultViewModel.kt", "SyncGroupReset.kt", "KitTakeoverRules.kt"), users("startOwnGroupAfterRecoveryKit"))
        val model = sources.getValue("VaultViewModel.kt")
        assertEquals("the class and its one use", 2, Regex("""\bKitResetSession\(""").findAll(model).count())
        assertEquals(1, Regex("""startKitReset\(KitResetSession\(""").findAll(model).count())
        val unlock = model.substringAfter("suspend fun unlockWithRecoveryKit(").substringBefore("private suspend fun kitResetWords(")
        assertTrue("RecoveryKitRules.unlock(" in unlock.substringBefore("startKitReset("))
        val wayOut = model.substringAfter("fun useOnlyThisDeviceAfterKit()").substringBefore("internal fun saveRecoveryKitPassword(")
        assertTrue("needs the session first", wayOut.trimStart(' ', '{', '\r', '\n').startsWith("val session = kitResetSession ?: return"))
        // It neither opens the vault nor touches the key file: the new password does, when it is saved.
        assertFalse("openWithRecoveryKit" in wayOut || "keyManager" in wayOut || "VaultStatus.Unlocked" in wayOut)
    }
}
