package com.privatevault.app.security

import java.net.URI
import java.util.Locale

/*
 * A login's linked websites: the https origins that "Fill and link" in the autofill picker, a password update on
 * another page of the same site, or the login editor added to it. They live in the synced `autofillOrigins` field,
 * one per line, which Nuvori for Windows and older versions read too. So an edit here changes only the line it
 * adds or removes and keeps every other line exactly as stored.
 */

/** The linked websites to show, in stored order: trimmed, blank lines skipped, each once. */
internal fun linkedWebsites(autofillOrigins: String): List<String> =
    autofillOrigins.lineSequence().map(String::trim).filter(String::isNotEmpty).distinct().toList()

/** [autofillOrigins] with [origin] added as the last line, unless that exact line is there. Blank lines are dropped. */
internal fun withLinkedWebsite(autofillOrigins: String, origin: String): String {
    require(origin.isNotBlank() && origin == origin.trim() && origin.none { it == '\n' || it == '\r' })
    val lines = autofillOrigins.lineSequence().filter(String::isNotBlank).toList()
    return (if (origin in lines) lines else lines + origin).joinToString("\n")
}

/** [autofillOrigins] without the line that shows as [website] (compared trimmed). Blank lines are dropped. */
internal fun withoutLinkedWebsite(autofillOrigins: String, website: String): String =
    autofillOrigins.lineSequence().filter { it.isNotBlank() && it.trim() != website.trim() }.joinToString("\n")

/** How a website reads in a list: "https://accounts.example.com" shows as "accounts.example.com". */
internal fun websiteLabel(website: String): String = website.trim().removePrefix("https://")

/**
 * The address "Open website" hands to the browser, or null when [value] is not one. Only http and https open, and
 * a bare host such as "example.com/login" opens over https. An address with a user name before the host
 * ("https://bank.example@other.example") never opens, because it hides where it leads.
 */
internal fun websiteToOpen(value: String): String? {
    val text = value.trim()
    if (text.isEmpty() || text.length > MAX_OPEN_LENGTH || '\\' in text ||
        text.any { it.isWhitespace() || it.isISOControl() }) return null
    val typedScheme = "://" in text
    val address = if (typedScheme) text else "https://$text"
    val uri = try { URI(address) } catch (_: Exception) { return null }
    val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
    if ((scheme != "https" && scheme != "http") || uri.rawUserInfo != null) return null
    val host = uri.host?.takeIf { it.isNotEmpty() } ?: return null
    // Without a scheme, only something that looks like a domain opens: "Home router" or "bank" stay plain text.
    if (!typedScheme && '.' !in host) return null
    // Android matches intent schemes case-sensitively, so "HTTPS://" would find no browser.
    return scheme + address.substring(scheme.length)
}

private const val MAX_OPEN_LENGTH = 2048
