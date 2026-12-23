package com.privatevault.app.forms

import java.net.URI
import java.util.Locale

/*
 * Rules shared by the add and edit screens for logins, questions, profiles, notes and authenticator codes
 * (VaultUi.kt's EntryEditor and AuthenticatorUi.kt): the name an item gets when its name is left empty, and when a
 * code's settings can't be used. The saved fields are the ones these screens have always written, so nothing about
 * stored or synced items changes. Plain Kotlin, tested in ItemFormRulesTest.
 */

/** A login's website as a short name: its host without "www.", in lower case. Empty when there's no website. */
internal fun siteName(website: String): String {
    val value = website.trim()
    if (value.isEmpty()) return ""
    val withScheme = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(value)) value else "https://$value"
    val host = runCatching { URI(withScheme).host }.getOrNull()
        ?: value.substringAfter("://").substringBefore('/').substringBefore('?')
    return host.removePrefix("www.").lowercase(Locale.ROOT)
}

/** The name to save: what was typed, or else [fallback] (a login's site, a question's text), cut to 120 characters. */
internal fun nameToSave(typed: String, fallback: String): String = typed.trim().ifEmpty { fallback.trim().take(120) }

/** The most characters an item's name can have, as in the editors. Released PCs refuse a much longer one, and then hold back this phone's later changes. */
private const val MAX_NAME_CHARS = 300

/** [name] cut to [max] characters, never inside a character that takes two (an emoji). */
internal fun shortName(name: String, max: Int = MAX_NAME_CHARS): String {
    if (name.length <= max) return name
    val end = if (name[max - 1].isHighSurrogate()) max - 1 else max
    return name.substring(0, end).trimEnd()
}

/** What Duplicate calls the copy of [title]. */
internal fun copyName(title: String): String = shortName(title, MAX_NAME_CHARS - " copy".length) + " copy"

/** A code's digits that can't be used: not a number from 6 to 8. */
internal fun digitsUnusable(digits: String): Boolean = digits.trim().toIntOrNull()?.let { it !in 6..8 } ?: true

/** A code's period that can't be used: not a number of seconds from 1 to 300. */
internal fun periodUnusable(period: String): Boolean = period.trim().toIntOrNull()?.let { it !in 1..300 } ?: true

/** True for the settings nearly every site uses (SHA1, 6 digits, 30 seconds), so the settings can stay folded away. */
internal fun usualCodeSettings(algorithm: String, digits: String, period: String): Boolean =
    algorithm.trim().uppercase(Locale.ROOT) == "SHA1" && digits.trim() == "6" && period.trim() == "30"

/** The algorithms a code can use, in the order they're offered. */
internal val codeAlgorithms = listOf("SHA1", "SHA256", "SHA512")
