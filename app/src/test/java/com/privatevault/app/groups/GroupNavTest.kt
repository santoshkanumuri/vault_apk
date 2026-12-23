package com.privatevault.app.groups

import com.privatevault.app.GroupNav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupNavTest {
    private val exists: (GroupPlace) -> Boolean = { true }

    @Test fun `leaving groups returns to the destination they were opened from`() {
        val nav = GroupNav()
        nav.openAll(overItem = null, tab = 6)
        nav.openGroup("g", fromItem = null, tab = 6)
        assertTrue(nav.showsGroups)
        // The item shows in its own destination (4), which must not become the one to return to.
        nav.openItem("x", tab = 6)
        assertFalse(nav.showsGroups)
        assertNull(nav.back(exists))
        assertEquals(GroupPlace.Group("g"), nav.place)
        nav.openItem("y", tab = 4)
        assertNull(nav.back(exists)); assertNull(nav.back(exists))
        assertEquals(GroupPlace.All, nav.place)
        assertTrue(nav.steppedBack)
        assertEquals(6, nav.back(exists))
        assertNull(nav.place)
        assertNull(nav.back(exists))
    }

    @Test fun `a new group opens with Add items over it, and Back or another place closes that`() {
        val nav = GroupNav()
        nav.openAll(null, 0)
        nav.openGroup("new", null, 0, pick = true)
        assertTrue(nav.picking)
        nav.openItem("x", 0)
        assertFalse(nav.picking)
        nav.openGroup("new", "x", 0, pick = true)
        nav.back(exists)
        assertFalse(nav.picking)
        assertEquals(GroupPlace.Item("x"), nav.place)
        nav.clear()
        assertNull(nav.place)
    }

    @Test fun `the same group further along the way has a page of its own`() {
        val nav = GroupNav()
        nav.openGroup("g", "x", 1)
        val first = nav.page!!.key
        nav.openItem("y", 1)
        nav.openGroup("g", "y", 1)
        assertFalse(first == nav.page!!.key)
        assertTrue(first in nav.pageKeys)
        nav.back(exists); nav.back(exists)
        assertEquals(first, nav.page!!.key)
    }
}
