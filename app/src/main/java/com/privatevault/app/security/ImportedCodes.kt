package com.privatevault.app.security

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/*
 * 2FA codes read from another app's export: a login's TOTP value in a password export, a line of an otpauth text
 * file, or an account on a Google Authenticator transfer QR page. Each account is read on its own, so one HOTP or
 * Steam account no longer rejects the whole file or page. Plain Kotlin, no Android imports.
 */

/** The most codes one import takes, from files and QR pages together. Larger exports are imported in parts. */
internal const val MAX_IMPORTED_CODES = 1_000

/** How many codes go into the vault per database transaction. */
internal const val CODE_IMPORT_BATCH = 100

/** Why an account in an export did not become a code. */
enum class CodeSkipReason {
    /** Counter-based (HOTP) codes. Nuvori makes time-based codes only. */
    HOTP,
    /** Steam Guard codes use their own alphabet. */
    STEAM,
    /** Another kind of one-time code, such as mOTP or Yandex. */
    OTHER_TYPE,
    /** Not a setup key or link Nuvori can read: a bad key, or settings it doesn't support. */
    UNREADABLE,
    /** The import already holds [MAX_IMPORTED_CODES] codes. */
    OVER_LIMIT,
}

/**
 * An account that was left out of a code import, by [label] (its name, never its key; blank when it has none) and
 * [reason]. [line] is its line in a text file, or 0.
 */
internal class SkippedCode(val label: String, val reason: CodeSkipReason, val line: Int = 0) {
    override fun toString() = "SkippedCode($reason)"
}

/** A login's 2FA value, read. */
internal sealed interface LoginCode {
    class Ready(val setup: TotpSetup) : LoginCode {
        override fun toString() = "LoginCode.Ready(redacted)"
    }
    class Skipped(val reason: CodeSkipReason) : LoginCode {
        override fun toString() = "LoginCode.Skipped($reason)"
    }
}

/** The kind of code [value] sets up, when it is one Nuvori can't make. Null for a TOTP link or a bare key. */
internal fun unsupportedCodeType(value: String): CodeSkipReason? {
    val text = value.trim()
    return when {
        text.startsWith("otpauth://hotp", ignoreCase = true) -> CodeSkipReason.HOTP
        text.startsWith("steam://", ignoreCase = true) || text.startsWith("otpauth://steam", ignoreCase = true) ||
            Regex("[?&]encoder=steam(&|$)", RegexOption.IGNORE_CASE).containsMatchIn(text) -> CodeSkipReason.STEAM
        text.startsWith("otpauth://", ignoreCase = true) && !text.startsWith("otpauth://totp", ignoreCase = true) ->
            CodeSkipReason.OTHER_TYPE
        else -> null
    }
}

/**
 * A login's TOTP value from a password export (Bitwarden `login_totp`, Proton and LastPass `totp`, Safari and
 * 1Password `OTPAuth`): an otpauth://totp link, or a bare Base32 setup key with the usual 6 digits every 30 seconds.
 * [issuer] (the login's name) and [account] (its username) name the code when the value doesn't. Null when empty.
 */
internal fun readLoginCode(value: String, issuer: String, account: String): LoginCode? {
    val text = value.trim()
    if (text.isEmpty()) return null
    unsupportedCodeType(text)?.let { return LoginCode.Skipped(it) }
    val name = cleanCodeName(account).ifBlank { cleanCodeName(issuer) }.ifBlank { "Imported" }
    val fallbackIssuer = cleanCodeName(issuer)
    if (text.startsWith("otpauth://", ignoreCase = true)) {
        // An exported link may have no account in its label, or a label issuer that differs from its issuer
        // parameter. The login's own name and username stand in for the label then.
        val setup = runCatching { Totp.parse(text) }.getOrNull()
            ?: relabeledTotpLink(text, name)?.let { runCatching { Totp.parse(it) }.getOrNull() }
            ?: return LoginCode.Skipped(CodeSkipReason.UNREADABLE)
        return LoginCode.Ready(if (setup.issuer.isNotBlank() || fallbackIssuer.isBlank()) setup
            else TotpSetup(fallbackIssuer, setup.account, setup.secret, setup.algorithm, setup.digits, setup.period))
    }
    val secret = runCatching { Totp.normalizeSecret(text) }.getOrNull() ?: return LoginCode.Skipped(CodeSkipReason.UNREADABLE)
    return LoginCode.Ready(TotpSetup(fallbackIssuer, name, secret, "SHA1", 6, 30))
}

/** [link] with its label replaced by [account]; its parameters (key, issuer, digits, period) stay. */
private fun relabeledTotpLink(link: String, account: String): String? = runCatching {
    val uri = URI(link.trim())
    if (!uri.scheme.equals("otpauth", true) || !uri.host.equals("totp", true)) return null
    "otpauth://totp/" + URLEncoder.encode(account, "UTF-8").replace("+", "%20") + "?" + uri.rawQuery.orEmpty()
}.getOrNull()

/** A name for a code: at most 200 characters, no control characters. */
internal fun cleanCodeName(value: String): String = value.filterNot(Char::isISOControl).trim().take(200).trim()

/** What a skipped line of a code file shows as: the otpauth link's label, never its key. Blank for anything else. */
internal fun codeLineLabel(line: String): String {
    val text = line.trim()
    if (!text.startsWith("otpauth://", ignoreCase = true)) return ""
    return runCatching {
        URLDecoder.decode(URI(text).rawPath.orEmpty().removePrefix("/").replace("+", "%2B"), "UTF-8")
    }.getOrNull()?.let(::cleanCodeName).orEmpty()
}
