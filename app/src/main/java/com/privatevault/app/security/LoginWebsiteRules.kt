package com.privatevault.app.security

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry

/** The https origin of a login's own website: an https address, or a bare host such as "example.com/login". Never http. */
internal fun websiteOrigin(website: String): String? {
    val text = website.trim()
    return httpsOrigin(text) ?: text.takeIf { it.isNotEmpty() && "://" !in it }?.let { httpsOrigin("https://$it") }
}

/** What the login editor does with a website typed into "Add a website". */
internal sealed interface NewLinkedWebsite {
    /** Adding links this https origin. */
    data class Ready(val origin: String) : NewLinkedWebsite
    /** Not an https website: http, another scheme, or not an address at all. */
    data object NotHttps : NewLinkedWebsite
    /** The login's own website: it fills there already. */
    data object MainWebsite : NewLinkedWebsite
    /** Already in the list. */
    data object AlreadyLinked : NewLinkedWebsite
}

/** Checks [input] for the editor. Null while it is empty. [website] and [autofillOrigins] are the editor's current values. */
internal fun newLinkedWebsite(input: String, website: String, autofillOrigins: String): NewLinkedWebsite? {
    if (input.isBlank()) return null
    val origin = websiteOrigin(input) ?: return NewLinkedWebsite.NotHttps
    return when {
        origin == websiteOrigin(website) -> NewLinkedWebsite.MainWebsite
        origin in linkedWebsites(autofillOrigins) -> NewLinkedWebsite.AlreadyLinked
        else -> NewLinkedWebsite.Ready(origin)
    }
}

/** How a saved login relates to the website where autofill offers to save a password. */
internal enum class SaveMatch {
    /** Its website (an https address or a bare host) or one of its linked websites is this origin. */
    EXACT,
    /** One of them is another page of the same site, such as example.com for accounts.example.com. */
    SAME_SITE,
}

/**
 * Where [entry] stands for a password saved at [origin]. Same site means an equal registrable domain under the full
 * Public Suffix List, private section included, so a.github.io and b.github.io stay apart. http websites never
 * count. Null for anything but a login, or when [origin] is not an exact https origin.
 */
internal fun browserSaveMatch(entry: VaultEntry, origin: String): SaveMatch? {
    if (entry.type != EntryType.PASSWORD || httpsOrigin(origin) != origin) return null
    val saved = savedLoginOrigins(entry)
    if (origin in saved) return SaveMatch.EXACT
    val site = registrableDomain(origin) ?: return null
    return SaveMatch.SAME_SITE.takeIf { saved.any { registrableDomain(it) == site } }
}

/** The saved website that makes [entry] a same-site match for [origin], to name it; null for any other match. */
internal fun sameSiteSavedWebsite(entry: VaultEntry, origin: String): String? {
    if (browserSaveMatch(entry, origin) != SaveMatch.SAME_SITE) return null
    val site = registrableDomain(origin) ?: return null
    return savedLoginOrigins(entry).firstOrNull { registrableDomain(it) == site }
}

/**
 * The logins a password saved here could update, so autofill offers Update instead of a duplicate. They name the
 * same account ([sameAccount] with [username]), or any account when the form had none for certain ([anyAccount]).
 * A website ([origin]) lists exact matches first, then same-site ones, each in [entries] order; an app lists the
 * logins linked to its package and signing identity.
 */
internal fun loginSaveCandidates(
    entries: List<VaultEntry>,
    origin: String?,
    packageName: String,
    identity: String,
    username: String,
    anyAccount: Boolean,
): List<VaultEntry> {
    val accounts = entries.filter { it.type == EntryType.PASSWORD &&
        (if (anyAccount) it.primaryValue.isNotBlank() else sameAccount(it.primaryValue, username)) }
    if (origin == null) return accounts.filter { loginAuthorized(it, packageName, identity) }
    return accounts.mapNotNull { entry -> browserSaveMatch(entry, origin)?.let { entry to it } }
        .sortedBy { it.second.ordinal }.map { it.first }
}

/** True when [entry] already fills at [origin] without asking: the same origin test as [loginAuthorizedForDestination]. */
private fun linkedToOrigin(entry: VaultEntry, origin: String): Boolean =
    httpsOrigin(entry.tertiaryValue) == origin || entry.autofillOrigins.lineSequence().any { it == origin }

/**
 * True when updating [entry] with a password saved at [origin] also links it there: its website is a bare host or
 * another page of the same site. The update dialog says so before the user confirms.
 */
internal fun browserUpdateLinks(entry: VaultEntry, origin: String): Boolean =
    browserSaveMatch(entry, origin) != null && !linkedToOrigin(entry, origin)

/**
 * [entry] with [password] saved at [origin], linked to [origin] when [browserUpdateLinks]. Everything else stays,
 * and the database keeps the replaced password in Previous passwords.
 */
internal fun updatedForBrowserSave(entry: VaultEntry, origin: String, password: String, now: Long): VaultEntry {
    require(password.isNotEmpty() && browserSaveMatch(entry, origin) != null)
    val updated = entry.copy(secondaryValue = password, updatedAt = now)
    return if (linkedToOrigin(updated, origin)) updated
    else updated.copy(autofillOrigins = withLinkedWebsite(updated.autofillOrigins, origin))
}
