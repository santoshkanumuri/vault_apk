package com.privatevault.app.widget

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A tapped widget button that opens the vault, waiting in memory until the unlocked vault can act on it. It carries
 * nothing but which button it was. Leaving Nuvori without unlocking is a "no": [left] drops it, so a later, ordinary
 * unlock never opens a note nobody asks for anymore. Plain Kotlin, main thread only.
 */
internal object WidgetRequest {
    /** A tap that never got its unlock within this long is dropped too. */
    const val MAX_AGE_MS = 5 * 60_000L

    private val pending = MutableStateFlow<WidgetButton?>(null)
    val waiting: StateFlow<WidgetButton?> = pending.asStateFlow()
    private var askedAt = 0L
    private var seen = false

    /** The tap. Buttons that don't open the vault are ignored. */
    fun offer(button: WidgetButton, nowMs: Long) {
        if (!button.opensVault) return
        askedAt = nowMs
        seen = false
        pending.value = button
    }

    /** Nuvori is in front with the request. Only from now on can [left] drop it: the stop of an earlier visit may still arrive. */
    fun shown() { seen = pending.value != null }

    /** The person left Nuvori. */
    fun left() { if (seen) clear() }

    /** The request, once, if it is still fresh. Nothing is kept after. */
    fun take(nowMs: Long): WidgetButton? {
        val button = pending.value?.takeIf { nowMs - askedAt in 0..MAX_AGE_MS }
        clear()
        return button
    }

    fun clear() {
        pending.value = null
        seen = false
    }
}
