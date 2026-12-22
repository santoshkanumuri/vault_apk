package com.privatevault.app.forms

import com.privatevault.app.security.TotpSetup
import java.util.Locale

/**
 * True when filling Add code from [link] would replace something typed there: a service, account, setup key or code
 * setting that is neither empty (or the usual one) nor what the link holds. Plain Kotlin, tested in SetupLinkRulesTest.
 */
internal fun replacesTypedCode(link: TotpSetup, service: String, account: String, key: String,
    algorithm: String, digits: String, period: String): Boolean {
    fun replaces(typed: String, new: String) = typed.isNotBlank() && typed.trim() != new
    val typedKey = key.filterNot(Char::isWhitespace).uppercase(Locale.ROOT).trimEnd('=')
    val settingsKept = usualCodeSettings(algorithm, digits, period) || (algorithm.trim().equals(link.algorithm, ignoreCase = true) &&
        digits.trim() == link.digits.toString() && period.trim() == link.period.toString())
    return replaces(service, link.issuer.ifBlank { link.account }) || replaces(account, link.account) ||
        replaces(typedKey, link.secret) || !settingsKept
}
