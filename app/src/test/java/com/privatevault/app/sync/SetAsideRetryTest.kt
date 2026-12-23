package com.privatevault.app.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SetAsideRetryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun changesSetAsideAreTriedAgainOncePerAppVersion() {
        val marker = File(folder.root, "sync/retried")
        val first = SetAsideRetry(marker, 85)
        assertTrue("an update from a version without the marker", first.due())
        first.markDone()
        assertFalse(first.due())
        assertFalse("another start of the same version", SetAsideRetry(marker, 85).due())
        assertTrue("the next update", SetAsideRetry(marker, 86).due())
    }

    @Test fun aMarkerThatCantBeWrittenOrReadNeverRepeatsInOneRun() {
        val blocked = folder.newFile("file")
        val retry = SetAsideRetry(File(blocked, "retried"), 85)
        assertTrue(retry.due())
        retry.markDone()
        assertFalse(retry.due())
        val torn = folder.newFile("torn").apply { writeText("8x") }
        assertTrue(SetAsideRetry(torn, 85).due())
    }
}
