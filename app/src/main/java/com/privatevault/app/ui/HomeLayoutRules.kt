package com.privatevault.app

/*
 * What Home and the bottom bar show (Settings > Home & bottom bar, and the first run). Only where things are listed
 * changes: nothing is deleted, and More always lists every section the bar doesn't have. Kept on this device, never
 * synced. Plain Kotlin, so the rules are unit tested; HomeLayoutUi.kt draws them.
 */

/** A part of the vault, in the order Home shows its tiles. Only one with a list of its own ([hasTab]) can go in the bar. */
internal enum class HomePlace(val key: String, val hasTab: Boolean = true) {
    PASSWORDS("passwords"), CARDS("cards"), CODES("codes"), NOTES("notes"), PINS("pins"), QUESTIONS("questions"),
    AUTOFILL("autofill"), PASSKEYS("passkeys", hasTab = false), GROUPS("groups", hasTab = false),
    SIGN_INS("sign_ins", hasTab = false)
}

/**
 * [hidden] is what Home leaves out, so a section that a later version adds shows by itself. [bar] is what the bottom bar
 * has between Home and More, in order; those two always stay, and More leads to everything, Settings and Lock included.
 * [mostUsed] marks the section used most ([MostUsedPlaceRule]) and gives it a tile when Home leaves it out.
 */
internal data class HomeLayout(
    val hidden: Set<HomePlace> = emptySet(),
    val bar: List<HomePlace> = HomeLayoutRules.STANDARD_BAR,
    val quickActions: Boolean = true,
    val mostUsed: Boolean = true,
) {
    val isStandard: Boolean get() = this == HomeLayout()
}

internal object HomeLayoutRules {
    /** Home, these and More make five, the most a bottom bar has room for. */
    const val MAX_IN_BAR = 3
    val STANDARD_BAR = listOf(HomePlace.CARDS, HomePlace.PASSWORDS, HomePlace.CODES)

    /** What the first run asks about. Sign-ins come from a PC and show only once there are any, so it doesn't ask. */
    val PICKABLE = HomePlace.entries - HomePlace.SIGN_INS

    /** The order of More's list and of the side rail. */
    private val LIST_ORDER = listOf(HomePlace.PASSWORDS, HomePlace.CARDS, HomePlace.CODES, HomePlace.PINS, HomePlace.NOTES,
        HomePlace.QUESTIONS, HomePlace.AUTOFILL, HomePlace.PASSKEYS, HomePlace.SIGN_INS, HomePlace.GROUPS)

    fun onHome(layout: HomeLayout): List<HomePlace> = HomePlace.entries.filter { it !in layout.hidden }

    /** Home's tiles: the chosen sections, then [mostUsed] when it isn't one of them. */
    fun tiles(layout: HomeLayout, mostUsed: HomePlace?): List<HomePlace> = (onHome(layout) + listOfNotNull(mostUsed)).distinct()

    /** Everything the bar doesn't have, whether Home shows it or not: this is how a hidden section is always reached. */
    fun inMore(bar: List<HomePlace>): List<HomePlace> = LIST_ORDER.filter { it !in bar }

    /** The side rail of a wide window: the bar's sections, then the others Home shows. Groups and Sign-ins stay in More. */
    fun inRail(layout: HomeLayout): List<HomePlace> = layout.bar +
        LIST_ORDER.filter { (it.hasTab || it == HomePlace.PASSKEYS) && it !in layout.hidden && it !in layout.bar }

    /**
     * How many saved items only More leads to, for the line on Home that says so. Groups hold items that are counted
     * in their own sections, and [mostUsed] has a tile even when it is hidden.
     */
    fun onlyInMore(layout: HomeLayout, counts: Map<HomePlace, Int>, mostUsed: HomePlace? = null): Int =
        layout.hidden.filter { it !in layout.bar && it != HomePlace.GROUPS && it != mostUsed }.sumOf { counts[it] ?: 0 }

    fun show(layout: HomeLayout, place: HomePlace, on: Boolean): HomeLayout =
        layout.copy(hidden = if (on) layout.hidden - place else layout.hidden + place)

    fun canAdd(bar: List<HomePlace>, place: HomePlace): Boolean = place.hasTab && place !in bar && bar.size < MAX_IN_BAR

    fun add(bar: List<HomePlace>, place: HomePlace): List<HomePlace> = if (canAdd(bar, place)) bar + place else bar

    /** Moves [place] one step: -1 toward Home, 1 toward More. At the end it stays where it is. */
    fun move(bar: List<HomePlace>, place: HomePlace, step: Int): List<HomePlace> {
        val from = bar.indexOf(place)
        val to = from + step
        if (from < 0 || to !in bar.indices) return bar
        return bar.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** The bar for someone who picked only [picked]: the standard bar's sections first, then the rest, up to three. */
    fun barFor(picked: Set<HomePlace>): List<HomePlace> =
        (STANDARD_BAR + HomePlace.entries).distinct().filter { it in picked && it.hasTab }.take(MAX_IN_BAR)

    /** Home and the bar with only [picked]. Everything picked is the standard layout. */
    fun only(picked: Set<HomePlace>, bar: List<HomePlace> = barFor(picked)): HomeLayout {
        val hidden = if (picked.containsAll(PICKABLE)) emptySet() else HomePlace.entries.toSet() - picked
        return HomeLayout(hidden, bar)
    }

    fun encode(places: Collection<HomePlace>): String = places.joinToString(",") { it.key }

    /** Reads [encode]. A name this version doesn't know (from a newer one) and a repeat are left out. */
    fun decode(text: String): List<HomePlace> =
        text.split(',').mapNotNull { key -> HomePlace.entries.firstOrNull { it.key == key.trim() } }.distinct()

    /** The saved layout. Nothing saved, or a bar with no name this version knows, is the standard one. */
    fun read(hidden: String?, bar: String?, quickActions: Boolean, mostUsed: Boolean = true): HomeLayout {
        val places = bar?.let { decode(it).filter(HomePlace::hasTab).take(MAX_IN_BAR) }
        // An empty bar is a choice (Home and More only); one with only unknown names isn't.
        val known = places != null && (places.isNotEmpty() || bar.isBlank())
        return HomeLayout(hidden?.let(::decode).orEmpty().toSet(), if (known) places!! else STANDARD_BAR, quickActions, mostUsed)
    }
}
