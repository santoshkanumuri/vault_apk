package com.privatevault.app.cards

import com.privatevault.app.autofill.parseExpiry
import com.privatevault.app.nfc.cardNetwork
import com.privatevault.app.nfc.isCardNumber
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale

/*
 * The calm wallet's rules (Cards design, concept A): status groups, the renewed-card link, the one calm line,
 * and the Add card checks. Everything is derived from fields every card already stores and syncs (number, holder,
 * expiry, network, title), so nothing new is synced. Plain Kotlin, so the rules are tested without a phone.
 * The security code is never an input here.
 */

/** The fields the wallet rules read from a saved card. */
internal class WalletCard(
    val id: String,
    val title: String,
    val number: String,
    val holder: String,
    val expiry: String,
    val network: String,
) {
    // Never print the number.
    override fun toString() = "WalletCard($id)"
}

internal enum class CardGroup { IN_USE, EXPIRING_SOON, EXPIRED }

/** "Expiring soon" is the last 90 days of a card's life, the same window Home uses for its reminder. */
internal const val EXPIRING_SOON_DAYS = 90L

/** The month a stored expiry names ("08/29", "8/2029", "0829"). Null when it can't be read. */
internal fun expiryMonth(text: String): YearMonth? =
    parseExpiry(text.trim())?.let { (month, year) -> YearMonth.of(year, month) }

/** A card is valid through the last day of its expiry month. A card without a readable expiry counts as in use. */
internal fun cardGroup(expiry: String, today: LocalDate): CardGroup {
    val month = expiryMonth(expiry) ?: return CardGroup.IN_USE
    val lastDay = month.atEndOfMonth()
    return when {
        today.isAfter(lastDay) -> CardGroup.EXPIRED
        ChronoUnit.DAYS.between(today, lastDay) < EXPIRING_SOON_DAYS -> CardGroup.EXPIRING_SOON
        else -> CardGroup.IN_USE
    }
}

internal fun expiresThisMonth(expiry: String, today: LocalDate): Boolean = expiryMonth(expiry) == YearMonth.from(today)

// ---------------------------------------------------------------------------------------------
// Networks
// ---------------------------------------------------------------------------------------------

/** The networks with their own card texture. */
internal enum class CardNetwork(val word: String) {
    VISA("Visa"), MASTERCARD("Mastercard"), AMEX("Amex"), RUPAY("RuPay"), DISCOVER("Discover"),
    JCB("JCB"), UNIONPAY("UnionPay"), DINERS("Diners"), OTHER(""),
}

/** The saved network, or the one the number shows (the same rule as the card picker and list rows). */
internal fun walletNetworkName(savedNetwork: String, number: String): String =
    savedNetwork.trim().ifEmpty { cardNetwork(number) }

internal fun cardNetworkOf(name: String): CardNetwork =
    when (name.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)) {
        "visa" -> CardNetwork.VISA
        "mastercard" -> CardNetwork.MASTERCARD
        "americanexpress", "amex" -> CardNetwork.AMEX
        "rupay" -> CardNetwork.RUPAY
        "discover" -> CardNetwork.DISCOVER
        "jcb" -> CardNetwork.JCB
        "unionpay", "chinaunionpay" -> CardNetwork.UNIONPAY
        "dinersclub", "diners" -> CardNetwork.DINERS
        else -> CardNetwork.OTHER
    }

/** The short word printed on a card face: "Amex" for American Express; a network we don't know shows as typed. */
internal fun networkWord(name: String): String =
    cardNetworkOf(name).word.ifEmpty { name.trim() }

/** Amex prints a four-digit code on the front; the other networks print three digits on the back. */
internal fun securityCodeLength(networkName: String): Int = if (cardNetworkOf(networkName) == CardNetwork.AMEX) 4 else 3

private fun sameNetwork(a: String, b: String): Boolean {
    val first = cardNetworkOf(a)
    val second = cardNetworkOf(b)
    return if (first != CardNetwork.OTHER || second != CardNetwork.OTHER) first == second
    else normalized(a) == normalized(b)
}

internal fun normalized(text: String): String = text.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

// ---------------------------------------------------------------------------------------------
// Renewals
// ---------------------------------------------------------------------------------------------

/** How a renewed card was recognised. The order is the strength of the match, strongest first. */
internal enum class RenewalMatch { SAME_NUMBER, SAME_LAST_FOUR, SAME_NAME }

internal class Renewal(val card: WalletCard, val match: RenewalMatch)

/**
 * The card that renewed [card], when [card] has expired or expires soon: a card that is still valid, expires later,
 * has the same network and the same cardholder, and shares the full number, the last four digits or the name.
 * The strongest match wins; a tie goes to the later expiry. [notReplacement] holds the pairs the user unlinked on
 * this phone, as [notReplacementKey].
 */
