package com.privatevault.app.security

import java.util.Locale
import java.util.UUID

/*
 * How the codes and cards of a password export meet the vault: which are new, which are already saved, and which
 * clash with a saved one. Plain Kotlin over small snapshots of saved entries, so it is tested without a database.
 * The same rules decide the review and the import itself, which runs them again on the vault as it is then.
 */

/** A saved code, as far as matching needs it. Holds the setup key: never log it. */
internal class SavedCode(
    val id: String, val title: String, val account: String,
    val secret: String, val algorithm: String, val digits: Int, val period: Int,
) {
    override fun toString() = "SavedCode(redacted)"
}

/** A saved card, as far as matching needs it. */
internal class SavedCard(val number: String, val expiry: String) {
    override fun toString() = "SavedCard(redacted)"
}

/** Where an imported code goes. */
internal sealed interface CodeMatch {
    /** The same setup key is saved already (or earlier in this import) as code [id]; link to that one. */
    class Saved(val id: String) : CodeMatch
    /** A new code, to be saved as [id]. */
    class New(val id: String, val setup: TotpSetup) : CodeMatch {
        override fun toString() = "CodeMatch.New(redacted)"
    }
    /** A saved code has this name and account but another setup key: skipped, as the code importer does. */
    data object Conflict : CodeMatch

    val linkId: String? get() = when (this) { is Saved -> id; is New -> id; Conflict -> null }
}

/**
 * The same rules as [authenticatorImportStatuses]: an equal setup key (and algorithm, digits and period) is the same
 * code; an equal name and account with another key is a conflict; anything else is new. A new code counts as saved
 * for the codes after it, so a key shared by two logins is saved once and linked to both.
 */
internal fun matchImportedCodes(
    saved: List<SavedCode>,
    incoming: List<TotpSetup>,
    newId: () -> String = { UUID.randomUUID().toString() },
): List<CodeMatch> {
    class Known(val id: String, val title: String, val account: String, val key: String)
    fun normalized(value: String) = value.trim().lowercase(Locale.ROOT)
    fun key(secret: String, algorithm: String, digits: Int, period: Int) =
        secret.filterNot(Char::isWhitespace).uppercase(Locale.ROOT).trimEnd('=') + "|" + algorithm.uppercase(Locale.ROOT) + "|$digits|$period"
    val known = saved.mapTo(mutableListOf()) {
        Known(it.id, normalized(it.title), normalized(it.account), key(it.secret, it.algorithm, it.digits, it.period))
    }
    return incoming.map { setup ->
        Totp.validate(setup.secret, setup.algorithm, setup.digits, setup.period)
        val title = normalized(setup.issuer.ifBlank { setup.account })
        val account = normalized(setup.account)
        val candidate = key(setup.secret, setup.algorithm, setup.digits, setup.period)
        val same = known.firstOrNull { it.key == candidate }
        when {
            same != null -> CodeMatch.Saved(same.id)
            known.any { it.title == title && it.account == account } -> CodeMatch.Conflict
            else -> CodeMatch.New(newId(), setup).also { known += Known(it.id, title, account, candidate) }
        }
    }
}

/** For each of [incoming], true when it is new: no saved card, and no earlier card in the file, has its number and expiry. */
internal fun newImportedCards(saved: List<SavedCard>, incoming: List<ImportedCard>): List<Boolean> {
    fun key(number: String, expiry: String) = cardImportKey(number, expiry) ?: "text|${number.trim()}|${expiry.trim()}"
    val known = saved.mapTo(hashSetOf()) { key(it.number, it.expiry) }
    return incoming.map { known.add(key(it.number, it.expiry)) }
}

/** One imported card in the review: never the whole number or the security code. */
data class ImportedCardRow(
    val index: Int,
    val title: String,
    val network: String,
    val lastDigits: String,
    val expiry: String,
    val alreadySaved: Boolean,
    val selected: Boolean = !alreadySaved,
)

/** What the review says beyond the logins: the counts of each kind, the cards, and what stays behind. */
data class ImportExtrasReview(
    /** Codes this import brings: new ones plus ones already saved, which are linked. */
    val codes: Int = 0,
    val newCodes: Int = 0,
    /** Codes skipped because a saved code has the same name and another setup key. */
    val codeConflicts: Int = 0,
    /** Codes of logins without a password, imported on their own. */
    val separateCodes: Int = 0,
    val folders: Int = 0,
    val favorites: Int = 0,
    val linkedWebsites: Int = 0,
    val cards: List<ImportedCardRow> = emptyList(),
    val leftOut: ImportLeftOut = ImportLeftOut(),
    /** Codes kept in notes, by why they couldn't become codes. */
    val codesKeptInNotes: Map<CodeSkipReason, Int> = emptyMap(),
    val hiddenFieldsInNotes: Int = 0,
) {
    internal val selectedCards: Int get() = cards.count { it.selected && !it.alreadySaved }
}

/** The review's extras for [file], with [codeMatches] for every code in it (logins first, then separate codes). */
internal fun importExtrasReview(file: PasswordImportFile, codeMatches: List<CodeMatch>, savedCards: List<SavedCard>): ImportExtrasReview {
    val cardNew = newImportedCards(savedCards, file.cards)
    return ImportExtrasReview(
        codes = codeMatches.count { it != CodeMatch.Conflict },
        newCodes = codeMatches.count { it is CodeMatch.New },
        codeConflicts = codeMatches.count { it == CodeMatch.Conflict },
        separateCodes = file.separateCodes.size,
        folders = file.folders,
        favorites = file.favorites,
        linkedWebsites = file.linkedWebsites,
        cards = file.cards.mapIndexed { index, card ->
            ImportedCardRow(index, card.title, card.network, card.lastDigits, card.expiry, alreadySaved = !cardNew[index])
        },
        leftOut = file.leftOut,
        codesKeptInNotes = file.codesKeptInNotes.groupingBy { it }.eachCount(),
        hiddenFieldsInNotes = file.hiddenFieldsInNotes,
    )
}
