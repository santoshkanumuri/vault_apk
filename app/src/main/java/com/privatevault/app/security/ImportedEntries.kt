package com.privatevault.app.security

import com.privatevault.app.data.EntryType
import com.privatevault.app.data.VaultEntry
import java.io.Reader
import java.util.Locale

/*
 * Vault entries made from a reviewed password export, and how an imported login is matched with saved ones.
 * The export itself is read in BrowserPasswords.kt and PasswordImportItems.kt, which know nothing of the database.
 */

/**
 * The logins of a password export as vault entries, for callers that need only those. [readPasswordExport] also
 * has the codes, cards and what was left out.
 */
internal fun readBrowserPasswords(input: Reader, mapping: PasswordColumnMapping? = null): List<VaultEntry> =
    readPasswordExport(input, mapping).logins.map { it.toVaultEntry() }

/** The login entry. Its linked code is set when the import saves it ([com.privatevault.app.data.importLoginsWithExtras]). */
internal fun ImportedLogin.toVaultEntry(): VaultEntry = VaultEntry(
    type = EntryType.PASSWORD, title = title, primaryValue = username, secondaryValue = password,
    tertiaryValue = website, autofillOrigins = linkedOrigins.joinToString("\n"), notes = notes, tags = tags,
    favorite = favorite,
)

/** The code entry, the same as the code importer saves. */
internal fun TotpSetup.toCodeEntry(id: String): VaultEntry = VaultEntry(
    id = id, type = EntryType.AUTHENTICATOR, title = issuer.ifBlank { account }, primaryValue = account,
    secondaryValue = Totp.normalizeSecret(secret), totpAlgorithm = algorithm, totpDigits = digits, totpPeriod = period,
)

/** The card entry: number, name on card, MM/YY expiry, security code and network, as the card editor saves them. */
internal fun ImportedCard.toVaultEntry(): VaultEntry = VaultEntry(
    type = EntryType.CARD, title = title, primaryValue = number, secondaryValue = holder, tertiaryValue = expiry,
    fourthValue = securityCode, network = network, notes = notes, tags = tags, favorite = favorite,
)

internal fun VaultEntry.toSavedCode(): SavedCode =
    SavedCode(id, title, primaryValue, secondaryValue, totpAlgorithm, totpDigits, totpPeriod)

internal fun VaultEntry.toSavedCard(): SavedCard = SavedCard(primaryValue, tertiaryValue)

internal fun sameImportedLogin(a: VaultEntry, b: VaultEntry): Boolean =
    sameImportedAccount(a, b) && a.secondaryValue == b.secondaryValue

internal data class ImportedLoginKey(val site: String, val username: String)

internal fun importedLoginKey(entry: VaultEntry): ImportedLoginKey? {
    if (entry.type != EntryType.PASSWORD) return null
    val rawSite = entry.tertiaryValue.trim()
    val site = httpsOrigin(rawSite) ?: rawSite.lowercase(Locale.ROOT)
    if (site.isBlank()) return null
    return ImportedLoginKey(site, entry.primaryValue)
}

internal fun sameImportedAccount(a: VaultEntry, b: VaultEntry): Boolean {
    val first = importedLoginKey(a)
    val second = importedLoginKey(b)
    return if (first != null && second != null) first == second
    else a.type == EntryType.PASSWORD && b.type == EntryType.PASSWORD &&
        a.title == b.title && a.primaryValue == b.primaryValue && a.tertiaryValue == b.tertiaryValue
}

/** One incoming record per site and username. A later CSV row is the explicit import candidate. */
internal fun deduplicateImportedLogins(incoming: List<VaultEntry>): List<VaultEntry> {
    val keyed = linkedMapOf<ImportedLoginKey, VaultEntry>()
    val unkeyed = mutableListOf<VaultEntry>()
    incoming.forEach { entry ->
        require(entry.type == EntryType.PASSWORD)
        val key = importedLoginKey(entry)
        if (key == null) {
            if (unkeyed.none { it.title == entry.title && it.primaryValue == entry.primaryValue &&
                    it.secondaryValue == entry.secondaryValue && it.tertiaryValue == entry.tertiaryValue && it.notes == entry.notes }) unkeyed += entry
        } else keyed[key] = entry
    }
    return keyed.values + unkeyed
}