internal fun renewalOf(card: WalletCard, all: List<WalletCard>, today: LocalDate,
    notReplacement: Set<String> = emptySet()): Renewal? {
    if (cardGroup(card.expiry, today) == CardGroup.IN_USE) return null
    val month = expiryMonth(card.expiry) ?: return null
    val digits = card.number.filter(Char::isDigit)
    val network = walletNetworkName(card.network, card.number)
    val holder = normalized(card.holder)
    val title = normalized(card.title)
    var best: Renewal? = null
    var bestMonth: YearMonth? = null
    for (other in all) {
        if (other.id == card.id || notReplacementKey(card.id, other.id) in notReplacement) continue
        if (cardGroup(other.expiry, today) == CardGroup.EXPIRED) continue
        val otherMonth = expiryMonth(other.expiry) ?: continue
        if (otherMonth <= month) continue
        if (!sameNetwork(walletNetworkName(other.network, other.number), network)) continue
        if (normalized(other.holder) != holder) continue
        val otherDigits = other.number.filter(Char::isDigit)
        val match = when {
            digits.length >= 12 && otherDigits == digits -> RenewalMatch.SAME_NUMBER
            digits.length >= 4 && otherDigits.length >= 4 && otherDigits.takeLast(4) == digits.takeLast(4) -> RenewalMatch.SAME_LAST_FOUR
            title.isNotEmpty() && normalized(other.title) == title -> RenewalMatch.SAME_NAME
            else -> continue
        }
        val current = best
        if (current == null || match.ordinal < current.match.ordinal ||
            (match == current.match && bestMonth != null && otherMonth > bestMonth)) {
            best = Renewal(other, match)
            bestMonth = otherMonth
        }
    }
    return best
}

/** Each renewed card's id, with the expired or expiring card it replaced ("Renewed: replaces the 08/25 card"). */
internal fun renewedFrom(all: List<WalletCard>, today: LocalDate, notReplacement: Set<String> = emptySet()): Map<String, WalletCard> {
    val result = LinkedHashMap<String, WalletCard>()
    for (card in all) renewalOf(card, all, today, notReplacement)?.let { result.putIfAbsent(it.card.id, card) }
    return result
}

/** How a "Not the replacement" choice is kept on this phone: the old card's id, then the new one's. */
internal fun notReplacementKey(oldId: String, newId: String): String = "$oldId>$newId"

// ---------------------------------------------------------------------------------------------
// The gallery
// ---------------------------------------------------------------------------------------------

/**
 * The wallet's groups. In use keeps the given order; Expiring soon shows the soonest first; Expired shows the most
 * recently expired first, with the cards the user kept for records apart.
 */
internal class WalletGroups(
    val inUse: List<WalletCard>,
    val expiringSoon: List<WalletCard>,
    val expired: List<WalletCard>,
    val kept: List<WalletCard>,
) {
    val isEmpty: Boolean get() = inUse.isEmpty() && expiringSoon.isEmpty() && expired.isEmpty() && kept.isEmpty()
}

internal fun walletGroups(cards: List<WalletCard>, today: LocalDate, kept: Set<String>): WalletGroups {
    val byGroup = cards.groupBy { cardGroup(it.expiry, today) }
    val expired = byGroup[CardGroup.EXPIRED].orEmpty().sortedByDescending { expiryMonth(it.expiry) }
    return WalletGroups(
        inUse = byGroup[CardGroup.IN_USE].orEmpty(),
        expiringSoon = byGroup[CardGroup.EXPIRING_SOON].orEmpty().sortedBy { expiryMonth(it.expiry) },
        expired = expired.filterNot { it.id in kept },
        kept = expired.filter { it.id in kept },
    )
}

/** The gallery filter: the name, the network, the cardholder or the last four digits contain [query]. */
internal fun walletFilterMatches(card: WalletCard, query: String): Boolean {
    val wanted = normalized(query)
    if (wanted.isEmpty()) return true
    val network = walletNetworkName(card.network, card.number)
    return listOf(card.title, network, networkWord(network), card.holder, card.number.filter(Char::isDigit).takeLast(4))
        .any { normalized(it).contains(wanted) }
}

/** The one line above the wallet: the most pressing card, or that every card is current. */
internal sealed interface WalletLine {
    /** An expired card with no replacement that the user hasn't kept for records. */
    class Lost(val card: WalletCard) : WalletLine
    /** The soonest card to expire that has no replacement yet. */
    class Soon(val card: WalletCard, val thisMonth: Boolean) : WalletLine
    object Current : WalletLine
}

internal fun walletLine(cards: List<WalletCard>, today: LocalDate, kept: Set<String>,
    notReplacement: Set<String> = emptySet()): WalletLine? {
    if (cards.isEmpty()) return null
    cards.firstOrNull { card ->
        card.id !in kept && cardGroup(card.expiry, today) == CardGroup.EXPIRED &&
            renewalOf(card, cards, today, notReplacement) == null
    }?.let { return WalletLine.Lost(it) }
    cards.filter { card ->
        cardGroup(card.expiry, today) == CardGroup.EXPIRING_SOON && renewalOf(card, cards, today, notReplacement) == null
    }.minByOrNull { expiryMonth(it.expiry)!! }?.let { return WalletLine.Soon(it, expiresThisMonth(it.expiry, today)) }
    return WalletLine.Current
}

