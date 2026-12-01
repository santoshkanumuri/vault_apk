package com.privatevault.app.autofill

/*
 * Whether a Chromium browser sends its forms to Android Autofill (and so to Nuvori). Pure Kotlin, so JVM tests cover it.
 *
 * Chrome fills with Google's own autofill until the user picks "Autofill using another service" in its settings.
 * Chrome 135 and newer report that choice through an exported content provider that Google documents for password
 * managers (Android Developers Blog, "Chrome 3P autofill services update", Feb 2025; Chromium's
 * AutofillThirdPartyModeContentProvider): content://<package>.AutofillThirdPartyModeContentProvider/autofill_third_party_mode,
 * one row, column autofill_third_party_state, 1 = uses Android Autofill, 0 = uses its own. Older versions answer
 * with no cursor. Brave and Edge build on Chromium and may or may not ship the provider, so they are asked the same
 * way. Anything other than a clear 0 or 1 means "can't tell", never "off".
 */

internal const val THIRD_PARTY_MODE_AUTHORITY_SUFFIX = ".AutofillThirdPartyModeContentProvider"
internal const val THIRD_PARTY_MODE_PATH = "autofill_third_party_mode"
internal const val THIRD_PARTY_MODE_COLUMN = "autofill_third_party_state"

/** The provider authority a Chromium browser declares: its own package name plus the fixed suffix. */
internal fun thirdPartyModeAuthority(packageName: String): String = packageName + THIRD_PARTY_MODE_AUTHORITY_SUFFIX

/**
 * A browser whose setting Nuvori checks. [name] is used only when Android can't give the installed app's own label.
 * [googleAutofill]: its own autofill is Google's (Chrome), so the status can say so.
 * Each package is also listed in the manifest's <queries>, so Android 11 and newer let Nuvori see it.
 */
internal data class ThirdPartyModeBrowser(val packageName: String, val name: String, val googleAutofill: Boolean)

/** In order of preference when no default browser is chosen: Chrome first, as most phones ship it. */
internal val thirdPartyModeBrowsers: List<ThirdPartyModeBrowser> = listOf(
    ThirdPartyModeBrowser("com.android.chrome", "Chrome", googleAutofill = true),
    ThirdPartyModeBrowser("com.chrome.beta", "Chrome Beta", googleAutofill = true),
    ThirdPartyModeBrowser("com.brave.browser", "Brave", googleAutofill = false),
    ThirdPartyModeBrowser("com.microsoft.emmx", "Edge", googleAutofill = false),
)

internal enum class BrowserAutofillMode {
    /** "Autofill using another service" is on: the browser asks Android Autofill, which is Nuvori when Nuvori is chosen. */
    ANDROID_AUTOFILL,
    /** The browser fills with its own autofill (Google's, in Chrome) and never asks Nuvori. */
    BROWSER_OWN,
    /** No provider, an older version, an error or an unexpected answer. Never treated as off. */
    UNKNOWN,
}

/**
 * Reads the provider's answer. [columns] are the cursor's column names, null when there was no cursor.
 * [firstRow] holds the first row's values (Long for an integer cell, String for text, null otherwise), null when the
 * cursor had no row. Column names match without regard to case, as Android's Cursor.getColumnIndex does.
 */
internal fun browserAutofillMode(columns: List<String>?, firstRow: List<Any?>?): BrowserAutofillMode {
    if (columns == null || firstRow == null) return BrowserAutofillMode.UNKNOWN
    val index = columns.indexOfFirst { it.equals(THIRD_PARTY_MODE_COLUMN, ignoreCase = true) }
    if (index < 0 || index >= firstRow.size) return BrowserAutofillMode.UNKNOWN
    val state = when (val value = firstRow[index]) {
        is Long -> value
        is Int -> value.toLong()
        is String -> value.trim().toLongOrNull()
        else -> null
    }
    return when (state) {
        1L -> BrowserAutofillMode.ANDROID_AUTOFILL
        0L -> BrowserAutofillMode.BROWSER_OWN
        else -> BrowserAutofillMode.UNKNOWN
    }
}

/**
 * The package Android opens web links with. [resolved] is what Android picks for an https link; [handlers] are all
 * the apps that can open one. When no default is set, Android resolves to its chooser, which isn't a handler: null.
 */
internal fun defaultBrowserPackage(resolved: String?, handlers: Collection<String>): String? =
    resolved?.takeIf { it in handlers }

/** One checked browser that is installed, with what it reported. */
internal data class BrowserModeReport(val packageName: String, val mode: BrowserAutofillMode)

/**
 * The browser the green banner speaks for. [installed] are the checked browsers that are installed, in
 * [thirdPartyModeBrowsers] order. The default browser when it is one of them; when another browser is the default
 * (Firefox, Samsung Internet...), none, because those ask Android Autofill without a switch. With no default,
 * the first installed one (Chrome before the others).
 */
internal fun mainCheckedBrowser(installed: List<BrowserModeReport>, defaultBrowser: String?): BrowserModeReport? =
    if (defaultBrowser != null) installed.firstOrNull { it.packageName == defaultBrowser } else installed.firstOrNull()

internal enum class AutofillReadiness {
    /** Nuvori isn't Android's Autofill service. */
    SERVICE_OFF,
    /** Nuvori is the service, and the main browser uses it, can't tell, or isn't one that needs a switch. */
    READY,
    /** Nuvori is the service, but the main browser says it fills with its own autofill, so it never asks Nuvori. */
    MAIN_BROWSER_OFF,
}

/**
 * Whether the green "ready" banner may show. It may only when Nuvori is Android's Autofill service and either no
 * checked browser is installed, the main browser says it uses Android Autofill, or its setting can't be read.
 */
internal fun autofillReadiness(serviceSelected: Boolean, installed: List<BrowserModeReport>, defaultBrowser: String?): AutofillReadiness =
    when {
        !serviceSelected -> AutofillReadiness.SERVICE_OFF
        mainCheckedBrowser(installed, defaultBrowser)?.mode == BrowserAutofillMode.BROWSER_OWN -> AutofillReadiness.MAIN_BROWSER_OFF
        else -> AutofillReadiness.READY
    }
