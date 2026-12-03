package com.privatevault.app.autofill

import android.content.Context

/**
 * AF-4: after the account picker unlocks, it fills the login right away when exactly one saved login is linked to
 * the app or website and nothing else would be listed. It adds no trust: the fill is the picker's own linked fill,
 * with every check it makes on a tap (same signing identity, verified browser at an exact https origin, unexpired
 * request, the picker's window in front). It only skips the tap on the one login the list would show.
 */
internal object SingleMatchFill {
    private const val PREFERENCES = "vault_preferences"
    private const val ENABLED = "autofill_fill_single_match"

    /** "Fill the only match right away". On by default. */
    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, enabled).apply()
    }
}

/**
 * What the picker knows about a request when it unlocks.
 * - [accountPicker]: an Autofill request shown in the account picker, not keyboard suggestions or Credential Manager.
 * - [codeRequest], [newPassword]: a code field, or a sign-up or change-password form.
 * - [unverified]: a browser or page Nuvori can't confirm. [embeddedWebView]: a web page inside an app.
 * - [signInReminder]: the list shows "Last time: …", which may point to another way of signing in.
 */
internal data class SingleMatchRequest(
    val enabled: Boolean,
    val accountPicker: Boolean,
    val codeRequest: Boolean,
    val newPassword: Boolean,
    val unverified: Boolean,
    val embeddedWebView: Boolean,
    val signInReminder: Boolean,
)

/**
 * The id of the login to fill without showing the list, or null to show it as before. [linkedIds]: logins linked to
 * this exact app identity or https origin. [sameSiteIds]: logins saved for another page of the same site, which the
 * list would offer too.
 */
internal fun singleMatchToFill(request: SingleMatchRequest, linkedIds: List<String>, sameSiteIds: List<String>): String? {
    if (!request.enabled || !request.accountPicker || request.codeRequest || request.newPassword || request.unverified ||
        request.embeddedWebView || request.signInReminder) return null
    val linked = linkedIds.distinct()
    if (linked.size != 1 || sameSiteIds.any { it !in linked }) return null
    return linked.single()
}
