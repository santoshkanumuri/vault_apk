package com.privatevault.app.security

import com.privatevault.app.autofill.parseExpiry
import com.privatevault.app.nfc.cardNetwork
import java.util.Locale

/*
 * What a password export holds, read but not yet saved: logins with their 2FA codes, folders, favourites and extra
 * websites, and cards. Everything else the file held is counted in [ImportLeftOut] so the review can say what was
 * not imported. Plain Kotlin, no Android or database imports: [readBrowserPasswords] builds these, and the vault
 * entries are made from them only after the review.
 */

/** One login from an export. Holds a password: never log it. */
internal class ImportedLogin(
    val title: String,
    val username: String,
    val password: String,
    /** The login's website as exported, used as it is (the first one when the export had several). */
    val website: String,
    /** The export's other https websites for this login, as exact origins; they become linked websites. */
    val linkedOrigins: List<String> = emptyList(),
    /** The exported notes, then a line "Name: value" for each value Nuvori has no field for. */
    val notes: String = "",
    /** "Imported: Work" for the export's folder, plus any tags the export had, comma-separated. */
    val tags: String = "",
    val favorite: Boolean = false,
    /** The login's 2FA setup, which becomes a code linked to the login. */
    val code: TotpSetup? = null,
) {
    override fun toString() = "ImportedLogin(redacted)"
}

/** One payment card from an export. Holds the card number and security code: never log it. */
internal class ImportedCard(
    val title: String,
    val holder: String,
    /** Digits only when the export's number was digits with spaces or dashes; otherwise as exported. */
    val number: String,
    /** MM/YY, or empty when the export had no readable expiry (the raw value is then in [notes]). */
    val expiry: String,
    val securityCode: String,
    val network: String,
    val notes: String = "",
    val tags: String = "",
    val favorite: Boolean = false,
) {
    /** The last four digits, for the review. Never the whole number. */
    val lastDigits: String get() = number.filter(Char::isDigit).takeLast(4)
    override fun toString() = "ImportedCard(redacted)"
}

/** Items in the export that Nuvori did not import, by kind. */
data class ImportLeftOut(
    val secureNotes: Int = 0,
    val identities: Int = 0,
    /** Card rows without card fields (a CSV export) or without a number. */
    val cards: Int = 0,
    val sshKeys: Int = 0,
    /** Passkeys inside exported logins. The logins themselves are imported. */
    val passkeys: Int = 0,
    /** Logins with no password. Their 2FA codes are imported on their own. */
    val loginsWithoutPassword: Int = 0,
    val other: Int = 0,
) {
    val any: Boolean get() = secureNotes + identities + cards + sshKeys + passkeys + loginsWithoutPassword + other > 0
}

/** A password export, read. */
internal class PasswordImportFile(
    val logins: List<ImportedLogin>,
    val cards: List<ImportedCard> = emptyList(),
    /** 2FA codes of logins that had no password: imported as codes without a login. */
    val separateCodes: List<TotpSetup> = emptyList(),
    val leftOut: ImportLeftOut = ImportLeftOut(),
    /** How many different folders, vaults or groupings became "Imported: …" tags. */
    val folders: Int = 0,
    /** 2FA values that couldn't become codes. Each stays in its login's notes, under its column name. */
    val codesKeptInNotes: List<CodeSkipReason> = emptyList(),
    /** Hidden custom fields that went into notes, which show without a tap. */
    val hiddenFieldsInNotes: Int = 0,
) {
    /** The logins' codes plus [separateCodes]: every code this file brings. */
    val codeCount: Int get() = logins.count { it.code != null } + separateCodes.size
    val favorites: Int get() = logins.count { it.favorite } + cards.count { it.favorite }
    val linkedWebsites: Int get() = logins.sumOf { it.linkedOrigins.size }
}

/** The tag for an exported folder: "Imported: Work". Null for no folder. Commas would split it into two tags. */
internal fun importedFolderTag(folder: String): String? {
    val name = folder.filterNot(Char::isISOControl).replace(',', ' ').replace(Regex("\\s+"), " ").trim().take(100)
    return if (name.isEmpty()) null else "Imported: $name"
}

/** Tags joined the way the editor shows them, each once, blanks dropped. */
internal fun joinImportedTags(tags: List<String>): String =
    tags.map(String::trim).filter(String::isNotEmpty).distinct().joinToString(", ")

/** [notes] followed by [extra] lines ("Name: value"), separated by a blank line. */
internal fun notesWithExtras(notes: String, extra: List<String>): String {
    val lines = extra.filter(String::isNotBlank)
    if (lines.isEmpty()) return notes
    return listOf(notes.trimEnd(), lines.joinToString("\n")).filter(String::isNotEmpty).joinToString("\n\n")
}

