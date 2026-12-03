package com.privatevault.app.security

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.EntryWithDetails
import com.privatevault.app.data.VaultEntry

/*
 * The vault's logins and codes for an unencrypted export (PlainExport.kt). Cards, notes, security questions,
 * autofill details and photos are not exported: an encrypted backup keeps everything.
 */

/** Every login, by name, with its folders and, when [includeCodes], its linked code. */
internal fun exportedLogins(entries: List<EntryWithDetails>, includeCodes: Boolean): List<ExportedLogin> {
    val codes = if (!includeCodes) emptyMap()
    else entries.map { it.entry }.filter { it.type == EntryType.AUTHENTICATOR }.associateBy { it.id }
    return entries.filter { it.entry.type == EntryType.PASSWORD }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.entry.title })
        .map { item ->
            val entry = item.entry
            ExportedLogin(
                title = entry.title, website = entry.tertiaryValue, linkedWebsites = linkedWebsites(entry.autofillOrigins),
                username = entry.primaryValue, password = entry.secondaryValue, notes = entry.notes, favorite = entry.favorite,
                folders = item.groups.map { it.name }.sortedWith(String.CASE_INSENSITIVE_ORDER), tags = entry.tags,
                code = codes[entry.linkedAuthenticatorId]?.toExportedCode(),
            )
        }
}

/** Every code, by name. A code whose saved setup key can't be read is left out (count them against the vault's codes). */
internal fun exportedCodes(entries: List<EntryWithDetails>): List<TotpSetup> =
    entries.map { it.entry }.filter { it.type == EntryType.AUTHENTICATOR }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        .mapNotNull { it.toExportedCode() }

/**
 * A code entry as a setup: its name becomes the issuer, unless it only repeats the account. Importing the link
 * again gives the same name and account. Null when the saved setup key can't be read.
 */
internal fun VaultEntry.toExportedCode(): TotpSetup? {
    if (type != EntryType.AUTHENTICATOR) return null
    val account = primaryValue.trim().ifEmpty { title.trim() }.ifEmpty { "Code" }
    val issuer = title.trim().takeIf { it != account }.orEmpty()
    val secret = runCatching { Totp.normalizeSecret(secondaryValue) }.getOrNull() ?: return null
    return TotpSetup(issuer, account, secret, totpAlgorithm, totpDigits, totpPeriod)
}
