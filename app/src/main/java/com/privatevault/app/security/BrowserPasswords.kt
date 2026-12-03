package com.privatevault.app.security

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.DuplicateHeaderMode
import java.io.InputStream
import java.io.InputStreamReader
import java.io.PushbackInputStream
import java.io.Reader
import java.net.IDN
import java.net.URI
import java.util.Locale

internal data class PasswordColumnMapping(
    val title: String? = null,
    val website: String? = null,
    val username: String? = null,
    val password: String? = null,
    val notes: String? = null
)

internal data class PasswordColumnPreview(val header: String, val sampleShape: String)

internal class PasswordColumnMappingRequired(
    val columns: List<PasswordColumnPreview>,
    val suggested: PasswordColumnMapping
) : IllegalArgumentException("Choose the website, username, and password columns.") {
    val headers: List<String> get() = columns.map { it.header }
}

internal class PasswordImportFormatException(message: String) : IllegalArgumentException(message)

/** Exact HTTPS origin only. No suffix, subdomain, title, or public-suffix guessing. */
internal fun httpsOrigin(value: String): String? = runCatching {
    if (value.any { it.isWhitespace() || it.isISOControl() } || '\\' in value) return null
    val uri = URI(value)
    if (!uri.scheme.equals("https", true) || uri.rawUserInfo != null) return null
    val host = uri.host?.lowercase(Locale.ROOT) ?: return null
    if (host.endsWith('.') || host.startsWith('[') || !host.contains('.')) return null
    val ascii = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES)
    if (uri.port != -1 && uri.port !in 1..65535) return null
    "https://$ascii" + if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
}.getOrNull()

/**
 * Reads a password CSV or an unencrypted Bitwarden JSON export: logins with their 2FA codes, folders, favourites and
 * extra websites, plus cards from Bitwarden JSON. The vault entries are made only after the review.
 */
internal fun readBrowserPasswords(input: Reader, mapping: PasswordColumnMapping? = null): PasswordImportFile {
    try {
        val text = readLimitedPasswordExport(input)
        val contentStart = text.indexOfFirst { it != '\uFEFF' && !it.isWhitespace() }
        if (contentStart < 0) throw PasswordImportFormatException("The password export is empty.")
        val content = text.substring(contentStart)
        return if (content.first() == '{') readBitwardenJson(content.reader()) else readPasswordCsv(content, mapping)
    } catch (error: PasswordColumnMappingRequired) {
        throw error
    } catch (error: PasswordImportFormatException) {
        throw error
    } catch (_: Exception) {
        // Parser exceptions can contain a fragment of a secret-bearing export.
        throw IllegalArgumentException("Could not read password export. Use a supported UTF-8 CSV or an unencrypted Bitwarden JSON export with up to 5,000 logins and 4 million characters.")
    }
}

internal fun readBrowserPasswords(input: InputStream, mapping: PasswordColumnMapping? = null): PasswordImportFile {
    val source = PushbackInputStream(input, 3)
    val prefix = ByteArray(3)
    val count = source.read(prefix)
    val charset = when {
        count >= 3 && prefix[0] == 0xEF.toByte() && prefix[1] == 0xBB.toByte() && prefix[2] == 0xBF.toByte() -> Charsets.UTF_8
        count >= 2 && prefix[0] == 0xFF.toByte() && prefix[1] == 0xFE.toByte() -> Charsets.UTF_16LE
        count >= 2 && prefix[0] == 0xFE.toByte() && prefix[1] == 0xFF.toByte() -> Charsets.UTF_16BE
        else -> Charsets.UTF_8
    }
    val consumed = when {
        charset == Charsets.UTF_8 && count >= 3 && prefix[0] == 0xEF.toByte() && prefix[1] == 0xBB.toByte() && prefix[2] == 0xBF.toByte() -> 3
        (charset == Charsets.UTF_16LE || charset == Charsets.UTF_16BE) && count >= 2 -> 2
        else -> 0
    }
    if (count > consumed) source.unread(prefix, consumed, count - consumed)
    val decoder = charset.newDecoder()
        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
    return readBrowserPasswords(InputStreamReader(source, decoder), mapping)
}

