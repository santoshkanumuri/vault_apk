package com.privatevault.app.security

import com.google.protobuf.CodedOutputStream
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVPrinter
import org.apache.commons.csv.QuoteMode
import org.bouncycastle.util.encoders.Base32
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.Base64
import java.util.Locale

/*
 * Unencrypted exports from Settings > Backup and import: logins as a CSV file in Bitwarden's documented columns, and
 * codes as otpauth links (a text file) or Google Authenticator transfer QR codes. Plain Kotlin, no Android or
 * database imports. Everything here is a secret or sits beside one: nothing is logged, and the files go only where
 * the user chose in the system file picker.
 */

/** What an unencrypted export holds. */
internal enum class PlainExportKind { LOGINS, CODES }

/** One login for the CSV. Holds a password: never log it. */
internal class ExportedLogin(
    val title: String,
    /** The login's website as saved: an address, a bare host or any text. */
    val website: String,
    /** The other websites it fills on (exact https origins). */
    val linkedWebsites: List<String> = emptyList(),
    val username: String,
    val password: String,
    val notes: String = "",
    val favorite: Boolean = false,
    /** The login's folders, by name. Bitwarden takes one per login; the others go into a custom field. */
    val folders: List<String> = emptyList(),
    val tags: String = "",
    /** The login's linked code. Written only when the export includes 2FA codes. */
    val code: TotpSetup? = null,
) {
    override fun toString() = "ExportedLogin(redacted)"
}

/**
 * Bitwarden's CSV columns, in its documented order. Chosen over a browser's name,url,username,password,note because
 * it has a place for each thing a login holds here: several websites (login_uri, comma-separated), the 2FA code
 * (login_totp), favorite, folder and custom fields. Nuvori's own import reads it too.
 */
internal val LOGIN_EXPORT_COLUMNS = listOf("folder", "favorite", "type", "name", "notes", "fields", "reprompt",
    "login_uri", "login_username", "login_password", "login_totp")

/**
 * Writes [logins] as CSV (RFC 4180: a value with a comma, quote or line break is quoted, quotes doubled) to [out],
 * header first. login_totp holds each linked code as an otpauth link only when [includeCodes]. [out] is flushed,
 * not closed.
 */
internal fun writeLoginsCsv(logins: List<ExportedLogin>, includeCodes: Boolean, out: Appendable) {
    val printer = CSVPrinter(out, CSVFormat.RFC4180.builder().setQuoteMode(QuoteMode.MINIMAL).get())
    printer.printRecord(LOGIN_EXPORT_COLUMNS)
    logins.forEach { login ->
        val folders = login.folders.map(String::trim).filter(String::isNotEmpty).distinct()
        val fields = listOfNotNull(
            folders.drop(1).takeIf { it.isNotEmpty() }?.let { "Other folders: ${it.joinToString(", ")}" },
            login.tags.trim().takeIf(String::isNotEmpty)?.let { "Tags: $it" },
        ).joinToString("\n")
        printer.printRecord(
            spreadsheetSafe(folders.firstOrNull().orEmpty()),
            if (login.favorite) "1" else "",
            "login",
            spreadsheetSafe(login.title),
            spreadsheetSafe(login.notes),
            spreadsheetSafe(fields),
            "0",
            spreadsheetSafe(exportedLoginUris(login.website, login.linkedWebsites)),
            spreadsheetSafe(login.username),
            // A password must come back exactly as saved, so it is never changed.
            login.password,
            if (includeCodes) login.code?.let(::otpauthLink).orEmpty() else "",
        )
    }
    printer.flush()
}

/**
 * The login_uri cell: the website, then each linked website, comma-separated as Bitwarden reads them. A comma inside
 * an address is written as %2C so it doesn't split the address in two.
 */
internal fun exportedLoginUris(website: String, linkedWebsites: List<String>): String =
    (listOf(website) + linkedWebsites).map(String::trim).filter(String::isNotEmpty).distinct()
        .joinToString(",") { it.replace(",", "%2C") }

/**
 * A spreadsheet runs a cell that starts with =, +, - or @ as a formula, and a formula that calls a function or
 * another program can send the file's other cells, passwords included, to a website. Such a cell (one with "(" or
 * "|") gets a leading apostrophe, which spreadsheets read as "this is text". Any other value stays exact, so
 * "@handle" or "- note" imports unchanged into another password manager.
 */
internal fun spreadsheetSafe(value: String): String {
    val start = value.trimStart(' ', '\t', '\r', '\n')
    val formula = start.isNotEmpty() && start[0] in "=+-@" && ('(' in value || '|' in value)
    return if (formula) "'$value" else value
}

/**
 * The otpauth://totp link for [code] (the Key Uri Format most authenticator apps read): label "Issuer:account",
 * then the setup key, issuer, algorithm, digits and period. Holds the setup key: never log it.
 */
