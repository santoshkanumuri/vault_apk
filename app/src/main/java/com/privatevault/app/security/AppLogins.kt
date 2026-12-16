package com.privatevault.app.security

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import java.util.Locale

/*
 * Logins saved for an Android app. Google Password Manager, and Nuvori imports from it, store such a login with the
 * website "android://<certificate hash>@<package>/", for example "android://HMsJ…@com.hulu.plus/". The same account
 * usually works on the app's website too.
 *
 * Nuvori guesses that website from the package ("com.hulu.plus" -> "hulu.com"), but a guess never links anything:
 * [AppWebsiteCheck] asks the site for its Digital Asset Links file, and only when the site names this exact package
 * does the login offer Link. Nuvori for Windows applies the same rule (src/lib/appLogins.ts, app_websites.rs); both
 * read the vectors in app-login-vectors.json.
 */

/** Android's rule for an application ID: two or more segments, each a letter followed by letters, digits or underscores. */
private val PACKAGE = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
/** The certificate hash Google writes: URL-safe base64, sometimes with padding. */
private val HASH = Regex("^[A-Za-z0-9_=-]+$")
private val HOST_LABEL = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$")
private val COUNTRY = Regex("^[a-z]{2}$")
/** Top-level domains that a package's first segment may stand for, besides two-letter country codes. */
private val GENERIC_TLDS = setOf("com", "org", "net", "io", "app", "dev", "tv", "me", "co", "ai", "gg", "info", "biz", "edu", "gov")
/** Second-level names under a country code ("co.uk", "com.au"), where the site has one more segment. */
private val SECOND_LEVEL = setOf("co", "com", "org", "net", "ac", "gov", "edu", "ne", "or", "go", "gob")

/** The Android package of a login's website ("android://hash@com.hulu.plus/"), or null for any other website. */
internal fun androidPackage(website: String?): String? {
    val value = website.orEmpty().trim()
    if (value.length > 1024 || !value.startsWith("android://", ignoreCase = true)) return null
    val rest = value.substring("android://".length).removeSuffix("/")
    val parts = rest.split('@')
    if (parts.size > 2) return null
    if (parts.size == 2 && !HASH.matches(parts[0])) return null
    val packageName = parts.last()
    return packageName.takeIf { it.length <= 255 && PACKAGE.matches(it) }
}

/**
 * The certificate hash of a login's website ("android://<hash>@<package>/"), without base64 padding, or null when the
 * website is not an app website or names no hash. Compare it with [googleCertificateHash] only through [savedForApp].
 */
internal fun androidCertificateHash(website: String?): String? {
    if (androidPackage(website) == null) return null
    val parts = website.orEmpty().trim().substring("android://".length).removeSuffix("/").split('@')
    return parts.takeIf { it.size == 2 }?.get(0)?.trimEnd('=')?.takeIf { it.isNotEmpty() }
}

/**
 * Google Password Manager's name for an app's signing certificate: SHA-512 of the DER certificate, in URL-safe base64
 * without padding (Google writes the padding; [androidCertificateHash] drops it). Chromium's `affiliation_utils.h`
 * defines it: `openssl x509 -outform DER | openssl sha -sha512 -binary | base64 | tr '+/' '-_'`.
 */
internal fun googleCertificateHash(der: ByteArray): String =
    java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-512").digest(der))

/**
 * True when a login's [website] is "android://<hash>@<package>/" for exactly [packageName] (package names are
 * case-sensitive) and the hash is one of [certificateHashes], the [googleCertificateHash] values of the signing
 * certificates Android reports for that installed app. Then the login belongs to this app as surely as a link
 * ([loginAuthorized]): the same package, signed with the same key. A website without a hash never matches.
 */
internal fun savedForApp(website: String, packageName: String, certificateHashes: Set<String>): Boolean {
    if (certificateHashes.isEmpty() || androidPackage(website) != packageName) return false
    val hash = androidCertificateHash(website) ?: return false
    return hash in certificateHashes
}