/** A "Name: value" note line. Null for an empty value. */
internal fun importedNoteLine(name: String, value: String): String? {
    if (value.isBlank()) return null
    val label = name.removePrefix("\uFEFF").trim().ifEmpty { "Field" }
    return "$label: ${value.trim()}"
}

/** A login's exported websites, split for import. */
internal class ImportedWebsites(val website: String, val linkedOrigins: List<String>, val others: List<String>)

/**
 * The first of [websites] becomes the login's website. Each other https website becomes a linked website (an exact
 * origin, once, never the website's own); anything else (http, an app link, a pattern) goes to [ImportedWebsites.others]
 * for the notes, because linked websites are where autofill offers the password.
 */
internal fun splitImportedWebsites(websites: List<String>): ImportedWebsites {
    val values = websites.map(String::trim).filter(String::isNotEmpty).distinct()
    val website = values.firstOrNull().orEmpty()
    val own = importedSiteOrigin(website)
    val origins = linkedSetOf<String>()
    val others = mutableListOf<String>()
    values.drop(1).forEach { value ->
        val origin = httpsOrigin(value)
        when {
            origin == null -> others += value
            origin != own -> origins += origin
        }
    }
    return ImportedWebsites(website, origins.toList(), others)
}

/** The https origin a login's website fills on: an https address, or a bare host such as "example.com/login". */
private fun importedSiteOrigin(website: String): String? =
    httpsOrigin(website) ?: website.takeIf { it.isNotEmpty() && "://" !in it }?.let { httpsOrigin("https://$it") }

/** "1", "true", "yes" and similar from a favourite column. */
internal fun importedFlag(value: String): Boolean =
    value.trim().lowercase(Locale.ROOT) in setOf("1", "true", "yes", "y", "x", "on")

/** MM/YY from an export's month ("1", "01") and year ("27", "2027"). Null when either is missing or unreadable. */
internal fun importedCardExpiry(month: String, year: String): String? {
    val m = month.trim()
    val y = year.trim()
    if (m.isEmpty() || y.isEmpty() || m.any { !it.isDigit() } || y.any { !it.isDigit() }) return null
    val (parsedMonth, parsedYear) = parseExpiry("$m/$y") ?: return null
    return String.format(Locale.ROOT, "%02d/%02d", parsedMonth, parsedYear % 100)
}

/** The card network: the export's brand, with "Amex" spelled out; read from the number when the brand is missing or "Other". */
internal fun importedCardNetwork(brand: String, number: String): String {
    val name = brand.trim()
    return when {
        name.equals("amex", ignoreCase = true) -> "American Express"
        name.isEmpty() || name.equals("other", ignoreCase = true) -> cardNetwork(number)
        else -> name
    }.take(40)
}

/** An exported card number: digits only when it is digits with spaces or dashes, else as exported (trimmed). */
internal fun importedCardNumber(number: String): String {
    val text = number.trim()
    return if (text.isNotEmpty() && text.all { it.isDigit() || it == ' ' || it == '-' }) text.filter(Char::isDigit) else text
}

/**
 * Two cards are the same card when their numbers (digits only) and expiry dates (month and year) match. A card
 * with no digits has no key. A renewed card with a new expiry is a different card.
 */
internal fun cardImportKey(number: String, expiry: String): String? {
    val digits = number.filter(Char::isDigit)
    if (digits.isEmpty()) return null
    val date = parseExpiry(expiry.trim())?.let { (month, year) -> String.format(Locale.ROOT, "%02d/%04d", month, year) }
        ?: expiry.trim()
    return "$digits|$date"
}

/** A card from an export's fields, or null when it has no number (it is then counted as not imported). */
internal fun importedCard(
    title: String, holder: String, number: String, expMonth: String, expYear: String, securityCode: String,
    brand: String, notes: String, tags: String, favorite: Boolean, extra: List<String> = emptyList(),
): ImportedCard? {
    val cardNumber = importedCardNumber(number)
    if (cardNumber.isEmpty()) return null
    val expiry = importedCardExpiry(expMonth, expYear)
    val expiryNote = if (expiry == null && (expMonth.isNotBlank() || expYear.isNotBlank()))
        importedNoteLine("Expiry", listOf(expMonth.trim(), expYear.trim()).filter(String::isNotEmpty).joinToString("/")) else null
    val network = importedCardNetwork(brand, cardNumber)
    return ImportedCard(
        title = title.trim().ifEmpty { listOf(network, cardNumber.filter(Char::isDigit).takeLast(4)).filter(String::isNotEmpty).joinToString(" ").ifEmpty { "Imported card" } },
        holder = holder.trim(),
        number = cardNumber,
        expiry = expiry.orEmpty(),
        securityCode = securityCode.trim(),
        network = network,
        notes = notesWithExtras(notes, listOfNotNull(expiryNote) + extra),
        tags = tags,
        favorite = favorite,
    )
}