internal fun otpauthLink(code: TotpSetup): String {
    val issuer = code.issuer.trim()
    val account = code.account.trim()
    val label = when {
        issuer.isNotEmpty() && ':' !in issuer -> "${uriPart(issuer)}:${uriPart(account)}"
        // An empty issuer before the colon keeps a colon in the account from reading as one.
        ':' in account -> ":${uriPart(account)}"
        else -> uriPart(account)
    }
    val parameters = buildList {
        add("secret=" + Totp.normalizeSecret(code.secret))
        if (issuer.isNotEmpty()) add("issuer=" + uriPart(issuer))
        add("algorithm=" + code.algorithm.uppercase(Locale.ROOT))
        add("digits=${code.digits}")
        add("period=${code.period}")
    }
    return "otpauth://totp/$label?" + parameters.joinToString("&")
}

private fun uriPart(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

/** Writes one otpauth link per line, the text file Nuvori's Import authenticator codes and most authenticator apps read. */
internal fun writeCodesText(codes: List<TotpSetup>, out: Appendable) {
    codes.forEach { out.append(otpauthLink(it)).append('\n') }
}

/**
 * Google Authenticator transfer QR codes: [pages] are otpauth-migration links, one per QR code. The format has no
 * place for the period, so only codes that change every 30 seconds with 6 or 8 digits go in; [notSupported]
 * counts the others. [overLimit] counts codes past [TRANSFER_MAX_PAGES] pages. Holds setup keys: never log it.
 */
internal class CodeTransferPages(val pages: List<String>, val notSupported: Int, val overLimit: Int) {
    override fun toString() = "CodeTransferPages(${pages.size} pages)"
}

/** Google Authenticator puts at most 10 accounts on a page; fewer when long names make the QR code dense. */
internal const val TRANSFER_ACCOUNTS_PER_PAGE = 10
private const val TRANSFER_PAGE_BYTES = 1_000
/** A transfer holds at most 100 pages, as Nuvori's own reader accepts. */
internal const val TRANSFER_MAX_PAGES = 100

/** The transfer pages for [codes], in order. [batchId] ties the pages together; use a random number. */
internal fun googleAuthenticatorTransfer(codes: List<TotpSetup>, batchId: Int): CodeTransferPages {
    var notSupported = 0
    val accounts = codes.mapNotNull { code -> transferAccount(code).also { if (it == null) notSupported++ } }
    try {
        val pages = mutableListOf<MutableList<ByteArray>>()
        var pageBytes = 0
        accounts.forEach { account ->
            val page = pages.lastOrNull()
            if (page == null || page.size >= TRANSFER_ACCOUNTS_PER_PAGE || pageBytes + account.size > TRANSFER_PAGE_BYTES) {
                pages += mutableListOf(account)
                pageBytes = account.size
            } else {
                page += account
                pageBytes += account.size
            }
        }
        val kept = pages.take(TRANSFER_MAX_PAGES)
        val links = kept.mapIndexed { index, page -> transferLink(page, kept.size, index, batchId) }
        return CodeTransferPages(links, notSupported, pages.drop(TRANSFER_MAX_PAGES).sumOf { it.size })
    } finally {
        accounts.forEach { it.fill(0) }
    }
}

/** One OtpParameters message, or null when the transfer format can't hold [code]. */
private fun transferAccount(code: TotpSetup): ByteArray? {
    val algorithm = when (code.algorithm.uppercase(Locale.ROOT)) { "SHA1" -> 1; "SHA256" -> 2; "SHA512" -> 3; else -> return null }
    val digits = when (code.digits) { 6 -> 1; 8 -> 2; else -> return null }
    if (code.period != 30) return null
    val secret = runCatching { Totp.normalizeSecret(code.secret) }.getOrNull() ?: return null
    val account = code.account.trim()
    if (account.isEmpty()) return null
    val key = Base32.decode(secret.padEnd(((secret.length + 7) / 8) * 8, '='))
    try {
        val bytes = ByteArrayOutputStream()
        val output = CodedOutputStream.newInstance(bytes)
        output.writeByteArray(1, key)
        output.writeString(2, account)
        if (code.issuer.isNotBlank()) output.writeString(3, code.issuer.trim())
        output.writeEnum(4, algorithm)
        output.writeEnum(5, digits)
        output.writeEnum(6, 2) // TOTP
        output.flush()
        return bytes.toByteArray()
    } finally {
        key.fill(0)
    }
}

/** One MigrationPayload page as an otpauth-migration link. */
private fun transferLink(accounts: List<ByteArray>, batchSize: Int, batchIndex: Int, batchId: Int): String {
    val bytes = ByteArrayOutputStream()
    val output = CodedOutputStream.newInstance(bytes)
    accounts.forEach { output.writeByteArray(1, it) }
    output.writeInt32(2, 1) // version
    output.writeInt32(3, batchSize)
    output.writeInt32(4, batchIndex)
    output.writeInt32(5, batchId)
    output.flush()
    val payload = bytes.toByteArray()
    try {
        return "otpauth-migration://offline?data=" + URLEncoder.encode(Base64.getEncoder().encodeToString(payload), "UTF-8")
    } finally {
        payload.fill(0)
    }
}
