package com.privatevault.app.autofill

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import com.privatevault.app.security.loginAuthorizedForDestination
import com.privatevault.app.security.sameSiteSavedOrigin

/**
 * AF-4 in the account picker: the login [singleMatchToFill] picks for [request] among [entries], or null to show the
 * list. It counts logins the way the picker lists them before any search: linked ones under "Suggested", and same-site
 * ones under "Same site, different page". The picker's fill then re-checks the link ([PickerFillGrant.LINKED]).
 */
internal fun singleMatchLogin(request: LoginFillRequest, entries: List<VaultEntry>, rules: SingleMatchRequest): VaultEntry? {
    val eligible = entries.filter { it.type == EntryType.PASSWORD && it.secondaryValue.isNotEmpty() }
    val linked = eligible.filter { loginAuthorizedForDestination(it, request.packageName, request.identity, request.origin) }
    val sameSite = eligible.filter {
        sameSiteSavedOrigin(it, request.packageName, request.identity, request.origin, request.embeddedWebView) != null
    }
    val id = singleMatchToFill(rules, linked.map { it.id }, sameSite.map { it.id }) ?: return null
    return linked.firstOrNull { it.id == id }
}
