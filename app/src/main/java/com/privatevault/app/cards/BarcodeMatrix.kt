package com.privatevault.app.cards

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * An other card's barcode, drawn on the phone by zxing's writers, offline. Rows of modules (true is a bar), with no
 * quiet zone: the screen draws a white margin around it. Null when the number doesn't fit the format.
 */
internal class BarcodeModules(val width: Int, val height: Int, private val bits: BooleanArray) {
    operator fun get(x: Int, y: Int): Boolean = bits[y * width + x]

    /** A one-dimensional barcode's single row, as "1" and "0", for the shared vectors. */
    fun row(): String = buildString { for (x in 0 until width) append(if (get(x, 0)) '1' else '0') }

    val isSquare: Boolean get() = height > 1
}

internal object BarcodeMatrix {
    fun modules(format: OtherCardBarcode, number: String): BarcodeModules? {
        val text = OtherCardRules.barcodeText(format, number) ?: return null
        return runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 0) +
                if (format == OtherCardBarcode.QR_CODE) mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                    EncodeHintType.CHARACTER_SET to "UTF-8") else emptyMap()
            // Width and height 1: zxing then returns one module per pixel, which the screen scales without blur.
            val matrix = MultiFormatWriter().encode(text, zxingFormat(format), 1, 1, hints)
            trimmed(matrix, oneDimensional = format != OtherCardBarcode.QR_CODE)
        }.getOrNull()
    }

    private fun zxingFormat(format: OtherCardBarcode): BarcodeFormat = when (format) {
        OtherCardBarcode.CODE_128 -> BarcodeFormat.CODE_128
        OtherCardBarcode.CODE_39 -> BarcodeFormat.CODE_39
        OtherCardBarcode.CODABAR -> BarcodeFormat.CODABAR
        OtherCardBarcode.EAN_13 -> BarcodeFormat.EAN_13
        OtherCardBarcode.UPC_A -> BarcodeFormat.UPC_A
        OtherCardBarcode.QR_CODE -> BarcodeFormat.QR_CODE
    }

    /** One row for a 1D code (every row is the same), and the matrix as it is for QR. */
    private fun trimmed(matrix: BitMatrix, oneDimensional: Boolean): BarcodeModules {
        val height = if (oneDimensional) 1 else matrix.height
        val bits = BooleanArray(matrix.width * height) { matrix.get(it % matrix.width, it / matrix.width) }
        return BarcodeModules(matrix.width, height, bits)
    }
}

/**
 * Reading a card's barcode with the camera (the editor's "Scan its barcode"): zxing's MultiFormatReader limited to
 * the formats an other card shows, on the same camera frames the QR scanner reads.
 */
internal object BarcodeReading {
    private val hints = mapOf(
        com.google.zxing.DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.CODABAR,
            BarcodeFormat.EAN_13, BarcodeFormat.UPC_A, BarcodeFormat.QR_CODE),
        com.google.zxing.DecodeHintType.TRY_HARDER to true,
    )

    /** The format and number in [source], or null when nothing an other card can show is there. */
    fun read(source: com.google.zxing.LuminanceSource): Pair<OtherCardBarcode, String>? = runCatching {
        val result = com.google.zxing.MultiFormatReader().decode(com.google.zxing.BinaryBitmap(
            com.google.zxing.common.HybridBinarizer(source)), hints)
        val format = when (result.barcodeFormat) {
            BarcodeFormat.CODE_128 -> OtherCardBarcode.CODE_128
            BarcodeFormat.CODE_39 -> OtherCardBarcode.CODE_39
            BarcodeFormat.CODABAR -> OtherCardBarcode.CODABAR
            BarcodeFormat.EAN_13 -> OtherCardBarcode.EAN_13
            BarcodeFormat.UPC_A -> OtherCardBarcode.UPC_A
            BarcodeFormat.QR_CODE -> OtherCardBarcode.QR_CODE
            else -> return@runCatching null
        }
        // Codabar's start and stop letters are part of the symbol, not of the member number.
        val text = if (format == OtherCardBarcode.CODABAR) result.text.trim('A', 'B', 'C', 'D', 'a', 'b', 'c', 'd') else result.text
        (format to text).takeIf { OtherCardRules.fits(format, text) }
    }.getOrNull()

    /** One line for the scanner's result: the format, a newline, then the number. */
    fun encode(read: Pair<OtherCardBarcode, String>): String = read.first.token + "\n" + read.second

    fun decode(line: String): Pair<OtherCardBarcode, String>? {
        val format = OtherCardBarcode.of(line.substringBefore('\n')) ?: return null
        return format to line.substringAfter('\n', "")
    }
}
