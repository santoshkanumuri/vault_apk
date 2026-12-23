package com.privatevault.app.drafts

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A draft kept at a lock is never written over, or deleted with a newer one, before its owner answered for it. */
class KeptDraftTest {
    @get:Rule val folder = TemporaryFolder()
    private val login = byteArrayOf(1, 2, 3)
    private val code = byteArrayOf(9, 9)

    private fun store() = KeptDraft(SealedDraftFile(folder.root))
    private fun onDisk() = SealedDraftFile(folder.root).read()

    @Test fun aDraftKeptAtLockIsFoundAfterUnlock() {
        val kept = store()
        assertTrue(kept.keep(login, asCopy = false)); kept.locked()
        assertTrue(kept.waiting)
        assertArrayEquals(login, kept.find())
        assertTrue(kept.waiting)
        kept.forget()
        assertFalse(kept.waiting)
        assertNull(kept.find())
        assertNull(onDisk())
    }

    @Test fun addCodeOpenedBeforeTheCheckCantReplaceAKeptDraft() {
        // The setup link case: locked with a login draft, unlocked, another editor open before the draft was looked for.
        val kept = store()
        kept.keep(login, asCopy = false); kept.locked()
        // The app goes to the background and comes back.
        assertFalse(kept.keep(code, asCopy = true))
        kept.dropCopy()
        assertArrayEquals(login, onDisk())
        // It locks before the check ran.
        assertFalse(kept.keep(code, asCopy = false)); kept.locked()
        assertArrayEquals(login, kept.find())
    }

    @Test fun anUnansweredOfferSurvivesBackgroundAndLock() {
        val kept = store()
        kept.keep(login, asCopy = false); kept.locked()
        assertArrayEquals(login, kept.find())
        assertFalse(kept.keep(code, asCopy = true)); kept.dropCopy()
        assertFalse(kept.keep(code, asCopy = false)); kept.locked()
        assertArrayEquals(login, kept.find())
        assertArrayEquals(login, onDisk())
    }

    @Test fun theSameHoldsForAFileLeftByAnEarlierRun() {
        store().keep(login, asCopy = true)
        // Android closed the app: a new run knows only the file.
        val kept = store()
        assertTrue(kept.waiting)
        assertFalse(kept.keep(code, asCopy = true)); kept.dropCopy()
        assertArrayEquals(login, kept.find())
    }

    @Test fun onceAnsweredANewDraftIsKept() {
        val kept = store()
        kept.keep(login, asCopy = false); kept.locked(); kept.find(); kept.forget()
        assertTrue(kept.keep(code, asCopy = false)); kept.locked()
        assertArrayEquals(code, kept.find())
    }

    @Test fun aBackgroundCopyIsReplacedByTheLockAndIsNeverOfferedOverItsOwnEditor() {
        val kept = store()
        // Unlocked, nothing kept, and the app leaves before the check finished.
        assertTrue(kept.keep(code, asCopy = true))
        assertNull(kept.find())
        assertFalse(kept.waiting)
        kept.dropCopy()
        assertNull(onDisk())
        assertTrue(kept.keep(code, asCopy = true))
        assertTrue(kept.keep(login, asCopy = false)); kept.locked()
        assertArrayEquals(login, kept.find())
    }
}