/** True for a login saved for an Android app rather than a website. */
internal fun isAndroidAppLogin(entry: VaultEntry): Boolean =
    entry.type == EntryType.PASSWORD && androidPackage(entry.tertiaryValue) != null

/**
 * The site a package names, read backwards: "com.hulu.plus" -> "hulu.com", "uk.co.bbc.iplayer" -> "bbc.co.uk". Null
 * when the first segment isn't a known top-level domain or a segment can't be a host name. Only a guess: the site
 * still has to confirm the app ([AppWebsiteCheck]).
 */
internal fun appSiteGuess(packageName: String): String? {
    val labels = packageName.lowercase(Locale.ROOT).split('.')
    val tld = labels[0]
    val country = COUNTRY.matches(tld)
    if (tld !in GENERIC_TLDS && !country) return null
    val size = if (country && labels.getOrNull(1) in SECOND_LEVEL) 3 else 2
    if (labels.size < size) return null
    val site = labels.take(size).reversed()
    return if (site.all(HOST_LABEL::matches)) site.joinToString(".") else null
}

/**
 * The website to show a logo for on a login saved for an app: the first website it also fills on, else the guessed
 * site. A logo is only a picture from the built-in set or one synced from Windows, so the guess is fine here; nothing
 * is downloaded for it. Null for a login saved for a website, which keeps its own.
 */
internal fun appLoginIconSite(entry: VaultEntry): String? {
    val packageName = androidPackage(entry.tertiaryValue) ?: return null
    return linkedWebsites(entry.autofillOrigins).firstOrNull { httpsOrigin(it) != null } ?: appSiteGuess(packageName)
}

/** The site a login's logo comes from: [appLoginIconSite] for an app login, else its website. */
internal fun loginIconSite(entry: VaultEntry): String = appLoginIconSite(entry) ?: entry.tertiaryValue

/** "Websites" or "Android apps" on the Passwords list; [ALL] shows both. */
internal enum class LoginSource { ALL, WEBSITES, APPS }

internal fun matchesLoginSource(entry: VaultEntry, source: LoginSource): Boolean = when (source) {
    LoginSource.ALL -> true
    LoginSource.WEBSITES -> !isAndroidAppLogin(entry)
    LoginSource.APPS -> isAndroidAppLogin(entry)
}

/**
 * True when a Digital Asset Links file names [packageName] as an app of the site, for opening the site's links
 * (`handle_all_urls`, which most sites publish) or for sharing sign-in details (`get_login_creds`). The package must
 * match exactly; package names are case-sensitive.
 */
internal fun assetLinksNameApp(json: String, packageName: String): Boolean = runCatching {
    val statements = org.json.JSONArray(json)
    (0 until statements.length()).any { index ->
        val statement = statements.optJSONObject(index) ?: return@any false
        val relations = statement.optJSONArray("relation") ?: return@any false
        val related = (0 until relations.length()).any { relations.optString(it) in APP_SITE_RELATIONS }
        val target = statement.optJSONObject("target") ?: return@any false
        related && target.optString("namespace") == "android_app" && target.optString("package_name") == packageName
    }
}.getOrDefault(false)

private val APP_SITE_RELATIONS = setOf("delegate_permission/common.handle_all_urls", "delegate_permission/common.get_login_creds")

/**
 * The https origin that confirms [packageName]: the guessed site, else its "www." name. [fetch] returns the text of
 * https://<host>/.well-known/assetlinks.json or null, so tests run without a network.
 */
internal fun confirmedAppOrigin(packageName: String, fetch: (String) -> String?): String? {
    val site = appSiteGuess(packageName) ?: return null
    return listOf(site, "www.$site").firstOrNull { host -> fetch(host)?.let { assetLinksNameApp(it, packageName) } == true }
        ?.let { "https://$it" }
}