private fun readLimitedPasswordExport(input: Reader): String {
    val result = StringBuilder()
    val buffer = CharArray(8192)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        result.append(buffer, 0, read)
        if (result.length > 4 * 1024 * 1024) {
            throw PasswordImportFormatException("The password export is larger than 4 million characters.")
        }
    }
    return result.toString()
}

private data class PreparedPasswordCsv(val text: String, val delimiter: Char)

private fun preparePasswordCsv(text: String): PreparedPasswordCsv {
    val firstBreak = text.indexOfAny(charArrayOf('\r', '\n'))
    val firstLine = if (firstBreak < 0) text else text.substring(0, firstBreak)
    val trimmed = firstLine.trim()
    if (trimmed.length == 5 && trimmed.substring(0, 4).equals("sep=", ignoreCase = true) &&
        trimmed[4] in charArrayOf(',', ';', '\t')) {
        var bodyStart = firstBreak
        while (bodyStart in text.indices && (text[bodyStart] == '\r' || text[bodyStart] == '\n')) bodyStart++
        if (bodyStart !in text.indices) throw PasswordImportFormatException("The CSV export has no header row.")
        return PreparedPasswordCsv(text.substring(bodyStart), trimmed[4])
    }
    val delimiter = charArrayOf(',', ';', '\t').maxByOrNull { candidate ->
        runCatching {
            CSVFormat.RFC4180.builder().setDelimiter(candidate).get().parse(firstLine.reader()).use {
                it.firstOrNull()?.size() ?: 0
            }
        }.getOrDefault(0)
    } ?: ','
    val columnCount = runCatching {
        CSVFormat.RFC4180.builder().setDelimiter(delimiter).get().parse(firstLine.reader()).use {
            it.firstOrNull()?.size() ?: 0
        }
    }.getOrDefault(0)
    if (columnCount < 2) throw PasswordImportFormatException("Could not detect separate CSV columns. Export passwords as comma, semicolon, or tab-separated CSV.")
    return PreparedPasswordCsv(text, delimiter)
}

