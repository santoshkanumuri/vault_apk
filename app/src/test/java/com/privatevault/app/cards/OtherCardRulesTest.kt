package com.privatevault.app.cards

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Other cards (WALL-1): what each barcode holds, checked against the vectors Windows uses too. */
class OtherCardRulesTest {
    private val vectors by lazy {
        listOf(File("."), File(".."), File("../.."))
            .map { File(it, "docs/other-cards/barcodes.json") }.firstOrNull { it.exists() }
            ?.let { JsonParser.parseString(it.readText()).asJsonObject } ?: error("barcodes.json not found")
    }

    @Test fun everyFormatHoldsWhatTheSharedVectorsSay() {
        val cases = vectors.getAsJsonArray("cases")
        assertTrue(cases.size() >= 10)
        cases.map { it.asJsonObject }.forEach { case ->
            val format = requireNotNull(OtherCardBarcode.of(case.get("format").asString))
            val number = case.get("number").asString
            val text = case.get("text").takeUnless { it.isJsonNull }?.asString
            assertEquals("$format $number", text, OtherCardRules.barcodeText(format, number))
            val modules = BarcodeMatrix.modules(format, number)
            if (text == null) assertNull(modules)
            else {
                requireNotNull(modules) { "$format $number" }
                case.get("modules")?.let { assertEquals("$format $number", it.asString, modules.row()) }
                assertEquals(format == OtherCardBarcode.QR_CODE, modules.isSquare)
            }
        }
    }

    @Test fun theTypeAndFeatureMatchTheGate() {
        assertEquals(OtherCardRules.TYPE, vectors.get("type").asString)
        assertEquals(com.privatevault.app.sync.ItemTypes.FEATURES[OtherCardRules.TYPE], vectors.get("feature").asString)
    }

    @Test fun eanAndUpcCheckDigits() {
        assertEquals(7, OtherCardRules.checkDigit("590123412345"))
        assertEquals("036000291452", OtherCardRules.barcodeText(OtherCardBarcode.UPC_A, "0360-0029-145"))
        assertFalse(OtherCardRules.fits(OtherCardBarcode.EAN_13, "59012341234AB"))
        assertNull(OtherCardRules.barcodeText(OtherCardBarcode.CODE_128, ""))
        assertNull(OtherCardRules.barcodeText(OtherCardBarcode.QR_CODE, "x".repeat(OtherCardRules.MAX_NUMBER + 1)))
    }

    @Test fun numbersReadInGroupsAndListsShowOnlyTheLastFour() {
        assertEquals("2900 1234 5678", OtherCardRules.groupedNumber("290012345678"))
        assertEquals("LIB 42", OtherCardRules.groupedNumber("LIB 42"))
        assertEquals("5678", OtherCardRules.lastFour("2900 1234 5678"))
    }

    @Test fun aNewCardStartsWithTheLastFormatUsed() {
        assertEquals(OtherCardBarcode.CODE_128, OtherCardRules.defaultFormat(null))
        assertEquals(OtherCardBarcode.EAN_13, OtherCardRules.defaultFormat("EAN_13"))
        assertEquals(OtherCardBarcode.CODE_128, OtherCardRules.defaultFormat("AZTEC"))
    }

    @Test fun theAddRowNamesTheDevicesThatMustUpdate() {
        assertNull(OtherCardRules.waitingLine(emptyList()))
        assertEquals("Update Nuvori on Office PC to add other cards.", OtherCardRules.waitingLine(listOf("Office PC")))
        assertEquals("Update Nuvori on Office PC and Tablet to add other cards.", OtherCardRules.waitingLine(listOf("Office PC", "Tablet")))
        assertEquals("Update Nuvori on your other 3 devices to add other cards.", OtherCardRules.waitingLine(listOf("a", "b", "c")))
    }

    /** What the phone draws, the camera reads back: every format, through zxing's reader on the drawn modules. */
    @Test fun scanningADrawnBarcodeGivesBackItsNumberAndFormat() {
        val samples = mapOf(OtherCardBarcode.CODE_128 to "LIB-00042", OtherCardBarcode.CODE_39 to "AB12-34",
            OtherCardBarcode.CODABAR to "40050012345", OtherCardBarcode.EAN_13 to "5901234123457",
            OtherCardBarcode.QR_CODE to "MEMBER 0042")
        samples.forEach { (format, number) ->
            val modules = requireNotNull(BarcodeMatrix.modules(format, number))
            val scale = 4
            val quiet = 12
            val width = (modules.width + 2 * quiet) * scale
            val rows = if (modules.isSquare) modules.height else 30
            val height = (rows + 2 * quiet) * scale
            val pixels = IntArray(width * height) { 0xFFFFFFFF.toInt() }
            for (y in 0 until height) for (x in 0 until width) {
                val mx = x / scale - quiet
                val my = y / scale - quiet
                if (mx in 0 until modules.width && my in 0 until rows && modules[mx, if (modules.isSquare) my else 0])
                    pixels[y * width + x] = 0xFF000000.toInt()
            }
            val read = BarcodeReading.read(com.google.zxing.RGBLuminanceSource(width, height, pixels))
            assertEquals("$format", format to number, read)
            assertEquals(read, BarcodeReading.decode(BarcodeReading.encode(requireNotNull(read))))
        }
    }

    /** A card held level in front of an upright phone: its bars run across the camera's rows, and it still reads. */
    @Test fun aBarcodeAcrossTheCamerasRowsStillReads() {
        val modules = requireNotNull(BarcodeMatrix.modules(OtherCardBarcode.CODE_128, "290012345678"))
        val scale = 3
        val quiet = 12
        val length = (modules.width + 2 * quiet) * scale
        val across = 40
        // Transposed: each module is a row band, so every row of the frame is a single shade.
        val pixels = IntArray(across * length) { 0xFFFFFFFF.toInt() }
        for (y in 0 until length) for (x in 0 until across) {
            val m = y / scale - quiet
            if (m in 0 until modules.width && modules[m, 0]) pixels[y * across + x] = 0xFF000000.toInt()
        }
        val source = com.google.zxing.RGBLuminanceSource(across, length, pixels)
        assertEquals(OtherCardBarcode.CODE_128 to "290012345678", BarcodeReading.read(source))
        val turned = requireNotNull(BarcodeReading.turned(source))
        assertEquals(length, turned.width)
        assertEquals(across, turned.height)
    }
}
