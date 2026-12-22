package com.privatevault.app.notes

import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/*
 * Note templates, Untick all and the Expires line (NOTE-3 + ESS-1; spec nuvori-build/top15/spec/note-templates.md).
 * The rules here need no rich-note model, so they can be tested on their own. Nuvori for Windows follows the same
 * rules (src/lib/noteTemplates.ts) and both run docs/rich-notes/note-template-vectors.json. Nothing here syncs.
 */

/** One entry of note-templates.json as stored. [NoteTemplates] reads its body through the normal rich-note reader. */
internal data class StoredNoteTemplate(
    val id: String,
    val group: String,
    val name: String,
    val description: String,
    val icon: String,
    val title: String,
    val plain: String,
    val encoded: String,
)

internal object NoteTemplateFile {
    const val FORMAT = "nuvori.notetemplates"
    const val VERSION = 1
    const val PLANS = "plans"
    const val DOCUMENTS = "documents"
    private val ID = Regex("^[a-z0-9-]{1,40}$")

    /** The templates in the file, in file order. A file of another format or a newer version gives none. */
    fun parse(json: String): List<StoredNoteTemplate> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        if (root.optString("format") != FORMAT || root.opt("version") != VERSION) return emptyList()
        val list = root.optJSONArray("templates") ?: return emptyList()
        val out = mutableListOf<StoredNoteTemplate>()
        for (index in 0 until list.length()) {
            val t = list.optJSONObject(index) ?: continue
            fun text(key: String): String? = (t.opt(key) as? String)?.takeIf { it.isNotBlank() }
            val id = text("id")?.takeIf { ID.matches(it) } ?: continue
            val group = text("group")?.takeIf { it == PLANS || it == DOCUMENTS } ?: continue
            if (out.any { it.id == id }) continue
            out += StoredNoteTemplate(id, group, text("name") ?: continue, text("description").orEmpty(), text("icon").orEmpty(),
                text("title") ?: continue, text("plain") ?: continue, text("encoded") ?: continue)
        }
        return out
    }
}

/** Untick all: when a note offers it. The rule on the document is in NoteTemplates.kt. */
internal object NoteTicks {
    /** A ticked line of a note's plain text, as the Notes list's "4 of 12" counts it (NotebookList). */
    private val TICKED_LINE = Regex("^\\s*☑(\\s|$)")
    private val TICKED_START = Regex("^(\\s*)☑")

    fun isTicked(line: String): Boolean = TICKED_LINE.containsMatchIn(line)

    /** True when a line of the note's plain text is ticked: then its menu offers Untick all. */
    fun hasTicked(plain: String): Boolean = plain.lineSequence().any(::isTicked)

    /** [text] with its leading ☑ (after spaces) made ☐. */
    fun untickStart(text: String): String = TICKED_START.replaceFirst(text, "$1☐")
}

/** The note page's calm Expires line, read from an "Expires" row of the note. */
internal object NoteExpiry {
    /** A date read from a note: a day, or a whole month ([day] null). */
    data class Date(val year: Int, val month: Int, val day: Int?)

    enum class Kind { EXPIRED, TODAY, END_OF_MONTH, TOMORROW, DAYS, MONTHS, YEARS }

    data class Line(val kind: Kind, val count: Int, val label: String)

