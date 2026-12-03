package com.privatevault.app.data

import com.privatevault.app.security.CodeMatch
import com.privatevault.app.security.ImportedCard
import com.privatevault.app.security.TotpSetup
import com.privatevault.app.security.matchImportedCodes
import com.privatevault.app.security.newImportedCards
import com.privatevault.app.security.toCodeEntry
import com.privatevault.app.security.toSavedCard
import com.privatevault.app.security.toSavedCode
import com.privatevault.app.security.toVaultEntry

/** What a reviewed password import saved beyond [logins]. */
internal class ImportWithExtrasResult(
    val logins: LoginImportResult,
    val codesAdded: Int,
    /** Codes skipped because a saved code has the same name and account but another setup key. */
    val codeConflicts: Int,
    /** Saved logins that had no code and now link the imported one. */
    val savedLoginsLinked: Int,
    val cardsAdded: Int,
    val cardsAlreadySaved: Int,
)

/**
 * The logins whose 2FA codes an import saves: first those it links them to, then those whose match is ambiguous,
 * whose codes are saved without a link. A login that is saved already and links a code keeps that code, so the
 * export's (perhaps older) code is left out. The review counts codes the same way.
 */
internal fun importedCodeOwners(
    requests: List<LoginImportRequest>,
    loginCodes: Map<String, TotpSetup>,
    saved: List<VaultEntry>,
): Pair<List<LoginImportRequest>, List<LoginImportRequest>> {
    val codeIds = saved.filter { it.type == EntryType.AUTHENTICATOR }.mapTo(hashSetOf()) { it.id }
    val linksACode = saved.filter { it.type == EntryType.PASSWORD && it.linkedAuthenticatorId in codeIds }.mapTo(hashSetOf()) { it.id }
    val withCodes = requests.filter { it.incoming.id in loginCodes &&
        (it.action == LoginImportAction.ADD || it.matchedSavedEntryId == null || it.matchedSavedEntryId !in linksACode) }
    return withCodes.partition { it.action != LoginImportAction.SKIP_AMBIGUOUS }
}

/**
 * Saves a reviewed import in one transaction (the caller's [com.privatevault.app.sync.captureEntryUpserts]): first
 * the codes, so every link points at a saved code, then the logins through [VaultDao.importLogins] with its checks,
 * then the cards. [loginCodes] maps an incoming login's ID to its 2FA setup; [requests] holds only the logins to
 * import (unticked new ones are left out, and their codes with them). Codes and cards are matched again here
 * against the vault as it is now, with the same rules as the review.
 */
internal suspend fun VaultDao.importLoginsWithExtras(
    requests: List<LoginImportRequest>,
    loginCodes: Map<String, TotpSetup>,
    separateCodes: List<TotpSetup>,
    cards: List<ImportedCard>,
): ImportWithExtrasResult {
    val saved = allEntries().map { it.entry }
    val (owners, ambiguous) = importedCodeOwners(requests, loginCodes, saved)
    val matches = matchImportedCodes(saved.filter { it.type == EntryType.AUTHENTICATOR }.map { it.toSavedCode() },
        (owners + ambiguous).map { loginCodes.getValue(it.incoming.id) } + separateCodes)
    matches.filterIsInstance<CodeMatch.New>().forEach { insertEntry(it.setup.toCodeEntry(it.id)) }
    val codeIdByLogin = owners.zip(matches).mapNotNull { (request, match) -> match.linkId?.let { request.incoming.id to it } }.toMap()

    // A new login carries its code's link. A login that is already saved gets it only when it has no working one.
    val logins = importLogins(requests.map { request ->
        val codeId = codeIdByLogin[request.incoming.id]
        if (request.action == LoginImportAction.ADD && codeId != null)
            request.copy(incoming = request.incoming.copy(linkedAuthenticatorId = codeId)) else request
    })
    var savedLoginsLinked = 0
    owners.filter { it.action != LoginImportAction.ADD }.forEach { request ->
        val codeId = codeIdByLogin[request.incoming.id] ?: return@forEach
        val target = request.matchedSavedEntryId?.let { entry(it)?.entry } ?: return@forEach
        val current = target.linkedAuthenticatorId
        if (target.type != EntryType.PASSWORD || (current.isNotBlank() && entry(current)?.entry?.type == EntryType.AUTHENTICATOR)) return@forEach
        updateEntry(target.copy(linkedAuthenticatorId = codeId, updatedAt = System.currentTimeMillis()))
        savedLoginsLinked++
    }

    val cardIsNew = newImportedCards(saved.filter { it.type == EntryType.CARD }.map { it.toSavedCard() }, cards)
    cards.zip(cardIsNew).filter { it.second }.forEach { insertEntry(it.first.toVaultEntry()) }
    return ImportWithExtrasResult(logins, matches.count { it is CodeMatch.New }, matches.count { it == CodeMatch.Conflict },
        savedLoginsLinked, cardIsNew.count { it }, cardIsNew.count { !it })
}
