package com.privatevault.app.security

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import android.os.SystemClock
import com.privatevault.app.autofill.RecentAutofillApps
import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry

internal fun linkedAppPackages(value: String): Set<String> = value.lineSequence().filter { it.isNotBlank() }.toSet()

internal fun matchingCodeEntries(entries: List<VaultEntry>, app: String?): List<VaultEntry> =
    if (app == null) emptyList() else entries.filter { app in linkedAppPackages(it.linkedApps) }

/**
 * The codes the Codes tile suggests, best first. A code linked to a login comes before a code linked only to an app:
 * 1. the code linked to the login Nuvori just filled ([justFilledLogin], at an app or a website);
 * 2. codes linked to logins saved for [app];
 * 3. codes linked to [app] itself ([matchingCodeEntries]).
 * Each code shows once. [entries] holds every item type; only codes come back.
 */
internal fun suggestedCodeEntries(entries: List<VaultEntry>, app: String?, justFilledLogin: String?): List<VaultEntry> {
    val codes = entries.filter { it.type == EntryType.AUTHENTICATOR }
    val byId = codes.associateBy { it.id }
    val logins = entries.filter { it.type == EntryType.PASSWORD && it.linkedAuthenticatorId in byId }
    val justFilled = logins.filter { it.id == justFilledLogin }
    val forApp = if (app == null) emptyList() else logins.filter { app in linkedAppPackages(it.linkedApps) }
    return ((justFilled + forApp).mapNotNull { byId[it.linkedAuthenticatorId] } + matchingCodeEntries(codes, app)).distinctBy { it.id }
}

internal fun usageAccessGranted(context: Context): Boolean = context.getSystemService(AppOpsManager::class.java)
    .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED

/**
 * A suggestion only. Recent app events cannot identify a browser tab or verify a login. The last app that asked
 * Nuvori's autofill service for a login or code comes first and needs no Usage access; Usage access is the
 * fallback for people who keep another autofill provider. Both follow the same opt-in switch.
 */
internal fun recentCodeApp(context: Context): String? {
    if (!context.getSharedPreferences("vault_preferences", Context.MODE_PRIVATE).getBoolean("code_app_detection", false)) return null
    RecentAutofillApps.recent(SystemClock.elapsedRealtime())?.takeIf { it != context.packageName }?.let { return it }
    if (!usageAccessGranted(context)) return null
    return runCatching {
        val now = System.currentTimeMillis()
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(now - 300_000, now) ?: return null
        val event = UsageEvents.Event()
        var previous: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED &&
                event.packageName != context.packageName && event.packageName != "com.android.systemui") previous = event.packageName
        }
        previous
    }.getOrNull()
}
