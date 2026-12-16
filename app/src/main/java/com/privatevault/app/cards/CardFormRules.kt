package com.privatevault.app.cards

import com.privatevault.app.autofill.parseExpiry
import com.privatevault.app.nfc.cardNetwork
import java.time.LocalDate
import java.util.Locale

/*
 * The add and edit card form's rules (CardEditorUi.kt): which field needs attention first, when typing moves on to
 * the next field, the name a card gets when its Card name is left empty, and when the Network field shows. The
 * saved fields are the ones the form has always written, so nothing about stored or synced cards changes. Plain
 * Kotlin, tested in CardFormRulesTest. The security code is never an input here.
 */

/** The full length of a card number on this network: 15 for Amex, 14 for Diners Club, otherwise 16. */
internal fun fullNumberLength(networkName: String): Int = when (cardNetworkOf(networkName)) {
    CardNetwork.AMEX -> 15
    CardNetwork.DINERS -> 14
    else -> 16
}

/** The parts of the name a card gets when Card name is left empty, as in "Visa ending 4242". */
internal class SuggestedName(val network: String, val lastFour: String)

/** Null until four digits are in. [SuggestedName.network] is empty for a network the form doesn't know. */
internal fun suggestedName(networkName: String, number: String): SuggestedName? {
    val digits = number.filter(Char::isDigit)
    if (digits.length < 4) return null
    return SuggestedName(networkWord(networkName), digits.takeLast(4))
}

/**
 * The network typed for a saved card when the form opens. A saved network that the number shows anyway is left
 * to follow the number, so changing the number changes it; any other saved network stays as typed.
 */
internal fun initialTypedNetwork(savedNetwork: String, number: String): String {
    val saved = savedNetwork.trim()
    val detected = cardNetwork(number)
    return if (saved.isNotEmpty() && detected.isNotEmpty() && cardNetworkOf(saved) == cardNetworkOf(detected)) "" else saved
}

/**
 * The network Save writes: the one typed, or else the one the number shows. A saved card whose saved name for that
 * network differs only in spelling ("VISA") keeps its saved spelling.
 */
internal fun networkToSave(typedNetwork: String, number: String, savedNetwork: String): String {
    val typed = typedNetwork.trim()
    if (typed.isNotEmpty()) return typed
    val detected = cardNetwork(number)
    val saved = savedNetwork.trim()
    return if (saved.isNotEmpty() && detected.isNotEmpty() && cardNetworkOf(saved) == cardNetworkOf(detected)) saved else detected
}

/**
 * The Network field shows when the user chose to change it, a network is typed, or the number is long enough to
 * show one and didn't. Otherwise a one-line summary of the detected network stands in for it.
 */
internal fun networkFieldOpen(changing: Boolean, typedNetwork: String, number: String): Boolean {
    if (changing || typedNetwork.isNotBlank()) return true
    val digits = number.filter(Char::isDigit)
    return digits.length >= 6 && cardNetwork(digits).isEmpty()
}

/** True once the whole number for its network is typed and passes the card check: typing moves on to the expiry. */
internal fun numberComplete(number: String): Boolean {
    val digits = number.filter(Char::isDigit)
    return digits.length == fullNumberLength(cardNetwork(digits)) && numberCheck(digits) == NumberCheck.OK
}

/** True once a month and a two-digit year are typed and the month is real: typing moves on to the security code. */
internal fun expiryComplete(text: String, today: LocalDate): Boolean =
    text.count(Char::isDigit) == 4 && expiryCheck(text, today).let { it != ExpiryCheck.BAD_MONTH && it != ExpiryCheck.INCOMPLETE }

/** The fields that can stop Save. */
internal enum class CardFormField { NUMBER, EXPIRY }

/** The first field that stops Save, top to bottom, or null. The card name is optional. */
internal fun firstProblem(number: String, expiry: ExpiryCheck): CardFormField? = when {
    number.none(Char::isDigit) -> CardFormField.NUMBER
    expiry == ExpiryCheck.BAD_MONTH || expiry == ExpiryCheck.INCOMPLETE -> CardFormField.EXPIRY
    else -> null
}

/** The digits of a saved expiry as MMYY, or its own digits when it can't be read. */
internal fun expiryDigitsOf(saved: String): String =
    parseExpiry(saved.trim())?.let { (month, year) -> String.format(Locale.ROOT, "%02d%02d", month, year % 100) }
        ?: saved.filter(Char::isDigit).take(4)

/**
 * The digits the expiry field shows. The form keeps the expiry as it will be saved: the saved text until it is
 * edited, then the typed digits as MM/YY.
 */
internal fun expiryFieldDigits(expiry: String, savedExpiry: String): String =
    if (expiry == savedExpiry) expiryDigitsOf(savedExpiry) else expiry.filter(Char::isDigit).take(4)
