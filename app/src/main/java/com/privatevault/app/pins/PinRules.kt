package com.privatevault.app.pins

import com.privatevault.app.search.ListOrder
import com.privatevault.app.search.ListSort
import com.privatevault.app.search.OrderKeys
import java.util.Locale

/*
 * PINs: a name, the PIN and at most one linked card or login. A PIN is an item of type PIN in fields every item already
 * has: the name in title, the PIN in secondaryValue and the linked item's ID in tertiaryValue. The rules are shared with
 * Windows (`src/lib/pins.ts`, `src-tauri/src/pins.rs`) through the vectors in docs/pins/pins.json. Plain Kotlin, so they
 * are tested without a phone.
 */

/**
 * A PIN as every screen and list holds it: never the PIN itself, nor how long it is. The value is read one PIN at a
 * time, after a check ([PinProof]).
 */
data class PinItem(val id: String, val title: String, val linkedId: String, val updatedAt: Long,
    /** Its owner locked it with the lock code, which is asked for before the PIN's own check while it is on. */
    val locked: Boolean = false)

/** A PIN read after its check, for the one place that shows or copies it. Never saved, logged or put in a list. */
internal class ShownPin(val text: String) {
    override fun toString() = "ShownPin(redacted)"
}

/** The drawing for a PIN that isn't linked, picked by its name ([PinRules.icon]). */
internal enum class PinIcon(val key: String) {
    SIM("sim"), DOOR("door"), LOCK("lock"), CAR("car"), TV("tv"), COMPUTER("computer"), PHONE("phone"), BANK("bank"), HOME("home")
}

/** Why a typed PIN can't be saved. */
internal enum class PinProblem(val key: String) { EMPTY("empty"), CHARACTER("character"), SHORT("short"), LONG("long") }

internal object PinRules {
    /** The item type of a PIN, shared with Windows. */
    const val TYPE = "PIN"

    const val NAME_MAX = 120
    const val PIN_MIN = 3
    const val PIN_MAX = 16

    /** A shown PIN hides by itself after this long. */
    const val SHOWN_MILLIS = 15_000L

    /** A copied PIN never stays on the clipboard longer than this, whatever the app's own setting. */
    const val CLIPBOARD_MAX_MILLIS = 30_000L

    /** A hidden PIN always draws this many slots, so its length isn't given away. */
    const val MASKED_SLOTS = 4

    /** The item types a PIN can be linked to. */
    val LINK_TYPES: Set<String> = setOf("CARD", "PASSWORD")

    /** The words that pick each icon, in the order they are tried. */
    val ICON_WORDS: Map<PinIcon, Set<String>> = linkedMapOf(
        PinIcon.SIM to setOf("sim", "esim", "puk"),
        PinIcon.DOOR to setOf("door", "gate", "entrance", "office"),
        PinIcon.LOCK to setOf("lock", "padlock", "locker", "safe", "luggage", "suitcase", "bike"),
        PinIcon.CAR to setOf("car", "garage", "parking"),
        PinIcon.TV to setOf("tv", "television"),
        PinIcon.COMPUTER to setOf("computer", "laptop", "windows", "pc"),
        PinIcon.PHONE to setOf("phone", "iphone", "pixel", "galaxy", "mobile", "tablet", "ipad"),
        PinIcon.BANK to setOf("bank", "atm", "upi", "netbanking"),
        PinIcon.HOME to setOf("home", "house", "alarm"),
    )

    /** What was typed without spaces and dashes, which people use to group digits. */
    fun cleaned(typed: String): String = typed.filterNot { it == ' ' || it == '-' }

