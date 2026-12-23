package com.privatevault.app.lock

/*
 * The lock code: 4 or 6 digits in front of the notes, security questions and PINs their owner chose. The rules are
 * shared with Windows through the vectors in docs/lock/lock-code-v1.json. Plain Kotlin, so they are tested without a
 * phone. The lock is a gate in the app on top of the vault's encryption, not a second encryption.
 */

/** Whether the lock code guards the marked items. */
enum class LockState {
    ON,
    /** Turned off: marked items open like any other. */
    OFF,
    /** No code is known here: marked items stay shut and open with the master password only. */
    UNKNOWN,
}

/** What opening an item asks for. */
internal enum class LockNeed { NOTHING, CODE, MASTER_PASSWORD }

internal object LockRules {
    /** An item's `network` when it is locked. Only the lock command writes it ([markToSave]). */
    const val MARK = "LOCKED"

    /** The `network` of a covered copy, in memory only: the writers refuse it, so its blanks are never saved. */
    const val COVERED = "COVERED"

    /**
     * The item types that can be locked. The one list: without "PIN" here, PINs keep only their own check. Never logins,
     * cards, passkeys or codes: autofill and the browser extension use those.
     */
    val TYPES: Set<String> = linkedSetOf("NOTE", "QUESTION", "PIN")

    /** Wrong codes in a row on this device before only the master password opens a locked item. */
    const val WRONG_TRIES = 5

    /** What a covered copy is called when the item's own name would give its content away. */
    const val QUESTION_NAME = "Security question"
    const val NOTE_NAME = "Note"

    fun canLock(type: String): Boolean = type in TYPES

    /** The item is marked, whether or not the lock code is on. */
    fun isMarked(type: String, network: String): Boolean = network == MARK && canLock(type)

    /** The item stays shut until its code, in a list too: marked, and the lock code isn't turned off. */
    fun isShut(type: String, network: String, state: LockState): Boolean = isMarked(type, network) && state != LockState.OFF

    /** What opening the item asks for. [wrong]: wrong codes in a row on this device. */
    fun opens(type: String, network: String, state: LockState, wrong: Int): LockNeed = when {
        !isShut(type, network, state) -> LockNeed.NOTHING
        state == LockState.ON && wrong in 0 until WRONG_TRIES -> LockNeed.CODE
        else -> LockNeed.MASTER_PASSWORD
    }

    /** The mark of two versions brought together: locked if either is. */
    fun merge(mine: String, theirs: String): String = if (mine == MARK || theirs == MARK) MARK else mine

    /**
     * The `network` a save writes. For an item that is here ([stored]) it is always the stored one, whatever the save
     * was given: an editor that was open while the item was locked can't unlock it. [stored] null: a new item, which
     * keeps the mark of what it was copied from. A covered copy is never saved, so its mark isn't either.
     */
    fun markToSave(type: String, stored: String?, given: String): String =
        if (!canLock(type)) given else (stored ?: given).let { if (it == COVERED) "" else it }

    /** The `network` of an item that comes from elsewhere. [COVERED] is this app's own, in memory only: nobody may send it. */
    fun markToRead(type: String, network: String): String = if (network == COVERED && canLock(type)) "" else network

    /** The name a covered copy shows: the item's own, unless that is the question itself, or there is none. */
    fun coveredName(type: String, title: String, question: String): String = when {
        type == "QUESTION" && namedByItself(title, question) -> QUESTION_NAME
        type == "NOTE" && title.isBlank() -> NOTE_NAME
        else -> title
    }

    /**
     * A question saved without a name of its own is called by its question, and so is its copy ("… copy"). A long question
     * is cut for the name ([com.privatevault.app.forms.nameToSave]): a name of [CUT_NAME] or more characters that the
     * question starts with is such a one.
     */
    fun namedByItself(title: String, question: String): Boolean {
        val name = title.trim()
        val asked = question.trim()
        if (name.isEmpty()) return true
        if (asked.isEmpty()) return false
        if (name.contains(asked, ignoreCase = true)) return true
        var start = name
        while (start.endsWith(" copy", ignoreCase = true)) start = start.dropLast(" copy".length).trimEnd()
        return start.length >= CUT_NAME && asked.startsWith(start, ignoreCase = true)
    }

    /** Names are cut at 120 characters, and spaces at the end go. Shorter ones are a name of their own. */
    private const val CUT_NAME = 60

    /** A code that is easy to guess: one digit, a run, a short part repeated, or the middle column of a keypad. */
    fun isEasy(code: CharSequence): Boolean {
        if (code.isEmpty() || !code.all { it in '0'..'9' }) return false
        val steps = (1 until code.length).map { (code[it] - code[it - 1] + 10) % 10 }
        if (steps.isNotEmpty() && (steps.all { it == 1 } || steps.all { it == 9 })) return true
        if ((1..code.length / 2).any { part -> code.length % part == 0 && code.indices.all { code[it] == code[it % part] } }) return true
        return code.length == 4 && code.contentEquals("2580")
    }
}

/** The keypad's digits: nine from the top left, then the one in the middle of the last row. */
internal object LockPad {
    val IN_ORDER: List<Int> = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 0)

    /**
     * The digits for one opening of the keypad: in order, or every order equally likely. [randomByte] gives 0..255 from
     * a secure source. A byte that would favor some places is thrown away and drawn again (Fisher-Yates with rejection).
     */
    fun order(scramble: Boolean, randomByte: () -> Int): List<Int> {
        if (!scramble) return IN_ORDER
        val digits = IN_ORDER.toMutableList()
        for (last in digits.lastIndex downTo 1) {
            val at = below(last + 1, randomByte)
            val held = digits[last]
            digits[last] = digits[at]
            digits[at] = held
        }
        return digits
    }

    private fun below(bound: Int, randomByte: () -> Int): Int {
        val limit = 256 - 256 % bound
        while (true) {
            val byte = randomByte()
            require(byte in 0..255) { "Not a byte" }
            if (byte < limit) return byte % bound
        }
    }
}

/** The items ticked in a list, or on "Choose items". Tapping Lock or Remove lock acts on the ones that it changes. */
internal data class LockSelection(val ticked: Set<String> = emptySet()) {
    fun toggle(id: String): LockSelection = LockSelection(if (id in ticked) ticked - id else ticked + id)

    /** The ticked items among [marks] (item ID to whether it is locked). Ones deleted meanwhile don't count. */
    fun count(marks: Map<String, Boolean>): Int = ticked.count { it in marks }
    fun toLock(marks: Map<String, Boolean>): Set<String> = ticked.filterTo(LinkedHashSet()) { marks[it] == false }
    fun toUnlock(marks: Map<String, Boolean>): Set<String> = ticked.filterTo(LinkedHashSet()) { marks[it] == true }
}
