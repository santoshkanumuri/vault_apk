package com.privatevault.app.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A site's "Open in authenticator app" link (otpauth://totp/…), turning on two-step sign-in (CODE-3). Nuvori never
 * saves it as it arrives: the link only opens Add code with its fields filled once the vault is unlocked, and the
 * owner saves it there or not. The link holds the setup key, so it is kept in memory only, for [MAX_AGE_MS], and
 * handed over once. Nothing here is ever logged. Plain Kotlin, so plain JVM tests run it.
 */
internal object SetupLinks {
    /** A link not taken within this long (the vault stayed locked) is dropped. */
    const val MAX_AGE_MS = 5 * 60_000L

    /** Links longer than this are refused, as Totp.parse refuses them. */
    private const val MAX_LENGTH = 4096

    /** True for text that reads as a TOTP setup link: what a site's link or a paste into the key field brings. */
    fun isSetupLink(text: String): Boolean {
        val value = text.trim()
        return value.length <= MAX_LENGTH && value.startsWith("otpauth://totp/", ignoreCase = true)
    }

    /** [requested] while no link waits. */
    const val NONE = 0L

    private class Pending(val link: String, val at: Long) {
        /** The open vault took it up ([pickUp]): it opened Add code or asked about it. */
        var pickedUp = false
    }

    private val pending = MutableStateFlow<Pending?>(null)
    private val waiting = MutableStateFlow(NONE)
    private var lastId = NONE

    /** The waiting link's number, or [NONE]. Each link gets its own, so tapping a link again is news too. */
    val requested: StateFlow<Long> = waiting.asStateFlow()

    /** Keeps [link] for the vault to take, replacing an earlier one. Anything that isn't a setup link is ignored. */
    fun offer(link: String, nowMs: Long) {
        if (!isSetupLink(link)) return
        pending.value = Pending(link.trim(), nowMs)
        waiting.value = ++lastId
    }

    /** True when a link waits and is still fresh; a stale one is dropped here. */
    fun waiting(nowMs: Long): Boolean {
        val current = pending.value ?: return false
        if (nowMs - current.at in 0..MAX_AGE_MS) return true
        clear()
        return false
    }

    /**
     * The waiting link, still kept, for the open vault to act on or ask about; null when there is none or it is stale.
     * From now on [vaultLocked] drops it.
     */
    fun pickUp(nowMs: Long): String? {
        if (!waiting(nowMs)) return null
        return pending.value?.also { it.pickedUp = true }?.link
    }

    /** The vault locks: drops a link it had taken up. One that only just arrived stays for the next unlock. */
    fun vaultLocked() {
        if (pending.value?.pickedUp == true) clear()
    }

    /** The waiting link, once, if it is still fresh; null otherwise. Either way nothing is kept after. */
    fun take(nowMs: Long): String? {
        val current = pending.value
        pending.value = null
        waiting.value = NONE
        return current?.takeIf { nowMs - it.at in 0..MAX_AGE_MS }?.link
    }

    /** Drops a waiting link without using it. */
    fun clear() {
        pending.value = null
        waiting.value = NONE
    }
}