    /** Why [typed] can't be saved as a PIN, or null when it can. */
    fun problem(typed: String): PinProblem? {
        val pin = cleaned(typed)
        return when {
            pin.isEmpty() -> PinProblem.EMPTY
            !pin.all { it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z' || it == '*' || it == '#' } -> PinProblem.CHARACTER
            pin.length < PIN_MIN -> PinProblem.SHORT
            pin.length > PIN_MAX -> PinProblem.LONG
            else -> null
        }
    }

    /**
     * The PIN saved for [typed], or null when it can't be saved ([problem]). Only for what is typed here: a PIN that
     * came from another device or a backup is kept and shown as it is.
     */
    fun normalize(typed: String): String? = if (problem(typed) == null) cleaned(typed) else null

    /** A name that can be saved: something, and no longer than [NAME_MAX]. */
    fun nameFits(name: String): Boolean = name.trim().let { it.isNotEmpty() && it.length <= NAME_MAX }

    /** [name] cut to [max], never in the middle of a character. */
    fun clipName(name: String, max: Int = NAME_MAX): String {
        if (name.length <= max) return name
        val end = if (Character.isHighSurrogate(name[max - 1])) max - 1 else max
        return name.substring(0, end)
    }

    /** The name a PIN added from [itemTitle]'s page starts with: "HDFC Regalia PIN". */
    fun nameFor(itemTitle: String): String {
        val title = itemTitle.trim()
        return if (title.isEmpty()) "" else clipName(title, NAME_MAX - 4).trim() + " PIN"
    }

    /** The name of a replaced PIN in Recently deleted. */
    fun oldName(name: String): String = clipName(name.trim(), NAME_MAX - 6).trim() + " (old)"

    /**
     * How a PIN is named on its linked item's page: without the item's own name ("HDFC Regalia Mobile PIN": "Mobile
     * PIN"). What is left without the word PIN gets it ("Netflix: profile": "Profile PIN").
     */
    fun label(title: String, linkedTitle: String): String {
        val name = title.trim()
        val linked = linkedTitle.trim()
        if (linked.isEmpty() || !name.startsWith(linked, ignoreCase = true)) return name.ifEmpty { TYPE }
        val rest = name.substring(linked.length)
        // Another word that only starts the same ("HDFC Regaliaplus").
        if (WORD_START.matchesAt(rest, 0)) return name
        val label = rest.trimStart { it.isWhitespace() || it in NAME_SEPARATORS }.trim()
        if (label.isEmpty()) return TYPE
        if ("pin" in label.lowercase(Locale.ROOT).split(WORD_BREAK)) return label
        val first = characters(label).first()
        return first.uppercase(Locale.ROOT) + label.substring(first.length) + " " + TYPE
    }

    /** The PINs of one item as its page lists them: the one that is simply its "PIN" first, the others by name. */
    fun linkedTo(pins: List<PinItem>, itemId: String, itemTitle: String): List<PinItem> =
        ListOrder.sorted(pins.filter { it.linkedId == itemId }, ListSort.NAME) { OrderKeys(it.title, it.updatedAt, false) }
            .sortedByDescending { label(it.title, itemTitle) == TYPE }

    /** What may stand between an item's name and the rest of its PIN's name. */
    private const val NAME_SEPARATORS = ":-\u2013\u00B7"
    private val WORD_START = Regex("[\\p{L}\\p{N}]")

    /** Whether [other], replaced by [kept] or not chosen over it, is a PIN of its own that must not be lost. */
    fun keepsOther(kept: String, other: String): Boolean = other.isNotEmpty() && other != kept

    private val WORD_BREAK = Regex("[^\\p{L}\\p{N}]+")

    /** The icon for a PIN named [title], by its words; null for the brand's logo or the keypad. */
    fun icon(title: String): PinIcon? {
        val words = title.lowercase(Locale.ROOT).split(WORD_BREAK).toSet()
        return ICON_WORDS.entries.firstOrNull { (_, match) -> match.any { it in words } }?.key
    }

    /** Which other devices must update before a PIN can be added; null when none. */
    fun waitingLine(devices: List<String>): String? = when (devices.size) {
        0 -> null
        1 -> "Update Nuvori on ${devices[0]} to add PINs."
        2 -> "Update Nuvori on ${devices[0]} and ${devices[1]} to add PINs."
        else -> "Update Nuvori on your other ${devices.size} devices to add PINs."
    }

    /** One slot per character: a character outside the basic plane stays whole. */
    fun characters(value: String): List<String> {
        val out = ArrayList<String>(value.length)
        var index = 0
        while (index < value.length) {
            val next = index + Character.charCount(value.codePointAt(index))
            out += value.substring(index, next)
            index = next
        }
        return out
    }

    /** Slots side by side: one row up to 8, then two even rows, never more than 8 in a row. */
    fun columns(count: Int): Int = when {
        count <= 8 -> count.coerceAtLeast(1)
        count <= PIN_MAX -> (count + 1) / 2
        else -> 8
    }

    /** How a screen reader says a shown PIN once its slots are focused: one character at a time. */
    fun spoken(value: String): String = characters(value).joinToString(", ") {
        when (it) {
            "*" -> "star"
            "#" -> "hash"
            " " -> "space"
            else -> if (it.length == 1 && it[0].isUpperCase()) "capital $it" else it
        }
    }
}