private fun readPasswordCsv(text: String, mapping: PasswordColumnMapping?): PasswordImportFile {
    val prepared = preparePasswordCsv(text)
    val format = CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true)
        .setDelimiter(prepared.delimiter).setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW)
        .setIgnoreEmptyLines(true).get()
    return format.parse(prepared.text.reader()).use { csv ->
        val normalizedHeaders = csv.headerNames.map(::normalizePasswordHeader)
        require(normalizedHeaders.distinct().size == normalizedHeaders.size)
        val headers = csv.headerNames.associateBy(::normalizePasswordHeader)
        fun header(name: String): String? = headers[normalizePasswordHeader(name)]
        fun candidates(names: List<String>): List<String> = names.mapNotNull(::header).distinct()
        fun selected(value: String?): String? = value?.takeIf(csv.headerNames::contains)
        val matchedProfile = PASSWORD_PROVIDER_PROFILES.firstOrNull { it.match(headers) != null }
        val profile = matchedProfile?.match(headers)
        val aliasCandidates = PASSWORD_FIELD_ALIASES.mapValues { candidates(it.value) }
        val ambiguousAliases = aliasCandidates.values.any { it.size > 1 }
        val suggested = profile ?: PasswordColumnMapping(
            title = aliasCandidates.getValue(PasswordField.TITLE).singleOrNull(),
            website = aliasCandidates.getValue(PasswordField.WEBSITE).singleOrNull(),
            username = aliasCandidates.getValue(PasswordField.USERNAME).singleOrNull(),
            password = aliasCandidates.getValue(PasswordField.PASSWORD).singleOrNull(),
            notes = aliasCandidates.getValue(PasswordField.NOTES).singleOrNull()
        )
        val chosen = mapping?.let { PasswordColumnMapping(selected(it.title), selected(it.website), selected(it.username), selected(it.password), selected(it.notes)) }
            ?: suggested
        val selectedHeaders = listOfNotNull(chosen.title, chosen.website, chosen.username, chosen.password, chosen.notes)
        if (chosen.website == null || chosen.username == null || chosen.password == null ||
            selectedHeaders.distinct().size != selectedHeaders.size || (mapping == null && profile == null && ambiguousAliases)) {
            val firstRow = csv.firstOrNull()
            val passwordCandidates = aliasCandidates.getValue(PasswordField.PASSWORD).toSet()
            val columns = csv.headerNames.map { column ->
                val value = firstRow?.takeIf { it.isConsistent }?.get(column).orEmpty()
                PasswordColumnPreview(column, maskedSampleShape(value, column in passwordCandidates))
            }
            throw PasswordColumnMappingRequired(columns, if (mapping == null) suggested else chosen)
        }
        val passwordHeader = chosen.password
        val usernameHeader = chosen.username
        val urlHeader = chosen.website
        val titleHeader = chosen.title
        val notesHeader = chosen.notes
        val provider = matchedProfile?.provider
        val typeHeader = if (provider == "Bitwarden" || provider == "Proton Pass") header("type") else null
        // Columns beyond the five above: a 2FA code, a folder, a favourite flag, tags, Bitwarden's custom fields.
        // Any other column with a value becomes a "Name: value" line in the notes, so nothing is dropped silently.
        val taken = selectedHeaders.toMutableSet().apply { typeHeader?.let(::add) }
        fun extra(names: Set<String>): String? =
            csv.headerNames.firstOrNull { it !in taken && normalizePasswordHeader(it) in names }?.also { taken += it }
        val totpHeader = extra(TOTP_HEADERS)
        val folderHeader = extra(FOLDER_HEADERS)
        val favoriteHeader = extra(FAVORITE_HEADERS)
        val tagsHeader = extra(setOf("tags"))
        val fieldsHeader = if (provider == "Bitwarden") extra(setOf("fields")) else null
        val emailHeader = extra(setOf("email"))
        val otherHeaders = csv.headerNames.filter { it !in taken && normalizePasswordHeader(it) !in IGNORED_HEADERS }
        // Bitwarden joins a login's websites with commas, and Proton with commas too.
        val splitWebsites = provider == "Bitwarden" || provider == "Proton Pass"
        val reader = ImportCollector()
        for (row in csv) {
            val hasUnexpectedValue = (csv.headerNames.size until row.size()).any { row.get(it).isNotEmpty() }
            if (hasUnexpectedValue) {
                throw PasswordImportFormatException("A CSV row does not match the header columns. Export the file again without editing it in a spreadsheet.")
            }
            fun cell(name: String?): String = name?.takeIf(row::isSet)?.let(row::get).orEmpty()
            if (typeHeader != null) {
                val kind = normalizePasswordHeader(cell(typeHeader))
                if (kind != "login") { reader.leaveOut(kind); continue }
            }
            val password = cell(passwordHeader)
            val title = cell(titleHeader)
            val usernameCell = cell(usernameHeader)
            val email = cell(emailHeader)
            val username = usernameCell.ifBlank { email }
            val code = readLoginCode(cell(totpHeader), issuer = title.ifBlank { cell(urlHeader) }, account = username)
            if (password.isEmpty()) { reader.loginWithoutPassword(code); continue }
            if (!row.isSet(urlHeader) || !row.isSet(usernameHeader)) {
                throw PasswordImportFormatException("A CSV row does not match the header columns. Export the file again without editing it in a spreadsheet.")
            }
            val websites = cell(urlHeader).let { url -> if (splitWebsites) url.split(',') else listOf(url) }
            val split = splitImportedWebsites(websites)
            val extraNotes = mutableListOf<String>()
            split.others.forEach { extraNotes += "Website: $it" }
            if (code is LoginCode.Skipped) { importedNoteLine(totpHeader.orEmpty(), cell(totpHeader))?.let(extraNotes::add); reader.codeKeptInNotes(code.reason) }
            if (usernameCell.isNotBlank() && email.isNotBlank() && email != usernameCell) importedNoteLine(emailHeader.orEmpty(), email)?.let(extraNotes::add)
            cell(fieldsHeader).takeIf(String::isNotBlank)?.let { extraNotes += it.trim() }
            otherHeaders.forEach { name -> importedNoteLine(name, cell(name))?.let(extraNotes::add) }
            val folder = importedFolderTag(cell(folderHeader))?.also(reader::folder)
            val tags = joinImportedTags(listOfNotNull(folder) + cell(tagsHeader).split(',', ';').map { it.replace(Regex("\\s+"), " ") })
            reader.login(ImportedLogin(
                title = title.ifBlank { split.website.ifBlank { "Imported login" } },
                username = username, password = password, website = split.website, linkedOrigins = split.linkedOrigins,
                notes = notesWithExtras(cell(notesHeader), extraNotes), tags = tags,
                favorite = importedFlag(cell(favoriteHeader)), code = (code as? LoginCode.Ready)?.setup,
            ))
        }
        reader.result()
    }
}

