package com.privatevault.app.autofill

import com.privatevault.app.security.httpsOrigin
import com.privatevault.app.security.registrableDomain
import com.privatevault.app.security.trustedBrowser

/** How long after a login fill the same app or site may open the account picker without another fingerprint. */
internal const val SIGN_IN_WINDOW_MS = 30_000L

/** However long the picker stayed open, the window never outlives its fingerprint by more than this. */
internal const val SIGN_IN_WINDOW_MAX_MS = 120_000L

/**
 * Where one sign-in happens. A website is its registrable domain in one verified browser ([site]); an app is its
 * package and signing identity ([site] is null). Two scopes are the same sign-in only when they are equal.
 */
internal data class SignInScope(val packageName: String, val identity: String, val site: String?)

/**
 * The scope of a login request, or null when it always needs its own unlock:
 * - [unverified]: a browser or page Nuvori can't confirm;
 * - [embeddedWebView]: a web page inside an app, whose site only the app vouches for;
 * - a browser that reports no canonical https origin, or a host without a registrable domain (an IP address);
 * - [codeOrNewPassword]: a code step, a sign-up or a change-password form.
 */
internal fun signInScope(packageName: String, identity: String, origin: String?, unverified: Boolean, embeddedWebView: Boolean,
    codeOrNewPassword: Boolean): SignInScope? {
    if (packageName.isBlank() || identity.isBlank() || unverified || embeddedWebView || codeOrNewPassword) return null
    if (origin == null) return if (trustedBrowser(packageName, identity)) null else SignInScope(packageName, identity, null)
    if (!trustedBrowser(packageName, identity) || httpsOrigin(origin) != origin) return null
    return SignInScope(packageName, identity, registrableDomain(origin) ?: return null)
}

/**
 * The one open sign-in window: [scope], what it holds and when it ends. Times are elapsedRealtime values, passed in so
 * tests need no clock. Using the window never moves its end: only a new fingerprint or master password opens another.
 */
internal class SignInWindowStore<T : Any> {
    class Window<T>(val scope: SignInScope, val value: T, val unlockedAt: Long, val endsAt: Long)

    private var window: Window<T>? = null

    /** Opens a window when a fill closes the picker at [now]; replaces any other. Null when the fingerprint is too old. */
    @Synchronized fun open(scope: SignInScope, value: T, unlockedAt: Long, now: Long): Window<T>? {
        val endsAt = minOf(now + SIGN_IN_WINDOW_MS, unlockedAt + SIGN_IN_WINDOW_MAX_MS)
        window = if (unlockedAt in 1..now && now < endsAt) Window(scope, value, unlockedAt, endsAt) else null
        return window
    }

    /** The open window for exactly [scope]. A late look ends it. */
    @Synchronized fun peek(scope: SignInScope, now: Long): Window<T>? {
        val open = window ?: return null
        if (now !in open.unlockedAt until open.endsAt) { window = null; return null }
        return open.takeIf { it.scope == scope }
    }

    /**
     * Autofill was asked for a field in [packageName]. Another app ends the window, and so does another site in the same
     * browser ([origin], null when the page has no login field Nuvori can place). True when it ended one.
     */
    @Synchronized fun leave(packageName: String, identity: String, origin: String?): Boolean {
        val scope = window?.scope ?: return false
        val sameApp = scope.packageName == packageName && scope.identity == identity
        val sameSite = scope.site == null || origin == null || registrableDomain(origin) == scope.site
        if (sameApp && sameSite) return false
        window = null
        return true
    }

    @Synchronized fun end() { window = null }
    val isOpen: Boolean @Synchronized get() = window != null
}
