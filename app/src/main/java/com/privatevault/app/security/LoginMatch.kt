package com.privatevault.app.security

import java.net.IDN
import java.util.Locale

/*
 * Which saved logins belong to a web page. Nuvori for Windows and the browser extension use the same rule
 * (`src-tauri/src/login_match.rs`), and both apps check it against the same test vectors
 * (`src/test/resources/autofill-vectors/match-vectors.json` here, `shared/match-vectors.json` there).
 *
 * A login's sites are its website and its linked websites (`autofillOrigins`, one per line), each read as an https
 * origin by [loginSiteOrigin].
 * - Exact: the page is one of them, or the "www." twin of one ([wwwTwins]). Suggested and filled like a linked login.
 * - Same site: not exact, but one of them has the page's registrable domain under the full Public Suffix List (private
 *   section included, so a.github.io and b.github.io stay apart). Any subdomain may be run by someone else, so callers
 *   only list these in the picker's labelled section and fill them after a tap ([sameSiteSavedOrigin]).
 * The page must be a canonical https origin, as a browser reports it. An http page matches nothing.
 */

/** How a saved login relates to a page. */
internal enum class LoginMatch { EXACT, SAME_SITE, NONE }

/**
 * A saved website or linked website as an https origin, or null. Reads an https address, a host typed without a scheme
 * ("github.com/login", with an optional port), or an http address, which counts as its https origin (the http default
 * port 80 is dropped, any other port kept). Never the reverse. A Unicode host counts as its ASCII (punycode) form,
 * as a browser reports it. Spaces, control characters, a backslash or a user name before the host are refused.
 */
internal fun loginSiteOrigin(value: String): String? {
    val text = value.trim()
    if (text.isEmpty() || text.any { it.isWhitespace() || it.isISOControl() } || '\\' in text) return null
    val lower = text.lowercase(Locale.ROOT)
    val http = lower.startsWith("http://")
    val https = when {
        lower.startsWith("https://") -> text
        http -> "https://" + text.substring("http://".length)
        "://" in text -> return null
        else -> "https://$text"
    }
    val origin = httpsOrigin(withAsciiHost(https) ?: return null) ?: return null
    return if (http) origin.removeSuffix(":80") else origin
}

/** The https origins of a login's [website] and [linked] websites (one per line), in that order, each once. */
internal fun loginSiteOrigins(website: String, linked: String): List<String> =
    (sequenceOf(website) + linked.lineSequence()).mapNotNull(::loginSiteOrigin).distinct().toList()

/**
 * True when one canonical https origin is the "www." twin of the other: a registrable domain and "www." of it, on the
 * same port ("https://example.com" and "https://www.example.com"). Not for other subdomains, a second "www.", a host
 * that is not a registrable domain (accounts.example.com, github.io) or an IP address.
 */
internal fun wwwTwins(first: String, second: String): Boolean {
    val (firstHost, firstPort) = hostAndPort(first) ?: return false
    val (secondHost, secondPort) = hostAndPort(second) ?: return false
    if (firstPort != secondPort) return false
    val bare = when {
        firstHost == "www.$secondHost" -> secondHost
        secondHost == "www.$firstHost" -> firstHost
        else -> return false
    }
    return registrableDomainOfHost(bare) == bare
}

/** True when a login with this [website] and these [linked] websites fills on [page] without asking. */
internal fun loginFillsExactly(website: String, linked: String, page: String): Boolean =
    httpsOrigin(page) == page && loginSiteOrigins(website, linked).any { it == page || wwwTwins(it, page) }

/**
 * The saved origin that makes a login a same-site match for [page], to name it: the first of its sites with the
 * page's registrable domain. Null when the login fills there exactly, matches nothing, or [page] is not a canonical
 * https origin. IP addresses and public suffixes have no registrable domain, so they are never same site.
 */
internal fun sameSiteLoginOrigin(website: String, linked: String, page: String): String? {
    if (loginFillsExactly(website, linked, page) || httpsOrigin(page) != page) return null
    val site = registrableDomain(page) ?: return null
    return loginSiteOrigins(website, linked).firstOrNull { registrableDomain(it) == site }
}

/** Where a login with this [website] and these [linked] websites stands on [page]. */
internal fun loginMatch(website: String, linked: String, page: String): LoginMatch = when {
    loginFillsExactly(website, linked, page) -> LoginMatch.EXACT
    sameSiteLoginOrigin(website, linked, page) != null -> LoginMatch.SAME_SITE
    else -> LoginMatch.NONE
}

/** "https://host" or "https://host:port" split into host and port ("" for the default). */
private fun hostAndPort(origin: String): Pair<String, String>? {
    if (!origin.startsWith("https://")) return null
    val authority = origin.substring("https://".length)
    return authority.substringBefore(':') to authority.substringAfter(':', "")
}

/**
 * Characters that Java's IDNA 2003 conversion ([IDN.toASCII]) and browsers (UTS #46, non-transitional) turn into
 * different hosts: "straße" is "strasse" for Java but "xn--strae-oqa" for a browser, another domain. A host with one
 * of them never matches, rather than matching the wrong site.
 */
private const val IDNA_DEVIATIONS = "ßς‌‍"

/**
 * [url] ("https://" and the rest) with a Unicode host converted to ASCII, as a browser reports it: "https://bücher.example"
 * becomes "https://xn--bcher-kva.example". [url] itself when the host is ASCII; [httpsOrigin] then checks the rest.
 * Null when the conversion fails, the host has an [IDNA_DEVIATIONS] character, or a user name or IPv6 literal
 * comes first, so an address Nuvori can't read the way a browser does never matches.
 */
private fun withAsciiHost(url: String): String? {
    if (url.all { it.code < 0x80 }) return url
    val start = "https://".length
    val end = url.indexOfAny(charArrayOf('/', '?', '#'), start).let { if (it < 0) url.length else it }
    val authority = url.substring(start, end)
    if ('@' in authority || '[' in authority) return null
    val host = authority.substringBefore(':')
    if (host.all { it.code < 0x80 }) return url
    if (host.any { it in IDNA_DEVIATIONS }) return null
    val ascii = runCatching { IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES) }.getOrNull() ?: return null
    if (ascii.isEmpty() || ascii.any { it.code >= 0x80 }) return null
    return url.substring(0, start) + ascii + url.substring(start + host.length)
}