/** Collects what an export holds while it is read, with the limits every import keeps. */
private class ImportCollector {
    private val logins = mutableListOf<ImportedLogin>()
    private val cards = mutableListOf<ImportedCard>()
    private val separateCodes = mutableListOf<TotpSetup>()
    private val folders = hashSetOf<String>()
    private val codesKeptInNotes = mutableListOf<CodeSkipReason>()
    private var leftOut = ImportLeftOut()
    var hiddenFieldsInNotes = 0

    fun login(login: ImportedLogin) {
        require(logins.size + cards.size < 5000)
        logins += login
    }
    fun card(card: ImportedCard?) {
        if (card == null) { leftOut = leftOut.copy(cards = leftOut.cards + 1); return }
        require(logins.size + cards.size < 5000)
        cards += card
    }
    fun folder(tag: String) { folders += tag }
    fun codeKeptInNotes(reason: CodeSkipReason) { codesKeptInNotes += reason }
    fun passkeys(count: Int) { leftOut = leftOut.copy(passkeys = leftOut.passkeys + count) }

    /** A login with no password is not imported, but its 2FA code is, as a code of its own. */
    fun loginWithoutPassword(code: LoginCode?) {
        leftOut = leftOut.copy(loginsWithoutPassword = leftOut.loginsWithoutPassword + 1)
        when (code) {
            is LoginCode.Ready -> { require(separateCodes.size < MAX_IMPORTED_CODES); separateCodes += code.setup }
            is LoginCode.Skipped, null -> Unit
        }
    }

    /** An item that isn't a login, by its export type: "note", "securenote", "identity", "card", "sshkey"… */
    fun leaveOut(kind: String) {
        leftOut = when (kind) {
            "note", "securenote", "2" -> leftOut.copy(secureNotes = leftOut.secureNotes + 1)
            "identity", "4" -> leftOut.copy(identities = leftOut.identities + 1)
            "card", "creditcard", "3" -> leftOut.copy(cards = leftOut.cards + 1)
            "sshkey", "5" -> leftOut.copy(sshKeys = leftOut.sshKeys + 1)
            else -> leftOut.copy(other = leftOut.other + 1)
        }
    }

    fun result(): PasswordImportFile {
        if (logins.isEmpty() && cards.isEmpty() && separateCodes.isEmpty())
            throw PasswordImportFormatException("No non-empty passwords were found in the export.")
        return PasswordImportFile(logins, cards, separateCodes, leftOut, folders.size, codesKeptInNotes, hiddenFieldsInNotes)
    }
}

internal fun normalizePasswordHeader(value: String): String = value
    .removePrefix("\uFEFF")
    .trim()
    .lowercase(Locale.ROOT)
    .filterNot { it.isWhitespace() || it == '_' || it == '-' }

private enum class PasswordField { TITLE, WEBSITE, USERNAME, PASSWORD, NOTES }

private val PASSWORD_FIELD_ALIASES = mapOf(
    PasswordField.TITLE to listOf("name", "title", "account", "account name"),
    PasswordField.WEBSITE to listOf("url", "website", "web site", "login_uri", "login_url", "hostname"),
    PasswordField.USERNAME to listOf("username", "user name", "login_username", "login name", "login", "email"),
    PasswordField.PASSWORD to listOf("password", "login_password"),
    PasswordField.NOTES to listOf("note", "notes", "extra", "extra notes", "comments")
)

