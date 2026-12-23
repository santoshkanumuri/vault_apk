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

    /**
     * The name a covered copy shows: the item's own, unless that is only what the item holds ([namedByItself]), or there is
     * none. [question] and [notes] are the item's own fields; the notes of a note are its text. The same rule as Windows
     * (`covered_title`).
     */
    fun coveredName(type: String, title: String, question: String, notes: String): String = when {
        type == "QUESTION" && tellsQuestion(title, question) -> QUESTION_NAME
        type == "NOTE" && namedByItself(title, firstLine(notes)) -> NOTE_NAME
        else -> title
    }

    /** Whether [title] tells the [question]: it is called by it ([namedByItself]), or holds all of it. Windows: `holds_question`. */
    fun tellsQuestion(title: String, question: String): Boolean = namedByItself(title, question) ||
        question.isNotBlank() && title.contains(question.trim(), ignoreCase = true)

    /** The first line of a note's text that says something. */
    private fun firstLine(notes: String): String = notes.lineSequence().map(String::trim).firstOrNull { it.isNotEmpty() }.orEmpty()

    /**
     * Whether [title] is no name of its own, but only the first words of what the item holds ([content]): a question saved
     * without a name is called by its question, up to 120 characters of it ([com.privatevault.app.forms.nameToSave]), and
     * its copy adds " copy". Case, spaces, list and quote marks and the dots of a cut text make no name of it either. The
     * same rule as Windows (`lock_code::own_name`).
     */
    fun namedByItself(title: String, content: String): Boolean {
        val name = withoutCopy(title)
        if (name.isEmpty()) return true
        val cut = name.length >= CUT_NAME || name.endsWith('\u2026') || name.endsWith("...")
        val said = folded(name)
        val held = folded(content)
        return said.isNotEmpty() && (said == held || cut && held.startsWith(said))
    }

    /** [title] without the " copy" that Duplicate adds, however often. */
    private fun withoutCopy(title: String): String {
        var name = title.trim()
        while (name.endsWith(" copy", ignoreCase = true)) name = name.dropLast(" copy".length).trimEnd()
        return name
    }

    private fun folded(text: String): String = buildString {
        text.trim().forEach { char ->
            if (!char.isWhitespace()) append(char.lowercaseChar()) else if (last() != ' ') append(' ')
        }
    }.trimStart { it in NO_NAME }.trimStart().trimEnd { it in NO_NAME || it in ".\u2026? " }

    /** List and quote marks: straight, curly, low and angle quotes, and the bullet. */
    private const val NO_NAME = "\"'\u201c\u201d\u201e\u2018\u2019\u00ab\u00bb#*-\u2022>"

    /** From this many characters on, or when it ends with dots, a name that the content starts with was cut from it. */
    private const val CUT_NAME = 60

    /**
     * The name an edited question is saved with. [typed] is what the name field holds, [title] and [question] are the
     * item as it was, [now] is the question as it is now. A name that was only the old question ([title] is it, or its
     * first 120 characters, or a copy's) follows the new one, so an old question never stays behind as the name of a
     * locked item. A name the person typed always stays.
     */
    fun questionName(typed: String, title: String, question: String, now: String): String {
        val old = question.trim()
        val unnamed = old.isNotEmpty() && typed.trim() == title.trim() &&
            withoutCopy(title).let { it == old || it == old.take(120).trim() }
        return if (unnamed && now.trim() != old) "" else typed
    }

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
