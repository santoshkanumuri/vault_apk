package com.privatevault.app.security

import com.privatevault.app.passkeys.PasskeyCallerCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * Asks an app's website whether the app is its own ([confirmedAppOrigin]), for "Also use on" on a login saved for an
 * Android app. One https GET of `/.well-known/assetlinks.json`, only to the guessed site and its "www." name, without
 * redirects, capped like the passkey check ([PasskeyCallerCheck.fetchSmall]). Answers are kept in memory for an hour,
 * so opening the same login again sends nothing.
 *
 * Google saves a SHA-512 hash of the app's certificate and sites list SHA-256 fingerprints, so the two can't be
 * compared. The package is enough here: the site comes from the package Google saved, and only that site can publish
 * the file that names it. Linking stays the person's choice.
 */
internal object AppWebsiteCheck {
    private const val KEEP_MILLIS = 60L * 60 * 1000

    private class Answer(val origin: String?, val at: Long)
    private val answers = ConcurrentHashMap<String, Answer>()

    private fun now(): Long = System.nanoTime() / 1_000_000

    /** The website that lists [packageName] as its own, as "https://hulu.com", or null. Never throws. */
    suspend fun confirmedWebsite(packageName: String): String? {
        answers[packageName]?.takeIf { now() - it.at < KEEP_MILLIS }?.let { return it.origin }
        val origin = withContext(Dispatchers.IO) {
            runCatching {
                confirmedAppOrigin(packageName) { host -> PasskeyCallerCheck.fetchSmall(URL("https://$host/.well-known/assetlinks.json")) }
            }.getOrNull()
        }
        answers[packageName] = Answer(origin, now())
        return origin
    }
}