// ---------------------------------------------------------------------------------------------
// Card number display
// ---------------------------------------------------------------------------------------------

/** 4-4-4-4 groups, or 4-6-5 for a 15-digit Amex number. */
internal fun digitGroups(length: Int, amex: Boolean): List<Int> =
    if (amex && length == 15) listOf(4, 6, 5) else List((length + 3) / 4) { 4 }

/** The digits in groups for reading, "4111 1111 1111 1111". */
internal fun groupDigits(digits: String, amex: Boolean = digits.length == 15): String {
    val parts = mutableListOf<String>()
    var at = 0
    for (size in digitGroups(digits.length, amex)) {
        if (at >= digits.length) break
        parts += digits.substring(at, minOf(digits.length, at + size))
        at += size
    }
    return parts.joinToString(" ")
}

/** The masked number as two parts, the dots and the last four digits: "•••• •••• •••• " and "1881". */
internal fun maskedNumber(number: String): Pair<String, String> {
    val digits = number.filter(Char::isDigit)
    if (digits.length < 4) return "•••• •••• •••• " to (digits + "••••").take(4)
    val grouped = groupDigits("•".repeat(digits.length - 4) + digits.takeLast(4), digits.length == 15)
    return grouped.dropLast(4) to grouped.takeLast(4)
}

// ---------------------------------------------------------------------------------------------
// Add and edit checks: errors stop Save; warnings ask for a second Save.
// ---------------------------------------------------------------------------------------------

internal enum class NumberCheck { EMPTY, OK, TOO_SHORT, FAILS_CHECK }

internal fun numberCheck(number: String): NumberCheck {
    val digits = number.filter(Char::isDigit)
    return when {
        digits.isEmpty() -> NumberCheck.EMPTY
        digits.length < 12 -> NumberCheck.TOO_SHORT
        !isCardNumber(digits) -> NumberCheck.FAILS_CHECK
        else -> NumberCheck.OK
    }
}

internal enum class ExpiryCheck { EMPTY, INCOMPLETE, BAD_MONTH, PASSED, THIS_MONTH, OK }

/** Checks a typed expiry such as "08/29". */
internal fun expiryCheck(text: String, today: LocalDate): ExpiryCheck {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return ExpiryCheck.EMPTY
    val slash = '/' in trimmed
    val typedMonth = (if (slash) trimmed.substringBefore('/') else trimmed.take(2)).filter(Char::isDigit)
    val typedYear = (if (slash) trimmed.substringAfter('/') else trimmed.drop(2)).filter(Char::isDigit)
    if (typedMonth.length == 2 && typedMonth.toInt() !in 1..12) return ExpiryCheck.BAD_MONTH
    // "08/2" would read as 2002: a year needs two or four digits.
    if (typedYear.length != 2 && typedYear.length != 4) return ExpiryCheck.INCOMPLETE
    val month = expiryMonth(trimmed) ?: return ExpiryCheck.INCOMPLETE
    return when {
        today.isAfter(month.atEndOfMonth()) -> ExpiryCheck.PASSED
        month == YearMonth.from(today) -> ExpiryCheck.THIS_MONTH
        else -> ExpiryCheck.OK
    }
}

/** Formats typed expiry digits as MM/YY while they are typed: "0", "08", "08/2", "08/29". */
internal fun formatExpiryInput(typed: String): String {
    val digits = typed.filter(Char::isDigit).take(4)
    return if (digits.length > 2) digits.take(2) + "/" + digits.drop(2) else digits
}

/** True when a typed security code has the wrong length for the card's network. An empty code is fine. */
internal fun securityCodeLooksWrong(code: String, networkName: String): Boolean =
    code.isNotEmpty() && code.length != securityCodeLength(networkName)

// ---------------------------------------------------------------------------------------------
// NFC
// ---------------------------------------------------------------------------------------------

/** Why an NFC read ended without a card, from the reader's own message (nfc/NfcCardReader.kt). */
internal enum class NfcMiss { NO_READER, NFC_OFF, TIMED_OUT, NOT_READABLE, MOVED_AWAY, UNAVAILABLE }

internal fun nfcMiss(readerMessage: String): NfcMiss? = when (readerMessage) {
    "This phone has no NFC reader. Enter the card manually." -> NfcMiss.NO_READER
    "Turn on NFC in your phone settings, then try again." -> NfcMiss.NFC_OFF
    "No card read. Tap the NFC icon to try again." -> NfcMiss.TIMED_OUT
    "This card did not expose readable details. Enter it manually." -> NfcMiss.NOT_READABLE
    "Could not read the card. Hold it still and try again, or enter it manually." -> NfcMiss.MOVED_AWAY
    "NFC scanning is unavailable. Enter the card manually." -> NfcMiss.UNAVAILABLE
    else -> null
}
