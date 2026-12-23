package com.privatevault.app.groups

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupRulesTest {
    private data class Item(val id: String, val kind: String, val title: String, val favorite: Boolean = false,
        val groups: List<String> = emptyList())

    private fun keys(item: Item) = GroupContents.Keys(item.kind, item.title, item.favorite)

    @Test fun `a group shows cards first and favorites first inside a kind`() {
        val items = listOf(
            Item("n", "NOTE", "A note", groups = listOf("g")),
            Item("p2", "PASSWORD", "bank 10", groups = listOf("g", "h")),
            Item("p1", "PASSWORD", "Bank 2", groups = listOf("g")),
            Item("p0", "PASSWORD", "Zoo", favorite = true, groups = listOf("g")),
            Item("c", "CARD", "Visa", groups = listOf("g")),
            Item("x", "FUTURE", "Later", groups = listOf("g")),
            Item("k", "AUTHENTICATOR", "Code", groups = listOf("h")),
            Item("alone", "CARD", "Alone"),
        )
        val members = GroupContents.members(items, { it.groups }, ::keys)
        assertEquals(listOf("c", "p0", "p1", "p2", "n", "x"), members.getValue("g").map { it.id })
        assertEquals(listOf("p2", "k"), members.getValue("h").map { it.id })
        assertEquals(setOf("g", "h"), members.keys)
        assertEquals(listOf("CARD" to 1, "PASSWORD" to 3, "NOTE" to 1, "FUTURE" to 1),
            GroupContents.sections(members.getValue("g")) { it.kind }.map { it.first to it.second.size })
    }

    @Test fun `ticks keep only what the user changed`() {
        val start = GroupTicks(setOf("a", "b"))
        assertFalse(start.changed)
        val changed = start.toggle("a").toggle("c")
        assertEquals(setOf("a"), changed.removed)
        assertEquals(setOf("c"), changed.added)
        assertFalse(changed.ticked("a")); assertTrue(changed.ticked("b")); assertTrue(changed.ticked("c"))
        // Deleted meanwhile: "b" is gone and doesn't count.
        assertEquals(1, changed.count(listOf("a", "c", "d")))
        // Back to how it was: nothing to save.
        assertFalse(changed.toggle("a").toggle("c").changed)
    }

    @Test fun `a save leaves memberships that arrived meanwhile and skips groups that are gone`() {
        assertEquals(setOf("synced", "new", "folder"),
            GroupTicks.apply(setOf("old", "synced", "folder"), setOf("new", "deleted"), setOf("old"), setOf("old", "synced", "new", "folder")))
        // Nothing to do gives the same set, so no change is written.
        assertEquals(setOf("a"), GroupTicks.apply(setOf("a"), setOf("a"), setOf("b"), setOf("a", "b")))
    }

    @Test fun `each item has one place in Add items`() {
        val sections = GroupPickSections.of(listOf("a", "b", "c", "d"), setOf("b", "gone"), listOf("d", "b", "gone", "d")) { it }
        assertEquals(listOf("b"), sections.inGroup)
        assertEquals(listOf("d"), sections.suggested)
        assertEquals(listOf("a", "c"), sections.rest)
    }

    private val all = GroupPlace.All
    private fun group(id: String) = GroupPlace.Group(id)
    private fun item(id: String) = GroupPlace.Item(id)
    private val exists: (GroupPlace) -> Boolean = { true }

    @Test fun `an item opened from a group goes back to the group and then the list`() {
        var trail = GroupTrail.openAll(null)
        trail = GroupTrail.openGroup(trail, "g", null)
        trail = GroupTrail.openItem(trail, "x")
        assertEquals(listOf(all, group("g"), item("x")), trail)
        assertEquals("a double tap opens it once", trail, GroupTrail.openItem(trail, "x"))
        trail = GroupTrail.back(trail, exists)
        assertEquals(group("g"), trail.last())
        trail = GroupTrail.back(trail, exists)
        assertEquals(listOf<GroupPlace>(all), trail)
        assertTrue(GroupTrail.inGroups(trail))
        assertEquals(emptyList<GroupPlace>(), GroupTrail.back(trail, exists))
    }

    @Test fun `a group opened from an item goes back to the item`() {
        var trail = GroupTrail.openGroup(emptyList(), "g", "x")
        assertEquals(listOf(item("x"), group("g")), trail)
        // On from there: another item of the group, its other group, and all the way back.
        trail = GroupTrail.openItem(trail, "y")
        trail = GroupTrail.openGroup(trail, "h", "y")
        assertEquals(listOf(item("x"), group("g"), item("y"), group("h")), trail)
        trail = GroupTrail.back(trail, exists)
        assertEquals(item("y"), trail.last())
        trail = GroupTrail.back(GroupTrail.back(trail, exists), exists)
        assertEquals(listOf<GroupPlace>(item("x")), trail)
        assertFalse(GroupTrail.inGroups(trail))
    }

    @Test fun `back skips what was deleted meanwhile`() {
        val trail = listOf(all, group("gone"), item("x"), group("h"))
        assertEquals(listOf<GroupPlace>(all), GroupTrail.back(trail) { it != item("x") && it != group("gone") })
    }

    @Test fun `a mention replaces the item and other pages start again`() {
        assertEquals(listOf(group("g"), item("y")), GroupTrail.switchItem(listOf(group("g"), item("x")), "y"))
        assertEquals(emptyList<GroupPlace>(), GroupTrail.switchItem(emptyList(), "y"))
        // The trail is about another item than the one on screen: it starts from the one on screen.
        assertEquals(listOf(item("z"), group("h")), GroupTrail.openGroup(listOf(group("g"), item("x")), "h", "z"))
        assertEquals(listOf(item("z"), all), GroupTrail.openAll("z"))
        val same = listOf<GroupPlace>(all, group("g"))
        assertEquals(same, GroupTrail.openGroup(same, "g", null))
    }

    @Test fun `a long walk forgets its oldest places`() {
        var trail: List<GroupPlace> = emptyList()
        repeat(40) { trail = GroupTrail.openGroup(GroupTrail.openItem(trail, "x$it"), "g$it", "x$it") }
        assertEquals(GroupTrail.LIMIT, trail.size)
        assertEquals(group("g39"), trail.last())
    }

    @Test fun `places are kept as text`() {
        listOf(all, group("a:b"), item("c")).forEach { assertEquals(it, GroupTrail.decode(GroupTrail.encode(it))) }
        assertEquals(null, GroupTrail.decode("elsewhere"))
    }
}
