package com.privatevault.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.privatevault.app.groups.GroupPlace
import com.privatevault.app.groups.GroupTicks
import com.privatevault.app.groups.GroupTrail

/** One groups page on screen. [depth] keeps the same group apart when the way back passes through it twice. */
internal data class GroupPage(val depth: Int, val place: GroupPlace) {
    /** What the page's saved state (its scroll place, its search) is kept under. */
    val key: String get() = "$depth ${GroupTrail.encode(place)}"
}

/**
 * Where the user is in groups, held by the vault's home screen: the way back ([GroupTrail]), whether Add items is open,
 * and the destination groups were opened over. While an item from a group is on screen, [place] is that item and no
 * groups page shows ([showsGroups]).
 */
@Stable
internal class GroupNav(trail: List<GroupPlace> = emptyList(), picking: Boolean = false, private var homeTab: Int? = null) {
    var trail by mutableStateOf(trail)
        private set
    /** Add items is open over the group on screen. */
    var picking by mutableStateOf(picking)
    /** The last step went back, so pages slide the other way. */
    var steppedBack by mutableStateOf(false)
        private set

    val place: GroupPlace? get() = trail.lastOrNull()
    /** The groups page on screen, or null while there is none. */
    val page: GroupPage? get() = place?.takeIf { it !is GroupPlace.Item }?.let { GroupPage(trail.size, it) }
    val showsGroups: Boolean get() = page != null
    /** On a groups page, or on an item whose way back leads to one. */
    val inGroups: Boolean get() = GroupTrail.inGroups(trail)
    /** The pages Back can still return to, whose scroll places are kept. */
    val pageKeys: Set<String> get() = trail.mapIndexedTo(HashSet()) { index, place -> GroupPage(index + 1, place).key }

    /** The list, over [overItem] when a wide layout shows one. [tab] is the destination to return to. */
    fun openAll(overItem: String?, tab: Int) = go(GroupTrail.openAll(overItem), tab)

    /** A group's page, from the page of [fromItem] or from another groups page; [pick] opens Add items on it. */
    fun openGroup(id: String, fromItem: String?, tab: Int, pick: Boolean = false) {
        go(GroupTrail.openGroup(trail, id, fromItem), tab)
        picking = pick
    }

    fun openItem(id: String, tab: Int) = go(GroupTrail.openItem(trail, id), tab)

    /** An item opened from another item's page: Back still leads to the group. */
    fun switchItem(id: String) { trail = GroupTrail.switchItem(trail, id) }

    /** One step back; [exists] skips places that were deleted. Returns the destination to show again once groups are left. */
    fun back(exists: (GroupPlace) -> Boolean): Int? {
        steppedBack = true
        picking = false
        trail = GroupTrail.back(trail, exists)
        if (inGroups) return null
        return homeTab.also { homeTab = null }
    }

    /** Leaves groups for good: another destination, search, a link. */
    fun clear() {
        picking = false
        homeTab = null
        trail = emptyList()
    }

    private fun go(next: List<GroupPlace>, tab: Int) {
        if (!inGroups) homeTab = tab
        steppedBack = false
        picking = false
        trail = next
    }

    companion object {
        val Saver: Saver<GroupNav, Any> = listSaver(
            save = { nav -> listOf(nav.picking.toString(), nav.homeTab?.toString().orEmpty()) + nav.trail.map(GroupTrail::encode) },
            restore = { saved -> GroupNav(saved.drop(2).mapNotNull(GroupTrail::decode), saved[0].toBoolean(), saved[1].toIntOrNull()) })
    }
}

@Composable
internal fun rememberGroupNav(): GroupNav = rememberSaveable(saver = GroupNav.Saver) { GroupNav() }

/** The ticks of Add items and of an item's groups, kept when the screen is rebuilt. */
internal val GroupTicksSaver: Saver<GroupTicks, Any> = listSaver(
    save = { ticks -> listOf(ArrayList(ticks.opened), ArrayList(ticks.added), ArrayList(ticks.removed)) },
    restore = { saved -> GroupTicks(saved[0].toSet(), saved[1].toSet(), saved[2].toSet()) })
