package com.privatevault.app.cards

/*
 * Other cards (WALL-1): library, gym, loyalty and transit cards in the wallet, with the barcode on the back. An other
 * card is an item of type PASS that uses fields every item already has: the number in primaryValue, the member name
 * in secondaryValue, an optional expiry in tertiaryValue, the barcode format in fourthValue (not a secret) and the
 * issuer in network. The rules are shared with Windows (`src/lib/otherCards.ts`) through the vectors in
 * docs/other-cards/barcodes.json. Plain Kotlin, so they are tested without a phone.
 */

/** The barcode formats an other card can show. A card without one shows its number only. */
internal enum class OtherCardBarcode(val token: String, val label: String) {
    CODE_128("CODE_128", "Code 128"),
    CODE_39("CODE_39", "Code 39"),
    CODABAR("CODABAR", "Codabar"),
    EAN_13("EAN_13", "EAN-13"),
    UPC_A("UPC_A", "UPC-A"),
    QR_CODE("QR_CODE", "QR code");

    companion object {
        /** The format a saved card names; null for none, or one a newer version added (the number still shows). */
        fun of(token: String): OtherCardBarcode? = entries.firstOrNull { it.token == token.trim() }
    }
}

internal object OtherCardRules {
    /** The item type of an other card, shared with Windows. */
    const val TYPE = "PASS"

    /** A card's number is kept to this length, as long as any card's barcode can hold. */
    const val MAX_NUMBER = 80

    private const val CODE_39_CHARACTERS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ-. \$/+%"
    private const val CODABAR_CHARACTERS = "0123456789-\$:/.+"

    /**
     * The text the barcode holds for [number] in [format], or null when the number doesn't fit that format. EAN-13 and
     * UPC-A take their check digit from the number when it is there (and it must be right), and add it when it isn't.
     * Code 39 is read in capitals.
     */
    fun barcodeText(format: OtherCardBarcode, number: String): String? {
        val text = number.trim()
        if (text.isEmpty() || text.length > MAX_NUMBER) return null
        return when (format) {
            OtherCardBarcode.CODE_128 -> text.takeIf { value -> value.all { it.code in 32..126 } }
            OtherCardBarcode.CODE_39 -> text.uppercase().takeIf { value -> value.all { it in CODE_39_CHARACTERS } && value.length <= 43 }
            OtherCardBarcode.CODABAR -> text.takeIf { value -> value.all { it in CODABAR_CHARACTERS } }
            OtherCardBarcode.EAN_13 -> withCheckDigit(text.filterNot { it == ' ' || it == '-' }, 13)
            OtherCardBarcode.UPC_A -> withCheckDigit(text.filterNot { it == ' ' || it == '-' }, 12)
            OtherCardBarcode.QR_CODE -> text
        }
    }

    /** True when [number] can be shown as [format]. */
    fun fits(format: OtherCardBarcode, number: String): Boolean = barcodeText(format, number) != null

    /** The EAN/UPC check digit of [body] (all digits). */
    fun checkDigit(body: String): Int {
        var sum = 0
        body.reversed().forEachIndexed { index, char -> sum += (char - '0') * if (index % 2 == 0) 3 else 1 }
        return (10 - sum % 10) % 10
    }

    private fun withCheckDigit(digits: String, length: Int): String? {
        if (digits.isEmpty() || !digits.all { it in '0'..'9' }) return null
        return when (digits.length) {
            length - 1 -> digits + checkDigit(digits)
            length -> digits.takeIf { checkDigit(it.dropLast(1)) == it.last() - '0' }
            else -> null
        }
    }

    /** The number as read aloud at a counter: groups of four, the way it is printed on most cards. */
    fun groupedNumber(number: String): String {
        val text = number.trim()
        if (text.length <= 4 || text.any(Char::isWhitespace)) return text
        return text.chunked(4).joinToString(" ")
    }

    /** "ending 4821": the last four characters, never the whole number, for faces and lists. */
    fun lastFour(number: String): String = number.trim().filterNot(Char::isWhitespace).takeLast(4)

    /** The format a new card starts with: the last one used, else Code 128, which most member cards print. */
    fun defaultFormat(lastUsed: String?): OtherCardBarcode = lastUsed?.let(OtherCardBarcode::of) ?: OtherCardBarcode.CODE_128

    /**
     * Which other active devices (by name) don't read other cards yet, so adding one waits. Empty when every device
     * does. The caller reads the gate ([com.privatevault.app.sync.ItemTypes]); this words the reason.
     */
    fun waitingLine(devices: List<String>): String? = when (devices.size) {
        0 -> null
        1 -> "Update Nuvori on ${devices[0]} to add other cards."
        2 -> "Update Nuvori on ${devices[0]} and ${devices[1]} to add other cards."
        else -> "Update Nuvori on your other ${devices.size} devices to add other cards."
    }
}
