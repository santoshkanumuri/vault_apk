package com.privatevault.app.groups

import com.privatevault.app.search.ListOrder
import com.privatevault.app.search.ListSort
import com.privatevault.app.search.OrderKeys

/*
 * Groups (nuvori-build/groups/DESIGN.md): the rules behind the Groups pages, with no Android in them so plain JVM tests
 * run them. What a group holds and in which order, the sections of Add items, what a Save changes, which items are
 * suggested (the same rule as Nuvori for Windows, shared vectors in suggestions-v1.json), and the way back through
 * groups and items.
 */

/** What a group holds, in the order its page and its mark show it. */
internal object GroupContents {
    /**
     * The item kinds (`EntryType` names) in a group's order: cards, passwords, codes, other cards, security questions,
     * autofill details, notes.
     */
    val KIND_ORDER = listOf("CARD", "PASSWORD", "AUTHENTICATOR", "PASS", "QUESTION", "AUTOFILL", "NOTE")

    /** A kind this version doesn't know goes last. */
    fun rank(kind: String): Int = KIND_ORDER.indexOf(kind).let { if (it < 0) KIND_ORDER.size else it }

    /** What the order needs from an item. */
    class Keys(val kind: String, val title: String, val favorite: Boolean)

    /** [items] by kind ([KIND_ORDER]), favorites first inside a kind, then by name as the lists sort names. */
    fun <T> ordered(items: List<T>, keys: (T) -> Keys): List<T> {
        val byName = ListOrder.sorted(items, ListSort.FAVORITES) { item -> keys(item).let { OrderKeys(it.title, 0L, it.favorite) } }
        return byName.sortedBy { rank(keys(it).kind) }
    }

    /**
     * Every group's items, by group id and in [ordered] order. One pass over the vault: work it out once per change of
     * the items, never per group. A group without items is not in the map.
     */
    fun <T> members(items: List<T>, groupIds: (T) -> Collection<String>, keys: (T) -> Keys): Map<String, List<T>> {
        val inGroups = items.filter { groupIds(it).isNotEmpty() }
        val members = HashMap<String, MutableList<T>>()
        ordered(inGroups, keys).forEach { item -> groupIds(item).toSet().forEach { id -> members.getOrPut(id) { mutableListOf() } += item } }
        return members
    }

    /** [members] (already in order) split by kind, in [KIND_ORDER]; kinds with nothing are left out. */
    fun <T> sections(members: List<T>, kind: (T) -> String): List<Pair<String, List<T>>> =
        members.groupBy(kind).toList().sortedBy { rank(it.first) }
}

/**
 * The ticks of one open picker: what was ticked when it opened ([opened]) and what the user changed since. A save sends
 * only the changes, so memberships that arrive by sync meanwhile are never undone.
 */
internal data class GroupTicks(val opened: Set<String>, val added: Set<String> = emptySet(), val removed: Set<String> = emptySet()) {
    fun ticked(id: String): Boolean = if (id in opened) id !in removed else id in added

    /** Ticking back what was unticked (and the other way round) is no change. */
    fun toggle(id: String): GroupTicks = when {
        id in opened -> copy(removed = if (id in removed) removed - id else removed + id)
        else -> copy(added = if (id in added) added - id else added + id)
    }

    val changed: Boolean get() = added.isNotEmpty() || removed.isNotEmpty()

    /** How many of [existing] are ticked; ids of things deleted meanwhile don't count. */
    fun count(existing: Collection<String>): Int = existing.count(::ticked)

    companion object {
        /** An item's groups after a change: [remove] out, [add] in, and only groups that still exist ([known]). */
        fun apply(current: Set<String>, add: Set<String>, remove: Set<String>, known: Set<String>): Set<String> =
            (current - remove) + add.intersect(known)
    }
}

/** The headings of Add items: what was in the group when it opened, what is suggested, then the rest. */
internal class GroupPickSections<T>(val inGroup: List<T>, val suggested: List<T>, val rest: List<T>) {
    companion object {
        /**
         * [items] (in the order to show) split so that each appears once. [opened]: the members when the picker opened,
         * so a row never moves as it is ticked. [suggested] ids show in their own order.
         */
        fun <T> of(items: List<T>, opened: Set<String>, suggested: List<String>, id: (T) -> String): GroupPickSections<T> {
            val byId = items.associateBy(id)
            val offered = suggested.filter { it !in opened }.distinct().mapNotNull(byId::get)
            val offeredIds = offered.mapTo(HashSet(), id)
            return GroupPickSections(items.filter { id(it) in opened }, offered,
                items.filter { id(it) !in opened && id(it) !in offeredIds })
        }
    }
}

/** Where the Groups pages are: the list, one group, or an item opened from a group (or a group opened from it). */
internal sealed interface GroupPlace {
    data object All : GroupPlace
    data class Group(val id: String) : GroupPlace
    data class Item(val id: String) : GroupPlace
}

/**
 * The way back through groups and items, oldest place first. Empty while the user is not in groups at all. It starts
 * with an item when a group was opened from that item's page, so Back ends there.
 */
internal object GroupTrail {
    /** Going round in circles (an item, its group, another item, …) forgets the oldest places. */
    const val LIMIT = 30

    /** The Groups list, opened over [overItem] (an item a wide layout shows beside its list) or over nothing. */
    fun openAll(overItem: String?): List<GroupPlace> =
        listOfNotNull(overItem?.let { GroupPlace.Item(it) }, GroupPlace.All)

    /** A group, from the list, from another place in groups, or from the page of [fromItem]. */
    fun openGroup(trail: List<GroupPlace>, id: String, fromItem: String?): List<GroupPlace> {
        val group = GroupPlace.Group(id)
        if (trail.lastOrNull() == group) return trail
        val start = when {
            fromItem == null -> trail
            trail.lastOrNull() == GroupPlace.Item(fromItem) -> trail
            else -> listOf(GroupPlace.Item(fromItem))
        }
        return (start + group).takeLast(LIMIT)
    }

    fun openItem(trail: List<GroupPlace>, id: String): List<GroupPlace> {
        val item = GroupPlace.Item(id)
        return if (trail.lastOrNull() == item) trail else (trail + item).takeLast(LIMIT)
    }

    /** An item opened from another item's page (a mention): Back goes where it went from the first one. */
    fun switchItem(trail: List<GroupPlace>, id: String): List<GroupPlace> =
        if (trail.lastOrNull() is GroupPlace.Item) trail.dropLast(1) + GroupPlace.Item(id) else trail

    /** One step back, past places that no longer exist (deleted here or on another device). */
    fun back(trail: List<GroupPlace>, exists: (GroupPlace) -> Boolean): List<GroupPlace> =
        trail.dropLast(1).dropLastWhile { !exists(it) }

    /** Whether the trail still passes through a groups page (an item alone is just that item, opened from its list). */
    fun inGroups(trail: List<GroupPlace>): Boolean = trail.any { it !is GroupPlace.Item }

    fun encode(place: GroupPlace): String = when (place) {
        GroupPlace.All -> "all"
        is GroupPlace.Group -> "group:" + place.id
        is GroupPlace.Item -> "item:" + place.id
    }

    fun decode(text: String): GroupPlace? = when {
        text == "all" -> GroupPlace.All
        text.startsWith("group:") -> GroupPlace.Group(text.removePrefix("group:"))
        text.startsWith("item:") -> GroupPlace.Item(text.removePrefix("item:"))
        else -> null
    }
}
