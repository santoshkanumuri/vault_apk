package com.privatevault.app.security

/**
 * Which saved items read as being for the app the Quick copy tile was opened over ("For Splitwise"). Only a
 * suggestion for ordering a list the owner already sees after unlock: it never fills, links or saves anything,
 * so it may guess from names. The app's package and label stay in memory while the picker is open, as
 * [recentCodeApp]'s answer already does.
 *
 * An item is for the app when
 * - it is linked to the package: a login linked there by autofill ("package=identity" in its signatures), saved for
 *   it ("android://…@package/" as its website) or listed in its linked apps; or
 * - one of its distinctive words (title, and the website's host for a login) is one of the app's distinctive words
 *   (its label, and the company part of its package): "Steam" for the app labelled "Steam", "HDFC Millennia" for
 *   "HDFC Bank".
 * Linked items come first, then the rest in the order given. Plain Kotlin, so plain JVM tests run it.
 */
internal object AppItemMatch {
    /** At most this many items in the group, so the full list stays one short scroll away. */
    const val MAX_ITEMS = 3

    /** Words that say nothing about which app or company it is. */
    private val GENERIC = setOf(
        "com", "org", "net", "www", "co", "io", "in", "uk", "de", "us", "au", "ca", "eu", "me", "tv", "app", "apps",
        "android", "mobile", "client", "official", "the", "and", "for", "my", "your", "login", "sign", "signin",
        "account", "accounts", "pro", "plus", "lite", "free", "beta", "inc", "ltd", "llc", "bank", "banking", "card",
        "cards", "credit", "debit", "pay", "payments", "wallet", "online", "web", "mail", "email", "secure", "auth",
        "authenticator", "community", "social", "messenger", "chat", "video", "music", "game", "games", "store", "shop",
        "home", "main", "new", "old", "personal", "work", "business", "india", "global", "international",
    )

    /** Lowercase words of three or more letters or digits, not only digits, and not [GENERIC]. */
    fun words(text: String): Set<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 3 && !it.all(Char::isDigit) && it !in GENERIC }
            .toSet()

    /** The app's distinctive words: its label's, and the first distinctive segment of its package. */
    fun appWords(packageName: String, label: String?): Set<String> {
        val company = packageName.split('.').firstOrNull { it.lowercase() in words(it) }?.lowercase()
        return words(label.orEmpty()) + listOfNotNull(company)
    }

    /** The host's labels of a website ("https://store.steampowered.com/login" -> steampowered). */
    fun hostWords(website: String): Set<String> {
        val value = website.trim()
        if (value.startsWith("android://", ignoreCase = true)) return emptySet()
        val host = value.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':')
        return words(host.replace('.', ' '))
    }

    /** True when a login is tied to [packageName] by autofill, by an app website or by its linked apps. */
    fun linkedTo(packageName: String, website: String, signatures: String, linkedApps: String): Boolean {
        if (packageName.isBlank()) return false
        if (signatures.lineSequence().any { it.substringBefore('=') == packageName }) return true
        if (linkedApps.lineSequence().any { it.trim() == packageName }) return true
        val saved = website.trim()
        if (!saved.startsWith("android://", ignoreCase = true)) return false
        return saved.substring("android://".length).removeSuffix("/").substringAfterLast('@') == packageName
    }

    /**
     * The items of [items] that are for the app, best first, at most [MAX_ITEMS]. [fields] gives an item's title,
     * website ("" when it has none), autofill signatures and linked apps.
     */
    fun <T> pick(items: List<T>, packageName: String?, label: String?, fields: (T) -> ItemFields): List<T> {
        if (packageName.isNullOrBlank()) return emptyList()
        val keys = appWords(packageName, label)
        val linked = ArrayList<T>()
        val named = ArrayList<T>()
        for (item in items) {
            val f = fields(item)
            when {
                linkedTo(packageName, f.website, f.signatures, f.linkedApps) -> linked += item
                keys.isNotEmpty() && (words(f.title) + hostWords(f.website)).any { it in keys } -> named += item
            }
        }
        return (linked + named).take(MAX_ITEMS)
    }

    /** What [pick] reads of an item. */
    class ItemFields(val title: String, val website: String = "", val signatures: String = "", val linkedApps: String = "")
}
