package com.privatevault.app.photos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerRulesTest {
    private data class Photo(val id: String, val file: String, val isCover: Boolean = false)

    private fun shown(photos: List<Photo>, openId: String?) = ViewerRules.shown(photos, openId) { it.id }

    @Test fun rotateCropAndCoverShowTheNewRecordOfTheOpenPhoto() {
        val before = listOf(Photo("a", "a1"), Photo("b", "b1"))
        assertEquals("b1", shown(before, "b")?.file)
        // Rotate saves the picture under a new file name; Set as cover changes the record too.
        val rotated = listOf(Photo("a", "a1"), Photo("b", "b2"))
        assertEquals("b2", shown(rotated, "b")?.file)
        assertEquals(true, shown(listOf(Photo("b", "b2", isCover = true)), "b")?.isCover)
    }

    @Test fun twoRotatesInARowBuildOnEachOther() {
        // Each edit turns the picture it is given: the second must be given the first one's result.
        var item = listOf(Photo("a", "turned 0"))
        repeat(2) {
            val photo = shown(item, "a")!!
            assertTrue(ViewerRules.mayEdit(false, photo.file, item.single().file))
            item = listOf(photo.copy(file = "turned " + (photo.file.removePrefix("turned ").toInt() + 90)))
        }
        assertEquals("turned 180", shown(item, "a")?.file)
    }

    @Test fun aPhotoThatIsGoneClosesTheViewer() {
        assertNull(shown(listOf(Photo("a", "a1")), "b"))
        assertNull(shown(emptyList(), "b"))
        assertNull(shown(listOf(Photo("a", "a1")), null))
    }

    @Test fun oneEditAtATimeAndOnlyFromTheNewestPicture() {
        assertTrue(ViewerRules.mayEdit(false, "a1", "a1"))
        assertFalse(ViewerRules.mayEdit(true, "a1", "a1"))
        // Saved already, but the screen still shows the picture from before.
        assertFalse(ViewerRules.mayEdit(false, "a1", "a2"))
    }
}