/** Columns that hold a login's 2FA code (Bitwarden `login_totp`, LastPass and Proton `totp`, Safari and 1Password `OTPAuth`). */
private val TOTP_HEADERS = setOf("totp", "login_totp", "otpauth", "otp", "otp_url", "otp_auth", "otp_secret", "totp_secret",
    "one-time password").map(::normalizePasswordHeader).toSet()
/** Columns that name a login's folder, LastPass grouping, KeePass group or Proton vault. */
private val FOLDER_HEADERS = setOf("folder", "grouping", "group", "vault", "category").map(::normalizePasswordHeader).toSet()
private val FAVORITE_HEADERS = setOf("favorite", "favourite", "fav", "starred").map(::normalizePasswordHeader).toSet()
/** Bookkeeping columns with nothing worth keeping: dates, IDs, Bitwarden's re-prompt flag, Firefox's form details. */
private val IGNORED_HEADERS = setOf("reprompt", "guid", "id", "time_created", "time_last_used", "time_password_changed",
    "create_time", "modify_time", "created", "modified", "last_modified", "http_realm", "form_action_origin", "archived",
    "icon")
    .map(::normalizePasswordHeader).toSet()

private data class PasswordProviderProfile(
    val provider: String,
    val mapping: PasswordColumnMapping,
    val markers: List<String> = emptyList()
) {
    fun match(headers: Map<String, String>): PasswordColumnMapping? {
        if (markers.any { normalizePasswordHeader(it) !in headers }) return null
        fun source(name: String?): String? = name?.let { headers[normalizePasswordHeader(it)] }
        val matched = PasswordColumnMapping(source(mapping.title), source(mapping.website), source(mapping.username),
            source(mapping.password), source(mapping.notes))
        return matched.takeIf { it.website != null && it.username != null && it.password != null }
    }
}

/* Specific profiles precede the shared Chromium/Firefox shape. */
private val PASSWORD_PROVIDER_PROFILES = listOf(
    PasswordProviderProfile("Bitwarden", PasswordColumnMapping("name", "login_uri", "login_username", "login_password", "notes"), listOf("type")),
    PasswordProviderProfile("Bitwarden", PasswordColumnMapping("name", "login_url", "login_username", "login_password", "notes"), listOf("type")),
    PasswordProviderProfile("Proton Pass", PasswordColumnMapping("name", "url", "username", "password", "note"), listOf("type", "email", "vault")),
    PasswordProviderProfile("KeePass", PasswordColumnMapping("account", "web site", "login name", "password", "comments"), listOf("account")),
    PasswordProviderProfile("LastPass", PasswordColumnMapping("name", "url", "username", "password", "extra"), listOf("extra")),
    PasswordProviderProfile("1Password", PasswordColumnMapping("title", "website", "username", "password", "notes"), listOf("website")),
    PasswordProviderProfile("Safari", PasswordColumnMapping("title", "url", "username", "password", "notes"), listOf("title", "notes")),
    PasswordProviderProfile("Chromium", PasswordColumnMapping("name", "url", "username", "password", "note"), listOf("name")),
    PasswordProviderProfile("Firefox", PasswordColumnMapping(website = "url", username = "username", password = "password"), listOf("httpRealm"))
)

private fun maskedSampleShape(value: String, password: Boolean): String = when {
    value.isEmpty() -> "Empty"
    password -> "Hidden"
    value.startsWith("https://", true) -> "https://••••"
    value.startsWith("http://", true) -> "http://••••"
    '@' in value -> "••••@••••"
    else -> "••••"
}

