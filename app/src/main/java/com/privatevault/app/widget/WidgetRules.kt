package com.privatevault.app.widget

/**
 * A button of the home screen widget. [id] is what a widget's own settings keep and what a tap carries, so ids never
 * change. The order here is the order on the widget. [opensVault]: the button opens Nuvori and waits for the unlock
 * ([WidgetRequest]); Quick copy has its own window and unlock, and Lock needs none.
 */
internal enum class WidgetButton(val id: String, val opensVault: Boolean) {
    NOTE("note", true),
    SEARCH("search", true),
    QUICK_COPY("copy", false),
    ADD("add", true),
    LOCK("lock", false);

    companion object {
        fun of(id: String?): WidgetButton? = entries.firstOrNull { it.id == id }
    }
}

/**
 * How a widget draws its buttons: the first [shown] of them in [rows] rows of [columns]. [captions]: the name shows
 * under each icon. [wide]: one button with its name beside the icon.
 */
internal data class WidgetGrid(val shown: Int, val columns: Int, val captions: Boolean, val wide: Boolean = false) {
    val rows: Int get() = (shown + columns - 1) / columns
}

/** The widget's rules, plain Kotlin and tested in WidgetRulesTest. */
internal object WidgetRules {
    /** A new widget's buttons until the owner picks others. */
    val standard: List<WidgetButton> = listOf(WidgetButton.NOTE, WidgetButton.SEARCH, WidgetButton.QUICK_COPY, WidgetButton.ADD)

    /** The widget's own padding, both sides together (layout/widget_shortcuts.xml). */
    private const val PADDING = 16f
    /** The smallest button: Android's 48 dp touch target. */
    private const val TARGET = 48f
    private const val CAPTION_WIDTH = 50f
    private const val CAPTION_HEIGHT = 60f
    /** From here a single button has room for its name beside the icon. */
    private const val WIDE = 120f

    fun encode(buttons: Collection<WidgetButton>): String = buttons.sorted().joinToString(",") { it.id }

    /** The stored buttons, in the widget's order. An unknown id is left out; with none left, the standard ones. */
    fun decode(stored: String?): List<WidgetButton> =
        stored?.split(',')?.mapNotNull(WidgetButton::of)?.distinct()?.sorted()?.takeIf { it.isNotEmpty() } ?: standard

    /** [buttons] with [button] on or off. The last one stays: a widget without buttons can't be tapped. */
    fun toggle(buttons: List<WidgetButton>, button: WidgetButton, on: Boolean): List<WidgetButton> =
        (if (on) buttons + button else buttons - button).distinct().sorted().ifEmpty { buttons }

    /**
     * The grid for [count] buttons on a widget of [widthDp] by [heightDp]. Names show when every button has room for
     * one, in as few rows as that takes; otherwise only icons, and as many buttons as fit, the first ones first. With
     * large text ([fontScale]) a name needs more room. A launcher that doesn't tell the size (0) gets one row with names.
     */
    fun grid(count: Int, widthDp: Int, heightDp: Int, fontScale: Float = 1f): WidgetGrid {
        if (widthDp <= 0 || heightDp <= 0) return WidgetGrid(count, count, captions = true, wide = count == 1)
        val width = widthDp - PADDING
        val height = heightDp - PADDING
        val scale = fontScale.coerceAtLeast(1f)
        if (count == 1 && widthDp >= WIDE * scale) return WidgetGrid(1, 1, captions = true, wide = true)
        val named = (width / (CAPTION_WIDTH * scale)).toInt() to
            (height / (CAPTION_HEIGHT + CAPTION_TEXT * (scale - 1f))).toInt()
        val (columns, rows) = if (named.first * named.second >= count) named
            else (width / TARGET).toInt().coerceAtLeast(1) to (height / TARGET).toInt().coerceAtLeast(1)
        val shown = count.coerceAtMost(columns * rows)
        val used = (shown + columns - 1) / columns
        return WidgetGrid(shown, (shown + used - 1) / used, captions = named.first * named.second >= count)
    }

    private const val CAPTION_TEXT = 15f
}
