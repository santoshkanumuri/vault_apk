package com.privatevault.app.autofill

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri

/** One installed browser from [thirdPartyModeBrowsers], as checked just now. Nothing here is secret. */
internal data class BrowserAutofillStatus(
    val browser: ThirdPartyModeBrowser,
    /** The installed app's own label, or the browser's usual name. */
    val label: String,
    val mode: BrowserAutofillMode,
    /** Nuvori trusts this build's signing certificate; Chrome Beta and other test builds are not. */
    val verified: Boolean,
    /** The browser's documented autofill settings page can be opened. */
    val canOpenSetting: Boolean,
) {
    val line: BrowserLine get() = browserLine(mode, verified, browser.googleAutofill)
}

internal data class BrowserAutofillCheck(val browsers: List<BrowserAutofillStatus>, val defaultBrowser: String?) {
    val reports: List<BrowserModeReport> get() = browsers.map { BrowserModeReport(it.browser.packageName, it.mode) }
}

/**
 * Asks each installed browser in [thirdPartyModeBrowsers] for its "Autofill using another service" setting, all at
 * once, waiting at most [THIRD_PARTY_MODE_TIMEOUT_MS]: a browser that doesn't answer in time reads as "can't tell".
 * Cross-process calls that can start the browser's process: call this off the main thread, and only on a screen
 * that shows the result. Reads one integer per browser and never writes anything.
 * [verified] says whether Nuvori trusts the installed package as a browser (its signing certificate).
 */
internal fun checkBrowserAutofill(context: Context, verified: (String) -> Boolean): BrowserAutofillCheck {
    val pm = context.packageManager
    val installed = thirdPartyModeBrowsers.mapNotNull { browser ->
        val info = try { pm.getApplicationInfo(browser.packageName, 0) } catch (_: PackageManager.NameNotFoundException) { null }
        // A disabled browser can't open pages or answer, so it is left out like a missing one.
        if (info == null || !info.enabled) null else browser to info
    }
    val modes = readModesWithTimeout(installed.map { it.first.packageName }) { readBrowserAutofillMode(context, it) }
    val browsers = installed.zip(modes) { (browser, info), mode ->
        val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrNull()?.takeIf { it.isNotBlank() } ?: browser.name
        BrowserAutofillStatus(browser, label, mode,
            verified = runCatching { verified(browser.packageName) }.getOrDefault(false),
            canOpenSetting = runCatching { pm.resolveActivity(browserAutofillSettingsIntent(browser.packageName), 0) != null }.getOrDefault(false))
    }
    return BrowserAutofillCheck(browsers, defaultBrowser(pm))
}

/** The documented answer, or UNKNOWN when there is no provider, it belongs to another app, or anything fails. */
internal fun readBrowserAutofillMode(context: Context, packageName: String): BrowserAutofillMode = try {
    val authority = thirdPartyModeAuthority(packageName)
    // Authorities are first come, first served: only the browser's own provider is believed.
    if (context.packageManager.resolveContentProvider(authority, 0)?.packageName != packageName) BrowserAutofillMode.UNKNOWN
    else {
        val uri = Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(authority).path(THIRD_PARTY_MODE_PATH).build()
        context.contentResolver.query(uri, arrayOf(THIRD_PARTY_MODE_COLUMN), null, null, null).use { cursor ->
            if (cursor == null) BrowserAutofillMode.UNKNOWN
            else browserAutofillMode(cursor.columnNames?.toList(), firstRow(cursor))
        }
    }
} catch (_: Exception) {
    BrowserAutofillMode.UNKNOWN
}

private fun firstRow(cursor: Cursor): List<Any?>? {
    if (!cursor.moveToFirst()) return null
    return List(cursor.columnCount) { column ->
        when (cursor.getType(column)) {
            Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(column)
            Cursor.FIELD_TYPE_STRING -> cursor.getString(column)
            else -> null
        }
    }
}

private fun defaultBrowser(pm: PackageManager): String? = runCatching {
    val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.invalid")).addCategory(Intent.CATEGORY_BROWSABLE)
    val resolved = pm.resolveActivity(link, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    val handlers = pm.queryIntentActivities(link, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.toSet()
    defaultBrowserPackage(resolved, handlers)
}.getOrNull()

/**
 * The browser's own autofill settings page, as Chrome documents it for password managers: APPLICATION_PREFERENCES
 * with the DEFAULT, APP_BROWSER and PREFERENCE categories, sent to that one browser.
 */
internal fun browserAutofillSettingsIntent(packageName: String): Intent =
    Intent(Intent.ACTION_APPLICATION_PREFERENCES)
        .addCategory(Intent.CATEGORY_DEFAULT)
        .addCategory(Intent.CATEGORY_APP_BROWSER)
        .addCategory(Intent.CATEGORY_PREFERENCE)
        .setPackage(packageName)

/** False when the browser has no such page or won't open it; the caller then shows the steps instead. */
internal fun openBrowserAutofillSetting(context: Context, packageName: String): Boolean = try {
    context.startActivity(browserAutofillSettingsIntent(packageName))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