private fun readBitwardenJson(reader: Reader): PasswordImportFile {
    val root = JsonParser.parseReader(reader).asJsonObject
    require(root.get("encrypted")?.takeIf { it.isJsonPrimitive }?.asBoolean != true)
    val items = root.array("items") ?: error("Missing items")
    // Folders, and the collections of an organization export, become "Imported: …" tags.
    val folderNames = root.array("folders").namesById()
    val collectionNames = root.array("collections").namesById()
    val collector = ImportCollector()
    for (element in items) {
        val item = element.asJsonObject
        val groups = listOfNotNull(folderNames[item.string("folderId")]) +
            item.array("collectionIds")?.mapNotNull { id -> id.takeIf { it.isJsonPrimitive }?.asString?.let(collectionNames::get) }.orEmpty()
        val folderTags = groups.mapNotNull(::importedFolderTag).onEach(collector::folder)
        val fieldLines = mutableListOf<String>()
        item.array("fields")?.forEach { field ->
            val value = field.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            // Type 3 is a linked field: a pointer to the username or password, not a value.
            if (value.int("type") == 3) return@forEach
            val line = importedNoteLine(value.string("name"), value.string("value")) ?: return@forEach
            fieldLines += line
            if (value.int("type") == 1) collector.hiddenFieldsInNotes++
        }
        val favorite = item.get("favorite")?.takeIf { it.isJsonPrimitive }?.runCatching { asBoolean }?.getOrNull() == true
        when (item.int("type")) {
            1 -> {
                val login = item.obj("login") ?: error("Missing login")
                val name = item.string("name")
                require(name.isNotBlank())
                val username = login.string("username")
                collector.passkeys(login.array("fido2Credentials")?.size() ?: 0)
                val code = readLoginCode(login.string("totp"), issuer = name, account = username)
                val password = login.string("password")
                if (password.isEmpty()) { collector.loginWithoutPassword(code); continue }
                // Match type 4 is a regular expression and 5 is "never": neither is a website to fill on.
                val uris = login.array("uris")?.mapNotNull { it.takeIf { value -> value.isJsonObject }?.asJsonObject }.orEmpty()
                    .filter { it.string("uri").isNotBlank() }
                val (fillable, notFillable) = uris.partition { it.int("match") != 4 && it.int("match") != 5 }
                val split = splitImportedWebsites(fillable.map { it.string("uri") })
                val extra = (split.others + notFillable.map { it.string("uri").trim() }).map { "Website: $it" }.toMutableList()
                if (code is LoginCode.Skipped) {
                    importedNoteLine("TOTP", login.string("totp"))?.let(extra::add)
                    collector.codeKeptInNotes(code.reason)
                }
                collector.login(ImportedLogin(
                    title = name, username = username, password = password, website = split.website,
                    linkedOrigins = split.linkedOrigins, notes = notesWithExtras(item.string("notes"), extra + fieldLines),
                    tags = joinImportedTags(folderTags), favorite = favorite, code = (code as? LoginCode.Ready)?.setup,
                ))
            }
            3 -> {
                val card = item.obj("card") ?: error("Missing card")
                collector.card(importedCard(
                    title = item.string("name"), holder = card.string("cardholderName"), number = card.string("number"),
                    expMonth = card.string("expMonth"), expYear = card.string("expYear"), securityCode = card.string("code"),
                    brand = card.string("brand"), notes = item.string("notes"), tags = joinImportedTags(folderTags),
                    favorite = favorite, extra = fieldLines,
                ))
            }
            else -> collector.leaveOut(item.int("type")?.toString().orEmpty())
        }
    }
    return collector.result()
}

/** `[{"id": …, "name": …}]` as a map from ID to name. */
private fun JsonArray?.namesById(): Map<String, String> = this?.mapNotNull { element ->
    val value = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
    value.string("id").takeIf(String::isNotEmpty)?.let { it to value.string("name") }
}?.toMap().orEmpty()

private fun JsonObject.string(name: String): String = get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
private fun JsonObject.int(name: String): Int? = get(name)?.takeIf { it.isJsonPrimitive }?.runCatching { asInt }?.getOrNull()
/** The array or object [name], or null when it is missing or JSON null. */
private fun JsonObject.array(name: String): JsonArray? = get(name)?.takeIf { it.isJsonArray }?.asJsonArray
private fun JsonObject.obj(name: String): JsonObject? = get(name)?.takeIf { it.isJsonObject }?.asJsonObject