    private val SHORT_MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val MONTH_NAMES = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september",
        "october", "november", "december")
    private const val MONTH_WORD = "([A-Za-z]{3,9}\\.?)"
    private val ISO_DAY = Regex("^([0-9]{4})-([0-9]{2})-([0-9]{2})$")
    private val ISO_MONTH = Regex("^([0-9]{4})-([0-9]{2})$")
    private val DAY_MONTH_YEAR = Regex("^([0-9]{1,2}) $MONTH_WORD,? ([0-9]{4})$")
    private val MONTH_DAY_YEAR = Regex("^$MONTH_WORD ([0-9]{1,2}),? ([0-9]{4})$")
    private val MONTH_YEAR = Regex("^$MONTH_WORD,? ([0-9]{4})$")
    private val CARD_MONTH = Regex("^([0-9]{1,2}) ?/ ?([0-9]{4}|[0-9]{2})$")
    private val DOTTED = Regex("^([0-9]{1,2})\\.([0-9]{1,2})\\.([0-9]{4})$")
    private val SLASHED = Regex("^([0-9]{1,2})/([0-9]{1,2})/([0-9]{4})$")
    /** Any run of spaces, as JavaScript's \s reads it (no-break spaces too), so both apps read the same values. */
    private val SPACES = Regex("[\\s\\p{Z}\\uFEFF]+")

    private fun monthNumber(word: String): Int? {
        val w = word.lowercase().removeSuffix(".")
        if (w == "sept") return 9
        val full = MONTH_NAMES.indexOf(w)
        if (full >= 0) return full + 1
        val short = MONTH_NAMES.indexOfFirst { it.take(3) == w }
        return if (short >= 0) short + 1 else null
    }

    private fun daysIn(year: Int, month: Int): Int = java.time.YearMonth.of(year, month).lengthOfMonth()

    private fun make(year: Int, month: Int, day: Int?): Date? {
        if (year !in 1900..2199 || month !in 1..12) return null
        if (day != null && day !in 1..daysIn(year, month)) return null
        return Date(year, month, day)
    }

    /** Reads one value the way the spec's table lists, or null. Digits are ASCII only, as on Windows. */
    fun parse(value: String): Date? {
        val v = value.replace(SPACES, " ").trim()
        ISO_DAY.matchEntire(v)?.let { m -> val (y, mo, d) = m.destructured; return make(y.toInt(), mo.toInt(), d.toInt()) }
        ISO_MONTH.matchEntire(v)?.let { m -> val (y, mo) = m.destructured; return make(y.toInt(), mo.toInt(), null) }
        DAY_MONTH_YEAR.matchEntire(v)?.let { m -> val (d, w, y) = m.destructured; return monthNumber(w)?.let { make(y.toInt(), it, d.toInt()) } }
        MONTH_DAY_YEAR.matchEntire(v)?.let { m -> val (w, d, y) = m.destructured; return monthNumber(w)?.let { make(y.toInt(), it, d.toInt()) } }
        MONTH_YEAR.matchEntire(v)?.let { m -> val (w, y) = m.destructured; return monthNumber(w)?.let { make(y.toInt(), it, null) } }
        CARD_MONTH.matchEntire(v)?.let { m ->
            val (mo, y) = m.destructured
            return make(if (y.length == 2) 2000 + y.toInt() else y.toInt(), mo.toInt(), null)
        }
        DOTTED.matchEntire(v)?.let { m -> val (d, mo, y) = m.destructured; return make(y.toInt(), mo.toInt(), d.toInt()) }
        SLASHED.matchEntire(v)?.let { m ->
            val (a, b, y) = m.destructured.toList().map(String::toInt)
            return when {
                a == b || a > 12 -> make(y, b, a)
                b > 12 -> make(y, a, b)
                else -> null
            }
        }
        return null
    }

    /** The note's expiry: the first "Expires | value" row or "Expires: value" line whose value reads as a date. */
    fun find(plain: String): Date? {
        for (raw in plain.lineSequence()) {
            val line = raw.trim()
            val label: String
            val value: String
            if (line.contains(" | ")) {
                val cells = line.split(" | ")
                label = cells[0]; value = cells.getOrElse(1) { "" }
            } else {
                val colon = line.indexOf(':')
                if (colon < 0) continue
                label = line.substring(0, colon); value = line.substring(colon + 1)
            }
            if (!label.trim().equals("expires", ignoreCase = true)) continue
            parse(value)?.let { return it }
        }
        return null
    }

    /** "30 Apr 2031", or "Apr 2031" for a month. */
    fun label(date: Date): String {
        val month = "${SHORT_MONTHS[date.month - 1]} ${date.year}"
        return if (date.day == null) month else "${date.day} $month"
    }

    /** How the line reads on [today], the device's local date. */
    fun line(date: Date, today: LocalDate): Line {
        val label = label(date)
        val endDay = date.day ?: daysIn(date.year, date.month)
        val end = LocalDate.of(date.year, date.month, endDay)
        val days = ChronoUnit.DAYS.between(today, end)
        return when {
            days < 0 -> Line(Kind.EXPIRED, 0, label)
            days == 0L -> Line(Kind.TODAY, 0, label)
            date.day == null && date.year == today.year && date.month == today.monthValue -> Line(Kind.END_OF_MONTH, 0, label)
            days == 1L -> Line(Kind.TOMORROW, 1, label)
            days < 60 -> Line(Kind.DAYS, days.toInt(), label)
            else -> {
                val months = (date.year - today.year) * 12 + (date.month - today.monthValue) - if (endDay < today.dayOfMonth) 1 else 0
                if (months < 24) Line(Kind.MONTHS, months, label) else Line(Kind.YEARS, months / 12, label)
            }
        }
    }

    /** The line for a note's plain text on [today], or null when the note has no readable Expires row. */
    fun forNote(plain: String, today: LocalDate = LocalDate.now()): Line? = find(plain)?.let { line(it, today) }
}
