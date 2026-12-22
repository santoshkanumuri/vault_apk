package com.privatevault.app.autofill

import android.content.Context
import android.content.pm.PackageManager
import android.view.autofill.AutofillManager

/** The prompt after unlock: which browser, by the installed app's own name. */
internal data class NewBrowserPrompt(val packageName: String, val label: String)

/**
 * "Brave is new on this phone" (FILL-1, [NewBrowserRules]). Reads the installed browsers and asks only the ones not
 * announced yet for their autofill setting, so an unlock with no new browser starts no browser process. Nothing
 * happens while Nuvori isn't Android's Autofill service. The announced packages stay in this phone's preferences.
 */
internal object NewBrowserCheck {
    private const val PREFERENCES = "vault_preferences"
    private const val ANNOUNCED = "announced_browsers"

    /** Off the main thread: it may ask a browser's content provider. [verified]: Nuvori trusts that installed build. */
    fun check(context: Context, verified: (String) -> Boolean): NewBrowserPrompt? {
        val app = context.applicationContext
        if (app.getSystemService(AutofillManager::class.java)?.hasEnabledAutofillServices() != true) return null
        val pm = app.packageManager
        val installed = thirdPartyModeBrowsers.filter { browser ->
            val info = try { pm.getApplicationInfo(browser.packageName, 0) } catch (_: PackageManager.NameNotFoundException) { null }
            info != null && info.enabled
        }
        val preferences = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val announced = if (preferences.contains(ANNOUNCED)) preferences.getStringSet(ANNOUNCED, null).orEmpty().toSet() else null
        val packages = installed.map { it.packageName }
        if (announced == null) {
            preferences.edit().putStringSet(ANNOUNCED, NewBrowserRules.firstRun(packages)).apply()
            return null
        }
        val candidates = NewBrowserRules.candidates(packages, announced)
        if (candidates.isEmpty()) return null
        val modes = readModesWithTimeout(candidates) { readBrowserAutofillMode(app, it) }
        val decision = NewBrowserRules.decide(candidates.zip(modes),
            verified = { runCatching { verified(it) }.getOrDefault(false) },
            canOpen = { runCatching { pm.resolveActivity(browserAutofillSettingsIntent(it), 0) != null }.getOrDefault(false) })
        if (decision.record.isNotEmpty()) preferences.edit().putStringSet(ANNOUNCED, announced + decision.record).apply()
        val pkg = decision.prompt ?: return null
        val browser = installed.first { it.packageName == pkg }
        val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: browser.name
        return NewBrowserPrompt(pkg, label)
    }

    /** The prompt for [packageName] showed: it never shows again. */
    fun shown(context: Context, packageName: String) {
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val announced = preferences.getStringSet(ANNOUNCED, null).orEmpty().toSet()
        if (packageName !in announced) preferences.edit().putStringSet(ANNOUNCED, announced + packageName).apply()
    }
}
