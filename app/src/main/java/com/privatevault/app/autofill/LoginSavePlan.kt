package com.privatevault.app.autofill

/**
 * The fields a login's SaveInfo asks Android to watch, worked out on plain values so the rules run on a plain JVM.
 *
 * Android shows "Save to Nuvori?" only when every [required] field holds a value and at least one watched field
 * changed. So only the password, and the repeat of a new password, are required. The account fields are [optional]:
 * - an account field the user leaves empty (a sign-up by phone number, a guessed box) must not stop the save; the
 *   review screen asks for the account instead;
 * - the account typed on an earlier page ([previousUsername]) is no view of the current screen when a new autofill
 *   session follows a delayed save, so as a required field it would always read as empty and block the save. Its value
 *   still reaches the save request through the earlier page's fill context.
 */
internal data class LoginSavePlan<T>(val required: List<T>, val optional: List<T>, val withUsername: Boolean)

/**
 * Null when nothing here should be offered for saving: a code step, a form without a password, or a lone numeric
 * PIN (an app lock or a card PIN), which is rarely a login and would prompt on every entry.
 */
internal fun <T> loginSavePlan(username: T?, previousUsername: T?, password: T?, newPasswords: List<T>, otp: T?,
    pinPassword: Boolean): LoginSavePlan<T>? {
    if (otp != null) return null
    val saved = newPasswords.firstOrNull() ?: password ?: return null
    val accounts = listOfNotNull(username, previousUsername).distinct()
    if (accounts.isEmpty() && newPasswords.isEmpty() && pinPassword) return null
    val required = (listOf(saved) + newPasswords.drop(1)).distinct()
    return LoginSavePlan(required, accounts.filter { it !in required }, accounts.isNotEmpty())
}

/**
 * An app's own sign-up or change-password screen: new-password fields with no website. Nuvori offers to save what
 * is typed there and fills nothing: the account picker's new-password flow (a generated password saved for a site)
 * is for websites in a trusted browser only.
 */
internal fun appNewPasswordForm(origin: String?, newPasswords: List<*>): Boolean = origin == null && newPasswords.isNotEmpty()

/**
 * What Nuvori's answer to a fill request carries for the login form it found: [offerLogin], the "Unlock to choose a
 * login" suggestion over the login's own fields (shown by [keyboard] unlock, or as a menu item), and [watchSave], the
 * login's SaveInfo.
 */
internal data class LoginAnswer(val offerLogin: Boolean, val keyboard: Boolean, val watchSave: Boolean)

/**
 * Null when the answer leaves the login out.
 *
 * [elsewhere]: the user is in another field of the screen (the name on a sign-up form, a card number on a checkout
 * that also makes an account). Android sends no new request for a field that an earlier answer named, sends none for
 * any field of the screen after an empty answer, and uses only the last answer's SaveInfo. So unless the page is
 * [unverified] (whose logins are never saved), that answer carries the login too, with its suggestion shown as a menu
 * item: a keyboard unlock is a response-wide authentication, which would hide the other fields' suggestions.
 *
 * [saveOnly]: an app's own sign-up or change-password screen ([appNewPasswordForm]), offered for saving only.
 * [codeOrNewPassword]: a code step or a website's new password, which always use the account picker.
 */
internal fun loginAnswer(elsewhere: Boolean, unverified: Boolean, saveOnly: Boolean, keyboardSuggestions: Boolean,
    codeOrNewPassword: Boolean): LoginAnswer? = when {
    elsewhere && unverified -> null
    elsewhere -> LoginAnswer(offerLogin = !saveOnly, keyboard = false, watchSave = true)
    else -> LoginAnswer(offerLogin = !saveOnly, keyboard = keyboardSuggestions && !codeOrNewPassword && !saveOnly,
        watchSave = !unverified)
}
